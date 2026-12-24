package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Random

/**
 * The quick way of reading a guide must give exactly what the careful way gives: the same
 * channels, shows, questions asked, hand-overs and error, for tidy guides and for broken ones.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class XmltvParserQuickReadTest {
    private val ROUNDS = (System.getProperty("guide.rounds") ?: "400").toInt()
    private val windowStart = XmltvParser.parseTime("20261212000000 +0000")!!
    private val windowEnd = XmltvParser.parseTime("20261214000000 +0000")!!

    private fun show(channel: String, hour: Int, title: String, more: String = "", day: Int = 12) =
        """<programme start="202612${day}${"%02d".format(hour)}0000 +0000" stop="202612${day}${"%02d".format(hour + 1)}0000 +0000" channel="$channel"><title lang="en">$title</title>$more</programme>"""

    private fun channel(id: String, name: String = "Channel $id") =
        """<channel id="$id"><display-name>$name</display-name><icon src="http://pictures.example/$id.png"/></channel>"""

    private val tidyGuide = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<tv generator-info-name=\"made up\">\n")
        for (id in listOf("one", "two", "three", "four")) append("  ").append(channel(id)).append('\n')
        for (id in listOf("one", "two", "three", "four")) for (hour in 0..9) {
            val more = when (hour % 5) {
                0 -> "<desc lang=\"en\">Tom &amp; Jerry meet (1990) caf\u00e9 \u65e5\u672c \uD83D\uDE00</desc><category>Kids</category>"
                1 -> "<sub-title>Texas at LSU</sub-title><episode-num system=\"xmltv_ns\">1.4.0/1</episode-num><icon src=\"http://pictures.example/a.png\" />"
                2 -> "<date>1994</date><episode-num system=\"onscreen\">S2 E5</episode-num><new/><credits><actor>Ann One</actor><director>Bo Two</director><writer>No</writer></credits>"
                3 -> "<title lang=\"de\">Zweiter Titel</title><desc></desc><rating system=\"x\"><value>TV-G</value></rating>"
                else -> ""
            }
            append("  ").append(show(id, hour, "Show $hour on $id", more)).append('\n')
        }
        append("</tv>\n")
    }

    /** Shows with something unusual in them, each still a whole, well closed show. */
    private val oddShows = listOf(
        show("one", 1, "Fish & Chips"),
        show("one", 2, "Space&nbsp;here &unknown; and &amp"),
        show("one", 3, "With <!-- a note --> inside"),
        show("one", 4, "<![CDATA[Raw <b>text</b> & more]]> after"),
        show("one", 5, "Bold <b>word</b> in title"),
        show("one", 6, "Numbers &#65;&#x42;&#x1F600; &#0; &#9; &#x7f;"),
        show("one", 7, "Line\r\nbreaks\rhere\tand tabs"),
        show("one", 8, "Plain", "<desc>two\nlines</desc><?note this?>"),
        """<programme start="20261212090000 +0000" stop="20261212100000 +0000" channel="one" channel="two"><title>Twice</title></programme>""",
        """<programme start='20261212100000 +0000' stop='20261212110000 +0000' channel='one'><title lang='en'>Single quotes</title></programme>""",
        """<programme start="20261212110000 +0000"
            stop="20261212120000 +0000"	channel="one" ><title  lang = "en" >Spaced out</title ></programme >""",
        """<programme start="20261212120000 +0000" stop="20261212130000 +0000" channel="one"><title lang="e
n">Broken line in a tag</title></programme>""",
        """<programme start="20261212130000 +0000" stop="20261212140000 +0000" channel="o&amp;ne"><title a="1>2" b='<programme'>Marks in tags</title></programme>""",
        """<programme start="20261212140000 +0000" channel="one"><title>No end time</title></programme>""",
        """<programme start="20261212150000 +0000" stop="20261212160000 +0000" channel="one"/>""",
        """<programme start="20261212160000 +0000" stop="20261212170000 +0000" channel="one"><title/><desc/><icon/><episode-num/></programme>""",
        """<programme stop="20261212170000 +0000" channel="one"><title>No start</title></programme>""",
        """<programme start="20261212170000 +0000" stop="20261212180000 +0000"><title>No channel</title></programme>""",
        """<programme start="20261212180000 +0000" stop="20261212190000 +0000" channel="one" stalker-id="77" stalker-source="portal"><title>Archive ids</title><credits><actor role="x">A <i>B</i></actor><guest>G</guest><actor/></credits></programme>""",
        """<programme start="20261212190000 +0000" stop="20261212200000 +0000" channel="one"><title>Bad bytes ${'\u0001'} and ]]> here</title><desc>a > b</desc></programme>""",
        """<programme start="20261212200000 +0000" stop="20261212210000 +0000" channel="one"><title lang="xx-YY">Sprache</title><title>Second</title><title lang="en">Third</title><episode-num system="dd_progid">EP012345678</episode-num><episode-num>Part One</episode-num></programme>""",
        """<programme start="20261212210000 +0000" stop="20261212220000 +0000" channel="one"><title>Deep</title><unknown><programme start="x"><title>Inner</title></programme><desc>hidden</desc></unknown><desc>kept</desc></programme>"""
    )

    /** Guides whose shape is unusual as a whole. */
    private val oddGuides = listOf(
        "",
        "   ",
        "not a guide at all",
        "<tv/>",
        "<tv></tv>",
        "<tv>${show("one", 1, "A")}",
        "<tv>${show("one", 1, "A").removeSuffix("</programme>")}${show("one", 2, "B")}${show("one", 3, "C").removeSuffix("</programme>")}</tv>",
        "<tv>${show("one", 1, "A")}</programme>${show("one", 2, "B")}</tv>",
        "<tv>${show("one", 1, "A")}</wrong>${show("one", 2, "B")}</tv>",
        "<tv><group>${channel("one")}${show("one", 1, "A")}</group>${show("one", 2, "B")}</tv>",
        "<group><tv>${show("one", 1, "A")}</tv></group>",
        "<tv>${show("one", 1, "A")}</tv><tv>${show("one", 2, "B")}",
        "<tv>${show("one", 1, "A")}</tv>${show("one", 2, "B")} trailing words",
        "<?xml version=\"1.0\"?><!DOCTYPE tv SYSTEM \"xmltv.dtd\"><tv>${show("one", 1, "A")}</tv>",
        "<?xml version=\"1.0\"?><!DOCTYPE tv [<!ENTITY cafe \"coffee\">]><tv>${show("one", 1, "A &cafe; B")}</tv>",
        "<?xml version='1.0' encoding='ISO-8859-1'?><tv>${show("one", 1, "Caf\u00e9")}</tv>",
        "\uFEFF<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\"?><tv>${show("one", 1, "Caf\u00e9")}</tv>",
        "<!-- made by a tool --><tv><!-- channels -->${channel("one")}<![CDATA[<programme>]]>${show("one", 1, "A")}<?stop here?></tv><!-- end -->",
        "<TV>${show("one", 1, "A")}</TV>",
        "<tv>${show("one", 1, "A")}${show("one", 2, "Too big &#99999999;")}${show("one", 3, "C")}</tv>",
        "<tv>${show("one", 1, "A")}${show("one", 2, "Half a pair &#xD800;")}${show("one", 3, "C")}</tv>",
        "<tv>${channel("one")}${show("one", 1, "A")}${channel("late")}${show("late", 2, "B")}${channel("laterL")}${show("laterL", 3, "C")}</tv>",
        "<tv><channel><display-name>No id</display-name></channel><channel id=\"x\"><display-name> </display-name><display-name>  Padded  </display-name><icon src=\"a\"/><icon src=\"b\"/><url>u</url></channel>${show("x", 1, "A")}</tv>",
        "<tv><channel id=\"x\"><display-name>Cut",
        "<tv>${channel("one")}<programme start=\"20261212010000 +0000\" channel=\"one\"><title>Cut",
        "<tv>${channel("one")}<programme start=\"20261212010000 +0000\" channel=\"one",
        "<tv>${show("b", 3, "Late")}${show("a", 1, "X")}${show("b", 1, "Early")}${show("b", 2, "Middle")}</tv>",
        "<tv>${show("one", 1, "Before", day = 11)}${show("one", 23, "Edge", day = 11)}${show("one", 1, "After", day = 14)}${show("one", 1, "Inside")}</tv>",
        "<tv>\r\n${channel("one")}\r\n${show("one", 1, "Windows lines")}\r\n</tv>\r\n"
    )

    /**
     * A guide cut off in the middle of a tag: what the XML parser makes of that last tag depends
     * on what happens to be left in its memory from earlier in the guide, so no two reads of it
     * are sure to agree, and such guides are left out of the comparisons.
     */
    private fun endsInsideATag(document: ByteArray): Boolean = document.lastIndexOf('<'.code.toByte()) > document.lastIndexOf('>'.code.toByte())

    private class Seen(val text: String, val count: GuideReadCount)

    /** Everything a caller can see of one read, written out so two reads can be compared. */
    private fun read(
        document: ByteArray,
        byBytes: Boolean,
        handOver: Boolean = true,
        pick: Int = 0,
        blockSize: Int = 0,
        input: InputStream = ByteArrayInputStream(document)
    ): Seen {
        val log = StringBuilder()
        val count = GuideReadCount()
        fun describe(p: EpgProgram) = "${p.startMs}-${p.stopMs} [${p.title}] d=${p.description} c=${p.category} e=${p.episode} " +
            "i=${p.icon} y=${p.year} p=${p.people} id=${p.providerProgramId}/${p.providerSourceIdentity} en=${p.englishTitle} non=${p.onlyNonEnglishTitles}"
        val result = XmltvParser.read(
            input, windowStart, windowEnd,
            keepUnlisted = if (pick == 2) ({ id -> log.append("unlisted? $id\n"); id.length % 2 == 1 }) else null,
            onPrograms = if (handOver) ({ id, shows -> log.append("handed $id\n"); shows.forEach { log.append("  ").append(describe(it)).append('\n') } }) else null,
            selectLater = if (pick == 1) ({ c -> log.append("later? ${c.id} ${c.displayNames} ${c.icon}\n"); c.id.endsWith("L") }) else null,
            byBytes = byBytes,
            count = count,
            blockSize = blockSize
        ) { channels ->
            log.append("pick from ${channels.values.map { "${it.id} ${it.displayNames} ${it.icon}" }}\n")
            when (pick) {
                1 -> channels.keys.filterTo(HashSet()) { it != "two" && it != "late" }
                else -> null
            }
        }
        log.append("channels ${result.channels.values.map { "${it.id} ${it.displayNames} ${it.icon}" }}\n")
        result.programs.toSortedMap().forEach { (id, shows) -> log.append("kept $id\n"); shows.forEach { log.append("  ").append(describe(it)).append('\n') } }
        log.append("mentioned ${result.programChannelIds.sorted()}\n")
        // The parser's error text ends with the column and its own name, which differ between
        // two readers of the same guide; the line and the words before them must match.
        log.append("error ${result.error?.replace(Regex(""" \(position:[\s\S]*"""), "")}\n")
        return Seen(log.toString(), count)
    }

    /** Reads [document] both ways, every way a caller can ask, and expects no difference. */
    private fun assertSameBothWays(document: ByteArray, name: String, blockSizes: List<Int> = listOf(0, 64)): GuideReadCount {
        var last = GuideReadCount()
        for (handOver in listOf(true, false)) for (pick in 0..2) {
            val careful = read(document, byBytes = false, handOver = handOver, pick = pick)
            for (blockSize in blockSizes) {
                val quick = read(document, byBytes = true, handOver = handOver, pick = pick, blockSize = blockSize)
                assertEquals("$name (hand over $handOver, pick $pick, block $blockSize)", careful.text, quick.text)
                last = quick.count
            }
        }
        return last
    }

    @Test fun `a tidy guide is read the quick way and comes out the same`() {
        assertSameBothWays(tidyGuide.toByteArray(), "tidy guide")
        val count = read(tidyGuide.toByteArray(), byBytes = true).count
        assertEquals(40, count.quick)
        assertEquals(0, count.careful)
        assertFalse(count.handedOver)
    }

    @Test fun `shows of channels that are not wanted are passed over the quick way`() {
        val seen = read(tidyGuide.toByteArray(), byBytes = true, pick = 1)
        assertEquals(30, seen.count.quick)
        assertEquals(10, seen.count.passedOver)
        assertFalse(seen.count.handedOver)
    }

    @Test fun `an unusual show comes out the same and does not slow the rest down`() {
        for ((index, odd) in oddShows.withIndex()) {
            val document = "<tv>${channel("one")}${channel("two")}${show("one", 0, "First")}$odd${show("two", 22, "Last")}</tv>"
            val count = assertSameBothWays(document.toByteArray(), "odd show $index: $odd")
            assertFalse("odd show $index made the whole guide slow: $odd", count.handedOver)
            assertTrue("odd show $index: the shows around it were not read the quick way", count.quick >= 2)
        }
    }

    @Test fun `unusual guides come out the same`() {
        for ((index, guide) in oddGuides.withIndex()) assertSameBothWays(guide.toByteArray(), "odd guide $index: ${guide.take(80)}")
    }

    @Test fun `a guide in two byte letters comes out the same`() {
        val guide = "<?xml version=\"1.0\" encoding=\"UTF-16\"?><tv>${show("one", 1, "Caf\u00e9")}</tv>"
        assertSameBothWays(guide.toByteArray(Charsets.UTF_16), "UTF-16")
        assertSameBothWays(guide.toByteArray(Charsets.UTF_16LE), "UTF-16LE without a mark")
    }

    @Test fun `a guide cut off anywhere comes out the same`() {
        val whole = ("<tv>${channel("one")}${show("one", 1, "Tom &amp; Jerry", "<desc>caf\u00e9 \uD83D\uDE00</desc><credits><actor>A</actor></credits>")}" +
            "${oddShows[3]}${show("one", 5, "Last", "<new/>")}</tv>").toByteArray()
        for (length in 0..whole.size) if (!endsInsideATag(whole.copyOf(length))) assertSameBothWays(whole.copyOf(length), "cut at $length of ${whole.size}", blockSizes = listOf(0))
    }

    @Test fun `a guide that arrives a few bytes at a time comes out the same`() {
        val document = tidyGuide.toByteArray()
        val slow = object : InputStream() {
            var at = 0
            override fun read(): Int = if (at < document.size) document[at++].toInt() and 0xFF else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (at >= document.size) return -1
                val n = minOf(len, 1 + at % 7, document.size - at)
                System.arraycopy(document, at, b, off, n); at += n
                return n
            }
        }
        assertEquals(read(document, byBytes = false).text, read(document, byBytes = true, input = slow).text)
    }

    @Test fun `a show longer than a block is still read`() {
        val long = show("one", 1, "Long", "<desc>${"word ".repeat(4000)}</desc>")
        val count = assertSameBothWays("<tv>$long${show("one", 2, "Next")}</tv>".toByteArray(), "long show", blockSizes = listOf(64, 0))
        assertEquals(2, count.quick + count.careful)
    }

    @Test fun `a failure while storing still reaches the caller`() {
        for (byBytes in listOf(false, true)) {
            val thrown = runCatching {
                XmltvParser.read(ByteArrayInputStream(tidyGuide.toByteArray()), windowStart, windowEnd,
                    onPrograms = { _, _ -> throw IllegalStateException("disk full") }, byBytes = byBytes) { null }
            }.exceptionOrNull()
            assertEquals("disk full", thrown?.message)
        }
    }

    @Test fun `a download that fails partway comes out the same`() {
        val document = tidyGuide.toByteArray()
        for (failAt in listOf(0, 10, 300, 1500, document.size - 5)) {
            fun failing() = object : InputStream() {
                var at = 0
                override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (at >= failAt) throw java.io.IOException("connection lost")
                    val n = minOf(len, failAt - at)
                    System.arraycopy(document, at, b, off, n); at += n
                    return n
                }
            }
            assertEquals("failing at $failAt", read(document, byBytes = false, input = failing()).text, read(document, byBytes = true, input = failing()).text)
        }
    }

    @Test fun `a guide full of unusual shows goes to the careful reader for good`() {
        val guide = buildString {
            append("<tv>")
            repeat(2500) { append(show("one", it % 24, "Fish & Chips $it")) }
            append("</tv>")
        }
        val count = assertSameBothWays(guide.toByteArray(), "all odd", blockSizes = listOf(0))
        assertTrue(count.handedOver)
    }

    @Test fun `made up guides with random damage come out the same`() {
        val random = Random((System.getProperty("guide.seed") ?: "20261224").toLong())
        val texts = listOf("News", "Tom &amp; Jerry", "Fish & Chips", "caf\u00e9", "\u65e5\u672c\u8a9e", "\uD83D\uDE00 fun", "a &lt; b &gt; c", "&quot;quoted&quot; &apos;s",
            "&#233;&#x1F600;", "&nbsp;gap", "<![CDATA[raw & <x>]]>", "with <i>tags</i>", "<!-- note -->seen", " padded ", "", "(1994) film", "line\nbreak", "cr\r\nlf", "tab\there", "New: thing", "x".repeat(300))
        val systems = listOf("", " system=\"xmltv_ns\"", " system=\"onscreen\"", " system=\"dd_progid\"")
        val episodes = listOf("1.4.0/1", "S2 E5", "EP012345678", " 0 . 3 . ", "S2026E609", "Part One", "")
        fun text() = texts[random.nextInt(texts.size)]
        fun child(): String = when (random.nextInt(16)) {
            0, 1 -> "<title${listOf("", " lang=\"en\"", " lang=\"de\"", " lang='fr-CA'", " lang=\"\"")[random.nextInt(5)]}>${text()}</title>"
            2, 3 -> "<desc lang=\"en\">${text()} ${text()}</desc>"
            4 -> "<sub-title>${text()}</sub-title>"
            5 -> "<category lang=\"en\">${text()}</category>"
            6 -> "<episode-num${systems[random.nextInt(systems.size)]}>${episodes[random.nextInt(episodes.size)]}</episode-num>"
            7 -> "<icon src=\"http://pictures.example/${random.nextInt(4)}.png\"${if (random.nextBoolean()) "/>" else "></icon>"}"
            8 -> "<date>${listOf("1994", "20260929", " 2001 ", "")[random.nextInt(4)]}</date>"
            9 -> "<credits><actor>${text()}</actor><director>${text()}</director><producer>${text()}</producer></credits>"
            10 -> if (random.nextBoolean()) "<new/>" else "<new></new>"
            11 -> "<rating system=\"MPAA\"><value>${text()}</value><icon src=\"r.png\"/></rating>"
            12 -> "\n    "
            13 -> "<previously-shown start=\"2001\" />"
            14 -> "<title/>"
            else -> "<length units='minutes'>30</length>"
        }
        fun programme(channel: String, hour: Int): String {
            val day = 11 + random.nextInt(4)
            val start = "202612$day${"%02d".format(hour % 24)}${listOf("0000", "3000", "00")[random.nextInt(3)]}${listOf(" +0000", " -0500", "", " +05:30")[random.nextInt(4)]}"
            val stop = if (random.nextInt(8) == 0) "" else " stop=\"202612$day${"%02d".format((hour + 1) % 24)}0000 +0000\""
            val q = if (random.nextInt(10) == 0) '\'' else '"'
            val extra = if (random.nextInt(12) == 0) " stalker-id=\"${random.nextInt(99)}\" stalker-source=\"p${random.nextInt(2)}\"" else ""
            val open = if (random.nextBoolean()) "<programme start=$q$start$q$stop channel=$q$channel$q$extra>" else "<programme channel=$q$channel$q start=$q$start$q$stop$extra>"
            val body = (0 until random.nextInt(6)).joinToString("") { child() }
            return when (random.nextInt(30)) {
                0 -> "$open$body" // never closed
                1 -> open.removeSuffix(">") + "/>"
                else -> "$open$body</programme>"
            }
        }
        var quickShows = 0
        repeat(ROUNDS) { round ->
            val ids = listOf("one", "two", "three", "late", "laterL", "o&amp;dd", "caf\u00e9", "")
            val document = StringBuilder()
            when (random.nextInt(6)) { 0 -> document.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"); 1 -> document.append("\uFEFF<?xml version=\"1.0\"?>") }
            document.append("<tv>\n")
            val listed = random.nextInt(4) != 0
            if (listed) for (id in ids.take(3)) document.append(channel(id, text())).append(if (random.nextBoolean()) "\n" else "")
            repeat(random.nextInt(14)) {
                val id = ids[random.nextInt(ids.size)]
                if (random.nextInt(10) == 0) document.append(channel(id, text()))
                repeat(1 + random.nextInt(3)) { n -> document.append(programme(id, random.nextInt(24) + n)).append(if (random.nextBoolean()) "\n" else "") }
                if (random.nextInt(25) == 0) document.append(listOf("</programme>", "<extra>", "</extra>", "stray words", "<!-- note -->", "<tv>", "</tv>")[random.nextInt(7)])
            }
            document.append("</tv>\n")
            var bytes = document.toString().toByteArray()
            // Damage: cut off, or a few bytes swapped for others.
            when (random.nextInt(5)) {
                0 -> bytes = bytes.copyOf(random.nextInt(bytes.size + 1))
                1 -> repeat(1 + random.nextInt(3)) { bytes[random.nextInt(bytes.size)] = "<>&\"'/ =x\u0000\n".toByteArray()[random.nextInt(11)] }
                2 -> repeat(1 + random.nextInt(2)) { bytes[random.nextInt(bytes.size)] = random.nextInt(256).toByte() }
            }
            if (endsInsideATag(bytes)) return@repeat
            quickShows += assertSameBothWays(bytes, "made up guide $round:\n${String(bytes)}\n").quick
        }
        // The comparison means nothing if the quick way never ran.
        assertTrue("only $quickShows shows were read the quick way", quickShows > ROUNDS / 4)
    }
}
