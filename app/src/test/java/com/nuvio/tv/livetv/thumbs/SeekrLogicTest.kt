package com.nuvio.tv.livetv.thumbs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.seekr.previews.core.SeekrContent

class SeekrLogicTest {
    @Test
    fun moviesGoByImdbOrTmdbNumber() {
        assertEquals(SeekrContent.Movie(tmdbId = null, imdbId = "tt0133093"), seekrContent("tt0133093", null, null, null))
        assertEquals(SeekrContent.Movie(tmdbId = 603, imdbId = null), seekrContent("tmdb:603", null, null, null))
        assertEquals(SeekrContent.Movie(tmdbId = 603, imdbId = null), seekrContent("movie:603", "", null, null))
    }

    @Test
    fun episodesUseTheShowsNumberWithTheSeasonAndEpisodePlaying() {
        assertEquals(
            SeekrContent.Episode(showTmdbId = null, showImdbId = "tt0903747", season = 2, episode = 3),
            seekrContent("tt0903747", "tt0903747:2:3", 2, 3),
        )
        assertEquals(
            SeekrContent.Episode(showTmdbId = 1396, showImdbId = null, season = 1, episode = 1),
            seekrContent(null, "tmdb:1396:1:1", 1, 1),
        )
    }

    @Test
    fun animeGoesByKitsuNumber() {
        assertEquals(SeekrContent.Anime(kitsuId = 1376, episode = 3), seekrContent("kitsu:1376", "kitsu:1376:3", null, null))
        assertEquals(SeekrContent.Anime(kitsuId = 32281, episode = null), seekrContent("kitsu:32281", null, null, null))
    }

    @Test
    fun otherIdsAreNeverLookedUp() {
        listOf(null, "", "nuviovod:abc", "nuviorec:12", "yt:dQw4w9WgXcQ", "my movie", "tmdb:", "ttabc")
            .forEach { assertNull(it, seekrContent(it, null, null, null)) }
    }

    @Test
    fun aTitleWithoutPicturesIsNotAskedAgainButOthersAre() {
        val gate = SeekrGate { 1_000L }
        gate.answer("a", SeekrAnswer.NO_PICTURES)
        assertFalse(gate.mayLook("a"))
        assertTrue(gate.mayLook("b"))
    }

    @Test
    fun aRefusedKeyStopsEveryLookupUntilTheKeyChanges() {
        val gate = SeekrGate { 1_000L }
        gate.answer("a", SeekrAnswer.KEY_REFUSED)
        assertFalse(gate.mayLook("b"))
        gate.reset()
        assertTrue(gate.mayLook("a"))
    }

    @Test
    fun theLimitAndAnUnreachableServerAreWaitedOut() {
        var now = 0L
        val gate = SeekrGate { now }
        gate.answer("a", SeekrAnswer.LIMIT, retryAfterSec = 10)
        assertFalse(gate.mayLook("b"))
        now = 10_000L
        assertTrue(gate.mayLook("b"))
        gate.answer("b", SeekrAnswer.UNREACHABLE)
        assertFalse(gate.mayLook("b"))
        assertTrue(gate.mayLook("c"))
        now = 70_000L
        assertTrue(gate.mayLook("b"))
    }

    @Test
    fun theReasonForNotAskingIsKept() {
        var now = 0L
        val gate = SeekrGate { now }
        assertNull(gate.holding("a"))
        gate.answer("a", SeekrAnswer.UNREACHABLE)
        assertEquals(SeekrAnswer.UNREACHABLE, gate.holding("a"))
        gate.answer("b", SeekrAnswer.KEY_REFUSED)
        assertEquals(SeekrAnswer.KEY_REFUSED, gate.holding("c"))
        gate.reset()
        now = 1L
        assertNull(gate.holding("a"))
    }

    @Test
    fun theNearerPictureWins() {
        assertFalse(seekrUseNext(14_000L, 10_000L, 20_000L))
        assertTrue(seekrUseNext(18_500L, 10_000L, 20_000L))
    }

    @Test
    fun aPastedKeyIsTrimmedAndRubbishIsRefused() {
        assertEquals("sk_live_abc123", seekrKey("  sk_live_abc123\n"))
        listOf(null, "", "short", "two words here", "x".repeat(201)).forEach { assertNull(seekrKey(it)) }
    }
}
