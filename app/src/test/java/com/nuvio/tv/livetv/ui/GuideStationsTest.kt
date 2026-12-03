package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.sports.probe.SportsProbeResult
import com.nuvio.tv.livetv.sports.probe.SportsProbeStatus
import com.nuvio.tv.livetv.sports.probe.selectCheckedFeed
import org.junit.Assert.*
import org.junit.Test

class GuideStationsTest {
    private val sources = (1..5).map { "p$it" }
    private val options = LiveTvSettings(groupDuplicateChannels = true, backupSourceOrder = sources.reversed().joinToString("\n"))
    private fun feed(provider: Int, name: String, id: String? = null) = LiveChannel(
        "$provider/$name", "p$provider", "Provider $provider", name, id, null, null,
        "p$provider/sports", "Sports", provider, "https://example.invalid/$provider/$name"
    )
    private val espn = listOf("US: ESPN HD", "ESPN (Backup)", "ESPN 4K", "ESPN FHD", "ESPN").mapIndexed { i, name -> feed(i + 1, name, "ESPN.us") }

    @Test fun fiveProvidersShareOneRowAndKeepOriginalFeeds() {
        val list = espn + feed(2, "ESPN2")
        val index = GuideStations.build(list, options, sources)
        val state = buildUi(list, LiveUserState(), options.copy(sequentialNumbers = true), ChannelGroup.ALL, "", true, stations = index)
        assertEquals(listOf(espn.last().key, list.last().key), state.channels.map { it.key })
        assertEquals(listOf(1, 2), state.channels.map { it.number })
        assertEquals(2, state.groups.single { it.id == ChannelGroup.ALL }.count)
        assertEquals(list, state.ungroupedChannels)
        for (ch in espn) {
            assertEquals(espn.last().key, state.rowKey(ch.key))
            assertEquals(espn.reversed(), index.backups(ch.key))
        }
        assertTrue(state.alternatives(list.last().key).isEmpty())
        assertEquals(list, buildUi(list, LiveUserState(), LiveTvSettings(), ChannelGroup.ALL, "", true).channels)
    }

    @Test fun countryAliasesAndResolutionTagsStillMatchWithoutEpgIds() {
        val channels = listOf(feed(1, "USA: ESPN 720p"), feed(2, "US: ESPN 1080p"), feed(3, "ESPN HD"))
        assertEquals(1, GuideStations.build(channels, options, sources).rows(channels).channels.size)
    }

    @Test fun providerDecorationsShareOneEspnRowAndKeepAllTenBackups() {
        val channels = listOf(
            feed(4, "US| ESPN 1 HD (S)", "1861102").copy(group = "|US| ✪ SLING SPORTS"),
            feed(2, "US: ESPN HD", "ESPN.us"),
            feed(1, "US| ESPN ᴴᴰ ²⁵ᶠᵖˢ", "ESPN.us"),
            feed(1, "US| ESPN ᴴᴰ ⁶⁰ᶠᵖˢ", "ESPN.us"),
            feed(1, "US| ESPN HD", "ESPN.us"),
            feed(2, "US: ESPN USA HD", "espn.us"),
            feed(2, "AT&T: ESPN ᴿᴬᵂ", "2163095").copy(group = "US| AT&T ᴿᴬᵂ ⁶⁰ᶠᵖˢ"),
            feed(4, "|US| ESPN USA", "espn.us"),
            feed(3, "SP - ESPN 1 HD", "ESPN.us").copy(group = "|NA| USA SPORTS"),
            feed(5, "US: ESPN ᴴᴰ", "ESPN.us"),
        )
        val station = GuideStations.build(channels, options, sources)
        assertEquals(channels.last(), station.rows(channels).channels.single())
        for (channel in channels) assertEquals(channels.toSet(), station.backups(channel.key)?.toSet())
    }

