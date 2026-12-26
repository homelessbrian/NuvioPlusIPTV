package com.nuvio.tv.ui.screens.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The VPN page's trips to the file picker. */
class VpnPickerVisitTest {
    private val visit = PickerVisit()

    @Test fun aSecondPressDoesNotOpenASecondPicker() {
        assertTrue(visit.start(100L))
        assertFalse(visit.start(100L))
        assertFalse(visit.start(60_000L))
    }

    @Test fun addWorksAgainOnceThePickerCloses() {
        assertTrue(visit.start(100L))
        visit.end(200L)
        assertTrue(visit.start(300L))
    }

    @Test fun closedAtOnceNeverShowedAList() {
        visit.start(1_000L)
        assertTrue(visit.end(1_900L))
    }

    @Test fun leftOpenForAWhileWasBackedOutOf() {
        visit.start(1_000L)
        assertFalse(visit.end(2_500L))
    }

    @Test fun aResultWithNoTripSaysNothing() {
        assertFalse(visit.end(5_000L))
    }
}
