package com.nuvio.tv.ui.screens.player.openings

import com.nuvio.tv.themeprint.Themeprint
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Basis
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** With real sound, so only where the library is built for the machine the tests run on. */
class OpeningListenerTest {
    @Before
    fun libraryIsHere() = assumeTrue(Themeprint.isAvailable)

    /** Notes that never repeat, the same for the same seed. */
    private fun melody(seconds: Int, seed: Long, notes: Int = 8): FloatArray {
        var state = seed
        fun next(limit: Int): Int {
            state = state * 6_364_136_223_846_793_005 + 1_442_695_040_888_963_407
            return ((state ushr 33) % limit).toInt()
        }
        val note = Themeprint.SAMPLE_RATE / notes
        val samples = FloatArray(seconds * Themeprint.SAMPLE_RATE)
        for (start in samples.indices step note) repeat(4) {
            val frequency = 200 * 2.0.pow(next(4_800) / 1_200.0)
            for (index in start until min(start + note, samples.size)) {
                val time = (index - start).toDouble() / Themeprint.SAMPLE_RATE
                samples[index] += (0.15 * exp(-6 * time) * sin(2 * PI * frequency * time)).toFloat()
            }
        }
        return samples
    }

    private fun OpeningListener.play(sound: FloatArray, from: Int = 0, to: Int = Int.MAX_VALUE) {
        var at = from * Themeprint.SAMPLE_RATE
        val end = min(sound.size.toLong(), to.toLong() * Themeprint.SAMPLE_RATE).toInt()
        while (at < end) {
            val part = sound.copyOfRange(at, min(at + 1_600, end))
            hear(part, part.size, at.toDouble() / Themeprint.SAMPLE_RATE)
            at += part.size
        }
    }

    private fun listen(episode: Int, others: List<HeardEpisode>, sound: FloatArray, onFound: (HeardOpening, Basis) -> Unit = { _, _ -> }) =
        OpeningListener(episode, onFound).apply {
            add(others)
            play(sound)
        }

    private fun assertTimes(start: Double, end: Double, opening: HeardOpening?, off: Double = 1.5) {
        assertEquals(start, opening!!.start, off)
        assertEquals(end, opening.end, off)
    }

    @Test
    fun `three episodes tell their opening`() {
        val song = melody(40, 7)
        val second = melody(35, 3) + FloatArray(song.size) { song[it] * 0.6f } + melody(20, 4)
        val third = melody(10, 5) + song + melody(10, 6)
        val one = listen(1, emptyList(), melody(20, 1) + song + melody(20, 2)) { _, _ -> fail("nothing to compare with") }
        assertNull(one.heard().opening)
        var season = OpeningSoundStore.merged(emptyList(), one.heard(), one.taught)

        val two = listen(2, season, second)
        assertEquals(Basis.REPEATED, two.basis)
        assertTimes(35.0, 75.0, two.heard().opening)
        season = OpeningSoundStore.merged(season, two.heard(), two.taught)
        assertTimes(20.0, 60.0, season.first().opening)
        assertEquals("only two so far", List(2) { listOf(1, 2) }, season.map { it.sameIn })
        assertEquals("one of them again is no third episode", Basis.PAIRED, listen(2, season.filter { it.episode == 1 }, second).basis)

        val three = listen(3, season, third)
        assertEquals(setOf(1, 2, 3), three.agreeing)
        assertTrue(three.heard().isCertain)
        assertTimes(10.0, 50.0, three.heard().opening)
        assertTrue(OpeningSoundStore.merged(season, three.heard(), emptyMap(), three.agreeing).all { it.isCertain })
        // Ten seconds of the opening are enough for the button, but they prove nothing yet.
        val short = OpeningListener(3) { _, _ -> }
        short.add(season)
        short.play(third, to = 20)
        assertTimes(10.0, 50.0, short.heard().opening)
        assertEquals(listOf(1, 2), short.heard().sameIn)
    }

    /** The next episode has a middle that is 4 s longer, as real title sequences do. */
    @Test
    fun `a longer middle is heard to the end`() {
        val a = melody(30, 7)
        val b = melody(32, 9)
        val known = listen(1, emptyList(), melody(20, 1) + a + melody(4, 2) + b + melody(10, 3)).heard().copy(opening = HeardOpening(20.0, 86.0))
        val sound = melody(35, 4) + a + melody(8, 5) + b + melody(20, 6)
        val ends = mutableListOf<Double>()
        assertTimes(35.0, 105.0, listen(2, listOf(known), sound) { opening, _ -> ends += opening.end }.heard().opening, off = 0.5)
        assertEquals("the button doesn't wait for it", listOf(101.0, 105.0), ends.map { Math.round(it).toDouble() })
        // The same when nobody knows it yet.
        assertTimes(35.0, 105.0, listen(2, listOf(known.copy(opening = null)), sound).heard().opening)
    }

