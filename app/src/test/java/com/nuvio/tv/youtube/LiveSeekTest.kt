package com.nuvio.tv.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSeekTest {
    private val live = """<MPD type="dynamic" minimumUpdatePeriod="P100Y"><Period start="PT0S"><SegmentTemplate duration="5000000" """ +
        """media="https://example.com/a?x=1&amp;sq=${'$'}Number${'$'}" startNumber="7"><SegmentTimeline>""" +
        """<S t="35000000" d="5000000" r="34560" /></SegmentTimeline></SegmentTemplate></Period></MPD>"""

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
