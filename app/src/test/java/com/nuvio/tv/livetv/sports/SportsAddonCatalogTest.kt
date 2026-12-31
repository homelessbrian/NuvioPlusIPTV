package com.nuvio.tv.livetv.sports

import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.dto.CatalogResponseDto
import com.nuvio.tv.data.remote.dto.MetaPreviewDto
import com.nuvio.tv.data.remote.dto.StreamDto
import com.nuvio.tv.data.remote.dto.StreamResponseDto
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogExtra
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.repository.AddonRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import retrofit2.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsAddonCatalogTest {
    @Test fun `a finished game requests replay by default and only an explicit live lookup returns the broadcast`() = runBlocking {
        val base = "https://sports.example.invalid"
        val game = SportsEvent("game", "nfl", System.currentTimeMillis(), true, GameState.POST,
            "North Owls vs South Bears", null, "Final", null, null)
        val catalogs = listOf("live", "replays").map { id -> CatalogDescriptor(ContentType.TV, "sport", id, id) }
        val addon = Addon(id = "fixture", name = "Fixture", version = "1", description = null, logo = null,
            baseUrl = base, catalogs = catalogs, types = emptyList(), resources = emptyList())
        val installed = mockk<AddonRepository>()
        every { installed.getInstalledAddons() } returns flowOf(listOf(addon))
        val api = mockk<AddonApi>()
        for (id in listOf("live", "replays")) {
            val meta = MetaPreviewDto(id = id, type = "sport", name = game.title)
            coEvery { api.getCatalog("$base/catalog/sport/$id.json") } returns Response.success(CatalogResponseDto(listOf(meta)))
            val stream = StreamDto(name = id, url = "$base/$id.m3u8")
            coEvery { api.getStreams("$base/stream/sport/$id.json") } returns Response.success(StreamResponseDto(listOf(stream)))
        }
        val source = SportsAddonSource(mockk(), api, installed)
        val ordinary = source.find(game)
        assertEquals(listOf("$base/replays.m3u8"), ordinary.vod.map { it.channel.url })
        assertTrue(ordinary.live.isEmpty())
        coVerify(exactly = 0) { api.getCatalog("$base/catalog/sport/live.json") }

        val requested = source.findLive(game)
        assertEquals(listOf("$base/live.m3u8"), requested.map { it.channel.url })
        coVerify(exactly = 1) { api.getStreams("$base/stream/sport/replays.json") }
    }

    @Test fun `no sources notices allow search and a later retry without probing a placeholder`() = runBlocking {
        val base = "https://sports.example.invalid"
        val game = SportsEvent("game", "basketball/mens-college-basketball", System.currentTimeMillis(),
            true, GameState.LIVE, "Duke at Texas Tech", null, null, null, null)
        val catalog = CatalogDescriptor(ContentType.TV, "sport", "live", "Live", listOf(CatalogExtra("search")))
        val addon = Addon(id = "fixture", name = "Fixture", version = "1", description = null, logo = null,
            baseUrl = base, catalogs = listOf(catalog), types = emptyList(), resources = emptyList())
        val installed = mockk<AddonRepository>()
        every { installed.getInstalledAddons() } returns flowOf(listOf(addon))
        val api = mockk<AddonApi>()
        val listed = MetaPreviewDto(id = "listed", type = "sport", name = game.title)
        val alternate = listed.copy(id = "alternate")
        coEvery { api.getCatalog("$base/catalog/sport/live.json") } returns Response.success(CatalogResponseDto(listOf(listed)))
        coEvery { api.getCatalog("$base/catalog/sport/live/search=Duke%20at%20Texas%20Tech.json") } returns
            Response.success(CatalogResponseDto(listOf(listed, alternate)))
        val notices = listOf(
            StreamDto(name = "No Sources Exist", url = "$base/info"),
            StreamDto(title = "No sources have been scheduled for this event", url = "$base/notice"),
            StreamDto(description = "  NO STREAMS AVAILABLE", url = "$base/message")
        )
        val stream = StreamDto(name = "Game feed", url = "$base/live.m3u8")
        coEvery { api.getStreams("$base/stream/sport/listed.json") } returns Response.success(StreamResponseDto(notices))
        coEvery { api.getStreams("$base/stream/sport/alternate.json") } returnsMany listOf(
            Response.success(StreamResponseDto(notices)), Response.success(StreamResponseDto(notices + stream))
        )
        val source = SportsAddonSource(mockk(), api, installed)
        assertTrue(source.find(game).live.isEmpty())
        assertEquals(listOf(stream.url), source.find(game).live.map { it.channel.url })
        coVerify(exactly = 2) { api.getStreams("$base/stream/sport/listed.json") }
        coVerify(exactly = 2) { api.getStreams("$base/stream/sport/alternate.json") }
    }

    @Test fun `links to web pages are not channels and the game is asked for again`() = runBlocking {
        val base = "https://sports.example.invalid"
        val game = SportsEvent("game", "basketball/nba", System.currentTimeMillis(), true, GameState.LIVE,
            "North Owls vs South Bears", null, null, null, null)
        val catalog = CatalogDescriptor(ContentType.TV, "sport", "live", "Live")
        val addon = Addon(id = "fixture", name = "Fixture", version = "1", description = null, logo = null,
            baseUrl = base, catalogs = listOf(catalog), types = emptyList(), resources = emptyList())
        val installed = mockk<AddonRepository>()
        every { installed.getInstalledAddons() } returns flowOf(listOf(addon))
        val api = mockk<AddonApi>()
        val meta = MetaPreviewDto(id = "listed", type = "sport", name = game.title)
        coEvery { api.getCatalog("$base/catalog/sport/live.json") } returns Response.success(CatalogResponseDto(listOf(meta)))
        val notices = listOf(
            StreamDto(name = "Scheduled · 3 sources", url = "$base/health"),
            StreamDto(name = "Please reinstall the addon", url = "$base/abc/Configure/?from=player"),
            StreamDto(name = "Locked feed · Upgrade to watch", url = "https://www.example.invalid"),
            StreamDto(name = "A sale", url = "https://shop.example.invalid/")
        )
        val feeds = listOf(
            StreamDto(name = "Game feed", url = "$base/m3u/1/live.m3u8?token=a/health"),
            StreamDto(name = "Path feed", url = "$base/health/live.ts")
        )
        coEvery { api.getStreams("$base/stream/sport/listed.json") } returnsMany listOf(
            Response.success(StreamResponseDto(notices)), Response.success(StreamResponseDto(notices + feeds))
        )
        val source = SportsAddonSource(mockk(), api, installed)
        assertTrue(source.find(game).live.isEmpty())
        assertEquals(feeds.map { it.url }, source.find(game).live.map { it.channel.url })
    }

    @Test fun `long stream names end on a whole part and lose no dots to the picture size`() = runBlocking {
        val base = "https://sports.example.invalid"
        val game = SportsEvent("game", "basketball/nba", System.currentTimeMillis(), true, GameState.LIVE,
            "North Owls vs South Bears", null, null, null, null)
        val catalog = CatalogDescriptor(ContentType.TV, "sport", "live", "Live")
        val addon = Addon(id = "fixture", name = "Fixture", version = "1", description = null, logo = null,
            baseUrl = base, catalogs = listOf(catalog), types = emptyList(), resources = emptyList())
        val installed = mockk<AddonRepository>()
        every { installed.getInstalledAddons() } returns flowOf(listOf(addon))
        val api = mockk<AddonApi>()
        val meta = MetaPreviewDto(id = "listed", type = "sport", name = game.title)
        coEvery { api.getCatalog("$base/catalog/sport/live.json") } returns Response.success(CatalogResponseDto(listOf(meta)))
        val stream = StreamDto(name = "Feed (Strong) · US : ONE", url = "$base/live.m3u8",
            title = "1280x720 · Stereo · ~7.2 Mbps · Feed (Strong) · small delay")
        coEvery { api.getStreams("$base/stream/sport/listed.json") } returns Response.success(StreamResponseDto(listOf(stream)))
        val name = SportsAddonSource(mockk(), api, installed).find(game).live.single().channel.name
        assertEquals("Feed (Strong) · US : ONE · 1280x720 · Stereo · ~7.2 Mbps", name)
        assertEquals("Feed (Strong) · US : ONE · Stereo · ~7.2 Mbps", ChannelNameTags.withoutQualityWords(name))
    }

    private fun rank(id: String, name: String, sport: Sport, league: List<String>, days: Int?) =
        SportsAddonSource.catalogRank(id, name, sport, league.map { SportsAddonSource.words(it) }, days)

    @Test
    fun `date with no time is read`() {
        val nov8 = SportsAddonSource.parseDay(listOf("Status: Replay (Nov 8, 2026)"))
        assertNotNull(nov8)
        assertEquals(nov8, SportsAddonSource.parseDay(listOf("AMERICAN_FOOTBALL • Nov 8, 2026")))
        assertEquals(nov8, SportsAddonSource.parseDay(listOf("8 November 2026")))
        assertEquals(nov8, SportsAddonSource.parseDay(listOf("2026-11-08")))
        assertNull(SportsAddonSource.parseDay(listOf("League: NFL")))
    }

    @Test
    fun `american football lists are not soccer lists`() {
        assertEquals(setOf(Sport.AMERICAN_FOOTBALL), SportsAddonSource.sportsNamed(" nuvio sports replays american football nfl replays "))
        assertEquals(setOf(Sport.FOOTBALL), SportsAddonSource.sportsNamed(" nuvio sports replays football premier league "))
        assertEquals(-1, rank("nuvio_sports_replays_football", "⚽ All Football Replays", Sport.AMERICAN_FOOTBALL, listOf("NFL"), 7))
        assertEquals(-1, rank("nuvio_sports_replays_american_football", "All American Football Replays", Sport.FOOTBALL, listOf("Premier League", "EPL"), 7))
    }

    @Test
    fun `the game's own league list comes first, and day lists that can't hold it are skipped`() {
        val nfl = listOf("NFL", "NFL")
        val league = rank("nuvio_sports_replays_american_football_nfl", "🏈 NFL Replays", Sport.AMERICAN_FOOTBALL, nfl, 7)
        val all = rank("nuvio_sports_replays_american_football", "All American Football Replays", Sport.AMERICAN_FOOTBALL, nfl, 7)
        val week = rank("nuvio_sports_replays_american_football_this_week", "📅 This Week's Games", Sport.AMERICAN_FOOTBALL, nfl, 7)
        assertTrue(league > week && week > all && all >= 0)
        assertEquals(-1, rank("nuvio_sports_replays_american_football_today", "📅 Today's Games", Sport.AMERICAN_FOOTBALL, nfl, 7))
        assertEquals(-1, rank("nuvio_sports_replays_american_football_yesterday", "📅 Yesterday's Games", Sport.AMERICAN_FOOTBALL, nfl, 7))
        assertTrue(rank("nuvio_sports_replays_american_football_older", "📅 Older Games", Sport.AMERICAN_FOOTBALL, nfl, 7) > all)
        // Another league's own list goes after the sport's general list.
        assertTrue(rank("nuvio_sports_replays_football_premier_league", "Premier League Replays", Sport.FOOTBALL, listOf("La Liga", "LaLiga"), 3) <
            rank("nuvio_sports_replays_football", "⚽ All Football Replays", Sport.FOOTBALL, listOf("La Liga", "LaLiga"), 3))
    }

    @Test fun `national teams match however an addon writes them, and only with the right opponent`() {
        fun team(name: String) = TeamInfo("tsdb/5998", name, name, name, name.take(3), null, null, null, null)
        fun game(away: String, home: String, listed: String): Int {
            val now = System.currentTimeMillis()
            val ev = SportsEvent("game", "tsdb/5998", now, true, GameState.LIVE, "$away at $home", null, null,
                Side(team(away), null, null, false, false), Side(team(home), null, null, false, true))
            val addon = Addon(id = "fixture", name = "Fixture", version = "1", description = null, logo = null,
                baseUrl = "https://sports.example.invalid", catalogs = emptyList(), types = emptyList(), resources = emptyList())
            val name = SportsCatalog.norm(listed)
            return SportsAddonSource.gameScore(ev, SportsAddonSource.AddonGame(addon, "sport", "g", listed, name, name, now), false)
        }
        assertEquals(100, game("USA", "Finland", "Finland U20 vs USA U20"))
        assertEquals(100, game("USA", "Finland", "United States vs Finland"))
        assertEquals(100, game("United States", "Finland", "USA vs Finland"))
        assertEquals(100, game("Czechia", "Norway", "Czech Republic U20 vs Norway U20"))
        assertEquals(0, game("USA", "Finland", "USA U20 vs Sweden U20"))
        assertEquals(0, game("USA", "Finland", "Canada U20 vs Finland U20"))
    }
}
