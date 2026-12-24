package com.nuvio.tv.livetv.data

/**
 * One guide read's table of the text that repeats from show to show (titles, categories, episode
 * numbers, picture links), so each is held once. In place of `String.intern()`, whose app-wide
 * table took about a fifth of a big guide's reading time on a TV box.
 */
internal class RepeatedText(private val limit: Int = LIMIT) {
    private val values = HashMap<String, String>()

    /** [value], or the equal string handed in before. Past [limit] different strings, new ones are left as they are. */
    fun share(value: String): String {
        values[value]?.let { return it }
        if (values.size < limit) values[value] = value
        return value
    }

    private companion object {
        const val LIMIT = 50_000
    }
}
