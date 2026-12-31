package com.nuvio.tv.livetv.crash

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.util.AtomicFile
import android.util.Log
import com.nuvio.tv.livetv.data.BackgroundWork
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** One look at what the app's memory is made of. Null where the box wouldn't say. */
internal data class MemorySample(
    val secondsOpen: Long,
    val totalKb: Long?,
    val javaKb: Long?,
    val nativeKb: Long?,
    val graphicsKb: Long?,
    val codeKb: Long?,
    val swapKb: Long?,
    val freeKb: Long?,
    val boxLow: Boolean?,
    val onScreen: Boolean,
    /** A quick reading taken while the video plays: what is in memory, without the split by kind. */
    val quick: Boolean = false,
) {
    fun line(): String {
        fun mb(kb: Long?) = kb?.let { (it / 1024).toString() } ?: "?"
        if (quick) {
            val low = when (boxLow) { true -> " LOW"; false -> ""; null -> " (low: ?)" }
            return "    ${secondsOpen / 60}m${(secondsOpen % 60).toString().padStart(2, '0')}s: " +
                "in memory ${mb(totalKb)} · Java ${mb(javaKb)} · native ${mb(nativeKb)} " +
                "· swapped ${mb(swapKb)} · box free ${mb(freeKb)}$low" +
                (if (onScreen) "" else " · background")
        }
        val parts = listOf(javaKb, nativeKb, graphicsKb, codeKb)
        val other = totalKb?.let { total ->
            if (parts.any { it == null }) null else (total - parts.sumOf { it!! }).coerceAtLeast(0)
        }
        val low = when (boxLow) { true -> " LOW"; false -> ""; null -> " (low: ?)" }
        return "    ${secondsOpen / 60}m${(secondsOpen % 60).toString().padStart(2, '0')}s: " +
            "total ${mb(totalKb)} = Java ${mb(javaKb)} + native ${mb(nativeKb)} + graphics ${mb(graphicsKb)} " +
            "+ code ${mb(codeKb)} + other ${mb(other)} · swapped ${mb(swapKb)} · box free ${mb(freeKb)}$low" +
            (if (onScreen) "" else " · background")
    }
}

/**
 * What the app's memory was made of while movies and episodes were open, so a report about Android closing the app can
 * tell what grew, and whether it crept up or jumped. Sizes only: nothing about what was watched.
 * Kept short: the first sample, one in five after that, and the latest ten.
 */
internal class MemoryHistory {
    private var taken = 0
    private var first: MemorySample? = null
    private val spaced = ArrayDeque<MemorySample>()
    private val latest = ArrayDeque<MemorySample>()

    fun add(sample: MemorySample) {
        if (first == null) first = sample
        else if (taken % SPACING == 0) {
            spaced.addLast(sample)
            if (spaced.size > SPACED_KEPT) spaced.removeFirst()
        }
        latest.addLast(sample)
        if (latest.size > LATEST_KEPT) latest.removeFirst()
        taken++
    }

    fun lines(): List<String> =
        (listOfNotNull(first) + spaced + latest).distinct().sortedBy { it.secondsOpen }.map { it.line() }

    companion object {
        const val SPACING = 5
        const val SPACED_KEPT = 24
        const val LATEST_KEPT = 10
    }
}

/**
 * Samples only while a movie or episode is open in Nuvio's player: one as it opens, then one a
 * minute. Changing source or episode keeps the player open, so the history carries straight on.
 * Each sample is saved at once, because an app Android kills gets no chance to save later.
 *
 * Only the one taken as the player opens is split by kind. That split makes Android walk through
 * all of the app's memory, which takes longer the more the player has buffered and holds up the
 * app's other threads meanwhile: once a minute, that showed as a hitch in the video on a slow
 * box. The samples after it read the totals Android already keeps, which costs next to nothing.
 */
internal object MemorySamples {
    private const val TAG = "MemorySamples"
    private const val FILE = "memory_samples.txt"
    private const val PREVIOUS = "memory_samples_previous.txt"
    internal const val EVERY_MS = 60_000L
    internal const val CLOSED = "    (movie or episode closed: nothing is sampled until one opens)"

