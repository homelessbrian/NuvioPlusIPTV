package com.nuvio.tv.ui.screens.ambient

import android.view.KeyEvent
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Live TV fork: full-screen players that open in their own window (NuTube videos and Shorts, Music's Now playing).
 * Remote presses in such a window never reach the activity, so the idle slideshow kept counting while you
 * watched and was waiting behind the video when it closed.
 */
object AmbientWatching {
    /** How many such players are open right now. The slideshow stays away while this is above 0. */
    val holds = MutableStateFlow(0)
}

/**
 * Put inside a Dialog's content. Every remote press in that window counts as activity, and with [watching]
 * the slideshow is held off for as long as the window is open (the wait starts over when it closes).
 */
@Composable
fun AmbientWatchingWindow(watching: Boolean) {
    val controller = LocalAmbientIdleController.current
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window

    DisposableEffect(window, controller) {
        val original = window?.callback
        if (window != null && original != null && controller != null) {
            window.callback = object : Window.Callback by original {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    controller.onInteraction()
                    return original.dispatchKeyEvent(event)
                }
            }
        }
        onDispose {
            if (window != null && original != null && controller != null) window.callback = original
        }
    }

    DisposableEffect(watching) {
        if (watching) AmbientWatching.holds.update { it + 1 }
        onDispose {
            if (watching) AmbientWatching.holds.update { (it - 1).coerceAtLeast(0) }
        }
    }
}
