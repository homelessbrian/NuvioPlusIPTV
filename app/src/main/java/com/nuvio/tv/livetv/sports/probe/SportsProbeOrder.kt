package com.nuvio.tv.livetv.sports.probe

import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.SportsChannelSort

/**
 * A game's channel rows. With your channel order set (Channel Order) every feed gets its
 * own row in that order, with health and quality deciding ties; otherwise the normal order.
 */
internal fun sportsGameChannelRows(
    groups: List<List<ChannelMatch>>,
    checks: Map<String, SportsProbeResult>,
    automatic: Boolean,
    bestChannelFirst: Boolean,
    channelSort: SportsChannelSort? = null,
): List<List<ChannelMatch>> = sportsProbeChannelRows(groups, checks, automatic, bestChannelFirst, channelSort)

/** In an already ordered list, prefer confirmed feeds, then unchecked ones, then known failures. */
internal fun probeHealthRank(result: SportsProbeResult?): Int = when (result?.status) {
    SportsProbeStatus.WORKING -> 0
    SportsProbeStatus.UNAVAILABLE -> 2
    else -> 1
}

internal fun selectCheckedFeed(
    feeds: List<com.nuvio.tv.livetv.model.LiveChannel>, checks: Map<String, SportsProbeResult>
) = feeds.minByOrNull { probeHealthRank(checks[it.key]) }

/** Health takes priority. Compare like-status rows by quality when Best Channel First is on. */
internal fun sportsProbeChannelRows(
    groups: List<List<ChannelMatch>>,
    checks: Map<String, SportsProbeResult>,
    automatic: Boolean,
    bestChannelFirst: Boolean = true,
    channelSort: SportsChannelSort? = null,
): List<List<ChannelMatch>> {
    val advanced = channelSort?.takeIf { it.enabled }
    val failedKeys = checks.asSequence().filter { it.value.failedOver }.mapTo(HashSet()) { it.key }
    // A backup switch is evidence about one feed. Keep its siblings in their existing order and
    // show the failed copy at the end even when automatic checks are off or a source is preferred.
    val failedRows = if (failedKeys.isEmpty()) emptyList() else groups.asSequence().flatten()
        .filter { it.channel.key in failedKeys }.distinctBy { it.channel.key }.map(::listOf).toList()
    val remaining = if (failedRows.isEmpty()) groups else groups.mapNotNull { group ->
        group.filterNot { it.channel.key in failedKeys }.takeIf { it.isNotEmpty() }
    }
    if (!automatic && !bestChannelFirst && advanced == null) return if (failedRows.isEmpty()) groups else remaining + failedRows
    val candidates = remaining.flatten().distinctBy { it.channel.key }
    val quality = if (bestChannelFirst || advanced != null) candidates.associate { match ->
        match.channel.key to sportsRowQuality(match, if (automatic) checks[match.channel.key] else null)
    } else emptyMap()
    val byQuality = compareBy<ChannelMatch, SportsRowQuality?>(sportsQualityOrder) { quality[it.channel.key] }
    val byHealth = compareBy<ChannelMatch> {
        probeHealthRank(checks[it.channel.key])
    }
    // A sharper picture doesn't put a channel that's probably showing something else first.
    val byDoubt = compareBy<ChannelMatch> { it.doubtful }
    val ranked = when {
        automatic && bestChannelFirst -> candidates.sortedWith(byHealth.then(byDoubt).then(byQuality))
        automatic -> candidates.sortedWith(byHealth.then(byDoubt))
        bestChannelFirst -> candidates.sortedWith(byDoubt.then(byQuality))
        else -> candidates
    }
    // Show every feed separately and use health and quality as ties within the chosen priorities.
    val ordered = (advanced?.ordered(ranked) { quality[it.channel.key]?.height ?: 0 } ?: ranked).map { listOf(it) }
    return if (failedRows.isEmpty()) ordered else ordered + failedRows
}
