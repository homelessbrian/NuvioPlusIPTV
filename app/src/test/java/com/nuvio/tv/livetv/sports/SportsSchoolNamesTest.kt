package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.EpgDatabase
import com.nuvio.tv.livetv.model.LiveChannel
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/**
 * College games on channels named after the game, the way providers write them ("BIG10+ 04: Basketball (M)
 * FDU at Indiana Tue @ Dec 22 07:00PM ET"): short school names, and nothing that belongs to another school's game.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SportsSchoolNamesTest {
    private val men = "basketball/mens-college-basketball"
    private val women = "basketball/womens-college-basketball"
    private val minute = 60_000L
    private val hour = 60 * minute
    private lateinit var db: EpgDatabase

    @Before fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("livetv_guide2.db")
        db = EpgDatabase(context)
    }

    @After fun close() = db.close()

    private fun eastern(day: Int, hour: Int, minute: Int = 0, month: Int = 12) =
        LocalDateTime.of(2026, month, day, hour, minute).atZone(ZoneId.of("America/New_York")).toInstant().toEpochMilli()

    /** A school as ESPN describes it: its place name, its short name, its mascot. */
    private fun school(league: String, location: String, short: String, mascot: String, abbr: String) =
        TeamInfo(league, abbr, short, "$location $mascot", abbr, location, null, null, null)

    private val fdu = school(men, "Fairleigh Dickinson", "FDU", "Knights", "FDU")
    private val indiana = school(men, "Indiana", "Indiana", "Hoosiers", "IU")
    private val michigan = school(men, "Michigan", "Michigan", "Wolverines", "MICH")
    private val michiganState = school(men, "Michigan State", "Michigan St", "Spartans", "MSU")
    private val westernMichigan = school(men, "Western Michigan", "W Michigan", "Broncos", "WMU")
    private val purdue = school(men, "Purdue", "Purdue", "Boilermakers", "PUR")

    private fun game(away: TeamInfo, home: TeamInfo, start: Long, league: String = men, state: GameState = GameState.LIVE) =
        SportsEvent("$league-${away.abbr}-${home.abbr}-$start", league, start, true, state, "${away.name} at ${home.name}", null, null,
            Side(away.copy(leagueId = league), null, null, false, false), Side(home.copy(leagueId = league), null, null, false, true))

    private fun channel(i: Int, name: String, group: String = "BLUEROCK") =
        LiveChannel("c$i", "test", "Test", name, null, null, null, group, group, i, "https://example.invalid/$i")

    private fun list(channel: LiveChannel, start: Long, stop: Long, title: String) {
        val gid = channel.number
        db.writableDatabase.execSQL("INSERT OR IGNORE INTO chan (ch,gid,sh) VALUES (?,?,0)", arrayOf<Any>(channel.key, gid))
        db.writableDatabase.execSQL("INSERT INTO listings (gid,start,stop,title) VALUES (?,?,?,?)", arrayOf<Any>(gid, start, stop, title))
    }

    private fun find(events: List<SportsEvent>, channels: List<LiveChannel>, now: Long, settings: SportsSettings = SportsSettings()) =
        SportsMatcher(db).match(SportsMatcher.Input(events, channels, emptyMap(), 0L, settings, now)).matches

    private fun named(event: SportsEvent, vararg names: String): List<String> {
        val channels = names.mapIndexed { i, n -> channel(i + 1, n) }
        return find(listOf(event), channels, event.startMs + hour)[event.id].orEmpty().map { it.channel.name }
    }

    @Test fun `a channel named with the school's short name is found, and leads one whose listing ended`() {
        val start = eastern(22, 19)
        val now = eastern(22, 20, 29)
        val names = listOf(
            "BIG10+ 01: BASKETBALL (W) W. MICHIGAN AT PURDUE TUE @ DEC 22 12:00PM ET",
            "BIG10+ 02: BASKETBALL (W) OLD DOMINION AT ILLINOIS TUE @ DEC 22 12:00PM ET",
            "BIG10+ 03: BASKETBALL (M) UC RIVERSIDE AT UCLA TUE @ DEC 22 04:00PM ET",
            "BIG10+ 04: BASKETBALL (M) FDU AT INDIANA TUE @ DEC 22 07:00PM ET",
            "BIG10+ 05: BASKETBALL (M) SAINT JOSEPH'S AT PENN STATE TUE @ DEC 22 07:00PM ET",
            "BIG10+ 06: NO EVENT")
        val channels = names.mapIndexed { i, n -> channel(i + 1, n) } + channel(20, "US: ESPN 2", "US | Sports")
        channels.take(6).forEach { list(it, eastern(22, 18), eastern(22, 23), it.name) }
        val espn2 = channels.last()
        list(espn2, eastern(22, 18), eastern(22, 20), "College Basketball: Indiana")
        list(espn2, eastern(22, 20), eastern(22, 22), "WTGL Golf : Finals, Match 1: Teams TBA")
        val ev = game(fdu, indiana, start)
        val found = find(listOf(ev), channels, now, SportsSettings(region = "US")).getValue(ev.id)
        assertEquals(listOf("c4", "c20"), found.map { it.channel.key })
        assertTrue(found[0].sure)
        assertFalse(found[1].sure)
    }

    @Test fun `every usual spelling of a school finds its game`() {
        val start = eastern(22, 19)
        val wmuAtPurdue = game(westernMichigan, purdue, start)
        assertEquals(3, named(wmuAtPurdue, "W. Michigan at Purdue", "Western Michigan @ Purdue", "NCAAM 12: W Michigan vs #5 Purdue").size)
        assertEquals(2, named(game(michiganState, purdue, start), "Michigan St. at Purdue", "Michigan State vs. Purdue").size)
        val joes = school(men, "Saint Joseph's", "Saint Joseph's", "Hawks", "JOES")
        assertEquals(4, named(game(joes, purdue, start), "Saint Joseph's at Purdue", "St. Joseph's at Purdue", "St Josephs at Purdue",
            "Saint Joseph’s at Purdue").size)
        val aggies = school(men, "Texas A&M", "Texas A&M", "Aggies", "TA&M")
        assertEquals(3, named(game(aggies, purdue, start), "Texas A&M at Purdue", "Texas AM at Purdue", "TEXAS A & M at Purdue").size)
        // Both sides by their short names, and one by its letters beside the other's name.
        val unc = school(men, "North Carolina", "North Carolina", "Tar Heels", "UNC")
        assertEquals(1, named(game(fdu, westernMichigan, start), "FDU at W. Michigan").size)
        assertEquals(2, named(game(unc, purdue, start), "UNC at Purdue", "Purdue vs. No. 7 UNC").size)
        val ohioState = school(men, "Ohio State", "Ohio State", "Buckeyes", "OSU")
        assertEquals(listOf("OSU at Purdue"), named(game(ohioState, purdue, start), "OSU at Purdue", "Purdue Hoops | OSU Recap"))
    }

    @Test fun `a longer school name, the other team of the school, another sport or another day isn't this game`() {
        val start = eastern(22, 19)
        val ev = game(michigan, purdue, start)
        assertEquals(listOf("Michigan at Purdue", "Michigan vs Purdue | Michigan St. is next", "Basketball (M) Michigan at Purdue Dec 22 07:00PM ET"),
            named(ev, "Michigan at Purdue", "Michigan St at Purdue", "W. Michigan at Purdue", "Michigan at Purdue Fort Wayne",
                "Michigan vs Purdue | Michigan St. is next", "Basketball (W) Michigan at Purdue", "Women's Basketball: Michigan at Purdue",
                "Hockey: Michigan at Purdue", "Basketball (M) Michigan at Purdue Dec 22 07:00PM ET",
                "Basketball (M) Michigan at Purdue Dec 21 07:00PM ET", "Michigan at Purdue 23 Dec 7PM ET"))
        val womens = game(michigan, purdue, start, women)
        assertEquals(listOf("Basketball (W) Michigan at Purdue", "Michigan at Purdue"),
            named(womens, "Basketball (W) Michigan at Purdue", "Basketball (M) Michigan at Purdue", "Michigan at Purdue").sorted())
    }

    @Test fun `a professional game keeps its channels, and team letters beside a full name count`() {
        val league = "football/nfl"
        val lions = TeamInfo(league, "8", "Lions", "Detroit Lions", "DET", "Detroit", null, null, null)
        val chiefs = TeamInfo(league, "12", "Chiefs", "Kansas City Chiefs", "KC", "Kansas City", null, null, null)
        val ev = game(lions, chiefs, eastern(22, 19), league)
        assertEquals(listOf("NFL 01: Lions @ Chiefs", "NFL 02: DET at KC", "NFL 03: DET @ Chiefs").sorted(),
            named(ev, "NFL 01: Lions @ Chiefs", "NFL 02: DET at KC", "NFL 03: DET @ Chiefs", "NFL 04: DET Pistons").sorted())
    }

    @Test fun `a women's listing isn't a guess for the men's game`() {
        val start = eastern(22, 19)
        val channels = listOf(channel(1, "ESPN 2"), channel(2, "ESPNU"), channel(3, "ESPN"))
        list(channels[0], start, start + 2 * hour, "Women's College Basketball: Indiana at Iowa")
        list(channels[1], start, start + 2 * hour, "College Basketball: Indiana State at Drake")
        list(channels[2], start, start + 2 * hour, "College Basketball: FDU at Indiana")
        val ev = game(fdu, indiana, start)
        assertEquals(listOf("c3"), find(listOf(ev), channels, start + hour).getValue(ev.id).map { it.channel.key })
    }

    @Test fun `every school finds its own channels, however they're written, and no other school's`() {
        val start = eastern(22, 19)
        val home = school(men, "Testville", "Testville", "Testers", "TST")
        val schools = SCHOOLS.split(", ")
        assertTrue(schools.size > 340)
        val events = schools.associateWith { game(TeamInfo(men, it, it, "$it Mascots", "", it, null, null, null), home, start).copy(id = it) }
        val names = schools.flatMap { s -> SportsSchools.spellings(s).flatMap { listOf("Basketball (M) $it at Testville", "Men's Basketball: $it @ Testville") }.map { it to s } }
        val channels = names.mapIndexed { i, (name, _) -> channel(i + 1, name) }
        val found = find(events.values.toList(), channels, start + hour)
        val wanted = channels.zip(names).groupBy({ it.second.second }, { it.first.name }).mapValues { it.value.toSet() }
        val wrong = schools.mapNotNull { s ->
            val got = found[s].orEmpty().mapTo(HashSet()) { it.channel.name }
            if (got == wanted[s]) null else "$s: missed ${wanted.getValue(s) - got}, wrong ${got - wanted.getValue(s)}"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun `doubtful channels stay in the list, after the rest and after a sharper picture`() {
        val how = MatchReason.Guide("College Basketball")
        fun match(i: Int, quality: String, score: Int = 90) = ChannelMatch(channel(i, "Station $i"), score, how, null, quality, false)
        val golf = match(1, "4K", 58)
        val game = match(2, "HD")
        val marked = mapOf("g" to listOf(golf, game), "other" to listOf(golf)).withMovedOn(mapOf("g" to setOf("c1")))
        assertEquals(listOf("c2", "c1"), marked.getValue("g").map { it.channel.key })
        assertEquals(listOf(golf), marked["other"])
        assertEquals(listOf("c2", "c1"), com.nuvio.tv.livetv.sports.probe.sportsProbeChannelRows(marked.getValue("g").map(::listOf), emptyMap(),
            automatic = false).map { it.single().channel.key })
        val same = listOf(game, golf.copy(doubtful = true))
        assertTrue(same === same.doubtfulLast())
    }

    private companion object {
        /** Division I schools by the names ESPN uses for them. */
        const val SCHOOLS = "Abilene Christian, Air Force, Akron, Alabama, Alabama A&M, Alabama State, Alcorn State, American University, App State, " +
            "Arizona, Arizona State, Arkansas, Arkansas State, Arkansas-Pine Bluff, Army, Auburn, Austin Peay, Ball State, Baylor, Bellarmine, " +
            "Belmont, Bethune-Cookman, Binghamton, Boise State, Boston College, Boston University, Bowling Green, Bradley, Brown, Bryant, " +
            "Bucknell, Buffalo, Butler, BYU, Cal Poly, Cal State Bakersfield, Cal State Fullerton, Cal State Northridge, California, " +
            "California Baptist, Campbell, Canisius, Central Arkansas, Central Connecticut, Central Michigan, Charleston, Charleston Southern, " +
            "Charlotte, Chattanooga, Chicago State, Cincinnati, Clemson, Cleveland State, Coastal Carolina, Colgate, Colorado, Colorado State, " +
            "Columbia, Coppin State, Cornell, Creighton, Dartmouth, Davidson, Dayton, Delaware, Delaware State, Denver, DePaul, Detroit Mercy, " +
            "Drake, Drexel, Duke, Duquesne, East Carolina, East Tennessee State, East Texas A&M, Eastern Illinois, Eastern Kentucky, " +
            "Eastern Michigan, Eastern Washington, Elon, Evansville, Fairfield, Fairleigh Dickinson, Florida, Florida A&M, Florida Atlantic, " +
            "Florida Gulf Coast, Florida International, Florida State, Fordham, Fresno State, Furman, Gardner-Webb, George Mason, " +
            "George Washington, Georgetown, Georgia, Georgia Southern, Georgia State, Georgia Tech, Gonzaga, Grambling, Grand Canyon, Green Bay, " +
            "Hampton, Harvard, Hawai'i, High Point, Hofstra, Holy Cross, Houston, Houston Christian, Howard, Idaho, Idaho State, Illinois, " +
            "Illinois State, Incarnate Word, Indiana, Indiana State, Iona, Iowa, Iowa State, IU Indianapolis, Jackson State, Jacksonville, " +
            "Jacksonville State, James Madison, Kansas, Kansas City, Kansas State, Kennesaw State, Kent State, Kentucky, La Salle, Lafayette, " +
            "Lamar, Le Moyne, Lehigh, Liberty, Lindenwood, Lipscomb, Little Rock, Long Beach State, Long Island University, Longwood, Louisiana, " +
            "Louisiana Tech, Louisville, Loyola Chicago, Loyola Maryland, Loyola Marymount, LSU, Maine, Manhattan, Marist, Marquette, Marshall, " +
            "Maryland, Maryland Eastern Shore, Massachusetts, McNeese, Memphis, Mercer, Mercyhurst, Merrimack, Miami, Miami (OH), Michigan, " +
            "Michigan State, Middle Tennessee, Milwaukee, Minnesota, Mississippi State, Mississippi Valley State, Missouri, Missouri State, " +
            "Monmouth, Montana, Montana State, Morehead State, Morgan State, Mount St. Mary's, Murray State, Navy, NC State, Nebraska, Nevada, " +
            "New Hampshire, New Haven, New Mexico, New Mexico State, New Orleans, Niagara, Nicholls, NJIT, Norfolk State, North Alabama, North Carolina, " +
            "North Carolina A&T, North Carolina Central, North Dakota, North Dakota State, North Florida, North Texas, Northeastern, " +
            "Northern Arizona, Northern Colorado, Northern Illinois, Northern Iowa, Northern Kentucky, Northwestern, Northwestern State, " +
            "Notre Dame, Oakland, Ohio, Ohio State, Oklahoma, Oklahoma State, Old Dominion, Ole Miss, Omaha, Oral Roberts, Oregon, Oregon State, " +
            "Pacific, Penn State, Pennsylvania, Pepperdine, Pittsburgh, Portland, Portland State, Prairie View A&M, Presbyterian, Princeton, " +
            "Providence, Purdue, Purdue Fort Wayne, Queens University, Quinnipiac, Radford, Rhode Island, Rice, Richmond, Rider, Robert Morris, " +
            "Rutgers, Sacramento State, Sacred Heart, Saint Francis, Saint Joseph's, Saint Louis, Saint Mary's, Saint Peter's, Sam Houston, " +
            "Samford, San Diego, San Diego State, San Francisco, San José State, Santa Clara, Seattle U, Seton Hall, Siena, SIU Edwardsville, " +
            "SMU, South Alabama, South Carolina, South Carolina State, South Carolina Upstate, South Dakota, South Dakota State, South Florida, " +
            "Southeast Missouri State, Southeastern Louisiana, Southern, Southern Illinois, Southern Indiana, Southern Miss, Southern Utah, " +
            "St. Bonaventure, St. John's, St. Thomas-Minnesota, Stanford, Stephen F. Austin, Stetson, Stonehill, Stony Brook, Syracuse, " +
            "Tarleton State, TCU, Temple, Tennessee, Tennessee State, Tennessee Tech, Texas, Texas A&M, Texas A&M-Corpus Christi, " +
            "Texas Southern, Texas State, Texas Tech, The Citadel, Toledo, Towson, Troy, Tulane, Tulsa, UAB, UAlbany, UC Davis, UC Irvine, " +
            "UC Riverside, UC San Diego, UC Santa Barbara, UCF, UCLA, UConn, UIC, UL Monroe, UMass Lowell, UMBC, UNC Asheville, UNC Greensboro, " +
            "UNC Wilmington, UNLV, USC, UT Arlington, UT Martin, UT Rio Grande Valley, Utah, Utah State, Utah Tech, Utah Valley, UTEP, UTSA, " +
            "Valparaiso, Vanderbilt, VCU, Vermont, Villanova, Virginia, Virginia Tech, VMI, Wagner, Wake Forest, Washington, Washington State, " +
            "Weber State, West Georgia, West Virginia, Western Carolina, Western Illinois, Western Kentucky, Western Michigan, Wichita State, " +
            "William & Mary, Winthrop, Wisconsin, Wofford, Wright State, Wyoming, Xavier, Yale, Youngstown State"
    }
}
