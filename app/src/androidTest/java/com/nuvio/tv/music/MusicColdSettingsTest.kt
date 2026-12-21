/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class MusicColdSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun enablingBeforeFirstMusicVisitSavesOptionsForOnlyThisProfile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val quality = context.getString(R.string.music_settings_audio_quality)
        val timer = context.getString(R.string.music_settings_sleep_timer)
        val first = -507781
        val second = -507782
        fun clear() {
            for (id in listOf(first, second)) {
                context.getSharedPreferences("nuvio_music_settings_p$id", Context.MODE_PRIVATE).edit().clear().commit()
            }
        }
        clear()
        try {
            var enabled by mutableStateOf(false)
            var profile by mutableStateOf(first)
            assertNull(MusicRuntime.current)
            compose.setContent {
                if (enabled) {
                    MusicSettingsBody(
                        profile = profile,
                        runtime = null,
                        first = null,
                        choice = { label, _, values, selected, select, _ ->
                            BasicText("$label ${values[selected]}", Modifier.clickable {
                                select((selected + 1) % values.size)
                            })
                        },
                        group = { _, content -> Column(content = content) },
                    )
                }
            }
            compose.runOnIdle { enabled = true }
            compose.onNodeWithText("$quality High").performClick()
            compose.onNodeWithText("$quality Low").assertExists()
            compose.onNodeWithText(timer, substring = true).assertDoesNotExist()
            compose.runOnIdle { enabled = false }
            compose.waitForIdle()
            compose.runOnIdle { enabled = true }
            compose.onNodeWithText("$quality Low").assertExists()
            compose.runOnIdle { profile = second }
            compose.onNodeWithText("$quality High").assertExists()
            compose.runOnIdle { profile = first }
            compose.onNodeWithText("$quality Low").assertExists()
            assertNull(MusicRuntime.current)
            val reopened = MusicSettingsStore(first).apply { init(context) }
            assertEquals(MusicAudioQuality.LOW, reopened.audioQuality.value)
        } finally {
            clear()
        }
    }
}
