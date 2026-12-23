package com.nuvio.tv.livetv.player

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.vpn.android.VpnPlaybackProtection
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A short trip away keeps the place in anything recorded on this device. */
class LiveTvForegroundPositionTest {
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
        listOf(controller, field(controller, "timeshift"), field(controller, "replayCache"))
            .forEach { (field(it!!, "scope") as CoroutineScope).cancel() }
        unmockkStatic(VpnPlaybackProtection::class)
    }

    @Test fun `a running recording resumes where it was`() {
        set("_recordingPlayback", MutableStateFlow<java.io.File?>(java.io.File("index.m3u8")))
        returnToApp()
        verify(exactly = 0) { player.seekToDefaultPosition() }
        verify(exactly = 1) { player.play() }
    }

    @Test fun `the pause buffer resumes where it was`() {
        set("_shiftStartedAt", MutableStateFlow<Long?>(1L))
        returnToApp()
        verify(exactly = 0) { player.seekToDefaultPosition() }
        verify(exactly = 1) { player.play() }
    }

    @Test fun `a live channel still returns to the live edge`() {
        returnToApp()
        verify(exactly = 1) { player.seekToDefaultPosition() }
        verify(exactly = 1) { player.play() }
    }

    private fun returnToApp() {
        every { player.playWhenReady } returns true
        every { player.isCurrentMediaItemLive } returns true
        controller.onAppBackground()
        controller.onAppForeground()
    }

    private fun field(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.get(owner)

    private fun set(name: String, value: Any?) = controller.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.set(controller, value)
}
