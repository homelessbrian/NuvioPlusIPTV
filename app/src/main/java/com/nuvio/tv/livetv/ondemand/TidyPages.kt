package com.nuvio.tv.livetv.ondemand

import org.json.JSONArray
import org.json.JSONObject

/**
 * Tidy View's finished page, kept on the device: which of your titles are in each Trending,
 * Popular and Top Rated row, how many titles each genre has, and which directors to show. With
 * it the page (and its rows on Home) opens from what was worked out last time, instead of
 * matching every list against the catalog again after each start.
 *
 * Each part has a stamp of what it was worked out from; [TidyViewSource] works a part out again
 * in the background when its stamp no longer fits. Only ids and numbers are kept, never titles:
 * those are read from the catalog a page at a time.
 *
 * One page per set of groups left out (a profile's hidden and locked groups, the picked
 * playlist), so nothing hidden is ever shown from another profile's page.
 */
internal class TidyPages {
    /** One row: your titles in TMDB's order, how many copies there are of each, their genres and TMDB's wide picture. */
    class Row(val stamp: String, val uids: List<String>, val copies: IntArray, val genres: IntArray, val backdrops: List<String?>) {
        /** Changes whenever the row's titles do. */
        val content: String get() = "${uids.size}:${uids.hashCode()}"
        /** The titles themselves once they've been read, with the catalog version they're from (not saved). */
        @Volatile var items: Pair<Int, List<VodItem>>? = null
        fun sameAs(other: Row): Boolean = uids == other.uids && copies.contentEquals(other.copies) &&
            genres.contentEquals(other.genres) && backdrops == other.backdrops
        fun withStamp(newStamp: String) = Row(newStamp, uids, copies, genres, backdrops).also { it.items = items }
    }

    /** How many titles each genre has (by bit), then how many are in none. */
    class Counts(val stamp: String, val counts: IntArray)

    /** Directors to show (their TMDB ids, in order), each with how many of their films you have. */
    class Directors(val stamp: String, val owned: List<Pair<Int, Int>>)

    private class Page {
        val rows = HashMap<String, Row>()
        val counts = HashMap<String, Counts>()
        var directors: Directors? = null
    }

    /** Least recently used first. */
    private val pages = LinkedHashMap<String, Page>(8, .75f, true)
    /** What this week's trending places in the catalog were written from, by kind. */
    private val ranks = HashMap<String, String>()
    private var showing: String? = null

    @Synchronized fun row(key: String, name: String): Row? = open(key).rows[name]
    @Synchronized fun put(key: String, name: String, row: Row?) { if (row == null) open(key).rows.remove(name) else open(key).rows[name] = row }
    @Synchronized fun counts(key: String, name: String): Counts? = open(key).counts[name]
    @Synchronized fun put(key: String, name: String, counts: Counts?) { if (counts == null) open(key).counts.remove(name) else open(key).counts[name] = counts }
    @Synchronized fun directors(key: String): Directors? = open(key).directors
    @Synchronized fun put(key: String, directors: Directors?) { open(key).directors = directors }
    @Synchronized fun rank(kind: String): String? = ranks[kind]
    @Synchronized fun putRank(kind: String, stamp: String) { ranks[kind] = stamp }
    /** Titles are read from the catalog again when they're next needed. */
    @Synchronized fun forgetItems() { pages.values.forEach { p -> p.rows.values.forEach { it.items = null } } }

    private fun open(key: String): Page {
        if (key != showing) {
            // Another page now: the titles read for the last one aren't needed in memory.
            showing = key
            pages.forEach { (k, p) -> if (k != key) p.rows.values.forEach { it.items = null } }
        }
        val page = pages.getOrPut(key) { Page() }
        while (pages.size > MAX_PAGES) pages.keys.iterator().run { next(); remove() }
        return page
    }

    @Synchronized fun encode(): String = JSONObject().apply {
        put("v", VERSION)
        put("ranks", JSONObject().apply { ranks.forEach { (k, s) -> put(k, s) } })
        put("pages", JSONArray().apply {
            pages.forEach { (key, page) ->
                put(JSONObject().apply {
                    put("key", key)
                    put("rows", JSONObject().apply {
                        page.rows.forEach { (name, r) ->
                            put(name, JSONObject().put("s", r.stamp).put("u", JSONArray(r.uids))
                                .put("c", numbers(r.copies)).put("g", numbers(r.genres))
                                .put("b", JSONArray(r.backdrops.map { it.orEmpty() })))
                        }
                    })
                    put("counts", JSONObject().apply {
                        page.counts.forEach { (name, c) -> put(name, JSONObject().put("s", c.stamp).put("n", numbers(c.counts))) }
                    })
                    page.directors?.let { d ->
                        put("directors", JSONObject().put("s", d.stamp).put("i", JSONArray(d.owned.map { it.first })).put("n", JSONArray(d.owned.map { it.second })))
                    }
                })
            }
        })
    }.toString()

    /** Reads a saved copy. A damaged or older one is simply left out: everything in it can be worked out again. */
    @Synchronized fun decode(text: String) {
        val o = JSONObject(text)
        if (o.optInt("v") != VERSION) return
        o.optJSONObject("ranks")?.let { r -> r.keys().forEach { ranks[it] = r.getString(it) } }
        val list = o.optJSONArray("pages") ?: return
        for (i in 0 until list.length()) runCatching {
            val saved = list.getJSONObject(i)
            val page = Page()
            saved.optJSONObject("rows")?.let { rows ->
                rows.keys().forEach { name ->
                    val r = rows.getJSONObject(name)
                    val uids = r.getJSONArray("u").let { a -> List(a.length()) { a.getString(it) } }
                    val row = Row(r.getString("s"), uids, ints(r.getJSONArray("c")), ints(r.getJSONArray("g")),
                        r.getJSONArray("b").let { a -> List(a.length()) { n -> a.getString(n).ifEmpty { null } } })
                    if (row.copies.size == uids.size && row.genres.size == uids.size && row.backdrops.size == uids.size) page.rows[name] = row
                }
            }
            saved.optJSONObject("counts")?.let { all ->
                all.keys().forEach { name -> all.getJSONObject(name).let { page.counts[name] = Counts(it.getString("s"), ints(it.getJSONArray("n"))) } }
            }
            saved.optJSONObject("directors")?.let { d ->
                page.directors = Directors(d.getString("s"), ints(d.getJSONArray("i")).toList().zip(ints(d.getJSONArray("n")).toList()))
            }
            pages[saved.getString("key")] = page
        }
    }

    private fun numbers(a: IntArray) = JSONArray(a.toList())
    private fun ints(a: JSONArray) = IntArray(a.length()) { a.getInt(it) }

    private companion object {
        const val VERSION = 1
        const val MAX_PAGES = 4
    }
}