    /** The sound is ahead of the picture, so an opening is often downloaded after it was heard. */
    @Test
    fun `an opening is recognized in what was heard before`() {
        val song = melody(40, 7)
        val known = listen(1, emptyList(), melody(20, 1) + song + melody(20, 2)).heard().copy(opening = HeardOpening(20.0, 60.0))
        val late = listen(2, emptyList(), melody(35, 3) + song + melody(20, 4))
        assertNull(late.basis)
        late.add(listOf(known))
        assertEquals(Basis.KNOWN, late.basis)
        assertTimes(35.0, 75.0, late.heard().opening, off = 0.5)
    }

    /** A skip inside what was heard ahead goes on with the same sound. */
    @Test
    fun `a step back into what was heard is no gap`() {
        val song = melody(40, 7)
        val sound = melody(35, 3) + song + melody(20, 4)
        val known = listen(1, emptyList(), melody(20, 1) + song + melody(20, 2)).heard()
        val listener = OpeningListener(2) { _, _ -> }
        listener.add(listOf(known))
        listener.play(sound, to = 60)
        listener.play(sound, from = 50)
        assertTimes(35.0, 75.0, listener.heard().opening)
        assertEquals(sound.size.toDouble() / Themeprint.SAMPLE_RATE, listener.heard().seconds, 0.01)
    }

    /** Somebody looking for where a song begins jumps back again and again, and hears the same each time. */
    @Test
    fun `what was heard again is kept once`() {
        val sound = melody(240, 7)
        val listener = OpeningListener(1) { _, _ -> }
        for ((from, to) in listOf(60 to 240, 40 to 200, 30 to 190, 20 to 190)) listener.play(sound, from, to)
        val heard = listener.heard()
        assertTrue(heard.covers(20.0, 239.0))
        assertEquals(listOf(20.0, 60.0, 120.0, 180.0), heard.pieces.map { it.start })
    }

    /** A song can play in a scene as well, and the first seconds of it say little about how well it agrees. */
    @Test
    fun `the same song later doesn't take its place`() {
        val song = melody(40, 7)
        val known = listen(1, emptyList(), melody(20, 1) + song + melody(20, 2)).heard().copy(opening = HeardOpening(20.0, 60.0))
        val loud = melody(10, 11)
        val first = FloatArray(song.size) { song[it] + if (it < loud.size) 4f * loud[it] else 0f }
        val listener = listen(2, listOf(known), melody(35, 3) + first + melody(30, 4) + song + melody(20, 5))
        assertEquals(Basis.KNOWN, listener.basis)
        assertTimes(35.0, 75.0, listener.heard().opening)
    }

    /** What is sent is the opening's part of the episode, and another device knows it by that. */
    @Test
    fun `an opening's fingerprint goes to another device`() {
        val song = melody(40, 7)
        // Longer than one piece.
        val heard = listen(1, emptyList(), melody(35, 1) + song + melody(20, 2)).heard().copy(opening = HeardOpening(35.0, 75.0))
        assertEquals(2, heard.pieces.size)
        val there = OpeningContribution.learned(heard)!!
        val other = listen(4, listOf(there), melody(12, 8) + song + melody(20, 9))
        assertEquals(Basis.KNOWN, other.basis)
        assertTimes(12.0, 52.0, other.heard().opening, off = 0.5)
        assertNull("not all of it was heard", OpeningContribution.learned(heard.copy(pieces = heard.pieces.take(1))))
    }

    @Test
    fun `a new season's first episode knows the opening of the last one`() {
        val song = melody(60, 7)
        val last = listen(8, emptyList(), melody(20, 1) + song + melody(20, 2)).heard()
            .copy(opening = HeardOpening(20.0, 80.0), isOfAnotherSeason = true)
        val bases = mutableListOf<Basis>()
        val first = listen(1, listOf(last), melody(35, 3) + song + melody(20, 4)) { _, basis -> bases += basis }
        assertEquals(listOf(Basis.GUESSED, Basis.INHERITED), bases)
        assertTimes(35.0, 95.0, first.heard().opening, off = 0.5)
        // This season has a shorter cut of it.
        val short = listen(1, listOf(last), melody(35, 3) + song.copyOf(40 * Themeprint.SAMPLE_RATE) + melody(30, 4))
        assertEquals(Basis.GUESSED, short.basis)
        assertTimes(35.0, 75.0, short.heard().opening)
    }

