package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.PlaylistSource

/**
 * [opened] as it is saved now. A settings dialog keeps the copy it was opened with, while a sync or
 * an update can change the source behind it: saving that copy would put the old values back.
 */
internal fun List<PlaylistSource>.latest(opened: PlaylistSource): PlaylistSource = firstOrNull { it.id == opened.id } ?: opened

internal fun List<EpgSource>.latest(opened: EpgSource): EpgSource = firstOrNull { it.id == opened.id } ?: opened
