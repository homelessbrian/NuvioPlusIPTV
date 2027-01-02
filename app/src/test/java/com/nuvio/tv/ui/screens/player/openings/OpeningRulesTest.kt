package com.nuvio.tv.ui.screens.player.openings

import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.ui.screens.player.ChapterSkipIntervals
import com.nuvio.tv.ui.screens.player.PlayerChapter
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Basis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpeningRulesTest {
    private fun intro(start: Number, end: Number, provider: String) = SkipInterval(start.toDouble(), end.toDouble(), "intro", provider)
    private fun outro(start: Number, end: Number, provider: String) = SkipInterval(start.toDouble(), end.toDouble(), "outro", provider)

    /** The file's own chapters stay; a community database's times may come from another release. */
    @Test
    fun `the sound goes before the community databases and not before the file's own times`() {
        val sound = intro(200, 290, OpeningRules.SOUND)
        val ending = outro(1301, 1391, OpeningRules.SOUND)
        val credits = outro(1300, 1390, "introdb")
        val recap = SkipInterval(0.0, 60.0, "recap", "introdb")
        assertEquals(listOf(sound, credits), OpeningRules.merged(listOf(sound), listOf(credits)))
        for (provider in listOf("introdb", "aniskip", "animeskip", OpeningRules.SHARED, OpeningRules.ANONYMOUS)) {
            assertEquals(listOf(sound, credits), OpeningRules.merged(listOf(sound), listOf(intro(90, 180, provider), credits)))
        }
        val chapter = intro(201, 291, "chapters")
        assertEquals(listOf(chapter, credits), OpeningRules.merged(listOf(sound), listOf(chapter, credits)))
        // Like an episode only a community database told.
        val unsure = intro(200, 290, OpeningRules.UNSURE)
        assertEquals(listOf(unsure, credits), OpeningRules.merged(listOf(unsure), listOf(credits)))
        assertEquals(listOf(intro(90, 180, "introdb")), OpeningRules.merged(listOf(unsure), listOf(intro(90, 180, "introdb"))))
        assertEquals(listOf(credits), OpeningRules.merged(emptyList(), listOf(credits)))
        assertEquals(listOf(recap, sound, ending), OpeningRules.merged(listOf(ending, sound), listOf(recap)))
        assertEquals(listOf(sound, ending), OpeningRules.merged(listOf(ending, sound), listOf(credits)))
    }

    @Test
    fun `a better time stays`() {
        val kept = intro(100, 190, OpeningRules.KEPT)
        val shared = intro(120, 210, OpeningRules.SHARED)
        assertEquals(listOf(kept), OpeningRules.adding(shared, listOf(kept)))
        assertEquals(listOf(kept), OpeningRules.adding(kept, listOf(shared)))
        assertEquals(listOf(shared), OpeningRules.adding(shared, listOf(intro(90, 180, OpeningRules.ANONYMOUS))))
        val sound = intro(300, 390, OpeningRules.SOUND)
        assertEquals(listOf(sound), OpeningRules.adding(sound, listOf(kept)))
    }

    @Test
    fun `an ending is looked for in the last minutes only`() {
        assertNull(OpeningRules.endingStretch(0.0))
        assertEquals(960.0..1440.0, OpeningRules.endingStretch(1440.0))
        assertEquals(150.0..300.0, OpeningRules.endingStretch(300.0))
    }

    /** Its song plays whole, and the rest of the credits comes after it. */
    @Test
    fun `a film's ending is longer and earlier`() {
        assertEquals(5600.0..6500.0, OpeningRules.endingStretch(6500.0))
        assertNotNull(OpeningRules.ending(HeardOpening(6100.0, 6370.0), 6500.0))
        assertNull(OpeningRules.ending(HeardOpening(5900.0, 6450.0), 6500.0))
    }

    @Test
    fun `only a whole ending measured on this file teaches the next episodes`() {
        fun measured(vararg segments: SkipInterval) = OpeningRules.measuredEnding(segments.toList(), 1340.0)
        assertEquals(HeardOpening(1300.0, 1340.0), measured(intro(60, 90, "chapters"), outro(1300, 1345, "chapters")))
        assertNotNull(measured(outro(1300, 1340, OpeningRules.KEPT)))
        assertNull(measured(outro(1300, 1340, "introdb")))
        assertNull(measured(outro(1300, 1340, OpeningRules.SOUND)))
        assertNull(measured())
        assertNull("credits with a scene in them", measured(outro(1200, 1230, "chapters"), outro(1300, 1340, "chapters")))
    }

    @Test
    fun `a recap is a short part of the first half`() {
        fun told(start: Double, end: Double) = OpeningRules.toldRecap(HeardOpening(start, end), 2400.0, OpeningRules.SHARED)
        assertEquals(SkipInterval(0.0, 58.0, "recap", OpeningRules.SHARED), told(0.0, 58.0))
        assertNull(told(0.0, 400.0))
        assertNull(told(1300.0, 1360.0))
        assertNull(OpeningRules.toldRecap(null, 2400.0, OpeningRules.SHARED))
    }

    @Test
    fun `the size of a whole pack is not the file's`() {
        assertNull(OpeningRules.fileSize(91_109_908_552, 1432.0))
        assertEquals(25_760_000_000, OpeningRules.fileSize(25_760_000_000, 2996.0))
        assertNull(OpeningRules.fileSize(null, 1432.0))
        assertNull(OpeningRules.fileSize(0, 1432.0))
    }

    @Test
    fun `what was heard over a chapter begins and ends with it`() {
        fun chapters(vararg chapters: Triple<Number, Number, String?>): List<SkipInterval> {
            val all = chapters.map { PlayerChapter((it.first.toDouble() * 1000).toLong(), it.third) }
            val end = (chapters.last().second.toDouble() * 1000).toLong()
            return ChapterSkipIntervals.all(all, end)
        }
        val file = chapters(Triple(0, 53, "Chapter 01"), Triple(53, 143, null), Triple(143, 1310, "Chapter 03"), Triple(1310, 1400, "Chapter 04"), Triple(1400, 1430, "Preview"))
        val opening = intro(53.7, 142.3, OpeningRules.SOUND)
        assertEquals(
            listOf(intro(53, 143, OpeningRules.SOUND), outro(1310, 1400, OpeningRules.SOUND)),
            OpeningRules.merged(listOf(opening, outro(1308.5, 1402, OpeningRules.SOUND)), emptyList(), file),
        )
        // Its end may still move.
        val unsure = opening.copy(provider = OpeningRules.UNSURE)
        assertEquals(unsure, OpeningRules.aligned(unsure, file))
        assertEquals("a scene before it belongs to the chapter", opening, OpeningRules.aligned(opening, chapters(Triple(45, 143, "Chapter 01"))))
        val short = intro(60, 75, OpeningRules.SOUND)
        assertEquals(short, OpeningRules.aligned(short, chapters(Triple(57, 78, "Chapter 01"))))
        assertEquals(59.5, OpeningRules.aligned(short, chapters(Triple(59.5, 75.5, "Chapter 01"))).startTime, 0.0)
        for (name in listOf("Recap", "Ending", "Preview", "Post-credits")) assertEquals(name, opening, OpeningRules.aligned(opening, chapters(Triple(53, 143, name))))
        assertEquals(53.0, OpeningRules.aligned(opening, chapters(Triple(53, 143, "OP"))).startTime, 0.0)
    }

    @Test
    fun `which films may be anime`() {
        for (genres in listOf(emptyList(), listOf("Drama", "Animation"), listOf("Animovaný"), listOf("мультфильм"), listOf("アニメ"), listOf("애니메이션"))) {
            assertTrue("$genres", OpeningRules.mayBeAnime(genres))
        }
        assertFalse(OpeningRules.mayBeAnime(listOf("Drama", "Action")))
    }

    @Test
    fun `a theme in the middle of the story is no ending`() {
        assertNull(OpeningRules.ending(HeardOpening(960.0, 1050.0), 1440.0))
        assertEquals(outro(1300, 1390, OpeningRules.SOUND), OpeningRules.ending(HeardOpening(1300.0, 1390.0), 1440.0))
        assertEquals(1440.0, OpeningRules.ending(HeardOpening(1352.0, 1442.0), 1440.0)!!.endTime, 0.0)
        assertNull("longer than any", OpeningRules.ending(HeardOpening(1150.0, 1420.0), 1440.0))
    }

    @Test
    fun `an ending the file itself marks needs no listening`() {
        assertTrue(OpeningRules.hasMarkedEnding(listOf(outro(1300, 1390, "chapters"))))
        assertTrue(OpeningRules.hasMarkedEnding(listOf(outro(1300, 1390, OpeningRules.KEPT))))
        // Those are checked: the song may be somewhere else in this file.
        assertFalse(OpeningRules.hasMarkedEnding(listOf(outro(1300, 1390, "introdb"))))
        assertFalse(OpeningRules.hasMarkedEnding(listOf(outro(1300, 1390, OpeningRules.SHARED), outro(1300, 1390, OpeningRules.SOUND))))
    }

    /** Automatic skipping would take anybody's word for it. */
    @Test
    fun `what somebody told has to be possible`() {
        fun told(start: Number, end: Number, isOpening: Boolean = true) =
            OpeningRules.told(HeardOpening(start.toDouble(), end.toDouble()), isOpening, 1440.0, OpeningRules.SHARED)
        assertEquals(intro(100, 190, OpeningRules.SHARED), told(100, 190))
        assertNull("longer than any", told(0, 200))
        assertNull("shorter than any", told(100, 103))
        assertNull("too late", told(910, 1000))
        assertNull("past the end", told(1400, 1490, isOpening = false))
        assertNull("in the middle", told(500, 590, isOpening = false))
        assertNotNull(told(1300, 1390, isOpening = false))
        assertNull(OpeningRules.told(null, true, 1440.0, OpeningRules.SHARED))
    }

    @Test
    fun `only an opening somebody marked is learned`() {
        assertNull(OpeningRules.marked(listOf(intro(200, 290, OpeningRules.SOUND), intro(200, 290, OpeningRules.UNSURE))))
        assertNull(OpeningRules.marked(listOf(intro(0, 400, "introdb"), intro(0, 2, "introdb"))))
        assertEquals(100.0, OpeningRules.marked(listOf(intro(100, 190, "aniskip")))!!.startTime, 0.0)
    }

    /** The community databases' and other viewers' times are checked a while longer, the file's own aren't. */
    @Test
    fun `how long the opening is listened for`() {
        assertEquals(900.0, OpeningRules.listeningEnd(null), 0.0)
        assertEquals(310.0, OpeningRules.listeningEnd(intro(100, 190, "introdb")), 0.0)
        assertEquals(310.0, OpeningRules.listeningEnd(intro(100, 190, OpeningRules.SHARED)), 0.0)
        assertEquals(190.0, OpeningRules.listeningEnd(intro(100, 190, "chapters")), 0.0)
        assertEquals(190.0, OpeningRules.listeningEnd(intro(100, 190, OpeningRules.KEPT)), 0.0)
    }

    @Test
    fun `the nearest seasons are tried first`() {
        assertEquals(listOf(2, 4, 1, 5, 6), OpeningRules.otherSeasons(3, listOf(0, 1, 1, 2, 3, 3, 4, 5, 6)))
        assertEquals(emptyList<Int>(), OpeningRules.otherSeasons(1, listOf(1, 1)))
        assertEquals(listOf(1), OpeningRules.otherSeasons(2, emptyList()))
        assertEquals(emptyList<Int>(), OpeningRules.otherSeasons(0, listOf(0)))
        assertEquals((2023 downTo 2014).toList(), OpeningRules.otherSeasons(2024, listOf(2024)))
    }

    private val marked = HeardOpening(100.0, 190.0)
    private val near = HeardOpening(104.0, 194.0)
    private val far = HeardOpening(300.0, 390.0)

    @Test
    fun `what the next episodes learn`() {
        fun learned(heard: HeardOpening?, basis: Basis?, isSure: Boolean = false, marked: HeardOpening? = this.marked) =
            OpeningRules.learned(heardEpisode(1, opening = heard), basis, marked, isSure)
        assertEquals("the song itself goes before another release's time", far, learned(far, Basis.KNOWN).opening)
        assertEquals(near, learned(near, Basis.REPEATED).opening)
        assertEquals("a scene played again", marked, learned(far, Basis.REPEATED).opening)
        assertFalse(learned(far, Basis.REPEATED).hasSureOpening)
        assertFalse(learned(null, null).hasSureOpening)
        assertEquals(marked, learned(far, Basis.KNOWN, isSure = true).opening)
        assertTrue(learned(null, null, isSure = true).hasSureOpening)
        assertEquals(far, learned(far, Basis.REPEATED, marked = null).opening)
    }

    /** An opening two episodes told is shown like any other, but stays open until something else says so too. */
    @Test
    fun `what two episodes told is certain once something else agrees`() {
        fun learned(heard: HeardOpening, basis: Basis, marked: HeardOpening? = this.marked, isSure: Boolean = false) =
            OpeningRules.learned(heardEpisode(3, opening = heard).copy(sameIn = listOf(1, 2)), basis, marked, isSure)
        assertFalse(learned(near, Basis.PAIRED, marked = null).isCertain)
        assertTrue(learned(near, Basis.PAIRED, marked = null).hasSureOpening)
        assertTrue(learned(near, Basis.PAIRED).isCertain)
        assertTrue(learned(near, Basis.REPEATED).isCertain)
        assertEquals(far, learned(far, Basis.PAIRED).opening)
        assertFalse(learned(far, Basis.PAIRED).isCertain)
        assertEquals(marked, learned(far, Basis.PAIRED, isSure = true).opening)
        assertTrue(learned(far, Basis.PAIRED, isSure = true).isCertain)
    }

    /** The viewer held the button: the next source that has the segment takes its place, and the same times don't come back. */
    @Test
    fun `what doesn't fit gives its place to the next source`() {
        val sound = intro(200, 290, OpeningRules.SOUND)
        val database = intro(90, 180, "introdb")
        val credits = outro(1300, 1390, "introdb")
        fun segments(wrong: List<SkipInterval>, sounds: List<SkipInterval> = listOf(sound), others: List<SkipInterval> = listOf(database, credits)) =
            OpeningRules.without(wrong) { isRefused -> OpeningRules.merged(sounds.filterNot(isRefused), others.filterNot(isRefused)) }
        assertEquals(listOf(sound, credits), segments(emptyList()))
        assertEquals(listOf(database, credits), segments(listOf(sound)))
        assertEquals("the same time by another source", listOf(credits), segments(listOf(sound), others = listOf(intro(201, 291, "introdb"), credits)))
        assertEquals(listOf(credits), segments(listOf(sound, database)))
        assertEquals("an ending at that place is something else", listOf(sound, credits), segments(listOf(outro(200, 290, OpeningRules.SOUND))))
        val better = intro(250, 340, OpeningRules.SOUND)
        assertEquals("found somewhere else", listOf(better, credits), segments(listOf(sound), sounds = listOf(better)))
        // What is taken out by its times after all sources were put together is gone as well.
        assertEquals(listOf(credits), OpeningRules.without(listOf(sound)) { listOf(sound, credits) })
    }
}
