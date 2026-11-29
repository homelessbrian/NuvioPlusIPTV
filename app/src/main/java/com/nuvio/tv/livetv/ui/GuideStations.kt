package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.BackupOrder
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import java.util.Locale

/** Built from provider names before display renames. Only feeds with a confirmed sibling are retained. */
class GuideStations private constructor(
    private val stationByFeed: Map<String, String>,
    private val rankByFeed: Map<String, Int>,
    private val feedsByStation: Map<String, List<LiveChannel>>
) {
    fun station(key: String) = stationByFeed[key] ?: key

    internal fun backups(key: String): List<LiveChannel>? = feedsByStation[station(key)]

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
        private val brackets = Regex("""[\[\]()]""")
        private val prefix = Regex("""^\s*([a-z]{2,3})\s*(?:[:|]|\s-\s)""", RegexOption.IGNORE_CASE)
        private val countrySuffix = Regex("""\.([a-z]{2})$""")
        private val timeFeed = Regex("""(?:east|west)(?=$|[.\-_])""")
        // Network labels and provider placeholders can refer to entirely different stations.
        private val ambiguousName = Regex("""(?:(?:abc|cbs|nbc|fox|pbs|cw|the cw|my network tv|univision|telemundo)(?:\s*\d+)?|(?:channel|stream|event|match|ppv|live)(?:\s*\d+)?|\d+)""")

        internal fun build(channels: List<LiveChannel>, settings: LiveTvSettings, playlists: List<String>): GuideStations {
            val byName = LinkedHashMap<String, MutableList<LiveChannel>>()
            val knownNames = HashMap<String, String>()
            for (ch in channels) {
                // Keep callsigns, language, regions and delayed (+1) feeds; strip only presentation tags.
                val name = knownNames.getOrPut(ch.name) { guideStationName(ch.name.replace(brackets, " ").replace("+", " plus ")) }
                if (name.length >= 2) byName.getOrPut(name) { ArrayList() }.add(ch)
            }
            val stationByFeed = HashMap<String, String>()
            val siblings = HashMap<String, List<LiveChannel>>()
            for ((name, candidates) in byName) {
                if (candidates.size < 2) continue
                fun region(ch: LiveChannel): String? {
                    val id = ch.tvgId.orEmpty().lowercase(Locale.ROOT)
                    val tag = countrySuffix.find(id)?.groupValues?.get(1)
                        ?: prefix.find(ch.name)?.groupValues?.get(1)?.lowercase(Locale.ROOT)
                    return when (tag) { "usa" -> "us"; "uk" -> "gb"; else -> tag }
                }
                val countries = candidates.mapNotNull(::region).distinct()
                val needsGuideId = ambiguousName.matches(name)
                val sets = candidates.groupBy { ch ->
                    val id = ch.tvgId.orEmpty().trim().lowercase(Locale.ROOT)
                    val localId = if (needsGuideId) id.ifBlank { ch.key } else ""
                    Triple(if (countries.size > 1) region(ch) else null, timeFeed.find(id)?.value, localId)
                }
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
