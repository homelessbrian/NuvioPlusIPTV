@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player.openings

import androidx.media3.common.Format
import com.nuvio.tv.openings.SoundPrints
import com.nuvio.tv.ui.screens.player.audiosync.AudioSyncDecoder
import com.nuvio.tv.ui.screens.player.audiosync.PcmAnalyzer
import com.nuvio.tv.ui.screens.player.audiosync.ResampleKernel
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Basis
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.coroutines.CompletableDeferred

/** Listens to one part of an episode, on the background thread of a decoder of its own. */
internal class OpeningEar(
    episode: Int,
    onFound: (OpeningEar, HeardOpening, Basis) -> Unit,
    /** Everything there was to hear was heard. */
    private val onHeardAll: (OpeningEar) -> Unit,
) {
    private val listener = OpeningListener(episode) { opening, basis -> onFound(this, opening, basis) }
    private val decoder = AudioSyncDecoder(Resampler(), Resampler(), favoursSpeech = false)

    /** In seconds of the episode. */
    @Volatile private var part = 0.0..-1.0
    @Volatile private var heardUntil = 0.0
    @Volatile private var hearsLoaded = false

    @Volatile
    var isFinished = false
        private set

    val heardEnd: Double? get() = listener.heardEnd
    val isOfOtherEpisodes: Boolean get() = listener.isOfOtherEpisodes

    /** With a little more than the part: the opening may end later than in the other episodes. */
    val hasHeardAll: Boolean get() = heardUntil >= part.endInclusive + MARGIN

    fun listen(part: ClosedFloatingPointRange<Double>) {
        this.part = part
    }

    fun wants(timeUs: Long): Boolean = !isFinished && timeUs / 1e6 >= part.start && timeUs / 1e6 < part.endInclusive + MARGIN + 1

    /** Whether anything after that is still to be heard, soon. */
    fun wantsFrom(seconds: Double): Boolean = !isFinished && seconds < part.endInclusive + MARGIN + 5 && seconds > part.start - AHEAD

    /** What the player has loaded. */
    fun offer(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) {
        if (!decoder.accepts(format)) return
        hearsLoaded = true
        decoder.offer(format, timeUs, data, offset, size)
    }

    /** Only what can't be heard as it is loaded. */
    fun needsPlayback(format: Format?): Boolean = !hearsLoaded || format != null && !decoder.accepts(format)

    /** What is playing. */
    fun offer(mono: FloatArray, frames: Int, sampleRate: Int, timeUs: Long) = decoder.offerPlaybackPcm(mono, frames, sampleRate, timeUs)

    fun onDiscontinuity() = decoder.discontinuity()

    fun add(others: List<HeardEpisode>, areReady: Boolean = false) {
        if (others.isNotEmpty() && !isFinished) decoder.afterwards { listener.add(others, areReady) }
    }

    /** [onFound] comes on the ear's thread. */
    fun listenForRecap(sounds: List<HeardEpisode>, onFound: (HeardOpening) -> Unit) {
        if (sounds.isNotEmpty() && !isFinished) decoder.afterwards { listener.listenForRecap(sounds, onFound) }
    }

    /** What was found isn't it. */
    fun forget() = decoder.afterwards { listener.forgetOpening() }

    suspend fun <T> ask(question: (OpeningListener) -> T): T {
        val answer = CompletableDeferred<T>()
        decoder.afterwards { answer.complete(question(listener)) }
        return answer.await()
    }

    /** What is still to be decoded is left out. [then] comes on the ear's thread. */
    fun finish(then: (OpeningListener) -> Unit = {}) {
        if (isFinished) return
        isFinished = true
        decoder.discontinuity()
        decoder.afterwards {
            then(listener)
            listener.close()
            decoder.release()
        }
    }

    private inner class Resampler : PcmAnalyzer {
        private var isRunning = false
        private var startUs = 0L
        private var received = 0L
        private var rate = 0
        private var kernel: ResampleKernel? = null
        private var history = FloatArray(0)
        private var historyLength = 0
        private var historyStart = 0L
        private var nextOutput = 0.0
        private var made = 0L
        private val chunk = FloatArray(SoundPrints.SAMPLE_RATE / 10)

        override var starts = 0L
            private set
        override val lastStartReason get() = "sound begins or jumps"

        override fun reset() {
            isRunning = false
        }

        override fun accept(samples: FloatArray, count: Int, sampleRate: Int, timeUs: Long) {
            if (isFinished || count <= 0 || sampleRate <= 0) return
            if (!isRunning || sampleRate != rate || abs(startUs + received * 1_000_000 / rate - timeUs) > JUMP_US) begin(sampleRate, timeUs)
            if (history.size < historyLength + count) history = history.copyOf(maxOf(historyLength + count, history.size * 2, 8_192))
            samples.copyInto(history, historyLength, 0, count)
            historyLength += count
            received += count
            resample()
            val hadAll = hasHeardAll
            heardUntil = listener.heardUntil
            if (!hadAll && hasHeardAll) onHeardAll(this@OpeningEar)
        }

        private fun begin(sampleRate: Int, timeUs: Long) {
            starts++
            if (rate != sampleRate || kernel == null) kernel = ResampleKernel.create(sampleRate, SoundPrints.SAMPLE_RATE)
            rate = sampleRate
            startUs = timeUs
            received = 0
            historyLength = 0
            historyStart = 0
            nextOutput = 0.0
            made = 0
            isRunning = true
        }

        private fun resample() {
            val kernel = kernel ?: return
            val step = rate.toDouble() / SoundPrints.SAMPLE_RATE
            var filled = 0
            fun hear() {
                if (filled == 0) return
                listener.hear(chunk, filled, startUs / 1e6 + made.toDouble() / SoundPrints.SAMPLE_RATE)
                made += filled
                filled = 0
            }
            while (floor(nextOutput).toLong() + kernel.halfWidth < historyStart + historyLength) {
                chunk[filled++] = kernel.interpolate(history, historyStart, historyLength, nextOutput)
                nextOutput += step
                if (filled == chunk.size) hear()
            }
            hear()
            val drop = (floor(nextOutput).toLong() - kernel.halfWidth - 1 - historyStart).coerceIn(0L, historyLength.toLong()).toInt()
            if (drop > 0) {
                history.copyInto(history, 0, drop, historyLength)
                historyLength -= drop
                historyStart += drop
            }
        }
    }

    private companion object {
        /** Seconds past the part's end. */
        const val MARGIN = 15.0
        const val AHEAD = 60.0
        const val JUMP_US = 40_000L
    }
}
