package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class PlayerControlFocusTest {
    @Test fun menuBackOwnsOneReleaseAndDoesNotLeakToTheNextPanel() {
        val pending = PlayerControlFocus()
        pending.beginMenuBack(4)
        assertFalse(pending.finishMenuBack(111))
        // A platform Back callback closes More before the remote's release.
        pending.reset(preserveMenuBack = true)
        assertTrue(pending.finishMenuBack(4))
        assertFalse(pending.finishMenuBack(4))
        pending.beginMenuBack(4)
        pending.reset()
        assertFalse(pending.finishMenuBack(4))
    }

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
