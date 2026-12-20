/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.OpenGroup

/** A trip through Home should not turn a continuing preview into a new channel selection. */
internal data class GuideBrowseReturn(val profile: Int, val group: String, val preview: String?) {
    fun keepsGroup(
        activeProfile: Int,
        requested: String?,
        channel: String,
        opening: OpenGroup,
        groups: List<ChannelGroup>,
    ): Boolean =
        profile == activeProfile && group == requested && group != ChannelGroup.SEARCH &&
            opening == OpenGroup.LAST &&
            (preview == null || ChannelPlacement.baseKeyOf(preview) == ChannelPlacement.baseKeyOf(channel)) &&
            groups.any { it.id == group && !it.locked && it.count > 0 }
}
