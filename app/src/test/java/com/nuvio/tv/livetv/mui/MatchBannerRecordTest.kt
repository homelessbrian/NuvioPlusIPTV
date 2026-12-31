@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.nuvio.tv.livetv.mui

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The big banner over My Sports shows the teams' records, as the cards under it do. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w960dp-h540dp")
class MatchBannerRecordTest {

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
    fun theBannerShowsBothRecords() {
        val facts = FaceFacts(names = listOf(FaceName("Penguins", "PIT", "15-21-3"), FaceName("Senators", "OTT", "24-11-5")))
        compose.setContent {
            MatchBanner(CardStyle.SPLIT, facts, Color.Yellow, Color.Red, null, Modifier.width(800.dp).height(SPOTLIGHT_H),
                mark = { _, _ -> }, details = {})
        }
        compose.onNodeWithText("15-21-3").assertIsDisplayed()
        compose.onNodeWithText("24-11-5").assertIsDisplayed()
    }
}
