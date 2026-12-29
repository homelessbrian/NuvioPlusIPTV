package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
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

    @Test fun `years and title languages read the same when repeated`() {
        fun show(hour: Int, titles: String, desc: String) =
            """<programme channel="a" start="20261212${hour}0000 +0000" stop="20261212${hour + 1}0000 +0000">$titles<desc>$desc</desc></programme>"""
        val english = """<title lang="fr">Le film</title><title lang=" EN-us ">The film</title>"""
        val shows = parse("<tv>" + show(10, english, "No year") + show(11, english, "A classic (1990).") +
            show(12, "<title>Another (1985)</title>", "1999 was not in brackets") + "</tv>").programs.getValue("a")
        assertEquals(listOf("The film", "The film", null), shows.map { it.englishTitle })
        assertEquals(listOf(null, 1990, 1985), shows.map { it.year })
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

    @Test fun `a show without an end runs until the channel's next one`() {
        fun show(channel: String, hour: Int, title: String, stop: Int? = null) =
            """<programme channel="$channel" start="20261212${hour}0000 +0000"${stop?.let { " stop=\"20261212${it}0000 +0000\"" }.orEmpty()}><title>$title</title></programme>"""
        val hour = 3_600_000L
        val first = XmltvParser.parseTime("20261212100000 +0000")!!
        // Listed a channel at a time, and in time order with the channels mixed.
        for (document in listOf(
            show("a", 10, "One") + show("a", 12, "Two") + show("a", 13, "Three", 15) + show("a", 20, "Last") + show("b", 11, "Other"),
            show("a", 10, "One") + show("b", 11, "Other") + show("a", 12, "Two") + show("a", 13, "Three", 15) + show("a", 20, "Last")
        )) {
            val shows = parse("<tv>$document</tv>").programs
            assertEquals(listOf("One", "Two", "Three", "Last"), shows["a"].orEmpty().map { it.title })
            assertEquals(listOf(2 * hour, 3 * hour, 5 * hour, 11 * hour), shows.getValue("a").map { it.stopMs - first })
            assertEquals(listOf(2 * hour), shows["b"].orEmpty().map { it.stopMs - first })
            val streamed = HashMap<String, MutableList<EpgProgram>>()
            XmltvParser.parse("<tv>$document</tv>".byteInputStream(), 0L, Long.MAX_VALUE,
                onPrograms = { id, list -> streamed.getOrPut(id) { ArrayList() } += list }) { null }
            assertEquals(shows, streamed.mapValues { (_, list) -> list.sortedBy { it.startMs } })
        }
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

    @Test fun `the channel list alone is read from a guide with shows`() {
        val channels = """<channel id="station"><display-name>Station</display-name></channel>
            <channel id="other"><display-name>Other</display-name></channel>"""
        val list = XmltvParser.channelList("<tv>$channels$programme$programme</tv>".byteInputStream())
        assertEquals(listOf("station", "other"), list.keys.toList())
        assertEquals("Station", list.getValue("station").displayNames.first())
    }

    @Test fun `the channel list alone is read from a guide with no shows`() {
        val list = XmltvParser.channelList(
            """<tv><channel id="station"><display-name>Station</display-name></channel></tv>""".byteInputStream()
        )
        assertEquals(setOf("station"), list.keys)
    }

    private fun parse(document: String): XmltvResult =
        XmltvParser.parse(document.byteInputStream(), 0L, Long.MAX_VALUE) { null }
}
