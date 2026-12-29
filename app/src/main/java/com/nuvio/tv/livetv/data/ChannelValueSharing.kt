package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.CatchupInfo

/**
 * One copy of the values that repeat down a channel list. A playlist names its few hundred
 * groups, its catch-up settings and its request headers on every one of its channels, and each
 * channel used to keep its own copy of them for as long as the app ran.
 *
 * Used while a list is being read and let go straight after; the channels keep the shared
 * copies. Values that turn out not to repeat (a catch-up link per channel) are passed through
 * once [limit] different ones have been seen, so this never grows with the playlist.
 */
internal class ChannelValueSharing(private val limit: Int = 4096) {
    private val texts = HashMap<String, String>()
    private val headerSets = HashMap<Map<String, String>, Map<String, String>>()
    private val catchups = HashMap<CatchupInfo, CatchupInfo>()
    private val groupIds = HashMap<String, HashMap<String, String>>()

    fun text(value: String): String = shared(texts, value)

    /** The channel's own name when the playlist's "tvg-name" only repeats it. */
    fun tvgName(name: String, tvgName: String?): String? = if (tvgName == name) name else tvgName

    fun headers(value: Map<String, String>): Map<String, String> =
        if (value.isEmpty()) emptyMap() else shared(headerSets, value)

    fun catchup(value: CatchupInfo?): CatchupInfo? = value?.let { shared(catchups, it) }

    /** "playlist::group", built once for each group instead of once for each channel. */
    fun groupId(playlistId: String, group: String): String {
        val ofPlaylist = groupIds.getOrPut(playlistId) { HashMap() }
        ofPlaylist[group]?.let { return it }
        val id = "$playlistId::$group"
        if (ofPlaylist.size < limit) ofPlaylist[group] = id
        return id
    }

    private fun <T : Any> shared(seen: HashMap<T, T>, value: T): T {
        seen[value]?.let { return it }
        if (seen.size < limit) seen[value] = value
        return value
    }
}
