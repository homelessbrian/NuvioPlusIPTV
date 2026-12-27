package com.nuvio.tv.livetv.thumbs

import android.content.Context
import com.nuvio.vpn.android.VpnPlaybackProtection
import java.util.concurrent.TimeUnit

/**
 * How seek thumbnails may read a link: the way the video player reads it. Neither thumbnail reader
 * goes through the app's VPN routing by itself, so in the VPN's HTTP modes the fast reader is given
 * the same local proxy the native player uses, and Android's reader, which can't be given one, is
 * handed the data through [RoutedMediaData]. In Full app mode the tunnel carries both, once it is up.
 */
internal class ThumbRoute private constructor(
    private val lease: VpnPlaybackProtection.NativeProxy?,
    private val revision: Long,
) : AutoCloseable {
    /** The proxy the fast reader must use; null when the link is read directly (VPN off or Full app). */
    val proxy: String? get() = lease?.address()

    /** False once the VPN settings have changed: a new route is needed. */
    val current: Boolean get() = revision == VpnPlaybackProtection.settingsRevision()

    override fun close() {
        lease?.close()
    }

    companion object {
        /** Null when the VPN is on and can't be had: the link is then not read at all. Not on the main thread. */
        fun open(context: Context, url: String): ThumbRoute? = try {
            val revision = VpnPlaybackProtection.settingsRevision()
            VpnPlaybackProtection.beforeRequest(url)
            ThumbRoute(VpnPlaybackProtection.proxyForNativePlayer(context).get(35, TimeUnit.SECONDS), revision)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (_: Exception) {
            null
        }
    }
}
