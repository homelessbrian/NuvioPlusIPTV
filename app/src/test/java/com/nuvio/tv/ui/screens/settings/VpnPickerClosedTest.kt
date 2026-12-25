package com.nuvio.tv.ui.screens.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A picker that closes by itself leaves nothing on screen, so the page has to say something. */
class VpnPickerClosedTest {
    @Test fun closedAtOnceNeverOpened() {
        assertTrue(pickerNeverOpened(0L))
        assertTrue(pickerNeverOpened(900L))
    }

    @Test fun leftOpenForAWhileWasBackedOutOf() {
        assertFalse(pickerNeverOpened(1_500L))
        assertFalse(pickerNeverOpened(20_000L))
    }
}
