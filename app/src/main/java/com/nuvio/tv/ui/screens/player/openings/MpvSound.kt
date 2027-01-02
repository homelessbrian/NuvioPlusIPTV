@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player.openings

import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import com.nuvio.tv.ui.screens.player.audiosync.AudioSampleSink
import com.nuvio.tv.ui.screens.player.audiosync.AudioSyncExtractorsFactory
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What [MpvSound] needs of mpv. Called on the main thread. */
internal interface MpvRecorder {
    /** mpv's `stream-record`: what it loads is also written there. Null ends it. */
    fun recordTo(path: String?)

    /** How far mpv has loaded, in seconds of the episode. Null while it isn't at this file. */
    fun loadedUntil(): Double?

    fun hasLoadedAll(): Boolean

    fun position(): Double
}

/**
 * The sound mpv has loaded. mpv plays it outside the app, but it can write whatever it loads to a file as well,
 * ahead of playback and without loading anything twice. That file is a pipe here. mpv counts the time in it from
 * where the recording began, so [MpvSoundClock] tells where in the episode that is.
 *
 * Main thread, except for the samples.
 */
internal class MpvSound(
    private val directory: File,
    private val recorder: MpvRecorder,
    private val scope: CoroutineScope,
    startsAtBeginning: Boolean,
    private val listener: AudioSampleSink,
    /** Whether anything from there on is still to be heard. */
    private val wants: (from: Double) -> Boolean,
) {
    private var recording: Recording? = null
    private var isHopeless = false
    private var withoutSound = 0
    private var silentChecks = 0
    private var loadedBefore = 0.0

    /** For mpv to record to from the file's first packet on. */
    val path: String? get() = recording?.pipe?.path

    init {
        begin(startsAtBeginning)
        scope.launch {
            while (isActive) {
                delay(CHECK_MS)
                check()
            }
        }
    }

    /** Before mpv goes there. What it has loaded already it doesn't record again. */
    fun onSeek(seconds: Double) {
        if (seconds < recorder.position() || seconds >= (recorder.loadedUntil() ?: 0.0)) end()
    }

    fun stop() = end()

    private fun begin(isAtBeginning: Boolean): Recording? {
        val clock = MpvSoundClock(isAtBeginning)
        val samples = Samples(clock)
        val pipe = runCatching { MpvSoundPipe(directory, samples).also { it.start(::ended) } }.getOrElse {
            Log.w(TAG, "No pipe for mpv's sound: ${it.message}")
            isHopeless = true
            return null
        }
        silentChecks = 0
        return Recording(pipe, samples, clock).also { recording = it }
    }

    /** [check] begins another one if there is still something to hear. */
    private fun end() {
        val ending = recording ?: return
        recording = null
        ending.samples.isOver = true
        recorder.recordTo(null)
        ending.pipe.close()
    }

    private fun check() {
        val loaded = recorder.loadedUntil() ?: return
        if (isHopeless) return
        val hasLoadedMore = loaded != loadedBefore
        loadedBefore = loaded
        val current = recording
        if (current == null) {
            if (recorder.hasLoadedAll() || !wants(loaded)) return
            // Where it goes on isn't known until mpv has loaded something.
            listener.onDiscontinuity()
            begin(isAtBeginning = false)?.let { recorder.recordTo(it.pipe.path) }
            return
        }
        // Read before mpv is asked again, so what was heard is never ahead of what was loaded.
        val heard = current.clock.heardUntil
        if (heard > 0) {
            val isThere = current.clock.check(heard, recorder.loadedUntil() ?: return, System.nanoTime() / 1e9)
            if (!isThere || !wants((current.clock.start ?: return) + heard)) end()
        } else if (hasLoadedMore && ++silentChecks >= SILENT_CHECKS) {
            failed()
        }
    }

    /** mpv has closed it: another audio track plays, or the file is over. */
    private fun ended(pipe: MpvSoundPipe) {
        scope.launch { if (pipe === recording?.pipe) if (pipe.hadSound) end() else failed() }
    }

    /** It can't be recorded or not read, or it was too late for this file. */
    private fun failed() {
        isHopeless = ++withoutSound >= TRIES
        end()
    }

    private inner class Recording(val pipe: MpvSoundPipe, val samples: Samples, val clock: MpvSoundClock)

    /** What is heard before its time is known waits for it. */
    private inner class Samples(private val clock: MpvSoundClock) : AudioSampleSink {
        private val waiting = ArrayDeque<Waiting>()
        private var waitingBytes = 0

        /** mpv may be somewhere else already. */
        @Volatile
        var isOver = false

        override fun wantsSamples(format: Format) = !isOver && listener.wantsSamples(format)

        override fun onSample(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) {
            if (isOver) return
            clock.heardUntil = timeUs / 1e6
            val startUs = clock.start?.let { (it * 1e6).toLong() }
            if (startUs == null) {
                if (waitingBytes + size > MAX_WAITING_BYTES) return
                waiting += Waiting(format, timeUs, data.copyOfRange(offset, offset + size))
                waitingBytes += size
                return
            }
            while (waiting.isNotEmpty()) waiting.removeFirst().let { listener.onSample(it.format, startUs + it.timeUs, it.bytes, 0, it.bytes.size) }
            waitingBytes = 0
            listener.onSample(format, startUs + timeUs, data, offset, size)
        }

        override fun onDiscontinuity() = Unit
    }

    private class Waiting(val format: Format, val timeUs: Long, val bytes: ByteArray)

    private companion object {
        const val TAG = "OpeningSound"
        const val CHECK_MS = 250L
        const val TRIES = 3
        const val SILENT_CHECKS = 20
        const val MAX_WAITING_BYTES = 6 * 1024 * 1024
    }
}

