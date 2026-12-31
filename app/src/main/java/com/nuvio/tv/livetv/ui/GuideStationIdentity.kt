package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.LiveChannel
import java.text.Normalizer
import java.util.Locale

/** A station identity from raw playlist metadata. Display names and playback transport stay intact. */
internal data class GuideStationIdentity(
    val name: String,
    val region: String?,
    val timeFeed: String?,
    val guideId: String,
    /** "fr" for a French Canadian copy: the same channel, tried after the unmarked ones. */
    val language: String?,
)

/** Owns the temporary name and group parsing state for one duplicate-feed index. */
internal class GuideStationIdentities(private val matchers: ChannelNameMatchers) {
    private companion object {
        const val MAX_CACHED_GROUPS = 4096

        private val guideCountry = Regex("""\.([a-z]{2})$""")
        private val timeRegion = Regex("""(?:east|west)(?=$|[.\-_])""")
        private val attPrefix = Regex("""^at&t\s*:\s*""")
        private val attGroup = Regex("""^at&t(?:$|\s)""")
        private val sportsPrefix = Regex("""^sp\s+-\s+""")
        // A TV package or league written in front of a station: "NBA: ...", "AT&T - ...".
        private val packagePrefix = Regex("""^(at&t|nba|nfl|nhl|mlb)(?:\s*:|\s+-)\s+""")
        private val usaSportsGroup = Regex("""^(?:\|na\|\s*)?usa\s+sports(?:$|\s)""")
        private val cbsSportsNetworkGuideIds = setOf("cbssportsnetwork.us", "us-cbs sports network usa")
        private val slingGroup = Regex("""(?:^|\s)sling\s+sports(?:$|\s)""")
        private val primeGroup = Regex("""(?:^|\s)prime\s+(?:sports|live)(?:$|\s)""")
        private val primePrefix = Regex("""^us-p\s*\|\s*""")
        private val slingSuffix = Regex("""\s+\(s\)\s*$""")
        private val brackets = Regex("""[\[\]()]""")
        private val audio = Regex("""(?<![\d.])[257]\.[01](?![\d.])""")
        private val quality = Regex(
            """\b(?:hd|fhd|uhd|sd|lq|vip|4k|8k|hevc|h\.?26[45]|1080[pi]|720p|2160p|3840p|\d{2,3}\s?fps|backup|bkp|bk|raw)\b"""
        )
        private val spaces = Regex("""\s+""")
        private val countrySuffix = Regex("""(?:[\[(]\s*(us|usa|uk|gb|ca|au|nz|ie)\s*[\])]|\|\s*(us|usa|uk|ca|au|nz)\s*$)""")
        private val languageSuffix = Regex("""[\[(]\s*(fr|french|français|francais|es|spanish|español|espanol)\s*[\])]""")
        private val coastSuffix = Regex("""\(\s*([ew])\s*\)""")
        /** "IT| MOVIES" may not be Italy; "ITALY MOVIES" is. */
        private val ambiguousCode = Regex("""^[^\p{L}]*(?:ar|es|it|in)(?![\p{L}])""")
        /** An accent on a Latin letter: "Écran" and "Ecran" are one word. */
        private val latinAccents = Regex("""(?<=[a-z])[\u0300-\u036f]+""")
        // "01" is 1; a longer run ("001") numbers a slot and stays.
        private val leadingZeros = Regex("""\b0(?=\d\b)""")
        private val beforeDirection = setOf("middle", "far", "big", "north", "south", "mid")
    }

    private data class Group(
        val country: String?,
        val language: String?,
        val att: Boolean,
        val usaSports: Boolean,
        val sling: Boolean,
        val prime: Boolean,
        val affiliate: Boolean,
        val nhlPackage: Boolean,
    )

    private val groups = HashMap<String, Group>()