    @Test fun recognizableNamesDoNotOverrideSeparateFeedsOrUnconfirmedProviderTags() {
        val channels = listOf(
            feed(1, "US| ESPN HD", "ESPN.us"),
            feed(2, "SP - ESPN (ACCN) HD", "ESPN.us").copy(group = "|NA| USA SPORTS"),
            feed(4, "US| ESPN 1 HD ALT (S)", "1861103").copy(group = "|US| ✪ SLING SPORTS"),
            feed(4, "US| ESPN 1 HD (S)", "1861102"),
            feed(4, "AT&T: ESPN ᴿᴬᵂ", "2163095"),
            feed(5, "SP - ESPN 1 HD", "ESPN.us"),
            feed(1, "UK| ESPN 1 HD", "ESPN.uk"),
            feed(2, "US| ESPN HD", "ESPN.uk"),
            feed(1, "US| ESPN 2 HD", "ESPN2.us"),
            feed(1, "US| ESPN U", "ESPNU.us"),
            feed(1, "US| ESPN NEWS HD", "ESPNNews.us"),
            feed(1, "US| ESPN DEPORTES HD", "ESPNDeportes.us"),
            feed(1, "US| ESPN+ 001", "ESPN.us"),
            feed(1, "US| ESPN +1", "ESPN.us").copy(key = "separate-time-shift"),
            feed(1, "Event 1", "0"),
            feed(2, "Event 1", "0"),
        ).mapIndexed { index, channel -> channel.copy(key = "test-$index") }
        assertEquals(channels, GuideStations.build(channels, options, sources).rows(channels).channels)
    }

    @Test fun compactNetworkAliasesAgreeAcrossProviders() {
        val channels = listOf(
            feed(1, "SP - ESPN 2 HD", "ESPN2.us").copy(group = "|NA| USA SPORTS"),
            feed(2, "|US| ESPN2 ᴴᴰ ⁵⁰ᶠᵖˢ", "ESPN2.us"),
            feed(1, "US| ESPN U", "ESPNU.us"),
            feed(4, "US| ESPNU", "ESPNU.us"),
            feed(5, "US| ESPNews", "ESPNNews.us"),
            feed(2, "US: ESPN NEWS", "ESPNNews.us"),
        )
        val station = GuideStations.build(channels, options, sources)
        assertEquals(3, station.rows(channels).channels.size)
        for (channel in channels) assertEquals(2, station.backups(channel.key)?.size)
    }

    @Test fun usNetworkAliasesPreserveDistinctRegionalAndUncorroboratedFeeds() {
        val channels = listOf(
            feed(1, "US| FOX NEWS HD", "FoxNews.us"),
            feed(2, "US| FOX NEWS CHANNEL 4K", "FoxNews.us"),
            feed(1, "US| GOLF CHANNEL HD", "GolfChannel.us"),
            feed(2, "US| NBC GOLF CHANNEL"),
            feed(1, "US| FS1"),
            feed(2, "SP - FOX SPORTS 1 USA HD", "US-Fox Sports 1").copy(group = "|NA| USA SPORTS"),
            feed(1, "US| FS2"),
            feed(2, "|US| FOX SPORTS 2 ᴴᴰ US", "197330"),
            feed(1, "US| CBS SPORTS NETWORK HD", "CBSSportsNetwork.us"),
            feed(2, "SP - CBS SPORTS HD", "US-CBS Sports Network USA").copy(group = "|NA| USA SPORTS"),
            feed(3, "US| CBS SPORTS", "1234"),
            feed(4, "UK| FOX SPORTS 1", "FoxSports1.uk"),
            feed(4, "UK| NBC GOLF", "NBCGolf.uk"),
        )
        val station = GuideStations.build(channels, options, sources)
        assertEquals(8, station.rows(channels).channels.size)
        for (channel in channels.take(10)) assertEquals(2, station.backups(channel.key)?.size)
        for (channel in channels.drop(10)) assertNull(station.backups(channel.key))
    }

    @Test fun groupVisibilityAndFavoritesAreAppliedBeforeRanking() {
        val index = GuideStations.build(espn, options, sources)
        val user = LiveUserState(hiddenChannels = setOf(espn.last().key), lockedGroups = setOf(espn[3].groupId),
            favorites = listOf(espn[0].key, espn[2].key))
        fun rows(group: String) = buildUi(espn, user, options.copy(parentalPin = "1234"), group, "", true, stations = index)
        val all = rows(ChannelGroup.ALL)
        assertEquals(espn[2], all.channels.single())
        assertEquals(espn.take(3).reversed(), all.alternatives(espn[2].key))
        assertEquals(listOf(espn[2], espn[0]), rows(ChannelGroup.FAVORITES).alternatives(espn[0].key))
        assertEquals(espn[0], rows(espn[0].groupId).channels.single())
        assertTrue(rows(espn[0].groupId).alternatives(espn[0].key).isEmpty())
        assertTrue(rows(espn[3].groupId).channels.isEmpty())
    }

