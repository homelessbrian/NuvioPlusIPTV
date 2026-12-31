package com.nuvio.tv.settings.sharing

import kotlinx.serialization.json.*

/**
 * Favorites, your own groups, hidden lists and the like, once someone picked who they are for: the whole list
 * then travels in its own shared entry ([SharingTransfer.wire]) instead of under its plain name. These are
 * combined item by item too, so one device's list never replaces another's. The TV and phone apps have the
 * same file: change both together.
 */
internal object SharedLists {
    /** Changes [read]/[write]'s setup, already combined setting by setting, where one of these lists needs it. */
    fun combine(
        base: JsonObject?, local: JsonObject, remote: JsonObject,
        read: (String) -> JsonElement?, write: (String, JsonElement) -> Unit,
        isList: (String) -> Boolean,
        merge: (name: String, base: JsonObject?, local: JsonObject, remote: JsonObject) -> JsonObject?,
    ) {
        for (key in local.keys + remote.keys) {
            val (field, profile) = fieldOf(key, isList) ?: continue
            runCatching {
                val here = local[key]; val there = remote[key]
                val first = base == null || key !in base
                val value: JsonObject = if (first) {
                    // They never met: a side without the choice still has its list under the plain name.
                    val l = value(here) ?: plain(local, key, field, profile)
                    val r = value(there) ?: plain(remote, key, field, profile)
                    if (l != null && r != null) merge(field.key, null, l, r) ?: return@runCatching else l ?: r ?: return@runCatching
                } else {
                    // The choice missing on one side is never "everything was removed".
                    if (here == null || there == null) { write(key, (here ?: there)!!); return@runCatching }
                    val l = value(here); val r = value(there)
                    if (l == null && r == null) return@runCatching
                    merge(field.key, value(base!![key]), l ?: emptied(r!!), r ?: emptied(l!!)) ?: return@runCatching
                }.let(::sorted)
                write(key, if (same(value(there), value)) there!! else withValue((there ?: here)!!, value))
                // The copy each device keeps of it says the same, or the next round would see a difference.
                val scope = if (SharingTransfer.isShared(key)) SharingScope.ALL_PROFILES else SharingScope.THIS_PROFILE
                val slot = SharingLiveRouting.slot(field.key, profile, scope)
                if (!same(read(slot) as? JsonObject, value)) write(slot, value)
            }
        }
    }

    private fun fieldOf(key: String, isList: (String) -> Boolean): Pair<SharingField, Int>? =
        if (!key.startsWith(SharingTransfer.PREFIX + "tv_")) null
        else SharingTransfer.bridge(key)?.takeIf { it.first.owner == "live" && it.first.path.isEmpty() && isList(it.first.key) }

    /** The list under its plain name, unless [side] uses another shared entry for it by now. */
    private fun plain(side: JsonObject, key: String, field: SharingField, profile: Int): JsonObject? {
        val elsewhere = side.keys.any { other ->
            other != key && other.endsWith("/" + field.id) && other.startsWith(SharingTransfer.PREFIX + "tv_") &&
                SharingTransfer.bridge(other)?.let { SharingTransfer.isShared(other) || it.second == profile } == true
        }
        return if (elsewhere) null else side[SharingLiveRouting.own(field.key, profile)] as? JsonObject
    }

    private fun content(entry: JsonElement?): JsonObject? =
        ((entry as? JsonObject)?.get("v") as? JsonPrimitive)?.content?.let { Json.parseToJsonElement(it) as? JsonObject }

    private fun value(entry: JsonElement?): JsonObject? = content(entry)?.get("value") as? JsonObject

    private fun withValue(entry: JsonElement, value: JsonObject): JsonObject =
        JsonObject((entry as JsonObject) + ("v" to JsonPrimitive(JsonObject(content(entry)!! + ("value" to value)).toString())))

    private fun isSet(value: JsonObject) = (value["t"] as? JsonPrimitive)?.content == "s"

    private fun emptied(like: JsonObject): JsonObject =
        JsonObject(like + ("v" to if (isSet(like)) JsonArray(emptyList()) else JsonPrimitive("")))

    /** A set has no order: saved sorted, as the shared entries are. */
    private fun sorted(value: JsonObject): JsonObject = if (!isSet(value)) value else
        JsonObject(value + ("v" to JsonArray((value["v"] as? JsonArray).orEmpty().sortedBy { (it as? JsonPrimitive)?.content.orEmpty() })))

    private fun same(a: JsonObject?, b: JsonObject): Boolean = a != null && sorted(a) == sorted(b)
}
