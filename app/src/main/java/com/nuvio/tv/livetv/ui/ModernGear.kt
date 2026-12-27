package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.AspectRatio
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
import androidx.compose.ui.text.style.TextAlign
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
        size = 11.sp, weight = FontWeight.Bold, color = com.nuvio.tv.livetv.mui.Mui.Dim,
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
    /** The bar shows Remind me (Play bar layout): then it's not repeated here. */
    bellOnBar: Boolean,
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
    // Board 53: only what the play bar doesn't already have (Audio, Favorite, Go live and Remind me are on it).
    val tiles = buildList {
        timeAction?.let { add(Tile(Icons.Default.Replay, it, null, run = onTimeAction)) }
        add(Tile(Icons.Default.ClosedCaption, stringResource(R.string.mpb_subtitles), stringResource(if (captionsOn) R.string.mpb_on else R.string.mpb_off)) { onPage("subs") })
        add(Tile(Icons.Default.AspectRatio, stringResource(R.string.mpb_screen_size), sizeLabel, run = onSizing))
        add(Tile(Icons.Default.Bedtime, stringResource(R.string.mpb_sleep_timer), sleepLabel) { onPage("sleep") })
        if (hasQuality) add(Tile(Icons.Default.HighQuality, stringResource(R.string.mpb_quality), null) { onPage("quality") })
        if (onRecord != null) add(
            Tile(
                Icons.Default.FiberManualRecord,
                if (recording) stringResource(R.string.mpb_stop_recording) else stringResource(R.string.mpb_record) + "…",
                if (recording) stringResource(R.string.mpb_recording) else null,
                tint = LIVE_RED,
                // Held: record until it's stopped by hand (as on the classic panel).
                onLong = if (recording) null else ({ onStartRecording(null) }),
                run = if (recording) onRecord else ({ onPage("record") })
            )
        )
        add(Tile(Icons.Default.Info, stringResource(R.string.mpb_stream_info), null) { onPage("info") })
        add(Tile(Icons.Default.Refresh, stringResource(R.string.iptv_gear_reload_stream), null, run = onReload))
        add(Tile(Icons.Default.History, stringResource(R.string.mpb_last_channel), null, run = onPrevious))
        onMultiview?.let { add(Tile(Icons.Default.GridView, stringResource(R.string.iptv_gear_add_to_multiview), null, run = it)) }
        onSearch?.let { add(Tile(Icons.Default.Search, stringResource(R.string.mpb_find_in_nuvio), null, run = it)) }
        // Remind me lives on the bar; here only when it's switched off in Play bar layout.
        if (!bellOnBar) bell?.let { (label, value, action) -> add(Tile(Icons.Default.NotificationsNone, label, value, run = action)) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(4).forEachIndexed { r, row ->
            // A row is as tall as its tallest tile, so a long name and its state both fit.
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        val limited = com.nuvio.tv.settings.sharing.rememberLimitedNote()
        SheetRow(stringResource(R.string.mpb_play_bar_layout), null, arrow = true, onClick = onCustomize)
        SheetRow(stringResource(R.string.mpb_quick_channels), limited.with(quickChannelsLabel(quickSettings), "live/panel_row"), arrow = true) { onPage("quick") }
        SheetRow(
            stringResource(R.string.mpb_bar_darkness),
            limited.with(
                when (background) {
                    "darker" -> stringResource(R.string.iptv_settings_standard)
                    "solid" -> stringResource(R.string.iptv_settings_darkest)
                    else -> stringResource(R.string.iptv_settings_lightest)
                },
                "live/panel_background"
            ),
            onClick = onBackground
        )
        val secs = quickSettings.infoBannerSeconds
        SheetRow(
            stringResource(R.string.mpb_info_bar_stays),
            limited.with(context.resources.getQuantityString(R.plurals.iptv_settings_seconds, secs, secs), "live/banner_seconds")
        ) {
            // OK steps through the same choices as Settings.
            val i = INFO_BAR_SECONDS.indexOf(secs)
            val next = INFO_BAR_SECONDS[(if (i < 0) 0 else i + 1) % INFO_BAR_SECONDS.size]
            onQuickUpdate { it.copy(infoBannerSeconds = next) }
        }
    }
    Box(Modifier.padding(horizontal = 6.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // Asks first (board 57): it hides the channel and moves on to the next one.
        SheetRow(stringResource(R.string.mpb_hide_channel) + "…", null, color = Color(0xFFFFB4B4), onClick = onHide)
        SheetRow(stringResource(R.string.mpb_all_live_settings), null, arrow = true, onClick = onSettings)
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
            .heightIn(min = 84.dp)
            .fillMaxHeight()
            .muiRowFocus(focused, shape, com.nuvio.tv.livetv.mui.Mui.Raised.copy(alpha = 0.7f))
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint ?: colors.TextPrimary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(5.dp))
        // Translated names run long: the name, and what it's set to, can each take a second line.
        LiveText(label, size = 11.sp, weight = FontWeight.SemiBold, color = colors.TextPrimary, maxLines = 2, align = TextAlign.Center)
        if (value != null) LiveText(value, size = 10.sp, color = colors.TextSecondary, maxLines = 2, align = TextAlign.Center)
    }
}

@Composable
private fun SheetRow(label: String, value: String?, arrow: Boolean = false, color: Color? = null, onClick: () -> Unit) {
    GearRow(Modifier.fillMaxWidth().height(42.dp), onClick = onClick) { focused ->
        LiveText(label, size = 15.sp, weight = if (focused) FontWeight.SemiBold else FontWeight.Medium, color = color ?: NuvioTheme.colors.TextPrimary, modifier = Modifier.weight(1f))
        value?.let { LiveText(it, size = 13.sp, color = NuvioTheme.colors.TextSecondary) }
        if (arrow) LiveText("›", size = 15.sp, color = NuvioTheme.colors.TextSecondary)
    }
}
