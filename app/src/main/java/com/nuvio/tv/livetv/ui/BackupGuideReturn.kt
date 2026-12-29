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

/** A backup changes the stream, not the station the viewer picked in the guide. */
internal data class BackupGuideReturn(val profile: Int, val feed: String, val group: String, val row: String) {
    fun validFor(activeProfile: Int, playing: String?, ui: LiveTvUiState): BackupGuideReturn? {
        if (profile != activeProfile || playing != feed) return null
        if (ui.groups.none { it.id == group && !it.locked && it.count > 0 }) return null
        if (ui.selectedGroupId == group && ui.channels.none { it.key == row }) return null
        return this
    }
}

internal fun LiveTvUiState.backupReturnFor(
    profile: Int,
    station: String,
    feed: String,
    previous: BackupGuideReturn?,
): BackupGuideReturn? {
    previous?.validFor(profile, station, this)?.let { return it.copy(feed = feed) }
    if (selectedGroupId == ChannelGroup.SEARCH || groups.none { it.id == selectedGroupId && !it.locked }) return null
    val representative = rowKey(station)
    val original = ChannelPlacement.baseKeyOf(station)
    val row = channels.firstOrNull { it.key == representative }
        ?: channels.firstOrNull { ChannelPlacement.baseKeyOf(it.key) == original }
        ?: return null
    return BackupGuideReturn(profile, feed, selectedGroupId, row.key)
}

/**
 * The channel [playing] when the backup [origin] takes its place: it is that station itself, or
 * another copy of it ([before] is the backup playing until now). Null when a copy of a different
 * station was picked, e.g. in the guide: that is a change of channel, so Last Channel goes back to it.
 */
internal fun LiveTvUiState.replacedByBackup(playing: String?, origin: BackupGuideReturn?, before: BackupGuideReturn?): String? {
    if (playing == null || origin == null) return null
    val sameRow = rowKey(playing) == origin.row || ChannelPlacement.baseKeyOf(playing) == ChannelPlacement.baseKeyOf(origin.row)
    val sameStation = before != null && before.feed == playing && before.group == origin.group && before.row == origin.row
    return playing.takeIf { sameRow || sameStation }
}
