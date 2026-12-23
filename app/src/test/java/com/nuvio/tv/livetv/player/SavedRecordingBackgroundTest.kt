package com.nuvio.tv.livetv.player

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.vpn.android.VpnPlaybackProtection
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A recording from Recordings keeps playing where it was after the app is away. */
class SavedRecordingBackgroundTest {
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

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `a saved recording is not reopened after the app was away`() = runTest {
        every { player.playWhenReady } returns true
        set("currentChannel", LiveChannel("a", "p", "Playlist", "Channel", null, null, null, "g", "Group", 1, "https://example.invalid/live.ts"))
        set("currentUrl", "file:///recordings/index.m3u8")
        set("savedRecordingId", "recording-1")
        catchup("Saved recording")

        controller.onAppBackground()
        advanceTimeBy(5_001)
        runCurrent()
        controller.onAppForeground()
        runCurrent()

        verify(exactly = 0) { player.stop() }
        verify(exactly = 1) { player.play() }
        assertEquals("recording-1", controller.savedRecordingId)
    }

    @Suppress("UNCHECKED_CAST")
    private fun catchup(title: String) {
        (field(controller, "_state") as MutableStateFlow<LivePlaybackState>).value =
            LivePlaybackState(channelKey = "a", catchupTitle = title)
    }

    private fun field(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.get(owner)

    private fun set(name: String, value: Any?) = controller.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.set(controller, value)
}
