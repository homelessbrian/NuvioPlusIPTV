package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * The Modern Interface's More sheet (board 16): the channel's actions as tiles, the play bar's own
 * settings as rows, and this channel's pills. Everything the classic gear panel offers is here; its
 * pages (Audio, Subtitles, Sleep timer, Record, Stream info, Screen size, Play bar layout, Quick
 * Channels, Backups order) open in the same sheet.
 */

/** A small capital heading in the Modern sheets ("PLAY BAR", "THIS CHANNEL"). */
@Composable
internal fun GearSection(text: String, top: Boolean = true) {
    LiveText(
        text.uppercase(),
        size = 11.sp, weight = FontWeight.Bold, color = NuvioTheme.colors.TextTertiary,
        modifier = Modifier.padding(start = 6.dp, top = if (top) 10.dp else 0.dp, bottom = 6.dp)
    )
}

private val INFO_BAR_SECONDS = listOf(3, 5, 8, 10, 15, 30)

@Composable
internal fun ModernGearMain(
    first: FocusRequester,
    recording: Boolean,
    isFavorite: Boolean,
    captionsOn: Boolean,
    audioLabel: String,
    sizeLabel: String,
    sleepLabel: String,
    timeAction: String?,
    bell: Triple<String, String, () -> Unit>?,
    hasQuality: Boolean,
    quickSettings: LiveTvSettings,
    background: String,
    onRecord: (() -> Unit)?,
    onStartRecording: (Long?) -> Unit,
    onPage: (String) -> Unit,
    onSizing: () -> Unit,
    onCustomize: () -> Unit,
    onFavorite: () -> Unit,
    onTimeAction: () -> Unit,
    onPrevious: () -> Unit,
    onSearch: (() -> Unit)?,
    onReload: () -> Unit,
    onHide: () -> Unit,
    onSettings: () -> Unit,
    onMultiview: (() -> Unit)?,
    onBackground: () -> Unit,
    onQuickUpdate: ((LiveTvSettings) -> LiveTvSettings) -> Unit,
) {
    val context = LocalContext.current
    class Tile(val icon: ImageVector, val label: String, val value: String?, val tint: Color? = null, val onLong: (() -> Unit)? = null, val run: () -> Unit)
    val tiles = buildList {
        timeAction?.let { add(Tile(Icons.Default.Replay, it, null, run = onTimeAction)) }
        add(Tile(Icons.Default.ClosedCaption, stringResource(R.string.mpb_subtitles), stringResource(if (captionsOn) R.string.mpb_on else R.string.mpb_off)) { onPage("subs") })
        add(Tile(Icons.Default.VolumeUp, stringResource(R.string.mpb_audio_sync), audioLabel.ifBlank { null }) { onPage("audio") })
        if (hasQuality) add(Tile(Icons.Default.HighQuality, stringResource(R.string.mpb_quality), null) { onPage("quality") })
        add(Tile(Icons.Default.Bedtime, stringResource(R.string.mpb_sleep_timer), sleepLabel) { onPage("sleep") })
        if (onRecord != null) add(
            Tile(
                Icons.Default.FiberManualRecord,
                stringResource(if (recording) R.string.mpb_stop_recording else R.string.mpb_record_until),
                if (recording) stringResource(R.string.mpb_recording) else null,
                tint = LIVE_RED,
                // Held: record until it's stopped by hand (as on the classic panel).
                onLong = if (recording) null else ({ onStartRecording(null) }),
                run = if (recording) onRecord else ({ onPage("record") })
            )
        )
        add(Tile(Icons.Default.Info, stringResource(R.string.mpb_stream_info), null) { onPage("info") })
        add(Tile(Icons.Default.Refresh, stringResource(R.string.mpb_reload), null, run = onReload))
        onMultiview?.let { add(Tile(Icons.Default.GridView, stringResource(R.string.mpb_multiview), null, run = it)) }
        add(Tile(Icons.Default.History, stringResource(R.string.mpb_previous), null, run = onPrevious))
        onSearch?.let { add(Tile(Icons.Default.Search, stringResource(R.string.mpb_find_in_nuvio), null, run = it)) }
        bell?.let { (label, value, action) -> add(Tile(Icons.Default.NotificationsNone, label, value, run = action)) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(4).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEachIndexed { c, t ->
                    ModernTile(
                        t.icon, t.label, t.value, t.tint,
                        Modifier.weight(1f).then(if (r == 0 && c == 0) Modifier.focusRequester(first) else Modifier),
                        onLongClick = t.onLong, onClick = t.run
                    )
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

    GearSection(stringResource(R.string.mpb_play_bar))
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SheetRow(stringResource(R.string.mpb_quick_channels), quickChannelsLabel(quickSettings), arrow = true) { onPage("quick") }
        SheetRow(
            stringResource(R.string.mpb_bar_darkness),
            when (background) {
                "darker" -> stringResource(R.string.iptv_settings_standard)
                "solid" -> stringResource(R.string.iptv_settings_darkest)
                else -> stringResource(R.string.iptv_settings_lightest)
            },
            onClick = onBackground
        )
        SheetRow(stringResource(R.string.mpb_play_bar_layout), null, arrow = true, onClick = onCustomize)
        SheetRow(stringResource(R.string.mpb_screen_size), sizeLabel, arrow = true, onClick = onSizing)
        val secs = quickSettings.infoBannerSeconds
        SheetRow(
            stringResource(R.string.mpb_info_bar_stays),
            context.resources.getQuantityString(R.plurals.iptv_settings_seconds, secs, secs)
        ) {
            // OK steps through the same choices as Settings.
            val i = INFO_BAR_SECONDS.indexOf(secs)
            val next = INFO_BAR_SECONDS[(if (i < 0) 0 else i + 1) % INFO_BAR_SECONDS.size]
            onQuickUpdate { it.copy(infoBannerSeconds = next) }
        }
        SheetRow(
            stringResource(R.string.iptv_backup_order_title),
            com.nuvio.tv.ui.screens.settings.backupGroupByLabel(quickSettings), arrow = true
        ) { onPage("backups") }
    }

    GearSection(stringResource(R.string.mpb_this_channel))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SheetPill(stringResource(if (isFavorite) R.string.mpb_favorite_saved else R.string.mpb_favorite), on = isFavorite, onClick = onFavorite)
        SheetPill(stringResource(R.string.mpb_hide_channel), onClick = onHide)
        SheetPill(stringResource(R.string.mpb_settings), onClick = onSettings)
    }
}

/** A tile in the Modern sheet: icon, name and what it's set to. Theme focus ring where the remote is. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ModernTile(
    icon: ImageVector, label: String, value: String?, tint: Color?, modifier: Modifier,
    onLongClick: (() -> Unit)?, onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .height(76.dp)
            .background(if (focused) colors.FocusBackground else Color.White.copy(alpha = 0.06f), shape)
            .border(2.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint ?: colors.TextPrimary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(5.dp))
        LiveText(label, size = 11.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary, maxLines = 1)
        if (value != null) LiveText(value, size = 10.sp, color = colors.TextSecondary, maxLines = 1)
    }
}

@Composable
private fun SheetRow(label: String, value: String?, arrow: Boolean = false, onClick: () -> Unit) {
    GearRow(Modifier.fillMaxWidth().height(40.dp), onClick = onClick) { focused ->
        LiveText(label, size = 14.sp, weight = if (focused) FontWeight.SemiBold else FontWeight.Medium, color = NuvioTheme.colors.TextPrimary, modifier = Modifier.weight(1f))
        value?.let { LiveText(it, size = 13.sp, color = NuvioTheme.colors.TextSecondary) }
        if (arrow) LiveText("›", size = 15.sp, color = NuvioTheme.colors.TextSecondary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SheetPill(label: String, on: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(17.dp)
    Row(
        Modifier.height(34.dp)
            .background(if (focused) colors.FocusBackground else Color.White.copy(alpha = 0.08f), shape)
            .border(2.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiveText(label, size = 13.sp, weight = FontWeight.SemiBold, color = if (on) colors.Secondary else colors.TextPrimary)
    }
}
