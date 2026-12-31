package com.nuvio.tv.livetv.mui

import android.content.ComponentName
import android.content.ContextWrapper
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.tv.remote.RemoteAction
import com.nuvio.tv.remote.RemoteBinding
import com.nuvio.tv.remote.RemoteButton
import com.nuvio.tv.remote.RemoteConfiguration
import com.nuvio.tv.remote.RemoteInputOwner
import com.nuvio.tv.remote.RemoteInputRouter
import com.nuvio.tv.remote.RemotePress
import com.nuvio.tv.remote.RemoteScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A button changed for the TV Guide has to reach the guide that is on screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MuiGuideRemoteActionsTest {
    @get:Rule(order = 0)
    val activity = object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
        }
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun changedButtonsStopPlaybackAndOpenTheChannelMenu() {
        fun binding(code: Int, action: RemoteAction) =
            RemoteBinding(RemoteScreen.TV_GUIDE, RemotePress.ONCE, RemoteButton(code), action)
        val configuration = RemoteConfiguration(bindings = listOf(
            binding(KeyEvent.KEYCODE_CHANNEL_UP, RemoteAction.STOP_PLAYBACK),
            binding(KeyEvent.KEYCODE_MEDIA_REWIND, RemoteAction.CHANNEL_MENU)
        ))
        val router = RemoteInputRouter({ configuration }, replay = { false })
        val done = mutableListOf<String>()
        compose.setContent {
            val base = LocalContext.current
            val owner = object : ContextWrapper(base), RemoteInputOwner { override val remoteInputRouter = router }
            CompositionLocalProvider(LocalContext provides owner) {
                MuiGuideRemoteActions(
                    enabled = true, onChannelMenu = { done += "menu" }, onFullscreen = {}, onSearch = {},
                    onLastChannel = {}, onFavorite = {}, onStop = { done += "stop" }
                )
            }
        }
        compose.waitForIdle()
        compose.runOnIdle {
            listOf(KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_REWIND).forEachIndexed { i, code ->
                val at = 1_000L * (i + 1)
                assertTrue(router.dispatch(KeyEvent(at, at, KeyEvent.ACTION_DOWN, code, 0)))
                assertTrue(router.dispatch(KeyEvent(at, at + 50, KeyEvent.ACTION_UP, code, 0)))
            }
            assertEquals(listOf("stop", "menu"), done)
        }
    }
}
