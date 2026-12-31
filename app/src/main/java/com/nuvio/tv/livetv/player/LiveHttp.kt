package com.nuvio.tv.livetv.player

import java.net.HttpURLConnection
import java.net.URL
import com.nuvio.tv.livetv.stalker.StalkerMediaPolicy

/**
 * Opens a provider link for recording, following redirects all the way, including between
 * http and https and to other servers (Android's built-in following stops at those, so a
 * provider that sends you on to its stream server answered "HTTP 302" and nothing was recorded).
 */
object LiveHttp {
    /** The connection after the last redirect (its [HttpURLConnection.getURL] is where it ended up). */
    fun open(url: String, headers: Map<String, String>, readTimeoutMs: Int = 20_000, policy: StalkerMediaPolicy? = null): HttpURLConnection =
        openObserved(url, headers, readTimeoutMs, policy, null)

    internal fun openObserved(
        url: String, headers: Map<String, String>, readTimeoutMs: Int, policy: StalkerMediaPolicy?,
        opening: ((HttpURLConnection) -> Unit)?,
    ): HttpURLConnection {
        var current = url
        var secureContext = URL(url).protocol.equals("https", true)
        var hops = 0
        // The DNS setting: Cloudflare/Google always, "System" only after the normal lookup can't find the server.
        var ownLookup = LiveDns.chosen()
        while (true) {
            val requestHeaders = if (policy == null) headers else StalkerMediaPolicy.withoutPortalHeaders(headers) + policy.headersFor(current, secureContext)
            val c = if (ownLookup) com.nuvio.vpn.android.VpnHttpClient.openConnectionWith(URL(current), LiveDns.client)
                else com.nuvio.vpn.android.VpnHttpClient.openConnection(URL(current))
            policy?.observe(c)
            c.connectTimeout = 15_000
            c.readTimeout = readTimeoutMs
            c.instanceFollowRedirects = false
            requestHeaders.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (requestHeaders.keys.none { it.equals("User-Agent", true) }) {
                c.setRequestProperty("User-Agent", com.nuvio.tv.livetv.data.LiveTvRepository.DEFAULT_UA)
            }
            val code = try {
                opening?.invoke(c)
                c.responseCode
            } catch (notFound: java.net.UnknownHostException) {
                if (ownLookup) {
                    if (opening != null) c.disconnect()
                    throw notFound
                }
                c.disconnect()
                ownLookup = true
                continue
            } catch (failure: java.io.IOException) {
                if (opening != null) c.disconnect()
                throw failure
            }
            if (code in setOf(301, 302, 303, 307, 308) && hops < 8) {
                val location = c.getHeaderField("Location")
                c.disconnect()
                if (location.isNullOrBlank()) throw java.io.IOException("The provider sent an invalid stream redirect.")
                current = runCatching { URL(URL(current), location).toString() }.getOrDefault(location)
                if (URL(current).protocol.equals("https", true)) secureContext = true
                hops++
                continue
            }
            return c
        }
    }

    /** The text at [url], and where it was really served from (for links relative to it). */
    fun fetch(url: String, headers: Map<String, String>, policy: StalkerMediaPolicy? = null): Pair<String, String> {
        val c = open(url, headers, policy = policy)
        return try { c.inputStream.use { readPlaylistText(it) } to c.url.toString() }
        finally { c.disconnect() }
    }

    /**
     * A playlist's text, given up at once when the answer isn't a playlist or is far too big. A link
     * that looks like HLS can send a plain, never-ending stream: reading that whole filled the
     * memory until the app closed, and nothing could stop it.
     */
    fun readPlaylistText(input: java.io.InputStream): String =
        // Buffered: the check of the first bytes reads them one at a time.
        HlsRepair.readPlaylist(java.io.BufferedInputStream(input))?.toString(Charsets.UTF_8)
            ?: throw java.io.IOException("The provider did not send a playlist.")
}
