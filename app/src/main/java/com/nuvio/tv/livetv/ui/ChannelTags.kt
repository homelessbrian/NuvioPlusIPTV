/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.ui

/**
 * The tags providers put in front of channel and group names: "CA| ", "|CA| ", "[CA] ", "CANADA: ",
 * "US VIP: ", "4K| UK - ". Only words on these lists count, so a brand before a separator
 * ("BBC | News", "FX - Movies") stays part of the name.
 */
internal object ChannelTags {
    /** [country] is the code as written ("ca", "ar"); "" means a region that names no one country. */
    data class Tag(val rest: String, val country: String?, val language: String?)

    /** These also mean a language or an English word; only the group or guide id can settle them. */
    val ambiguous = setOf("ar", "es", "it", "in")

    private val codes = ("us gb ca au nz ie fr de nl be es it pt br mx ar in pk tr gr pl ro se no dk fi ch at " +
        "za ae sa eg ph jp kr cn hk sg my th vn id il ru ua cz sk hu bg hr rs si al lt lv ee is mk ba").split(' ')

    private val names = mapOf(
        "usa" to "us", "uk" to "gb", "can" to "ca", "na" to "",
        "canada" to "ca", "united states" to "us", "america" to "us", "united kingdom" to "gb", "england" to "gb",
        "australia" to "au", "new zealand" to "nz", "ireland" to "ie", "france" to "fr", "germany" to "de",
        "deutschland" to "de", "netherlands" to "nl", "spain" to "es", "españa" to "es", "espana" to "es",
        "italy" to "it", "italia" to "it", "portugal" to "pt", "brazil" to "br", "brasil" to "br",
        "mexico" to "mx", "méxico" to "mx", "argentina" to "ar", "india" to "in", "pakistan" to "pk",
        "turkey" to "tr", "türkiye" to "tr", "greece" to "gr", "poland" to "pl", "romania" to "ro",
        "sweden" to "se", "norway" to "no", "denmark" to "dk", "finland" to "fi",
    )

    private val countries: Map<String, String> = codes.associateWith { it } + names

    /** A group may open with these without a separator ("CA ENTERTAINMENT", "Canada News"). */
    private val bareGroupWords = setOf("us", "usa", "uk", "ca", "au", "nz")

    private val providerWords = setOf("prime", "vip", "4k", "8k", "uhd", "fhd", "hd", "sd", "raw", "hevc", "h264", "h265")

    /** Providers' tags for French Canada: the country and the language in one word. */
    private val frenchCanada = setOf("cafr", "qc")

    val languages = mapOf(
        "fr" to "fr", "french" to "fr", "français" to "fr", "francais" to "fr",
        "es" to "es", "spanish" to "es", "español" to "es", "espanol" to "es",
    )

    private val separated = Regex("""^([^:|┃▎•»~_/\[\]()]{1,24}?)(?:\s*[:|┃▎•»~_/]|\s+-\s+)\s*""")
    private val bracketed = Regex("""^[\[(]([^\])]{1,24})[\])]\s*""")
    private val spaces = Regex("""\s+""")

    fun countryCode(written: String): String? = countries[written]

    private fun words(head: String): List<String> = head.split(spaces)
        .map { word -> word.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }

    private fun trimDecoration(text: String): String {
        var start = 0
        while (start < text.length && !text[start].isLetterOrDigit() && text[start] != '[' && text[start] != '(') start++
        return if (start == 0) text else text.substring(start)
    }

    /** Takes the tags off the front of an already folded (lowercase) name. */
    fun strip(label: String, matchers: ChannelNameMatchers): Tag {
        var rest = trimDecoration(label)
        var country: String? = null
        var language: String? = null
        for (round in 0 until 3) {
            val pattern = when {
                rest.startsWith("[") || rest.startsWith("(") -> bracketed
                rest.any { it in ":|┃▎•»~_/-" } -> separated
                else -> break
            }
            val match = matchers.forText(pattern, rest)
            if (!match.find()) break
            val head = match.group(1).orEmpty().trim()
            val end = match.end()
            var found: String? = countries[head]
            var spoken: String? = null
            if (found == null && head in frenchCanada) {
                found = "ca"
                spoken = "fr"
            } else if (found == null) {
                val parts = words(head)
                if (parts.isEmpty()) break
                var known = true
                for (part in parts) {
                    val code = countries[part]
                    when {
                        part in frenchCanada -> {
                            found = "ca"
                            spoken = "fr"
                        }
                        part in providerWords -> {}
                        found != null && part in languages -> spoken = languages[part]
                        code != null -> found = code
                        else -> known = false
                    }
                }
                if (!known) break
            }
            val next = trimDecoration(rest.substring(end))
            if (next.isEmpty()) break
            rest = next
            if (country == null) country = found
            if (language == null) language = spoken
        }
        return Tag(rest, country, language)
    }

    /** The country and language a channel group's name states. */
    fun group(folded: String, matchers: ChannelNameMatchers): Tag {
        val tag = strip(folded, matchers)
        // "|NA|" names a region only; the words after it may still name the country.
        if (!tag.country.isNullOrEmpty()) return tag
        val parts = words(tag.rest)
        val first = parts.firstOrNull() ?: return tag
        if (first in frenchCanada) return Tag(tag.rest, "ca", "fr")
        val country = parts.getOrNull(1)?.let { names["$first $it"] }
            ?: names[first]?.takeIf { it.isNotEmpty() && (first.length > 3 || first in bareGroupWords) }
            ?: first.takeIf { it in bareGroupWords }?.let { countries[it] }
        val language = if (country != null) parts.getOrNull(1)?.let { languages[it] } else null
        return Tag(tag.rest, country ?: tag.country, language ?: tag.language)
    }
}
