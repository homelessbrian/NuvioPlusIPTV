package com.nuvio.tv.livetv.sync

import com.nuvio.tv.livetv.model.ChannelPlacement
import org.json.JSONArray
import org.json.JSONObject

/**
 * Channels in your own groups, copied channels and their saved order, as the cloud copy keeps them.
 *
 * On this device each of those spots has its own tag ("<channel>\ncopy:<group>", see
 * [ChannelPlacement]). Released apps that share the same cloud copy only know the plain channel
 * tag, and found nothing in those groups when they read the new tags. So the cloud copy keeps the
 * plain tags, and they are turned back into spot tags when read here. Nothing is lost: a spot's
 * tag is always "<channel>\ncopy:<group>", and the group is right there in the list.
 */
internal object CloudSpotTags {
    private val SUFFIX = Regex("""(_p\d+|_all)$""")
    private const val CUSTOM = "custom_groups"
    private const val COPIES = "channel_copies"
    private const val ORDER = "channel_order"

    private fun baseName(key: String) = key.replace(SUFFIX, "")
    private fun suffixOf(key: String) = SUFFIX.find(key)?.value ?: ""

    /** [data] with plain channel tags, for saving to the cloud. */
    fun toCloud(data: JSONObject): JSONObject {
        val out = JSONObject(data.toString())
        data.keys().forEach { k ->
            when (baseName(k)) {
                CUSTOM -> rewrite(out, k) { raw -> mapGroups(raw) { _, keys -> keys.map(ChannelPlacement::baseKeyOf).distinct() } }
                COPIES, ORDER -> rewrite(out, k) { raw -> mapListMap(raw) { _, keys -> keys.map(ChannelPlacement::baseKeyOf).distinct() } }
            }
        }
        return out
    }

    /** [data] from the cloud with this device's spot tags. */
    fun toLocal(data: JSONObject): JSONObject {
        val out = JSONObject(data.toString())
        val keys = data.keys().asSequence().toList()
        keys.forEach { k ->
            when (baseName(k)) {
                CUSTOM -> rewrite(out, k) { raw -> mapGroups(raw) { id, list -> list.map { ChannelPlacement.keyFor(it, id) }.distinct() } }
                COPIES -> rewrite(out, k) { raw -> mapListMap(raw) { g, list -> list.map { ChannelPlacement.keyFor(it, g) }.distinct() } }
            }
        }
        // A saved order lists a copy under its plain tag: it's the copy's spot when that group
        // has the copy (or is one of your own groups), the channel itself otherwise.
        keys.filter { baseName(it) == ORDER }.forEach { k ->
            val suffix = suffixOf(k)
            val spots = HashSet<String>()
            readValue(out, COPIES + suffix)?.let { raw -> listMap(raw).values.forEach { spots += it } }
            readValue(out, CUSTOM + suffix)?.let { raw -> groups(raw).forEach { g -> spots += g.second } }
            rewrite(out, k) { raw ->
                mapListMap(raw) { g, list ->
                    list.map { key ->
                        if (ChannelPlacement.isPlacement(key)) key
                        else ChannelPlacement.keyFor(key, g).takeIf { it in spots } ?: key
                    }.distinct()
                }
            }
        }
        return out
    }

    // ---------------------------------------------------------------- helpers

    private fun readValue(data: JSONObject, key: String): String? =
        data.optJSONObject(key)?.takeIf { it.optString("t") == "str" }?.optString("v")

    /** Replaces the text value of [key] (a typed "str" entry); left alone if it can't be read. */
    private fun rewrite(data: JSONObject, key: String, change: (String) -> String) {
        val entry = data.optJSONObject(key) ?: return
        if (entry.optString("t") != "str") return
        val raw = entry.optString("v")
        if (raw.isBlank()) return
        runCatching { change(raw) }.getOrNull()?.let { data.put(key, JSONObject(entry.toString()).put("v", it)) }
    }

    private fun groups(raw: String): List<Pair<String, List<String>>> {
        val arr = JSONArray(raw)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val keys = o.optJSONArray("keys")
            o.optString("id") to (if (keys == null) emptyList() else (0 until keys.length()).map { keys.getString(it) })
        }
    }

    /** Changes each group's channel list, keeping everything else about the group. */
    private fun mapGroups(raw: String, change: (String, List<String>) -> List<String>): String {
        val arr = JSONArray(raw)
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o == null) { out.put(arr.get(i)); continue }
            val keys = o.optJSONArray("keys")
            if (keys == null) { out.put(o); continue }
            val list = (0 until keys.length()).map { keys.getString(it) }
            out.put(JSONObject(o.toString()).put("keys", JSONArray(change(o.optString("id"), list))))
        }
        return out.toString()
    }

    private fun listMap(raw: String): Map<String, List<String>> {
        val o = JSONObject(raw)
        return o.keys().asSequence().associateWith { g ->
            o.optJSONArray(g)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        }
    }

    private fun mapListMap(raw: String, change: (String, List<String>) -> List<String>): String {
        val o = JSONObject(raw)
        val out = JSONObject()
        o.keys().forEach { g ->
            val a = o.optJSONArray(g)
            if (a == null) out.put(g, o.get(g))
            else out.put(g, JSONArray(change(g, (0 until a.length()).map { a.getString(it) })))
        }
        return out.toString()
    }
}
