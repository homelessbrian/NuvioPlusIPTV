package com.nuvio.tv.livetv.player

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.MainDispatcherRule
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.source.MediaSource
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

/** A dropped connection in a replay that had been playing continues from the same point. */
class LiveTvCatchupErrorTest {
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

    private var asked = 0

    @Test fun `a network error asks for the replay again instead of starting over`() {
        fail(started = true, code = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        assertEquals(1, asked)
        verify(exactly = 0) { player.setMediaSource(any<MediaSource>()) }
        verify(exactly = 0) { player.prepare() }
    }

    @Test fun `a replay that never started is left to the other links`() {
        fail(started = false, code = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        assertEquals(0, asked)
    }

    @Test fun `other errors are handled as before`() {
        fail(started = true, code = PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)
        assertEquals(0, asked)
    }

    @Suppress("UNCHECKED_CAST")
    private fun fail(started: Boolean, code: Int) {
        (field(controller, "_state") as MutableStateFlow<LivePlaybackState>).value =
            LivePlaybackState(channelKey = "a", catchupTitle = "Earlier programme")
        set("archiveStarted", started)
        controller.onCatchupStalled = { asked++; true }
        (field(controller, "listener") as Player.Listener).onPlayerError(PlaybackException("fixture", null, code))
    }

    private fun field(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.get(owner)

    private fun set(name: String, value: Any?) = controller.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.set(controller, value)
}
