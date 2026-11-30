package com.nuvio.tv.livetv.guide

import com.nuvio.tv.livetv.data.isExplicitGuidePlaceholder
import java.lang.Character.UnicodeScript
import java.text.Normalizer
import java.util.Locale

/** Display text for dedicated guide events. It supplies no evidence about the stream's audio. */
internal object GuideEventTitles {
    private val eventGroup = Regex(
        """(?:^|[|:·•/–—-])\s*(?:live\s+)?events?(?=\s*(?:$|[|:·•/–—-]))|\b(?:ppv|pay[ -]per[ -]view)\b""",
        RegexOption.IGNORE_CASE,
    )
    // Dispatcharr appends the provider and broadcaster, e.g. "(Strong8K · BG: MAX SPORT 2 HD)".
    private val feedSuffix = Regex("""\s*\([^()]*[·•]\s*[A-Za-z]{2,3}\s*[:|][^()]*\)\s*$""")
    private val dateSuffix = Regex(
        """(?:\s*(?:\(\d{4}-\d\d-\d\d[ T][^()]+\)|(?:[A-Za-z]{3}\s+\d{1,2}\s+)?\d{1,2}:\d\d(?:\s*[AP]M)?\s+(?:[EP][DS]?T|GMT|UTC))){1,2}\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val separators = Regex("""[|/]""")
    private val newMark = Regex("""^\s*new\s*[:|–-]|[(\[]\s*new\s*[)\]]""", RegexOption.IGNORE_CASE)
    private val regions = Locale.getISOCountries().toSet() + "UK"
    private val regionMarker = Regex("""\[([A-Z]{2})]|\(([A-Z]{2})\)|^\s*([A-Z]{2})(?:\s*:|\s+(?=\())""")
    private val genericSlot = Regex(
        """(?:(?:live\s+)?(?:events?|channels?)|ppv|pay[ -]per[ -]view|espn(?:\+|\s+plus)(?:\s+ppv)?)\s*(?:[#:-]?\s*\d+)?|#?\d+""",
        RegexOption.IGNORE_CASE,
    )
    private val structuralWords = Regex(
        """(?<![a-z])(?:live|next|vs|v|at|sd|hd|fhd|uhd|hdr|4k|8k|\d{3,4}[pi]\d*|\d{2,3}\s*fps|""" +
            """hevc|raw|vip|ppv|nfl|nba|wnba|mlb|nhl|khl|ufc|fifa|uefa|atp|wta|espn|fc)(?![a-z])""",
        RegexOption.IGNORE_CASE,
    )
    // Common provider descriptions of live coverage. Team names, accents and competition names
    // alone don't identify the language of a Latin-script title.
    private const val livePhrase = """(?:en (?:vivo|directo|direct)|ao vivo|in diretta|na żywo|canlı yayın|přímý přenos|trực tiếp|în direct|live[- ]übertragung)"""
    private const val roundPhrase = """(?:cuartos de final|quarts de finale|quartas de final|quarti di finale|viertelfinale|halbfinale)"""
    private val broadcastPhrase = Regex(
        """^\s*(?:$livePhrase|$roundPhrase)\s*(?:$|[:–—-])|(?:^|[\s:(\[–—-])$livePhrase\s*(?:\]|\))?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    fun dedicatedTitle(name: String, group: String, slotTitle: String? = null): String? =
        slotTitle ?: name.takeIf { eventGroup.containsMatchIn(group) }

    private fun unwrappedTitle(title: String): String = Normalizer.normalize(title, Normalizer.Form.NFKC)
        .replace(newMark, "").trimEnd().replace(feedSuffix, "").replace(dateSuffix, "")

    private fun withoutRegion(segment: String): String =
        if (segment.trim() in regions) "" else regionMarker.replace(segment) { marker ->
            if (marker.groupValues.drop(1).any { it in regions }) "" else marker.value
        }

    /** A slot number or provider placeholder cannot stand in for a missing English event title. */
    fun isGenericSlotTitle(title: String): Boolean = separators.split(unwrappedTitle(title)).all { segment ->
        val label = withoutRegion(segment).trim(' ', '(', ')', '[', ']')
        genericSlot.matches(label) || isExplicitGuidePlaceholder(label)
    }

    fun isClearlyNonEnglish(title: String): Boolean {
        var foreign = false
        for (segment in separators.split(unwrappedTitle(title))) {
            val part = withoutRegion(segment)
            if (broadcastPhrase.containsMatchIn(part)) {
                foreign = true
                continue
            }
            val text = part.replace(structuralWords, "")
            var offset = 0
            var nonLatinLetters = 0
            while (offset < text.length) {
                val codePoint = text.codePointAt(offset)
                offset += Character.charCount(codePoint)
                if (!Character.isLetter(codePoint)) continue
                when (UnicodeScript.of(codePoint)) {
                    UnicodeScript.LATIN -> return false
                    UnicodeScript.COMMON, UnicodeScript.INHERITED, UnicodeScript.UNKNOWN -> Unit
                    else -> nonLatinLetters++
                }
            }
            if (nonLatinLetters >= 2) foreign = true
        }
        return foreign
    }
}
