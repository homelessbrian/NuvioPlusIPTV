package com.nuvio.tv

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/** True for a held direction key, or presses of one axis following each other closely. */
internal class BurstDetector {
    private var last = -1L
    private var axis = 0

    fun press(horizontal: Boolean, time: Long, repeat: Int): Boolean {
        val current = if (horizontal) 1 else 2
        val burst = repeat > 0 || (current == axis && time - last in 0..145)
        last = time
        axis = current
        return burst
    }
}

/**
 * Whether the remote is moving quickly right now, so optional work (artwork downloads, previews,
 * listings, matching) can wait until it stops. Never consumes a key. Main thread only.
 */
internal object RemoteMotion {
    /** A low-memory device: fewer downloads and decodes at once. */
    var constrained = false
        private set

    fun configure(lowRam: Boolean) {
        constrained = lowRam
    }

    /** When a direction key was last pressed (uptime). */
    var pressedAt = 0L
        private set

    private val keys = BurstDetector()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val rapid = mutableStateOf(false)
    private val end = Runnable { rapid.value = false }

    fun observe(event: KeyEvent) {
        if (event.action != KeyEvent.ACTION_DOWN) return
        if (!constrained) GpuWake.onPress(android.os.SystemClock.uptimeMillis())
        val horizontal = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> false
            else -> return
        }
        pressedAt = android.os.SystemClock.uptimeMillis()
        if (keys.press(horizontal, event.eventTime, event.repeatCount) || rapid.value) {
            rapid.value = true
            main.removeCallbacks(end)
            main.postDelayed(end, if (constrained) 300L else 200L)
        }
    }

    /** Returns at once unless the remote is moving quickly. */
    suspend fun awaitIdle() {
        if (rapid.value) snapshotFlow { rapid.value }.first { !it }
    }
}
