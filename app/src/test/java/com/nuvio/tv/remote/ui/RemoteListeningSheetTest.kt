@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.nuvio.tv.remote.ui

import android.content.ComponentName
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "Find a button" and "Add a button" hear nothing unless something in the dialog has the highlight. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RemoteListeningSheetTest {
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
    fun theFirstPressIsHeardWithoutMovingTheHighlight() {
        val heard = mutableListOf<Int>()
        compose.setContent {
            NuvioTheme {
                RemoteListeningSheet("Find a button", {}, { heard += it.nativeKeyEvent.keyCode; true }, "cancel", "Cancel") {}
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("cancel").assertIsFocused()

        compose.onNode(isFocused()).performKeyInput { pressKey(Key.ChannelUp) }

        compose.runOnIdle { assertTrue(KeyEvent.KEYCODE_CHANNEL_UP in heard) }
    }
}
