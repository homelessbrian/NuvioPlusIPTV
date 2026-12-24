package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.BackupOrder
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings

/** Built from provider names before display renames. Only feeds with a confirmed sibling are retained. */
class GuideStations private constructor(
    private val feeds: Map<String, Feed>,
    private val feedsByStation: Map<String, List<LiveChannel>>
) {
    // Compact per-feed index contributed by ghbarker (2026) for Nuvio + IPTV.
    private class Feed(val station: String, var rank: Int = -1)

    /** A copied channel (see [ChannelPlacement]) belongs to the station of its original. */
    private fun feedOf(key: String): Feed? = feeds[key] ?: if (ChannelPlacement.isPlacement(key)) feeds[ChannelPlacement.baseKeyOf(key)] else null

    fun station(key: String) = feedOf(key)?.station ?: key

    internal fun backups(key: String): List<LiveChannel>? = feedsByStation[station(ChannelPlacement.baseKeyOf(key))]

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
            if (feed.rank < checkNotNull(feedOf(current.key)).rank) rows[previous] = channel
        }
        for (group in members.values) group.sortBy { checkNotNull(feedOf(it.key)).rank }
        return GuideStationRows(if (rows.size == channels.size) channels else rows,
            positions.mapValues { rows[it.value].key }, members)
    }

    companion object {
        // Bare network labels need evidence of which affiliate the feed actually carries.
        private val ambiguousName = Regex("""(?:(?:abc|cbs|nbc|fox|pbs|cw|the cw|my network tv|univision|telemundo|channel)(?:\s*\d+)?|\d+)""")
        private val eventSlot = Regex("""(?:stream|event|match|ppv|live)(?:\s*\d+)?""")

        private const val CACHE_MIN_CHANNELS = 1_000

        internal fun prime(channels: List<LiveChannel>, cache: java.io.File, active: () -> Boolean) {
            if (channels.size < CACHE_MIN_CHANNELS || cache.isFile || !active()) return
            GuideStationCache.groups(cache, channels) { rows ->
                matchStations(rows) { if (!active()) return }.also { if (!active()) return }
            }
        }

        private inline fun matchStations(
            channels: List<LiveChannel>, checkpoint: () -> Unit = {},
        ): List<MutableList<LiveChannel>> {
            val matchers = ChannelNameMatchers()
            val identities = GuideStationIdentities(matchers)
            // A unique name needs only a pointer to its first feed. Parse that feed's region
            // again on collision instead of keeping thousands of singleton buckets alive.
            val first = LinkedHashMap<String, LiveChannel>()
            val duplicates = HashMap<String, MutableList<Pair<LiveChannel, GuideStationIdentity>>>()
            var visited = 0
            for (ch in channels) {
                if (visited++ % 512 == 0) checkpoint()
                val identity = identities.from(ch) ?: continue
                val name = identity.name
                val original = first.putIfAbsent(name, ch) ?: continue
                if (matchers.forText(eventSlot, name).matches()) continue
                duplicates.getOrPut(name) { arrayListOf(original to checkNotNull(identities.from(original))) }
                    .add(ch to identity)
            }
            val matches = ArrayList<MutableList<LiveChannel>>()
            for (name in first.keys) {
                if (visited++ % 512 == 0) checkpoint()
                val candidates = duplicates.remove(name) ?: continue
                val needsGuideId = matchers.forText(ambiguousName, name).matches()
                // Most duplicates are pairs. Check the same three discriminators directly,
                // without allocating a grouping map and distinct sets for every station.
                if (candidates.size == 2) {
                    val (a, left) = candidates[0]
                    val (b, right) = candidates[1]
                    if (a.key == b.key || left.timeFeed != right.timeFeed) continue
                    if (left.region != null && right.region != null && left.region != right.region) continue
                    if (needsGuideId && left.guideId.ifBlank { a.key } != right.guideId.ifBlank { b.key }) continue
                    matches.add(arrayListOf(a, b))
                    continue
                }
                val country = candidates.firstNotNullOfOrNull { it.second.region }
                val splitCountry = candidates.any { it.second.region != null && it.second.region != country }
                val sets = candidates.groupBy(
                    keySelector = { (ch, identity) ->
                        val localId = if (needsGuideId) identity.guideId.ifBlank { ch.key } else ""
                        Triple(if (splitCountry) identity.region else null, identity.timeFeed, localId)
                    },
                    valueTransform = { it.first },
                )
                for (feeds in sets.values) {
                    if (feeds.size < 2) continue
                    val seen = HashSet<String>()
                    val distinct = feeds.filterTo(ArrayList(feeds.size)) { seen.add(it.key) }
                    if (distinct.size < 2) continue
                    matches.add(distinct)
                }
            }
            return matches
        }

        internal fun build(
            channels: List<LiveChannel>, settings: LiveTvSettings, playlists: List<String>,
            cache: java.io.File? = null,
        ): GuideStations {
            // Cache only the raw relationships. Filtered rows and backup priority belong to this visit.
            val matches = if (cache != null && channels.size >= CACHE_MIN_CHANNELS) {
                GuideStationCache.groups(cache, channels) { matchStations(it) }
            } else matchStations(channels)
            val index = HashMap<String, Feed>()
            val siblings = HashMap<String, MutableList<LiveChannel>>()
            for (group in matches) {
                val station = group.first().key
                siblings[station] = group
                for (feed in group) index[feed.key] = Feed(station)
            }
            // The same order as the Backups menu, established once per catalog or preference change.
            val sources = playlists.associateWith { it }
            val ordered = BackupOrder.organize(channels.filter { it.key in index }, settings, sources) { it }
            var rank = 0
            for (section in ordered) for (channel in section.channels) {
                val feed = index.getValue(channel.key)
                if (feed.rank < 0) feed.rank = rank++
            }
            for (group in siblings.values) group.sortBy { index.getValue(it.key).rank }
            return GuideStations(index, siblings)
        }
    }
}

class GuideStationRows internal constructor(
    val channels: List<LiveChannel>,
    internal val representative: Map<String, String>,
    internal val alternatives: Map<String, List<LiveChannel>>
)
