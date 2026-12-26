package com.nuvio.tv.livetv.thumbs

import android.media.MediaMetadataRetriever
import com.nuvio.vpn.android.useVpnModeForTest
import com.nuvio.vpn.core.ProtectionMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.util.concurrent.CopyOnWriteArrayList

/** Records the links Android's frame reader is pointed at. */
@Implements(MediaMetadataRetriever::class)
class OpenedByAndroidsReader {
    @Implementation
    protected fun setDataSource(uri: String, headers: Map<String, String>) {
        opened += uri
    }

    companion object {
        val opened = CopyOnWriteArrayList<String>()
    }
}

/**
 * The fast reader isn't loaded in tests, so Android's is the one asked. No VPN tunnel exists here,
 * so a link that has to go through the VPN can't be read at all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, shadows = [OpenedByAndroidsReader::class])
class SeekThumbVpnRouteTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        OpenedByAndroidsReader.opened.clear()
        SeekThumbSettings.update(context) { it.copy(enabled = true) }
    }

    @After
    fun tearDown() {
        SeekThumbs.close(SeekThumbs.Owner.MAIN)
        SeekThumbSettings.update(context) { it.copy(enabled = false) }
        useVpnModeForTest(ProtectionMode.OFF)
    }

    private fun openFilm(url: String) = SeekThumbs.open(
        context, SeekThumbs.Owner.MAIN, SeekThumbs.Source.Remote(url, emptyMap(), url),
        durationMs = 600_000L, videoHeight = 720, hdr = false,
        playback = SeekThumbs.Playback(isPlaying = { false }, positionMs = { 0L }, bufferedAheadMs = { 0L }),
    )

    private fun waitForRead(millis: Long) {
        val end = System.currentTimeMillis() + millis
        while (OpenedByAndroidsReader.opened.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(50)
    }

    @Test
    fun withTheVpnOffTheLinkIsRead() {
        useVpnModeForTest(ProtectionMode.OFF)

        openFilm("http://video.example/off.mp4")
        waitForRead(20_000)

        assertEquals("http://video.example/off.mp4", OpenedByAndroidsReader.opened.firstOrNull())
    }

    @Test
    fun inAnHttpModeAndroidsReaderNeverOpensTheLinkItself() {
        for (mode in listOf(ProtectionMode.HTTP_ONLY, ProtectionMode.HTTP_HTTPS)) {
            useVpnModeForTest(mode)

            openFilm("http://video.example/$mode.mp4")
            waitForRead(5_000)

            assertEquals(mode.name, emptyList<String>(), OpenedByAndroidsReader.opened.toList())
        }
    }
}
