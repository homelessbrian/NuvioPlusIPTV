/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.view.View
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
