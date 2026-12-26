package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.EpgDatabase
import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** Games found in guides written in other alphabets. All listings here are made up. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SportsForeignNamesTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private lateinit var database: EpgDatabase

    @Before fun open() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("livetv_guide2.db")
        database = EpgDatabase(context)
    }

    @After fun close() = database.close()

    /** One guide channel per title, as "Station n". */
    private fun guide(titles: List<String>): List<LiveChannel> {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM chan")
            db.execSQL("DELETE FROM listings")
            titles.forEachIndexed { i, title ->
                db.execSQL("INSERT INTO chan (ch, gid, sh) VALUES (?, ?, 0)", arrayOf<Any>("guide-$i", i + 1))
                db.execSQL("INSERT INTO listings (gid, start, stop, title) VALUES (?, ?, ?, ?)",
                    arrayOf<Any>(i + 1, now, now + 3 * hour, title))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return List(titles.size) { i ->
            LiveChannel("guide-$i", "fixture", "Fixture", "Station $i", null, null, null, "sports", "Sports", 1,
                "https://example.invalid/$i")
        }
    }

    private fun team(league: String, name: String, home: Boolean) =
        Side(TeamInfo(league, name, name, name, name.take(3).uppercase(), null, null, null, null), "0", null, false, home)

    private fun game(away: String, home: String, league: String = "soccer/eng.1") = SportsEvent(
        id = "$away-$home", leagueId = league, startMs = now, hasTime = true, state = GameState.LIVE,
        title = "$away at $home", subtitle = null, status = "1'",
        away = team(league, away, false), home = team(league, home, true),
    )

    /** Which of [titles] the game is found on. */
    private fun found(game: SportsEvent, titles: List<String>): Set<String> {
        val channels = guide(titles)
        val input = SportsMatcher.Input(listOf(game), channels, emptyMap(), 0, SportsSettings(), now)
        return SportsMatcher(database).match(input).matches[game.id].orEmpty()
            .map { titles[it.channel.key.removePrefix("guide-").toInt()] }.toSet()
    }

    private fun check(game: SportsEvent, right: List<String>, wrong: List<String>) =
        assertEquals(right.toSet(), found(game, right + wrong))

    @Test fun `Hebrew listings`() = check(
        game("Arsenal", "Chelsea"),
        right = listOf("כדורגל: ארסנל נגד צ'לסי", "פרמייר ליג: צ'לסי - ארסנל, שידור חי", "Arsenal v Chelsea"),
        wrong = listOf("ליברפול נגד מנצ'סטר סיטי", "תקציר: ארסנל נגד צ'לסי", "חדשות הערב", "ארסנל נגד ליברפול"),
    )

    @Test fun `Arabic listings`() = check(
        game("Arsenal", "Chelsea"),
        right = listOf("مباراة أرسنال وتشيلسي", "الدوري الإنجليزي: تشيلسي ضد ارسنال"),
        wrong = listOf("ليفربول ضد مانشستر سيتي", "ملخص مباراة أرسنال وتشيلسي", "نشرة الأخبار"),
    )

    @Test fun `Russian listings`() = check(
        game("Arsenal", "Chelsea"),
        right = listOf("Футбол. Арсенал — Челси", "Футбол. Англия. Челси - Арсенал. Прямая трансляция"),
        wrong = listOf("Футбол. Ливерпуль — Манчестер Сити", "Арсенал — Челси. Обзор матча", "Новости"),
    )

    @Test fun `Greek listings`() = check(
        game("Arsenal", "Chelsea"),
        right = listOf("Άρσεναλ - Τσέλσι", "Ποδόσφαιρο: Τσέλσι - Άρσεναλ"),
        wrong = listOf("Λίβερπουλ - Μάντσεστερ Σίτι", "Άρσεναλ - Τσέλσι (Στιγμιότυπα)", "Ειδήσεις"),
    )

    @Test fun `American football by its Hebrew names`() = check(
        game("Kansas City Chiefs", "Buffalo Bills", league = "football/nfl"),
        right = listOf("פוטבול: קנזס סיטי צ'יפס נגד באפלו בילס"),
        wrong = listOf("פוטבול: דאלאס קאובויס נגד מיאמי דולפינס", "חדשות הערב"),
    )

    /** A fault in how the files are built once left most of two leagues out. The teams are the score schedules'. */
    @Test fun `big leagues keep nearly all their teams`() {
        fun lines(file: String) = javaClass.getResourceAsStream(file)!!.bufferedReader(Charsets.UTF_8).use { it.readLines() }
        val leagues = lines("/sports-big-leagues.tsv").map { it.split('\t') }.groupBy({ it[0] }, { it[1] + "\t" + it[2] })
        val big = listOf("soccer/eng.1", "soccer/eng.2", "soccer/sco.1", "soccer/esp.1", "soccer/ita.1", "soccer/ger.1",
            "soccer/fra.1", "soccer/ned.1", "soccer/por.1", "soccer/usa.1", "soccer/uefa.champions", "basketball/nba",
            "football/nfl", "hockey/nhl", "baseball/mlb")
        val short = ArrayList<String>()
        for (language in listOf("he", "ar", "ru", "zh")) {
            val have = lines("/sports-names/$language.tsv").map { it.split('\t').take(2).joinToString("\t") }.toHashSet()
            for (league in big) {
                val teams = leagues.getValue(league)
                val named = teams.count { it in have }
                if (named < teams.size * 0.9) short += "$language $league $named/${teams.size}"
            }
        }
        assertEquals(emptyList<String>(), short)
    }

    @Test fun `national teams by their country's name`() = check(
        game("France", "England", league = "soccer/fifa.world"),
        right = listOf("כדורגל: אנגליה נגד צרפת", "France v England"),
        wrong = listOf("כדורגל: ספרד נגד גרמניה", "מזג האוויר", "חדשות"),
    )

    @Test fun `only the languages the guide is written in are loaded`() {
        assertTrue(SportsForeignNames.reading(sequenceOf("Arsenal v Chelsea", "News ᴴᴰ", "Ω 4K", "Ωω"), "en").languages.isEmpty())
        assertEquals(listOf("he"), SportsForeignNames.reading(sequenceOf("News", "חדשות", "Sport"), "en").languages)
        assertEquals(listOf("he"), SportsForeignNames.reading(emptySequence(), "iw").languages)
        assertEquals(listOf("ru", "uk", "bg", "sr"), SportsForeignNames.reading(sequenceOf("IL | Спорт 1"), "de").languages)
    }

    @Test fun `one show in Hebrew in a big English guide is enough`() {
        val titles = List(3_000) { if (it == 2_345) "כדורגל: ארסנל נגד צ'לסי" else "News $it" }
        assertEquals(setOf(titles[2_345]), found(game("Arsenal", "Chelsea"), titles))
    }

    /** The sports with no score schedule are found by the guide's own words for them. */
    @Test fun `darts and snooker in Hebrew, Russian and Korean guides`() {
        val channels = guide(listOf("דארטס: אליפות העולם, שידור חי", "Снукер. Чемпионат Британии. Прямая трансляция",
            "다트 세계 선수권 생중계", "ליגת הרוגבי - שידור חי", "חדשות הערב, שידור חי", "תקציר: דארטס",
            "אליפות העולם בדארטס, שידור חי", "Чемпионат мира по снукеру. Прямая трансляция"))
        val leagues = SportsCatalog.all.filter { it.guideOnly }
        val found = SportsMatcher(database).guideEvents(now - hour, now + 24 * hour, leagues, emptyList(),
            channels.associateBy { it.key }, 0, now)
        // Every one of them by its own title, however many games they were grouped into.
        val titles = found.flatMap { event -> event.guideHits.map { it.second.title to event.leagueId } }.toMap()
        assertEquals(mapOf("דארטס: אליפות העולם, שידור חי" to "guide/darts", "다트 세계 선수권 생중계" to "guide/darts",
            "אליפות העולם בדארטס, שידור חי" to "guide/darts", "ליגת הרוגבי - שידור חי" to "guide/rugby-league",
            "Снукер. Чемпионат Британии. Прямая трансляция" to "guide/snooker",
            "Чемпионат мира по снукеру. Прямая трансляция" to "guide/snooker"), titles)
    }

    @Test fun `a followed name with a Hebrew word written onto it`() {
        val channels = guide(listOf("המשחק של מכבי בליגה, שידור חי", "חדשות הערב, שידור חי"))
        val found = SportsMatcher(database).guideEvents(now - hour, now + 24 * hour, emptyList(), listOf("ליגה"),
            channels.associateBy { it.key }, 0, now)
        assertEquals(1, found.size)
    }

    @Test fun `every guide channel is looked at`() {
        guide(List(1_000) { if (it == 999) "חדשות" else "News $it" })
        val titles = ArrayList<String>()
        database.forEachChannelTitle { titles += it }
        assertEquals(1_000, titles.size)
        assertTrue("חדשות" in titles)
    }

    @Test fun `every names file loads`() {
        val every = listOf("he", "ar", "fa", "ru", "uk", "bg", "sr", "el", "zh", "ja", "ko", "th", "ka", "hy", "hi")
        val arsenal = TeamInfo("soccer/eng.1", "1", "Arsenal", "Arsenal", "ARS", null, null, null, null)
        val league = SportsCatalog.league("soccer/eng.1")!!
        for (language in every) {
            val names = SportsForeignNames.reading(emptySequence(), language)
            val (strong, weak) = names.team(arsenal, league)
            assertTrue(language, (strong + weak).isNotEmpty())
            assertTrue(language, names.league("soccer/eng.1").isNotEmpty())
            (strong + weak + names.league("soccer/eng.1")).forEach {
                assertEquals("$language $it", it, SportsCatalog.norm(it).trim())
            }
        }
    }

    /** Printed, not asserted: what the names add on a big guide written in Hebrew. */
    @Test fun `time on a big guide`() {
        val events = listOf(game("Arsenal", "Chelsea"), game("Liverpool", "Everton"), game("Barcelona", "Real Madrid", "soccer/esp.1"))
        for ((label, news) in listOf("English" to "Evening news and weather", "Hebrew" to "מהדורת החדשות של הערב")) {
            val channels = guide(List(30_000) { if (it % 100 == 0) "Arsenal v Chelsea" else "$news $it" })
            val input = SportsMatcher.Input(events, channels, emptyMap(), 0, SportsSettings(), now)
            val times = List(3) {
                val start = System.nanoTime()
                SportsMatcher(database).match(input)
                (System.nanoTime() - start) / 1_000_000
            }
            println("SPORTS-NAMES time, $label guide of 30000 shows: $times ms")
        }
        val runtime = Runtime.getRuntime()
        fun used() = run { repeat(3) { System.gc() }; runtime.totalMemory() - runtime.freeMemory() }
        val before = used()
        val names = SportsForeignNames.reading(emptySequence(), "ja")
        names.team(TeamInfo("soccer/eng.1", "1", "Arsenal", "Arsenal", "ARS", null, null, null, null), SportsCatalog.league("soccer/eng.1")!!)
        println("SPORTS-NAMES memory, largest language: ${(used() - before) / 1024} KB")
    }
}
