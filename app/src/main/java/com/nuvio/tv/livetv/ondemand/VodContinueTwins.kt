package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.home.isSeriesTypeCW

/**
 * Continue Watching: one card per title, even when it was watched both from your provider (On
 * Demand, or its download, saved under an On Demand id) and from your addons (saved under the
 * title's own id). Each way keeps its own place, so the same movie showed twice; only the one
 * watched last is shown, and removing that card removes the others with it.
 */
object VodContinueTwins {
    /** Shown card's id → the ids of the same title hidden behind it. */
    @Volatile private var hidden: Map<String, List<String>> = emptyMap()

    /** The ids of the same title hidden behind the card with [contentId]. */
    fun twinsOf(contentId: String): List<String> = hidden[contentId].orEmpty()

    /** [items], newest first, with each On Demand title's older copies taken out. */
    fun collapse(items: List<WatchProgress>): List<WatchProgress> {
        if (items.none { isOnDemand(it.contentId) }) {
            hidden = emptyMap()
            return items
        }
        val sorted = items.sortedByDescending { it.lastWatched }
        val byId = sorted.filterNot { isOnDemand(it.contentId) }.associateBy { it.contentId }
        fun keyOf(p: WatchProgress): String? {
            if (isOnDemand(p.contentId)) {
                // Its matched title, when that's the other copy's id.
                VodHomeIds.matchId(p.contentId)?.let { byId[it] }?.let { return nameKey(it) }
            }
            return nameKey(p)
        }
        val keys = sorted.map(::keyOf)
        val groups = sorted.indices.filter { keys[it] != null }.groupBy { keys[it]!! }
        val drop = HashSet<Int>()
        val twins = HashMap<String, MutableList<String>>()
        groups.values.forEach { idx ->
            // Only a title with an On Demand copy; everything else stays as it was.
            if (idx.size < 2 || idx.none { isOnDemand(sorted[it].contentId) }) return@forEach
            val shown = sorted[idx.first()].contentId
            idx.drop(1).forEach { i ->
                val id = sorted[i].contentId
                if (id == shown) return@forEach // another episode of the same show
                drop += i
                twins.getOrPut(shown) { mutableListOf() }.let { if (id !in it) it += id }
            }
        }
        hidden = twins
        return if (drop.isEmpty()) sorted else sorted.filterIndexed { i, _ -> i !in drop }
    }

    private fun isOnDemand(contentId: String) = VodHomeIds.uidOf(contentId) != null

    private fun nameKey(p: WatchProgress): String? {
        val name = OnDemandDatabase.displayTitle(p.name).lowercase()
            // Only a believable release year: "Blade Runner 2049" isn't "Blade Runner".
            .replace(TRAILING_YEAR) { m -> if (m.value.filter(Char::isDigit).toInt() > OnDemandDatabase.latestYear()) m.value else "" }
            .filter { it.isLetterOrDigit() }
        if (name.isEmpty()) return null
        return (if (isSeriesTypeCW(p.contentType)) "s|" else "m|") + name
    }

    private val TRAILING_YEAR = Regex("""[\s(\[]*(19|20)\d{2}[)\]]?\s*$""")
}
