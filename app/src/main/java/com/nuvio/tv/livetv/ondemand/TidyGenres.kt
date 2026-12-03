package com.nuvio.tv.livetv.ondemand

/**
 * Tidy View's genres: one short, fixed list (instead of every name providers use), each a bit in
 * a title's genre number (items.tg). A title's genres come from nuvio-data's genre file (TMDB's
 * genres for the most watched titles), else from the provider's own genre text or the name of
 * the group it's in ("Comedy Movies").
 */
object TidyGenres {
    /** One of the genres. [en] is its English name, also TMDB's (used to show it in other languages). */
    data class Genre(val bit: Int, val en: String, val key: String) {
        val mask: Int get() = 1 shl bit
    }

    val ALL: List<Genre> = listOf(
        Genre(0, "Action & Adventure", "action"),
        Genre(1, "Animation", "animation"),
        Genre(2, "Comedy", "comedy"),
        Genre(3, "Crime", "crime"),
        Genre(4, "Documentary", "documentary"),
        Genre(5, "Drama", "drama"),
        Genre(6, "Family", "family"),
        Genre(7, "Fantasy", "fantasy"),
        Genre(8, "Science Fiction", "scifi"),
        Genre(9, "Horror", "horror"),
        Genre(10, "Mystery", "mystery"),
        Genre(11, "Thriller", "thriller"),
        Genre(12, "Romance", "romance"),
        Genre(13, "History", "history"),
        Genre(14, "Western", "western"),
        Genre(15, "Music", "music"),
        Genre(16, "Reality", "reality")
    )

    /** Every genre bit together (a title with none of them goes in Other). */
    val ANY: Int = ALL.fold(0) { m, g -> m or g.mask }

    /** Set on a title whose genres were only worked out from text (the genre file can replace them). */
    const val GUESS: Int = 1 shl 30

    fun byKey(key: String): Genre? = ALL.firstOrNull { it.key == key }

    /** Each genre's card colour (a muted hue, ARGB); null key = Other (neutral). */
    fun tint(key: String?): Long {
        val hue = when (key) {
            "action" -> 12f; "animation" -> 95f; "comedy" -> 45f; "crime" -> 215f; "documentary" -> 170f
            "drama" -> 268f; "family" -> 28f; "fantasy" -> 292f; "scifi" -> 188f; "horror" -> 352f
            "mystery" -> 240f; "thriller" -> 200f; "romance" -> 330f; "history" -> 38f; "western" -> 22f
            "music" -> 312f; "reality" -> 150f; else -> 210f
        }
        val sat = if (key == null) 0.12f else 0.5f
        return android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 0.42f)).toLong() and 0xFFFFFFFFL
    }

    /** TMDB's genre ids (movies and TV) to ours. TV's "Sci-Fi & Fantasy" is both. */
    private val TMDB: Map<Int, Int> = buildMap {
        fun put(id: Int, vararg keys: String) { put(id, keys.fold(0) { m, k -> m or byKey(k)!!.mask }) }
        put(28, "action"); put(12, "action"); put(10759, "action")
        put(16, "animation")
        put(35, "comedy")
        put(80, "crime")
        put(99, "documentary")
        put(18, "drama"); put(10766, "drama")
        put(10751, "family"); put(10762, "family")
        put(14, "fantasy"); put(10765, "fantasy", "scifi")
        put(878, "scifi")
        put(27, "horror")
        put(9648, "mystery")
        put(53, "thriller")
        put(10749, "romance")
        put(36, "history"); put(10752, "history"); put(10768, "history")
        put(37, "western")
        put(10402, "music")
        put(10764, "reality"); put(10767, "reality")
    }

    /** "35,18" (TMDB's genre ids) as our genre bits. */
    fun fromTmdbIds(ids: String): Int {
        var m = 0
        for (part in ids.split(',')) part.trim().toIntOrNull()?.let { m = m or (TMDB[it] ?: 0) }
        return m
    }

    /** Words in genre text or group names that mean each genre (English and the usual others). */
    private val WORDS: List<Pair<Int, Regex>> = listOf(
        "action" to "action|adventures?|acci[oó]n|aventur\\w*|abenteuer\\w*|azione|a[cç][aã]o|martial arts|superhero\\w*",
        "animation" to "animat\\w*|anime|cartoons?|animaci[oó]n|anima[cç][aã]o|zeichentrick\\w*|dessins? anim\\w*",
        "comedy" to "comed\\w*|kom[oö]die\\w*|commedia|com[eé]die|com[eé]dia|humou?r|sitcoms?|stand[- ]?up",
        "crime" to "crime|crimes|krimi\\w*|crimen|criminal|policial|polizi\\w*|gangsters?|policier|mafia",
        "documentary" to "document\\w*|docu\\w*|dokument\\w*|doku\\w*|documental\\w*",
        "drama" to "drama|dramas|dramma|drame|dramen|soaps?|telenovelas?|novelas?",
        "family" to "family|famil\\w*|kids?|children|childrens|enfants?|kinder|infantil\\w*|bambini",
        "fantasy" to "fantasy|fantas[iy]\\w*|fantastique|fant[aá]stic\\w*",
        "scifi" to "sci[- ]?fi|science[- ]fiction|ciencia[- ]ficci[oó]n|fic[cç][aã]o[- ]cient\\w*|fantascienza",
        "horror" to "horror\\w*|terror|horreur|scary|slasher",
        "mystery" to "myster\\w*|misterio|myst[eè]re|mistero",
        "thriller" to "thrill\\w*|suspen[sc]e|suspenso",
        "romance" to "romanc\\w*|romantic\\w*|romanti[kq]\\w*|rom[aâ]ntic\\w*|rom-?coms?",
        "history" to "histor\\w*|war|wars|guerra|guerre|krieg\\w*|military|militar\\w*|geschicht\\w*",
        "western" to "westerns?",
        "music" to "music\\w*|musik\\w*|m[uú]sica|musique|concerts?|konzert\\w*",
        "reality" to "reality|talk[- ]?shows?|game[- ]?shows?"
    ).map { (key, words) ->
        byKey(key)!!.mask to Regex("(?<!\\p{L})(?:$words)(?!\\p{L})", setOf(RegexOption.IGNORE_CASE))
    }

    /** Our genres in a provider's genre text ("Action, Comedy") or a group's name ("EN | Kids Movies"). */
    fun fromText(text: String?): Int {
        if (text.isNullOrBlank()) return 0
        var m = 0
        for ((mask, re) in WORDS) if (re.containsMatchIn(text)) m = m or mask
        return m
    }
}
