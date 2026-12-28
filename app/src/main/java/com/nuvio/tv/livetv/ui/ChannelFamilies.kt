/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.LiveChannel
import java.io.File

/**
 * One copy of a channel. [country] is "" when it can't be told; [east] marks an East feed;
 * [language] is set only for a copy in the country's other language (French in Canada).
 */
internal class FamilyMember(val channel: LiveChannel, val country: String, val east: Boolean, val language: String = "")

/** Automatic switching may go to another country once every closer copy has failed. */
private const val SWITCH_TO_OTHER_COUNTRIES = true

/**
 * Every channel that has a copy, with its copies: the one answer used by the Backups list,
 * automatic switching, Multiview, series recordings and the guide's folded rows.
 */
internal class ChannelFamilies private constructor(private val families: List<List<FamilyMember>>) {
    private val byKey = HashMap<String, List<FamilyMember>>().apply {
        for (family in families) for (member in family) put(member.channel.key, family)
    }

    fun members(key: String): List<FamilyMember>? = byKey[key]

    /** The country of [key], or "" when it can't be told or it has no copies. */
    fun country(key: String): String = member(key)?.country.orEmpty()

    private fun member(key: String): FamilyMember? = byKey[key]?.firstOrNull { it.channel.key == key }

    /**
     * The other copies of [key]: the same country first, then other countries, then unknown
     * ones; inside each, the same language first, then the same East or unmarked feed. [order] is the user's Channel
     * Order, kept inside each of those.
     */
    fun backups(key: String, order: (List<LiveChannel>) -> List<LiveChannel> = { it }): List<LiveChannel> {
        val me = member(key) ?: return emptyList()
        val others = compatible(me)
        val countries = others.map { it.country }.filter { it.isNotEmpty() }.distinct().sorted()
        return sorted(me, others, order) { country ->
            when {
                country == me.country -> 0
                country.isEmpty() -> countries.size + 1
                else -> 1 + countries.indexOf(country)
            }
        }
    }

    /**
     * The order automatic switching tries: the same country, then unknown ones, then the rest,
     * and copies in another language after all of those.
     */
    fun automatic(key: String, order: (List<LiveChannel>) -> List<LiveChannel> = { it }): List<LiveChannel> {
        val me = member(key) ?: return emptyList()
        val others = compatible(me).filter { SWITCH_TO_OTHER_COUNTRIES || it.country == me.country || it.country.isEmpty() }
        return sorted(me, others, order, languageFirst = true) { country ->
            when {
                country == me.country -> 0
                country.isEmpty() -> 1
                else -> 2
            }
        }
    }

    /** Copies from [key]'s own country only (a series recording: another country airs differently). */
    fun sameCountry(key: String): List<LiveChannel> {
        val me = member(key) ?: return emptyList()
        return sorted(me, compatible(me).filter { it.country == me.country && it.language == me.language }, { it }) { 0 }
    }

    /** East and unmarked copies go together: providers' guide ids for one station rarely agree. */
    private fun compatible(me: FamilyMember): List<FamilyMember> =
        byKey.getValue(me.channel.key).filter { it.channel.key != me.channel.key }

    private inline fun sorted(
        me: FamilyMember, others: List<FamilyMember>, order: (List<LiveChannel>) -> List<LiveChannel>,
        languageFirst: Boolean = false, crossinline countryRank: (String) -> Int,
    ): List<LiveChannel> {
        val info = others.associateBy { it.channel.key }
        return order(others.map { it.channel }).sortedBy {
            val member = info.getValue(it.key)
            val language = if (member.language == me.language) 0 else if (languageFirst) 1_000_000 else 2
            language + countryRank(member.country) * 4 + if (member.east == me.east) 0 else 1
        }
    }

    /**
     * The guide's folded rows: one country, language and feed each. A copy with no known country joins
     * the only known one.
     */
    fun rowGroups(): List<List<LiveChannel>> = families.flatMap { family ->
        val only = family.map { it.country }.filter { it.isNotEmpty() }.distinct().singleOrNull().orEmpty()
        family.groupBy({ Triple(it.country.ifEmpty { only }, it.east, it.language) }, { it.channel }).values.filter { it.size > 1 }
    }

    companion object {
        private const val CACHE_MIN_CHANNELS = 1_000

        // Bare network labels need evidence of which affiliate the feed actually carries.
        internal val ambiguousName = Regex("""(?:(?:abc|cbs|nbc|fox|pbs|cw|the cw|my network tv|univision|telemundo|channel)(?:\s*\d+)?|\d+)""")
        internal val eventSlot = Regex("""(?:stream|event|match|ppv|live)(?:\s*\d+)?""")

        fun load(channels: List<LiveChannel>, cache: File?, checkpoint: () -> Unit = {}): ChannelFamilies =
            ChannelFamilies(if (cache != null && channels.size >= CACHE_MIN_CHANNELS) {
                GuideStationCache.groups(cache, channels) { match(it, checkpoint) }
            } else match(channels, checkpoint))

        /** Inline so a caller's checkpoint can abandon the whole pass. */
        inline fun match(channels: List<LiveChannel>, checkpoint: () -> Unit = {}): List<List<FamilyMember>> {
            val matchers = ChannelNameMatchers()
            val identities = GuideStationIdentities(matchers)
            // A unique name needs only a pointer to its first feed. Parse that feed again on
            // collision instead of keeping thousands of singleton buckets alive.
            val first = LinkedHashMap<String, LiveChannel>()
            val duplicates = HashMap<String, MutableList<Pair<LiveChannel, GuideStationIdentity>>>()
            var visited = 0
            for (ch in channels) {
                if (visited++ % 512 == 0) checkpoint()
                val identity = identities.from(ch) ?: continue
                // "Sports1" and "Sports 1" are one name.
                val name = identity.name.replace(" ", "")
                val original = first.putIfAbsent(name, ch) ?: continue
                if (matchers.forText(eventSlot, identity.name).matches()) continue
                duplicates.getOrPut(name) { arrayListOf(original to checkNotNull(identities.from(original))) }
                    .add(ch to identity)
            }
            val families = ArrayList<List<FamilyMember>>()
            for (name in first.keys) {
                if (visited++ % 512 == 0) checkpoint()
                val candidates = duplicates.remove(name) ?: continue
                val needsGuideId = matchers.forText(ambiguousName, candidates[0].second.name).matches()
                val sets = candidates.groupBy { (ch, identity) ->
                    // West and Pacific feeds stand apart; East and unmarked stay together.
                    val coast = identity.timeFeed?.takeIf { it != "east" }
                    coast to if (needsGuideId) identity.guideId.ifBlank { ch.key } else ""
                }
                for (set in sets.values) {
                    val distinct = set.distinctBy { it.first.key }
                    if (distinct.size < 2) continue
                    // A shared guide id settles an untagged copy's country.
                    val byGuide = HashMap<String, String>()
                    for ((_, identity) in distinct) {
                        if (identity.guideId.isNotEmpty() && identity.region != null) byGuide.putIfAbsent(identity.guideId, identity.region)
                    }
                    families.add(distinct.map { (ch, identity) ->
                        FamilyMember(ch, identity.region ?: byGuide[identity.guideId].orEmpty(), identity.timeFeed == "east",
                            identity.language.orEmpty())
                    })
                }
            }
            return families
        }
    }
}
