/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.pow

/** The player's own volume covers 0 dB and quieter; it can't go above 1. */
internal fun nuTubePlayerVolume(offsetDb: Int): Float = 10.0.pow(offsetDb.coerceAtMost(0) / 20.0).toFloat()

/** The gain above normal volume, in millibels. */
internal fun nuTubeBoostMillibels(offsetDb: Int): Int = offsetDb.coerceAtLeast(0) * 100

/**
 * Sets how loud NuTube plays. A louder choice needs an audio effect, which is returned so it can be
 * released with the player. Devices that can't make one play at normal volume.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun applyNuTubeVolume(context: Context, player: ExoPlayer, offsetDb: Int): LoudnessEnhancer? {
    player.volume = nuTubePlayerVolume(offsetDb)
    val gain = nuTubeBoostMillibels(offsetDb)
    if (gain == 0) return null
    var effect: LoudnessEnhancer? = null
    return try {
        // Our own session id, so it is known before the audio output opens.
        val session = (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).generateAudioSessionId()
        if (session == AudioManager.ERROR) return null
        player.setAudioSessionId(session)
        LoudnessEnhancer(session).also {
            effect = it
            it.setTargetGain(gain)
            it.enabled = true
        }
    } catch (e: RuntimeException) {
        Log.w("NuTubeVolume", "couldn't raise the volume", e)
        effect?.release()
        null
    }
}
