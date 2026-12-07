package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelNameSchedule
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.MatchReason
import com.nuvio.tv.livetv.sports.EventSource
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.SportsEvent
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EventGuideProgramsTest {
    private val now = time("2026-11-29T18:00:00Z")
    private val start = time("2026-11-29T19:00:00Z")
    private val stop = time("2026-11-29T21:00:00Z")
    private val title = "South Carolina State vs. South Alabama"
    private val timedName = "US (ESPN+ 075) | $title Nov 29 2:00PM ET (2026-11-29 14:01:00)"

    @Test
    fun explicitlyTimedSlotsUseTheVisibleTimeZoneAndExpire() {
        val slots = EventGuidePrograms.slots(listOf(feed(timedName)))
        val inferred = EventGuidePrograms.infer(slots, emptyList(), emptyMap(), emptyMap(), now)

        assertEquals(EpgProgram(startMs = start, stopMs = stop, title = title,
            channelNameSchedule = ChannelNameSchedule.ESTIMATED_END), inferred["feed"])
        assertTrue(EventGuidePrograms.infer(slots, emptyList(), emptyMap(), emptyMap(), stop).isEmpty())
    }

    @Test
    fun livePpvLabelsNeedMatchingWeekdayAndFreshPlaylist() {
        val valid = "LIVE | $title | Sun 29 Nov 16:00 EST (US) | 8K EXCLUSIVE | US: ESPN+ PPV 95"
        val wrongDay = valid.replace("Sun", "Sat")
        val wrongFeed = valid.replace("ESPN+ PPV 95", "ESPN HD")
        val slots = EventGuidePrograms.slots(
            listOf(feed(valid), feed(valid.replace("LIVE", "NEXT"), key = "next"),
                feed(wrongDay, key = "weekday"), feed(wrongFeed, key = "network")),
        )
        assertTrue(EventGuidePrograms.infer(slots, emptyList(), emptyMap(), emptyMap(), now).isEmpty())
        val inferred = EventGuidePrograms.infer(slots, emptyList(), emptyMap(), mapOf("provider" to now), now)
        assertEquals(setOf("feed", "next"), inferred.keys)
        assertEquals(time("2026-11-29T21:00:00Z"), inferred["feed"]?.startMs)
        assertEquals(title, inferred["feed"]?.title)
    }

    @Test
    fun zonelessPlaceholdersAndConflictingDatesDontBecomeStandaloneSchedules() {
        val names = listOf(
            "ESPN | $title Nov 29 2:00PM ET (2026-11-29 14:00:00)",
            "ESPN+ 075 | No event (2026-11-29 14:00:00)",
            "ESPN+ 075 | $title (2026-11-29 14:00:00)",
            "PPV 075 | $title Nov 30 2:00PM ET (2026-11-29 14:00:00)",
            "NFL 075 | $title Nov 29 2:00PM ET (2026-11-29 21:00:00Z)",
            "US (ESPN+ 075) | $title Nov 29 2:00PM ET",
        )
        val slots = EventGuidePrograms.slots(names.mapIndexed { i, name -> feed(name, key = "$i") })
        assertEquals(setOf("2"), slots.keys)
        assertTrue(EventGuidePrograms.infer(slots, emptyList(), emptyMap(), emptyMap(), now).isEmpty())
    }

    @Test
    fun unzonedSlotNeedsUniqueIndependentScheduleOrExplicitStart() {
        val channel = feed("US (ESPN+ 075) | $title (2026-11-29 14:00:00)")
        val slots = EventGuidePrograms.slots(listOf(channel))
        val event = scheduled("game")
        val match = match(channel)
        val independent = EventGuidePrograms.infer(slots, listOf(event), mapOf(event.id to listOf(match)), emptyMap(), now)
        assertEquals(EpgProgram(startMs = start, stopMs = stop, title = title,
            channelNameSchedule = ChannelNameSchedule.KNOWN_END), independent[channel.key])

        val wrongSources = listOf(event.copy(source = EventSource.GUIDE), event.copy(hasTime = false), event.copy(state = GameState.POST))
        for (wrong in wrongSources) {
            assertTrue(EventGuidePrograms.infer(slots, listOf(wrong), mapOf(wrong.id to listOf(match)), emptyMap(), now).isEmpty())
        }
        val another = scheduled("another")
        assertTrue(EventGuidePrograms.infer(
            slots, listOf(event, another), mapOf(event.id to listOf(match), another.id to listOf(match)), emptyMap(), now,
        ).isEmpty())
    }

    @Test
    fun undatedSlotRequiresFreshPlaylistAndUnchangedFeedName() {
        val channel = feed("ESPN+ 075 | $title")
        val slots = EventGuidePrograms.slots(listOf(channel))
        val event = scheduled("game")
        val matches = mapOf(event.id to listOf(match(channel)))
        val stale = mapOf(channel.sourceId to time("2026-11-27T18:00:00Z"))
        val fresh = mapOf(channel.sourceId to now)
        assertTrue(EventGuidePrograms.infer(slots, listOf(event), matches, stale, now).isEmpty())
        assertEquals(start, EventGuidePrograms.infer(slots, listOf(event), matches, fresh, now)[channel.key]?.startMs)
        val renamed = mapOf(event.id to listOf(match(channel.copy(name = "ESPN+ 075 | another game"))))
        assertTrue(EventGuidePrograms.infer(slots, listOf(event), renamed, fresh, now).isEmpty())
    }

    @Test
    fun preservesRealListingsAndManualChoicesWhenFillingPlaceholder() {
        val slots = EventGuidePrograms.slots(listOf(feed(timedName)))
        val generated = EventGuidePrograms.infer(slots, emptyList(), emptyMap(), emptyMap(), now)
        val filler = EpgProgram(startMs = now, stopMs = stop + 60 * 60_000L, title = "Schedule unavailable")
        val fallback = mapOf("feed" to listOf(filler))
        val merged = EventGuidePrograms.merge(fallback, generated, emptySet())
        assertEquals(listOf(filler.copy(stopMs = start), generated.getValue("feed"), filler.copy(startMs = stop)), merged["feed"])
        assertEquals(listOf(filler), fallback["feed"])
        assertTrue(EventGuidePrograms.merge(fallback, generated, setOf("feed")).isEmpty())

        val real = mapOf("feed" to listOf(filler.copy(title = "Live college basketball", providerProgramId = "123")))
        assertTrue(EventGuidePrograms.merge(real, generated, emptySet()).isEmpty())
        val longEvent = mapOf("feed" to listOf(filler.copy(title = title, stopMs = stop + 10 * 60 * 60_000L)))
        assertTrue(EventGuidePrograms.merge(longEvent, generated, emptySet()).isEmpty())
    }

    private fun feed(name: String, key: String = "feed") = LiveChannel(
        key = key, sourceId = "provider", sourceName = "Test", name = name, tvgId = null,
        tvgName = null, logo = null, groupId = "events", group = "Events", number = 75, url = "",
    )

    private fun scheduled(id: String) = SportsEvent(
        id, "ncaab", start, true, GameState.PRE, title, null, null, null, null, endMs = stop,
    )

    private fun match(channel: LiveChannel) = ChannelMatch(
        channel, 95, MatchReason.ChannelName, null, quality = null, catchup = false,
    )

    private fun time(instant: String) = Instant.parse(instant).toEpochMilli()
}
