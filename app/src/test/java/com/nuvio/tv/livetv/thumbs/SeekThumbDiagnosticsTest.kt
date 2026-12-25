package com.nuvio.tv.livetv.thumbs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekThumbDiagnosticsTest {
    private fun solid(rgb: Int) = IntArray(16) { 0xff000000.toInt() or rgb }

    @Test fun flatAndNearlyBlackPicturesCountAsBlank() {
        assertTrue(PictureLook.of(solid(0x000000)).blank)
        assertTrue(PictureLook.of(solid(0x808080)).blank)
        assertTrue(PictureLook.of(IntArray(100) { if (it == 0) 0xff202020.toInt() else 0xff000000.toInt() }).blank)
        assertFalse(PictureLook.of(IntArray(16) { if (it < 8) 0xff202020.toInt() else 0xffe0e0e0.toInt() }).blank)
    }

    @Test fun linesAreLimitedAndTotalsStillCountEverything() {
        val lines = mutableListOf<String>()
        val diagnostics = SeekThumbDiagnostics { lines += it }
        repeat(100) { diagnostics.missing("0:00", "no frame") }
        diagnostics.totals()
        diagnostics.totals()
        assertEquals(8, lines.count { "no picture at" in it })
        assertEquals(5, lines.count { "so far" in it })
        assertTrue(lines.last().endsWith("100 missing"))
    }
}
