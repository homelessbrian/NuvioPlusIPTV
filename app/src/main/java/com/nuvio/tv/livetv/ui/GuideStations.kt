package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.BackupOrder
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings

/** Built from provider names before display renames. Only feeds with a confirmed sibling are retained. */
class GuideStations private constructor(
    private val feeds: Map<String, Feed>,
    internal val families: ChannelFamilies,
    private val order: Map<String, Int>,
) {
    // Compact per-feed index contributed by ghbarker (2026) for Nuvio + IPTV.
    private class Feed(val station: String)

    /** A copied channel (see [ChannelPlacement]) belongs to the station of its original. */
    private fun feedOf(key: String): Feed? = feeds[key] ?: if (ChannelPlacement.isPlacement(key)) feeds[ChannelPlacement.baseKeyOf(key)] else null

    fun station(key: String) = feedOf(key)?.station ?: key

    private fun rank(key: String) = order[key] ?: order[ChannelPlacement.baseKeyOf(key)] ?: Int.MAX_VALUE

    /** Every copy of this channel, other countries included, in Channel Order. */
    internal fun backups(key: String): List<LiveChannel>? =
        families.members(ChannelPlacement.baseKeyOf(key))?.map { it.channel }?.sortedBy { rank(it.key) }

    /** Choose only from this group's eligible feeds. The station stays at its first row position. */
    internal fun rows(channels: List<LiveChannel>): GuideStationRows {
        if (feeds.isEmpty() || channels.isEmpty()) return GuideStationRows(channels, emptyMap(), emptyMap())
        val positions = HashMap<String, Int>()
        val members = HashMap<String, MutableList<LiveChannel>>()
        val rows = ArrayList<LiveChannel>(channels.size)
        for (channel in channels) {
            val feed = feedOf(channel.key)
            val previous = feed?.let { positions.putIfAbsent(it.station, rows.size) }
            if (feed == null || previous == null) {
                rows.add(channel)
                continue
            }
            // The first feed is already in rows. Only allocate an alternatives list on the second.
            val current = rows[previous]
            members.getOrPut(feed.station) { arrayListOf(current) }.add(channel)
            if (rank(channel.key) < rank(current.key)) rows[previous] = channel
        }
        for (group in members.values) group.sortBy { rank(it.key) }
        return GuideStationRows(if (rows.size == channels.size) channels else rows,
            positions.mapValues { rows[it.value].key }, members)
    }

    companion object {
        private const val CACHE_MIN_CHANNELS = 1_000

        internal fun prime(channels: List<LiveChannel>, cache: java.io.File, active: () -> Boolean) {
            if (channels.size < CACHE_MIN_CHANNELS || cache.isFile || !active()) return
            GuideStationCache.groups(cache, channels) { rows ->
                ChannelFamilies.match(rows) { if (!active()) return }.also { if (!active()) return }
            }
        }

        internal fun build(
            channels: List<LiveChannel>, settings: LiveTvSettings, playlists: List<String>,
            cache: java.io.File? = null,
        ): GuideStations {
            // Cache only the raw relationships. Filtered rows and backup priority belong to this visit.
            val families = ChannelFamilies.load(channels, cache)
            val index = HashMap<String, Feed>()
            for (row in families.rowGroups()) {
                val station = row.first().key
                for (feed in row) index[feed.key] = Feed(station)
            }
            // The same order as the Backups menu, established once per catalog or preference change.
            val sources = playlists.associateWith { it }
            val ordered = BackupOrder.organize(channels.filter { families.members(it.key) != null }, settings, sources) { it }
            val order = HashMap<String, Int>()
            for (section in ordered) for (channel in section.channels) order.putIfAbsent(channel.key, order.size)
            return GuideStations(index, families, order)
        }
    }
}

class GuideStationRows internal constructor(
    val channels: List<LiveChannel>,
    internal val representative: Map<String, String>,
    internal val alternatives: Map<String, List<LiveChannel>>
)