    @Test fun stationIdentityPreservesRegionsAffiliatesAndTimeShifts() {
        val list = listOf(feed(1, "ESPN [East]"), feed(2, "ESPN (West)"), feed(3, "ESPN+"), feed(4, "ESPN +1"),
            feed(1, "FOX (WNYW)"), feed(2, "FOX (KTTV)"), feed(1, "ABC", "WABC.us"), feed(2, "ABC", "KABC.us"),
            feed(1, "NBC4", "WRC.us"), feed(2, "NBC4", "KNBC.us"), feed(1, "Event 1"), feed(2, "Event 1"),
            feed(1, "US: Movie", "movie.us"), feed(2, "UK: Movie", "movie.uk"), feed(1, "TNT", "TNTEast.us"), feed(2, "TNT", "TNTWest.us"))
        val index = GuideStations.build(list, options, sources)
        assertEquals(list, index.rows(list).channels)
    }

    @Test fun selectionKeepsOriginalM3uXtreamAndStalkerTransports() {
        val m3u = feed(1, "ESPN HD").copy(url = "https://sample.invalid/live.m3u8?variant=a", headers = mapOf("User-Agent" to "fixture"))
        val xtream = feed(2, "ESPN").copy(url = "https://sample.invalid/live/demo/demo/42.ts")
        val stalker = feed(3, "ESPN 4K").copy(url = "", stalkerRef = com.nuvio.stalker.StalkerStreamRef(
            com.nuvio.stalker.StalkerContentKind.LIVE, "42", "ffrt http://sample.invalid/42"))
        val channels = listOf(m3u, xtream, stalker)
        for (candidate in channels) {
            val index = GuideStations.build(channels, options.copy(backupSourceOrder = candidate.sourceId), sources)
            assertSame(candidate, index.rows(channels).channels.single())
            assertEquals(channels.toSet(), index.backups(candidate.key)?.toSet())
        }
    }

    @Test fun explicitQualityOrderAndRenamesKeepTheSameStation() {
        val preferHd = options.copy(backupGroupBy = "QUALITY", backupQualityOrder = "HD,4K,FHD,SD,?")
        val index = GuideStations.build(espn, preferHd, sources)
        val renamed = espn.toMutableList().also { it[0] = it[0].copy(name = "My ESPN") }
        assertEquals("My ESPN", index.rows(renamed).channels.single().name)
    }

    @Test fun healthBreaksTiesUsingTheExistingProbeStatuses() {
        val ranked = espn.reversed()
        fun result(status: SportsProbeStatus) = SportsProbeResult(status)
        val checked = mapOf(ranked.first().key to result(SportsProbeStatus.UNAVAILABLE),
            ranked[2].key to result(SportsProbeStatus.WORKING), ranked[3].key to result(SportsProbeStatus.WORKING))
        assertEquals(ranked[2], selectCheckedFeed(ranked, checked))
        assertEquals(ranked.first(), selectCheckedFeed(ranked, emptyMap()))
        assertEquals(ranked[1], selectCheckedFeed(ranked, mapOf(ranked.first().key to result(SportsProbeStatus.UNAVAILABLE))))
        assertEquals(ranked.first(), selectCheckedFeed(ranked, ranked.associate { it.key to result(SportsProbeStatus.UNAVAILABLE) }))
    }

    @Test fun largeGuideKeepsFiveStreamsPerStationWithoutNetworkWork() {
        val channels = sources.indices.flatMap { source -> (0 until 3200).map { feed(source + 1, "Station $it HD") } }
        val index = GuideStations.build(channels, options, sources)
        val rows = index.rows(channels)
        assertEquals(3200, rows.channels.size)
        assertTrue(rows.channels.all { it.sourceId == sources.last() })
        assertEquals(5, index.backups(rows.channels.last().key)?.size)
    }
}
