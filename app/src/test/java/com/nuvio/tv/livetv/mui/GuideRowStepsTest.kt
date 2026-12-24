/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import androidx.compose.runtime.BroadcastFrameClock
import com.nuvio.tv.livetv.model.EpgProgram
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GuideRowStepsTest {
    @Test fun extendedGridDoesNotExposeOlderCellsWhenMovingToALiveOnlyChannel() {
        val hour = 3_600_000L
        val now = 80 * hour + 20 * 60_000L
        val shows = (0L..84).map { EpgProgram(it * hour, (it + 1) * hour, "Show $it") }
        fun row(days: Int?, kept: Int = 72) = guideRowShows(shows, guideHistoryStart(now, days, kept), 84 * hour)
        assertEquals(listOf("Show 80", "Show 81", "Show 82", "Show 83"), row(null).map { it.title })
        assertEquals("Show 56", row(1).first().title)
        assertEquals("Show 8", row(3).first().title)
        assertEquals("Show 74", row(3, 6).first().title)
        assertTrue(guideRowShows(shows, guideHistoryStart(now, null, 72), 50 * hour).isEmpty())
    }

    @Test fun aShowReplacedByAnUpdateIsReadFromTheNewGuide() {
        val old = EpgProgram(1_000L, 2_000L, "To be announced")
        val new = EpgProgram(1_000L, 3_000L, "The final")
        assertEquals(new, currentListing(old, listOf(EpgProgram(0L, 1_000L, "Before"), new)))
        assertEquals(old, currentListing(old, emptyList()))
        assertNull(currentListing(null, listOf(new)))
    }

    @Test fun rewindUsesTheCurrentChannelsHistoryEvenOnALongerSharedPage() {
        val hour = 3_600_000L
        val shows = (0L..9).map { EpgProgram(it * hour, (it + 1) * hour, "Show $it") }
        val now = 6 * hour + 1
        fun back(from: Int, earliest: Long, rewind: Boolean = true) =
            adjacentGuideShow(shows, from * hour, false, earliest, 10 * hour, rewind)?.title
        assertNull(back(6, now))
        assertNull(back(5, now))
        assertEquals("Show 6", back(7, now))
        assertEquals("Show 4", back(6, 0))
        assertEquals("Show 5", back(6, 0, rewind = false))
        assertEquals("Show 5", back(6, 5 * hour))
        assertNull(back(5, 5 * hour))
    }

    @Test fun onlyRapidTapsInTheSameDirectionWaitForTheTitle() {
        val pace = GuideTitlePace()
        fun tap(direction: Int, time: Long): Long {
            pace.press(direction, time, repeat = false)
            pace.release(direction)
            return pace.waitMs
        }
        assertEquals(0L, tap(21, 0))
        assertEquals(0L, tap(21, 520))
        assertEquals(170L, tap(21, 640))
        assertEquals(170L, tap(21, 750))
        assertEquals(0L, tap(22, 800))
        assertEquals(0L, tap(22, 1100))
        pace.reset()
        assertEquals(0L, tap(22, 1140))
    }

    @Test fun heldTitleSettlesOnItsOwnKeyUpOrWhenLeavingTheGrid() {
        val pace = GuideTitlePace()
        pace.press(21, 0, repeat = false)
        pace.press(21, 480, repeat = true)
        pace.press(21, 788, repeat = true)
        pace.release(22)
        assertEquals(375L, pace.waitMs)
        pace.release(21)
        assertEquals(0L, pace.waitMs)
        pace.press(21, 870, repeat = false)
        assertEquals(0L, pace.waitMs)
        pace.press(21, 1350, repeat = true)
        pace.reset()
        assertEquals(0L, pace.waitMs)
    }

    @Test fun aHoldFromLiveKeepsTheSteadyPace() {
        val repeats = GuideLeftRepeats()
        repeats.start(fromLive = true)
        val events = listOf(1000L, 1050L, 1100L, 1249L, 1250L, 1250L, 1499L, 1500L, 1808L)
        assertEquals(listOf(1000L, 1250L, 1500L, 1808L), events.filter(repeats::accept))
    }

    @Test fun aHoldFromAnEarlierShowTakesEveryRepeat() {
        val repeats = GuideLeftRepeats()
        repeats.start(fromLive = true)
        repeats.accept(1000L)
        repeats.start(fromLive = false)
        val events = listOf(2000L, 2050L, 2100L, 2150L)
        assertEquals(events, events.filter(repeats::accept))
    }

    @Test fun leftAtLiveNeedsAHoldButEarlierShowsAllowTapsAndRepeats() {
        val now = 100L
        val live = EpgProgram(now, now + 1, "Live")
        val past = EpgProgram(now - 1, now, "Earlier")
        val future = EpgProgram(now + 1, now + 2, "Next")
        assertEquals(false, canStepLeft(live, now, catchup = true, held = false))
        assertEquals(true, canStepLeft(live, now, catchup = true, held = true))
        assertEquals(false, canStepLeft(live, now, catchup = false, held = true))
        for (held in listOf(false, true)) {
            assertEquals(true, canStepLeft(future, now, catchup = true, held = held))
            assertEquals(true, canStepLeft(past, now, catchup = true, held = held))
            assertEquals(false, canStepLeft(past, now, catchup = false, held = held))
            assertEquals(true, canStepLeft(future, now, catchup = false, held = held))
        }
    }

    @Test fun aLongPressWithoutRepeatsCountsAsAHold() {
        assertEquals(false, guideKeyWasHeld(downTime = 1_000L, eventTime = 1_120L))
        assertEquals(false, guideKeyWasHeld(downTime = 1_000L, eventTime = 1_499L))
        assertEquals(true, guideKeyWasHeld(downTime = 1_000L, eventTime = 1_500L))
    }

    @Test fun horizontalStepsSkipGapsAndNeverJumpToPinnedShowsOffThePage() {
        val clipped = EpgProgram(15, 35, "Long show")
        val current = EpgProgram(40, 50, "Current")
        val next = EpgProgram(65, 72, "After gap")
        val row = listOf(EpgProgram(80, 90, "Later"), next, current, EpgProgram(10, 20, "Pinned"),
            clipped, EpgProgram(40, 52, "Duplicate start"), EpgProgram(73, 78, "Last"))
        assertEquals(clipped, adjacentGuideShow(row, 40, false, 20, 80))
        assertEquals(next, adjacentGuideShow(row, 40, true, 20, 80))
        assertNull(adjacentGuideShow(row, 15, false, 20, 80))
        assertNull(adjacentGuideShow(row, 73, true, 20, 80))
    }

    @Test fun mediaKeysAlwaysLeaveTheCurrentShowEvenWhenItLastsSixHours() {
        val hour = 3_600_000L
        val row = listOf(
            EpgProgram(11 * hour, 12 * hour, "Earlier"),
            EpgProgram(12 * hour, 13 * hour, "Before"),
            EpgProgram(13 * hour, 19 * hour + hour / 2, "Football"),
            EpgProgram(19 * hour + hour / 2, 20 * hour, "After"),
        )
        fun jump(index: Int, forward: Boolean) =
            adjacentGuideShow(row, row[index].startMs, forward, 0, 24 * hour, jump = true)
        assertEquals(row[2], jump(0, true))
        assertEquals(row[3], jump(2, true))
        assertEquals(row[0], jump(2, false))
        assertNull(jump(3, true))
    }

    @Test fun anEmptyCellCanOnlyRequestEarlierListingsOnACatchupHold() {
        assertEquals(false, canStepLeft(null, 100L, catchup = true, held = false))
        assertEquals(false, canStepLeft(null, 100L, catchup = false, held = true))
        assertEquals(true, canStepLeft(null, 100L, catchup = true, held = true))
    }

    @Test fun rapidStepsUseThePendingRowAndReverseBeforeTheNextFrame() {
        val clock = BroadcastFrameClock()
        runTest(clock) {
            val steps = GuideRowSteps()
            val landed = mutableListOf<Int>()
            for (delta in listOf(1, 1, 1, 1, -1)) {
                val from = steps.pending ?: 20
                steps.move(from, from + delta, this) { landed.add(it) }
            }
            runCurrent()
            clock.sendFrame(1L)
            runCurrent()
            assertEquals(listOf(23), landed)
            assertNull(steps.pending)
        }
    }

    @Test fun inputDuringAttachmentIsNotLostAndLeavingCancelsOutstandingMoves() {
        val clock = BroadcastFrameClock()
        runTest(clock) {
            val steps = GuideRowSteps()
            val attached = CompletableDeferred<Unit>()
            val landed = mutableListOf<Int>()
            steps.move(1, 2, this) { attached.await(); landed.add(it) }
            runCurrent()
            clock.sendFrame(1L)
            runCurrent()
            steps.move(2, 3, this) { landed.add(it) }
            attached.complete(Unit)
            runCurrent()
            clock.sendFrame(2L)
            runCurrent()
            assertEquals(listOf(2, 3), landed)
            steps.move(3, 4, this) { landed.add(it) }
            runCurrent()
            steps.cancel()
            clock.sendFrame(3L)
            runCurrent()
            assertNull(steps.pending)
            assertEquals(listOf(2, 3), landed)
        }
    }

    @Test fun aBurstAdvancesInBoundedStepsAndReversesFromTheRequestedDestination() {
        val clock = BroadcastFrameClock()
        runTest(clock) {
            val steps = GuideRowSteps()
            val landed = mutableListOf<Int>()
            fun step(delta: Int) {
                val from = steps.pending ?: landed.lastOrNull() ?: 0
                steps.move(from, from + delta, this) { landed.add(it) }
                runCurrent()
            }
            step(1)
            clock.sendFrame(1L)
            runCurrent()
            assertEquals(listOf(1), landed)
            repeat(8) { step(1) }
            clock.sendFrame(2L)
            runCurrent()
            assertEquals(listOf(1, 4), landed)
            assertEquals(9, steps.pending)
            repeat(3) { step(-1) }
            clock.sendFrame(3L)
            runCurrent()
            assertEquals(listOf(1, 4, 6), landed)
            assertNull(steps.pending)
        }
    }

    @Test fun burstAcrossFramesKeepsTheRequestedRowEvenWhenFocusIsStillAttaching() {
        val clock = BroadcastFrameClock()
        runTest(clock) {
            val steps = GuideRowSteps()
            var selected = 0
            var expected = 0
            var frame = 0L
            fun renderFrame() {
                runCurrent()
                clock.sendFrame(++frame)
                runCurrent()
            }
            // Eight taps per burst, sometimes reversing while a previous frame is still in flight.
            // One frame to choose the target and a second to attach the focus requester.
            repeat(19) { burst ->
                val delta = if (burst < 14) 1 else -1
                repeat(8) { i ->
                    val from = steps.pending ?: selected
                    steps.move(from, from + delta, this) { row ->
                        androidx.compose.runtime.withFrameNanos { }
                        selected = row
                    }
                    expected += delta
                    if ((i + burst) % 3 == 0) renderFrame()
                }
                if (burst % 2 == 0 && burst < 18) {
                    repeat(12) { renderFrame() }
                    assertEquals(expected, selected)
                    assertNull(steps.pending)
                }
            }
            repeat(12) { renderFrame() }
            assertEquals(72, selected)
            assertNull(steps.pending)
        }
    }

    @Test fun rewindFromLiveLoadsTheTwoHourTargetBeforeFallingBackToAnAdjacentCell() {
        val hour = 3_600_000L
        val live = 16 * hour
        val page = GuideTimeline(15 * hour, 24 * hour, 48 * hour)
        val shows = (0L..48).map { EpgProgram(it * hour / 2, (it + 1) * hour / 2, "Show $it") }
        assertTrue(page.needsJumpPage(live, false, 0, live + hour / 2))
        assertEquals(false, page.needsJumpPage(live, false, live, live + hour / 2))
        val earlier = page.earlier(0)
        fun back(jump: Boolean) = adjacentGuideShow(shows, live, false, earlier.start, earlier.end, jump)?.startMs
        assertEquals(14 * hour, back(true))
        assertEquals(live - hour / 2, back(false))
        assertTrue(page.needsJumpPage(23 * hour, true, live, 24 * hour))
        assertEquals(false, page.copy(limit = page.end).needsJumpPage(23 * hour, true, live, 24 * hour))
    }
}
