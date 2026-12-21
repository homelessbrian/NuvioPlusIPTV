/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.view.KeyEvent
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MusicNowPlayingDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun backClosesOnlyTheTopPanelAcrossPlaybackUpdatesAndReopen() {
        var open by mutableStateOf(true)
        var status by mutableStateOf("Loading")
        var closes = 0
        lateinit var panels: NowPlayingPanels
        compose.setContent {
            if (open) {
                MusicNowPlayingDialog(onClose = { closes++; open = false }) { current ->
                    panels = current
                    BasicText(when {
                        current.showPlaylistPicker -> "Playlist picker"
                        current.lyricsExpanded -> "Expanded lyrics"
                        else -> status
                    })
                }
            } else {
                BasicText("Music home")
            }
        }

        fun shown(text: String) = compose.onNodeWithText(text).assertIsDisplayed()
        fun back() {
            compose.waitForIdle()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.waitForIdle()
        }

        shown("Loading")
        compose.runOnIdle { status = "Sign in to play this track." }
        shown("Sign in to play this track.")
        compose.runOnIdle { panels.lyricsExpanded = true }
        shown("Expanded lyrics")
        compose.runOnIdle { panels.showPlaylistPicker = true }
        shown("Playlist picker")
        compose.runOnIdle { status = "Playing" }
        back()
        shown("Expanded lyrics")
        back()
        shown("Playing")
        compose.runOnIdle { assertEquals(0, closes) }
        back()
        shown("Music home")
        compose.runOnIdle {
            assertEquals(1, closes)
            status = "Next track"
            open = true
        }
        shown("Next track")
        back()
        shown("Music home")
        compose.runOnIdle { assertEquals(2, closes) }
    }
}
