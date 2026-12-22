/*
 * Contributed by ghbarker (2026) for Nuvio + IPTV.
 * https://github.com/homelessbrian/NuvioPlusIPTV/pull/375
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sports

import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsScoreRefusalsTest {
    private val refusals = SportsScoreRefusals()
    private val now = 1_000_000L

    @Test fun forbiddenCricketScoreboardDoesNotAffectOtherLeagues() {
        refusals.record("cricket/21266", 403, now)

        assertEquals(403, refusals.codeFor("cricket/21266", SportsScoreProvider.ESPN, now))
        assertNull(refusals.codeFor("football/nfl", SportsScoreProvider.ESPN, now))
        assertNull(refusals.codeFor("hockeytech/ahl", SportsScoreProvider.forPath("hockeytech/ahl"), now))

        refusals.record("football/nfl", 200, now + 1_000)
        assertEquals(403, refusals.codeFor("cricket/21266", SportsScoreProvider.ESPN, now + 1_000))
        assertNull(refusals.codeFor("cricket/21266", SportsScoreProvider.ESPN, now + 120_000))
    }

    @Test fun espnRateLimitKeepsIndependentProvidersAvailable() {
        refusals.record("cricket/panel", 429, now)
        refusals.record("football/nfl", 200, now + 1_000)

        assertEquals(429, refusals.codeFor("football/nfl", SportsScoreProvider.ESPN, now + 1_000))
        assertNull(refusals.codeFor("hockeytech/pwhl", SportsScoreProvider.forPath("hockeytech/pwhl"), now))
        assertNull(refusals.codeFor("milb/11", SportsScoreProvider.forPath("milb/11"), now))
        assertNull(refusals.codeFor("football/nfl", SportsScoreProvider.ESPN, now + 30 * 60_000))
    }

    @Test fun deniedCricketRequestStillAllowsHockeyTechAndOtherEspnScoreboards() {
        val requestedHosts = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val host = request.url.host
            requestedHosts.add(host)
            val denied = request.url.encodedPath.contains("/cricket/")
            val body = if (host == "lscluster.hockeytech.com") {
                """{"SiteKit":{"Scorebar":[],"Schedule":[]}}"""
            } else """{"events":[]}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (denied) 403 else 200).message(if (denied) "Forbidden" else "OK")
                .body(body.toResponseBody()).build()
        }.build()
        val feeds = SportsFeeds(http)
        val cricket = League("cricket/21266", Sport.CRICKET, "Major League Cricket", "MLC", "cricket/21266")
        val hockey = League("hockeytech/ahl", Sport.HOCKEY, "AHL", "AHL", "hockeytech/ahl")
        val football = League("football/nfl", Sport.AMERICAN_FOOTBALL, "NFL", "NFL", "football/nfl")
        val day = "20261215"

        assertEquals("HTTP 403", assertThrows(IOException::class.java) { feeds.scoreboardDayRaw(cricket, day) }.message)
        assertEquals(403, feeds.scoreboardRefusal(cricket, System.currentTimeMillis()))
        assertNull(feeds.scoreboardRefusal(hockey, System.currentTimeMillis()))
        assertEquals("""{"events":[]}""", feeds.scoreboardDayRaw(hockey, day).toString())
        assertEquals("""{"events":[]}""", feeds.scoreboardDayRaw(football, day).toString())
        assertTrue("lscluster.hockeytech.com" in requestedHosts)
        assertEquals(2, requestedHosts.count { it == "site.api.espn.com" })
    }

    @Test fun storedRefusalKeepsItsStatusAndClearsAfterSuccessForThatLeague() {
        refusals.record("cricket/panel", 451, now)
        assertEquals(451, refusals.codeFor("cricket/panel", SportsScoreProvider.ESPN, now))

        refusals.record("cricket/panel", 200, now + 1_000)
        assertNull(refusals.codeFor("cricket/panel", SportsScoreProvider.ESPN, now + 1_000))
    }
}
