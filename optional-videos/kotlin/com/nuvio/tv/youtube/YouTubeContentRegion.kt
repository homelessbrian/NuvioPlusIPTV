/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/youtube/YouTubeContentRegion.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import com.liskovsoft.googlecommon.common.locale.LocaleManager

/** Which country's videos YouTube should show. Blank means the device's own region. */
internal object YouTubeContentRegion {
    /** Applies the saved choice before the YouTube feeds load. */
    fun apply(context: Context) {
        LocaleManager.setCountryOverride(YouTubeSettings.contentRegion(context).takeIf { it.isNotBlank() })
    }
}
