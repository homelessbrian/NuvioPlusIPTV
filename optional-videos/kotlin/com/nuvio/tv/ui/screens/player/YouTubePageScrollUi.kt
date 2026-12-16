/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/ui/screens/player/YouTubePageScrollUi.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.ui.screens.player

/**
 * Temporary switch for the slide-up chapters/recommendations page on YouTube videos.
 *
 * The page-scroll work is being evaluated in its own worktree. Keep it out of the main
 * build (and its releases) until the interaction is approved. Flip this to true to bring
 * the page back without restoring the rest of the changes.
 */
internal object YouTubePageScrollUi {
    const val ENABLED = false
}
