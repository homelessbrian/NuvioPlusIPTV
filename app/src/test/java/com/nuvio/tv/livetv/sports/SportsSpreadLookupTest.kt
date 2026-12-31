package com.nuvio.tv.livetv.sports

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SportsSpreadLookupTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val asked = java.util.Collections.synchronizedList(ArrayList<String>())
    @Volatile private var now = 1_800_000_000_000L

    @After
    fun stop() = scope.cancel()

    /** Each test uses its own [id]: the lines are kept for the whole app. */
    private fun game(id: String, state: GameState = GameState.LIVE) = SportsEvent(
        id = id, leagueId = "football/nfl", startMs = now, hasTime = true, state = state, title = id, subtitle = null, status = null, away = null, home = null,
    )

    private fun line(home: Double, closed: Boolean = true) = SportsSpreads.Line(home, now, closed = closed)

    private fun lookup(learned: () -> Unit = {}, ask: suspend (SportsEvent) -> SportsSpreads.Line?) =
        SportsSpreadLookup(scope, now = { now }, learned = learned, scoreboardsMs = 100) { asked += it.id; ask(it) }

    private fun known(id: String): SportsSpreads.Line? = SportsSpreads.lines.value[id]
    private fun awaitLine(id: String) = runBlocking { withTimeout(5_000) { SportsSpreads.lines.first { id in it }.getValue(id) } }
    private fun settle() = runBlocking { delay(SportsSpreadLookup.TOGETHER_MS + 200) }

    @Test
    fun `a closing line is asked for once`() {
        val lookup = lookup { line(-3.5) }
        lookup.want(game("q1"))
        lookup.want(game("q1"))
        assertEquals(line(-3.5), awaitLine("q1"))
        now += 48 * 3_600_000L
        lookup.want(game("q1", GameState.POST))
        settle()
        assertEquals(listOf("q1"), asked)
    }

    @Test
    fun `answers go out together`() {
        val times = java.util.concurrent.atomic.AtomicInteger()
        val lookup = lookup(learned = { times.incrementAndGet() }) { line(1.5) }
        val ids = (1..9).map { "q2-$it" }
        ids.forEach { lookup.want(game(it)) }
        ids.forEach { awaitLine(it) }
        settle()
        assertTrue("${times.get()} times", times.get() in 1..2)
        assertEquals(ids.toSet(), asked.toSet())
    }

    @Test
    fun `three at a time`() {
        val open = CompletableDeferred<Unit>()
        val lookup = lookup { open.await(); line(2.0) }
        (1..8).forEach { lookup.want(game("q3-$it")) }
        settle()
        assertEquals(3, asked.size)
        open.complete(Unit)
        (1..8).forEach { awaitLine("q3-$it") }
    }

    @Test
    fun `one that couldn't be reached is tried again soon`() {
        var down = true
        val lookup = lookup { if (down) throw IOException("HTTP 503") else line(-7.0) }
        lookup.want(game("q4"))
        settle()
        lookup.want(game("q4"))
        settle()
        assertEquals("not at once", 1, asked.size)
        down = false
        now += SportsSpreadLookup.RETRY_MS + 1
        lookup.want(game("q4"))
        assertEquals(-7.0, awaitLine("q4").home, 0.0)
    }

    @Test
    fun `a game nobody has odds for isn't asked for again and again`() {
        val lookup = lookup { null }
        lookup.want(game("q5"))
        settle()
        now += SportsSpreadLookup.RETRY_MS + 1
        lookup.want(game("q5"))
        settle()
        assertEquals(1, asked.size)
        now += SportsSpreadLookup.LIVE_MS
        lookup.want(game("q5", GameState.POST))
        settle()
        now += SportsSpreadLookup.LIVE_MS + 1
        lookup.want(game("q5", GameState.POST))
        settle()
        assertEquals("over: twice a day is plenty", 2, asked.size)
        assertNull(known("q5"))
    }

    @Test
    fun `the line from before the start stands until the closing one is in`() {
        SportsSpreads.learn(mapOf("q6" to line(-3.0, closed = false)))
        var answer = line(-9.0, closed = false)
        val lookup = lookup { answer }
        lookup.want(game("q6"))
        settle()
        assertEquals("one that isn't the closing line changes nothing", -3.0, known("q6")!!.home, 0.0)
        answer = line(-4.5)
        now += SportsSpreadLookup.LIVE_MS + 1
        lookup.want(game("q6"))
        settle()
        assertEquals(line(-4.5).home, known("q6")!!.home, 0.0)
        assertTrue(known("q6")!!.closed)
    }

    @Test
    fun `a game to come is asked for when the scoreboards leave it without a line`() {
        val lookup = lookup { line(-6.5, closed = false) }
        lookup.want(game("q8-week", GameState.PRE))
        lookup.want(game("q8-today", GameState.PRE))
        SportsSpreads.learn(mapOf("q8-today" to line(-2.0, closed = false)))
        assertEquals(-6.5, awaitLine("q8-week").home, 0.0)
        settle()
        assertEquals("its scoreboard came in meanwhile", listOf("q8-week"), asked)
        assertEquals(-2.0, known("q8-today")!!.home, 0.0)
    }

    @Test
    fun `a game to come without a line yet is asked for again an hour later`() {
        val lookup = lookup { null }
        lookup.want(game("q9", GameState.PRE))
        settle()
        now += SportsSpreadLookup.LIVE_MS + 1
        lookup.want(game("q9", GameState.PRE))
        settle()
        assertEquals(1, asked.size)
        now += SportsSpreadLookup.AHEAD_MS
        lookup.want(game("q9", GameState.PRE))
        settle()
        assertEquals(2, asked.size)
    }

    @Test
    fun `only games without their line are wanted`() {
        val seen = java.util.Collections.synchronizedList(ArrayList<String>())
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) { SportsSpreads.wanted.collect { seen += it.id } }
        SportsSpreads.learn(mapOf("q7-known" to line(1.0), "q7-early" to line(1.0, closed = false)))
        SportsSpreads.want(game("q7-pre", GameState.PRE), now)
        SportsSpreads.want(game("q7-early", GameState.PRE), now)
        SportsSpreads.want(game("q7-far", GameState.PRE), now - 9 * 24 * 3_600_000L)
        SportsSpreads.want(game("q7-off", GameState.OFF), now)
        SportsSpreads.want(game("q7-known"), now)
        SportsSpreads.want(game("q7-live"), now)
        SportsSpreads.want(game("q7-early"), now)
        SportsSpreads.want(game("q7-post", GameState.POST), now)
        settle()
        job.cancel()
        assertEquals(listOf("q7-pre", "q7-live", "q7-early", "q7-post"), seen)
    }
}
