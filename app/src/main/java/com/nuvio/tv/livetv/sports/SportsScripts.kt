package com.nuvio.tv.livetv.sports

import java.lang.Character.UnicodeScript
import java.text.Normalizer

/**
 * Writing other than Latin, for matching guides and channel names in Hebrew, Arabic, Russian, Greek and so on.
 * Latin text is cleaned up by [SportsCatalog.norm] as it always was; this only says what happens to the rest.
 */
internal object SportsScripts {
    /** Vowel points, stress marks and the like are left out of these: guides write them or not. */
    private val MARKS_OPTIONAL = setOf(
        UnicodeScript.GREEK, UnicodeScript.CYRILLIC, UnicodeScript.HEBREW, UnicodeScript.ARABIC,
        UnicodeScript.ARMENIAN, UnicodeScript.SYRIAC,
    )

    /** Written without spaces between words: each character counts as a word, so a name is found as a phrase. */
    private val NO_SPACES = setOf(
        UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.THAI,
        UnicodeScript.LAO, UnicodeScript.KHMER, UnicodeScript.MYANMAR,
    )

    /** The long-vowel mark of Japanese, which Unicode files under no script of its own. */
    private fun isLongMark(c: Char) = c == '\u30FC' || c == '\uFF70'

    fun isForeign(c: Char): Boolean {
        if (c.code < 0x370) return false
        if (c == TATWEEL || isLongMark(c)) return true
        if (c.isSurrogate()) return false
        return when (UnicodeScript.of(c.code)) {
            UnicodeScript.LATIN, UnicodeScript.COMMON, UnicodeScript.INHERITED, UnicodeScript.UNKNOWN -> false
            else -> true
        }
    }

    /** Whether a word is long enough to look for in the guide: two letters will do in another alphabet ("다트"). */
    fun worthLooking(word: String): Boolean = word.length >= 3 || word.length == 2 && isForeign(word[0])

    fun isAlone(c: Char): Boolean = isLongMark(c) || (c.code >= 0x0E00 && !c.isSurrogate() && UnicodeScript.of(c.code) in NO_SPACES)

    /** What a foreign character is cleaned up to: a letter or digit, a space between words, or 0 to leave it out. */
    fun fold(c: Char): Char {
        if (c == TATWEEL) return NONE
        if (isLongMark(c)) return '\u30FC'
        if (c.isDigit()) return '0' + Character.digit(c, 10)
        val optional = UnicodeScript.of(c.code) in MARKS_OPTIONAL
        return when (c.category) {
            CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK ->
                if (optional) NONE else c
            else -> if (!c.isLetter()) ' ' else {
                val base = if (optional) Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0] else c
                when (val low = base.lowercaseChar()) {
                    'ς' -> 'σ'
                    'ى', 'ی' -> 'ي'
                    'ة' -> 'ه'
                    'ک' -> 'ك'
                    'ٱ' -> 'ا'
                    else -> low
                }
            }
        }
    }

    // ---- Words Hebrew and Arabic write onto the front of a name ("and", "the", "in", "to").

    private val HEBREW_PREFIXES = setOf("ו", "ה", "ב", "ל", "מ", "ש", "כ", "וה", "וב", "ול", "ומ", "וש", "וכ",
        "שה", "שב", "של", "שמ", "מה", "כש")
    private val ARABIC_PREFIXES = setOf("و", "ف", "ب", "ل", "ك", "ال", "وال", "فال", "بال", "كال", "وب", "ول",
        "لل", "ولل")
    private const val LONGEST_PREFIX = 3

    /** Whether a name starting with [c] can have one of those written onto it. */
    fun takesPrefix(c: Char): Boolean = c in '\u0590'..'\u06FF'

    private fun isPrefix(text: String, from: Int, to: Int): Boolean {
        if (to - from !in 1..LONGEST_PREFIX || !takesPrefix(text[from])) return false
        val part = text.substring(from, to)
        return part in HEBREW_PREFIXES || part in ARABIC_PREFIXES
    }

    /** Whether [term], found at [at], only has a prefix between it and the space before. */
    fun afterPrefix(text: String, at: Int): Boolean {
        val space = text.lastIndexOf(' ', at - 1)
        return space >= 0 && isPrefix(text, space + 1, at)
    }

    /** Arabic "to the": "ل" and "ال" are written "لل", so the name's own "ال" isn't all there. */
    fun hasContracted(text: String, term: String): Boolean =
        term.length > 3 && term.startsWith("ال") && term.substring(2).let { rest ->
            SportsCatalog.hasWord(text, "لل$rest") || SportsCatalog.hasWord(text, "ولل$rest")
        }

    /** [word] without what may be written onto its front, for lookups by a name's first word. */
    fun stems(word: String): List<String> {
        if (word.isEmpty() || !takesPrefix(word[0])) return emptyList()
        val out = ArrayList<String>(4)
        for (length in 1..LONGEST_PREFIX) {
            if (word.length - length < 2 || !isPrefix(word, 0, length)) continue
            val rest = word.substring(length)
            out += rest
            if (word.startsWith("لل") && length == 2 || word.startsWith("ولل") && length == 3) out += "ال$rest"
        }
        return out
    }

    private const val TATWEEL = '\u0640'
    private const val NONE = '\u0000'
}
