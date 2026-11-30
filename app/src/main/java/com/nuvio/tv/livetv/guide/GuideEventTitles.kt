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
    // The broadcaster can include region separators, nested call signs, or a truncated closing bracket.
    private val feedSuffixStart = Regex("""\s*\([\p{L}\p{N}][^()·•\r\n]{0,47}[·•]\s*""")
    private val dateSuffix = Regex(
        """(?:\s*(?:\(\d{4}-\d\d-\d\d[ T][^()]+\)|(?:[A-Za-z]{3}\s+\d{1,2}\s+)?\d{1,2}:\d\d(?:\s*[AP]M)?\s+(?:[EP][DS]?T|GMT|UTC))){1,2}\s*$""",
        RegexOption.IGNORE_CASE,
    )
    // A season (2026/2027) or a round (1/8) belongs to the surrounding title.
    private val separators = Regex("""[|║]|(?<!\d)/|/(?!\d)""")
    private val newMark = Regex("""^\s*new\s*[:|–-]|[(\[]\s*new\s*[)\]]""", RegexOption.IGNORE_CASE)
    private val regions = Locale.getISOCountries().toSet() + "UK"
    private val regionMarker = Regex("""\[([A-Z]{2})]|\(([A-Z]{2})\)|^\s*([A-Z]{2})(?:\s*:|\s+(?=\())""")
    private val genericSlot = Regex(
        """(?:(?:live\s+)?(?:events?|channels?)|ppv|pay[ -]per[ -]view|espn(?:\+|\s+plus)(?:\s+ppv)?)\s*(?:[#:-]?\s*\d+)?|#?\d+""",
        RegexOption.IGNORE_CASE,
    )
    private val structuralWords = Regex(
        """(?<![a-z])(?:live|next|vs|v|at|sd|hd|fhd|uhd|hdr|4k|8k|\d{3,4}[pi]\d*|\d{2,3}\s*fps|""" +
            """hevc|raw|vip|ppv|nfl|nba|wnba|mlb|nhl|khl|ufc|fifa|uefa|atp|wta|espn|fc|euroleague|eurocup)(?![a-z])""",
        RegexOption.IGNORE_CASE,
    )
    // Common provider descriptions of live coverage. Team names, accents and competition names
    // alone don't identify the language of a Latin-script title.
    private const val livePhrase = """(?:en (?:vivo|directo|direct)|ao vivo|in diretta|na żywo|canlı yayın|přímý přenos|trực tiếp|în direct|live[- ]übertragung|uživo)"""
    private const val roundPhrase = """(?:cuartos de final|quarts de finale|quartas de final|quarti di finale|viertelfinale|halbfinale)"""
    private val broadcastPhrase = Regex(
        """^\s*(?:$livePhrase|$roundPhrase)\s*(?:$|[:–—-])|(?:^|[\s:(\[–—-])$livePhrase\s*(?:\]|\))?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    // Match a sport when it's used as a heading or marked genre, even if both teams have English names.
    private const val sport = """(?:hokej(?: na (?:ledu|trawie mężczyzn))?|košarka|košarkaška pravila|turska košarka|""" +
        """(?:ameriški |am\. )?nogomet|američki fudbal|odbojka|rukomet|bejzbol|ishockey|jääkiekko|""" +
        """koszykówka(?: (?:mężczyzn|kobiet))?|basketboll|basketbols|béisbol|fútbol(?: americano)?|fußball|""" +
        """futebol|pallacanestro|baloncesto|basquetebol|kosárlabda|""" +
        """баскетбол|кошарка|хоккей|хокей|футбол|μπάσκετ|ποδόσφαιρο|כדורסל|כדורגל|كرة القدم|كرة السلة|篮球|籃球|足球|冰球|野球|サッカー|농구|축구)"""
    private val sportLabel = Regex(
        """^\s*$sport(?:\s*\([mž]\))?\s*(?:$|[:.–—-])|,\s*$sport\s*(?=,|$)|\(\s*$sport\s*\)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val competitionLabel = Regex(
        """(?:^\s*|\s+[–—-]\s+)(?:liga mistrzów w hokeju|euroliga de baloncesto|copa mundial de béisbol|""" +
            """liga betclic basquetebol masculin[oa]|férfi kosárlabda|béisbol mlb|basketball:\s*em-kvalifikation for kvinder)\b|""" +
            """\bkošarka\s+(?:evroliga|vtb liga)\s*$|,\s*grupna faza\s*$""",
        RegexOption.IGNORE_CASE,
    )
    // Some sources repeat a translated heading after a dash instead of a dedicated language separator.
    private val englishSportSection = Regex(
        """\s+[–—-]\s+(?:ice hockey|hockey|basketball|baseball|football|soccer|volleyball|handball)\s*:\s*\p{L}""",
        RegexOption.IGNORE_CASE,
    )

    fun dedicatedTitle(name: String, group: String, slotTitle: String? = null): String? =
        slotTitle ?: name.takeIf { eventGroup.containsMatchIn(group) }

    private fun unwrappedTitle(title: String): String {
        val normalized = Normalizer.normalize(title, Normalizer.Form.NFKC)
        val footer = feedSuffixStart.find(normalized)
        val event = if (footer != null) normalized.substring(0, footer.range.first) else normalized
        return event.replace(newMark, "").trimEnd().replace(dateSuffix, "")
    }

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
            if (broadcastPhrase.containsMatchIn(part) || sportLabel.containsMatchIn(part) || competitionLabel.containsMatchIn(part)) {
                if (englishSportSection.containsMatchIn(part)) return false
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
