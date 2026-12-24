package com.nuvio.tv.livetv.mui

import org.junit.Assert.assertEquals
import org.junit.Test

class BlockMoveTest {
    private val order = listOf("a", "b", "c", "d", "e", "f")

    @Test fun pickedRowsComeTogetherAtTheHighlight() {
        val picked = setOf("e", "b")
        assertEquals(listOf("a", "c", "d", "b", "e", "f"), BlockMove.gather(order, picked, "e"))
        assertEquals(listOf("a", "b", "e", "c", "d", "f"), BlockMove.gather(order, picked, "b"))
        // The highlight is on a row that isn't picked: they go in front of it.
        assertEquals(listOf("a", "c", "b", "e", "d", "f"), BlockMove.gather(order, picked, "d"))
    }

    @Test fun blockStepsPastOneRowAtATimeAndStopsAtTheEnds() {
        val picked = setOf("b", "c")
        assertEquals(listOf("b", "c", "a", "d", "e", "f"), BlockMove.step(order, picked, -1))
        assertEquals(listOf("a", "d", "b", "c", "e", "f"), BlockMove.step(order, picked, 1))
        assertEquals(listOf("b", "c", "a", "d", "e", "f"), BlockMove.step(order, picked, -8))
        assertEquals(listOf("a", "d", "e", "f", "b", "c"), BlockMove.step(order, picked, 8))
        assertEquals(order, BlockMove.step(order, emptySet(), 1))
    }

    @Test fun endsKeepTheirOwnOrder() {
        assertEquals(listOf("b", "e", "a", "c", "d", "f"), BlockMove.toEnd(order, setOf("e", "b"), top = true))
        assertEquals(listOf("a", "c", "d", "f", "b", "e"), BlockMove.toEnd(order, setOf("e", "b"), top = false))
    }
}
