package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.BackupOrder
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings

/** Built from provider names before display renames. Only feeds with a confirmed sibling are retained. */
class GuideStations private constructor(
    private val stationByFeed: Map<String, String>,
    private val rankByFeed: Map<String, Int>,
    private val feedsByStation: Map<String, List<LiveChannel>>
) {
    fun station(key: String) = stationByFeed[key] ?: key

    internal fun backups(key: String): List<LiveChannel>? = feedsByStation[station(ChannelPlacement.baseKeyOf(key))]

    /** Choose only from this group's eligible feeds. The station stays at its first row position. */
    internal fun rows(channels: List<LiveChannel>): GuideStationRows {
        if (stationByFeed.isEmpty() || channels.isEmpty()) return GuideStationRows(channels, emptyMap(), emptyMap())
        val positions = HashMap<String, Int>()
        val members = HashMap<String, MutableList<LiveChannel>>()
        val rows = ArrayList<LiveChannel>(channels.size)
        for (channel in channels) {
            val station = stationByFeed[channel.key]
            if (station != null) members.getOrPut(station) { ArrayList() }.add(channel)
            val previous = station?.let { positions.putIfAbsent(it, rows.size) }
            if (previous == null) rows.add(channel)
            else if (rankByFeed.getValue(channel.key) < rankByFeed.getValue(rows[previous].key)) rows[previous] = channel
        }
        return GuideStationRows(if (rows.size == channels.size) channels else rows, positions.mapValues { rows[it.value].key },
            members.filterValues { it.size > 1 }.mapValues { (_, feeds) -> feeds.sortedBy { rankByFeed.getValue(it.key) } })
    }

    companion object {
        // Bare network labels need evidence of which affiliate the feed actually carries.
        private val ambiguousName = Regex("""(?:(?:abc|cbs|nbc|fox|pbs|cw|the cw|my network tv|univision|telemundo|channel)(?:\s*\d+)?|\d+)""")
        private val eventSlot = Regex("""(?:stream|event|match|ppv|live)(?:\s*\d+)?""")

        internal fun build(channels: List<LiveChannel>, settings: LiveTvSettings, playlists: List<String>): GuideStations {
            val matchers = ChannelNameMatchers()
            val identities = GuideStationIdentities(matchers)
            val byName = LinkedHashMap<String, MutableList<Pair<LiveChannel, GuideStationIdentity>>>()
            for (ch in channels) {
                val identity = identities.from(ch) ?: continue
                if (!matchers.forText(eventSlot, identity.name).matches()) {
                    byName.getOrPut(identity.name) { ArrayList() }.add(ch to identity)
                }
            }
            val stationByFeed = HashMap<String, String>()
            val siblings = HashMap<String, List<LiveChannel>>()
            for ((name, candidates) in byName) {
                if (candidates.size < 2) continue
                val countries = candidates.mapNotNull { it.second.region }.distinct()
                val needsGuideId = matchers.forText(ambiguousName, name).matches()
                val sets = candidates.groupBy(
                    keySelector = { (ch, identity) ->
                        val localId = if (needsGuideId) identity.guideId.ifBlank { ch.key } else ""
                        Triple(if (countries.size > 1) identity.region else null, identity.timeFeed, localId)
                    },
                    valueTransform = { it.first },
                )
                for (feeds in sets.values) {
                    val distinct = feeds.distinctBy { it.key }
                    if (distinct.size < 2) continue
                    val station = distinct.first().key
                    siblings[station] = distinct
                    for (feed in distinct) stationByFeed[feed.key] = station
                }
            }
            // The same order as the Backups menu, established once per catalog or preference change.
            val sources = playlists.associateWith { it }
            val ordered = BackupOrder.organize(channels.filter { it.key in stationByFeed }, settings, sources) { it }
            val ranks = HashMap<String, Int>(stationByFeed.size)
            for (section in ordered) for (feed in section.channels) ranks.putIfAbsent(feed.key, ranks.size)
            return GuideStations(stationByFeed, ranks, siblings.mapValues { (_, feeds) -> feeds.sortedBy { ranks.getValue(it.key) } })
        }
    }
}

class GuideStationRows internal constructor(
    val channels: List<LiveChannel>,
    internal val representative: Map<String, String>,
    internal val alternatives: Map<String, List<LiveChannel>>
)
