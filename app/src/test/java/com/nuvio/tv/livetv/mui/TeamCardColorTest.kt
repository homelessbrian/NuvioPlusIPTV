/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsFeeds
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TeamCardColorTest {
    private val league = League("football/nfl", Sport.AMERICAN_FOOTBALL, "NFL", "NFL")

    private fun team(name: String, primary: String?, alternate: String?) = checkNotNull(
        SportsFeeds.team(league, JSONObject().put("id", name).put("displayName", name)
            .put("color", primary).put("alternateColor", alternate).put("logo", "https://example.test/mark.png"))
    )

    @Test fun goldCrestAccentsDoNotReplaceTheTeamsOwnColours() {
        assertEquals(0xFF29126FL, teamCardColor(team("Baltimore Ravens", "29126f", "000000")))
        assertEquals(0xFFFFB612L, teamCardColor(team("Pittsburgh Steelers", "000000", "ffb612")))
        assertEquals(0xFF5A1414L, teamCardColor(team("Washington Commanders", "5a1414", "ffb612")))
        assertEquals(0xFF4F2683L, teamCardColor(team("Minnesota Vikings", "4f2683", "ffc62f")))
    }

    @Test fun cardGradientKeepsNeutralAndGamutMappedColours() {
        // Reference colours from the original 13-step chroma search.
        assertEquals(0xFF636363.toInt(), lchArgb(0.5, 0.0, 0.0))
        assertEquals(0xFFCB2E00.toInt(), lchArgb(0.55, 0.45, 34.0))
        assertEquals(0xFFACB8FF.toInt(), lchArgb(0.8, 0.50, 276.0))
        assertEquals(0xFF000000.toInt(), lchArgb(0.0, 0.0, 0.0))
        assertEquals(0xFFFFFFFF.toInt(), lchArgb(1.0, 0.0, 0.0))
    }

    @Test fun missingAndNeutralColoursStillAllowLogoSampling() {
        assertNull(teamCardColor(team("No feed colours", null, null)))
        assertNull(teamCardColor(team("Neutral", "fefefd", "202020")))
        assertEquals(0xFF225599L, teamCardColor(team("Alternate only", null, "225599")))
    }
}
