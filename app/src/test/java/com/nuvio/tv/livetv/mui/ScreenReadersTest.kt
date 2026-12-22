package com.nuvio.tv.livetv.mui

import android.accessibilityservice.AccessibilityServiceInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenReadersTest {
    private val generic = AccessibilityServiceInfo.FEEDBACK_GENERIC

    @Test
    fun `a launcher or button mapper that only watches keys does not read the screen`() {
        assertFalse(readsScreen(ScreenService(generic, AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS, false)))
        assertFalse(readsScreen(ScreenService(generic, AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT, false)))
        // Button Mapper: window content, key presses, gestures and fingerprint gestures, and it vibrates.
        assertFalse(readsScreen(ScreenService(AccessibilityServiceInfo.FEEDBACK_HAPTIC, 201, false)))
    }

    @Test
    fun `speech, braille, touch exploration and the TV's own services do`() {
        assertTrue(readsScreen(ScreenService(AccessibilityServiceInfo.FEEDBACK_SPOKEN, 0, false)))
        assertTrue(readsScreen(ScreenService(AccessibilityServiceInfo.FEEDBACK_BRAILLE or generic, 0, false)))
        assertTrue(readsScreen(ScreenService(AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_HAPTIC, 0, false)))
        assertTrue(readsScreen(ScreenService(generic, AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_TOUCH_EXPLORATION, false)))
        assertTrue(readsScreen(ScreenService(generic, 0, true)))
    }
}