    fun from(channel: LiveChannel): GuideStationIdentity? {
        val tag = ChannelTags.strip(fold(channel.name), matchers)
        var label = tag.rest

        val group = groups[channel.group] ?: groupFor(channel.group).also {
            if (groups.size < MAX_CACHED_GROUPS) groups[channel.group] = it
        }
        val usaSportsLane = group.usaSports && matchers.forText(sportsPrefix, label).find()
        val wrappedCountry = when {
            group.att && matchers.forText(attPrefix, label).find() -> {
                label = matchers.forText(attPrefix, label).replaceFirst("")
                group.country
            }
            group.country == "us" && group.prime && matchers.forText(primePrefix, label).find() -> {
                label = matchers.forText(primePrefix, label).replaceFirst("")
                "us"
            }
            usaSportsLane -> {
                label = matchers.forText(sportsPrefix, label).replaceFirst("")
                "us"
            }
            else -> null
        }
        label = withoutPackage(label)
        if (group.sling) label = matchers.forText(slingSuffix, label).replaceAll("")

        val guideId = channel.tvgId.orEmpty().trim().lowercase(Locale.ROOT)
        val idCountry = if ('.' in guideId) {
            val idMatch = matchers.forText(guideCountry, guideId)
            if (idMatch.find()) idMatch.group(1)?.let(ChannelTags::countryCode) else null
        } else null

        /** What a code written in the name means here: null when it can't be told. */
        fun resolve(written: String?): String? = when {
            written.isNullOrEmpty() -> null
            written in ChannelTags.ambiguous -> group.country ?: idCountry
            written == "ca" && group.country == "us" -> "us" // California
            else -> written
        }

        var language = tag.language ?: group.language
        var coast: String? = null
        var written = tag.country
        if ('(' in label || '[' in label || '|' in label) {
            val suffix = matchers.forText(countrySuffix, label)
            if (suffix.find()) {
                if (written == null) written = (suffix.group(1) ?: suffix.group(2))?.let(ChannelTags::countryCode)
                label = matchers.forText(countrySuffix, label).replaceAll(" ").trim()
            }
            val spoken = matchers.forText(languageSuffix, label)
            if (spoken.find()) {
                language = ChannelTags.languages[spoken.group(1)]
                label = matchers.forText(languageSuffix, label).replaceAll(" ").trim()
            }
            val side = matchers.forText(coastSuffix, label)
            if (side.find()) {
                coast = if (side.group(1) == "e") "east" else "west"
                label = matchers.forText(coastSuffix, label).replaceAll(" ").trim()
            }
        }
        val labelCountry = resolve(written)
        val groupRegion = if (group.nhlPackage) "us" else group.country
        val regionHint = labelCountry ?: idCountry ?: wrappedCountry ?: groupRegion
        if (regionHint == "us") label = normalizeUsStationLabel(label)
        if (group.nhlPackage && regionHint == "us") label = normalizeNhlTeam(label)
        val cleaned = if (plainStationLabel(label)) label else {
            var text = matchers.forText(brackets, label).replaceAll(" ").replace("+", " plus ").replace("&", " and ")
            if ('.' in text) text = matchers.forText(audio, text).replaceAll(" ")
            text = matchers.forText(quality, text).replaceAll(" ")
                .filter { it.isLetterOrDigit() || it.isWhitespace() }.trim()
            matchers.forText(spaces, text).replaceAll(" ")
        }
        val words = cleaned.split(' ').filterTo(ArrayList()) { it.isNotEmpty() }
        var trailing: String? = null
        while (words.size > 1) {
            val last = words.last()
            when {
                (last == "east" || last == "west" || last == "pacific") && words[words.size - 2] !in beforeDirection -> coast = last
                last == "uk" || last == "usa" || last == "au" || last == "nz" -> trailing = ChannelTags.countryCode(last)
                last in ChannelTags.languages -> language = ChannelTags.languages[last]
                else -> break
            }
            words.removeAt(words.lastIndex)
        }
        if (words.size > 1 && words[0] == "the" && words[1] != "cw") words.removeAt(0)
        // "Comedy Channel" is "Comedy"; a one-word name ("Golf Channel") needs the word.
        if (words.size > 2 && words.last() == "channel") words.removeAt(words.lastIndex)
        var station = unaccented(words.joinToString(" "))
        if ('0' in station) station = matchers.forText(leadingZeros, station).replaceAll("")
        val suffixCountry = trailing ?: when (station) {
            "espn usa", "fox sports 1 us", "fox sports 1 usa", "fox sports 2 us", "fox sports 2 usa" -> "us"
            else -> null
        }
        val region = regionHint ?: suffixCountry
        if (station.length < 2 || labelCountry != null && labelCountry != region ||
            idCountry != null && idCountry != region || wrappedCountry != null && wrappedCountry != region ||
            suffixCountry != null && suffixCountry != region
        ) return null
        val idFeed = if ("east" in guideId || "west" in guideId) {
            val timeMatch = matchers.forText(timeRegion, guideId)
            if (timeMatch.find()) timeMatch.group() else null
        } else null
        val timeFeed = coast ?: idFeed
        val affiliate = if (region == "us") usAffiliateIdentity(label, guideId, group.affiliate) else null
        val base = affiliate ?: when (station) {
            "espn 2" -> "espn2"
            "espn u" -> "espnu"
            "espn news", "espnews" -> "espnnews"
            else -> if (region != "us") station else when (station) {
                "espn 1", "espn1", "espn usa" -> "espn"
                "fox news channel" -> "fox news"
                "nbc golf", "nbc golf channel" -> "golf channel"
                "fs1", "fox sports 1 us", "fox sports 1 usa" -> "fox sports 1"
                "fs2", "fox sports 2 us", "fox sports 2 usa" -> "fox sports 2"
                "cbs sports" -> if (usaSportsLane && guideId in cbsSportsNetworkGuideIds) "cbs sports network" else station
                else -> station
            }
        }
        // "(FR)" on a French channel says nothing new. In Canada it is a copy to try last (many
        // channels there are only French, and providers mark just some copies). Elsewhere it is
        // another feed.
        val other = language?.takeIf { it != mainLanguage(region) }
        val canadianFrench = region == "ca" && other == "fr"
        val name = if (other == null || canadianFrench) base else "$base $other~"
        return GuideStationIdentity(name, region, timeFeed, guideId, other.takeIf { canadianFrench })
    }

