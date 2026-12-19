/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.ui.PlayerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.R as MediaR
import androidx.media3.ui.TimeBar
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class VideoPlayerLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun backHidesPausedControlsThenReturnsHome() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var player: ExoPlayer
        lateinit var view: PlayerView
        var home = 0
        var closed = 0
        compose.setContent {
            val engine = remember { ExoPlayer.Builder(instrumentation.targetContext).build() }
            DisposableEffect(engine) {
                player = engine
                engine.setMediaSource(SilenceMediaSource.Factory().setDurationUs(60_000_000L).createMediaSource())
                engine.prepare()
                onDispose { engine.release() }
            }
            Dialog(
                onDismissRequest = { handleVideoBack(engine, view, { home++ }, { closed++ }) },
                properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
            ) {
                AndroidView(factory = { context ->
                    createVideoPlayerView(context).also {
                        view = it
                        it.player = engine
                        it.requestFocus()
                    }
                }, onRelease = { it.player = null })
            }
        }
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            compose.runOnUiThread { player.playbackState == Player.STATE_READY && view.isControllerFullyVisible }
        }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.runOnIdle {
            assertFalse(player.playWhenReady)
            assertFalse(view.isControllerFullyVisible)
            assertEquals(0, home)
            assertEquals(0, closed)
        }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.runOnIdle {
            assertEquals(1, home)
            assertEquals(1, closed)
        }
    }

    @Test
    fun videosRetainMediaControlsWhenTheHostOverridesTheDefaultPlayerLayout() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val player = createVideoPlayerView(instrumentation.targetContext)
            player.setExtraAdGroupMarkers(longArrayOf(10_000L), booleanArrayOf(false))
            assertTrue(player.useController)
            assertNotNull(player.subtitleView)
            assertTrue(player.findViewById<View>(MediaR.id.exo_progress) is TimeBar)
        }
    }

    @Test
    fun onlyTheControlsHaveBackingsAndEachHasADistinctFocusState() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val player = createVideoPlayerView(instrumentation.targetContext)
            assertNull(player.findViewById<View>(MediaR.id.exo_controls_background).background)
            for (id in listOf(
                MediaR.id.exo_play_pause, MediaR.id.exo_rew_with_amount, MediaR.id.exo_ffwd_with_amount,
                MediaR.id.exo_progress, MediaR.id.exo_subtitle, MediaR.id.exo_settings
            )) {
                val background = player.findViewById<View>(id).background
                background.state = intArrayOf(android.R.attr.state_enabled)
                val idle = background.current
                background.state = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_focused)
                assertNotSame(player.resources.getResourceEntryName(id), idle, background.current)
            }
        }
    }
}
