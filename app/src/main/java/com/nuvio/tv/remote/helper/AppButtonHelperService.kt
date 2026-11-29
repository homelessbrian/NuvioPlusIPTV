package com.nuvio.tv.remote.helper

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Nuvio button helper. Only listens to remote buttons (it never reads the screen), and only keeps
 * one when Nuvio is on screen and that button has a job in Nuvio. Every other press goes on to
 * Android untouched.
 */
class AppButtonHelperService : AccessibilityService() {
    private data class Key(val device: Int, val code: Int, val scan: Int)

    private val main = Handler(Looper.getMainLooper())
    // A press we keep must keep its repeats and release too, or the other app sees half a press.
    private val kept = linkedSetOf<Key>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        AppButtons.setRunning(true)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val key = Key(event.deviceId, event.keyCode, event.scanCode)
        if (key in kept) {
            if (event.action == KeyEvent.ACTION_UP) kept.remove(key)
            forward(event)
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return false
        val take = try { AppButtons.shouldTake(event) } catch (_: Exception) { false }
        if (!take) return false
        if (kept.size >= 8) kept.remove(kept.first())
        kept += key
        forward(event)
        return true
    }

    private fun forward(event: KeyEvent) {
        val copy = KeyEvent(event)
        main.post { try { AppButtons.deliver(copy) } catch (_: Exception) { } }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        kept.clear()
        AppButtons.setRunning(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        AppButtons.setRunning(false)
        super.onDestroy()
    }
}
