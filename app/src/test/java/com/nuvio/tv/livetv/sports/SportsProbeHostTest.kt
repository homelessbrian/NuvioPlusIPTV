package com.nuvio.tv.livetv.sports

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.LiveTvChannelStore
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.data.PlaylistConnectionUsage
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.record.LiveTvRecorder
import com.nuvio.tv.livetv.record.LiveTvRecording
import com.nuvio.tv.livetv.sports.probe.AndroidSportsChannelProbe
import com.nuvio.tv.livetv.sports.probe.SportsProbeHistory
import com.nuvio.tv.livetv.sports.probe.SportsProbeResult
import com.nuvio.tv.livetv.sports.probe.SportsProbeStatus
import com.nuvio.tv.livetv.sports.probe.SPORTS_PROBE_ACCOUNT_BUSY
import com.nuvio.tv.livetv.sports.probe.SPORTS_PROBE_ACCOUNT_UNKNOWN
import com.nuvio.vpn.android.VpnPlaybackProtection
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.ContinuationInterceptor

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class SportsProbeHostTest {
    @Before fun setUp() {
        BackgroundWork.nuvioPlaying.value = false
        BackgroundWork.onDemandPlaying.value = false
        mockkStatic(VpnPlaybackProtection::class)
        every { VpnPlaybackProtection.settingsRevision() } returns 0L
        every { VpnPlaybackProtection.networkRecoveryRevision() } returns 0L
        every { VpnPlaybackProtection.observeSettings(any()) } returns AutoCloseable {}
        every { VpnPlaybackProtection.observeNetworkRecovery(any()) } returns AutoCloseable {}
    }

    @After fun tearDown() {
        BackgroundWork.nuvioPlaying.value = false
        BackgroundWork.onDemandPlaying.value = false
        unmockkStatic(VpnPlaybackProtection::class)
    }

    @Test fun `missing permission snapshots fail closed until the actual data arrives`() = runTest {
        val fixture = Fixture(backgroundScope, publishUser = false)
        fixture.open()
        runCurrent()
        assertEquals(0, fixture.opens)
        assertTrue(fixture.host.results.value.isEmpty())

        fixture.user.emit(LiveUserState())
        runCurrent()

        assertEquals(1, fixture.opens)
        assertEquals(SportsProbeStatus.WORKING, fixture.host.results.value.getValue(fixture.channel.key).status)
    }

    @Test fun `parental and source revocation remove played observations without network requests`() = runTest {
        val fixture = Fixture(backgroundScope)
        fixture.played()
        fixture.open()
        runCurrent()
        assertTrue(fixture.host.results.value.getValue(fixture.channel.key).playbackVerified)
        assertEquals(50f, fixture.host.results.value.getValue(fixture.channel.key).frameRate, 0f)
        fixture.live.value = fixture.live.value.copy(parentalPin = "1234")
        fixture.user.emit(LiveUserState(lockedGroups = setOf(fixture.channel.groupId)))
        runCurrent()
        assertTrue(fixture.host.results.value.isEmpty())
        assertEquals(0, fixture.opens)

        fixture.user.emit(LiveUserState())
        runCurrent()
        assertTrue(fixture.host.results.value.getValue(fixture.channel.key).playbackVerified)
        fixture.sources.value = fixture.sources.value.map { it.copy(enabled = false) }
        runCurrent()
        assertTrue(fixture.host.results.value.isEmpty())
        assertEquals(0, fixture.opens)
    }

    @Test fun `removing an addon suppresses its playing stream health`() = runTest {
        val baseUrl = "https://fixture.invalid/addon/manifest.json"
        val addon = Addon("fixture", "Fixture", version = "1", description = null, logo = null,
            baseUrl = baseUrl, catalogs = emptyList(), types = emptyList(), resources = emptyList())
        val channel = source().copy(key = "addon:${Integer.toHexString(baseUrl.hashCode())}:game:0",
            sourceId = SportsAddonSource.SOURCE_ID, groupId = SportsAddonSource.SOURCE_ID)
        val fixture = Fixture(backgroundScope, channel = channel, installed = listOf(addon))
        fixture.played()
        fixture.open()
        runCurrent()
        assertTrue(fixture.host.results.value.getValue(channel.key).playbackVerified)

        fixture.installed.value = emptyList()
        runCurrent()

        assertTrue(fixture.host.results.value.isEmpty())
        assertEquals(0, fixture.opens)
    }

    @Test fun `movies multiview and recording defer checks while real first-frame evidence is reused`() = runTest {
        val fixture = Fixture(backgroundScope)
        BackgroundWork.nuvioPlaying.value = true
        fixture.open()
        runCurrent()
        assertTrue(fixture.host.blockedByPlayback.value)
        assertEquals(0, fixture.opens)
        BackgroundWork.nuvioPlaying.value = false
        BackgroundWork.onDemandPlaying.value = true
        runCurrent()
        assertEquals(0, fixture.opens)
        val recording = mockk<LiveTvRecording> { every { isRecording } returns true }
        fixture.recordings.value = listOf(recording)
        BackgroundWork.onDemandPlaying.value = false
        runCurrent()
        assertEquals(0, fixture.opens)

        fixture.played(firstFrame = false)
        fixture.recordings.value = emptyList()
        runCurrent()
        assertEquals(SportsProbeStatus.DEFERRED, fixture.host.results.value.getValue(fixture.channel.key).status)
        fixture.state.value = fixture.state.value.copy(hasRenderedVideoFrame = true)
        runCurrent()
        assertTrue(fixture.host.results.value.getValue(fixture.channel.key).playbackVerified)
        assertEquals(0, fixture.opens)
    }

    @Test fun `automatic checks can resume after a live preview renders when a second stream is allowed`() = runTest {
        val other = secondFeed()
        val fixture = Fixture(backgroundScope, otherChannels = listOf(other))
        fixture.played(firstFrame = false)
        fixture.state.value = fixture.state.value.copy(isBuffering = true, isPlaying = false)
        fixture.open()
        runCurrent()
        assertTrue(fixture.host.blockedByPlayback.value)
        assertEquals(0, fixture.opens)

        fixture.settings.value = fixture.settings.value.copy(checkChannelsDuringPlayback = true)
        runCurrent()
        assertTrue(fixture.host.blockedByPlayback.value)
        assertEquals(0, fixture.opens)

        val resume = fixture.host.previewCheckResumption()
        fixture.host.stopAndJoin()
        fixture.played()
        resume()
        runCurrent()

        assertFalse(fixture.host.blockedByPlayback.value)
        assertEquals(listOf(other), fixture.checkedChannels)
        assertTrue(fixture.host.results.value.getValue(fixture.channel.key).playbackVerified)
        assertEquals(SportsProbeStatus.WORKING, fixture.host.results.value.getValue(other.key).status)
    }

    @Test fun `idle-only automatic checks leave the other channel deferred during a live preview`() = runTest {
        val other = secondFeed()
        val fixture = Fixture(backgroundScope, otherChannels = listOf(other))
        fixture.played()
        fixture.open()
        runCurrent()

        assertTrue(fixture.host.blockedByPlayback.value)
        assertEquals(SportsProbeStatus.DEFERRED, fixture.host.results.value.getValue(other.key).status)
        assertEquals(0, fixture.opens)
    }

    @Test fun `recording multiview and on demand defer checks even when a second stream is allowed`() = runTest {
        val other = secondFeed()
        val fixture = Fixture(backgroundScope, otherChannels = listOf(other))
        fixture.settings.value = fixture.settings.value.copy(checkChannelsDuringPlayback = true)
        fixture.played()
        BackgroundWork.nuvioPlaying.value = true
        fixture.open()
        runCurrent()
        assertEquals(0, fixture.opens)

        BackgroundWork.onDemandPlaying.value = true
        BackgroundWork.nuvioPlaying.value = false
        runCurrent()
        assertEquals(0, fixture.opens)

        fixture.recordings.value = listOf(mockk<LiveTvRecording> { every { isRecording } returns true })
        BackgroundWork.onDemandPlaying.value = false
        runCurrent()

        assertTrue(fixture.host.blockedByPlayback.value)
        assertEquals(0, fixture.opens)
    }

    @Test fun `a playing channel with unknown dimensions does not open a duplicate connection`() = runTest {
        val other = secondFeed()
        val fixture = Fixture(backgroundScope, otherChannels = listOf(other))
        fixture.settings.value = fixture.settings.value.copy(checkChannelsDuringPlayback = true)
        fixture.played()
        fixture.state.value = fixture.state.value.copy(videoWidth = 0, videoHeight = 0)
        fixture.open()
        runCurrent()

        assertEquals(listOf(other), fixture.checkedChannels)
        assertEquals(SportsProbeStatus.DEFERRED, fixture.host.results.value.getValue(fixture.channel.key).status)
    }

    @Test fun `the second login on the same panel is checked while duplicates of the full login wait`() = runTest {
        val duplicate = secondFeed().copy(sourceId = "duplicate-login")
        val spare = secondFeed().copy(key = "spare-feed", sourceId = "spare-login")
        val fixture = Fixture(backgroundScope, otherChannels = listOf(duplicate, spare))
        fixture.sources.value += listOf(
            PlaylistSource("duplicate-login", "Duplicate", "https://fixture.invalid/get.php?username=primary&password=secret"),
            login("spare-login", "spare"),
        )
        // The provider has not registered the open preview yet.
        fixture.connectionUsage = { usage(active = 0, limit = 1) }
        fixture.settings.value = fixture.settings.value.copy(checkChannelsDuringPlayback = true)
        fixture.played()
        fixture.open()
        runCurrent()

        assertTrue(fixture.host.results.value.getValue(fixture.channel.key).playbackVerified)
        assertEquals(SPORTS_PROBE_ACCOUNT_BUSY, fixture.host.results.value.getValue(duplicate.key).detail)
        assertEquals(listOf(spare), fixture.checkedChannels)

        fixture.state.value = LivePlaybackState()
        runCurrent()
        assertTrue(duplicate in fixture.checkedChannels)
    }

    @Test fun `a full spare login is checked after the provider reports a free connection`() = runTest {
        val spare = secondFeed().copy(sourceId = "spare-login")
        val fixture = Fixture(backgroundScope, otherChannels = listOf(spare))
        fixture.sources.value += login("spare-login", "spare")
        var remoteActive = 1
        fixture.connectionUsage = { usage(active = remoteActive, limit = 1) }
        fixture.settings.value = fixture.settings.value.copy(checkChannelsDuringPlayback = true)
        fixture.played()
        fixture.open()
        runCurrent()
        assertEquals(SPORTS_PROBE_ACCOUNT_BUSY, fixture.host.results.value.getValue(spare.key).detail)
        assertEquals(0, fixture.opens)

        remoteActive = 0
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(listOf(spare), fixture.checkedChannels)
    }

    @Test fun `recheck refreshes a busy preview account without opening a stream while full`() = runTest {
        val other = secondFeed()
        val fixture = Fixture(backgroundScope, otherChannels = listOf(other))
        var active = 2
        var reads = 0
        fixture.connectionUsage = { reads++; usage(active, limit = 2) }
        fixture.settings.value = fixture.settings.value.copy(checkChannelsDuringPlayback = true)
        fixture.played()
        fixture.open()
        runCurrent()
        assertEquals(SPORTS_PROBE_ACCOUNT_BUSY, fixture.host.results.value.getValue(other.key).detail)
        val initiallyRead = reads

        assertTrue(fixture.host.recheck("game"))
        runCurrent()
        assertEquals(initiallyRead, reads)
        assertEquals(0, fixture.opens)
        assertTrue(fixture.host.results.value.getValue(fixture.channel.key).playbackVerified)

        active = 1
        advanceTimeBy(2_001)
        assertTrue(fixture.host.recheck("game"))
        runCurrent()
        assertEquals(initiallyRead + 1, reads)
        assertEquals(listOf(other), fixture.checkedChannels)
        assertEquals(SportsProbeStatus.WORKING, fixture.host.results.value.getValue(other.key).status)
    }

    @Test fun `off skips automatic checks and recheck works without preview or account lookup`() = runTest {
        val other = secondFeed()
        val fixture = Fixture(backgroundScope, otherChannels = listOf(other))
        var reads = 0
        fixture.settings.value = fixture.settings.value.copy(autoCheckChannels = false)
        fixture.connectionUsage = { reads++; null }
        fixture.open()
        runCurrent()
        assertTrue(fixture.host.results.value.isEmpty())
        assertEquals(0, fixture.opens)
        assertTrue(fixture.host.recheck("game"))
        runCurrent()
        assertEquals(listOf(fixture.channel, other), fixture.checkedChannels)
        assertEquals(0, reads)
    }

    @Test fun `missing capacity stays unverified and can recover on recheck`() = runTest {
        val other = secondFeed()
        val fixture = Fixture(backgroundScope, otherChannels = listOf(other))
        fixture.connectionUsage = { null }
        fixture.settings.value = fixture.settings.value.copy(checkChannelsDuringPlayback = true)
        fixture.played()
        fixture.open()
        runCurrent()
        assertEquals(SPORTS_PROBE_ACCOUNT_UNKNOWN, fixture.host.results.value.getValue(other.key).detail)
        assertEquals(0, fixture.opens)

        fixture.connectionUsage = { usage(active = 1, limit = 2) }
        advanceTimeBy(2_001)
        assertTrue(fixture.host.recheck("game"))
        runCurrent()
        assertEquals(listOf(other), fixture.checkedChannels)
    }

    @Test fun `account expiry waits for a running probe and preserves its result`() = runTest {
        val other = secondFeed()
        val next = other.copy(key = "next-feed")
        val fixture = Fixture(backgroundScope, otherChannels = listOf(other, next))
        val finished = CompletableDeferred<Unit>()
        var reads = 0
        fixture.connectionUsage = { reads++; usage(active = 1, limit = 2) }
        fixture.waitForProbe = { if (it == other) finished.await() }
        fixture.settings.value = fixture.settings.value.copy(checkChannelsDuringPlayback = true)
        fixture.played()
        fixture.open()
        runCurrent()
        assertEquals(SportsProbeStatus.CHECKING, fixture.host.results.value.getValue(other.key).status)

        advanceTimeBy(45_001)
        runCurrent()
        assertEquals(1, reads)
        assertEquals(listOf(other), fixture.checkedChannels)
        assertEquals(SportsProbeStatus.CHECKING, fixture.host.results.value.getValue(other.key).status)

        finished.complete(Unit)
        runCurrent()
        assertEquals(2, reads)
        assertEquals(listOf(other, next), fixture.checkedChannels)
        assertEquals(SportsProbeStatus.WORKING, fixture.host.results.value.getValue(other.key).status)
        assertEquals(SportsProbeStatus.WORKING, fixture.host.results.value.getValue(next.key).status)
    }

    @Test fun `profile changes revoke an already captured playback guard and cached health`() = runTest {
        val fixture = Fixture(backgroundScope)
        fixture.open()
        runCurrent()
        val guard = fixture.host.playbackGuard(fixture.channel)
        assertTrue(guard())
        fixture.profile.value = 2
        runCurrent()
        assertFalse(guard())
        assertTrue(fixture.host.results.value.isEmpty())
    }

    @Test fun `closing and reopening the same game reuses fresh source health`() = runTest {
        val fixture = Fixture(backgroundScope)
        fixture.open()
        runCurrent()
        assertEquals(1, fixture.opens)

        fixture.host.close("game")
        fixture.open()
        runCurrent()

        assertEquals(1, fixture.opens)
        assertEquals(SportsProbeStatus.WORKING, fixture.host.results.value.getValue(fixture.channel.key).status)
    }

    @Test fun `new host reuses shared resolution and FPS once permissions and source index are ready`() = runTest {
        val history = SportsProbeHistory()
        val previousScope = CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext[Job]))
        val previous = Fixture(previousScope, history = history)
        previous.open()
        runCurrent()
        assertEquals(1, previous.opens)
        previousScope.cancel()

        val reopened = Fixture(backgroundScope, publishUser = false, history = history)
        reopened.open()
        runCurrent()
        assertTrue(reopened.host.results.value.isEmpty())
        assertEquals(0, reopened.opens)

        reopened.user.emit(LiveUserState())
        runCurrent()

        val saved = reopened.host.results.value.getValue(reopened.channel.key)
        assertEquals(SportsProbeStatus.WORKING, saved.status)
        assertEquals(1920, saved.width)
        assertEquals(1080, saved.height)
        assertEquals(59.94f, saved.frameRate, 0f)
        assertEquals(0, reopened.opens)
    }

    @Test fun `metadata and match order changes preserve checked feeds`() = runTest {
        val other = secondFeed()
        val fixture = Fixture(backgroundScope, otherChannels = listOf(other))
        fixture.open()
        runCurrent()
        assertEquals(2, fixture.opens)

        val renamed = fixture.channel.copy(name = "Updated display name", number = 7)
        fixture.channelList.value = listOf(renamed, other)
        fixture.matches.value = mapOf("game" to listOf(match(other), match(renamed)))
        fixture.host.open("game", listOf(other, renamed), automatic = true)
        runCurrent()

        assertEquals(2, fixture.opens)
        assertEquals(59.94f, fixture.host.results.value.getValue(renamed.key).frameRate, 0f)
    }

    @Test fun `catch-up playback does not seed the live channel check history`() = runTest {
        val fixture = Fixture(backgroundScope)
        fixture.played()
        fixture.state.value = fixture.state.value.copy(catchupTitle = "An earlier programme")
        fixture.open()
        runCurrent()

        assertEquals(SportsProbeStatus.DEFERRED, fixture.host.results.value.getValue(fixture.channel.key).status)
        assertEquals(0, fixture.opens)

        fixture.state.value = LivePlaybackState()
        runCurrent()

        val result = fixture.host.results.value.getValue(fixture.channel.key)
        assertEquals(1, fixture.opens)
        assertFalse(result.playbackVerified)
        assertEquals(59.94f, result.frameRate, 0f)
    }

    @Test fun `passive page shows the exact failed feed despite stale playback evidence`() = runTest {
        val history = SportsProbeHistory()
        val fixture = Fixture(backgroundScope, otherChannels = listOf(secondFeed()), history = history)
        fixture.settings.value = fixture.settings.value.copy(autoCheckChannels = false)
        fixture.played()
        // A reconnect error can leave the preceding first-frame and isPlaying flags in the state.
        fixture.state.value = fixture.state.value.copy(error = "Stream stopped")
        fixture.open()
        runCurrent()
        assertTrue(fixture.host.results.value.isEmpty())

        history.recordBackup(fixture.profile.value, fixture.channel)
        runCurrent()

        assertEquals(setOf(fixture.channel.key), fixture.host.results.value.keys)
        val failure = fixture.host.results.value.getValue(fixture.channel.key)
        assertEquals(SportsProbeStatus.UNAVAILABLE, failure.status)
        assertTrue(failure.failedOver)
        assertFalse(failure.playbackVerified)
        assertEquals(0, fixture.opens)
    }

    @Test fun `rendered Stalker playback with resolved headers restores the same failed feed`() = runTest {
        val history = SportsProbeHistory()
        val channel = source().copy(stalkerRef = com.nuvio.stalker.StalkerStreamRef(
            com.nuvio.stalker.StalkerContentKind.LIVE, "provider", "fixture-command", sourceIdentity = "source"))
        val fixture = Fixture(backgroundScope, channel, history = history)
        fixture.settings.value = fixture.settings.value.copy(autoCheckChannels = false)
        history.recordBackup(fixture.profile.value, channel)
        fixture.open()
        runCurrent()
        assertTrue(fixture.host.results.value.getValue(channel.key).failedOver)

        fixture.played(playingSource = channel.copy(headers = mapOf("Authorization" to "fixture-session")))
        runCurrent()

        val recovered = fixture.host.results.value.getValue(channel.key)
        assertEquals(SportsProbeStatus.WORKING, recovered.status)
        assertFalse(recovered.failedOver)
        assertEquals(0, fixture.opens)
    }

    @Test fun `a fresh playback target outside the game probe index is allowed until that source changes`() = runTest {
        val fixture = Fixture(backgroundScope)
        val target = source().copy(key = "other-game", url = "https://fixture.invalid/other-game.ts")
        fixture.channelList.value = listOf(fixture.channel, target)
        fixture.open()
        runCurrent()
        val guard = fixture.host.playbackGuard(target)
        assertTrue(guard())

        fixture.channelList.value = listOf(fixture.channel, target.copy(url = "https://fixture.invalid/replaced.ts"))

        assertFalse(guard())
        runCurrent()
        assertFalse(guard())
    }

    @Test fun `finished-game replay guards retain current published videos but reject removed ones`() = runTest {
        val replay = source().copy(key = "video:fixture", sourceId = SportsVideos.SOURCE_ID,
            groupId = SportsVideos.SOURCE_ID)
        val fixture = Fixture(backgroundScope)
        fixture.known.value = fixture.known.value.map { it.copy(state = GameState.POST) }
        fixture.videos.value = mapOf("game" to listOf(match(replay)))
        fixture.open()
        runCurrent()
        val guard = fixture.host.playbackGuard(replay, replay = true)
        assertTrue(guard())

        fixture.videos.value = emptyMap()
        runCurrent()

        assertFalse(guard())
        assertEquals(0, fixture.opens)
    }

    @Test fun `game highlights require that same visible game while standalone clips remain available`() = runTest {
        val clip = SportsVideos.match(SportsVideos.Video("fixture", "Game", SportsVideos.Kind.HIGHLIGHTS,
            "Fixture", 90, "https://fixture.invalid/clip.mp4"))
        val f = Fixture(backgroundScope)
        val game = f.known.value.single().copy(state = GameState.POST)
        f.known.value = listOf(game, game.copy(id = "other", leagueId = "other-league"))
        f.settings.value = f.settings.value.copy(showHighlights = true)
        f.videos.value = mapOf("game" to listOf(clip), "other" to listOf(clip))
        f.open()
        runCurrent()
        val allowed = f.host.playbackGuard(clip.channel, replay = true, replayGameId = "game")
        assertTrue(allowed())
        f.settings.value = f.settings.value.copy(hiddenLeagues = setOf(game.leagueId))
        assertFalse(allowed())
        f.settings.value = f.settings.value.copy(hiddenLeagues = emptySet())
        f.videos.value = mapOf("other" to listOf(clip))
        assertFalse(allowed())
        val standalone = f.host.playbackGuard(clip.channel, replay = true, replayGameId = null)
        assertTrue(standalone())
        f.profile.value = 2
        assertFalse(standalone())
    }

    @Test fun `guide reuses channel checks only for multiple available feeds`() = runTest {
        val other = secondFeed()
        val f = Fixture(backgroundScope, guide = true, otherChannels = listOf(other))
        f.live.value = f.live.value.copy(groupDuplicateChannels = true)
        f.known.value = emptyList()
        f.settings.value = f.settings.value.copy(autoCheckChannels = false)
        runCurrent()
        f.host.open(f.channel.key, listOf(f.channel, other), true)
        runCurrent()
        assertEquals(0, f.opens)

        f.user.emit(LiveUserState(hiddenChannels = setOf(other.key)))
        f.settings.value = f.settings.value.copy(autoCheckChannels = true)
        runCurrent()
        assertEquals(0, f.opens)
        f.user.emit(LiveUserState())
        runCurrent()
        assertEquals(listOf(f.channel, other), f.checkedChannels.distinct())
        f.host.close(f.channel.key)
        val count = f.opens
        f.host.open(other.key, listOf(other), true)
        runCurrent()
        assertEquals(count, f.opens)
    }

    private class Fixture(
        scope: CoroutineScope,
        val channel: LiveChannel = source(),
        publishUser: Boolean = true,
        guide: Boolean = false,
        installed: List<Addon> = emptyList(),
        otherChannels: List<LiveChannel> = emptyList(),
        history: SportsProbeHistory = SportsProbeHistory(),
    ) {
        val user = MutableSharedFlow<LiveUserState>(replay = 1)
        val live = MutableStateFlow(LiveTvSettings())
        val sources = MutableStateFlow(listOf(login("provider", "primary")))
        val installed = MutableStateFlow(installed)
        val profile = MutableStateFlow(1)
        private val candidates = listOf(channel) + otherChannels
        val channelList = MutableStateFlow(candidates)
        val state = MutableStateFlow(LivePlaybackState())
        val recordings = MutableStateFlow<List<LiveTvRecording>>(emptyList())
        val settings = MutableStateFlow(SportsSettings(autoCheckChannels = true))
        val known = MutableStateFlow(listOf(SportsEvent("game", "league", 1_800_000_000_000L,
            true, GameState.LIVE, "Game", null, null, null, null)))
        val matches = MutableStateFlow(mapOf("game" to candidates.map(::match)))
        val videos = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
        val checkedChannels = mutableListOf<LiveChannel>()
        val opens: Int get() = checkedChannels.size
        var connectionUsage: (PlaylistSource) -> PlaylistConnectionUsage? = { usage(active = 1, limit = 2) }
        var waitForProbe: suspend (LiveChannel) -> Unit = {}
        private var playing: LiveChannel? = null
        val host: SportsProbeHost

        init {
            if (publishUser) user.tryEmit(LiveUserState())
            val context = mockk<Context> { every { getSystemService(ConnectivityManager::class.java) } returns null }
            val engine = mockk<AndroidSportsChannelProbe> {
                coEvery { check(any()) } coAnswers {
                    checkedChannels.add(firstArg())
                    waitForProbe(firstArg())
                    SportsProbeResult(SportsProbeStatus.WORKING, 1920, 1080, frameRate = 59.94f)
                }
            }
            val playback = mockk<LiveTvPlaybackController> {
                every { state } returns this@Fixture.state
                every { sportsProbeChannel } answers { playing }
                every { measuredFps } returns 50f
            }
            val recorder = mockk<LiveTvRecorder> { every { recordings } returns this@Fixture.recordings }
            val preferences = mockk<LiveTvPreferences> {
                every { userState } returns user
                every { settings } returns live
                every { playlists } returns sources
            }
            val channelStore = mockk<LiveTvChannelStore> {
                every { allDisplayChannels } returns this@Fixture.channelList
            }
            val addons = mockk<AddonRepository> { every { getInstalledAddons() } returns this@Fixture.installed }
            val profiles = mockk<ProfileManager> {
                every { activeProfileId } returns profile
                every { activeProfileReady } returns MutableStateFlow(true)
            }
            val repository = mockk<SportsRepository> {
                every { settings } returns this@Fixture.settings
                every { known } returns this@Fixture.known
                every { matches } returns this@Fixture.matches
                every { vodMatches } returns MutableStateFlow(emptyMap())
                every { videoMatches } returns videos
            }
            val liveRepository = mockk<LiveTvRepository> {
                coEvery { readPlaylistConnectionUsage(any()) } answers { connectionUsage(firstArg()) }
            }
            val unbound = SportsProbeHost(context, engine, playback, recorder, preferences, channelStore, addons,
                profiles, repository, history, liveRepository)
            host = if (guide) unbound.bindGuide(scope) { key -> channelList.value.find { it.key == key } }
                else unbound.bind(scope, indexDispatcher = scope.coroutineContext[ContinuationInterceptor] as CoroutineDispatcher)
        }

        fun open() = host.open("game", candidates, automatic = settings.value.autoCheckChannels)
        fun played(firstFrame: Boolean = true, playingSource: LiveChannel? = channel) {
            playing = playingSource
            state.value = LivePlaybackState(channelKey = channel.key, isPlaying = true, videoWidth = 1920,
                videoHeight = 1080, hasRenderedVideoFrame = firstFrame)
        }
    }

    private companion object {
        fun login(id: String, username: String) = PlaylistSource(id, "Fixture", "",
            xtreamServer = "https://fixture.invalid", xtreamUsername = username, xtreamPassword = "secret")
        fun usage(active: Int, limit: Int) = PlaylistConnectionUsage(active, limit, System.currentTimeMillis())
        fun source() = LiveChannel("fixture", "provider", "Provider", "Fixture", null, null, null,
            "probe-locked-group", "Sports", 1, "https://fixture.invalid/stream.ts")
        fun secondFeed() = source().copy(key = "other-feed", url = "https://fixture.invalid/other-feed.ts")
        fun match(channel: LiveChannel) = ChannelMatch(channel, 100, MatchReason.Legacy("Fixture"), null, null, false)
    }
}