    fun start(app: Context) {
        rotate(app)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            record(
                open = BackgroundWork.onDemandPlaying,
                sample = { full -> timed(app, full) },
                save = { save(File(app.filesDir, FILE), Process.myPid(), it) },
            )
        }
    }

    /** Sets the last run's samples aside for the report. */
    fun rotate(app: Context) {
        runCatching {
            val previous = File(app.filesDir, PREVIOUS)
            previous.delete()
            File(app.filesDir, FILE).renameTo(previous)
        }
    }

    /** Runs until cancelled; does nothing at all until [open] turns true. */
    suspend fun record(open: Flow<Boolean>, sample: (full: Boolean) -> MemorySample, save: (List<String>) -> Unit) {
        val history = MemoryHistory()
        // Like the freeze checker, this must never be what closes the app.
        fun quietly(step: () -> Unit) {
            try {
                step()
            } catch (_: Throwable) {
            }
        }
        open.distinctUntilChanged().collectLatest { playing ->
            if (!playing) {
                // Says why the lines stop, for a kill that comes later.
                val lines = history.lines()
                if (lines.isNotEmpty()) quietly { save(lines + CLOSED) }
                return@collectLatest
            }
            var full = true
            while (true) {
                quietly {
                    val split = full
                    full = false
                    history.add(sample(split))
                    save(history.lines())
                }
                delay(EVERY_MS)
            }
        }
    }

    /** One sample, with what it cost written to the app's log. */
    private fun timed(app: Context, full: Boolean): MemorySample {
        val started = SystemClock.elapsedRealtimeNanos()
        val processor = SystemClock.currentThreadTimeMillis()
        return (if (full) sample(app) else quickSample(app)).also {
            Log.i(
                TAG,
                (if (full) "full " else "quick ") + "sample took ${(SystemClock.elapsedRealtimeNanos() - started) / 1_000_000} ms " +
                    "(${SystemClock.currentThreadTimeMillis() - processor} ms of processor)",
            )
        }
    }

    /** A size in kB from the text of /proc/self/status ("VmRSS:   123456 kB"), or null when it isn't there. */
    internal fun statusKb(status: String, name: String): Long? =
        status.lineSequence().firstOrNull { it.startsWith("$name:") }
            ?.substringAfter(':')?.trim()?.substringBefore(' ')?.toLongOrNull()

    private fun box(app: Context) = runCatching {
        ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java)!!.getMemoryInfo(it) }
    }.getOrNull()

    private fun onScreen() = runCatching {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }.getOrDefault(false)

    private fun secondsOpen() = (SystemClock.uptimeMillis() - Process.getStartUptimeMillis()) / 1000

    /** Totals Android keeps up to date anyway: nothing here walks through the app's memory. */
    private fun quickSample(app: Context): MemorySample {
        val status = runCatching { File("/proc/self/status").readText() }.getOrNull().orEmpty()
        val box = box(app)
        return MemorySample(
            secondsOpen = secondsOpen(),
            totalKb = statusKb(status, "VmRSS"),
            javaKb = runCatching { Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1024 } }.getOrNull(),
            nativeKb = runCatching { Debug.getNativeHeapAllocatedSize() / 1024 }.getOrNull(),
            graphicsKb = null,
            codeKb = null,
            swapKb = statusKb(status, "VmSwap"),
            freeKb = box?.availMem?.div(1024),
            boxLow = box?.lowMemory,
            onScreen = onScreen(),
            quick = true,
        )
    }

    private fun sample(app: Context): MemorySample {
        val own = runCatching { Debug.MemoryInfo().also { Debug.getMemoryInfo(it) } }.getOrNull()
        fun kb(name: String) = runCatching { own?.getMemoryStat("summary.$name")?.toLongOrNull() }.getOrNull()
        val box = box(app)
        val onScreen = onScreen()
        return MemorySample(
            secondsOpen = secondsOpen(),
            totalKb = kb("total-pss"),
            javaKb = kb("java-heap"),
            nativeKb = kb("native-heap"),
            graphicsKb = kb("graphics"),
            codeKb = kb("code"),
            swapKb = kb("total-swap"),
            freeKb = box?.availMem?.div(1024),
            boxLow = box?.lowMemory,
            onScreen = onScreen,
        )
    }

    fun save(file: File, pid: Int, lines: List<String>) {
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write("$pid\n${lines.joinToString("\n")}".toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (failure: Throwable) {
            atomic.failWrite(stream)
            throw failure
        }
    }

    /** The report's memory section for the run Android closed, whose process was [pid]. */
    fun report(app: Context, pid: Int): String = section(
        runCatching { File(app.filesDir, PREVIOUS).readText() }.getOrNull(), pid,
    )

    fun section(saved: String?, pid: Int): String {
        val lines = saved?.lines().orEmpty()
        if (lines.firstOrNull()?.toIntOrNull() != pid || lines.size < 2) {
            return "Memory during movies and episodes: no samples (taken only while one is open)."
        }
        return "Memory while a movie or episode was open (MB, by time since the app started; ? = couldn't be read):\n" + lines.drop(1).joinToString("\n").trimEnd()
    }
}
