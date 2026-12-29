package com.nuvio.tv.livetv.sports

import java.io.File
import java.util.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A reply read in pieces has to give the app exactly what the whole text did. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SportsReplyTest {
    private val nfl = SportsCatalog.league("football/nfl")!!
    private val soccer = SportsCatalog.league("soccer/eng.1")!!

    private fun same(path: String, a: Any?, b: Any?) {
        assertEquals(path, a?.javaClass, b?.javaClass)
        when (a) {
            is JSONObject -> {
                b as JSONObject
                assertEquals(path, a.keys().asSequence().toList(), b.keys().asSequence().toList())
                a.keys().forEach { same("$path.$it", a.opt(it), b.opt(it)) }
            }
            is JSONArray -> {
                b as JSONArray
                assertEquals(path, a.length(), b.length())
                for (i in 0 until a.length()) same("$path[$i]", a.opt(i), b.opt(i))
            }
            else -> assertEquals(path, a, b)
        }
    }

    @Test
    fun `everything kept reads as JSONObject reads it`() {
        val texts = listOf(
            """{"a":1,"b":-1,"c":2147483647,"d":2147483648,"e":-2147483649,"f":1.0,"g":1.50,"h":-0,"i":0,"j":1e5,"k":1E-3,"l":0.1}""",
            """{"a":9223372036854775807,"b":9223372036854775808,"c":123456789012345678901234567890,"d":-0.0,"e":1.7976931348623157E308}""",
            """{"a":true,"b":false,"c":null,"d":"null","e":"","f":" ","g":[],"h":{},"i":[[],[null],[{}]]}""",
            """{"a":"\u00e9\n\t\"\\\/","b":"caf\u00e9 – “x” 😀","\u0061b":1,"a.b":2,"":3}""",
            """{"a":1,"b":2,"a":{"x":1}}""",
            "  { \"a\" : [ 1 , 2.5 , \"3\" ] }  ",
        )
        for (known in listOf(emptySet(), setOf("a", "b", "x"))) for (t in texts)
            same(t, JSONObject(t), SportsReply.of(t).read(JsonSkim(emptySet(), known)))
    }

    @Test
    fun `made-up replies read the same, without what is skipped`() {
        val random = Random(7)
        val names = listOf("a", "b", "links", "odds", "team", "name", "x y", "é")
        fun value(depth: Int): Any = when (random.nextInt(if (depth > 4) 6 else 8)) {
            0 -> random.nextInt()
            1 -> random.nextLong()
            2 -> random.nextInt(1000) / 8.0
            3 -> random.nextBoolean()
            4 -> JSONObject.NULL
            5 -> buildString { repeat(random.nextInt(12)) { append(listOf('a', '"', '\\', '\n', 'é', '–', '/', ' ')[random.nextInt(8)]) } }
            6 -> JSONArray().also { a -> repeat(random.nextInt(4)) { a.put(value(depth + 1)) } }
            else -> JSONObject().also { o -> repeat(random.nextInt(6)) { o.put(names[random.nextInt(names.size)], value(depth + 1)) } }
        }
        val skip = setOf("links", "odds")
        fun without(v: Any): Any = when (v) {
            is JSONObject -> JSONObject().also { o -> v.keys().forEach { if (it !in skip) o.put(it, without(v.get(it))) } }
            is JSONArray -> JSONArray().also { a -> for (i in 0 until v.length()) a.put(without(v.get(i))) }
            else -> v
        }
        repeat(2_000) {
            val text = JSONObject().put("top", value(0)).put("links", value(0)).toString()
            same(text, without(JSONObject(text)), SportsReply.of(text).read(JsonSkim(skip, setOf("team", "a", "links"))))
        }
    }

    /** What ESPN sends around a team, a game or a play that no screen shows. */
    private val clutter = """
        "uid":"s:20~l:28","guid":"0a1b","links":[{"rel":["desktop","team"],"href":"https://x/1","text":"Clubhouse","isExternal":false}],
        "odds":[{"provider":{"id":"1","name":"Book"},"details":"KC -3","overUnder":44.5}],"season":{"year":2026,"type":2,"slug":"regular"},
        "tickets":[{"summary":"Tickets as low as ${'$'}40","numberAvailable":12}],"images":[{"href":"https://x/i.png"}]"""

    private fun scoreboard(): String {
        fun team(id: Int, name: String, home: Boolean, score: String) = """{$clutter,"id":"$id","homeAway":"${if (home) "home" else "away"}",
            "winner":$home,"team":{$clutter,"id":"$id","location":"City $id","name":"$name","abbreviation":"T$id","displayName":"City $name",
            "shortDisplayName":"$name","color":"00ff0$id","alternateColor":"ffffff","logo":"https://x/$id.png"},"score":"$score",
            "linescores":[{"value":7.0,"displayValue":"7","period":1},{"value":3.0}],
            "leaders":[{"name":"passingYards","leaders":[{"displayValue":"300 YDS","athlete":{"id":"9","displayName":"QB"}}]}],
            "statistics":[{"name":"avgPoints","displayValue":"22"}],"curatedRank":{"current":5},
            "records":[{"name":"overall","type":"total","summary":"10-$id"},{"name":"Home","type":"home","summary":"5-1"}]}"""
        fun game(id: Int, state: String, type: String, detail: String) = """{$clutter,"id":"$id","date":"2026-12-2${id}T18:30Z","name":"A at B","shortName":"A @ B",
            "week":{"number":16},"status":{"clock":421.0,"displayClock":"7:01","period":2,"type":{"id":"2","name":"$type","state":"$state","completed":false,
            "description":"In Progress","detail":"$detail","shortDetail":"$detail"}},
            "competitions":[{$clutter,"id":"$id","date":"2026-12-2${id}T18:30Z","attendance":0,"type":{"id":"1","abbreviation":"STD"},
            "venue":{"id":"3","fullName":"Stadium é","address":{"city":"X"},"indoor":false},"notes":[{"type":"event","headline":"Big – Game"}],
            "situation":{"lastPlay":{"id":"1","text":"Pass"},"down":2,"possession":"1","downDistanceText":"2nd & 5 at B 40"},
            "status":{"clock":421.0,"displayClock":"7:01","period":2,"type":{"id":"2","name":"$type","state":"$state","description":"In Progress","detail":"$detail","shortDetail":"$detail"}},
            "broadcasts":[{"market":"national","names":["CBS","Paramount+"]}],"geoBroadcasts":[{"type":{"id":"1"},"market":{"id":"1","type":"Home"},"media":{"shortName":"KCTV"}}],
            "headlines":[{"type":"Recap","description":"Long words"}],"details":[{"type":{"text":"Touchdown"},"scoringPlay":true}],
            "competitors":[${team(1, "Bears", true, "14")},${team(2, "Lions", false, "10")}]}]}"""
        return """{"leagues":[{$clutter,"id":"28","logos":[{"href":"https://x/l.png","rel":["full","default"]},{"href":"https://x/d.png","rel":["full","dark"]}],
            "calendar":[{"label":"Week 1","entries":[{"value":"1"}]}]}],"season":{"type":2},"day":{"date":"2026-12-21"},
            "events":[${game(1, "in", "STATUS_IN_PROGRESS", "7:01 - 2nd")},${game(2, "post", "STATUS_FINAL", "Final/OT")},
            ${game(3, "pre", "STATUS_SCHEDULED", "Sun 1:00 PM")},${game(4, "post", "STATUS_POSTPONED", "Postponed")}]}"""
    }

    @Test
    fun `a scoreboard gives the same games`() {
        val text = scoreboard()
        for (league in listOf(nfl, soccer)) {
            val whole = SportsFeeds.parseScoreboard(league, text)
            assertEquals(4, whole.size)
            assertEquals(whole, SportsFeeds.parseScoreboard(league, SportsReply.of(text)))
        }
        val live = SportsFeeds.parseScoreboard(nfl, SportsReply.of(text)).first()
        assertEquals("T1 ball · 2nd & 5 at B 40", live.situation)
        assertEquals("10-1", live.home?.record)
        assertEquals(listOf("CBS", "Paramount+", "KCTV"), live.broadcasts)
        val slim = SportsReply.of(text).read(JsonSkim.SCOREBOARD).toString()
        assertTrue("${slim.length} of ${text.length}", slim.length < text.length / 2)
    }

    @Test
    fun `a game's details come out the same`() {
        fun play(i: Int, scoring: Boolean) = """{$clutter,"id":"p$i","sequenceNumber":"$i","type":{"id":"1","text":"${if (scoring) "Jump Shot" else "Substitution"}"},
            "text":"Play $i","awayScore":$i,"homeScore":${i + 1},"period":{"number":1,"displayValue":"1st Quarter"},"clock":{"displayValue":"${11 - i}:30"},
            "scoringPlay":$scoring,"team":{"id":"${1 + i % 2}"},"participants":[{"athlete":{"id":"5","displayName":"Player $i"}}],"wallclock":"2026-12-21T01:02:03Z"}"""
        val text = """{$clutter,"boxscore":{"teams":[{"homeAway":"away","team":{$clutter,"id":"2"},"statistics":[{"name":"assists","displayValue":"20","label":"AST"}]},
            {"homeAway":"home","team":{"id":"1"},"statistics":[{"name":"assists","displayValue":"25","label":"AST"}]}],
            "players":[{"team":{"id":"1"},"statistics":[{"names":["MIN","PTS","REB","AST"],"keys":["minutes"],"descriptions":["Long"],
            "athletes":[{"athlete":{$clutter,"id":"5","displayName":"Ann","headshot":{"href":"https://x/a.png"},"jersey":"7","position":{"abbreviation":"G"}},"stats":["30","21","4","9"]}]}]}]},
            "leaders":[{"team":{"id":"1"},"leaders":[{"name":"points","displayName":"Points","leaders":[{"displayValue":"21","athlete":{"id":"5","displayName":"Ann"}}]}]}],
            "gameInfo":{"venue":{"fullName":"Arena","address":{"city":"X","state":"Y"}},"attendance":18000,"officials":[{"displayName":"Ref","order":1}],"weather":{"temperature":40,"displayValue":"Clear"}},
            "standings":{"header":"East","groups":[{"header":"Atlantic","standings":{"entries":[{"team":"City Bears","id":"1","stats":[{"name":"wins","type":"wins","displayValue":"20"}]}]}}]},
            "winprobability":[{"homeWinPercentage":0.6,"tiePercentage":0,"playId":"p1"},{"homeWinPercentage":0.7,"tiePercentage":0,"playId":"p2"}],
            "predictor":{"homeTeam":{"id":"1","gameProjection":"61.2"},"awayTeam":{"id":"2","gameProjection":"38.8"}},
            "lastFiveGames":[{"team":{"id":"1","displayName":"City Bears"},"events":[{"gameResult":"W"},{"gameResult":"L"}]}],
            "news":{"articles":[{"headline":"x"}]},"article":{"headline":"y"},"pickcenter":[{"details":"z"}],
            "header":{"competitions":[{"competitors":[{"team":{"id":"1","abbreviation":"BRS"}},{"team":{"id":"2","abbreviation":"LNS"}}]}]},
            "plays":[${(1..9).joinToString(",") { play(it, it % 3 != 0) }}],
            "videos":[{"id":7,"headline":"Game Highlights","duration":90,"links":{"source":{"HLS":{"href":"https://x/v.m3u8"}}},"images":[{"url":"x"}],"tracking":{"coverageType":"Final Game Highlight"}}]}"""
        val game = SportsFeeds.parseScoreboard(nfl, scoreboard()).first()
        val whole = JSONObject(text)
        val slim = SportsReply.of(text).read(JsonSkim.SUMMARY)
        val plays = SportsFeeds.parseSummary(whole)
        assertEquals(6, plays.size)
        assertEquals(plays, SportsFeeds.parseSummary(slim))
        for (sport in listOf(Sport.BASKETBALL, Sport.AMERICAN_FOOTBALL)) {
            val extras = SportsExtras.parse(whole, game, sport)
            assertFalse(extras.stats.isEmpty() || extras.standouts.isEmpty() || extras.performers.isEmpty() || extras.table.isEmpty() || extras.incidents.isEmpty())
            assertEquals(extras.toString(), SportsExtras.parse(slim, game, sport).toString())
        }
        assertFalse(slim.has("videos"))
        same("videos", without(whole.getJSONArray("videos"), setOf("images")), SportsReply.of(text).read(JsonSkim.SUMMARY_WITH_VIDEOS).getJSONArray("videos"))
    }

    @Test
    fun `tables team lists and saved games come out the same`() {
        fun row(i: Int) = """{"team":{$clutter,"id":"$i","location":"City","name":"Club $i","abbreviation":"C$i","displayName":"City Club $i",
            "shortDisplayName":"Club $i","isActive":true,"logos":[{"href":"https://x/$i.png","rel":["full","default"]}]},"note":{"color":"#81D6AC","description":"Champions League","rank":$i},
            "stats":[{"name":"wins","displayName":"Wins","type":"wins","value":${10 - i}.0,"displayValue":"${10 - i}"},{"name":"losses","type":"losses","value":$i,"displayValue":"$i"},
            {"name":"winPercent","type":"winpercent","value":0.75,"displayValue":".750"},{"name":"clincher","type":"clincher","description":"Clinched","displayValue":"x"},
            {"name":"overall","type":"total","summary":"${10 - i}-$i","displayValue":"${10 - i}-$i"},{"name":"playoffSeed","type":"playoffseed","value":$i.0,"displayValue":"$i"}]}"""
        val table = """{$clutter,"name":"NFL","children":[{"name":"American Football Conference","abbreviation":"AFC","children":[{"name":"AFC East","standings":{$clutter,
            "seasonDisplayName":"2026","entries":[${row(2)},${row(1)}]}}]},{"name":"National Football Conference","standings":{"season":2026,"entries":[${row(3)}]}}]}"""
        val standings = Standings.parseEspn(nfl, SportsReply.of(table), 5L)!!
        assertEquals(listOf("AFC East", "National Football Conference"), standings.groups.map { it.name })
        val first = standings.groups[0].rows[0]
        assertEquals(listOf("1", "Club 1", "https://x/1.png", "9-1", "x", "Clinched"), listOf(first.id, first.shortName, first.logo, first.record, first.clincher, first.clincherText))
        assertEquals("Champions League", first.zone?.label)

        val teams = SportsFeeds.parseTeams(nfl, SportsReply.of("""{"sports":[{"leagues":[{"teams":[{"team":{$clutter,"id":"1","displayName":"City Bears","name":"Bears",
            "color":"112233","logos":[{"href":"https://x/d.png","rel":["full","dark"]},{"href":"https://x/1.png","rel":["full","default"]}]}}]}]}]}"""))
        assertEquals("https://x/1.png", teams.single().logo)
        assertEquals(0xFF112233, teams.single().color)

        val games = SportsFeeds.parseScoreboard(nfl, scoreboard())
        assertEquals(games, SportsFeeds.parseSchedule(nfl, SportsReply.of(scoreboard())))
        val file = File.createTempFile("games", ".json")
        try {
            SportsReply.of(SportsEventCodec.encode(games)).saveTo(file, "P123\n")
            val (head, saved) = SportsReply.of(file).splitLine()
            assertEquals("P123", head)
            assertEquals(games, SportsEventCodec.decode(saved))
        } finally { file.delete() }
        assertEquals(null, SportsEventCodec.decode("not a list"))
        assertEquals("", SportsReply.of("no break").splitLine().first)
    }

    private fun without(list: JSONArray, names: Set<String>): JSONArray = JSONArray(list.toString()).also { a ->
        for (i in 0 until a.length()) names.forEach { a.getJSONObject(i).remove(it) }
    }

    @Test
    fun `the same answer is recognised, a changed one isn't`() {
        val text = scoreboard()
        assertEquals(SportsReply.of(text).fingerprint, SportsReply.of(text).fingerprint)
        assertNotEquals(SportsReply.of(text).fingerprint, SportsReply.of(text.replace("7:01", "7:00")).fingerprint)
        val reply = SportsReply.of(text)
        reply.read(JsonSkim.SCOREBOARD)
        assertEquals("reading doesn't use it up", text, reply.toString())
    }

    /** A parser that starts to read a skipped name would never find it: this fails when one does. */
    @Test
    fun `no parser reads a skipped name`() {
        val dir = File("src/main/java/com/nuvio/tv/livetv/sports")
        assumeTrue(dir.isDirectory)
        fun read(file: String, from: String? = null, until: String? = null): Set<String> {
            val text = File(dir, file).readText()
            val part = text.substring(if (from == null) 0 else text.indexOf(from).also { assertTrue(from, it >= 0) },
                if (until == null) text.length else text.indexOf(until).also { assertTrue(until, it >= 0) })
            return Regex("""\(\s*"([A-Za-z]\w*)"""").findAll(part).map { it.groupValues[1] }.toSet()
        }
        val scoreboard = read("SportsFeeds.kt", "fun team(league", "fun parseTeams(") + read("SportsFeeds.kt", "fun parseSchedule(", "fun parseSummary(")
        assertTrue("competitors" in scoreboard && "slug" in scoreboard)
        assertEquals(emptySet<String>(), scoreboard intersect JsonSkim.SCOREBOARD.skipped)
        // SportsSpreadsTest reads through both, which covers the names further down.
        val book = read("SportsSpreads.kt", "private fun homeLine(", "private val FAVOURITE")
        assertEquals(setOf("spread", "details"), book)
        assertEquals(emptySet<String>(), book + "pointSpread" intersect JsonSkim.ODDS.skipped)
        val odds = book + read("SportsSpreads.kt", "fun readOdds(", "private fun homeLine(")
        assertTrue("items" in odds && "homeTeamOdds" in odds)
        assertEquals(emptySet<String>(), odds + setOf("open", "close", "current", "american", "alternateDisplayValue") intersect JsonSkim.GAME_ODDS.skipped)
        assertTrue("odds" !in JsonSkim.SCOREBOARD.skipped)
        val teams = read("SportsFeeds.kt", "fun team(league", "val leagueLogos")
        assertTrue("sports" in teams && "alternateColor" in teams)
        assertEquals(emptySet<String>(), teams intersect JsonSkim.TEAMS.skipped)
        val standings = read("SportsStandings.kt", "fun parseEspn(", "fun parseTsdb(")
        assertTrue("entries" in standings && "logos" in standings)
        assertEquals(emptySet<String>(), standings intersect JsonSkim.STANDINGS.skipped)
        val summary = read("SportsFeeds.kt", "fun parseSummary(", "fun parseFixtures(") + read("SportsExtras.kt") + read("SportsMatchIncidents.kt")
        assertTrue("winprobability" in summary)
        assertEquals(emptySet<String>(), summary intersect JsonSkim.SUMMARY.skipped)
    }

    /** With a folder of real replies in NUVIO_ESPN_REPLIES ("football_nfl.json", "summary_football_nfl.json"): both ways agree. */
    @Test
    fun `real replies give the same games`() {
        val files = System.getenv("NUVIO_ESPN_REPLIES")?.let { File(it).listFiles() }.orEmpty().filter { it.extension == "json" }
        assumeTrue(files.isNotEmpty())
        val game = SportsFeeds.parseScoreboard(nfl, scoreboard()).first()
        for (f in files) {
            val text = f.readText()
            val summary = f.name.startsWith("summary_")
            val league = SportsCatalog.league(f.nameWithoutExtension.removePrefix("summary_").replaceFirst('_', '/')) ?: nfl
            val skim = if (summary) JsonSkim.SUMMARY else JsonSkim.SCOREBOARD
            if (summary) {
                val whole = JSONObject(text)
                val slim = SportsReply.of(text).read(skim)
                assertEquals(f.name, SportsFeeds.parseSummary(whole), SportsFeeds.parseSummary(slim))
                assertEquals(f.name, SportsExtras.parse(whole, game, league.sport).toString(), SportsExtras.parse(slim, game, league.sport).toString())
            } else assertEquals(f.name, SportsFeeds.parseScoreboard(league, text), SportsFeeds.parseScoreboard(league, SportsReply.of(text)))
            println("${f.name}: ${text.length} letters, ${SportsReply.of(text).read(skim).toString().length} kept")
        }
    }
}
