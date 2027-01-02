package com.nuvio.tv.ui.screens.player.openings

import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Basis
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Finding
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Hit
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun heardEpisode(number: Int, from: Double = 0.0, to: Double = 600.0, opening: HeardOpening? = null) =
    HeardEpisode(number, listOf(HeardEpisode.Piece(from, to - from, "AQ==")), opening)

class OpeningMatcherTest {
    /** Seconds [from]..[to] of this episode sound like the other one, [shift] later. */
    private class Same(val from: Double, val to: Double, val shift: Double, val episode: Int = 0) {
        constructor(from: Int, to: Int, shift: Number, episode: Int = 0) : this(from.toDouble(), to.toDouble(), shift.toDouble(), episode)

        /** Enough of it is in the window that begins at [time]. */
        fun isIn(time: Double) = time >= from - (OpeningMatcher.WINDOW - OpeningMatcher.OVERLAP) && time <= to - OpeningMatcher.OVERLAP
        fun strength(time: Double) = (min(time + OpeningMatcher.WINDOW, to) - max(time, from)) / OpeningMatcher.WINDOW
    }

    private class Told(val at: Double, val finding: Finding)

    private fun OpeningMatcher.listen(vararg same: Same, from: Int = 0, to: Int = 400): List<Told> = (from..to).mapNotNull { second ->
        val time = second.toDouble()
        add(time, same.filter { it.isIn(time) }.map { Hit(it.episode, time - it.shift, it.strength(time)) })?.let { Told(time, it) }
    }

    private fun List<Told>.openings() = map { it.finding.opening }
    private fun List<Told>.bases() = map { it.finding.basis }
    private fun opening(start: Number, end: Number) = HeardOpening(start.toDouble(), end.toDouble())
    private fun assertTimes(start: Double, end: Double, opening: HeardOpening?, off: Double = 1.0) {
        assertEquals(start, opening!!.start, off)
        assertEquals(end, opening.end, off)
    }

    // An opening the season knows, or two episodes tell

    @Test
    fun `a known opening is found within seconds with its whole length`() {
        val found = OpeningMatcher(listOf(heardEpisode(1, opening = opening(100, 190)))).listen(Same(200, 290, 100))
        assertEquals(listOf(opening(200, 290)), found.openings())
        assertEquals(Basis.KNOWN, found.single().finding.basis)
        assertTrue(found.single().at <= 204)
    }

    @Test
    fun `a recap in both episodes is not their known opening`() {
        assertTrue(OpeningMatcher(listOf(heardEpisode(1, opening = opening(100, 190)))).listen(Same(12, 41, 0), to = 60).isEmpty())
    }

    @Test
    fun `two episodes tell their opening together`() {
        val found = OpeningMatcher(listOf(heardEpisode(1))).listen(Same(200, 290, 100)).single().finding
        assertEquals(Basis.REPEATED, found.basis)
        assertTimes(200.0, 290.0, found.opening)
        assertTimes(100.0, 190.0, found.taught)
    }

    @Test
    fun `an opening at the very start counts though the sound arrives late`() {
        val other = listOf(heardEpisode(1, from = 4.0))
        // Both begin with it.
        var found = OpeningMatcher(other).listen(Same(4, 90, 0), from = 4).first().finding
        assertTimes(0.0, 90.0, found.opening)
        // Only the other one does; its first seconds were not heard.
        found = OpeningMatcher(other).listen(Same(54, 140, 50), from = 4).first().finding
        assertEquals(50.0, found.opening.start, 0.0)
        assertEquals(0.0, found.taught!!.start, 0.0)
        // Only this one does.
        found = OpeningMatcher(other).listen(Same(4, 90, -100), from = 4).first().finding
        assertEquals(0.0, found.opening.start, 0.0)
        assertEquals(100.0, found.taught!!.start, 0.0)
    }

