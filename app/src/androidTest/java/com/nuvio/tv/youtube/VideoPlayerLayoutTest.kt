/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.view.LayoutInflater
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TimeBar
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import org.junit.Assert.assertNotNull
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
            val player = LayoutInflater.from(instrumentation.targetContext)
                .inflate(R.layout.nuvio_videos_player, null) as PlayerView
            // These calls throw if the host layout replaced the controller.
            player.setShowSubtitleButton(true)
            player.setExtraAdGroupMarkers(longArrayOf(10_000L), booleanArrayOf(false))
            assertTrue(player.useController)
            assertNotNull(player.subtitleView)
            assertTrue(player.findViewById<View>(androidx.media3.ui.R.id.exo_progress) is TimeBar)
        }
    }
}
