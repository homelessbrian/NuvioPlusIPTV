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
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GuideRowStepsTest {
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
}