    /** A real title sequence of 65 s is 3.3 s longer in the middle in the next episode. */
    @Test
    fun `an opening with a longer middle ends later`() {
        val known = heardEpisode(1, opening = opening(75, 141))
        val parts = arrayOf(Same(94, 118, 14.5), Same(128, 159, 17.8))
        var found = OpeningMatcher(listOf(known)).listen(*parts)
        assertEquals(listOf(opening(89.5, 155.5), opening(89.5, 158.8)), found.openings())
        assertEquals(listOf(false, true), found.map { it.finding.isCorrection })
        // Two episodes told it: both parts together prove it, and it stays where it is.
        found = OpeningMatcher(listOf(known.copy(sameIn = listOf(1, 2)))).listen(*parts)
        assertEquals(listOf(Basis.PAIRED, Basis.PAIRED, Basis.KNOWN), found.bases())
        assertEquals(opening(89.5, 158.8), found.last().finding.opening)
        // A shorter middle.
        found = OpeningMatcher(listOf(known)).listen(Same(91, 118, 14.5), Same(121, 149, 8.5))
        assertEquals(opening(89.5, 149.5), found.last().finding.opening)
    }

    /** Without it, only the second part would be long enough, and the button would come in the middle. */
    @Test
    fun `two episodes tell an opening with another middle`() {
        fun listen(vararg same: Same, to: Int = 400) = OpeningMatcher(listOf(heardEpisode(1))).listen(*same, to = to)
        var found = listen(Same(94, 118, 14.5), Same(128, 159, 17.8))
        assertTimes(94.0, 159.0, found.single().finding.opening)
        assertTimes(79.5, 141.2, found.single().finding.taught)
        // The first part is long enough on its own, but its end isn't the opening's: the rest is waited for.
        found = listen(Same(52, 101, 10), Same(106, 161, 14))
        assertEquals(listOf(opening(52, 161)), found.openings())
        assertFalse(found.single().finding.isCorrection)
        // Where the middle is so long that nobody can know of the rest, the end is put right.
        found = listen(Same(52, 101, 10), Same(114, 161, 13))
        assertEquals(listOf(opening(52, 101), opening(52, 161)), found.openings())
        assertEquals(listOf(false, true), found.map { it.finding.isCorrection })
        // Music of the story right after it is no part of it, and neither is what makes it too long.
        assertEquals(listOf(opening(52, 131)), listen(Same(52, 131, 10), Same(135, 137, 12)).openings())
        assertEquals(opening(52, 141), listen(Same(52, 141, 10), Same(145, 351, 12), to = 500).first().finding.opening)
        // A few seconds of a recap before it, or two scenes far apart, are no part of it.
        assertEquals(listOf(opening(44, 101)), listen(Same(22, 31, 5), Same(44, 101, 9)).openings())
        assertTrue(listen(Same(22, 46, 5), Same(72, 96, 9)).isEmpty())
    }

    @Test
    fun `a third episode proves an opening without delaying the button`() {
        val pair = heardEpisode(1, opening = opening(100, 190)).copy(sameIn = listOf(1, 2))
        val found = OpeningMatcher(listOf(pair)).listen(Same(200, 290, 100))
        assertEquals(listOf(Basis.PAIRED, Basis.KNOWN), found.bases())
        assertEquals(List(2) { opening(200, 290) }, found.openings())
        assertTrue(found[0].at <= 204 && found[1].at <= 230)
        // Ten seconds of the same music prove nothing, and most of a short opening does.
        assertEquals(listOf(Basis.PAIRED), OpeningMatcher(listOf(pair)).listen(Same(242, 252, 100)).bases())
        val short = pair.copy(opening = opening(100, 130))
        assertEquals(listOf(Basis.PAIRED, Basis.KNOWN), OpeningMatcher(listOf(short)).listen(Same(200, 230, 100)).bases())
    }

    /** The other episode has the refrain twice, so the opening sounds like two places of it at once. */
    @Test
    fun `a refrain moves no end`() {
        val found = OpeningMatcher(listOf(heardEpisode(1, opening = opening(100, 190))))
            .listen(Same(200, 290, 100), Same(220, 231, 88), Same(234, 246, 112))
        assertEquals(opening(200, 290), found.first().finding.opening)
        assertFalse(found.any { it.finding.isCorrection })
    }

