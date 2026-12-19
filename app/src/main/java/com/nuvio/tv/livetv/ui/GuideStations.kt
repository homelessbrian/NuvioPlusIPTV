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

    fun station(key: String) = feeds[key]?.station ?: key

    internal fun backups(key: String): List<LiveChannel>? = feedsByStation[station(ChannelPlacement.baseKeyOf(key))]

    /** Choose only from this group's eligible feeds. The station stays at its first row position. */
    internal fun rows(channels: List<LiveChannel>): GuideStationRows {
        if (feeds.isEmpty() || channels.isEmpty()) return GuideStationRows(channels, emptyMap(), emptyMap())
        val positions = HashMap<String, Int>()
        val members = HashMap<String, MutableList<LiveChannel>>()
        val rows = ArrayList<LiveChannel>(channels.size)
        for (channel in channels) {
            val feed = feeds[channel.key]
            val previous = feed?.let { positions.putIfAbsent(it.station, rows.size) }
            if (feed == null || previous == null) {
                rows.add(channel)
                continue
            }
            // The first feed is already in rows. Only allocate an alternatives list on the second.
            val current = rows[previous]
            members.getOrPut(feed.station) { arrayListOf(current) }.add(channel)
            if (feed.rank < feeds.getValue(current.key).rank) rows[previous] = channel
        }
        for (group in members.values) group.sortBy { feeds.getValue(it.key).rank }
        return GuideStationRows(if (rows.size == channels.size) channels else rows,
            positions.mapValues { rows[it.value].key }, members)
    }

    companion object {
        // Bare network labels need evidence of which affiliate the feed actually carries.
        private val ambiguousName = Regex("""(?:(?:abc|cbs|nbc|fox|pbs|cw|the cw|my network tv|univision|telemundo|channel)(?:\s*\d+)?|\d+)""")
        private val eventSlot = Regex("""(?:stream|event|match|ppv|live)(?:\s*\d+)?""")

        internal fun build(channels: List<LiveChannel>, settings: LiveTvSettings, playlists: List<String>): GuideStations {
            val matchers = ChannelNameMatchers()
            val identities = GuideStationIdentities(matchers)
            // A unique name needs only a pointer to its first feed. Parse that feed's region
            // again on collision instead of keeping thousands of singleton buckets alive.
            val first = LinkedHashMap<String, LiveChannel>()
            val duplicates = HashMap<String, MutableList<Pair<LiveChannel, GuideStationIdentity>>>()
            for (ch in channels) {
                val identity = identities.from(ch) ?: continue
                val name = identity.name
                val original = first.putIfAbsent(name, ch) ?: continue
                if (matchers.forText(eventSlot, name).matches()) continue
                duplicates.getOrPut(name) { arrayListOf(original to checkNotNull(identities.from(original))) }
                    .add(ch to identity)
            }
            val index = HashMap<String, Feed>()
            val siblings = HashMap<String, MutableList<LiveChannel>>()
            for (name in first.keys) {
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
                    siblings[a.key] = arrayListOf(a, b)
                    index[a.key] = Feed(a.key)
                    index[b.key] = Feed(a.key)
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
                    val station = distinct.first().key
                    siblings[station] = distinct
                    for (feed in distinct) index[feed.key] = Feed(station)
                }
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
