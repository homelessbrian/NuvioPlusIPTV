package com.nuvio.tv.livetv.sports

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsMatchIncidentsTest {
    @Test
    fun espnTimelineUsesStructuredIncidentsAndExplicitInjuryCommentary() {
        val summary = JSONObject("""
            {
              "keyEvents": [
                {"id":"sub","type":{"text":"Substitution"},"text":"Ava replaces Mia.","period":{"number":2},"clock":{"displayValue":"45'"}},
                {"id":"goal","type":{"text":"Goal - Header"},"text":"Ava scores.","scoringPlay":true,"team":{"id":"home"},"clock":{"displayValue":"53'"}},
                {"id":"yellow","type":{"text":"Yellow Card"},"text":"Mia is booked.","period":{"number":1},"clock":{"displayValue":"45'+3'"}},
                {"type":{"text":"Shot On Target"},"text":"Shot is saved.","clock":{"displayValue":"54'"}},
                {"type":{"text":"Goal"},"text":"Goal is overturned.","scoringPlay":false,"clock":{"displayValue":"55'"}},
                {"type":{"text":"Red Card"},"text":"Eve is sent off.","clock":{"displayValue":"70'"}},
                {"type":{"type":"formationChange"},"text":"Home switches to 4-4-2.","clock":{"displayValue":"80'"}}
              ],
              "scoringPlays": [
                {"id":"goal","text":"Ava scores.","clock":{"displayValue":"53'"},"awayScore":0,"homeScore":1}
              ],
              "commentary": [
                {"sequence":7,"time":{"displayValue":"8'"},"text":"Delay in match because of an injury Mia (Home)."},
                {"sequence":8,"time":{"displayValue":"9'"},"text":"Two minutes of injury time were announced."},
                {"sequence":51,"time":{"displayValue":"53'"},"play":{"id":"goal","type":{"text":"Goal - Header"}}}
              ]
            }
        """.trimIndent())

        val extras = SportsExtras.parse(summary, game(), Sport.FOOTBALL)
        assertEquals(
            listOf(MatchIncidentKind.INJURY, MatchIncidentKind.YELLOW_CARD, MatchIncidentKind.SUBSTITUTION,
                MatchIncidentKind.SCORE, MatchIncidentKind.RED_CARD, MatchIncidentKind.TACTICAL_CHANGE),
            extras.incidents.map { it.kind },
        )
        assertEquals(listOf("8'", "45'+3'", "45'", "53'", "70'", "80'"), extras.incidents.map { it.clock })
        val score = extras.incidents.single { it.kind == MatchIncidentKind.SCORE }
        assertEquals("HME", score.teamAbbr)
        assertEquals("home", score.teamId)
        assertEquals("0", score.awayScore)
        assertEquals("1", score.homeScore)
        assertTrue(extras.incidents.all { it.source == MatchIncidentSource.ESPN })
        assertEquals(1, SportsFeeds.parseSummary(summary).size)
    }

    @Test
    fun fullPlayAndKeyEventCopiesWithoutAnIdAreDeduplicated() {
        val root = JSONObject("""
            {
              "plays": [
                {"type":{"text":"Substitution"},"text":"Lee replaces Lou.","team":{"id":"away"},"clock":{"value":600,"displayValue":"10'"}},
                {"type":{"text":"Substitution"},"text":"Kai replaces Kit.","team":{"id":"away"},"clock":{"value":600,"displayValue":"10'"}}
              ],
              "keyEvents": [
                {"type":{"text":"Substitution"},"text":"Lee replaces Lou.","team":{"abbreviation":"AWY"},"clock":{"displayValue":"10'"}}
              ]
            }
        """.trimIndent())
        val incidents = SportsMatchIncidents.parse(root, game(), Sport.FOOTBALL)
        assertEquals(listOf("Lee replaces Lou.", "Kai replaces Kit."), incidents.map { it.text })
        assertEquals(incidents.size, incidents.map { it.id }.distinct().size)
    }

    @Test
    fun hockeyUsesElapsedTimeAndBasketballUsesRemainingTime() {
        val root = JSONObject("""
            {
              "plays": [
                {"scoringPlay":true,"text":"Third","period":{"number":2},"clock":{"displayValue":"11:00"}},
                {"scoringPlay":true,"text":"Later on elapsed clock","period":{"number":1},"clock":{"displayValue":"11:00"}},
                {"scoringPlay":true,"text":"Earlier on elapsed clock","period":{"number":1},"clock":{"displayValue":"2:00"}}
              ]
            }
        """.trimIndent())
        val hockey = SportsMatchIncidents.parse(root, game(), Sport.HOCKEY)
        val basketball = SportsMatchIncidents.parse(root, game(), Sport.BASKETBALL)
        assertEquals(listOf("Earlier on elapsed clock", "Later on elapsed clock", "Third"), hockey.map { it.text })
        assertEquals(listOf("Later on elapsed clock", "Earlier on elapsed clock", "Third"), basketball.map { it.text })
    }

    @Test
    fun tsdbAdapterKeepsFeedMomentsAndDoesNotCalculateTimelineScores() {
        val raw = """
            {"moments":[
              {"kind":"Substitution","home":true,"player":"Lou","min":"70"},
              {"kind":"Card","detail":"Second Yellow Card","home":false,"player":"Kit","min":"65"},
              {"kind":"Goal","detail":"Normal Goal","home":true,"player":"Pat","assist":"Lee","min":"32"},
              {"kind":"Goal","detail":"Penalty Miss","home":false,"player":"Ollie","min":"33"},
              {"kind":"Penalty","detail":"Unknown","home":true,"min":"34"},
              {"kind":"Injury","player":"Mia","min":"19"}
            ]}
        """.trimIndent()
        val event = game()
        val summary = SportsFeeds.tsdbSummary(raw, event)
        val timeline = SportsExtras.parse(summary, event, Sport.FOOTBALL).incidents
        assertEquals(listOf("19'", "32'", "65'", "70'"), timeline.map { it.clock })
        assertEquals(listOf(MatchIncidentKind.INJURY, MatchIncidentKind.SCORE, MatchIncidentKind.RED_CARD,
            MatchIncidentKind.SUBSTITUTION), timeline.map { it.kind })
        assertTrue(timeline.all { it.source == MatchIncidentSource.THE_SPORTS_DB })
        assertTrue(timeline.all { it.awayScore == null && it.homeScore == null })
        assertNull(timeline.first().teamId)
        assertEquals("AWY", timeline[2].teamAbbr)
        assertEquals("Pat (assist: Lee)", timeline[1].text)
    }

    private fun game(): SportsEvent {
        val leagueId = "soccer/eng.1"
        fun side(id: String, name: String, abbr: String, home: Boolean) = Side(
            team = TeamInfo(leagueId, id, name, name, abbr, null, null, null, null),
            score = "0", record = null, winner = false, home = home,
        )
        return SportsEvent(
            id = "fixture", leagueId = leagueId, startMs = 0, hasTime = true, state = GameState.POST,
            title = "Home v Away", subtitle = null, status = "Final",
            away = side("away", "Away", "AWY", false), home = side("home", "Home", "HME", true),
        )
    }
}
