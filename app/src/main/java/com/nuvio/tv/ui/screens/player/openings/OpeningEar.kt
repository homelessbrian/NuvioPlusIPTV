@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player.openings

import androidx.media3.common.Format
import com.nuvio.tv.ui.screens.player.audiosync.AudioSyncDecoder
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Basis
import kotlinx.coroutines.CompletableDeferred

/** Listens to one part of an episode, on the background thread of a decoder of its own. */
internal class OpeningEar(
    episode: Int,
    onFound: (OpeningEar, HeardOpening, Basis) -> Unit,
    /** Everything there was to hear was heard. */
    private val onHeardAll: (OpeningEar) -> Unit,
    /** The file's last seconds were heard; some of them may still come. Called once. */
    private val onNearEnd: (OpeningEar) -> Unit,
) {
    private val listener = OpeningListener(episode) { opening, basis -> onFound(this, opening, basis) }
    private val decoder = AudioSyncDecoder(SoundResampler(::hear), SoundResampler(::hear), favoursSpeech = false)

    /** In seconds of the episode. */
    @Volatile private var part = 0.0..-1.0
    @Volatile private var heardUntil = 0.0
    @Volatile private var hearsLoaded = false

    /** How long the episode is, once that is known. */
    @Volatile var duration = 0.0
    private val isNearEnd get() = duration > 0 && heardUntil >= duration - OpeningMatcher.NEAR_END
    private var wasNearEnd = false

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

    /** The viewer said it's none of these. */
    fun refuse(places: List<HeardOpening>) {
        if (!isFinished) decoder.afterwards { listener.refuse(places) }
    }

    /** The file is over: what goes on until then ends with it. */
    fun over() {
        if (!isFinished) decoder.afterwards { listener.over() }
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
            if (isNearEnd) listener.over()
            listener.duration = duration.takeIf { it > 0 }
            then(listener)
            listener.close()
            decoder.release()
        }
    }

    private fun hear(samples: FloatArray, count: Int, seconds: Double) {
        if (isFinished) return
        listener.hear(samples, count, seconds)
        val hadAll = hasHeardAll
        heardUntil = listener.heardUntil
        if (!hadAll && hasHeardAll) onHeardAll(this)
        if (isNearEnd && !wasNearEnd) {
            wasNearEnd = true
            onNearEnd(this)
        }
    }

    private companion object {
        /** Seconds past the part's end. */
        const val MARGIN = 15.0
        const val AHEAD = 60.0
    }
}
