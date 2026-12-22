package com.nuvio.tv.livetv.mui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.pm.ApplicationInfo
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/** What decides whether an accessibility service is there to read the screen to someone. [trusted]: from the TV or Google. */
internal data class ScreenService(val feedback: Int, val capabilities: Int, val trusted: Boolean)

/**
 * TV launchers and button mappers install an accessibility service just to see key presses. With one
 * of those on, every highlight move described the whole page to it (5 ms or so of each frame), and
 * nothing listened. Anything that could be reading to someone counts: speech, braille or sound,
 * touch exploration, magnification, and every service from the TV or Google (TalkBack, Switch
 * Access, Voice Access). Vibration alone doesn't: button mappers declare it, and a reader always
 * declares one of the others with it.
 */
internal fun readsScreen(service: ScreenService): Boolean =
    service.trusted || service.feedback and READER_FEEDBACK != 0 || service.capabilities and READER_CAPABILITIES != 0

private const val READER_FEEDBACK = AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_BRAILLE or
    AccessibilityServiceInfo.FEEDBACK_AUDIBLE
private const val READER_CAPABILITIES = AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_TOUCH_EXPLORATION or
    AccessibilityServiceInfo.CAPABILITY_CAN_CONTROL_MAGNIFICATION

private fun screenIsRead(context: Context): Boolean {
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return true
    if (manager.isTouchExplorationEnabled) return true
    val services = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).orEmpty()
    // With none on there is nothing to save, and screen tests still need the descriptions.
    return services.isEmpty() || services.any { info ->
        val app = info.resolveInfo?.serviceInfo?.applicationInfo
        val trusted = app == null || app.packageName.startsWith("com.google.android.") ||
            app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        readsScreen(ScreenService(info.feedbackType, info.capabilities, trusted))
    }
}

/** Leaves the page undescribed while nothing on the TV reads it (see [readsScreen]); no change when something does. */
@Composable
internal fun Modifier.describedWhenRead(): Modifier {
    val context = LocalContext.current.applicationContext
    var read by remember { mutableStateOf(screenIsRead(context)) }
    // Services are switched in the system's settings, so look again on the way back from there.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { read = screenIsRead(context) }
    DisposableEffect(context) {
        val manager = context.getSystemService(AccessibilityManager::class.java)
        val state = AccessibilityManager.AccessibilityStateChangeListener { read = screenIsRead(context) }
        val touch = AccessibilityManager.TouchExplorationStateChangeListener { read = screenIsRead(context) }
        manager?.addAccessibilityStateChangeListener(state)
        manager?.addTouchExplorationStateChangeListener(touch)
        onDispose {
            manager?.removeAccessibilityStateChangeListener(state)
            manager?.removeTouchExplorationStateChangeListener(touch)
        }
    }
    return if (read) this else this.clearAndSetSemantics { }
}
