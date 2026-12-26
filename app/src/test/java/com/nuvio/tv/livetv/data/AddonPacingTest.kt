package com.nuvio.tv.livetv.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddonPacingTest {
    // Starts above zero: a clock at zero looks like "never slowed down".
    private fun TestScope.pacing() = AddonPacing { currentTime + 1_000L }

    private suspend fun TestScope.send(pacing: AddonPacing, host: String, count: Int): Long {
        val from = currentTime
        repeat(count) { pacing.await(host) }
        return currentTime - from
    }

    @Test fun `a server that never complains is asked at full speed`() = runTest {
        // 400 requests is a 23,000 channel list at 100 a page: under two minutes, not half an hour.
        assertTrue(send(pacing(), "aiostreams.example", 400) in 90_000L..110_000L)
    }

    @Test fun `each refusal pauses and slows that server only`() = runTest {
        val pacing = pacing()
        val sent = pacing.await("one.example")
        assertEquals(5_000L, pacing.tooOften("one.example", sent, null, 1))
        val from = currentTime
        val later = pacing.await("one.example")
        assertEquals(5_000L, currentTime - from)
        // Now 10 in 5 seconds: the one just sent and 9 more go at once, the next one waits.
        assertEquals(0L, send(pacing, "one.example", 9))
        assertTrue(send(pacing, "one.example", 1) >= 5_000L)
        assertEquals(0L, send(pacing, "two.example", 20))
        assertEquals(10_000L, pacing.tooOften("one.example", later, null, 2))
    }

    @Test fun `refusals of requests sent together slow it one step`() = runTest {
        val pacing = pacing()
        val sent = List(4) { pacing.await("one.example") }
        sent.forEach { pacing.tooOften("one.example", it, null, 1) }
        send(pacing, "one.example", 1)
        assertEquals(0L, send(pacing, "one.example", 9))
    }

    @Test fun `the server's own pause is kept, within a minute`() = runTest {
        val pacing = pacing()
        assertEquals(30_000L, pacing.tooOften("one.example", pacing.await("one.example"), 30L, 1))
        assertEquals(60_000L, pacing.tooOften("one.example", pacing.await("one.example"), 600L, 1))
    }

    @Test fun `the normal speed comes back after ten quiet minutes`() = runTest {
        val pacing = pacing()
        pacing.tooOften("one.example", pacing.await("one.example"), null, 1)
        kotlinx.coroutines.delay(11 * 60_000L)
        assertEquals(0L, send(pacing, "one.example", 20))
    }

    @Test fun `a server that keeps refusing ends up at 12 a minute`() = runTest {
        val pacing = pacing()
        repeat(4) { pacing.tooOften("one.example", pacing.await("one.example"), null, 1) }
        kotlinx.coroutines.delay(61_000L)
        assertEquals(0L, send(pacing, "one.example", 12))
        assertTrue(send(pacing, "one.example", 1) >= 60_000L)
    }

    @Test fun `an add-on on the home network waits only after a refusal`() = runTest {
        val pacing = pacing()
        assertEquals(0L, send(pacing, "192.168.1.5", 500))
        pacing.tooOften("192.168.1.5", pacing.await("192.168.1.5"), null, 1)
        assertEquals(5_000L, send(pacing, "192.168.1.5", 100))
    }
}
