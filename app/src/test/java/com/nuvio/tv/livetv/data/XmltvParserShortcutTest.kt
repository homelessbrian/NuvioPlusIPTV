package com.nuvio.tv.livetv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The cheaper year, episode and repeated-text handling gives what the patterns gave. */
@RunWith(RobolectricTestRunner::class)
class XmltvParserShortcutTest {
    private fun read(shows: String) = XmltvParser.parse(
        "<tv><channel id=\"a\"><display-name>A</display-name></channel>$shows</tv>".byteInputStream(),
        0L, Long.MAX_VALUE,
    ) { null }.programs.getValue("a")

    private fun show(hour: Int, inner: String) =
        "<programme start=\"2026100100%02d00 +0000\" stop=\"2026100100%02d00 +0000\" channel=\"a\">$inner</programme>".format(hour, hour + 1)

    @Test fun `a year in brackets is found as before`() {
        val old = Regex("""\((19\d{2}|20\d{2})\)""")
        val texts = listOf(
            "Film (1990)", "(2024) Film", "Film (1899)", "Film (2100)", "Film (19 0)", "Film (199)",
            "Film (19901)", "Film 1990", "A (part 2) B (2001)", "((1985))", "(20(1999)", "(1990", "1990)", "()", "(",
        )
        val shows = read(texts.mapIndexed { i, t -> show(i, "<title>$t</title>") }.joinToString(""))
        assertEquals(texts.map { old.find(it)?.groupValues?.get(1)?.toInt() }, shows.map { it.year })
    }

    @Test fun `episode labels are judged as before`() {
        val ids = Regex("""\d{5,}""")
        val season = Regex("""(?i)\bS(?:eason)?\s*(\d+)""")
        val labels = listOf(
            "S4 E13", "S4E13", "1x05", "Ep. 12", "Part One", "S99 E1", "S100 E1", "S2026E609", "Season 2026",
            "season  101 ep 2", "EP012345678", "ab12345", "1234", "12345", "XS2026", "Show 2026", "E1234", "S1 E9999",
        )
        for (label in labels) {
            val letters = label.count { it.isLetter() }
            val digits = label.count { it.isDigit() }
            val expected = when {
                digits == 0 -> label
                letters == 0 && digits > 4 -> null
                ids.containsMatchIn(label) -> null
                (season.find(label)?.groupValues?.get(1)?.toInt() ?: 0) >= 100 -> null
                else -> label
            }
            assertEquals(label, expected, XmltvParser.cleanEpisode(label))
        }
    }

    @Test fun `text that repeats from show to show is held once`() {
        val inner = "<title>News</title><category>Info</category><episode-num system=\"onscreen\">S1 E2</episode-num>" +
            "<icon src=\"http://pictures.invalid/a.png\"/>"
        val (first, second) = read(show(1, inner) + show(2, inner))
        assertSame(first.title, second.title)
        assertSame(first.category, second.category)
        assertSame(first.episode, second.episode)
        assertSame(first.icon, second.icon)
    }

    @Test fun `a full table leaves new text as it is`() {
        val table = RepeatedText(limit = 1)
        val kept = table.share(String(charArrayOf('a')))
        assertSame(kept, table.share(String(charArrayOf('a'))))
        val later = String(charArrayOf('b'))
        assertSame(later, table.share(later))
        val again = String(charArrayOf('b'))
        assertSame(again, table.share(again))
        assertNull(XmltvParser.cleanEpisode(null))
    }
}
