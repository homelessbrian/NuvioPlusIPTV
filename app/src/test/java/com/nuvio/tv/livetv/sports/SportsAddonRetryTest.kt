package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportsAddonRetryTest {
    private val start = 1_800_000_000_000L
    private val minute = 60_000L

    private fun game(state: GameState = GameState.PRE, hasTime: Boolean = true) =
        SportsEvent("game", "nfl", start, hasTime, state, "North Owls vs South Bears", null, null, null, null)

    private fun wait(minutesToStart: Long, rounds: Int = 1, found: Boolean = false) =
        SportsAddonRetry.nextDelayMs(game(), rounds, found, start - minutesToStart * minute)

    @Test fun `a page opened early is still looking when the game starts, more often as it nears`() {
        assertEquals(15 * minute, wait(300))
        assertEquals(5 * minute, wait(58, rounds = 40))
        assertEquals(90_000L, wait(20, rounds = 40))
        assertEquals(90_000L, wait(-29, rounds = 40))
        assertNull(wait(-31, rounds = 40))
    }

    @Test fun `after something is found it keeps looking, slowly, for the other add-ons`() {
        assertEquals(5 * minute, wait(10, found = true))
        assertEquals(15 * minute, wait(300, found = true))
        assertNull(wait(-31, found = true))
    }

    @Test fun `a game long under way or with no time is looked for twenty times at most`() {
        assertEquals(90_000L, wait(-90, rounds = 19))
        assertNull(wait(-90, rounds = 20))
        assertNull(SportsAddonRetry.nextDelayMs(game(hasTime = false), 20, false, start))
        assertNull(SportsAddonRetry.nextDelayMs(game(GameState.POST), 1, false, start))
    }

    private fun stream(addon: String, index: Int, url: String) = ChannelMatch(
        channel = LiveChannel(
            key = "addon:$addon:game:$index", sourceId = SportsAddonSource.SOURCE_ID, sourceName = addon,
            name = "Feed $index", tvgId = null, tvgName = null, logo = null,
            groupId = SportsAddonSource.SOURCE_ID, group = addon, number = 0, url = url, headers = emptyMap()
        ),
        score = SportsAddonSource.ADDON_SCORE, how = MatchReason.FromAddon(addon), program = null,
        quality = null, catchup = false
    )

    @Test fun `earlier streams stay, in order, until their own add-on answers`() {
        val asked = linkedSetOf("a", "b", "c")
        val before = SportsAddonRetry.update(null, listOf(stream("a", 0, "a1"), stream("c", 0, "c1")), asked, start, finished = true)
        val part = SportsAddonRetry.update(before, listOf(stream("b", 0, "b2")), asked, start + minute, finished = false)
        assertEquals(listOf("a1", "b2", "c1"), part.streams.map { it.channel.url })
        val done = SportsAddonRetry.update(part, listOf(stream("b", 0, "b2"), stream("c", 0, "c2")), asked, start + 2 * minute, finished = true)
        assertEquals(listOf("a1", "b2", "c2"), done.streams.map { it.channel.url })
    }

    @Test fun `streams an add-on stopped giving go after half an hour, but not the one playing`() {
        val asked = linkedSetOf("a", "b")
        val before = SportsAddonRetry.update(null, listOf(stream("a", 0, "a1"), stream("b", 0, "b1")), asked, start, finished = true)
        val later = start + 31 * minute
        val part = SportsAddonRetry.update(before, listOf(stream("b", 0, "b2")), asked, later, finished = false)
        assertEquals(listOf("a1", "b2"), part.streams.map { it.channel.url })
        assertEquals(listOf("b2"), SportsAddonRetry.update(part, listOf(stream("b", 0, "b2")), asked, later, finished = true).streams.map { it.channel.url })
        val playing = SportsAddonRetry.update(part, emptyList(), asked, later, finished = true, playing = "addon:a:game:0")
        assertEquals(listOf("a1", "b2"), playing.streams.map { it.channel.url })
    }

    @Test fun `a new link is only used for the same stream`() {
        assertEquals(1, SportsAddonRetry.sameStream(listOf("HD", "HD"), "HD", 1))
        assertEquals(0, SportsAddonRetry.sameStream(listOf("Home", "Away"), "Home", 1))
        assertNull(SportsAddonRetry.sameStream(listOf("HD", "HD", "4K"), "HD", 2))
        assertNull(SportsAddonRetry.sameStream(listOf("Away"), "Home", 0))
    }

    @Test fun `a later answer replaces that add-on's streams and keeps the others`() {
        val earlier = listOf(stream("a", 0, "old"), stream("a", 1, "gone"), stream("b", 0, "kept"))
        val merged = SportsAddonRetry.merge(earlier, listOf(stream("a", 0, "new")))
        assertEquals(listOf("new", "kept"), merged.map { it.channel.url })
        assertEquals(earlier, SportsAddonRetry.merge(earlier, emptyList()))
    }

    @Test fun `an add-on that was removed or switched off loses its streams`() {
        val earlier = listOf(stream("a", 0, "quiet"), stream("b", 0, "removed"))
        assertEquals(listOf("quiet"), SportsAddonRetry.merge(earlier, emptyList(), setOf("a")).map { it.channel.url })
        assertEquals(emptyList<ChannelMatch>(), SportsAddonRetry.merge(earlier, emptyList(), emptySet()))
        assertEquals(earlier, SportsAddonRetry.merge(earlier, emptyList(), null))
    }
}
