package com.nuvio.tv.ui.screens.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * The onn 4K Pro's playback counter can step back while it plays DTS as is. The player takes any step back for a full
 * 32-bit round of the counter, so it believes the sound is hours ahead and the picture stalls. DTS on that box gets a
 * track that hides such steps; everything else keeps the player's own.
 */
internal val OnnDtsAudioTrackProvider = DefaultAudioSink.AudioTrackProvider { config, attributes, sessionId, context ->
    if (playsDtsAsIs(config)) {
        SteadyDtsTrack(config, attributes.audioAttributesV21.audioAttributes, sessionId)
    } else {
        DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config, attributes, sessionId, context)
    }
}

private fun playsDtsAsIs(config: AudioSink.AudioTrackConfig): Boolean =
    config.encoding == AudioFormat.ENCODING_DTS && !config.tunneling && !config.offload

private class SteadyDtsTrack(config: AudioSink.AudioTrackConfig, attributes: AudioAttributes, sessionId: Int) : AudioTrack(
    attributes,
    Util.getAudioFormat(config.sampleRate, config.channelConfig, config.encoding),
    config.bufferSize,
    MODE_STREAM,
    sessionId
) {
    private val counter = SteadyPlaybackCounter(config.sampleRate, System.nanoTime())
    private val hardware = AudioTimestamp()

    override fun getPlaybackHeadPosition(): Int {
        val now = System.nanoTime()
        if (!counter.offer(super.getPlaybackHeadPosition(), now) && getTimestamp(hardware)) {
            counter.offerHardware(hardware.framePosition, hardware.nanoTime, now)
        }
        return counter.frames
    }

    override fun flush() {
        super.flush()
        counter.restart(System.nanoTime())
    }

    override fun stop() {
        super.stop()
        counter.restart(System.nanoTime())
    }
}

/** Counts frames forward only, and never faster than the sound can have played. */
internal class SteadyPlaybackCounter(private val sampleRate: Int, nowNs: Long) {
    var frames = 0
        private set
    private var startedNs = nowNs
    private var movedNs = nowNs

    fun restart(nowNs: Long) {
        frames = 0
        startedNs = nowNs
        movedNs = nowNs
    }

    /** False when [reading] can't be right, or hasn't moved for a while: the hardware's own clock is then asked. */
    fun offer(reading: Int, nowNs: Long): Boolean {
        // Subtracting this way also gets the counter's real 32-bit round right.
        val step = reading - frames
        if (step == 0) return nowNs - movedNs < SLACK_NS
        val most = (nowNs - movedNs + SLACK_NS) * sampleRate / 1_000_000_000L
        if (step < 0 || step > most) return false
        frames = reading
        movedNs = nowNs
        return true
    }

    /** Only a reading from this run, and a fresh one, counts. */
    fun offerHardware(position: Long, readNs: Long, nowNs: Long) {
        if (position >= 0L && readNs >= startedNs && nowNs - readNs in 0L..SLACK_NS) offer(position.toInt(), nowNs)
    }

    private companion object {
        /** The hardware reports in bursts. */
        const val SLACK_NS = 250_000_000L
    }
}
