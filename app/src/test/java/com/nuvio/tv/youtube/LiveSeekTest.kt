package com.nuvio.tv.youtube

import android.os.SystemClock
import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSeekTest {
    private val live = """<MPD type="dynamic" minimumUpdatePeriod="P100Y"><Period start="PT0S"><SegmentTemplate duration="5000000" """ +
        """media="https://example.com/a?x=1&amp;sq=${'$'}Number${'$'}" startNumber="7"><SegmentTimeline>""" +
        """<S t="35000000" d="5000000" r="34560" /></SegmentTimeline></SegmentTemplate></Period></MPD>"""

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun pressesWhileTheOlderPartLoadsMakeItOnce() = runTest {
        mockkStatic(SystemClock::class)
        try {
            every { SystemClock.elapsedRealtime() } returns 0L
            val player = mockk<Player>(relaxed = true)
            every { player.duration } returns 30_000L
            val source = LiveRewindSource("https://example.com/rewind.mpd", 3_600_000L)
            val older = CompletableDeferred<LiveRewindSource>()
            var loads = 0
            val opened = mutableListOf<Long>()
            val seek = LiveSeek(
                player, this,
                loadRewind = { if (++loads == 1) source else older.await() },
                openLive = {},
                openRewind = { _, at -> opened += at },
            )
            seek.start()
            runCurrent()
            seek.goTo(600_000L)
            runCurrent()
            seek.goTo(700_000L)
            runCurrent()
            older.complete(source)
            runCurrent()
            assertEquals(2, loads) // how far back it goes, then one for the presses
            assertEquals(listOf(2_900_000L), opened) // the last spot asked for
        } finally {
            unmockkStatic(SystemClock::class)
        }
    }

    @Test
    fun aLiveManifestBecomesAVideoOfTheLengthSoFar() {
        val closed = closeLiveManifest(live, 600_500L)!!
        assertTrue("type=\"static\" mediaPresentationDuration=\"PT600.500S\"" in closed)
        assertFalse("minimumUpdatePeriod" in closed)
        assertTrue("d=\"5000000\" r=\"121\"" in closed)
    }

    @Test
    fun aFinishedVideosManifestIsLeftAlone() {
        assertNull(closeLiveManifest(live.replace("dynamic", "static"), 600_000L))
    }

    @Test
    fun descriptionLinesThatStartWithATimeStandAlone() {
        val parts = descriptionParts("About this video.\nMore about it.\n\n0:00 Start\n1:02:15 End\nThanks")
        assertEquals(
            listOf("About this video.\nMore about it." to null, "0:00 Start" to 0L, "1:02:15 End" to 3_735_000L, "Thanks" to null), parts,
        )
    }
}
