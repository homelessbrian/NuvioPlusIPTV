package com.nuvio.tv.livetv.model

/**
 * The automatic orders for the category list (Category options > Sort categories). "custom" (your own
 * order, set with Move up / Move down), "playlist" and "name" (A to Z) are handled where the list is built;
 * this holds the others. Pure Kotlin with no Android in it, so it is tested on its own.
 */
internal object GroupSorting {
    /** Every mode in the order the menu lists them. */
    val MODES = listOf("custom", "playlist", "name", "name_desc", "size", "size_asc", "region", "type")

    /** Modes this object sorts ([sort] returns null for the others). */
    fun handles(mode: String) = mode == "name_desc" || mode == "size" || mode == "size_asc" || mode == "region" || mode == "type"

    /**
     * [regular] in the order of [mode], or null when [mode] is not one of this object's.
     * [lead] keeps your own groups first and (with playlist headings on) each playlist's groups together.
     * [regionOf] names the country of a title (null: none), for "region".
     */
    fun sort(
        mode: String,
        regular: List<ChannelGroup>,
        lead: (ChannelGroup) -> Int,
        regionOf: (String) -> String?,
    ): List<ChannelGroup>? {
        val byName = compareBy<ChannelGroup> { it.title.lowercase() }
        val ordered = when (mode) {
            "name_desc" -> regular.sortedWith(compareBy<ChannelGroup> { lead(it) }.thenByDescending { it.title.lowercase() })
            // The biggest categories first (a category of 3 channels never hides one of 300).
            "size" -> regular.sortedWith(compareBy<ChannelGroup> { lead(it) }.thenByDescending { it.count }.then(byName))
            "size_asc" -> regular.sortedWith(compareBy<ChannelGroup> { lead(it) }.thenBy { it.count }.then(byName))
            // By country (A to Z); categories that name no country come last, worldwide ones just before them.
            "region" -> regular.sortedWith(
                compareBy<ChannelGroup> { lead(it) }
                    .thenBy { regionRank(regionOf(it.title)) }
                    .thenBy { regionOf(it.title).orEmpty() }
                    .then(byName)
            )
            // By what is in them: sports, news, movies, series, kids, music, documentaries, the rest.
            "type" -> regular.sortedWith(compareBy<ChannelGroup> { lead(it) }.thenBy { kindOf(it.title) }.then(byName))
            else -> return null
        }
        return ordered
    }

    private const val GLOBE = "*globe"
    private fun regionRank(code: String?) = when (code) { null -> 2; GLOBE -> 1; else -> 0 }

    /** 0 sports, 1 news, 2 movies, 3 series, 4 kids, 5 music, 6 documentaries, 7 anything else. */
    fun kindOf(title: String): Int {
        val t = title.lowercase()
        fun has(vararg w: String) = w.any { it in t }
        return when {
            has("sport", "football", "soccer", "match", "liga", "premier", "nba", "nfl", "ufc", "dazn", "bein", "racing", "tennis") -> 0
            has("news", "info", "actualit", "nachricht", "notizie") -> 1
            has("movie", "cinema", "film", "vod", "kino") -> 2
            has("series", "serie", "show", "drama") -> 3
            has("kid", "child", "cartoon", "junior", "anime", "enfant") -> 4
            has("music", "musique", "mtv", "hits", "radio") -> 5
            has("doc", "discovery", "nature", "history", "explor", "geo") -> 6
            else -> 7
        }
    }
}
