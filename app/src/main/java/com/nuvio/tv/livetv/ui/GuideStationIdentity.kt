package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.LiveChannel
import java.text.Normalizer
import java.util.Locale
import java.util.regex.Matcher

/** A station identity from raw playlist metadata. Display names and playback transport stay intact. */
internal data class GuideStationIdentity(
    val name: String,
    val region: String?,
    val timeFeed: String?,
    val guideId: String,
)

/** Owns the temporary name and group parsing state for one duplicate-feed index. */
internal class GuideStationIdentities(private val matchers: ChannelNameMatchers) {
    private companion object {
        const val MAX_CACHED_GROUPS = 4096

        private val countryCodes = Locale.getISOCountries().mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        private val countryTag = Regex(
            """^\s*(?:\|([a-z]{2,3})\||\[([a-z]{2,3})]|([a-z]{2,3})\s*(?:[:|]|\s-\s))\s*""",
            RegexOption.IGNORE_CASE,
        )
        private val guideCountry = Regex("""\.([a-z]{2})$""")
        private val timeRegion = Regex("""(?:east|west)(?=$|[.\-_])""")
        private val attPrefix = Regex("""^at&t\s*:\s*""")
        private val attGroup = Regex("""^at&t(?:$|\s)""")
        private val sportsPrefix = Regex("""^sp\s+-\s+""")
        private val usaSportsGroup = Regex("""^(?:\|na\|\s*)?usa\s+sports(?:$|\s)""")
        private val cbsSportsNetworkGuideIds = setOf("cbssportsnetwork.us", "us-cbs sports network usa")
        private val slingGroup = Regex("""(?:^|\s)sling\s+sports(?:$|\s)""")
        private val primeGroup = Regex("""(?:^|\s)prime\s+(?:sports|live)(?:$|\s)""")
        private val primePrefix = Regex("""^us-p\s*\|\s*""")
        private val slingSuffix = Regex("""\s+\(s\)\s*$""")
        private val brackets = Regex("""[\[\]()]""")
        private val audio = Regex("""(?<![\d.])[257]\.[01](?![\d.])""")
        private val quality = Regex(
            """\b(?:hd|fhd|uhd|sd|4k|8k|hevc|h\.?26[45]|1080[pi]|720p|2160p|\d{2,3}\s?fps|backup|bkp|bk|raw)\b"""
        )
        private val spaces = Regex("""\s+""")
    }

    private data class Group(
        val country: String?,
        val att: Boolean,
        val usaSports: Boolean,
        val sling: Boolean,
        val prime: Boolean,
        val affiliate: Boolean,
        val nhlPackage: Boolean,
    )

    private val groups = HashMap<String, Group>()

    fun from(channel: LiveChannel): GuideStationIdentity? {
        var label = fold(channel.name)
        val tag = matchers.forText(countryTag, label)
        val labelCountry = if (tag.find()) country(tag) else null
        if (labelCountry != null) label = label.substring(tag.end())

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
        if (group.sling) label = matchers.forText(slingSuffix, label).replaceAll("")

        val guideId = channel.tvgId.orEmpty().trim().lowercase(Locale.ROOT)
        val idMatch = matchers.forText(guideCountry, guideId)
        val idCountry = if (idMatch.find()) idMatch.group(1)?.let { if (it == "uk") "gb" else it } else null
        val groupRegion = if (group.nhlPackage) "us" else group.country?.takeIf { group.affiliate }
        val regionHint = labelCountry ?: idCountry ?: wrappedCountry ?: groupRegion
        if (regionHint == "us") label = normalizeUsStationLabel(label)
        if (group.nhlPackage && regionHint == "us") label = normalizeNhlTeam(label)
        var cleaned = matchers.forText(brackets, label).replaceAll(" ").replace("+", " plus ")
        if ('.' in cleaned) cleaned = matchers.forText(audio, cleaned).replaceAll(" ")
        cleaned = matchers.forText(quality, cleaned).replaceAll(" ")
            .filter { it.isLetterOrDigit() || it.isWhitespace() }.trim()
        cleaned = matchers.forText(spaces, cleaned).replaceAll(" ")
        val suffixCountry = when (cleaned) {
            "espn usa", "fox sports 1 us", "fox sports 1 usa", "fox sports 2 us", "fox sports 2 usa" -> "us"
            else -> null
        }
        val region = regionHint ?: suffixCountry
        if (cleaned.length < 2 || labelCountry != null && labelCountry != region ||
            idCountry != null && idCountry != region || wrappedCountry != null && wrappedCountry != region ||
            suffixCountry != null && suffixCountry != region
        ) return null
        val timeMatch = matchers.forText(timeRegion, guideId)
        val timeFeed = if (timeMatch.find()) timeMatch.group() else null
        val affiliate = if (region == "us") usAffiliateIdentity(label, guideId, group.affiliate) else null
        val name = affiliate ?: when (cleaned) {
            "espn 2" -> "espn2"
            "espn u" -> "espnu"
            "espn news", "espnews" -> "espnnews"
            else -> if (region != "us") cleaned else when (cleaned) {
                "espn 1", "espn1", "espn usa" -> "espn"
                "fox news channel" -> "fox news"
                "nbc golf", "nbc golf channel" -> "golf channel"
                "fs1", "fox sports 1 us", "fox sports 1 usa" -> "fox sports 1"
                "fs2", "fox sports 2 us", "fox sports 2 usa" -> "fox sports 2"
                "cbs sports" -> if (usaSportsLane && guideId in cbsSportsNetworkGuideIds) "cbs sports network" else cleaned
                else -> cleaned
            }
        }
        return GuideStationIdentity(name, region, timeFeed, guideId)
    }

    private fun groupFor(name: String): Group {
        val group = fold(name)
        val tag = matchers.forText(countryTag, group)
        val country = if (tag.find()) country(tag) else null
        val label = if (country != null) group.substring(tag.end()) else group
        return Group(
            country,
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

    private fun country(tag: Matcher): String? = when (val value = tag.group(1) ?: tag.group(2) ?: tag.group(3)) {
        "usa" -> "us"
        "uk" -> "gb"
        // A bare |NA| provider tag commonly means North America.
        "na" -> null
        else -> value?.takeIf { it in countryCodes }
    }
}
