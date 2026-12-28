package com.nuvio.tv.livetv.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * Sync of what you follow in Sports ("sports_mine", per profile too), item by item.
 *
 * It used to be one value: whichever device changed it last sent its whole list, so a device that
 * hadn't caught up yet (or that only tidied an old reminder) brought back a league you had unfollowed
 * elsewhere. Now each part is combined the way favorites are: what this device added or removed since
 * the last sync is added or removed, everything else comes from the saved copy.
 */
internal object SportsFollowsSync {
    const val KEY = "sports_mine"

    /** [local] and [remote] combined against [base] (null: nothing synced before, both sides kept). */
    fun merge(baseRaw: String?, localRaw: String?, remoteRaw: String?): String? {
        val r = parse(remoteRaw) ?: return null
        val l = parse(localRaw) ?: return remoteRaw
        val b = parse(baseRaw) ?: JSONObject()
        val out = JSONObject(r.toString())

        // Simple lists of names.
        for (k in LISTS) out.put(k, JSONArray(list(b, l, r, k)))
        // Lists of objects, by their id.
        out.put("teams", objects(b, l, r, "teams") { "${it.optString("l")}|${it.optString("id")}" })
        out.put("reminders", objects(b, l, r, "reminders") { it.optString("e") })
        out.put("alertGames", objects(b, l, r, "alertGames") { it.optString("e") })
        // Leagues from before there was one Follow are followed leagues (pins) now: read both, keep pins only.
        out.put("leagues", JSONArray())
        // The order of My Sports' rows: this device's if it rearranged them since the last sync.
        if (strings(l, "order") != strings(b, "order")) out.put("order", JSONArray(strings(l, "order")))
        out.put("setUp", l.optBoolean("setUp") || r.optBoolean("setUp"))
        out.put("cardStyleAsked", l.optBoolean("cardStyleAsked") || r.optBoolean("cardStyleAsked"))
        // Which cards each league shows: per league, this device's choice if it changed it.
        val lsB = b.optJSONObject("listingSources") ?: JSONObject()
        val lsL = l.optJSONObject("listingSources") ?: JSONObject()
        val ls = JSONObject((r.optJSONObject("listingSources") ?: JSONObject()).toString())
        (lsL.keys().asSequence() + lsB.keys().asSequence()).toSet().forEach { id ->
            val lv = lsL.opt(id)?.toString(); val bv = lsB.opt(id)?.toString()
            if (lv != bv) { if (lv == null) ls.remove(id) else ls.put(id, lv) }
        }
        if (ls.length() > 0) out.put("listingSources", ls) else out.remove("listingSources")
        // Anything else (written by a newer app): this device's value where it changed it.
        l.keys().forEach { k ->
            if (k in HANDLED) return@forEach
            if (l.opt(k)?.toString() != b.opt(k)?.toString()) out.put(k, l.get(k))
        }
        return out.toString()
    }

    private val LISTS = listOf("pins", "unpinned", "words", "excludedGuideTitles")
    private val HANDLED = LISTS.toSet() + setOf("teams", "reminders", "alertGames", "leagues", "order", "setUp", "cardStyleAsked", "listingSources")

    private fun parse(raw: String?): JSONObject? =
        if (raw.isNullOrBlank()) null else runCatching { JSONObject(raw) }.getOrNull()

    private fun strings(o: JSONObject, key: String): List<String> {
        val a = o.optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optString(it).ifBlank { null } }
    }

    private fun pinsOf(o: JSONObject) = (strings(o, "pins") + strings(o, "leagues")).distinct()

    private fun list(b: JSONObject, l: JSONObject, r: JSONObject, key: String): List<String> =
        if (key == "pins") mergeList(pinsOf(b), pinsOf(l), pinsOf(r))
        else mergeList(strings(b, key), strings(l, key), strings(r, key))

    private fun objects(b: JSONObject, l: JSONObject, r: JSONObject, key: String, id: (JSONObject) -> String): JSONArray {
        fun map(o: JSONObject): LinkedHashMap<String, JSONObject> {
            val out = LinkedHashMap<String, JSONObject>()
            val a = o.optJSONArray(key) ?: return out
            for (i in 0 until a.length()) {
                val e = a.optJSONObject(i) ?: continue
                val k = id(e)
                if (k.isNotBlank() && k != "|") out[k] = e
            }
            return out
        }
        val bm = map(b); val lm = map(l); val rm = map(r)
        val out = JSONArray()
        mergeList(bm.keys.toList(), lm.keys.toList(), rm.keys.toList()).forEach { k ->
            // An item changed here (a reminder's auto-switch) keeps this device's version.
            val lo = lm[k]; val ro = rm[k]
            val pick = if (lo != null && (ro == null || lo.toString() != bm[k]?.toString())) lo else ro ?: lo
            if (pick != null) out.put(pick)
        }
        return out
    }

    /** [remote] without what this device removed since [base], plus what it added (as LiveTvDriveSync.mergeList). */
    private fun mergeList(base: List<String>, local: List<String>, remote: List<String>): List<String> {
        val baseSet = base.toHashSet(); val localSet = local.toHashSet()
        val removedHere = base.filterTo(HashSet()) { it !in localSet }
        val kept = LinkedHashSet<String>()
        remote.forEach { if (it !in removedHere) kept += it }
        local.forEach { if (it !in baseSet) kept += it }
        val movedHere = base.filter { it in localSet } != local.filter { it in baseSet }
        if (!movedHere) return kept.toList()
        val out = LinkedHashSet<String>()
        local.forEach { if (it in kept) out += it }
        out += kept
        return out.toList()
    }
}
