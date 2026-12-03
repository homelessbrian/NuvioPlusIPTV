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
) {
    companion object {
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
        private val slingSuffix = Regex("""\s+\(s\)\s*$""")
        private val brackets = Regex("""[\[\]()]""")
        private val audio = Regex("""(?<![\d.])[257]\.[01](?![\d.])""")
        private val quality = Regex(
            """\b(?:hd|fhd|uhd|sd|4k|8k|hevc|h\.?26[45]|1080[pi]|720p|2160p|\d{2,3}\s?fps|backup|bkp|bk|raw)\b"""
        )
        private val spaces = Regex("""\s+""")

        fun from(channel: LiveChannel): GuideStationIdentity? {
            var label = fold(channel.name)
            val tag = countryTag.find(label)
            val labelCountry = tag?.let(::country)
            if (tag != null && labelCountry != null) label = label.substring(tag.range.last + 1)

            val group = fold(channel.group)
            val groupTag = countryTag.find(group)
            val groupCountry = groupTag?.let(::country)
            val groupLabel = if (groupTag != null && groupCountry != null) group.substring(groupTag.range.last + 1) else group
            val usaSportsLane = sportsPrefix.containsMatchIn(label) && usaSportsGroup.containsMatchIn(group)
            val wrappedCountry = when {
                attPrefix.containsMatchIn(label) && attGroup.containsMatchIn(groupLabel) -> {
                    label = label.replaceFirst(attPrefix, "")
                    groupCountry
                }
                usaSportsLane -> {
                    label = label.replaceFirst(sportsPrefix, "")
                    "us"
                }
                else -> null
            }
            if (slingGroup.containsMatchIn(groupLabel)) label = label.replace(slingSuffix, "")

            val guideId = channel.tvgId.orEmpty().trim().lowercase(Locale.ROOT)
            val idCountry = guideCountry.find(guideId)?.groupValues?.get(1)?.let { if (it == "uk") "gb" else it }
            val cleaned = label.replace(brackets, " ").replace("+", " plus ").replace(audio, " ").replace(quality, " ")
                .filter { it.isLetterOrDigit() || it.isWhitespace() }.trim().replace(spaces, " ")
            val suffixCountry = when (cleaned) {
                "espn usa", "fox sports 1 us", "fox sports 1 usa", "fox sports 2 us", "fox sports 2 usa" -> "us"
                else -> null
            }
            val territories = listOfNotNull(labelCountry, idCountry, wrappedCountry, suffixCountry).distinct()
            if (territories.size > 1 || cleaned.length < 2) return null
            val region = territories.singleOrNull()
            val name = when (cleaned) {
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
            return GuideStationIdentity(name, region, timeRegion.find(guideId)?.value, guideId)
        }

        private fun fold(name: String): String =
            (if (name.any { it.code > 127 }) Normalizer.normalize(name, Normalizer.Form.NFKC) else name)
                .trim().lowercase(Locale.ROOT)

        private fun country(tag: MatchResult): String? = when (val value = tag.groupValues.drop(1).first(String::isNotBlank)) {
            "usa" -> "us"
            "uk" -> "gb"
            // A bare |NA| provider tag commonly means North America.
            "na" -> null
            else -> value.takeIf { it in countryCodes }
        }
    }
}
