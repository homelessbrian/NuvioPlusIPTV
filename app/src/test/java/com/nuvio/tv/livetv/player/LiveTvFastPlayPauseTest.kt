package com.nuvio.tv.livetv.player

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.vpn.android.VpnPlaybackProtection
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Separate Play and Pause buttons on Rewind anytime use the live feed's own pause. */
class LiveTvFastPlayPauseTest {
    @get:Rule val main = MainDispatcherRule()
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var controller: LiveTvPlaybackController
    private val player = mockk<ExoPlayer>(relaxed = true)

    @Before fun createController() {
        mockkStatic(VpnPlaybackProtection::class)
        every { VpnPlaybackProtection.observeSettings(any()) } returns AutoCloseable { }
        val context = mockk<Context>(relaxed = true) { every { cacheDir } returns temporary.root }
        controller = LiveTvPlaybackController(context, mockk(relaxed = true))
        set("_player", player)
    }

    @After fun closeController() {
        listOf(controller, field(controller, "replayCache"))
            .forEach { (field(it!!, "scope") as CoroutineScope).cancel() }
        unmockkStatic(VpnPlaybackProtection::class)
    }

    @Test fun `pause then play keeps the live feed and the paused spot`() {
        var wantsPlay = true
        every { player.playWhenReady } answers { wantsPlay }
        every { player.pause() } answers { wantsPlay = false }
        every { player.play() } answers { wantsPlay = true }
        every { player.currentPosition } returns 42_000L
        every { player.playerError } returns null
        val timeshift = mockk<LiveTvTimeshift>(relaxed = true) { every { liveReaderViable } returns true }
        // The real one's scope is cancelled here, as closeController only sees the replacement.
        (field(field(controller, "timeshift")!!, "scope") as CoroutineScope).cancel()
        set("timeshift", timeshift)
        set("fastLive", mockk<LiveTvTimeshift.Session>(relaxed = true))
        try {
            controller.setPaused(true)
            assertFalse(wantsPlay)
            assertEquals(42_000L, field(controller, "fastPausePosition"))
            verify(exactly = 1) { timeshift.setLivePaused(true) }

            controller.setPaused(false)
            assertTrue(wantsPlay)
            assertNull(field(controller, "fastPausePosition"))
            verify(exactly = 1) { timeshift.setLivePaused(false) }
            verify(exactly = 0) { player.setMediaSource(any<MediaSource>(), any<Long>()) }
        } finally {
            set("fastLive", null)
        }
    }

    private fun field(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.get(owner)

    private fun set(name: String, value: Any?) = controller.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.set(controller, value)
}
