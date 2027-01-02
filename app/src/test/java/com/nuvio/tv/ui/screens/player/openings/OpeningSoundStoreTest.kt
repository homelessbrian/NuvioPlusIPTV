package com.nuvio.tv.ui.screens.player.openings

import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Basis
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Hit
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OpeningSoundStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun merged(stored: List<HeardEpisode>, heard: HeardEpisode, taught: Map<Int, HeardOpening> = emptyMap(), proven: Set<Int> = emptySet()) =
        OpeningSoundStore.merged(stored, heard, taught, proven)

    @Test
    fun `an episode learns its opening from the next one`() {
        val first = merged(emptyList(), heardEpisode(1))
        assertNull(first.single().opening)
        val opening = HeardOpening(100.0, 190.0)
        val both = merged(first, heardEpisode(2, opening = HeardOpening(200.0, 290.0)), mapOf(1 to opening))
        assertEquals(listOf(1, 2), both.map { it.episode })
        assertEquals(opening, both.first().opening)
    }

    /** Episode 2 repeated a scene of episode 1. Episode 3 hasn't got it, but finds the opening in episode 1. */
    @Test
    fun `a third episode corrects what two told wrong`() {
        val scene = HeardOpening(400.0, 440.0)
        val second = heardEpisode(2, opening = HeardOpening(10.0, 50.0)).copy(sameIn = listOf(1, 2))
        var season = merged(listOf(heardEpisode(1)), second, mapOf(1 to scene))
        val first = season.first { it.episode == 1 }
        assertEquals(scene, first.opening)
        assertEquals(listOf(1, 2), first.sameIn)
        assertEquals("all of it is still needed", heardEpisode(1).pieces, first.pieces)

        val matcher = OpeningMatcher(listOf(first))
        val finding = (0..400).firstNotNullOf { matcher.add(it.toDouble(), if (it in 199..288) listOf(Hit(0, it - 100.0)) else emptyList()) }
        assertEquals(Basis.REPEATED, finding.basis)
        season = merged(season, heardEpisode(3, opening = finding.opening).copy(sameIn = listOf(1, 3)), mapOf(1 to finding.taught!!))
        assertEquals(100.0, season.first { it.episode == 1 }.opening!!.start, 1.0)
        assertEquals(listOf(1, 3), season.first { it.episode == 1 }.sameIn)

        // The fourth proves those two. What the second one told stays open.
        season = merged(season, heardEpisode(4, opening = HeardOpening(60.0, 150.0)), proven = setOf(1, 3, 4))
        assertEquals(listOf(1, 3, 4), season.filter { it.isCertain }.map { it.episode }.sorted())
        assertFalse(season.first { it.episode == 2 }.isCertain)
    }

    /**
     * A database said 63 s, the music began at 60 s, where a piece of the sound ends as well. Without the
     * one before it, nothing shows that the opening doesn't go on there.
     */
    @Test
    fun `an opening only a database told keeps what is around it`() {
        val pieces = (0 until 240 step 60).map { HeardEpisode.Piece(it.toDouble(), 60.0, "AQ==") }
        val first = heardEpisode(2, opening = HeardOpening(63.0, 153.0)).copy(pieces = pieces, isUnsure = true)
        val kept = merged(emptyList(), first).single()
        assertEquals(first, kept)

        fun told(other: HeardEpisode): List<OpeningMatcher.Finding> {
            val matcher = OpeningMatcher(listOf(other))
            fun strength(time: Int) = (min(time + 3.0, 146.0) - max(time.toDouble(), 53.2)) / 3
            return (0..200).mapNotNull { matcher.add(it.toDouble(), if (it in 52..144) listOf(Hit(0, it + 7.0, strength(it))) else emptyList()) }
        }
        assertEquals(listOf(Basis.UNSURE), told(first.trimmed).map { it.basis })
        assertEquals(listOf(Basis.UNSURE, Basis.REPEATED), told(kept).map { it.basis })
        val taught = told(kept).last().taught!!
        assertEquals(60.0, taught.start, 1.0)
        assertEquals(153.0, taught.end, 1.0)

        // Once it is certain, only the opening is kept.
        val season = merged(listOf(kept), heardEpisode(3, opening = HeardOpening(53.0, 146.0)).copy(pieces = pieces), mapOf(2 to taught))
        assertTrue(season.all { it.isCertain })
        assertEquals(listOf(listOf(60.0, 120.0), listOf(0.0, 60.0, 120.0)), season.map { one -> one.pieces.map { it.start } })
    }

    @Test
    fun `a season keeps few episodes and the newest opening`() {
        var season = emptyList<HeardEpisode>()
        for (number in 1..8) season = merged(season, heardEpisode(number))
        assertEquals(listOf(7, 8), season.map { it.episode })
        for (number in 9..20) {
            // The new opening was skipped after ten seconds.
            season = merged(season, heardEpisode(number, 95.0, if (number == 20) 110.0 else 200.0, HeardOpening(100.0, 190.0)))
        }
        assertEquals(OpeningSoundStore.MOST_KNOWN, season.count { it.opening != null })
        assertTrue(season.any { it.episode == 20 })
        assertTrue(season.count { it.opening == null } <= OpeningSoundStore.MOST_UNKNOWN)
    }

    @Test
    fun `watching again from the middle forgets nothing`() {
        val known = heardEpisode(1, 60.0, 200.0, HeardOpening(100.0, 190.0))
        assertEquals(listOf(known), merged(listOf(known), heardEpisode(1, 400.0, 600.0)))
    }

    @Test
    fun `only whole and certain openings are good for another season`() {
        val opening = HeardOpening(100.0, 190.0)
        val known = mapOf(
            2 to listOf(
                heardEpisode(1, opening = opening), heardEpisode(2, opening = opening), heardEpisode(3, opening = opening),
                heardEpisode(9, opening = opening).copy(isUnsure = true), heardEpisode(8, opening = opening).copy(sameIn = listOf(7, 8)), heardEpisode(4),
            ),
            4 to listOf(heardEpisode(5, 0.0, 120.0, opening)),
            1 to listOf(heardEpisode(6, opening = opening)),
        )
        val found = OpeningSoundStore.ofOtherSeasons(listOf(2, 4, 1, 5)) { known[it].orEmpty() }
        assertEquals("the last two of a season", listOf(2, 3, 6), found.map { it.episode })
        assertTrue(found.all { it.isOfAnotherSeason })
        assertEquals(OpeningSoundStore.MOST_OF_OTHER_SEASONS, OpeningSoundStore.ofOtherSeasons(listOf(2, 1, 4, 5)) { known.getValue(2) }.size)
    }

    @Test
    fun `a season is written and read back`() {
        val store = OpeningSoundStore(folder.root)
        val heard = heardEpisode(3, opening = HeardOpening(10.0, 100.0))
        store.save(heard, emptyMap(), emptySet(), "tt1", 2)
        assertEquals(listOf(heard), store.load("tt1", 2))
        assertTrue(store.load("tt1", 1).isEmpty())
        assertTrue(store.load("tt2", 2).isEmpty())
        assertEquals(listOf(3), store.load("tt1", listOf(1, 2)).map { it.episode })
    }

    /** Version 1.2.1 kept another kind of fingerprint, which can't be compared with these. */
    @Test
    fun `a season kept by an older version is learned again`() {
        val store = OpeningSoundStore(folder.root)
        store.save(heardEpisode(1, opening = HeardOpening(10.0, 100.0)), emptyMap(), emptySet(), "tt1", 1)
        val file = folder.root.listFiles()!!.single()
        file.writeText(file.readText().replace("\"signature\"", "\"print\""))
        assertTrue(store.load("tt1", 1).isEmpty())
        store.save(heardEpisode(2, opening = HeardOpening(20.0, 110.0)), emptyMap(), emptySet(), "tt1", 1)
        assertEquals(listOf(2), store.load("tt1", 1).map { it.episode })
    }

    @Test
    fun `an opening heard somewhere else now takes the old one's place`() {
        val old = heardEpisode(1, 320.0, 400.0, HeardOpening(326.0, 386.0))
        val new = heardEpisode(1, 266.0, 326.0, HeardOpening(266.0, 325.0)).copy(isUnsure = true)
        assertEquals(listOf(new), merged(listOf(old), new))
        assertEquals("nothing of it was heard", listOf(old), merged(listOf(old), heardEpisode(1, 0.0, 30.0, HeardOpening(266.0, 325.0)).copy(isUnsure = true)))
    }

    @Test
    fun `an episode heard in two parts is known by both`() {
        val both = merged(listOf(heardEpisode(1, 0.0, 250.0)), heardEpisode(1, 260.0, 320.0)).single()
        assertTrue(both.covers(0.0, 250.0) && both.covers(260.0, 320.0))
        assertEquals("heard again it isn't there twice", 1, merged(listOf(heardEpisode(1, 60.0, 120.0)), heardEpisode(1, 0.0, 250.0)).single().pieces.size)
    }

    @Test
    fun `the endings of a show stand beside its openings`() {
        val store = OpeningSoundStore(folder.root)
        val ending = HeardOpening(1300.0, 1340.0)
        store.save(heardEpisode(1, opening = HeardOpening(60.0, 90.0)), emptyMap(), emptySet(), "tt1", 2)
        for ((season, episode) in listOf(1 to 10, 2 to 1, 2 to 2)) {
            store.save(heardEpisode(episode, 1300.0, 1340.0, ending), emptyMap(), emptySet(), OpeningSoundStore.endings("tt1"), season)
        }
        store.save(heardEpisode(3, 1300.0, 1340.0, ending).copy(isUnsure = true), emptyMap(), emptySet(), OpeningSoundStore.endings("tt1"), 2)
        val songs = store.loadEndings("tt1", 2, without = 2)
        assertEquals("one that isn't certain helps in its own season", listOf(1, 3, 10), songs.map { it.episode })
        assertTrue(songs.all { it.isToldByBeginning })
        assertEquals(1, store.load("tt1", 2).size)
    }

    /** What two episodes told falls with it: nobody knows which of them was wrong. */
    @Test
    fun `what doesn't fit is forgotten`() {
        val store = OpeningSoundStore(folder.root)
        fun known(episode: Int, sameIn: List<Int>? = null) = heardEpisode(episode, opening = HeardOpening(100.0, 190.0)).copy(sameIn = sameIn)
        store.save(known(1, listOf(1, 2)), emptyMap(), emptySet(), "tt1", 1)
        store.save(known(2, listOf(1, 2)), emptyMap(), emptySet(), "tt1", 1)
        store.save(known(3), emptyMap(), emptySet(), "tt1", 1)
        store.forget(2, andPairs = false, "tt1", 1)
        assertEquals(listOf(1, 3), store.load("tt1", 1).map { it.episode })
        store.forget(3, andPairs = true, "tt1", 1)
        assertTrue(store.load("tt1", 1).isEmpty())
        store.forget(1, andPairs = true, "tt1", 1)
    }
}