    @Test
    fun `a recap is found in another release`() {
        val recap = melody(40, 7)
        val story = melody(30, 8)
        val sound = listen(2, emptyList(), recap + story).heard().recap(HeardOpening(0.0, 40.0))!!
        assertNull("never heard", listen(2, emptyList(), recap + story).heard().recap(HeardOpening(300.0, 340.0)))
        fun recaps(episode: Int, played: FloatArray, isLate: Boolean = false): List<HeardOpening> {
            val found = mutableListOf<HeardOpening>()
            val listener = OpeningListener(episode) { _, _ -> }
            if (!isLate) listener.listenForRecap(listOf(sound)) { found += it }
            listener.play(played)
            if (isLate) listener.listenForRecap(listOf(sound)) { found += it }
            listener.close()
            return found
        }
        assertTimes(12.0, 52.0, recaps(2, melody(12, 1) + recap.copyOf(12 * Themeprint.SAMPLE_RATE)).single())
        // The sound came from the database only after it was played.
        assertTimes(12.0, 52.0, recaps(2, melody(12, 1) + recap + story, isLate = true).single())
        assertTrue("another episode has another one", recaps(3, melody(40, 11) + story).isEmpty())
    }

    @Test
    fun `a song of other episodes is known as one until it is forgotten`() {
        fun song(seed: Long) = listen(0, emptyList(), melody(30, seed)).heard().copy(opening = HeardOpening(0.0, 30.0))
        val songs = listOf(song(31).copy(isOfOtherEpisodes = true), song(41))
        val first = listen(1, songs, melody(5, 1) + melody(30, 31) + melody(5, 2))
        assertEquals(Basis.PAIRED, first.basis)
        assertTrue(first.isOfOtherEpisodes)
        first.forgetOpening()
        assertTrue(!first.isOfOtherEpisodes)
        val second = listen(2, songs, melody(5, 3) + melody(30, 41) + melody(5, 4))
        assertEquals(Basis.KNOWN, second.basis)
        assertTrue(!second.isOfOtherEpisodes)
    }

    /** At 25 frames a second instead of 23.976 everything is faster and higher. */
    @Test
    fun `a release that plays faster has the same opening`() {
        val song = melody(40, 7)
        fun FloatArray.at(speed: Double) = FloatArray((size / speed).toInt() - 1) { index ->
            val place = index * speed
            val before = place.toInt()
            (this[before] + (this[before + 1] - this[before]) * (place - before)).toFloat()
        }
        val speed = 25 * 1001 / 24_000.0
        val first = melody(20, 1) + song + melody(20, 2)
        val second = melody(30, 3) + song + melody(20, 4)
        for ((here, there) in listOf(speed to 1.0, 1.0 to speed)) {
            val season = listOf(listen(1, emptyList(), first.at(there)).heard().copy(opening = HeardOpening(20 / there, 60 / there)))
            val faster = listen(2, season, second.at(here))
            assertEquals(Basis.KNOWN, faster.basis)
            assertEquals(30 / here, faster.heard().opening!!.start, 1.5)
        }
    }

    /** The viewer said it isn't there: what was heard is looked through again, and the listening goes on. */
    @Test
    fun `an opening that doesn't fit is looked for elsewhere`() {
        // Its refrain comes twice, and heard alone that would tell a place 20 s beside it.
        val scene = melody(10, 22) + melody(10, 21) + melody(10, 23) + melody(10, 21)
        val song = melody(40, 7, notes = 7)
        fun silence(seconds: Int) = FloatArray(seconds * Themeprint.SAMPLE_RATE)
        fun known(episode: Int, sound: FloatArray) =
            listen(episode, emptyList(), silence(20) + sound + silence(20)).heard().copy(opening = HeardOpening(20.0, 60.0))
        val others = listOf(known(1, scene), known(3, song))
        val found = mutableListOf<HeardOpening>()
        val listener = listen(2, others, silence(50) + scene + silence(20) + song + silence(20)) { opening, _ -> found += opening }
        val wrong = listener.heard().opening!!
        assertTimes(50.0, 90.0, wrong)
        listener.refuse(listOf(wrong))
        assertTimes(110.0, 150.0, listener.heard().opening)
        listener.refuse(listOf(wrong, found.last()))
        assertNull(listener.heard().opening)
    }
}
