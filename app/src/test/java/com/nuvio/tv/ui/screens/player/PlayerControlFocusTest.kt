package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class PlayerControlFocusTest {
    @Test fun failedRequestCannotTrapTheNextPress() {
        val pending = PlayerControlFocus()
        pending.queue(true, 22)
        pending.stopWaiting()
        assertFalse(pending.awaitingFocus)
        assertNull(pending.takeDirection())
        assertTrue(pending.releaseArrow(22))
        assertFalse(pending.releaseArrow(22))
    }

    @Test fun onlyAttachedControlsCanTakeDirectionalInput() {
        val shown = PlayerUiState(showControls = true, showLoadingOverlay = false)
        assertTrue(shown.controlsVisible(false))
        assertFalse(shown.controlsVisible(true))
        assertFalse(shown.copy(showLoadingOverlay = true).controlsVisible(false))
        assertFalse(shown.copy(showAudioOverlay = true).controlsVisible(false))
        assertFalse(shown.copy(showSubtitleOverlay = true).controlsVisible(false))
        assertFalse(shown.copy(showSourcesPanel = true).controlsVisible(false))
        assertFalse(shown.copy(showControls = false).controlsVisible(false))
    }

    @Test fun pauseAndRightBeforeCompositionMovesOnce() {
        val pending = PlayerControlFocus()
        pending.queue(true, 22)
        pending.queue(true, 22)
        assertFalse(pending.releaseArrow(21))
        assertTrue(pending.releaseArrow(22))
        assertFalse(pending.releaseArrow(22))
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
