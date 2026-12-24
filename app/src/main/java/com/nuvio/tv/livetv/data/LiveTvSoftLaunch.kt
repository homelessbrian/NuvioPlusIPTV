package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.CatchupInfo
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.DrmInfo
import com.nuvio.tv.livetv.model.LiveChannel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Soft launch: the Live TV list as it was last shown (its groups and the opening group's first channels), kept in a small
 * JSON file per profile. On a cold start (the app quit, the TV turned off) the screen shows it at once, while the full
 * playlist is read and built in the background as before; the real list replaces it the moment it is ready.
 *
 * Small by design: at most [MAX_GROUPS] groups and [MAX_CHANNELS] channels, read on a background thread (a few tens of
 * milliseconds), written only when what is shown changed. Channels keep their complete display and playback data
 * here, so the list still works after a playlist update. Lists saved by an earlier version can point to records in one
 * exact saved lineup; those are still read. A first launch has no snapshot yet, so it reads the normal lineup.
 */
internal object LiveTvSoftLaunch {
    private const val INLINE_VERSION = 1
    private const val INDEXED_VERSION = 2
    const val MAX_CHANNELS = 300
    private const val MAX_GROUPS = 800

    class Snapshot(
        val groups: List<ChannelGroup>,
        val selectedGroupId: String,
        val defaultGroupId: String,
        val orderableGroupIds: List<String>,
        val channels: List<LiveChannel>,
        val usedIndex: Boolean = false,
    )

    /** [playlists]: the live playlists the list is for (see [playlistsKey]); a snapshot of other playlists is ignored. */
    fun read(
        file: File,
        playlists: String,
        readGroup: (String, String) -> SavedChannelIndex.Group? = { _, _ -> null },
    ): Snapshot? = runCatching {
        if (!file.exists()) return null
        val o = JSONObject(file.readText())
        val version = o.optInt("v")
        if (version !in INLINE_VERSION..INDEXED_VERSION || o.optString("pl") != playlists) return null
        val groups = o.optJSONArray("g") ?: return null
        val chans = o.optJSONArray("c") ?: return null
        val selectedGroup = o.getString("sel")
        val indexed = if (version == INDEXED_VERSION) {
            val generation = o.getString("lineup")
            val indexGroup = o.getString("indexedGroup")
            val cached = readGroup(indexGroup, generation) ?: return null
            if (cached.id != indexGroup || cached.generation != generation) return null
            uniqueRows(cached.rows)
        } else emptyMap()
        Snapshot(
            groups = List(minOf(groups.length(), MAX_GROUPS)) { i -> group(groups.getJSONObject(i)) },
            selectedGroupId = selectedGroup,
            defaultGroupId = o.optString("def", ChannelGroup.ALL),
            orderableGroupIds = o.optJSONArray("ord")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty(),
            channels = List(minOf(chans.length(), MAX_CHANNELS)) { i ->
                val entry = chans.getJSONObject(i)
                if (entry.has("ref")) indexed[entry.getString("ref")] ?: return null else channel(entry)
            },
            usedIndex = version == INDEXED_VERSION,
        ).takeIf { it.groups.isNotEmpty() && it.channels.isNotEmpty() }
    }.getOrNull()

    fun write(file: File, playlists: String, s: Snapshot, cached: SavedChannelIndex.Group? = null) {
        runCatching {
            val raw = cached?.let { uniqueRows(it.rows) }.orEmpty()
            val channels = JSONArray()
            var usesIndex = false
            for (row in s.channels.take(MAX_CHANNELS)) {
                if (raw[row.key] == row) {
                    channels.put(JSONObject().put("ref", row.key))
                    usesIndex = true
                } else channels.put(channel(row))
            }
            val o = JSONObject()
                .put("v", if (usesIndex) INDEXED_VERSION else INLINE_VERSION)
                .put("pl", playlists)
                .put("at", System.currentTimeMillis())
                .put("sel", s.selectedGroupId)
                .put("def", s.defaultGroupId)
                .put("ord", JSONArray(s.orderableGroupIds))
                .put("g", JSONArray().also { a -> s.groups.take(MAX_GROUPS).forEach { a.put(group(it)) } })
                .put("c", channels)
            if (usesIndex) {
                checkNotNull(cached)
                o.put("lineup", cached.generation).put("indexedGroup", cached.id)
            }
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }

    /** A duplicated playlist key may refer to two different streams. Keep such rows inline. */
    private fun uniqueRows(channels: List<LiveChannel>): Map<String, LiveChannel> {
        val indexed = HashMap<String, LiveChannel>()
        val duplicates = HashSet<String>()
        for (channel in channels) if (indexed.put(channel.key, channel) != null) duplicates.add(channel.key)
        indexed.keys.removeAll(duplicates)
        return indexed
    }

    /** The live playlists, in a stable order: what a snapshot belongs to. */
    fun playlistsKey(ids: Collection<String>): String = ids.sorted().joinToString(",")

    // ---- groups

    private fun group(g: ChannelGroup) = JSONObject()
        .put("id", g.id).put("t", g.title).put("n", g.count)
        .apply {
            if (g.special) put("sp", true)
            g.sourceId?.let { put("src", it) }
            if (g.locked) put("lk", true)
            if (g.favorite) put("fav", true)
        }

    private fun group(o: JSONObject) = ChannelGroup(
        id = o.getString("id"),
        title = o.getString("t"),
        count = o.optInt("n"),
        special = o.optBoolean("sp"),
        sourceId = o.optStr("src"),
        locked = o.optBoolean("lk"),
        favorite = o.optBoolean("fav"),
    )

    // ---- channels (every field, so a channel picked from the snapshot plays as it would from the full list)

    private fun channel(c: LiveChannel) = JSONObject().apply {
        put("k", c.key); put("s", c.sourceId); put("sn", c.sourceName); put("n", c.name)
        c.tvgId?.let { put("ti", it) }; c.tvgName?.let { put("tn", it) }; c.logo?.let { put("lo", it) }
        put("gi", c.groupId); put("g", c.group); put("no", c.number); put("u", c.url)
        if (c.headers.isNotEmpty()) put("h", JSONObject(c.headers as Map<*, *>))
        c.catchup?.let { cu ->
            put("cu", JSONObject().put("t", cu.type).put("d", cu.days).put("c", cu.correctionHours).apply { cu.source?.let { put("s", it) } })
        }
        c.drm?.let { d ->
            put("drm", JSONObject().put("s", d.scheme).put("l", d.license).put("h", JSONObject(d.licenseHeaders as Map<*, *>))
                .apply { d.manifestType?.let { put("m", it) } })
        }
        if (c.tvgShiftMinutes != 0) put("sh", c.tvgShiftMinutes)
        if (c.autoNumber) put("an", true)
        c.stalkerRef?.let { put("st", it.encode()) }
        c.logoBackup?.let { put("lb", it) }
        c.guideLanguage?.let { put("gl", it) }
    }

    private fun channel(o: JSONObject) = LiveChannel(
        key = o.getString("k"),
        sourceId = o.getString("s"),
        sourceName = o.optString("sn"),
        name = o.getString("n"),
        tvgId = o.optStr("ti"),
        tvgName = o.optStr("tn"),
        logo = o.optStr("lo"),
        groupId = o.getString("gi"),
        group = o.optString("g"),
        number = o.optInt("no"),
        url = o.getString("u"),
        headers = o.optJSONObject("h")?.toStringMap().orEmpty(),
        catchup = o.optJSONObject("cu")?.let { CatchupInfo(it.getString("t"), it.optStr("s"), it.optInt("d"), it.optDouble("c", 0.0)) },
        drm = o.optJSONObject("drm")?.let { DrmInfo(it.getString("s"), it.optString("l"), it.optJSONObject("h")?.toStringMap().orEmpty(), it.optStr("m")) },
        tvgShiftMinutes = o.optInt("sh"),
        autoNumber = o.optBoolean("an"),
        stalkerRef = o.optStr("st")?.let { runCatching { com.nuvio.stalker.StalkerStreamRef.decode(it) }.getOrNull() },
        logoBackup = o.optStr("lb"),
        guideLanguage = o.optStr("gl"),
    )

    private fun JSONObject.optStr(name: String): String? = if (has(name) && !isNull(name)) optString(name) else null

    private fun JSONObject.toStringMap(): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        for (k in keys()) m[k] = optString(k)
        return m
    }
}
