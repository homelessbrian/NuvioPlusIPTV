package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.domain.model.ContinueWatchingSortMode
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.NextUpInfo
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarHomeFeedAiringTest {
    @After
    fun tearDown() {
        CalendarHomeFeed.setEpisodeAirMapsForTest(emptyMap(), emptyMap())
    }

    private fun nextUp(
        contentId: String = "tt1234567",
        season: Int = 1,
        episode: Int = 8,
        released: String = "2026-12-23T00:00:00Z",
        hasAired: Boolean = true,
        isReleaseAlert: Boolean = true,
    ) = ContinueWatchingItem.NextUp(
        info = NextUpInfo(
            contentId = contentId,
            contentType = "series",
            name = "12 12 12",
            poster = null,
            backdrop = null,
            logo = null,
            videoId = "$contentId:$season:$episode",
            season = season,
            episode = episode,
            episodeTitle = "The Banks Must Pay",
            thumbnail = null,
            released = released,
            hasAired = hasAired,
            airDateLabel = null,
            lastWatched = 1_000L,
            sortTimestamp = 1_000L,
            isReleaseAlert = isReleaseAlert,
        )
    )

    @Test
    fun `native continue watching item moves to upcoming when calendar says it airs tomorrow`() {
        val nowMs = Instant.parse("2026-12-23T12:00:00Z").toEpochMilli()
        val tomorrowMs = Instant.parse("2026-12-24T05:00:00Z").toEpochMilli()
        val entry = CalendarEntry(
            key = "e1",
            kind = CalendarKind.EPISODE,
            contentId = "tt1234567",
            type = "series",
            title = "12 12 12",
            poster = null,
            background = null,
            episodeTitle = "The Banks Must Pay",
            season = 1,
            episode = 8,
            day = LocalDate.of(2026, 12, 24),
            airMs = tomorrowMs,
        )
        val (byKey, byVideoId) = CalendarHomeFeed.buildEpisodeAirMaps(listOf(entry), ZoneOffset.UTC)
        CalendarHomeFeed.setEpisodeAirMapsForTest(byKey, byVideoId)

        val (main, upcoming) = CalendarHomeFeed.apply(
            main = listOf(nextUp(hasAired = true, isReleaseAlert = true)),
            upcomingRow = emptyList(),
            nowMs = nowMs,
            rowOn = true,
        )

        assertTrue(main.isEmpty())
        val moved = upcoming.single() as ContinueWatchingItem.NextUp
        assertFalse(moved.info.hasAired)
        assertFalse(moved.info.isReleaseAlert)
        assertEquals(Instant.ofEpochMilli(tomorrowMs).toString(), moved.info.released)
        assertEquals(tomorrowMs, moved.info.releaseTimestamp)
    }

    @Test
    fun `upcoming item updates its release date to calendar date and lookup matches videoId`() {
        val nowMs = Instant.parse("2026-12-23T12:00:00Z").toEpochMilli()
        val tomorrowDay = LocalDate.of(2026, 12, 24)
        val entry = CalendarEntry(
            key = "e2",
            kind = CalendarKind.EPISODE,
            contentId = "tt1234567",
            type = "series",
            title = "12 12 12",
            poster = null,
            background = null,
            episodeTitle = "The Banks Must Pay",
            season = 1,
            episode = 8,
            day = tomorrowDay,
            airMs = null,
            streaming = true,
        )
        val (byKey, byVideoId) = CalendarHomeFeed.buildEpisodeAirMaps(listOf(entry), ZoneOffset.UTC)
        CalendarHomeFeed.setEpisodeAirMapsForTest(byKey, byVideoId)

        val (_, upcoming) = CalendarHomeFeed.apply(
            main = emptyList(),
            upcomingRow = listOf(nextUp(released = "2026-12-25", hasAired = false, isReleaseAlert = false)),
            nowMs = nowMs,
            rowOn = true,
        )

        val updated = upcoming.single() as ContinueWatchingItem.NextUp
        assertEquals("2026-12-24", updated.info.released)
        assertFalse(updated.info.hasAired)

        val detailLookup = CalendarHomeFeed.episodeAirInfoForVideo("tt1234567:1:8", 1, 8)
        assertNotNull(detailLookup)
        assertEquals("2026-12-24", detailLookup!!.releasedIso)
    }

    private fun calendarSays(at: String): Long {
        val ms = Instant.parse(at).toEpochMilli()
        val info = CalendarHomeFeed.CalendarAirInfo(ms, at, "Fri")
        CalendarHomeFeed.setEpisodeAirMapsForTest(mapOf("tt1234567|1|8" to info))
        return ms
    }

    @Test
    fun `without an upcoming row unaired episodes stay in continue watching`() {
        val airs = calendarSays("2026-12-25T02:00:00Z")
        val now = Instant.parse("2026-12-23T12:00:00Z").toEpochMilli()
        for (aired in listOf(true, false)) {
            val (main, upcoming) = CalendarHomeFeed.apply(listOf(nextUp(hasAired = aired)), emptyList(), now, rowOn = false)
            assertTrue(upcoming.isEmpty())
            val info = (main.single() as ContinueWatchingItem.NextUp).info
            assertFalse(info.hasAired)
            assertEquals(airs, info.releaseTimestamp)
        }
    }

    @Test
    fun `turning the calendar row off puts its episodes back in continue watching`() {
        val now = Instant.parse("2026-12-23T12:00:00Z").toEpochMilli()
        val item = nextUp(hasAired = false)
        val (main, upcoming) = CalendarHomeFeed.apply(emptyList(), listOf(item), now, rowOn = false)
        assertEquals(listOf(item), main)
        assertTrue(upcoming.isEmpty())
    }

    @Test
    fun `separate upcoming row works with the calendar row off`() {
        calendarSays("2026-12-25T02:00:00Z")
        val now = Instant.parse("2026-12-23T12:00:00Z").toEpochMilli()
        val (main, upcoming) = CalendarHomeFeed.apply(
            listOf(nextUp()), emptyList(), now, mode = ContinueWatchingSortMode.SPLIT_UPCOMING, rowOn = false
        )
        assertTrue(main.isEmpty())
        assertEquals(1, upcoming.size)
    }

    @Test
    fun `unaired episodes are hidden except the coming week in the calendar row`() {
        val today = LocalDate.of(2026, 12, 23)
        fun airing(id: String, day: String) = nextUp(contentId = id, hasAired = false).let {
            it.copy(info = it.info.copy(releaseTimestamp = Instant.parse("${day}T12:00:00Z").toEpochMilli()))
        }
        val out = nextUp(contentId = "tt1")
        val soon = airing("tt2", "2026-12-30")
        val later = airing("tt3", "2026-12-31")
        val all = listOf(out, soon, later)
        assertEquals(listOf(out), CalendarHomeFeed.withoutUnaired(all, false, today, ZoneOffset.UTC))
        assertEquals(listOf(out, soon), CalendarHomeFeed.withoutUnaired(all, true, today, ZoneOffset.UTC))
    }
}
