package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class PlayerControlFocusTest {
    @Test fun pauseAndRightBeforeCompositionMovesOnce() {
        val pending = PlayerControlFocus()
        pending.queue(true)
        pending.queue(true)
        assertEquals(true, pending.takeDirection())
        assertNull(pending.takeDirection())
    }

    @Test fun closingMoreViaToggleDiffersFromBackAndDoesNotLeakToNextSession() {
        val pending = PlayerControlFocus()
        pending.keepToggle = true
        assertTrue(pending.consumeToggle())
        assertFalse(pending.consumeToggle())
        pending.queue(false)
        pending.keepToggle = true
        pending.reset()
        assertNull(pending.takeDirection())
        assertFalse(pending.consumeToggle())
    }
}
