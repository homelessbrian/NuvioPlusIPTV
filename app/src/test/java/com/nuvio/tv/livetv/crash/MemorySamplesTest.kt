package com.nuvio.tv.livetv.crash

import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MemorySamplesTest {
    private fun sample(minute: Long, totalKb: Long? = 600L * 1024, nativeKb: Long? = 200L * 1024) = MemorySample(
        secondsOpen = minute * 60 + 30, totalKb = totalKb, javaKb = 130L * 1024, nativeKb = nativeKb,
        graphicsKb = 90L * 1024, codeKb = 80L * 1024, swapKb = 20L * 1024, freeKb = 150L * 1024,
        boxLow = false, onScreen = true,
    )

    @After
    fun closePlayer() = BackgroundWork.updatePlaybackRoute("")

    /** What [MemorySamples.record] did while the app's own navigation was driven. */
    private class Recording(scope: TestScope) {
        var taken = 0
        /** Whether each sample asked for the split by kind, in order. */
        val split = ArrayList<Boolean>()
        var saved = emptyList<String>()

        init {
            scope.backgroundScope.launch {
                MemorySamples.record(
                    open = BackgroundWork.onDemandPlaying,
                    sample = { full ->
                        split += full
                        MemorySample(
                            secondsOpen = scope.testScheduler.currentTime / 1000, totalKb = 1024, javaKb = 0,
                            nativeKb = 0, graphicsKb = 0, codeKb = 0, swapKb = 0, freeKb = 0, boxLow = false,
                            onScreen = true,
                        ).also { taken++ }
                    },
                    save = { saved = it },
                )
            }
            scope.runCurrent()
        }
    }

    private fun TestScope.open(route: String) {
        BackgroundWork.updatePlaybackRoute(route)
        runCurrent()
    }

    private fun TestScope.minutes(count: Int) {
        advanceTimeBy(count * MemorySamples.EVERY_MS)
        runCurrent()
    }

    @Test
    fun `nothing is read or saved outside a movie or episode`() = runTest {
        val recording = Recording(this)
        open("home")
        open("live_tv_player")
        minutes(10)
        assertEquals(0, recording.taken)
        assertTrue(recording.saved.isEmpty())
    }

    @Test
    fun `it samples as the movie opens, then once a minute`() = runTest {
        val recording = Recording(this)
        open("player/movie")
        assertEquals(1, recording.taken)
        minutes(3)
        assertEquals(4, recording.taken)
        assertEquals(4, recording.saved.size)
    }

    @Test
    fun `only the sample taken as the player opens is split by kind`() = runTest {
        val recording = Recording(this)
        open("player/movie")
        minutes(3)
        open("player/next-episode")
        minutes(1)
        assertEquals(listOf(true, false, false, false, false), recording.split)
        open("home")
        open("player/second")
        minutes(1)
        assertEquals(listOf(true, false), recording.split.takeLast(2))
    }

    @Test
    fun `a quick sample says what is in memory without the split`() {
        val line = sample(2).copy(graphicsKb = null, codeKb = null, quick = true).line()
        assertEquals("    2m30s: in memory 600 · Java 130 · native 200 · swapped 20 · box free 150", line)
    }

    @Test
    fun `sizes are read from the status text and missing ones are null`() {
        val status = "Name:\tnuvio\nVmRSS:\t  492000 kB\nRssAnon:\t  300000 kB\nVmSwap:\t   20480 kB\n"
        assertEquals(492000L, MemorySamples.statusKb(status, "VmRSS"))
        assertEquals(20480L, MemorySamples.statusKb(status, "VmSwap"))
        assertEquals(null, MemorySamples.statusKb(status, "VmHWM"))
        assertEquals(null, MemorySamples.statusKb("", "VmRSS"))
    }

    @Test
    fun `it stops when the movie closes and says so`() = runTest {
        val recording = Recording(this)
        open("player/movie")
        minutes(2)
        open("home")
        minutes(10)
        assertEquals(3, recording.taken)
        assertEquals(MemorySamples.CLOSED, recording.saved.last())
        assertEquals(4, recording.saved.size)
    }

    @Test
    fun `changing source or episode in the player carries the history on`() = runTest {
        val recording = Recording(this)
        open("player/first")
        minutes(2)
        open("player/first") // a source change keeps the route
        open("player/next-episode")
        minutes(2)
        assertEquals(5, recording.taken)
        assertEquals(5, recording.saved.size)
        assertTrue(recording.saved.first().trim().startsWith("0m00s"))
    }

    @Test
    fun `a later movie adds to the same run's history`() = runTest {
        val recording = Recording(this)
        open("player/first")
        open("home")
        minutes(5)
        open("player/second")
        assertEquals(2, recording.saved.size)
        assertTrue(recording.saved.first().trim().startsWith("0m00s"))
        assertTrue(recording.saved.last().trim().startsWith("5m00s"))
    }

    @Test
    fun `a sample that fails does not end the recording`() = runTest {
        var tries = 0
        backgroundScope.launch {
            MemorySamples.record(BackgroundWork.onDemandPlaying, { tries++; throw OutOfMemoryError() }, {})
        }
        open("player/movie")
        minutes(2)
        assertEquals(3, tries)
    }

    @Test
    fun `a line splits the total and counts the rest as other`() {
        assertEquals(
            "    2m30s: total 600 = Java 130 + native 200 + graphics 90 + code 80 + other 100" +
                " · swapped 20 · box free 150",
            sample(2).line(),
        )
    }

    @Test
    fun `values the box would not give are marked, and so is other`() {
        val line = sample(0, nativeKb = null).line()
        assertTrue(line, line.contains("native ?"))
        assertTrue(line, line.contains("other ?"))
    }

    @Test
    fun `a long run keeps the first, one in five and the latest ten`() {
        val history = MemoryHistory()
        (0L..39L).forEach { history.add(sample(it)) }
        val minutes = history.lines().map { it.trim().substringBefore('m').toInt() }
        assertEquals(listOf(0, 5, 10, 15, 20, 25) + (30..39).toList(), minutes)
    }

    @Test
    fun `very long runs stay short and keep the start`() {
        val history = MemoryHistory()
        (0L..2000L).forEach { history.add(sample(it)) }
        val lines = history.lines()
        assertTrue(lines.size <= 1 + MemoryHistory.SPACED_KEPT + MemoryHistory.LATEST_KEPT)
        assertTrue(lines.first().trim().startsWith("0m30s"))
    }

    @Test
    fun `samples are only shown for the run Android closed`() {
        val saved = "123\n" + sample(1).line()
        assertTrue(MemorySamples.section(saved, 123).contains("total 600"))
        assertTrue(MemorySamples.section(saved, 124).contains("no samples"))
        assertTrue(MemorySamples.section(null, 123).contains("no samples"))
    }
}
