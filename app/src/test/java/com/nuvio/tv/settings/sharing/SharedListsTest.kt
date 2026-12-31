package com.nuvio.tv.settings.sharing

import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** A list someone picked "who is it for" for is combined item by item, never replaced by another device's. */
class SharedListsTest {
    private val key = "settings_share_v1_tv_p1/live/hidden_groups"
    private fun set(vararg v: String) = JsonObject(mapOf("t" to JsonPrimitive("s"), "v" to JsonArray(v.map(::JsonPrimitive))))
    private fun shared(value: JsonObject?) = JsonObject(mapOf("t" to JsonPrimitive("str"), "v" to
        JsonPrimitive(JsonObject(mapOf("version" to JsonPrimitive(1), "scope" to JsonPrimitive("THIS_PROFILE"), "value" to (value ?: JsonNull))).toString())))
    private fun setup(vararg e: Pair<String, JsonElement>) = JsonObject(e.toMap())
    private fun items(o: JsonObject?) = (o?.get("v") as? JsonArray).orEmpty().map { it.jsonPrimitive.content }

    @Before fun rules() = SharingPolicy.install(null) { true }

    private fun combine(base: JsonObject?, local: JsonObject, remote: JsonObject): List<String> {
        val out = remote.toMutableMap()
        SharedLists.combine(base, local, remote, { out[it] }, { k, v -> out[k] = v }, { it == "hidden_groups" }) { _, b, l, r ->
            val removed = items(b) - items(l).toSet()
            set(*((items(r) - removed.toSet()) + (items(l) - items(b).toSet())).distinct().toTypedArray())
        }
        val value = Json.parseToJsonElement(out.getValue(key).jsonObject.getValue("v").jsonPrimitive.content).jsonObject.getValue("value").jsonObject
        assertEquals(value, out["hidden_groups_p1"])
        return items(value)
    }

    @Test fun firstMeetingKeepsBoth() {
        val plain = setup("hidden_groups" to set("a", "b"))
        for (base in listOf(null, plain)) {
            assertEquals(listOf("a", "b", "c"), combine(base, plain, setup(key to shared(set("c")))))
            assertEquals(listOf("a", "b", "c"), combine(base, setup(key to shared(set("c"))), plain))
        }
    }

    @Test fun laterChangesOfBothCount() {
        val base = setup(key to shared(set("a", "b")))
        assertEquals(listOf("a", "here", "there"), combine(base, setup(key to shared(set("a", "here"))), setup(key to shared(set("a", "b", "there")))))
        assertEquals(emptyList<String>(), combine(base, setup(key to shared(null)), base))
    }

    @Test fun choicesSharedWithPhonesAreNotLooks() {
        for (name in listOf("clock_24h", "show_favorites_group", "show_recent_group", "show_all_group",
            "group_playlist_headings", "show_episode_numbers", "show_in_search"))
            assertEquals(name, com.nuvio.tv.livetv.sync.SyncPart.BEHAVIOR, com.nuvio.tv.livetv.sync.SyncParts.partOf(name))
        assertEquals(com.nuvio.tv.livetv.sync.SyncPart.LOOK, com.nuvio.tv.livetv.sync.SyncParts.partOf("show_channel_numbers"))
    }

    @Test fun updateTimesSync() {
        for (name in listOf("playlist_refresh_hours", "epg_refresh_hours")) assertEquals(true, SharingPolicy.canSync("live", name, 1))
    }
}
