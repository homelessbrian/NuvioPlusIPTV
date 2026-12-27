package com.nuvio.tv.core.vpn

import com.nuvio.vpn.android.VpnHttpClient
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * A video the app's player will play has to be looked up the way it is played: YouTube's video
 * links only work from the address that asked for them. Playback follows the VPN mode, so these
 * lookups do too. Everything else the lookup code does keeps its own connection.
 */
object PlaybackLookupRoute {
    /** Set on the threads that are looking up a video for the player. */
    private val forPlayback = ThreadLocal<Boolean>()

    suspend fun <T> lookUp(block: suspend () -> T): T =
        withContext(forPlayback.asContextElement(true)) { block() }

    /** Passes the current lookup on to work started in a scope of its own. */
    fun carry(): CoroutineContext = forPlayback.asContextElement(forPlayback.get() == true)

    /** Never falls back to the normal connection: with the VPN unavailable this throws. */
    fun client(base: OkHttpClient): OkHttpClient =
        if (forPlayback.get() == true) VpnHttpClient.wrap(base).routedClient() else base
}