    /** As a real song was recognized: its motifs come back, and none of them is the part before the middle. */
    @Test
    fun `motifs that come back are not the part before the middle`() {
        val parts = arrayOf(Same(67, 100, 25), Same(77, 81, -40.91), Same(88, 89, 34.42), Same(105, 156, 28.98), Same(147, 151, 94.9))
        var found = OpeningMatcher(listOf(heardEpisode(1, opening = opening(42, 127)))).listen(*parts).filter { it.finding.opening.start == 67.0 }
        assertEquals(listOf(false, true), found.map { it.finding.isCorrection })
        assertEquals(156.0, found.last().finding.opening.end, 0.1)
        found = OpeningMatcher(listOf(heardEpisode(1))).listen(*parts)
        assertEquals(listOf(opening(67, 156)), found.openings())
    }

    /** As the night's shows had it: a beat that is alike, wind, and a scene told again. */
    @Test
    fun `what agrees a little is no opening`() {
        fun listen(strength: Double, shift: Double, other: HeardEpisode = heardEpisode(1, to = 2_000.0)) =
            OpeningMatcher(listOf(other)).let { matcher ->
                (0..1_300).mapNotNull { matcher.add(it.toDouble(), if (it in 1_200..1_260) listOf(Hit(0, it - shift, strength)) else emptyList()) }
            }
        assertEquals(1, listen(0.5, shift = 100.0).size)
        assertTrue(listen(0.06, shift = 100.0).isEmpty())
        assertTrue("known, but not here", listen(0.06, 100.0, heardEpisode(1, to = 2_000.0, opening = opening(1_100, 1_160))).isEmpty())
        val early = OpeningMatcher(listOf(heardEpisode(1, to = 2_000.0)))
        assertTrue("a recap of a later scene", early.listen(Same(20, 80, -780), to = 100).isEmpty())
    }

    /** The edge windows are only partly in it, and agree that much less. */
    @Test
    fun `the edges are told by how much agrees there`() {
        for (off in listOf(0.0, 0.3, 0.5, 0.8)) {
            val found = OpeningMatcher(listOf(heardEpisode(1))).listen(Same(200 + off, 290 - off, 100.0)).single().finding
            assertTimes(200 + off, 290 - off, found.opening, off = 0.35)
        }
    }

    @Test
    fun `an ending goes on until both episodes are over`() {
        val other = heardEpisode(1, 1_000.0, 1_400.0)
        fun heard(other: HeardEpisode) = OpeningMatcher(listOf(other)).let { matcher ->
            matcher.listen(Same(1_450, 1_500, 100), from = 1_100, to = 1_497) to matcher.finish()
        }
        assertEquals("somebody left there", emptyList<Finding>(), heard(other).second)
        val (before, after) = heard(other.copy(duration = 1_400.0))
        assertTrue(before.isEmpty())
        assertTimes(1_450.0, 1_500.0, after.single().opening)
        assertTimes(1_350.0, 1_400.0, after.single().taught)
    }

    /** A film plays at 24 frames a second here and at 25 there. */
    @Test
    fun `an opening at another speed ends where it does`() {
        val speed = 25 * 1001 / 24_000.0
        val matcher = OpeningMatcher(listOf(heardEpisode(1, opening = opening(100, 190))))
        val found = (0..400).mapNotNull { second ->
            val there = 100 + (second - 200) * speed
            matcher.add(second.toDouble(), if (there in 98.0..189.0) listOf(Hit(0, there, 0.8, speed)) else emptyList())
        }
        assertTimes(200.0, 200 + 90 / speed, found.last().opening, off = 0.3)
    }

    @Test
    fun `what is too short or too long is no opening`() {
        assertTrue(OpeningMatcher(listOf(heardEpisode(1))).listen(Same(52, 71, 0)).isEmpty())
        assertTrue(OpeningMatcher(listOf(heardEpisode(1))).listen(Same(0, 400, 0), to = 500).isEmpty())
    }

    @Test
    fun `an opening heard from its middle teaches nothing`() {
        assertTrue(OpeningMatcher(listOf(heardEpisode(1))).listen(Same(230, 290, 100), from = 230).isEmpty())
        // The other one was skipped by hand after 40 s, so its sound ends inside the opening.
        assertTrue(OpeningMatcher(listOf(heardEpisode(1, to = 140.0))).listen(Same(200, 240, 100)).isEmpty())
        // A seek ends what was going on.
        val matcher = OpeningMatcher(listOf(heardEpisode(1)))
        assertTrue(matcher.listen(Same(200, 290, 100), to = 240).isEmpty())
        matcher.gap()
        assertTrue(matcher.listen(Same(200, 290, 100), from = 285).isEmpty())
    }

