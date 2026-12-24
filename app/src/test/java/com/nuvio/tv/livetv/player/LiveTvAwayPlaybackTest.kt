package com.nuvio.tv.livetv.player

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.livetv.data.AddonChannels
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.multiview.LiveTvMediaSourceBuilder
import com.nuvio.vpn.android.VpnPlaybackProtection
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What Live TV does while another app is in front, and when you come back. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveTvAwayPlaybackTest {
    @get:Rule val main = MainDispatcherRule()
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var controller: LiveTvPlaybackController
    private val player = mockk<ExoPlayer>(relaxed = true) {
        every { playbackState } returns Player.STATE_IDLE
        every { trackSelectionParameters } returns TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT
    }
    private val opened = mutableListOf<String>()

    @Before fun createController() {
        mockkStatic(VpnPlaybackProtection::class)
        every { VpnPlaybackProtection.observeSettings(any()) } returns AutoCloseable { }
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } returns 1_000L
        mockkConstructor(LiveTvMediaSourceBuilder::class)
        every { anyConstructed<LiveTvMediaSourceBuilder>().build(any(), any(), any()) } answers {
            opened += firstArg<String>()
            mockk<MediaSource>(relaxed = true)
        }
        val preferences = mockk<SharedPreferences>(relaxed = true)
        val context = mockk<Context>(relaxed = true) {
            every { cacheDir } returns temporary.root
            every { getSharedPreferences(any(), any()) } returns preferences
        }
        every { context.applicationContext } returns context
        controller = LiveTvPlaybackController(context, mockk(relaxed = true))
        set("_player", player)
        set("stallJob", Job())
    }

    @After fun closeController() {
        listOf(controller, field(controller, "timeshift")!!, field(controller, "replayCache")!!)
            .forEach { (field(it, "scope") as CoroutineScope).cancel() }
        unmockkAll()
    }

    @Test fun `the sleep timer's stop still holds after leaving the app`() = away {
        set("currentChannel", channel("https://example.invalid/live.m3u8"))
        set("currentUrl", "https://example.invalid/live.m3u8")
        every { player.playWhenReady } returns true
        controller.onAppBackground()
        advanceTimeBy(5_001)
        runCurrent()

        controller.setSleepTimer(0)
        runCurrent()
        controller.onAppForeground()
        runCurrent()

        assertTrue(opened.isEmpty())
        assertNull(controller.playingChannel)
        assertNull(controller.sleepAtMs.value)
    }

    @Test fun `an add-on link that arrives after leaving the app waits for the return`() = away {
        addon("https://example.invalid/first.m3u8")
        controller.play(channel("addon-ref:one"))
        controller.onAppBackground()
        advanceTimeBy(6_000)
        runCurrent()
        assertTrue(opened.isEmpty())

        controller.onAppForeground()
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf("https://example.invalid/first.m3u8"), opened)
    }

    @Test fun `an add-on channel asks its add-on again after the app was away`() = away {
        addon("https://example.invalid/first.m3u8", "https://example.invalid/second.m3u8")
        controller.play(channel("addon-ref:one"))
        runCurrent()
        controller.onAppBackground()
        advanceTimeBy(5_001)
        runCurrent()

        controller.onAppForeground()
        runCurrent()
        assertEquals(
            listOf("https://example.invalid/first.m3u8", "https://example.invalid/second.m3u8"), opened
        )
    }

    @Test fun `going back to live keeps an add-on channel able to ask for a new link`() = away {
        addon("https://example.invalid/first.m3u8", "https://example.invalid/first.m3u8", "https://example.invalid/second.m3u8")
        controller.play(channel("addon-ref:one"))
        runCurrent()
        @Suppress("UNCHECKED_CAST")
        (field(controller, "_shiftStartedAt") as MutableStateFlow<Long?>).value = 1L

        controller.goLive()
        runCurrent()
        controller.retry()
        runCurrent()

        coVerify(exactly = 2) { AddonChannels.pick(any(), any()) }
        verify(exactly = 1) { AddonChannels.forget(any()) }
    }

    /**
     * Coming back to a channel starts the stall watch, which checks for as long as the player
     * lives: end it with the test, or the test clock never runs out of work.
     */
    private fun away(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            (field(controller, "scope") as CoroutineScope).cancel()
        }
    }

    private fun addon(vararg links: String) {
        mockkObject(AddonChannels)
        coEvery { AddonChannels.pick(any(), any()) } returnsMany links.map { AddonChannels.Link(it, emptyMap()) }
        every { AddonChannels.forget(any()) } just Runs
    }

    private fun channel(url: String) =
        LiveChannel("a", "p", "Playlist", "Channel", null, null, null, "g", "Group", 1, url)

    private fun field(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.get(owner)

    private fun set(name: String, value: Any?) = controller.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.set(controller, value)
}
