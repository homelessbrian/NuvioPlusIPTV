package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.PlaylistSource
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/** A provider login can be imported more than once, including as both Xtream and M3U. */
internal data class PlaylistAccountKey(
    private val host: String,
    private val nonDefaultPort: Int?,
    private val panelPath: String,
    private val username: String,
) {
    override fun toString(): String = "PlaylistAccountKey"
}

internal data class PlaylistConnectionUsage(
    val activeConnections: Int,
    val maxConnections: Int,
    val checkedAtMs: Long,
)

internal class PlaylistAccountLogin(
    private val server: HttpUrl,
    private val username: String,
    private val password: String,
) {
    val key = PlaylistAccountKey(
        server.host,
        server.port.takeUnless { it == HttpUrl.defaultPort(server.scheme) },
        server.encodedPath.trimEnd('/'),
        username,
    )

    fun statusUrl(): HttpUrl = server.newBuilder()
        .addPathSegment("player_api.php")
        .addQueryParameter("username", username)
        .addQueryParameter("password", password)
        .build()

    override fun toString(): String = "PlaylistAccountLogin"
}

internal fun PlaylistSource.playlistAccountKey(): PlaylistAccountKey? = playlistAccountLogin()?.key

internal fun PlaylistSource.playlistAccountLogin(): PlaylistAccountLogin? {
    val credentials = try {
        if (isXtream) Triple(xtreamBase(), xtreamUsername.trim(), xtreamPassword.trim()) else m3uLogin
    } catch (_: IllegalArgumentException) {
        null
    } ?: return null
    val (base, username, password) = credentials
    val server = base.trimEnd('/').toHttpUrlOrNull() ?: return null
    if (server.query != null || server.fragment != null) return null
    if (server.encodedUsername.isNotEmpty() || server.encodedPassword.isNotEmpty()) return null
    if (username.isBlank() || password.isBlank()) return null
    return PlaylistAccountLogin(server, username, password)
}

internal fun JSONObject.connectionCount(field: String): Int? =
    optString(field).toIntOrNull()

internal fun playlistConnectionUsage(userInfo: JSONObject, checkedAtMs: Long): PlaylistConnectionUsage? {
    val auth = userInfo.optString("auth")
    if (auth == "0" || auth == "false") return null
    val active = userInfo.connectionCount("active_cons")?.takeIf { it >= 0 } ?: return null
    val limit = userInfo.connectionCount("max_connections")?.takeIf { it > 0 } ?: return null
    return PlaylistConnectionUsage(active, limit, checkedAtMs)
}
