/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks

/**
 * Limits the picture to the chosen quality ([limit] 0 or less: no limit). A quality is the picture's short side, so on
 * an upright video, where 1080p is 1080 x 1920, that is its width.
 */
internal fun TrackSelectionParameters.Builder.limitQuality(limit: Int, upright: Boolean): TrackSelectionParameters.Builder = when {
    limit <= 0 -> setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
    upright -> setMaxVideoSize(limit, Int.MAX_VALUE)
    else -> setMaxVideoSize(Int.MAX_VALUE, limit)
}

/** Whether the video's pictures are taller than they are wide. */
internal fun Tracks.hasUprightVideo(): Boolean = groups.any { group ->
    group.type == C.TRACK_TYPE_VIDEO && (0 until group.length).any {
        val format = group.getTrackFormat(it)
        format.width > 0 && format.height > format.width
    }
}
