package com.nuvio.tv.livetv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpgAssignmentTest {
    private val original = "pl|c1"
    private val copy = ChannelPlacement.keyFor(original, "custom:mine")
    private val picked = EpgAssignment("guide", "c7")

    @Test fun `unassign, then automatic, on an ordinary channel`() {
        assertEquals(EpgAssignment.None, EpgAssignment.toggleUnassigned(original, emptyMap()))
        assertEquals(EpgAssignment.None, EpgAssignment.toggleUnassigned(original, mapOf(original to picked)))
        assertNull(EpgAssignment.toggleUnassigned(original, mapOf(original to EpgAssignment.None)))
    }

    @Test fun `automatic on a copy of an unassigned channel is saved for the copy`() {
        val unassigned = mapOf(original to EpgAssignment.None)
        assertEquals(EpgAssignment.Automatic, EpgAssignment.toggleUnassigned(copy, unassigned))
        assertEquals(EpgAssignment.Automatic, EpgAssignment.toggleUnassigned(copy, unassigned + (copy to EpgAssignment.None)))
        // Pressed again: unassigned again.
        assertEquals(EpgAssignment.None, EpgAssignment.toggleUnassigned(copy, unassigned + (copy to EpgAssignment.Automatic)))
    }

    @Test fun `a copy of a channel with a guide goes back to following it`() {
        assertNull(EpgAssignment.toggleUnassigned(copy, mapOf(copy to EpgAssignment.None)))
        assertNull(EpgAssignment.automaticFor(copy, mapOf(original to picked, copy to EpgAssignment.None)))
    }
}
