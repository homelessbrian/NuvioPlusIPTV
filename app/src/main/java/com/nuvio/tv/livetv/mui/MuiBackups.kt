package com.nuvio.tv.livetv.mui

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
 * The Backups list in the Modern look (board 23): a floating card on the right edge of the video.
 * "BACKUPS · <channel>", "Grouped the way you set in Channel Order" with an Edit order pill, then
 * the headings (a game's channels, each playlist, add-ons) and the rows. The remote is handled by
 * the caller (the same keys as the classic list); this only draws.
 *
 * [keys] is the caller's focus and key handling; it sits on the card.
 */
@Composable
internal fun MuiBackupFlyout(
    keys: Modifier,
    channelName: String,
    count: Int,
    gameTitle: String,
    /** Show the Edit order pill; [editFocused]: the remote is on it. */
    showEdit: Boolean,
    editFocused: Boolean,
    state: LazyListState,
    list: LazyListScope.() -> Unit,
) {
    MuiTheme {
        MuiScale(designWidthDp = 1280f) {
            Box(Modifier.fillMaxSize()) {
                // A soft dark edge so the card reads over any picture.
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.45f to Color.Transparent, 1f to Mui.Scrim)))
                Column(
                    Modifier.align(Alignment.CenterEnd)
                        .padding(24.dp)
                        .width(470.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Mui.Panel.copy(alpha = 0.95f))
                        .then(keys)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MuiText(
                            (stringResource(R.string.iptv_player_backups) + " · " + channelName).uppercase(),
                            size = 13, color = Mui.Dim, strong = true, modifier = Modifier.weight(1f),
                        )
                        MuiText("$count", size = 13, color = Mui.Dim)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MuiText(
                            stringResource(R.string.mbk_grouped, stringResource(R.string.iptv_settings_channel_order)), size = 14, color = Mui.Dim,
                            maxLines = 2, modifier = Modifier.weight(1f),
                        )
                        if (showEdit) MuiBackupEditPill(editFocused)
                    }
                    if (gameTitle.isNotBlank()) MuiText(
                        stringResource(R.string.livetv_backups_also_showing, gameTitle), size = 13, color = Mui.accent, strong = true,
                    )
                    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), content = list)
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

@Composable
private fun MuiBackupEditPill(focused: Boolean) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.height(38.dp).muiCursor(focused, shape, Mui.Card).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { MuiText(stringResource(R.string.mbk_edit_order), size = 14, strong = focused) }
}

/** A heading: a game's channels, a playlist, an add-on or a quality, with how many it holds. */
@Composable
internal fun MuiBackupHeading(text: String, addon: Boolean, count: Int) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        MuiText(text.uppercase(), size = 12, color = Mui.Dim, strong = true, modifier = Modifier.weight(1f, fill = false))
        if (addon) {
            Spacer(Modifier.width(8.dp))
            MuiText(
                stringResource(R.string.livetv_backups_addon_tag).uppercase(), size = 10, color = Mui.Dim, strong = true,
                modifier = Modifier.border(1.dp, Mui.Line, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        MuiText("$count", size = 12, color = Mui.Dim)
    }
}

/**
 * One copy: logo, name and quality badge, where it comes from, what's on (with its progress), and
 * PLAYING NOW on the one you're watching. A game channel shows what its guide says about the game.
 */
@Composable
internal fun MuiBackupRow(
    ch: LiveChannel,
    focused: Boolean,
    playing: Boolean,
    showLogo: Boolean,
    from: String,
    program: EpgProgram?,
    now: Long,
    guide: GuideLine?,
    check: SportsProbeResult?,
    sameChannel: Boolean,
) {
    val shape = RoundedCornerShape(12.dp)
    val quality = backupQuality(ch.name)
    val sub = listOfNotNull(
        from.takeIf { it.isNotBlank() }, ch.group.takeIf { it.isNotBlank() },
        if (sameChannel) stringResource(R.string.livetv_backups_same_channel) else null,
    ).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 2.dp)
            .muiCursor(focused, shape, if (playing) Mui.Raised else Color.Transparent)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showLogo) MuiLogo(ch.logo, 40.dp, name = ch.name)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MuiText(ch.name, size = 16, strong = playing || focused, modifier = Modifier.weight(1f, fill = false))
                if (quality != null) {
                    MuiText(
                        quality, size = 11, strong = true, color = if (playing) Mui.onAccent else Mui.Text,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(if (playing) Mui.accent else Mui.Raised).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (sub.isNotBlank()) MuiText(sub, size = 12, color = Mui.Dim)
            check?.let { SportsProbeStatusLine(it, now) }
            if (guide != null) {
                val gc = guideColor(guide.kind, Mui.accent)
                MuiText(
                    guide.text + (program?.title?.let { " · " + titleMarks(it).title } ?: ""),
                    size = 13, color = gc, strong = true,
                )
            } else MuiText(
                program?.title?.let { titleMarks(it).title } ?: stringResource(R.string.iptv_guide_no_program_info),
                size = 13, color = if (program == null) Mui.Dim else Mui.Text.copy(alpha = 0.85f),
            )
            if (program != null) MuiProgress(program.progress(now), Modifier.padding(top = 3.dp), height = 3.dp)
        }
        if (playing) {
            MuiText(
                stringResource(R.string.mbk_playing_now).uppercase(), size = 11, strong = true, color = Mui.accent,
            )
        }
    }
}
