/*
 * Adapted from Nuvio One by zoga2o3-ops and contributors (GPLv3).
 * https://github.com/zoga2o3-ops/Nuvio-One/tree/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicNavidrome.kt
 * 2026-12-16 ghbarker — use per-profile credentials, paging and stable track IDs without tokens.
 * See LICENSE and MEDIA_CREDITS.md.
 */
package com.nuvio.tv.mediaextras

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

internal data class NavidromeConfig(
    val url: String = "",
    val username: String = "",
    val token: String = "",
    val salt: String = ""
) {
    val configured: Boolean
        get() = url.isNotBlank() && username.isNotBlank() && token.isNotBlank() && salt.isNotBlank()
}

internal data class NavidromeAlbum(
    val id: String,
    val name: String,
    val artist: String,
    val coverArt: String?,
    val songCount: Int
)

internal data class NavidromePlaylist(
    val id: String,
    val name: String,
    val owner: String?,
    val songCount: Int,
    val coverArt: String?
)

internal data class NavidromeAlbumDetail(
    val album: NavidromeAlbum,
    val songs: List<Song>
)

internal data class NavidromePlaylistDetail(
    val playlist: NavidromePlaylist,
    val songs: List<Song>
)

/**
 * A small Subsonic API client for Navidrome.
 *
 * Authentication uses Subsonic's token scheme: a random salt is generated once, the token is
 * MD5(password + salt), and only the token + salt are stored. That keeps the password out of
 * preferences and out of the stream URLs.
 */

internal class MusicNavidrome(private val config: NavidromeConfig, private val client: OkHttpClient) {
    private val API_VERSION = "1.16.1"
    private val CLIENT = "NuvioPlusIPTV"

    fun connect(username: String, password: String): NavidromeConfig {
        require(username.isNotBlank() && password.isNotEmpty())
        val salt = newSalt()
        val candidate = NavidromeConfig(config.url, username.trim(), md5(password + salt), salt)
        request(candidate, "ping", emptyMap()).getOrThrow()
        return candidate
    }

    fun albums(offset: Int = 0, limit: Int = 60): Result<List<NavidromeAlbum>> {
        if (!config.configured) return Result.failure(IllegalStateException("Navidrome isn't connected."))
        return request(
            config,
            "getAlbumList2",
            mapOf("type" to "newest", "size" to limit.toString(), "offset" to offset.toString())
        ).map { root ->
            val list = root.optJSONObject("albumList2")?.optJSONArray("album")
            buildList {
                for (i in 0 until (list?.length() ?: 0)) {
                    val item = list?.optJSONObject(i) ?: continue
                    add(
                        NavidromeAlbum(
                            id = item.optString("id"),
                            name = item.optString("name").ifBlank { item.optString("title") },
                            artist = item.optString("artist"),
                            coverArt = item.optString("coverArt").takeIf { it.isNotBlank() },
                            songCount = item.optInt("songCount", 0)
                        )
                    )
                }
            }
        }
    }

    fun playlists(): Result<List<NavidromePlaylist>> {
        if (!config.configured) return Result.failure(IllegalStateException("Navidrome isn't connected."))
        return request(config, "getPlaylists", emptyMap()).map { root ->
            val list = root.optJSONObject("playlists")?.optJSONArray("playlist")
            buildList {
                for (i in 0 until (list?.length() ?: 0)) {
                    val item = list?.optJSONObject(i) ?: continue
                    add(
                        NavidromePlaylist(
                            id = item.optString("id"),
                            name = item.optString("name"),
                            owner = item.optString("owner").takeIf { it.isNotBlank() },
                            songCount = item.optInt("songCount", 0),
                            coverArt = item.optString("coverArt").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }
    }

    fun album(id: String): Result<NavidromeAlbumDetail> {
        if (!config.configured) return Result.failure(IllegalStateException("Navidrome isn't connected."))
        return request(config, "getAlbum", mapOf("id" to id)).map { root ->
            val album = root.optJSONObject("album")
                ?: return@map NavidromeAlbumDetail(
                    album = NavidromeAlbum(id, "", "", null, 0),
                    songs = emptyList()
                )
            val songs = album.optJSONArray("song").toSongs()
            NavidromeAlbumDetail(
                album = NavidromeAlbum(
                    id = album.optString("id", id),
                    name = album.optString("name").ifBlank { album.optString("title") },
                    artist = album.optString("artist"),
                    coverArt = album.optString("coverArt").takeIf { it.isNotBlank() },
                    songCount = songs.size
                ),
                songs = songs
            )
        }
    }

    fun playlist(id: String): Result<NavidromePlaylistDetail> {
        if (!config.configured) return Result.failure(IllegalStateException("Navidrome isn't connected."))
        return request(config, "getPlaylist", mapOf("id" to id)).map { root ->
            val playlist = root.optJSONObject("playlist")
                ?: return@map NavidromePlaylistDetail(
                    playlist = NavidromePlaylist(id, "", null, 0, null),
                    songs = emptyList()
                )
            val songs = playlist.optJSONArray("entry").toSongs()
            NavidromePlaylistDetail(
                playlist = NavidromePlaylist(
                    id = playlist.optString("id", id),
                    name = playlist.optString("name"),
                    owner = playlist.optString("owner").takeIf { it.isNotBlank() },
                    songCount = songs.size,
                    coverArt = playlist.optString("coverArt").takeIf { it.isNotBlank() }
                ),
                songs = songs
            )
        }
    }

    fun stream(id: String): String = apiUrl(config, "stream", mapOf("id" to id, "format" to "raw"))

    private fun request(
        config: NavidromeConfig,
        endpoint: String,
        params: Map<String, String>
    ): Result<JSONObject> = runCatching {
        val url = apiUrl(config, endpoint, params)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "NuvioPlusIPTV")
            .build()
        client.newCall(request).execute().use { response ->
            require(response.isSuccessful) { "Navidrome returned HTTP ${response.code}." }
            val body = response.body.readSmallText()
            val root = JSONObject(body).optJSONObject("subsonic-response")
                ?: error("Navidrome returned an unexpected response.")
            if (root.optString("status") != "ok") {
                val message = root.optJSONObject("error")?.optString("message")
                error(message?.takeIf { it.isNotBlank() } ?: "Navidrome rejected the connection.")
            }
            root
        }
    }

    private fun apiUrl(
        config: NavidromeConfig,
        endpoint: String,
        params: Map<String, String>
    ): String {
        val base = config.url.trimEnd('/')
        val query = linkedMapOf(
            "u" to config.username,
            "t" to config.token,
            "s" to config.salt,
            "v" to API_VERSION,
            "c" to CLIENT,
            "f" to "json"
        ) + params
        val queryString = query.entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        return "$base/rest/$endpoint?$queryString"
    }

    private fun org.json.JSONArray?.toSongs(): List<Song> {
        val songs = mutableListOf<Song>()
        for (i in 0 until (this?.length() ?: 0)) {
            val item = this?.optJSONObject(i) ?: continue
            val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
            val duration = item.optInt("duration", 0)
            songs += Song(
                videoId = "navidrome:$id",
                title = item.optString("title").ifBlank { "Unknown track" },
                artist = item.optString("artist").ifBlank { "Navidrome" },
                thumbnailUrl = null,
                durationText = formatDuration(duration),
                albumId = item.optString("albumId").takeIf { it.isNotBlank() },
                albumName = item.optString("album").takeIf { it.isNotBlank() },
                localUri = "navidrome:$id"
            )
        }
        return songs
    }

    private fun newSalt(): String {
        val bytes = ByteArray(8)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(java.util.Locale.US, "%d:%02d", m, s)
        }
    }
}
