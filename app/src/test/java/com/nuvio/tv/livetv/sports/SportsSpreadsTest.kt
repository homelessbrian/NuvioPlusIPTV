package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SportsSpreadsTest {
    private val nfl = SportsCatalog.league("football/nfl")!!
    private val nhl = SportsCatalog.league("hockey/nhl")!!

    /** KC at home to DEN, as ESPN's scoreboard gives it. Each test uses its own [id]: the lines are kept for the whole app. */
    private fun board(id: String, odds: String?, state: String = "pre", home: String = "0", away: String = "0", detail: String = "x") = """{"events":[{"id":"$id","date":"2026-12-27T18:00Z","name":"Denver at Kansas City",
        "status":{"type":{"name":"STATUS","state":"$state","shortDetail":"$detail"}},
        "competitions":[{"id":"$id","status":{"type":{"name":"STATUS","state":"$state","shortDetail":"$detail"}},"details":[{"type":{"text":"Touchdown"}}],
        "competitors":[{"homeAway":"home","score":"$home","team":{"id":"12","name":"Chiefs","displayName":"Kansas City Chiefs","abbreviation":"KC"}},
        {"homeAway":"away","score":"$away","team":{"id":"7","name":"Broncos","displayName":"Denver Broncos","abbreviation":"DEN"}}]
        ${if (odds == null) "" else ",\"odds\":$odds"}}]}]}"""

    private fun shown(id: String, odds: String?, state: String = "pre", league: League = nfl): String? {
        val game = SportsFeeds.parseScoreboard(league, SportsReply.of(board(id, odds, state))).single()
        return SportsSpreads.lines.value[game.id]?.let { SportsSpreads.label(game, it) }
    }

    private fun book(details: String?, spread: String?) = """[{"provider":{"id":"100","name":"DraftKings","priority":1},
        ${details?.let { "\"details\":\"$it\"," }.orEmpty()}"overUnder":44.5,${spread?.let { "\"spread\":$it," }.orEmpty()}
        "awayTeamOdds":{"favorite":false,"underdog":true,"team":{"id":"7","abbreviation":"DEN"}},"homeTeamOdds":{"favorite":true},
        "moneyline":{"home":{"close":{"odds":"-180"}}},"pointSpread":{"displayName":"Spread",
        "home":{"open":{"line":"-2.5","odds":"-115"},"close":{"line":"-3.5","odds":"-110"}},"away":{"open":{"line":"+2.5","odds":"-105"},"close":{"line":"+3.5","odds":"-110"}}}}]"""

    private fun game(id: String, state: String, home: String, away: String, detail: String = "x", league: League = nfl): SportsEvent =
        SportsFeeds.parseScoreboard(league, SportsReply.of(board(id, null, state, home, away, detail))).single()

    /** One book in ESPN's odds page for a game. */
    private fun closing(home: String?, open: String? = null, name: String = "DraftKings", extra: String = "", key: String = "close"): String {
        fun at(points: String) = """{"favorite":true,"pointSpread":{"alternateDisplayValue":"$points","american":"$points"},
            "spread":{"value":1.91,"displayValue":"10/11","alternateDisplayValue":"-110","decimal":1.91,"american":"-110"},"moneyLine":{"american":"-180"}}"""
        val moments = listOfNotNull(open?.let { "\"open\":${at(it)}" }, home?.let { "\"$key\":${at(it)}" }).joinToString(",")
        return """{"${'$'}ref":"http://x","provider":{"${'$'}ref":"http://x","id":"100","name":"$name","priority":1},"overUnder":44.5,$extra
            "awayTeamOdds":{"favorite":false,"moneyLine":150},"homeTeamOdds":{"favorite":true,"moneyLine":-180,"spreadOdds":-110.0${if (moments.isEmpty()) "" else ",$moments"},
            "team":{"${'$'}ref":"http://x"}},"links":[],"open":{"total":{"american":"44.5"}},"close":{"total":{"american":"45.5"}},"moneylineWinner":false,"spreadWinner":false}"""
    }

    private fun odds(game: SportsEvent, vararg books: String): SportsSpreads.Line? {
        val text = """{"count":${books.size},"pageIndex":1,"items":[${books.joinToString(",")}]}"""
        val whole = SportsSpreads.readOdds(org.json.JSONObject(text), game)
        assertEquals("what is left out makes no difference", whole, SportsSpreads.readOdds(SportsReply.of(text).read(JsonSkim.GAME_ODDS), game))
        return whole
    }

    @Test
    fun `the favourite and its points are shown`() {
        assertEquals("home favoured", "KC -3.5", shown("1", book("KC -3.5", "-3.5")))
        assertEquals("away favoured: the number is the home team's", "DEN -3", shown("2", book("DEN -3.0", "3.0")))
        assertEquals("the name settles it when the sign disagrees", "DEN -7", shown("3", book("DEN -7", "-7.0")))
        assertEquals("no number of its own", "DEN -2.5", shown("4", book("DEN -2.5", null)))
        assertEquals("no text", "KC -10", shown("5", book(null, "-10.0")))
        assertEquals("even", "PK", shown("6", book("EVEN", "0.0")))
    }

    @Test
    fun `a money line is not a spread`() {
        assertEquals("KC -1.5", shown("11", book("KC -162", "-1.5"), league = nhl))
        assertEquals("DEN -1.5", shown("12", book("DEN +105", "1.5"), league = nhl))
        assertNull(shown("13", book("KC -162", null), league = nhl))
    }

    @Test
    fun `a game without a line shows none`() {
        assertNull(shown("21", null))
        assertNull(shown("22", "[]"))
        assertNull(shown("23", "[null]"))
        assertNull(shown("24", """[{"provider":{"name":"Book"}}]"""))
        assertEquals("the next book's", "KC -4", shown("25", """[null,{"spread":-4.0}]"""))
    }

    @Test
    fun `the last line from before the start stays`() {
        assertEquals("KC -3.5", shown("31", book("KC -3.5", "-3.5")))
        assertEquals("a line that moved", "KC -4.5", shown("31", book("KC -4.5", "-4.5")))
        assertEquals("taken away at the start", "KC -4.5", shown("31", null, state = "in"))
        assertEquals("one that moves with the score isn't taken", "KC -4.5", shown("31", book("DEN -9.5", "9.5"), state = "in"))
        assertEquals("KC -4.5", shown("31", null, state = "post"))
        assertNull("never seen before its start", shown("32", book("KC -3.5", "-3.5"), state = "in"))
    }

    @Test
    fun `the same line again changes nothing`() {
        shown("41", book("KC -3.5", "-3.5"))
        val before = SportsSpreads.lines.value
        shown("41", book("KC -3.5", "-3.5"))
        assertSame(before, SportsSpreads.lines.value)
    }

    @Test
    fun `a line that moves is not a changed game`() {
        fun game(points: String) = SportsFeeds.parseScoreboard(nfl, SportsReply.of(board("51", book("KC $points", points))))
        assertEquals(game("-3.5"), game("-6.5"))
    }

    @Test
    fun `lines outlive a restart, without games long over`() {
        val day = 24 * 3_600_000L
        val now = 1_800_000_000_000L
        shown("61", book("KC -3.5", "-3.5"))
        val live = SportsSpreads.lines.value
        val id = live.keys.first { it.endsWith(":61") }
        val saved = SportsSpreads.encode(mapOf(
            id to SportsSpreads.Line(-9.0, now), "a" to SportsSpreads.Line(2.5, now + day),
            "b" to SportsSpreads.Line(0.0, now - 2 * day), "old" to SportsSpreads.Line(-1.0, now - 30 * day),
        ))
        SportsSpreads.load(saved, now)
        val all = SportsSpreads.lines.value
        assertEquals("what was just read is newer", live[id], all[id])
        assertEquals(SportsSpreads.Line(2.5, now + day), all["a"])
        assertEquals(SportsSpreads.Line(0.0, now - 2 * day), all["b"])
        assertFalse("old" in all)
    }

    @Test
    fun `an old saved line still reads`() {
        SportsSpreads.load("""{"v1":[-3.5,1800000000000]}""", 1_800_000_000_000L)
        assertEquals(SportsSpreads.Line(-3.5, 1_800_000_000_000L), SportsSpreads.lines.value["v1"])
        val line = SportsSpreads.Line(2.0, 1_800_000_000_000L, open = -1.0, closed = true)
        SportsSpreads.load(SportsSpreads.encode(mapOf("v2" to line)), 1_800_000_000_000L)
        assertEquals(line, SportsSpreads.lines.value["v2"])
    }

    @Test
    fun `a scoreboard says what the line opened at`() {
        val game = SportsFeeds.parseScoreboard(nfl, SportsReply.of(board("71", book("KC -3.5", "-3.5")))).single()
        val line = SportsSpreads.lines.value[game.id]!!
        assertEquals("KC -2.5", SportsSpreads.openLabel(game, line))
        assertFalse(line.closed)
    }

    @Test
    fun `a started game's line is the one it closed at`() {
        val live = game("81", "in", "0", "0")
        assertEquals(SportsSpreads.Line(-3.5, live.startMs, -2.5, closed = true), odds(live, closing("-3.5", "-2.5")))
        assertEquals("away favoured, and it changed sides", SportsSpreads.Line(1.0, live.startMs, -1.0, closed = true), odds(live, closing("+1", "-1")))
        assertEquals("even", SportsSpreads.Line(0.0, live.startMs, null, closed = true), odds(live, closing("PK")))
        val inGame = closing("-13.5", "-10.5", name = "DraftKings - Live Odds")
        assertEquals("not a line that follows the score", -3.5, odds(live, inGame, closing("-3.5"))?.home)
        assertNull(odds(live, inGame))
        assertEquals("a book that says when comes first", -4.0, odds(live, closing(null, name = "A", extra = "\"spread\":-6.0,"), closing("-4"))?.home)
        assertNull("no books", odds(live))
        assertNull("no spread", odds(live, closing(null)))
        assertNull(SportsSpreads.readOdds(org.json.JSONObject("{}"), live))
    }

    @Test
    fun `a game to come has its line as it stands now`() {
        val soon = game("84", "pre", "0", "0")
        assertEquals(SportsSpreads.Line(-3.5, soon.startMs, -2.5), odds(soon, closing("-4.5", "-2.5", extra = "\"details\":\"KC -3.5\",\"spread\":-3.5,")))
        assertEquals("only under current", SportsSpreads.Line(-2.0, soon.startMs), odds(soon, closing("-2", key = "current")))
        assertEquals("not closed, whatever it is under", SportsSpreads.Line(-2.0, soon.startMs), odds(soon, closing("-2")))
    }

    @Test
    fun `only the away side has the line`() {
        val live = game("82", "in", "0", "0")
        val book = """{"provider":{"name":"Book"},"homeTeamOdds":{},"awayTeamOdds":{"close":{"pointSpread":{"american":"+3.5"}},"open":{"pointSpread":{"american":"EVEN"}}}}"""
        assertEquals(SportsSpreads.Line(-3.5, live.startMs, 0.0, closed = true), odds(live, book))
    }

    @Test
    fun `an older season's single line counts once the game is over`() {
        val book = closing(null, name = "consensus", extra = "\"details\":\"DEN -6.5\",\"spread\":6.5,")
        assertEquals(SportsSpreads.Line(6.5, game("83", "post", "3", "0").startMs, null, closed = true), odds(game("83", "post", "3", "0"), book))
        assertEquals(false, odds(game("83", "in", "3", "0"), book)?.closed)
        assertEquals("only under current", -2.0, odds(game("83", "post", "3", "0"), closing("-2", key = "current"))?.home)
    }

    @Test
    fun `a closing line stays, whatever is read later`() {
        val before = SportsFeeds.parseScoreboard(nfl, SportsReply.of(board("91", book("KC -4.5", "-4.5")))).single()
        SportsSpreads.learn(mapOf(before.id to SportsSpreads.Line(-6.0, before.startMs, null, closed = true)))
        assertEquals("the opening line is kept", SportsSpreads.Line(-6.0, before.startMs, -2.5, closed = true), SportsSpreads.lines.value[before.id])
        assertEquals("an old scoreboard", "KC -6", shown("91", book("KC -4.5", "-4.5")))
        val moved = SportsSpreads.Line(-1.0, before.startMs + 3 * 24 * 3_600_000L)
        SportsSpreads.learn(mapOf(before.id to moved))
        assertEquals("the game was moved to another day", -1.0, SportsSpreads.lines.value[before.id]!!.home, 0.0)
    }

    @Test
    fun `who covers`() {
        fun cover(line: Double, home: String, away: String, state: String = "in") = SportsSpreads.cover(game("101", state, home, away), SportsSpreads.Line(line, 0))
        assertEquals("home gives 3.5, wins by 4", SportsSpreads.Cover.YES, cover(-3.5, "24", "20", "post"))
        assertEquals("wins by 3", SportsSpreads.Cover.NO, cover(-3.5, "23", "20", "post"))
        assertEquals("loses", SportsSpreads.Cover.NO, cover(-3.5, "0", "20"))
        assertEquals("exactly", SportsSpreads.Cover.PUSH, cover(-3.0, "23", "20", "post"))
        assertEquals("away gives 7, wins by 10", SportsSpreads.Cover.YES, cover(7.0, "10", "20"))
        assertEquals("wins by 6", SportsSpreads.Cover.NO, cover(7.0, "14", "20"))
        assertNull("nobody is favoured", cover(0.0, "14", "20"))
        assertNull("not started", cover(-3.5, "0", "0", "pre"))
        assertEquals(2.5, SportsSpreads.margin(game("101", "in", "26", "20"), SportsSpreads.Line(-3.5, 0))!!, 0.0)
        assertEquals("a pick'em goes to whoever wins", -6.0, SportsSpreads.margin(game("101", "in", "14", "20"), SportsSpreads.Line(0.0, 0))!!, 0.0)
    }

    @Test
    fun `soccer after extra time has no answer`() {
        val soccer = SportsCatalog.league("soccer/eng.1")!!
        fun cover(state: String, detail: String) = SportsSpreads.cover(game("111", state, "2", "1", detail, soccer), SportsSpreads.Line(-0.5, 0))
        assertEquals(SportsSpreads.Cover.YES, cover("post", "FT"))
        assertEquals(SportsSpreads.Cover.YES, cover("in", "90'+4'"))
        assertNull(cover("post", "AET"))
        assertNull(cover("post", "FT-Pens"))
        assertNull(cover("in", "105'"))
        assertEquals("overtime counts elsewhere", SportsSpreads.Cover.YES, SportsSpreads.cover(game("112", "post", "27", "20", "Final/OT"), SportsSpreads.Line(-0.5, 0)))
    }

    @Test
    fun `off until it is switched on`() {
        assertFalse(SportsSettings().showSpread)
        assertFalse(SportsSettings.fromJson("{}").showSpread)
        assertTrue(SportsSettings.fromJson(SportsSettings(showSpread = true).toJson()).showSpread)
    }
}
