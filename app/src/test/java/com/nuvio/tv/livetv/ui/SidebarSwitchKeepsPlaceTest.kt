@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class, androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.livetv.ui

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.ModalNavigationDrawer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Turning Modern Sidebar on or off swaps the frame around the pages (a drawer for the old menu,
 * a plain box for the modern one). MainActivity moves the pages between the two, so what a page
 * remembers has to come with them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SidebarSwitchKeepsPlaceTest {

    @get:Rule(order = 0)
    val activity = object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
        }
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private var modern by mutableStateOf(false)
    private var place: MutableState<Int>? = null

    /** A page that remembers where you are, as Settings does. */
    @Composable
    private fun Pages() {
        NavHost(rememberNavController(), startDestination = "settings") {
            composable("settings") {
                val open = rememberSaveable { mutableStateOf(0) }
                SideEffect { place = open }
            }
        }
    }

    @Composable
    private fun Frame(pages: @Composable () -> Unit) {
        if (modern) {
            Box(Modifier.size(600.dp)) { pages() }
        } else {
            ModalNavigationDrawer(drawerContent = { Box(Modifier.size(1.dp)) }) { pages() }
        }
    }

    private fun switchSidebar(to: Boolean) {
        compose.runOnIdle { modern = to }
        compose.waitForIdle()
    }

    @Test
    fun `the page keeps its place when the sidebar is switched both ways`() {
        compose.setContent {
            val pages = remember { movableContentOf { Pages() } }
            Frame(pages)
        }
        compose.runOnIdle { place!!.value = 3 }
        switchSidebar(true)
        compose.runOnIdle { assertEquals(3, place!!.value) }
        compose.runOnIdle { place!!.value = 5 }
        switchSidebar(false)
        compose.runOnIdle { assertEquals(5, place!!.value) }
    }

    @Test
    fun `without moving the pages the place is lost`() {
        compose.setContent { Frame { Pages() } }
        compose.runOnIdle { place!!.value = 3 }
        switchSidebar(true)
        compose.runOnIdle { assertEquals(0, place!!.value) }
    }
}
