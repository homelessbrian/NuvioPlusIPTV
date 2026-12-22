package com.nuvio.tv.livetv.mui

import androidx.compose.runtime.BroadcastFrameClock
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.Side
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.TeamInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsPanelAndSlideTest {
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(Dispatchers.Unconfined + clock + Job())
    private val a = game("a")
    private val b = game("b")
    private val c = game("c")

    @After fun stop() = scope.cancel()

    @Test fun `the cards slide for about half a second and slow down softly`() {
        val slide = RowSlide()
        slide.start(420f, scope)
        assertEquals("the press itself moves nothing", 420f, slide.away.floatValue, 0f)
        val places = slide(slide)
        assertTrue("${places.size} frames", places.size in 25..55)
        val steps = places.zipWithNext { before, after -> before - after }
        assertTrue("never back or in a jump: $steps", steps.all { it in 0f..70f })
        assertTrue("quick first, slow last: $steps", steps.take(5).sum() > 8 * steps.takeLast(10).sum())
    }

    @Test fun `a press during a slide adds to what is left`() {
        val slide = RowSlide()
        slide.start(420f, scope)
        repeat(6) { frame() }
        val left = slide.away.floatValue
        slide.start(420f, scope)
        assertEquals(left + 420f, slide.away.floatValue, 1f)
        slide.start(-420f, scope)
        assertEquals(left, slide.away.floatValue, 1f)
        slide(slide)
        assertEquals(0f, slide.away.floatValue, 0f)
    }

    @Test fun `the panel changes only once the next game is complete`() {
        val copies = SpotlightCopies(a)
        val first = copies.showing(a)
        scope.launch { copies.fill(a, b) }
        val hidden = copies.all.first { it !== first }
        assertSame(b, hidden.card)
        repeat(4) { frame ->
            assertSame("frame $frame", first, copies.showing(b))
            assertSame(a, first.card)
            assertFalse(hidden.holds("b"))
            frame()
        }
        assertSame(hidden, copies.showing(b))
        // Until the highlight settles on it, the game before it stays, and nothing is asked for the new one.
        assertSame(first, copies.showing(a))
        copies.update(copies.showing(a), a, b)
        assertFalse(hidden.onScreen())
        copies.update(copies.showing(b), b, b)
        assertTrue(hidden.onScreen())
        assertFalse(first.onScreen())
        assertTrue("the game before it is ready to come back", first.holds("a"))
    }

    @Test fun `moving on before the next game is complete never shows a mix`() {
        val copies = SpotlightCopies(a)
        val first = copies.showing(a)
        val early = scope.launch { copies.fill(a, b) }
        repeat(2) { frame() }
        early.cancel()
        scope.launch { copies.fill(a, c) }
        while (copies.showing(c) === first) {
            assertTrue(first.holds("a"))
            frame()
        }
        assertTrue(copies.showing(c).holds("c"))
    }

    @Test fun `a new score reaches the copy on screen`() {
        val copies = SpotlightCopies(a)
        val scored = a.copy(home = a.home!!.copy(score = "3"))
        copies.update(copies.showing(scored), scored, scored)
        assertSame(scored, copies.showing(scored).card)
        assertSame(scored, copies.showing(scored).details)
        assertSame(scored, copies.showing(scored).table)
    }

    private var time = 0L

    private fun frame() {
        clock.sendFrame(time)
        time += 16_666_667L
    }

    /** Where the cards are on every frame until they have arrived. */
    private fun slide(slide: RowSlide): List<Float> = buildList {
        while (slide.away.floatValue != 0f && size < 200) {
            frame()
            add(slide.away.floatValue)
        }
    }

    private fun game(id: String) = SportsEvent(
        id = id, leagueId = "basketball/nba", startMs = 0L, hasTime = true, state = GameState.LIVE, title = id,
        subtitle = null, status = null, away = side("$id-away"), home = side("$id-home"),
    )

    private fun side(name: String) = Side(
        TeamInfo("basketball/nba", name, name, name, name, null, null, null, null), "0", record = null, winner = false, home = name.endsWith("home"),
    )
}
