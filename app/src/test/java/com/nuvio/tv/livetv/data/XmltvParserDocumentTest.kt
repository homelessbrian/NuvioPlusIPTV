package com.nuvio.tv.livetv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class XmltvParserDocumentTest {
    private val programme = """<programme channel="station" start="20261212120000 +0000"
        stop="20261212130000 +0000"><title>Local news</title></programme>"""

    @Test fun `finished empty guides are valid`() {
        for (document in listOf("<tv/>", "<tv></tv>")) {
            val result = parse(document)
            assertNull(document, result.error)
            assertTrue(result.programs.isEmpty())
        }
    }

    @Test fun `a cut off tag marks an empty guide as broken`() {
        val result = parse("<tv><programme start=")
        assertNotNull(result.error)
        assertTrue(result.programs.isEmpty())
    }

    @Test fun `complete listings before a cut off root remain available as partial results`() {
        val result = parse("<tv>$programme")
        assertNotNull(result.error)
        assertEquals("Local news", result.programs.getValue("station").single().title)
    }

    @Test fun `a complete guide keeps its listings and has no error`() {
        val result = parse("<tv>$programme</tv>")
        assertNull(result.error)
        assertEquals("Local news", result.programs.getValue("station").single().title)
    }

    @Test fun `a missing programme end still streams the readable listings`() {
        val next = programme.replace("20261212130000", "20261212140000")
            .replace("20261212120000", "20261212130000").replace("Local news", "Next show")
        val document = "<tv>${programme.removeSuffix("</programme>")}$next</tv>"
        val titles = mutableListOf<String>()
        XmltvParser.parse(document.byteInputStream(), 0L, Long.MAX_VALUE,
            onPrograms = { _, shows -> titles += shows.map { it.title } }) { null }
        assertEquals(listOf("Local news", "Next show"), titles)
    }

    @Test fun `an onscreen id does not erase the episode number`() {
        fun episodeOf(onscreen: String) = parse(
            "<tv>" + programme.replace("</programme>", """<episode-num system="xmltv_ns">1.4.</episode-num>
                <episode-num system="onscreen">$onscreen</episode-num></programme>""") + "</tv>"
        ).programs.getValue("station").single().episode

        assertEquals("S2 E5", episodeOf("EP012345678"))
        // A usable on-screen label still wins.
        assertEquals("2x05", episodeOf("2x05"))
    }

    private fun parse(document: String): XmltvResult =
        XmltvParser.parse(document.byteInputStream(), 0L, Long.MAX_VALUE) { null }
}
