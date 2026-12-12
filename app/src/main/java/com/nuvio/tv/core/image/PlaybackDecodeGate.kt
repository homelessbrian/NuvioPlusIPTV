package com.nuvio.tv.core.image

import coil3.intercept.Interceptor
import coil3.request.ImageResult
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * While a video plays (the Live TV / Sports player is open) pictures are fetched and decoded one at a time, so the stream keeps
 * the network and the decoder to itself. Off otherwise: requests run in parallel as before. Switched by MuiPlayer.
 */
class PlaybackDecodeGate : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult =
        if (playing) one.withPermit { chain.proceed() } else chain.proceed()

    companion object {
        @Volatile var playing: Boolean = false
        private val one = Semaphore(1)
    }
}