/**
 * Where in the episode a recording of mpv's began. It writes no more than a moment after it has loaded something, so
 * that is how far it has loaded less how far the recording goes, once it doesn't load at full speed any more.
 */
internal class MpvSoundClock(startsAtBeginning: Boolean) {
    /** In seconds of the episode; null until it is known. */
    @Volatile
    var start: Double? = if (startsAtBeginning) 0.0 else null
        private set

    /** In seconds of the recording. */
    @Volatile
    var heardUntil = 0.0

    private val seen = ArrayDeque<Seen>()
    private var wrong = 0

    /** False when the recording went on somewhere else meanwhile. */
    fun check(heard: Double, loaded: Double, now: Double): Boolean {
        if (heard <= 0) return true
        val told = loaded - heard
        start?.let { start ->
            wrong = if (told < start - 1 || told > start + LONGEST_DELAY) wrong + 1 else 0
            return wrong < WRONG_CHECKS
        }
        seen += Seen(now, loaded, told)
        while (seen.last().at - seen.first().at > STRETCH) seen.removeFirst()
        val (first, last) = seen.first() to seen.last()
        if (seen.size < FEWEST_CHECKS || last.loaded - first.loaded > (last.at - first.at) * FASTEST) return true
        start = maxOf(0.0, seen.minOf { it.told })
        return true
    }

    private data class Seen(val at: Double, val loaded: Double, val told: Double)

    private companion object {
        const val STRETCH = 1.5
        const val FEWEST_CHECKS = 5
        /** Seconds of the episode loaded in one, at most: twice as fast as it plays, and mpv loads in batches. */
        const val FASTEST = 4.0
        const val LONGEST_DELAY = 6.0
        const val WRONG_CHECKS = 3
    }
}

/**
 * A pipe mpv writes to as if it were a Matroska file. mpv stands still while the pipe is full, so it is read to its end
 * whatever happens, and it is gone before anybody stops reading: mpv would wait for a reader, or fill the disk.
 */
internal class MpvSoundPipe(directory: File, private val sink: AudioSampleSink) : Closeable {
    private val folder = File(directory, "mpv-${count.incrementAndGet()}")
    private val file = File(folder, "sound.mkv")

    /** Without a writer the reader would be at the end. This is one until mpv is. */
    private var holder: FileDescriptor?
    private var isRead = false

    val path: String get() = file.path

    @Volatile
    var hadSound = false
        private set

    init {
        folder.deleteRecursively()
        check(folder.mkdirs()) { "No folder" }
        Os.mkfifo(file.path, OsConstants.S_IRUSR or OsConstants.S_IWUSR)
        holder = Os.open(file.path, OsConstants.O_RDWR, 0)
    }

    fun start(onEnd: (MpvSoundPipe) -> Unit) {
        val input = FileInputStream(file)
        isRead = true
        thread(name = "MpvSound", isDaemon = true) {
            input.use {
                val stream = BufferedInputStream(it, BUFFER_BYTES)
                runCatching {
                    stream.mark(1)
                    if (stream.read() >= 0) {
                        close()
                        stream.reset()
                        readMatroskaSound(stream, Counting())
                    }
                }.onFailure { error -> Log.w(TAG, "mpv's sound can't be read: ${error.message}") }
                val rest = ByteArray(BUFFER_BYTES)
                while (runCatching { stream.read(rest) }.getOrDefault(-1) >= 0) Unit
            }
            onEnd(this)
        }
    }

    /** mpv can't open it any more. If it has, it is read until mpv closes it. */
    @Synchronized
    override fun close() {
        file.delete()
        folder.delete()
        holder?.let { runCatching { Os.close(it) } }
        holder = null
    }

    private inner class Counting : AudioSampleSink by sink {
        override fun onSample(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) {
            hadSound = true
            sink.onSample(format, timeUs, data, offset, size)
        }
    }

    private companion object {
        const val TAG = "OpeningSound"
        const val BUFFER_BYTES = 256 * 1024
        val count = AtomicInteger()
    }
}

/** Hands on the audio samples of a Matroska file that is still being written. */
internal fun readMatroskaSound(stream: InputStream, sink: AudioSampleSink) =
    readSound(stream, MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED, MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES), sink)

/** Hands on the audio samples of a whole file, from its beginning to its end. */
internal fun readSound(stream: InputStream, file: Extractor, sink: AudioSampleSink) {
    val extractor = AudioSyncExtractorsFactory(ExtractorsFactory { arrayOf(file) }, sink).createExtractors().single()
    extractor.init(object : ExtractorOutput {
        override fun track(id: Int, type: Int) = DiscardingTrackOutput()
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) = Unit
    })
    val reader = DataReader { buffer, offset, length -> if (length == 0) 0 else stream.read(buffer, offset, length).let { if (it < 0) C.RESULT_END_OF_INPUT else it } }
    val input = DefaultExtractorInput(reader, 0, C.LENGTH_UNSET.toLong())
    val position = PositionHolder()
    while (extractor.read(input, position) == Extractor.RESULT_CONTINUE) Unit
    extractor.release()
}
