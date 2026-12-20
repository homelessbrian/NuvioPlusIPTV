package com.nuvio.tv.livetv.record

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.player.LiveWatching
import com.nuvio.tv.livetv.record.optimize.AndroidHevcOptimizer
import com.nuvio.tv.livetv.record.optimize.HevcConversionResult
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class RecordingHevcQueueTest {
    private lateinit var root: File
    private lateinit var context: Context
    private lateinit var engine: AndroidHevcOptimizer
    private val enabled = AtomicBoolean(true)
    private val foreground = MutableStateFlow(false)
    private val records = MutableStateFlow<List<LiveTvRecording>>(emptyList())
    private val parent = SupervisorJob()
    private val scope = CoroutineScope(parent + Dispatchers.Default)

    @Before fun setup() {
        root = Files.createTempDirectory("recording-hevc-queue").toFile()
        context = mockk(relaxed = true) {
            every { applicationContext } returns this
            every { getString(R.string.iptv_rec_hevc_waiting) } returns "waiting"
            every { getString(R.string.iptv_rec_hevc_paused_off) } returns "disabled"
        }
        engine = mockk { every { unavailableReason() } returns null }
        BackgroundWork.nuvioPlaying.value = false
        BackgroundWork.liveHold.value = false
        BackgroundWork.appResumed.value = false
        LiveWatching.active.value = null
    }
    @After fun cleanup() = runBlocking { parent.cancelAndJoin(); BackgroundWork.appResumed.value = false; root.deleteRecursively(); Unit }
    private fun recording(id: String): LiveTvRecording {
        val dir = File(root, id).apply { mkdirs() }
        val rec = LiveTvRecording(id, "channel", "Channel", null, id, startedAtMs = 123, stopAtMs = 2123, status = RecordingStatus.DONE, durationSec = 2.0, dir = dir.absolutePath)
        File(dir, "info.json").writeText(rec.toJson().toString())
        File(dir, "seg0.ts").writeBytes(ByteArray(64 * 1024) { 0x47 })
        File(dir, "index.m3u8").writeText("#EXTM3U\n#EXTINF:2.0,\nseg0.ts\n#EXT-X-ENDLIST\n")
        return rec
    }
    private fun queue(busy: () -> Boolean = { false }): RecordingHevcQueue = RecordingHevcQueue(context, scope, records, enabled = { enabled.get() }, busy = { busy() },
        commit = { _, _, _, _ -> error("The synthetic encoder must not publish media") },
        foreground = foreground, engineFactory = { engine }, settleMs = 20, blockedRetryMs = 20)

    @Test fun `a reader arriving during conversion cannot strand the queue when its grace expires`() = runBlocking {
        val busy = AtomicBoolean(false)
        val tries = AtomicInteger(0)
        coEvery { engine.convert(any(), any(), any()) } coAnswers {
            if (tries.incrementAndGet() == 1) {
                busy.set(true)
                HevcConversionResult.Ready(1024, 2_000, "fixture")
            } else HevcConversionResult.Skipped("fixture")
        }
        val rec = recording("late-reader")
        records.value = listOf(rec)
        val queue = queue { busy.get() }
        queue.request(rec)
        foreground.value = true
        withTimeout(5_000) { queue.state.first { busy.get() && it?.message == "waiting" } }
        assertTrue(File(rec.dir, RecordingHevcQueue.PENDING).isFile)
        assertFalse(File(rec.dir, ".hevc-work").exists())
        assertFalse(BackgroundWork.recordingConversionActive.value)
        busy.set(false)
        withTimeout(5_000) { queue.state.first { it?.cancellable == false } }
        assertEquals(2, tries.get())
        assertTrue(File(rec.dir, "seg0.ts").isFile)
        assertFalse(File(rec.dir, RecordingHevcQueue.PENDING).exists())
    }


    @Test fun `a recorder created after Resume sees the current foreground state`() = runBlocking {
        BackgroundWork.appResumed.value = true
        every { engine.unavailableReason() } returns "Synthetic unsupported encoder"
        val rec = recording("already-resumed")
        records.value = listOf(rec)
        val queue = RecordingHevcQueue(context, scope, records, enabled = { true }, busy = { false },
            commit = { _, _, _, _ -> error("Unsupported source must not publish") },
            engineFactory = { engine }, settleMs = 20)
        queue.request(rec)
        withTimeout(5_000) { queue.state.first { it?.cancellable == false } }
        assertFalse(File(rec.dir, RecordingHevcQueue.PENDING).exists())
        assertTrue(File(rec.dir, "seg0.ts").isFile)
    }

    @Test fun `a reader grace period expiring resumes work without a navigation event`() = runBlocking {
        val busy = AtomicBoolean(true)
        every { engine.unavailableReason() } returns "Synthetic unsupported encoder"
        val rec = recording("reader-grace")
        records.value = listOf(rec)
        val queue = queue { busy.get() }
        queue.request(rec)
        foreground.value = true
        withTimeout(5_000) { queue.state.first { it?.cancellable == true } }
        verify(exactly = 0) { engine.unavailableReason() }
        busy.set(false)
        withTimeout(5_000) { queue.state.first { it?.cancellable == false } }
        assertFalse(File(rec.dir, RecordingHevcQueue.PENDING).exists())
        assertTrue(File(rec.dir, "seg0.ts").isFile)
    }

    @Test fun `Off never queues work or queries hardware`() = runBlocking {
        enabled.set(false)
        val rec = recording("off")
        records.value = listOf(rec)
        val queue = queue()
        foreground.value = true
        queue.request(rec)
        delay(60)
        assertFalse(File(rec.dir, RecordingHevcQueue.PENDING).exists())
        verify(exactly = 0) { engine.unavailableReason() }
        assertEquals(64 * 1024L, File(rec.dir, "seg0.ts").length())
    }

    @Test fun `leaving the app cancels the encoder cleans temporary output and retains pending work`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        coEvery { engine.convert(any(), any(), any()) } coAnswers {
            secondArg<File>().writeBytes(byteArrayOf(1, 2, 3))
            started.complete(Unit)
            try { awaitCancellation() } finally { stopped.complete(Unit) }
        }
        val rec = recording("background")
        records.value = listOf(rec)
        val queue = queue()
        queue.request(rec)
        foreground.value = true
        withTimeout(5_000) { started.await() }
        assertTrue(BackgroundWork.recordingConversionActive.value)
        foreground.value = false
        withTimeout(5_000) { stopped.await(); queue.state.first { it?.message == "waiting" } }
        assertTrue(File(rec.dir, RecordingHevcQueue.PENDING).isFile)
        assertFalse(BackgroundWork.recordingConversionActive.value)
        assertFalse(File(rec.dir, ".hevc-work").exists())
        assertEquals(64 * 1024L, File(rec.dir, "seg0.ts").length())
    }

    @Test fun `turning Off interrupts conversion and explicit cancellation removes its durable request`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        coEvery { engine.convert(any(), any(), any()) } coAnswers {
            started.complete(Unit)
            try { awaitCancellation() } finally { stopped.complete(Unit) }
        }
        val rec = recording("disabled")
        records.value = listOf(rec)
        val queue = queue()
        queue.request(rec)
        foreground.value = true
        withTimeout(5_000) { started.await() }
        enabled.set(false); queue.changed()
        withTimeout(5_000) { stopped.await(); queue.state.first { it?.message == "disabled" } }
        assertTrue(File(rec.dir, RecordingHevcQueue.PENDING).isFile)
        queue.cancel(rec.id)
        assertFalse(File(rec.dir, RecordingHevcQueue.PENDING).exists())
        assertTrue(File(rec.dir, "seg0.ts").isFile)
    }

    @Test fun `live playback defers queued work and jobs run one at a time once idle`() = runBlocking {
        val active = AtomicInteger()
        val maximum = AtomicInteger()
        coEvery { engine.convert(any(), any(), any()) } coAnswers {
            val n = active.incrementAndGet()
            maximum.updateAndGet { maxOf(it, n) }
            try { delay(40); HevcConversionResult.Skipped("synthetic unsupported source") } finally { active.decrementAndGet() }
        }
        val first = recording("first")
        val second = recording("second")
        records.value = listOf(second, first)
        LiveWatching.active.value = "live"
        val queue = queue()
        queue.request(first); queue.request(second)
        foreground.value = true
        withTimeout(5_000) { queue.state.first { it?.cancellable == true } }
        verify(exactly = 0) { engine.unavailableReason() }
        LiveWatching.active.value = null
        withTimeout(5_000) { queue.state.first { it?.id == second.id && it.cancellable == false } }
        assertEquals(1, maximum.get())
        assertEquals(0, active.get())
        assertFalse(File(first.dir, RecordingHevcQueue.PENDING).exists())
        assertFalse(File(second.dir, RecordingHevcQueue.PENDING).exists())
        assertTrue(File(first.dir, "seg0.ts").isFile)
        assertTrue(File(second.dir, "seg0.ts").isFile)
    }
}
