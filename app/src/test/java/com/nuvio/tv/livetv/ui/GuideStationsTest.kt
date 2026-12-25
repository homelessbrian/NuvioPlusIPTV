package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.PlaybackMemory
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.player.BackupIndex
import com.nuvio.tv.livetv.sports.probe.SportsProbeResult
import com.nuvio.tv.livetv.sports.probe.SportsProbeStatus
import com.nuvio.tv.livetv.sports.probe.selectCheckedFeed
import com.nuvio.tv.livetv.startup.LiveTvPreload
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

    @Test fun filteredRowsAllocateAlternativesOnlyForPresentSiblingsAndKeepTheBestAtTheFirstPosition() {
        val other = feed(2, "Other Channel")
        val index = GuideStations.build(espn + other, options, sources)
        val single = index.rows(listOf(espn[1], other))
        assertEquals(espn[1].key, single.representative[index.station(espn[1].key)])
        assertTrue(single.alternatives.isEmpty())

        val group = index.rows(listOf(espn[0], other, espn[3], espn[2]))
        assertEquals(listOf(espn[3], other), group.channels)
        assertEquals(listOf(espn[3], espn[2], espn[0]), group.alternatives[index.station(espn[0].key)])
        assertEquals(espn.reversed(), index.backups(espn[0].key))
    }

    @Test fun aTypedNumberOfAFoldedCopyGoesToTheRowItIsFoldedInto() {
        val other = feed(2, "Other Channel").copy(groupId = "p2/news", group = "News")
        val list = espn + other
        val stations = GuideStations.build(list, options, sources)
        val ui = buildUi(list, LiveUserState(), options, ChannelGroup.ALL, "", true, stations = stations)
        val folded = espn[0]
        assertTrue(ui.channels.none { it.key == folded.key })
        assertTrue(ui.channels.any { it.key == ui.rowKey(folded.key) })
        // Already on screen under another name: no other group is opened for it.
        assertNull(ui.groupToReach(folded))
        val news = buildUi(list, LiveUserState(), options, "p2/news", "", true, stations = stations)
        assertEquals("p2/news", news.selectedGroupId)
        assertNull(news.groupToReach(other))
        assertEquals(ChannelGroup.ALL, news.groupToReach(folded))
    }

    @get:org.junit.Rule val temp = org.junit.rules.TemporaryFolder()

    @Test fun optionalPreparationCannotPublishPartialResultsOrRepeatWork() {
        val catalog = espn + (1..1000).map { feed(1, "Local station $it") }
        val file = GuideStationCache.fileIn(temp.root)
        GuideStations.prime(espn, file) { error("small list") }
        var checks = 0
        GuideStations.prime(catalog, file) { ++checks < 3 }
        assertEquals(3, checks)
        assertFalse(file.exists())
        GuideStations.prime(catalog, file) { true }
        GuideStations.prime(catalog, file) { error("already prepared") }
        assertEquals(espn, GuideStationCache.groups(file, catalog) { error("no saved groups") }.single())
    }

    @Test fun startingPlaybackInterruptsHomePreparation() {
        val file = GuideStationCache.fileIn(temp.root)
        val catalog = espn + (1..1000).map { feed(1, "Local station $it") }
        val previous = PlaybackMemory.destination.value
        val resumed = BackgroundWork.appResumed.value
        val playing = BackgroundWork.nuvioPlaying.value
        val onDemand = BackgroundWork.onDemandPlaying.value
        try {
            PlaybackMemory.destination.value = PlaybackMemory.Destination.HOME
            BackgroundWork.appResumed.value = true
            BackgroundWork.updatePlaybackRoute("home")
            var checks = 0
            GuideStations.prime(catalog, file) {
                if (++checks == 3) BackgroundWork.updatePlaybackRoute("player/movie")
                LiveTvPreload.canPrepareGuideStations()
            }
            assertEquals(3, checks)
            assertFalse(file.exists())
        } finally {
            PlaybackMemory.destination.value = previous
            BackgroundWork.appResumed.value = resumed
            BackgroundWork.nuvioPlaying.value = playing
            BackgroundWork.onDemandPlaying.value = onDemand
        }
    }

    @Test fun cachedMembershipUsesCurrentFeedsAndRanking() {
        val file = temp.newFile()
        val catalog = espn + (1..1000).map { feed(1, "Local station $it") }
        val original = GuideStations.build(catalog, options, sources, file)
        assertTrue(file.length() in 48..(6L * catalog.size + 48L))
        val newFeeds = catalog.map { it.copy(url = it.url + "?new") }
        val ranked = options.copy(backupSourceOrder = sources.joinToString("\n"))
        val fresh = GuideStations.build(newFeeds, ranked, sources)
        val cached = GuideStations.build(newFeeds, ranked, sources, file)
        assertEquals(fresh.rows(newFeeds).channels, cached.rows(newFeeds).channels)
        assertEquals(fresh.backups(espn.first().key), cached.backups(espn.first().key))
        assertNotEquals(original.backups(espn.first().key), cached.backups(espn.first().key))
    }

    @Test fun onlyTheExactOrderedIdentityInputsCanReuseMembership() {
        val file = temp.newFile()
        val list = espn.take(2)
        fun fill(rows: List<LiveChannel>) = GuideStationCache.groups(file, rows) { listOf(it.toMutableList()) }
        fill(list)
        val changedStreams = list.map { it.copy(url = "new stream") }
        assertSame(changedStreams.first(), GuideStationCache.groups(file, changedStreams) { error("cache miss") }.single().first())
        for (changed in listOf(list.reversed(), listOf(list[0].copy(name = "Other"), list[1]),
            listOf(list[0].copy(group = "Other"), list[1]), listOf(list[0].copy(tvgId = "Other"), list[1]),
            listOf(list[0].copy(key = "Other"), list[1]))) {
            fill(list)
            var rebuilt = false
            GuideStationCache.groups(file, changed) { rebuilt = true; emptyList() }
            assertTrue(rebuilt)
        }
        fill(list)
        val bytes = file.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertTrue(GuideStationCache.groups(file, list) { emptyList() }.isEmpty())
    }

    @Test fun cacheMissOrLostStorageCannotBlockAGroupedGuide() {
        val feeds = espn + (1..1000).map { feed(1, "Local station $it") }
        val expected = GuideStations.build(feeds, options, sources).rows(feeds)
        val file = temp.newFile()
        for (target in listOf(file, java.io.File(file, "unwritable"))) {
            val rows = GuideStations.build(feeds, options, sources, target).rows(feeds)
            assertEquals(expected.channels, rows.channels)
            assertEquals(expected.alternatives, rows.alternatives)
        }
        file.writeBytes(file.readBytes().copyOf(50))
        assertEquals(expected.channels, GuideStations.build(feeds, options, sources, file).rows(feeds).channels)
    }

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

    @Test fun customGroupCopyCanLookUpTheOriginalStationsBackups() {
        val index = GuideStations.build(espn, options, sources)
        val favoriteCopy = ChannelPlacement.keyFor(espn.first().key, "custom:pittsburgh")
        assertEquals(index.backups(espn.first().key), index.backups(favoriteCopy))
    }

    @Test fun copiesOfTheSameStationShareOneRow() {
        val index = GuideStations.build(espn, options, sources)
        val copies = espn.map { it.copy(key = ChannelPlacement.keyFor(it.key, "custom:pittsburgh")) }
        val rows = index.rows(copies)
        assertEquals(listOf(copies.last()), rows.channels)
        assertEquals(copies.reversed(), rows.alternatives[index.station(espn.first().key)])
        assertEquals(1, copies.map { index.station(it.key) }.distinct().size)
    }

    @Test fun sameAffiliateMatchesAcrossCityNumberAndProviderLabelFormats() {
        val pittsburgh = listOf(
            feed(1, "US| NBC 11 PITTSBURGH PA (WPXI)", "WPXI.us").copy(group = "US| NBC NETWORK"),
            feed(2, "US: NBC (WPXI) PITTSBURGH, PA (D) RAW", "1820387").copy(group = "US| NBC HD/RAW"),
            feed(3, "US: PITTSBURGH, PA WPXI NBC 11 (A) RAW", "1820328").copy(group = "US| NBC HD/RAW"),
            feed(4, "|US| NBC 11 (WPXI) Pittsburgh HD", "76569").copy(group = "|US| * LOCAL - NBC"),
        )
        val otherFeeds = listOf(
            feed(2, "US: NBC (KNBC) LOS ANGELES (A) RAW", "KNBC.us").copy(group = "US| NBC HD/RAW"),
            feed(2, "US: NBC (WPXI) PITTSBURGH HD", "nbc30wvit.us").copy(group = "US| NBC HD/RAW"),
            feed(2, "US: NBC 11.2 PITTSBURGH (WPXI) HD", "WPXI-DT2.us").copy(group = "US| NBC HD/RAW"),
            feed(2, "US: NBC (WPXI) PITTSBURGH WEST HD", "WPXI.us").copy(group = "US| NBC HD/RAW"),
            feed(2, "US: NBC (WPXI) PITTSBURGH WEATHER HD", "WPXI.us").copy(group = "US| NBC HD/RAW"),
        )
        val index = GuideStations.build(pittsburgh + otherFeeds, options, sources)
        assertEquals(pittsburgh.toSet(), index.backups(pittsburgh.first().key)?.toSet())
        otherFeeds.forEach { assertNull(it.name, index.backups(it.key)) }
    }

    @Test fun namedNhlTeamFeedsAreMatchedWithinUsLeaguePackages() {
        val trex = feed(1, "NHL TEAM| PITTSBURGH PENGUINS", "836383").copy(group = "US| NHL PACKAGE")
        val dino = feed(2, "NHL PITTSBURGH PENGUINS", "1234").copy(group = "|NA| USA NHL")
        val other = feed(3, "NHL TEAM| PITTSBURGH PENGUINS", "5555").copy(group = "Other")
        val index = GuideStations.build(listOf(trex, dino, other), options, sources)
        assertEquals(setOf(trex, dino), index.backups(trex.key)?.toSet())
        assertNull(index.backups(other.key))
    }

    @Test fun primeAndRegionalSportsAliasesKeepAlternateFeedsSeparate() {
        val main = listOf(
            feed(1, "US| SPORTSNET PITTSBURGH HD", "ATTSportsNetPittsburgh.us"),
            feed(2, "US: AT&T SPORTSNET PITTSBURGH HD", "ATTSportsNetPittsburgh.us"),
            feed(3, "|US| AT&T SPORTSNET [PITTSBURGH]", "277499"),
        )
        val prime = feed(3, "US-P| FS1 HD", "1847702").copy(group = "|US| * PRIME SPORTS")
        val regular = feed(1, "US| FOX SPORTS 1 HD", "FoxSports1.us")
        val separate = listOf(
            feed(3, "|US| SPORTSNET PITTSBURGH ALTERNATE", "1932409"),
            feed(3, "|US| AT&T SPORTSNET [SOUTHWEST]", "42"),
            feed(3, "US-P| FOX SPORTS 1 HD", "43"),
        )
        val index = GuideStations.build(main + prime + regular + separate, options, sources)
        assertEquals(main.toSet(), index.backups(main.first().key)?.toSet())
        assertEquals(setOf(prime, regular), index.backups(prime.key)?.toSet())
        separate.forEach { assertNull(it.name, index.backups(it.key)) }
    }

    @Test fun collidingBucketsPreserveBackupOrderWithoutUnrelatedFeeds() {
        // All three normalized names map to the same bucket with a three-feed index.
        val rows = listOf(feed(1, "AA"), feed(2, "AD"), feed(3, "AA HD"))
        val index = BackupIndex(rows)
        for (i in rows.indices.reversed()) index.add(i, ::backupName)
        assertEquals(listOf(rows[0], rows[2]), index.find("aa"))
        assertEquals(listOf(rows[1]), index.find("ad"))
        assertTrue(index.find("ag").isEmpty())
    }

    @Test fun aFinishedFileReadMustNotRemoveTheOpeningRowsWhileTheCatalogIsBeingSorted() {
        assertFalse(retireGuideSnapshot(fromCatalog = false, hasSources = true, loadedOnce = true, hasCatalog = true, currentGroup = true))
        assertFalse(retireGuideSnapshot(false, true, false, false, true))
        // Filtered to nothing, a real empty lineup, and removed sources must all replace the snapshot.
        assertTrue(retireGuideSnapshot(true, true, false, true, true))
        assertTrue(retireGuideSnapshot(false, true, true, false, false))
        assertTrue(retireGuideSnapshot(false, false, false, false, false))
    }

    @Test
    fun restoringThePlayingGroupDoesNotRetireRowsBuiltForAnEarlierSelection() {
        assertFalse(retireGuideSnapshot(true, true, false, true, currentGroup = false))
        assertTrue(retireGuideSnapshot(true, true, false, true, currentGroup = true))
    }

    @Test fun lateSiblingsKeepTheirRegionAndTimeFeedAndOriginalRowPosition() {
        val first = feed(1, "Metro Channel", "metro.east.ca")
        val other = feed(2, "Metro Channel", "metro.west.ca")
        val abroad = feed(3, "Metro Channel", "metro.east.gb")
        val backup = feed(4, "Metro Channel 60 fps", "metro.east.ca")
        val singles = (1..200).map { feed(5, "Metro Channel $it") }
        val list = listOf(first, other, abroad) + singles + backup
        val index = GuideStations.build(list, options, sources)
        assertEquals(listOf(backup, other, abroad) + singles, index.rows(list).channels)
        assertEquals(listOf(backup, first), index.backups(first.key))
        assertNull(index.backups(other.key))
    }

    @Test fun groupCountsRespectRepeatedKeysAndDifferentAirings() {
        val east = feed(1, "Metro", "metro.east.us")
        val west = feed(2, "Metro HD", "metro.west.us")
        val repeated = listOf(east, east, west)
        val index = GuideStations.build(repeated, options, sources)
        val state = buildUi(repeated, LiveUserState(), options, ChannelGroup.ALL, "", true, stations = index)
        assertEquals(2, state.groups.single { it.id == ChannelGroup.ALL }.count)
        assertEquals(1, state.groups.single { it.id == east.groupId }.count)
        assertEquals(1, state.groups.single { it.id == west.groupId }.count)
    }

    @Test fun compactBackupIndexNormalizesProviderTagsAndPlainMixedCaseIdentically() {
        val names = listOf("Metro Channel 1", "METRO channel 1", "Metro Channel 1 FHD", "News 60 FPS",
            "France 24", "Japan 1080P", "HBO East", "HBO WEST", "Ciné", "4K", "A", "MiXeD123")
        val feeds = names.mapIndexed { i, name -> feed(i + 1, name) }
        val index = BackupIndex(feeds)
        val normalize = backupNameNormalizer()
        for (i in feeds.indices.reversed()) index.add(i, normalize)
        for (name in names) {
            val key = backupName(name)
            assertEquals(name, feeds.filter { key.length >= 2 && backupName(it.name) == key }, index.find(key))
        }
    }
}
