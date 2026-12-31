package com.nuvio.tv.livetv.mui

import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.sports.GuideLine
import com.nuvio.tv.livetv.sports.guideColor
import com.nuvio.tv.livetv.sports.probe.SportsProbeResult
import com.nuvio.tv.livetv.sports.probe.SportsProbeStatusLine
import com.nuvio.tv.livetv.ui.backupQuality
import com.nuvio.tv.livetv.ui.titleMarks

/**
 * The Backups list in the Modern look: a compact card on the right, just above the play bar and only as tall as its
 * list (it scrolls past about two-thirds of the screen). "Backups · N" with a round Edit order button, then the
 * headings (a game's channels, each playlist, add-ons) and one line per copy. The remote is handled by the caller
 * (the same keys as the classic list); this only draws.
 *
 * [keys] is the caller's focus and key handling; it sits on the card.
 */
@Composable
internal fun MuiBackupFlyout(
    keys: Modifier,
    channelName: String,
    count: Int,
    gameTitle: String,
    /** Show the Edit order button; [editFocused]: the remote is on it. */
    showEdit: Boolean,
    editFocused: Boolean,
    state: LazyListState,
    list: LazyListScope.() -> Unit,
) {
    MuiTheme {
        MuiScale(designWidthDp = 1280f) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                Column(
                    Modifier.align(Alignment.BottomEnd)
                        // Clear of the play bar (and of its seek line when the bar is up).
                        .padding(end = 28.dp, bottom = 150.dp)
                        .width(380.dp)
                        .heightIn(max = maxHeight * 0.66f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Mui.Panel.copy(alpha = 0.96f))
                        .then(keys)
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp)) {
                        Column(Modifier.weight(1f)) {
                            MuiText(stringResource(R.string.iptv_player_backups) + " · $count", size = 16, strong = true)
                            if (channelName.isNotBlank()) MuiText(channelName, size = 12, color = Mui.Dim, keepEnd = true)
                        }
                        if (showEdit) MuiBackupEditPill(editFocused)
                    }
                    if (gameTitle.isNotBlank()) MuiText(
                        stringResource(R.string.livetv_backups_also_showing, gameTitle), size = 12, color = Mui.accent, strong = true,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                    LazyColumn(state = state, modifier = Modifier.fillMaxWidth().weight(1f, fill = false), content = list)
                }
            }
        }
    }
}

/** The remote's highlight, drawn by hand: the list keeps its own cursor, so nothing here takes system focus. */
private fun Modifier.muiCursor(on: Boolean, shape: androidx.compose.ui.graphics.Shape, idle: Color): Modifier =
    this.clip(shape)
        .background(if (on) Mui.Focus else idle)
        .then(if (on) Modifier.border(2.5.dp, Mui.accent, shape) else Modifier)

/** Edit order: a round icon that shows its name only while highlighted, like the other round buttons. */
@Composable
private fun MuiBackupEditPill(focused: Boolean) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.height(34.dp).muiCursor(focused, shape, Mui.Raised).padding(horizontal = if (focused) 12.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.Filled.SwapVert, null, tint = Mui.Text,
            modifier = Modifier.padding(end = if (focused) 6.dp else 0.dp).height(18.dp).width(18.dp),
        )
        if (focused) MuiText(stringResource(R.string.mbk_edit_order), size = 13, strong = true)
    }
}

/** A heading: a game's channels, a playlist, an add-on or a quality, with how many it holds. */
@Composable
internal fun MuiBackupHeading(text: String, addon: Boolean, count: Int) {
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        // The name takes all the room beside the count: sharing it with an empty space cut names at half the width.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            MuiText(text.uppercase(), size = 11, color = Mui.Dim, strong = true, modifier = Modifier.weight(1f, fill = false))
            if (addon) {
                Spacer(Modifier.width(8.dp))
                MuiText(
                    stringResource(R.string.livetv_backups_addon_tag).uppercase(), size = 10, color = Mui.Dim, strong = true,
                    modifier = Modifier.border(1.dp, Mui.Line, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        MuiText("$count", size = 11, color = Mui.Dim)
    }
}

/**
 * One copy on one line: name, quality badge and a ▶ on the one you're watching. Only the highlighted copy opens up to
 * show where it comes from and what's on; a game channel always shows what its guide says about the game.
 * [showLogo] is kept for the caller: the copies are all the same channel, so the list no longer shows logos.
 */
@Composable
internal fun MuiBackupRow(
    ch: LiveChannel,
    focused: Boolean,
    playing: Boolean,
    @Suppress("UNUSED_PARAMETER") showLogo: Boolean,
    from: String,
    program: EpgProgram?,
    now: Long,
    guide: GuideLine?,
    check: SportsProbeResult?,
    sameChannel: Boolean,
) {
    val shape = RoundedCornerShape(10.dp)
    val quality = backupQuality(ch.name)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 1.dp)
            .muiCursor(focused, shape, Color.Transparent)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MuiText(
                ch.name, size = 15, strong = playing || focused, color = if (playing) Mui.accent else Mui.Text,
                marquee = focused, keepEnd = true, modifier = Modifier.weight(1f),
            )
            if (quality != null) {
                MuiText(
                    quality, size = 10, strong = true, color = if (playing) Mui.onAccent else Mui.Text,
                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(if (playing) Mui.accent else Mui.Raised).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            if (playing) MuiText("▶", size = 12, color = Mui.accent)
        }
        if (guide != null) {
            MuiText(guide.text, size = 12, color = guideColor(guide.kind, Mui.accent), strong = true)
        }
        if (focused) {
            val sub = listOfNotNull(
                from.takeIf { it.isNotBlank() }, ch.group.takeIf { it.isNotBlank() },
                if (sameChannel) stringResource(R.string.livetv_backups_same_channel) else null,
                if (playing) stringResource(R.string.mbk_playing_now) else null,
            ).joinToString(" · ")
            if (sub.isNotBlank()) MuiText(sub, size = 12, color = Mui.Dim)
            MuiText(
                program?.title?.let { titleMarks(it).title } ?: stringResource(R.string.iptv_guide_no_program_info),
                size = 12, color = if (program == null) Mui.Dim else Mui.Text.copy(alpha = 0.85f),
            )
            if (program != null) MuiProgress(program.progress(now), Modifier.padding(top = 2.dp), height = 3.dp)
        }
        check?.let { SportsProbeStatusLine(it, now) }
    }
}
