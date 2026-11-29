package com.nuvio.tv.remote.helper

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.nuvio.tv.remote.RemoteButton
import com.nuvio.tv.remote.RemoteCatalog
import com.nuvio.tv.remote.RemoteInputOwner
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App buttons (Netflix, YouTube, music…) are taken by Android before any app sees them. The
 * button helper (an accessibility service) gets them first and hands them to Nuvio, but only
 * while Nuvio is on screen and the button has a job here. Everywhere else they work as normal.
 * Everything in here runs on the main thread.
 */
object AppButtons {
    private val runningState = MutableStateFlow(false)
    val running: StateFlow<Boolean> = runningState.asStateFlow()

    /** Set while the Remote buttons screen is listening for a button. */
    var listener: ((KeyEvent) -> Boolean)? = null

    private var activity: WeakReference<Activity>? = null

    internal fun setRunning(value: Boolean) { runningState.value = value }

    fun attach(host: Activity) { activity = WeakReference(host) }
    fun detach(host: Activity) { if (activity?.get() === host) activity = null }

    /** Keys every app already gets. The helper never touches these. */
    fun isOrdinary(code: Int): Boolean = code in ordinaryCodes ||
        code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ||
        code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z ||
        code in KeyEvent.KEYCODE_BUTTON_A..KeyEvent.KEYCODE_BUTTON_MODE ||
        code in KeyEvent.KEYCODE_BUTTON_1..KeyEvent.KEYCODE_BUTTON_16 ||
        code in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9

    internal fun shouldTake(event: KeyEvent): Boolean {
        if (RemoteCatalog.isSystemReserved(event.keyCode) || isOrdinary(event.keyCode)) return false
        val host = activity?.get() ?: return false
        if (!host.isInFront()) return false
        if (listener != null) return true
        if (!host.hasWindowFocus()) return false
        val button = RemoteButton.from(event) ?: return false
        return (host as? RemoteInputOwner)?.remoteInputRouter?.wouldRemap(button) == true
    }

    internal fun deliver(event: KeyEvent) {
        listener?.let { it(event); return }
        val host = activity?.get() ?: return
        if (host.isInFront() && host.hasWindowFocus()) host.dispatchKeyEvent(event)
    }

    /** Not every build carries the helper. */
    fun isAvailable(context: Context): Boolean = runCatching {
        context.packageManager.getServiceInfo(component(context), 0); true
    }.getOrDefault(false)

    fun isOn(context: Context): Boolean = running.value || isTurnedOnInSettings(context)

    private fun isTurnedOnInSettings(context: Context): Boolean {
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull().orEmpty()
        val mine = component(context)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    private fun component(context: Context) = ComponentName(context.packageName, AppButtonHelperService::class.java.name)

    /** Android's Accessibility page; some TVs hide it, so fall back to the main settings. */
    fun openAccessibilitySettings(context: Context): Boolean =
        start(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) || start(context, Intent(Settings.ACTION_SETTINGS))

    /** Android 13+ can grey out the switch for apps installed outside a store until this page allows it. */
    fun needsRestrictedSettingsStep(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun openAppInfo(context: Context): Boolean = start(context,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))

    private fun start(context: Context, intent: Intent): Boolean = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrDefault(false)

    private fun Activity.isInFront(): Boolean =
        (this as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true

    private val ordinaryCodes = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_UP_LEFT, KeyEvent.KEYCODE_DPAD_UP_RIGHT,
        KeyEvent.KEYCODE_DPAD_DOWN_LEFT, KeyEvent.KEYCODE_DPAD_DOWN_RIGHT,
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE,
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL,
        KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
        KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
        KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD, KeyEvent.KEYCODE_MEDIA_STEP_FORWARD, KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD,
        KeyEvent.KEYCODE_MEDIA_RECORD, KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK,
        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_LAST_CHANNEL,
        KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_CAPTIONS,
        KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_PROG_GREEN, KeyEvent.KEYCODE_PROG_YELLOW, KeyEvent.KEYCODE_PROG_BLUE
    )
}
