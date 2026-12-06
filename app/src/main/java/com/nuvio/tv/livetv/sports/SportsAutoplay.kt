package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.sports.probe.SportsProbeResult
import com.nuvio.tv.livetv.sports.probe.SportsProbeStatus
import com.nuvio.tv.livetv.sports.probe.sportsProbeChannelRows

enum class SportsAutoplayMode { OFF, IMMEDIATE, CHECK }

internal object SportsAutoplay {
    const val DEFAULT_CHECKS = 3
    const val PER_STREAM_MS = 7_000L
    val checkChoices = listOf(1, 2, 3, 4, 5)

    fun checkCount(count: Int): Int = count.takeIf { it in checkChoices } ?: DEFAULT_CHECKS

    fun checkWindow(count: Int): Long = minOf(20_000L, PER_STREAM_MS * count.coerceIn(1, checkChoices.last()) + 1_000L)

    fun candidates(matches: List<ChannelMatch>, sort: SportsChannelSort): List<ChannelMatch> =
        sort.ordered(matches.distinctBy { it.channel.key }) { 0 }

    fun pick(
        ranked: List<ChannelMatch>, checks: Map<String, SportsProbeResult>, sort: SportsChannelSort,
        eligible: (ChannelMatch) -> Boolean,
    ): ChannelMatch? {
        val confirmed = ranked.filter {
            checks[it.channel.key]?.let { check -> check.status == SportsProbeStatus.WORKING && !check.failedOver } == true
        }
        return confirmed.firstOrNull { SportsChannelSort.isPicked(it) && eligible(it) }
            ?: sportsProbeChannelRows(confirmed.map(::listOf), checks, automatic = true, channelSort = sort)
            .firstNotNullOfOrNull { it.first().takeIf(eligible) }
    }
}
