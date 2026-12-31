package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.record.posterKey
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsFeeds
import com.nuvio.tv.livetv.ui.LiveTvSearchBridge
import org.junit.Assert.assertEquals
import org.junit.Test

/** Helpers whose patterns are now made once give the same answers, call after call. */
class PatternsMadeOnceTest {
    @Test
    fun `keys made from titles are the same as before`() {
        repeat(2) {
            assertEquals("the office", posterKey("  The \t Office "))
            assertEquals("rec:the office", TitleMatchFixes.recordingKey(" The   Office "))
            assertEquals("football_nfl", SportsFeeds.safeFileId("football/nfl"))
            assertEquals("soccer_eng_1", SportsFeeds.safeFileId("soccer/eng.1"))
        }
    }

    @Test
    fun `small raised marks are still taken off titles`() {
        repeat(2) {
            assertEquals("Monday Night Football", LiveTvSearchBridge.withoutSmallMarks("Monday Night Football ᴸᴵⱽᴱ"))
            assertEquals("Collision", SportsCatalog.withoutSmallMarks("Collision ᴸᴵⱽᴱ"))
            assertEquals("Plain  Title", SportsCatalog.withoutSmallMarks("Plain  Title"))
        }
    }
}