    /** "NBA: Summit TV" is Summit TV; "NBA: TV" and "NHL: Summit Hawks" keep their tag. */
    private fun withoutPackage(label: String): String {
        if (':' !in label && '-' !in label) return label
        val match = matchers.forText(packagePrefix, label)
        if (!match.find()) return label
        val rest = label.substring(match.end())
        var plain = matchers.forText(quality, rest).replaceAll(" ")
        plain = matchers.forText(brackets, plain).replaceAll(" ")
        val words = plain.split(' ').filter { it.isNotEmpty() && it != "east" && it != "west" && it != "pacific" }
        val station = words.size >= 2 && (match.group(1) == "at&t" || words.last() == "tv" || words.last() == "network")
        return if (station) rest else label
    }

    private fun unaccented(text: String): String {
        if (text.all { it.code < 128 }) return text
        val parts = Normalizer.normalize(text, Normalizer.Form.NFD)
        return Normalizer.normalize(matchers.forText(latinAccents, parts).replaceAll(""), Normalizer.Form.NFC)
    }

    private fun mainLanguage(country: String?): String? = when (country) {
        "fr" -> "fr"
        "es", "mx", "ar" -> "es"
        else -> null
    }

    private fun groupFor(name: String): Group {
        val group = fold(name)
        val tag = ChannelTags.group(group, matchers)
        val country = tag.country?.takeIf { it.isNotEmpty() && (it !in ChannelTags.ambiguous || !ambiguousCode.containsMatchIn(group)) }
        val label = tag.rest
        return Group(
            country,
            tag.language,
            att = matchers.forText(attGroup, label).find(),
            usaSports = matchers.forText(usaSportsGroup, group).find(),
            sling = matchers.forText(slingGroup, label).find(),
            prime = matchers.forText(primeGroup, label).find(),
            affiliate = isUsAffiliateGroup(label),
            nhlPackage = isUsNhlPackage(label) && (country == "us" || label.startsWith("|na|") || label.startsWith("usa ")),
        )
    }

    private fun fold(name: String): String =
        (if (name.any { it.code > 127 }) Normalizer.normalize(name, Normalizer.Form.NFKC) else name)
            .trim().lowercase(Locale.ROOT)
}

/**
 * Ordinary folded labels already have the spacing and alphabet the station matcher needs.
 * Any possible quality or backup token goes through the original regexes, including split
 * frame rates ("60 fps"). Keep this conservative for both names and backup lookup.
 */
internal fun plainStationLabel(text: String): Boolean {
    var start = 0
    for (i in 0..text.length) {
        if (i < text.length) {
            val c = text[i]
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9') continue
            if (c != ' ') return false
        }
        val length = i - start
        if (length == 0) return false
        when (text[start].lowercaseChar()) {
            'a' -> if (length == 3 || length == 9) return false
            'h', 'b', 'r', 's', 'f', 'u', 'v', 'l' -> if (length in 2..6) return false
            in '0'..'9' -> if (length in 2..6 && (text[i - 1] !in '0'..'9' ||
                text.startsWith("720", start) || text.startsWith("1080", start) ||
                text.startsWith("2160", start))) return false
        }
        start = i + 1
    }
    return true
}
