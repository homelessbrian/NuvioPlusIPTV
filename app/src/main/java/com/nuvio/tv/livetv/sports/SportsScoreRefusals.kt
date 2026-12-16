/*
 * Contributed by ghbarker (2026) for Nuvio + IPTV.
 * https://github.com/homelessbrian/NuvioPlusIPTV/pull/375
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sports

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal enum class SportsScoreProvider(val label: String) {
    ESPN("ESPN"), HOCKEY_TECH("HockeyTech"), MLB("MLB");

    companion object {
        fun forPath(path: String?): SportsScoreProvider = when {
            path?.startsWith("hockeytech/") == true -> HOCKEY_TECH
            path?.startsWith("milb/") == true -> MLB
            else -> ESPN
        }
    }
}

/** A denied scoreboard can use the shared copy while its own ESPN endpoint cools down. */
internal class SportsScoreRefusals {
    private data class Refusal(val code: Int, val retryAt: Long)

    private val denied = ConcurrentHashMap<String, Refusal>()
    private val rateLimitedUntil = AtomicLong()

    fun codeFor(leagueId: String, provider: SportsScoreProvider, now: Long): Int? {
        if (provider != SportsScoreProvider.ESPN) return null
        if (now < rateLimitedUntil.get()) return 429
        return denied[leagueId]?.takeIf { now < it.retryAt }?.code
    }

    fun record(leagueId: String, code: Int, now: Long) {
        when (code) {
            401, 403, 451 -> denied[leagueId] = Refusal(code, now + 2 * 60_000L)
            429 -> rateLimitedUntil.accumulateAndGet(now + 30 * 60_000L, ::maxOf)
            in 200..299 -> denied.remove(leagueId)
        }
    }
}
