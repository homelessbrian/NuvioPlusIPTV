package com.nuvio.tv.livetv.mui

/** Moving several rows of a list together. The moved rows always keep their own order. */
internal object BlockMove {
    /** Brings [picked] together where [at] is. */
    fun gather(order: List<String>, picked: Set<String>, at: String): List<String> {
        val moving = order.filter { it in picked }
        val before = order.takeWhile { it != at }.filter { it !in picked }
        val after = order.filter { it !in picked }.drop(before.size)
        return before + moving + after
    }

    /** Moves [picked] (already together) [by] places, stopping at the ends of the list. */
    fun step(order: List<String>, picked: Set<String>, by: Int): List<String> {
        val first = order.indexOfFirst { it in picked }
        if (first < 0) return order
        val moving = order.filter { it in picked }
        val rest = order.filter { it !in picked }
        val to = (first + by).coerceIn(0, rest.size)
        return rest.take(to) + moving + rest.drop(to)
    }

    fun toEnd(order: List<String>, picked: Set<String>, top: Boolean): List<String> {
        val moving = order.filter { it in picked }
        val rest = order.filter { it !in picked }
        return if (top) moving + rest else rest + moving
    }
}