    // Another season's

    private fun ofAnotherSeason(from: Number = 100, to: Number = 190, episode: Int = 1) =
        heardEpisode(episode, opening = opening(from, to)).copy(isOfAnotherSeason = true)

    @Test
    fun `another season's opening is offered at once and known when it is over`() {
        val found = OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(200, 290, 100))
        assertEquals(listOf(Basis.GUESSED, Basis.INHERITED), found.bases())
        assertEquals(List(2) { opening(200, 290) }, found.openings())
        assertTrue(found.first().at <= 206 && found.last().at > 288)
        assertTrue(found.all { it.finding.taught == null })
        // Its last seconds are too quiet to be recognized.
        assertEquals(found.last().finding, OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(200, 286, 100)).last().finding)
    }

    @Test
    fun `a shorter cut of another season's opening ends where it ends here`() {
        // Its first 50 seconds.
        var found = OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(200, 250, 100))
        assertEquals("not told to others", listOf(Basis.GUESSED, Basis.GUESSED), found.bases())
        assertTimes(200.0, 250.0, found.last().finding.opening)
        assertTrue(found.last().finding.isCorrection)
        // And its last 50.
        found = OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(240, 290, 100))
        assertEquals(listOf(Basis.GUESSED, Basis.GUESSED), found.bases())
        assertTimes(240.0, 290.0, found.first().finding.opening)
        assertEquals(found.first().finding.opening, found.last().finding.opening)
        // As short as a title card.
        assertEquals(208.0, OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(200, 208, 100)).last().finding.opening.end, 1.0)
        // A few bars from its middle only play in a scene.
        assertTrue(OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(232, 246, 100)).isEmpty())
    }

    @Test
    fun `another season's opening without its middle ends with its last part`() {
        // Its first 20 seconds and its last 20.
        val found = OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(200, 220, 100), Same(221, 240, 50))
        assertEquals(Basis.INHERITED, found.last().finding.basis)
        assertEquals(opening(200, 240), found.last().finding.opening)
    }

    @Test
    fun `another season's opening with a longer middle`() {
        // 40 s, then 5 s more than there, then the rest.
        val found = OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(200, 239, 100), Same(250, 295, 105))
        assertEquals(Basis.GUESSED, found.first().finding.basis)
        assertEquals(Basis.INHERITED, found.last().finding.basis)
        assertEquals(opening(200, 295), found.last().finding.opening)
    }

    @Test
    fun `another season's opening at another speed`() {
        // The picture runs 4 % faster here, as on European discs.
        val matcher = OpeningMatcher(listOf(ofAnotherSeason()))
        val found = (0..400).mapNotNull { second ->
            matcher.add(second.toDouble(), if (second in 200..284) listOf(Hit(0, 100 + (second - 200) * 1.0427)) else emptyList())
        }
        assertEquals(Basis.INHERITED, found.last().basis)
        assertTimes(200.0, 286.3, found.last().opening, off = 0.5)
    }

    @Test
    fun `somebody talks over another season's opening`() {
        val found = OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(200, 231, 100), Same(242, 283, 100))
        assertEquals("it seemed over, and then it went on", listOf(290.0, 231.0, 290.0, 290.0), found.openings().map { it.end })
        assertEquals(Basis.INHERITED, found.last().finding.basis)
    }

    @Test
    fun `a seek leaves another season's opening as it was`() {
        val matcher = OpeningMatcher(listOf(ofAnotherSeason()))
        val found = matcher.listen(Same(200, 290, 100), to = 230).toMutableList()
        matcher.gap()
        found += matcher.listen(from = 320, to = 340)
        assertEquals("nobody heard where it ends", listOf(opening(200, 290)), found.openings())
    }

    @Test
    fun `the season that plays more of the opening tells its end`() {
        // One season has only its first 10 seconds.
        val found = OpeningMatcher(listOf(ofAnotherSeason(50, 60, episode = 2), ofAnotherSeason()))
            .listen(Same(200, 210, 150), Same(200, 290, 100, episode = 1))
        assertEquals(opening(200, 290), found.last().finding.opening)
        assertEquals(1, found.count { it.finding.basis == Basis.INHERITED })
    }

    @Test
    fun `what is around another season's opening is no part of it`() {
        // The same logo plays before it, and the same jingle after it.
        val found = OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(182, 290, 100))
        assertEquals(List(2) { opening(200, 290) }, found.openings())
        assertTrue("the logo tells nothing", found.first().at >= 202)
        assertTrue(OpeningMatcher(listOf(ofAnotherSeason())).listen(Same(300, 341, 100)).isEmpty())
    }

    @Test
    fun `another season's opening is heard as far as it goes here`() {
        val opening = opening(200, 290)
        val matcher = OpeningMatcher(listOf(ofAnotherSeason()))
        assertNull(matcher.heardEnd(opening))
        matcher.listen(Same(200, 250, 100), to = 231)
        assertEquals(232.0, matcher.heardEnd(opening)!!, 1.0)
        matcher.listen(Same(200, 250, 100), from = 232, to = 253)
        assertEquals("nothing of it comes any more", 250.0, matcher.heardEnd(opening)!!, 1.0)
        matcher.listen(from = 254, to = 260)
        assertEquals("it is over, and its end was put right", Double.POSITIVE_INFINITY, matcher.heardEnd(opening)!!, 0.0)
    }

    // The next episode after one that has its opening from another season, which plays only its first minute

    private fun inherited(to: Double = 600.0) = heardEpisode(1, to = to, opening = opening(100, 160)).copy(isInherited = true)

    @Test
    fun `the next episode tells that this season plays more of the opening`() {
        var found = OpeningMatcher(listOf(inherited())).listen(Same(200, 290, 100))
        assertEquals(listOf(Basis.INHERITED, Basis.KNOWN), found.bases())
        assertTrue("the button doesn't wait for it", found.first().at <= 204)
        assertEquals(listOf(opening(200, 260), opening(200, 290)), found.openings())
        assertEquals(opening(100, 190), found.last().finding.taught)
        // More before it.
        found = OpeningMatcher(listOf(inherited())).listen(Same(180, 260, 100))
        assertEquals(opening(180, 260), found.last().finding.opening)
        // Whether all of it was heard before a skip or not, the rest plays after it.
        val matcher = OpeningMatcher(listOf(inherited()))
        matcher.listen(Same(200, 290, 100), to = 230)
        matcher.gap()
        found = matcher.listen(Same(200, 290, 100), from = 260)
        assertEquals(opening(200, 290), found.last().finding.opening)
        assertEquals(Basis.KNOWN, found.last().finding.basis)
    }

    @Test
    fun `the next episode tells that another season's opening is all of it`() {
        val found = OpeningMatcher(listOf(inherited())).listen(Same(200, 260, 100))
        assertEquals(listOf(Basis.INHERITED, Basis.KNOWN), found.bases())
        assertEquals(List(2) { opening(200, 260) }, found.openings())
        assertEquals(opening(100, 160), found.last().finding.taught)
        // Nobody heard how the first episode goes on, or this one was heard only up to the middle.
        assertEquals(listOf(Basis.INHERITED), OpeningMatcher(listOf(inherited(to = 161.0))).listen(Same(200, 260, 100)).bases())
        assertEquals(listOf(Basis.INHERITED), OpeningMatcher(listOf(inherited())).listen(Same(200, 231, 100)).bases())
        // A scene both episodes play is no opening, and what is right before it in another place no part of it.
        assertTrue(OpeningMatcher(listOf(inherited())).listen(Same(302, 381, 20), to = 500).isEmpty())
        val recap = OpeningMatcher(listOf(inherited())).listen(Same(182, 195, 110), Same(200, 260, 100))
        assertTrue(recap.openings().all { it == opening(200, 260) })
        // Nor does it keep the longer end from being heard.
        val longer = OpeningMatcher(listOf(inherited())).listen(Same(160, 195, 95), Same(200, 290, 100))
        assertEquals(opening(200, 290), longer.last().finding.opening)
    }

    /** An add-on that numbers the anime's second half from one. */
    @Test
    fun `a song of other episodes is worth less than the episode's own`() {
        val song = heardEpisode(0, 0.0, 40.0, opening(0, 40))
        val other = song.copy(isOfOtherEpisodes = true)
        val found = OpeningMatcher(listOf(other)).listen(Same(10, 50, 10), to = 100).single().finding
        assertEquals(Basis.PAIRED, found.basis)
        assertTrue(found.isOfOtherEpisodes)
        val both = OpeningMatcher(listOf(other, song)).listen(Same(10, 50, 10), Same(10, 50, 10, episode = 1), to = 100).last().finding
        assertEquals(Basis.KNOWN, both.basis)
        assertFalse(both.isOfOtherEpisodes)
    }

    /** All of it wouldn't fit before that. */
    @Test
    fun `a few notes of the opening in the first scene don't make it begin there`() {
        val known = listOf(heardEpisode(1, opening = opening(0, 90)))
        val matcher = OpeningMatcher(known)
        assertTrue(matcher.listen(Same(15, 23, -45), to = 30).isEmpty())
        assertEquals(opening(53, 143), matcher.listen(Same(53, 143, 53), from = 31, to = 160).first().finding.opening)
        // The sound may just have come a little late.
        assertEquals(opening(0, 86), OpeningMatcher(known).listen(Same(0, 12, -4), to = 40).first().finding.opening)
    }

    @Test
    fun `a scene both episodes have before the opening isn't the opening`() {
        val known = listOf(heardEpisode(4, 480.0, 600.0, HeardOpening(526.27, 586.77)))
        assertTrue("it ends where the opening begins there", OpeningMatcher(known).listen(Same(280.0, 327.0, -200.29), from = 280, to = 330).isEmpty())
        assertTrue("and fades out in it", OpeningMatcher(known).listen(Same(280.0, 336.0, -200.29), from = 280, to = 340).isEmpty())
        assertTimes(325.98, 386.48, OpeningMatcher(known).listen(Same(280.0, 377.0, -200.29), from = 280, to = 380).first().finding.opening, off = 0.1)
        assertTimes(325.98, 386.48, OpeningMatcher(known).listen(Same(325.0, 332.0, -200.29), from = 320, to = 335).first().finding.opening, off = 0.1)
    }

    /** Every episode closes with the same jingle, and the credits before it can be longer or shorter. */
    @Test
    fun `an ending is told by its beginning only`() {
        val known = listOf(heardEpisode(1, 1300.0, 1340.0, opening(1300, 1340)).copy(isToldByBeginning = true))
        assertTrue(OpeningMatcher(known).listen(Same(1430, 1442, 100), from = 1350, to = 1500).isEmpty())
        assertEquals(opening(1400, 1440), OpeningMatcher(known).listen(Same(1405, 1442, 100), from = 1350, to = 1500).single().finding.opening)
    }

    /** The first card comes seven seconds into the song, and the other episode knows the ending from the card. */
    @Test
    fun `an ending is found where its music began before the first card`() {
        val known = listOf(heardEpisode(1, 1280.0, 1390.0, opening(1300, 1385)).copy(isToldByBeginning = true))
        fun found(strength: Double) = OpeningMatcher(known).let { matcher ->
            (1380..1500).mapNotNull { second ->
                val time = second.toDouble()
                matcher.add(time, if (second in 1393..1485) listOf(Hit(0, time - 100, strength)) else emptyList())
            }
        }
        val finding = found(0.6).single()
        assertEquals(opening(1400, 1485), finding.opening)
        assertEquals(Basis.KNOWN, finding.basis)
        assertTrue("the same beat under a scene agrees less", found(0.24).isEmpty())
    }

    @Test
    fun `a recap is where the same seconds of it are`() {
        fun RecapMatcher.listen(from: Int, to: Int, shift: Double) =
            (from..to).firstNotNullOfOrNull { add(it.toDouble(), listOf(Hit(0, it - shift))) }
        val sound = heardEpisode(2, 0.0, 120.0, opening(20, 70))
        assertEquals(opening(32, 82), RecapMatcher(listOf(sound)).listen(40, 50, 12.0))
        assertNull("what is around it says nothing", RecapMatcher(listOf(sound)).listen(83, 120, 12.0))
        assertNull("too little of it", RecapMatcher(listOf(sound)).listen(40, 42, 12.0))
    }
}
