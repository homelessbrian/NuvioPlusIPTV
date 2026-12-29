package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.EpgDatabase
import com.nuvio.tv.livetv.data.LiveTvChannelStore
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.PlaylistSource
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SportsMatcherPlaybackTest {
    private val now = 1_800_000_000_000L
    private val guideIndices = setOf(0, 384, 767)
    private lateinit var database: EpgDatabase
    private lateinit var channels: List<LiveChannel>

    @Before fun createGuide() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("livetv_guide2.db")
        database = EpgDatabase(context)
        channels = (0 until 768).map { index -> channel("guide-$index", "Station $index") } + listOf(
            channel("name-at-end", "Detroit Lions at Pittsburgh Steelers"),
            channel("network-at-end", "ESPN HD")
        )
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            repeat(768) { index ->
                db.execSQL("INSERT INTO chan (ch, gid, sh) VALUES (?, ?, 0)", arrayOf<Any>("guide-$index", index + 1))
                db.execSQL("INSERT INTO listings (gid, start, stop, title) VALUES (?, ?, ?, ?)", arrayOf<Any>(
                    index + 1, now, now + 3 * 60 * 60_000L,
                    if (index in guideIndices) "Detroit Lions at Pittsburgh Steelers" else "Local News Bulletin $index"
                ))
            }
            db.execSQL("INSERT INTO chan (ch, gid, sh) VALUES ('network-at-end', 900, 0), ('not-provided', 901, 0)")
            db.execSQL("INSERT INTO listings (gid, start, stop, title) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(900, now, now + 3 * 60 * 60_000L, "Live NFL Football"))
            // Database rows alone must not add a channel outside the supplied eligible list.
            db.execSQL("INSERT INTO listings (gid, start, stop, title) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(901, now, now + 3 * 60 * 60_000L, "Detroit Lions at Pittsburgh Steelers"))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @After fun closeGuide() = database.close()

    @Test fun `regional network aliases keep their market even with generic guide text`() {
        val names = listOf("NBC Sports California", "NBC Sports CA HD", "NBC Sports Bay Area",
            "CA | NBC Sports Boston", "NBC Sports Philadelphia", "NBC WWLP")
        val rows = names.mapIndexed { i, name -> channel("guide-$i", name) }
        database.writableDatabase.execSQL("UPDATE listings SET title = 'Live NFL Football'")
        fun matched(network: String): Set<String> {
            val game = input().events.single().copy(broadcasts = listOf(network))
            val data = SportsMatcher.Input(listOf(game), rows, emptyMap(), 0, SportsSettings(), now)
            return SportsMatcher(database).match(data).matches[game.id].orEmpty().map { it.channel.name }.toSet()
        }

        assertEquals(names.take(2).toSet(), matched("NBC Sports CA"))
        assertEquals(names.take(2).toSet(), matched("NBC Sports California"))
        assertEquals(setOf(names[2]), matched("NBC Sports BA"))
    }

    @Test fun `checkpoints preserve guide name and network matches across the entire supplied list`() {
        val baseline = SportsMatcher(database).match(input()).matches
        var checkpoints = 0
        val checked = SportsMatcher(database, checkpoint = { checkpoints++ }).match(input()).matches

        assertExpectedChannels(baseline)
        assertEquals(baseline, checked)
        assertEquals(baseline, SportsMatcher(database, lowRam = true).match(input()).matches)
        assertTrue("The actual guide and matching batches must exercise the callback", checkpoints > 10)
    }

    @Test fun `Stalker replay needs the exact shifted guide airing and portal on cache hits too`() {
        val ref = com.nuvio.stalker.StalkerStreamRef(com.nuvio.stalker.StalkerContentKind.LIVE,
            "10", "fixture", sourceIdentity = "portal")
        val ch = channels.first().copy(stalkerRef = ref, catchup = com.nuvio.tv.livetv.model.CatchupInfo("stalker", null, 3))
        database.writableDatabase.execSQL(
            "UPDATE listings SET provider_id = 'airing', provider_source = 'portal' WHERE gid = 1")
        val shift = 15 * 60_000L
        val game = input().events.single().copy(startMs = now + shift)
        val at = now + shift + 60_000L
        val data = SportsMatcher.Input(listOf(game), listOf(ch), emptyMap(), shift, SportsSettings(), at)
        val matcher = SportsMatcher(database)
        repeat(2) {
            val match = matcher.match(data).matches.getValue(game.id).single()
            assertTrue(match.catchup)
            assertEquals("airing", match.program?.providerProgramId)
            assertEquals(game.startMs, match.program?.startMs)
        }
        val stop = now + 3 * 3_600_000L
        assertEquals(null, stalkerReplay(database, ch, now, stop, "Another show", shift, at))
        val other = ch.copy(stalkerRef = ref.copy(sourceIdentity = "another"))
        assertEquals(null, stalkerReplay(database, other, now, stop, game.title, shift, at))
    }

    @Test fun `dropping playback indexes keeps channel rankings and guide hits`() {
        val matcher = SportsMatcher(database, lowRam = true)
        val expected = matcher.match(input()).matches
        assertExpectedChannels(expected)
        repeat(3) {
            matcher.releaseIndexes()
            assertEquals(expected, matcher.match(input()).matches)
        }
    }

    @Test fun `deferring midway through a guide scan cannot cache a truncated result and resume finds every match`() {
        val baseline = SportsMatcher(database).match(input()).matches
        assertExpectedChannels(baseline)
        var defer = true
        var guideBatches = 0
        var urgentPublications = 0
        val matcher = SportsMatcher(database, checkpoint = {
            // Other matching stages also checkpoint. Interrupt specifically while a real
            // SQLite guide cursor is scanning, after it has already read its first batch.
            val scanningGuide = Thread.currentThread().stackTrace.any {
                it.className == EpgDatabase::class.java.name && it.methodName == "scanListingsGrouped"
            }
            if (defer && scanningGuide && ++guideBatches == 2) throw SportsMatchDeferred()
        })

        var deferred = false
        try {
            matcher.match(input(), onUrgent = { urgentPublications++ })
        } catch (_: SportsMatchDeferred) {
            deferred = true
        }
        assertTrue("A partial guide read must unwind rather than return a successful subset", deferred)
        assertEquals(2, guideBatches)
        assertEquals(0, urgentPublications)
        assertNotNull("Mandatory guide access remains available", database.program("guide-767", now))

        defer = false
        val resumed = matcher.match(input()).matches
        assertExpectedChannels(resumed)
        assertEquals(baseline, resumed)
        // A further call exercises the saved in-memory slot cache after the resumed search.
        assertEquals(baseline, matcher.match(input()).matches)
    }

    private fun assertExpectedChannels(matches: Map<String, List<ChannelMatch>>) {
        val game = matches.getValue("game")
        assertEquals(guideIndices.mapTo(HashSet()) { "guide-$it" } + setOf("name-at-end", "network-at-end"),
            game.mapTo(HashSet()) { it.channel.key })
        for (index in guideIndices) assertTrue(game.single { it.channel.key == "guide-$index" }.how is MatchReason.Guide)
        assertEquals(MatchReason.ChannelName, game.single { it.channel.key == "name-at-end" }.how)
        assertTrue(game.single { it.channel.key == "network-at-end" }.how is MatchReason.ListedByEspn)
    }

    @Test fun `an events playlist still matches by guide name and network after leaving Live TV`() = runBlocking {
        val events = PlaylistSource("fixture", "Events", "https://example.invalid/events")
        val sources = MutableStateFlow(listOf(events))
        val raw = channels
        val repo = mockk<LiveTvRepository> {
            every { channels } returns MutableStateFlow(raw)
            every { epgLogos } returns MutableStateFlow(emptyMap())
        }
        val prefs = mockk<LiveTvPreferences> {
            every { playlists } returns sources
            every { userState } returns flowOf(LiveUserState())
            every { settings } returns flowOf(LiveTvSettings(cleanChannelNames = false))
        }
        val store = LiveTvChannelStore(repo, prefs, RuntimeEnvironment.getApplication())
        withTimeout(5_000) { store.displayChannels.first { it.isNotEmpty() } }
        sources.value = listOf(events.copy(sportsOnly = true))
        withTimeout(5_000) { store.displayChannels.first { it.isEmpty() } }
        assertExpectedChannels(SportsMatcher(database).match(input(store.allDisplayChannels.value)).matches)
        sources.value = listOf(events)
        assertEquals(raw.size, withTimeout(5_000) { store.displayChannels.first { it.isNotEmpty() } }.size)
    }

    @Test fun `an earlier game on another network cannot hide a later kickoff`() {
        val espn = channel("guide-1", "ESPN HD")
        val start = now + 25 * 60_000L
        val db = database.writableDatabase
        db.execSQL("UPDATE listings SET title = 'Local News', stop = ? WHERE gid = 2", arrayOf<Any>(start))
        db.execSQL("INSERT INTO listings (gid, start, stop, title) VALUES (2, ?, ?, 'Live NFL Football')",
            arrayOf<Any>(start, start + 3_600_000L))
        val late = input().events.single().copy(startMs = start)
        val early = late.copy(id = "other", startMs = now, broadcasts = listOf("FOX"),
            title = "Chicago Bears at Minnesota Vikings", away = side("chi", "Chicago Bears", "CHI", false),
            home = side("min", "Minnesota Vikings", "MIN", true))
        fun channelsForLateGame(events: List<SportsEvent>) = SportsMatcher(database).match(
            SportsMatcher.Input(events, listOf(espn), emptyMap(), 0, SportsSettings(), start)
        ).matches[late.id].orEmpty().map { it.channel.key }

        assertEquals(listOf(espn.key), channelsForLateGame(listOf(late)))
        assertEquals(listOf(espn.key), channelsForLateGame(listOf(early, late)))
    }

    @Test fun `games of one league at the same kickoff each get the network's channel showing the sport`() {
        val news = channel("guide-5", "ESPN FHD") // A copy showing the news: never a game channel.
        val first = input().events.single()
        val second = first.copy(id = "other", title = "Chicago Bears at Minnesota Vikings",
            away = side("chi", "Chicago Bears", "CHI", false), home = side("min", "Minnesota Vikings", "MIN", true))
        val third = second.copy(id = "third", title = "Dallas Cowboys at New York Giants",
            away = side("dal", "Dallas Cowboys", "DAL", false), home = side("nyg", "New York Giants", "NYG", true))
        fun networkChannels(events: List<SportsEvent>) = SportsMatcher(database).match(
            SportsMatcher.Input(events, channels + news, emptyMap(), 0, SportsSettings(), now)
        ).matches.mapValues { (_, hits) -> hits.filter { it.how is MatchReason.ListedByEspn }.map { it.channel.key } }

        val together = networkChannels(listOf(first, second, third))
        for (game in listOf(first, second, third)) {
            assertEquals(game.id, listOf("network-at-end"), together[game.id])
            // The same as when the game is matched on its own.
            assertEquals(game.id, networkChannels(listOf(game))[game.id], together[game.id])
        }
    }

    private fun input(channels: List<LiveChannel> = this.channels) = SportsMatcher.Input(
        events = listOf(SportsEvent(
            id = "game", leagueId = "football/nfl", startMs = now, hasTime = true, state = GameState.LIVE,
            title = "Detroit Lions at Pittsburgh Steelers", subtitle = null, status = "1st",
            away = side("detroit", "Detroit Lions", "DET", false),
            home = side("pittsburgh", "Pittsburgh Steelers", "PIT", true),
            broadcasts = listOf("ESPN")
        )),
        channels = channels, quality = emptyMap(), shiftMs = 0, settings = SportsSettings(), now = now
    )

    private fun side(id: String, name: String, abbr: String, home: Boolean) = Side(
        TeamInfo("football/nfl", id, name, name, abbr, null, null, null, null), "0", null, false, home
    )

    private fun channel(key: String, name: String) = LiveChannel(
        key, "fixture", "Fixture", name, null, null, null, "sports", "Sports", 1, "https://example.invalid/$key"
    )
}
