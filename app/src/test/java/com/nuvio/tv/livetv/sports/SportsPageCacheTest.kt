package com.nuvio.tv.livetv.sports

import java.nio.file.Files
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SportsPageCacheTest {
    private val query = SportsPageQuery(0, CHIP_MINE, null, null)
    private val live = SportsEvent("a", "nfl", 10L, true, GameState.LIVE, "Game", null, "Q1", null, null)
    private val later = live.copy(id = "b", state = GameState.PRE, startMs = 100000L)
    private val follows = SportsFollows(leagues = setOf("nfl"))
    private fun input(event: SportsEvent = live, profile: Int = 1, now: Long = 1000L) =
        SportsPageInputs(query, listOf(event, later), listOf(event, later), emptyMap(),
            follows, SportsSettings(), false, profile, now)

    private fun page(q: SportsPageQuery = query): SportsPageData {
        val sections = DaySections(emptyList(), listOf(live), listOf(later), emptyList(), 1)
        val row = SportsRow("up", "Live & Upcoming", SportsRow.Kind.UPCOMING, events = listOf(live, later))
        return SportsPageData(q, listOf(live, later), emptyList(), null, sections,
            if (q.rowsPage) MyTeamsPage(listOf(live), listOf(row)) else null)
    }

    @Test fun scoreUpdateReusesUnaffectedSectionsAndRefreshesHeroes() {
        val old = page()
        val event = live.copy(status = "Q2")
        val updated = old.refresh(requireNotNull(input(event).replacements(input())))
        assertSame(old.sections.upcoming, updated.sections.upcoming)
        assertSame(event, updated.sections.live.single())
        assertSame(event, updated.rows!!.heroes.single())
        assertSame(event, updated.rows!!.byId["a"])
        assertSame(old, old.refresh(SportsUpdates()))
    }

    @Test fun scheduleProfileAndTimeLimitChangesInvalidatePages() {
        assertNull(input(live.copy(state = GameState.POST)).replacements(input()))
        assertNull(input(live.copy(startMs = 20)).replacements(input()))
        assertNull(input(profile = 2).replacements(input()))
        // "later" has now started: the lists can differ.
        assertNull(input(now = 160_000).replacements(input()))
    }

    @Test fun aNewMinuteAloneKeepsThePages() {
        assertNotNull(input(now = 61_000).replacements(input()))
        val events = listOf(live, later)
        fun at(now: Long) = SportsPageInputs(query, events, events, emptyMap(), follows, SportsSettings(), false, 1, now)
        assertTrue(at(1_000).sameLists(at(61_000)))
        assertFalse(at(1_000).sameLists(at(160_000)))
    }

    @Test fun selectedPageArrivesBeforePrediction() = runTest {
        val results = flowOf(input()).prepareHubPages(null) { _, q, _ -> page(q) }.toList()
        assertEquals(1, results.first().pages.size)
        assertEquals(setOf(query, query.copy(chip = CHIP_ALL)), results.last().pages.keys)
        assertSame(results.first().current, results.last().current)
    }

    @Test fun snapshotUsesCurrentScoresAndRejectsStaleOrDamagedLayouts() {
        val dir = Files.createTempDirectory("sports-rows").toFile()
        try {
            val snapshot = SportsRowSnapshot(dir)
            snapshot.write(input(), page().rows!!)
            val updated = live.copy(status = "Half")
            assertSame(updated, snapshot.read(input(updated))!!.heroes.single())
            assertNull(snapshot.read(input(profile = 2)))
            assertNull(snapshot.read(input(live.copy(state = GameState.POST))))
            assertNull(snapshot.read(input(now = 4_000_000)))
            dir.listFiles()!!.single().writeText("invalid")
            assertNull(snapshot.read(input()))
        } finally {
            dir.deleteRecursively()
        }
    }
}
