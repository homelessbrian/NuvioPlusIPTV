/*
 * Copyright (C) 2026 homelessbrian
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveDashTest {
    private fun set(mime: String, tag: Int, height: Int = 0) = """<AdaptationSet id="$tag" mimeType="$mime"><Role schemeIdUri="urn:mpeg:DASH:role:2011" value="main" />""" +
        """<Representation id="$tag" codecs="${if (height > 0) "avc1.640028" else "mp4a.40.2"}" bandwidth="1000"${if (height > 0) """ width="16" height="$height"""" else ""}>""" +
        """<BaseURL>https://example.com/v?itag=$tag&amp;live=1</BaseURL><SegmentTemplate duration="5000000" timescale="1000000" """ +
        """media="https://example.com/v?itag=$tag&amp;live=1&amp;sq=${'$'}Number${'$'}" startNumber="7" presentationTimeOffset="35000000">""" +
        """<SegmentTimeline><S t="35000000" d="5000000" r="34560" /></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet>"""

    private fun engine(vararg sets: String) =
        """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><MPD type="dynamic" minimumUpdatePeriod="P100Y"><Period start="PT0S">${sets.joinToString("")}</Period></MPD>"""

    private val usual = engine(
        set("video/mp4", 137, 1080), set("video/webm", 248, 1080), set("audio/mp4", 140), set("audio/webm", 251),
        """<AdaptationSet id="9" mimeType="text/vtt"><Representation id="9"><BaseURL>https://example.com/timedtext</BaseURL></Representation></AdaptationSet>""",
    )
    private val at = 1_798_480_000_000L

    @Test
    fun aShortStreamGoesBackToItsStart() {
        // Piece 100 at 500 s: pieces of 5 s.
        val mpd = liveDashManifest(usual, 100, 500_000L, at)!!
        assertTrue("duration=\"5000000\" startNumber=\"0\" presentationTimeOffset=\"0\"" in mpd)
        assertTrue("availabilityStartTime=\"2026-12-28T17:38:20.000Z\"" in mpd)
        assertFalse("SegmentTimeline" in mpd)
        assertFalse("minimumUpdatePeriod" in mpd)
        assertTrue("suggestedPresentationDelay=\"PT15.000S\"" in mpd)
    }

    @Test
    fun aLongStreamStartsTwelveHoursBackAtTheRightTime() {
        // On for months, with pieces a hair over 5 s: rounding each of them would be seconds off here.
        val number = 6_000_000
        val timeMs = 30_000_002_500L
        val mpd = liveDashManifest(usual, number, timeMs, at)!!
        val first = Regex("startNumber=\"(\\d+)\"").find(mpd)!!.groupValues[1].toLong()
        val offsetMs = Regex("presentationTimeOffset=\"(\\d+)\"").find(mpd)!!.groupValues[1].toLong() / 1_000
        assertEquals(8_580L, number - first)
        assertEquals(timeMs - 8_580L * 5_000L, offsetMs)
    }

    @Test
    fun onlyThePlainPictureSoundAreKept() {
        val mpd = liveDashManifest(usual, 100, 500_000L, at)!!
        assertTrue("itag=137" in mpd && "itag=140" in mpd)
        assertFalse("itag=248" in mpd || "itag=251" in mpd || "timedtext" in mpd)
        val sharper = engine(set("video/mp4", 137, 1080), set("video/webm", 313, 2160), set("audio/mp4", 140))
        assertTrue("itag=313" in liveDashManifest(sharper, 100, 500_000L, at)!!)
    }

    @Test
    fun aWrongAverageGivesWayToWhatYouTubeSays() {
        assertTrue("duration=\"5000000\"" in liveDashManifest(usual, 100, 5_000_000L, at, pieceSec = 5)!!)
        assertTrue("duration=\"5100000\"" in liveDashManifest(usual, 100, 510_000L, at, pieceSec = 5)!!)
    }

    @Test
    fun whatCantBePlayedIsLeftToThePlaylist() {
        assertNull(liveDashManifest(usual.replace("dynamic", "static"), 100, 500_000L, at))
        assertNull(liveDashManifest(usual, 0, 0L, at))
        assertNull(liveDashManifest(usual, 100, 5_000_000L, at))
        assertNull(liveDashManifest(engine(set("video/mp4", 137, 1080)), 100, 500_000L, at))
    }

    @Test
    fun theClockIsFilledInWhenItIsRead() {
        val mpd = liveDashManifest(usual, 100, 500_000L, at)!!.toByteArray()
        assertTrue("value=\"2026-12-28T17:46:41.500Z\"" in String(withClock(mpd, at + 1_500L)))
        val other = "<MPD/>".toByteArray()
        assertSame(other, withClock(other))
    }
}
