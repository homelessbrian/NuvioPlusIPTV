package com.nuvio.tv.livetv.ui

import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveSubtitleAppearance
import com.nuvio.tv.livetv.model.PanelRowList
import com.nuvio.tv.livetv.model.PanelRowLists
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * ⚙ on the full-screen bar: everything that isn't play, back 30 and forward 30. Record, Audio,
 * Subtitles and Favorite as tiles along the top, the rest underneath in two columns, then
 * "Play bar layout" (a page of switches, the bar changing underneath as you go) and Settings.
 * A glass panel just above the bar ([bottom] = how far up from the bottom of the screen).
 */
@Composable
internal fun GearPanel(
    /** Page to open on: "" (main), "audio", "subs", "sleep", "size" or "info". */
    startPage: String = "",
    audioOptions: List<com.nuvio.tv.livetv.player.LiveTrackOption>,
    subtitleOptions: List<com.nuvio.tv.livetv.player.LiveTrackOption>,
    moreSubtitleOptions: List<com.nuvio.tv.livetv.player.LiveTrackOption>,
    subtitleNote: String?,
    onPickAudio: (com.nuvio.tv.livetv.player.LiveTrackOption) -> Unit,
    /** This channel's audio sync in ms (+ = sound later) and changing it; null: not offered. */
    audioSyncMs: Int = 0,
    onAudioSync: ((Int) -> Unit)? = null,
    /** null = captions off. */
    onPickSubtitle: (com.nuvio.tv.livetv.player.LiveTrackOption?) -> Unit,
    /** null = off. */
    onPickSleep: (Int?) -> Unit,
    streamInfo: () -> List<Pair<String, String>>,
    bottom: Dp,
    background: String,
    isFavorite: Boolean,
    recording: Boolean,
    audioLabel: String,
    captionsOn: Boolean,
    sizeLabel: String,
    /** Every screen size (Fit, Crop…) with whether it's the one on; shown on the Screen size page. */
    sizeOptions: List<Pair<String, Boolean>>,
    onPickSize: (Int) -> Unit,
    sleepLabel: String,
    /** "Watch from the beginning" (live, catch-up channel), "Back to live" (replay) or "Go live" (paused). */
    timeAction: String?,
    hidden: Set<String>,
    /** Live TV settings now, for Quick Channels, the info bar and subtitle appearance. */
    quickSettings: com.nuvio.tv.livetv.model.LiveTvSettings,
    /** Every group that can be added to Quick Channels (asked when its pages open). */
    quickGroups: () -> List<RowGroupOption>,
    onQuickUpdate: ((com.nuvio.tv.livetv.model.LiveTvSettings) -> com.nuvio.tv.livetv.model.LiveTvSettings) -> Unit,
    /** Playlist id → name in the app's order, and the live-stream add-ons: Backups & game channels' order. */
    backupPlaylists: Map<String, String> = emptyMap(),
    backupAddons: suspend () -> List<String> = { emptyList() },
    /** Cycles how dark the play bar is (Standard, Darker, Solid). */
    onBackground: () -> Unit,
    onToggle: (String) -> Unit,
    onReset: () -> Unit,
    /** Stops the recording running on this channel (Record while it's recording). Null: Record isn't offered. */
    onRecord: (() -> Unit)?,
    /** Starts recording until [stopAtMs]; null = until it's stopped by hand. */
    onStartRecording: (stopAtMs: Long?) -> Unit = {},
    /** When "Until the show ends" would stop (with Keep Recording After); null with no listing. */
    showEndStopMs: Long? = null,
    onFavorite: () -> Unit,
    onTimeAction: () -> Unit,
    onPrevious: () -> Unit,
    onSearch: (() -> Unit)?,
    /** The Calendar's bell: its name, its state ("On" / "Off"), and ringing it. */
    bell: Triple<String, String, () -> Unit>? = null,
    /** Remind me is on the play bar (then More doesn't repeat it). */
    bellOnBar: Boolean = false,
    onReload: () -> Unit,
    onHide: () -> Unit,
    onSettings: () -> Unit,
    onDismiss: () -> Unit,
    /** "Add to Multiview" for the channel on screen (null where it does not apply). */
    onMultiview: (() -> Unit)? = null,
    /** Modern Interface: the channel's name for the sheet's heading. */
    channelName: String = "",
    /** A video's picture qualities (label, picked) and picking one; empty: no Quality page. */
    qualityOptions: List<Pair<String, Boolean>> = emptyList(),
    onPickQuality: (Int) -> Unit = {},
) {
    val modern = ModernLook.on
    var customizing by remember { mutableStateOf(false) }
    var sizing by remember { mutableStateOf(startPage == "size") }
    // "audio", "subs", "sleep" or "info" while one of those pages is open.
    // Hide channel asks first in the Modern look (board 57).
    var confirmHide by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(startPage.takeIf { it in setOf("audio", "subs", "sleep", "info", "quality") } ?: "") }
    val first = remember { FocusRequester() }
    BackHandler {
        when {
            // Quick Channels' pages sit under Play bar layout: Back goes up one page at a time.
            page == "quickAdd" -> page = "quick"
            page == "recordTime" -> page = "record"
            page == "quick" -> page = ""
            page == "backups" -> page = ""
            customizing || sizing || page != "" -> { customizing = false; sizing = false; page = "" }
            else -> onDismiss()
        }
    }
    LaunchedEffect(customizing, sizing, page) { delay(60); runCatching { first.requestFocus() } }

    // Opened by holding OK: that press is still down. Its repeats and its release must not
    // click whatever the panel highlights first (Record), which started a recording by itself.
    val openedAt = remember { android.os.SystemClock.uptimeMillis() }
    // Follows Interface size, like the Modern pages.
    LiveInterfaceSize {
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            val k = e.nativeKeyEvent.keyCode
            val okKey = k == android.view.KeyEvent.KEYCODE_DPAD_CENTER || k == android.view.KeyEvent.KEYCODE_ENTER ||
                k == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER || k == android.view.KeyEvent.KEYCODE_BUTTON_A
            okKey && (
                android.os.SystemClock.uptimeMillis() - openedAt < 900 ||
                    (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp && e.nativeKeyEvent.downTime < openedAt)
                )
        }
    ) {
        Column(
            if (modern) {
                // Modern Interface: the same drawer on the right as its other side panels, over the picture
                // (no dimming, so Screen size can be judged; as dark as the play bar).
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(470.dp)
                    .background(muiSheetColor(background))
                    .padding(horizontal = 20.dp, vertical = 26.dp)
                    .verticalScroll(rememberScrollState())
            } else Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 36.dp, bottom = bottom)
                .width(470.dp)
                .glass(glassColor(background), RoundedCornerShape(20.dp))
                .padding(12.dp)
        ) {
            if (modern && page == "" && !sizing && !customizing) {
                // The side panels' heading: a title, and the channel under it.
                Column(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 14.dp)) {
                    LiveText(stringResource(R.string.mpb_more), size = 20.sp, weight = FontWeight.SemiBold)
                    if (channelName.isNotBlank()) LiveText(channelName, size = 14.sp, color = com.nuvio.tv.livetv.mui.Mui.Dim, maxLines = 1)
                }
            }
            if (page == "quick" || page == "quickAdd") {
                QuickChannelsPages(
                    adding = page == "quickAdd",
                    settings = quickSettings,
                    groups = remember(page) { quickGroups() },
                    first = first,
                    onUpdate = onQuickUpdate,
                    onAdd = { page = "quickAdd" }
                )
            } else if (page == "backups") {
                BackupOrderPage(quickSettings, backupPlaylists, backupAddons, first, onQuickUpdate)
            } else if (page != "") {
                // ---- Audio, Subtitles, Sleep timer, Stream info: one page each, like the others
                val title = if (modern) when (page) {
                    "audio" -> stringResource(R.string.mpb_audio); "subs" -> stringResource(R.string.mpb_subtitles)
                    "sleep" -> stringResource(R.string.mpb_sleep_timer); "record" -> stringResource(R.string.mpb_record)
                    "recordTime" -> stringResource(R.string.mpb_record_until); "quality" -> stringResource(R.string.mpb_quality)
                    else -> stringResource(R.string.mpb_stream_info)
                } else when (page) {
                    "audio" -> stringResource(R.string.audio_dialog_title); "subs" -> stringResource(R.string.subtitle_dialog_title); "sleep" -> stringResource(R.string.iptv_gear_sleep_timer)
                    "record" -> stringResource(R.string.iptv_gear_record); "recordTime" -> stringResource(R.string.iptv_gear_record_until); "quality" -> stringResource(R.string.mpb_quality); else -> stringResource(R.string.cd_stream_info)
                }
                val hint = when (page) {
                    "sleep" -> stringResource(R.string.iptv_gear_sleep_hint); "audio" -> stringResource(R.string.iptv_gear_audio_hint)
                    "subs" -> stringResource(R.string.settings_card_depth_fine_tune_hint_tv)
                    "record" -> stringResource(R.string.iptv_gear_record_hint); "recordTime" -> stringResource(R.string.iptv_gear_record_time_hint); else -> null
                }
                if (modern) ModernPageTitle(title, hint) else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                    LiveText(stringResource(R.string.iptv_gear_page_title, title), size = 14.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    hint?.let { LiveText(it, size = 11.sp, color = Color.White.copy(alpha = 0.55f)) }
                }
                Spacer(Modifier.height(6.dp))
                Column(
                    if (modern) Modifier else (if (ModernLook.on) Modifier else Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    var firstSet = false
                    fun f(on: Boolean): Modifier = if (on && !firstSet) { firstSet = true; Modifier.focusRequester(first) } else Modifier
                    @Composable
                    fun choice(label: String, on: Boolean, focusHere: Boolean, indent: Boolean = false, onClick: () -> Unit) {
                        GearRow(Modifier.fillMaxWidth().padding(start = if (indent) 14.dp else 0.dp).then(f(focusHere)), onClick = onClick) { focused ->
                            LiveText(label, size = rowSp, weight = if (focused || on) FontWeight.Bold else FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                            if (on) LiveText("✓", size = rowSp, color = gearText(focused, dim = true))
                        }
                    }
                    when (page) {
                        "audio" -> {
                            if (modern && audioOptions.isNotEmpty()) GearSection(stringResource(R.string.mpb_audio))
                            if (audioOptions.isEmpty()) LiveText(stringResource(R.string.iptv_gear_no_tracks), size = rowSp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(10.dp))
                            val at = audioOptions.indexOfFirst { it.selected }.coerceAtLeast(0)
                            audioOptions.forEachIndexed { i, o -> choice(o.label, o.selected, i == at) { onPickAudio(o) } }
                            if (onAudioSync != null) {
                                if (modern) GearSection(stringResource(R.string.mpb_audio_sync))
                                // Some channels' sound runs ahead of or behind the picture: ◀ ▶ in 50 ms steps, kept for this channel.
                                SubtitleAdjustmentRow(
                                    label = stringResource(R.string.iptv_audio_sync),
                                    valueLabel = when {
                                        audioSyncMs > 0 -> stringResource(R.string.iptv_audio_sync_later, audioSyncMs)
                                        audioSyncMs < 0 -> stringResource(R.string.iptv_audio_sync_earlier, -audioSyncMs)
                                        else -> stringResource(R.string.iptv_audio_sync_off)
                                    },
                                    value = audioSyncMs,
                                    range = com.nuvio.tv.livetv.player.ChannelAudioSync.MIN_MS..com.nuvio.tv.livetv.player.ChannelAudioSync.MAX_MS,
                                    step = com.nuvio.tv.livetv.player.ChannelAudioSync.STEP_MS,
                                    onChange = onAudioSync,
                                )
                                if (audioSyncMs != 0) choice(stringResource(R.string.iptv_audio_sync_reset), false, false) { onAudioSync(0) }
                            }
                        }
                        "subs" -> {
                            subtitleNote?.let { LiveText(it, size = 12.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) }
                            val anyOn = subtitleOptions.any { it.selected } || moreSubtitleOptions.any { it.selected }
                            var showMore by remember { mutableStateOf(moreSubtitleOptions.any { it.selected }) }
                            choice(stringResource(R.string.playback_afr_off), !anyOn, !anyOn || subtitleOptions.none { it.selected }) { onPickSubtitle(null) }
                            subtitleOptions.forEach { o -> choice(o.label, o.selected, o.selected) { onPickSubtitle(o) } }
                            val appearance = quickSettings.subtitleAppearance
                            if (modern) GearSection(stringResource(R.string.mpb_subtitle_style))
                            SubtitleAdjustmentRow(
                                label = stringResource(R.string.live_tv_subtitle_size),
                                valueLabel = stringResource(R.string.live_tv_subtitle_size_percent, appearance.sizePercent),
                                value = appearance.sizePercent,
                                range = LiveSubtitleAppearance.SIZE_RANGE,
                                step = LiveSubtitleAppearance.SIZE_STEP
                            ) { size ->
                                onQuickUpdate { settings ->
                                    settings.copy(subtitleAppearance = settings.subtitleAppearance.copy(sizePercent = size))
                                }
                            }
                            val offset = appearance.verticalOffsetPercent
                            SubtitleAdjustmentRow(
                                label = stringResource(R.string.live_tv_subtitle_position),
                                valueLabel = when {
                                    offset > 0 -> stringResource(R.string.live_tv_subtitle_position_higher, offset)
                                    offset < 0 -> stringResource(R.string.live_tv_subtitle_position_lower, -offset)
                                    else -> stringResource(R.string.live_tv_subtitle_position_default)
                                },
                                value = offset,
                                range = LiveSubtitleAppearance.VERTICAL_OFFSET_RANGE,
                                step = LiveSubtitleAppearance.VERTICAL_OFFSET_STEP
                            ) { offsetPercent ->
                                onQuickUpdate { settings ->
                                    settings.copy(subtitleAppearance = settings.subtitleAppearance.copy(verticalOffsetPercent = offsetPercent))
                                }
                            }
                            if (moreSubtitleOptions.isNotEmpty()) {
                                GearRow(Modifier.fillMaxWidth(), onClick = { showMore = !showMore }) { focused ->
                                    LiveText((if (showMore) "▾  " else "▸  ") + stringResource(R.string.iptv_gear_more_caption_tracks), size = rowSp, weight = FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                                }
                                if (showMore) moreSubtitleOptions.forEach { o -> choice(o.label, o.selected, false, indent = true) { onPickSubtitle(o) } }
                            }
                        }
                        "quality" -> {
                            val at = qualityOptions.indexOfFirst { it.second }.coerceAtLeast(0)
                            qualityOptions.forEachIndexed { i, (label, on) -> choice(label, on, i == at) { onPickQuality(i) } }
                        }
                        "sleep" -> {
                            choice(stringResource(R.string.playback_afr_off), false, true) { onPickSleep(null) }
                            listOf(15, 30, 45, 60, 90, 120).forEach { m ->
                                choice(if (m < 60) stringResource(R.string.iptv_gear_sleep_minutes, m) else if (m == 60) stringResource(R.string.iptv_gear_sleep_one_hour) else stringResource(R.string.iptv_gear_sleep_hours, "${m / 60.0}".replace(".0", "")), false, false) { onPickSleep(m) }
                            }
                        }
                        "record" -> {
                            choice(stringResource(R.string.iptv_gear_record_until_stop), false, true) { page = ""; onStartRecording(null) }
                            showEndStopMs?.let { end ->
                                GearRow(Modifier.fillMaxWidth(), onClick = { page = ""; onStartRecording(end) }) { focused ->
                                    LiveText(stringResource(R.string.iptv_gear_record_until_show_ends), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                                    LiveText(formatClock(end, quickSettings.use24HourClock), size = 12.sp, color = gearText(focused, dim = true))
                                }
                            }
                            GearRow(Modifier.fillMaxWidth(), onClick = { page = "recordTime" }) { focused ->
                                LiveText(stringResource(R.string.iptv_gear_record_until_set_time), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                                LiveText("›", size = 15.sp, color = gearText(focused, dim = true))
                            }
                        }
                        "recordTime" -> {
                            // Starts at the show's end (or an hour from now); ◀ ▶ move it 5 minutes at a time.
                            val earliest = remember { roundUpTo5Min(System.currentTimeMillis() + 60_000L) }
                            val latest = remember { earliest + 12 * 60 * 60_000L }
                            var stopAt by remember { mutableStateOf((showEndStopMs ?: (earliest + 55 * 60_000L)).coerceIn(earliest, latest)) }
                            // Arabic and Hebrew mirror the row, so the keys swap with its arrows.
                            val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                            val back = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT
                            val forward = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                            GearRow(
                                Modifier.fillMaxWidth().focusRequester(first).onPreviewKeyEvent { e ->
                                    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    val step = 5 * 60_000L * (1 + minOf(e.nativeKeyEvent.repeatCount / 4, 5))
                                    when (e.nativeKeyEvent.keyCode) {
                                        back -> { stopAt = (stopAt - step).coerceIn(earliest, latest); true }
                                        forward -> { stopAt = (stopAt + step).coerceIn(earliest, latest); true }
                                        else -> false
                                    }
                                },
                                onClick = { page = ""; onStartRecording(stopAt) }
                            ) { focused ->
                                LiveText(stringResource(R.string.iptv_gear_record_stop_at), size = rowSp, weight = FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                                LiveSteppedValue(formatClock(stopAt, quickSettings.use24HourClock), focused, gearText(focused), rowSp, FontWeight.Bold)
                            }
                            GearRow(Modifier.fillMaxWidth(), onClick = { page = ""; onStartRecording(stopAt) }) { focused ->
                                LiveText(stringResource(R.string.iptv_gear_start_recording), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                            }
                        }
                        else -> {
                            val rows = remember { streamInfo() }
                            GearRow(Modifier.fillMaxWidth().focusRequester(first), onClick = { page = "" }) { focused ->
                                LiveText(stringResource(R.string.action_close), size = rowSp, weight = FontWeight.Bold, color = gearText(focused), modifier = Modifier.weight(1f))
                            }
                            rows.forEach { (k, v) ->
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = if (modern) 6.dp else 3.dp)
                                ) {
                                    LiveText(k, size = if (modern) 13.sp else 12.sp, color = NuvioTheme.colors.TextSecondary, modifier = Modifier.width(if (modern) 120.dp else 100.dp))
                                    LiveText(v, size = if (modern) 13.sp else 12.sp, weight = if (modern) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, modifier = Modifier.weight(1f))
                                }
                                if (modern) Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.06f)))
                            }
                        }
                    }
                }
            } else if (sizing) {
                // ---- Screen size: the same choices as the movie player; the picture changes as you pick
                if (modern) ModernPageTitle(stringResource(R.string.iptv_gear_screen_size), stringResource(R.string.iptv_gear_screen_size_hint))
                else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                    LiveText(stringResource(R.string.iptv_gear_page_title, stringResource(R.string.iptv_gear_screen_size)), size = 14.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    LiveText(stringResource(R.string.iptv_gear_screen_size_hint), size = 11.sp, color = Color.White.copy(alpha = 0.55f))
                }
                Spacer(Modifier.height(6.dp))
                var firstSet = false
                fun f(on: Boolean): Modifier = if (on && !firstSet) { firstSet = true; Modifier.focusRequester(first) } else Modifier
                // The one that's on takes focus; the first one if none is.
                val focusIndex = sizeOptions.indexOfFirst { it.second }.coerceAtLeast(0)
                sizeOptions.withIndex().toList().chunked(if (modern) 1 else 2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { (i, opt) ->
                            GearRow(Modifier.weight(1f).then(f(i == focusIndex)), onClick = { onPickSize(i) }) { focused ->
                                LiveText(opt.first, size = rowSp, weight = if (focused || opt.second) FontWeight.Bold else FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                                if (opt.second) LiveText("✓", size = rowSp, color = gearText(focused, dim = true))
                            }
                        }
                        if (pair.size == 1 && !modern) Spacer(Modifier.weight(1f))
                    }
                }
            } else if (!customizing && modern) {
                ModernGearMain(
                    first = first,
                    recording = recording, isFavorite = isFavorite, captionsOn = captionsOn, audioLabel = audioLabel,
                    sizeLabel = sizeLabel, sleepLabel = sleepLabel, timeAction = timeAction, bell = bell, bellOnBar = bellOnBar,
                    hasQuality = qualityOptions.isNotEmpty(),
                    quickSettings = quickSettings, background = background,
                    onRecord = onRecord, onStartRecording = onStartRecording,
                    onPage = { page = it }, onSizing = { sizing = true }, onCustomize = { customizing = true },
                    onFavorite = onFavorite, onTimeAction = onTimeAction, onPrevious = onPrevious, onSearch = onSearch,
                    onReload = onReload, onHide = { confirmHide = true }, onSettings = onSettings, onMultiview = onMultiview,
                    onBackground = onBackground, onQuickUpdate = onQuickUpdate,
                )
            } else if (!customizing) {
                // ---- the four everyday ones, as tiles
                // Down from Record goes straight to the first button below (the panel puts the
                // cursor on Record by itself, and from there the default Down search did nothing).
                val belowRecord = remember { FocusRequester() }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    var firstSet = false
                    fun f(): Modifier = if (!firstSet) { firstSet = true; Modifier.focusRequester(first) } else Modifier
                    if (onRecord != null) GearTile(
                        Icons.Default.FiberManualRecord, stringResource(if (recording) R.string.remote_button_stop else R.string.iptv_gear_record), if (recording) stringResource(R.string.iptv_gear_recording) else null,
                        Modifier.weight(1f).then(f()).focusProperties { down = belowRecord }, iconTint = LIVE_RED,
                        // Recording: stops it. Otherwise: how long to record; held, until you stop it.
                        onClick = if (recording) onRecord else ({ page = "record" }),
                        onLongClick = if (recording) null else ({ onStartRecording(null) })
                    )
                    GearTile(Icons.Default.VolumeUp, stringResource(R.string.audio_dialog_title), audioLabel.ifBlank { null }, Modifier.weight(1f).then(f()), onClick = { page = "audio" })
                    GearTile(Icons.Default.ClosedCaption, stringResource(R.string.subtitle_dialog_title), stringResource(if (captionsOn) R.string.subtitle_on else R.string.playback_afr_off), Modifier.weight(1f).then(f()), onClick = { page = "subs" })
                    GearTile(
                        if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder, stringResource(R.string.iptv_gear_favorite), if (isFavorite) stringResource(R.string.home_rows_section_saved) else null,
                        Modifier.weight(1f).then(f()), iconTint = if (isFavorite) Color(0xFFF5C400) else null, onClick = onFavorite
                    )
                }
                Spacer(Modifier.height(8.dp))
                // ---- the rest, two to a line
                val items = buildList<Triple<String, String?, () -> Unit>> {
                    // Watch from the beginning / Go live: first, where it's easiest to reach.
                    timeAction?.let { add(Triple(it, null, onTimeAction)) }
                    bell?.let { (label, value, action) -> add(Triple(label, value, action)) }
                    onMultiview?.let { add(Triple(stringResource(R.string.iptv_gear_add_to_multiview), null, it)) }
                    add(Triple(stringResource(R.string.iptv_gear_screen_size), sizeLabel, { sizing = true }))
                    add(Triple(stringResource(R.string.iptv_gear_sleep_timer), sleepLabel, { page = "sleep" }))
                    add(Triple(stringResource(R.string.iptv_gear_previous_channel), null, onPrevious))
                    add(Triple(stringResource(R.string.cd_stream_info), null, { page = "info" }))
                    onSearch?.let { add(Triple(stringResource(R.string.nav_search), null, it)) }
                    add(Triple(stringResource(R.string.iptv_gear_reload_stream), null, onReload))
                    add(Triple(stringResource(R.string.iptv_gear_hide_channel), null, onHide))
                }
                items.chunked(2).withIndex().forEach { (rowIndex, pair) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.withIndex().forEach { (colIndex, entry) ->
                            val (label, value, action) = entry
                            val target = if (rowIndex == 0 && colIndex == 0) Modifier.focusRequester(belowRecord) else Modifier
                            GearRow(Modifier.weight(1f).then(target), onClick = action) { focused ->
                                LiveText(label, size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                                value?.let { LiveText(it, size = 12.sp, color = gearText(focused, dim = true)) }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Box(Modifier.padding(vertical = 6.dp, horizontal = 4.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.10f)))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GearRow(Modifier.weight(1f), onClick = { customizing = true }) { focused ->
                        LiveText(stringResource(R.string.iptv_gear_play_bar_layout), size = rowSp, weight = FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                        LiveText("›", size = 15.sp, color = gearText(focused, dim = true))
                    }
                    GearRow(Modifier.weight(1f), onClick = onSettings) { focused ->
                        LiveText(stringResource(R.string.nav_settings), size = rowSp, weight = FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                        LiveText("›", size = 15.sp, color = gearText(focused, dim = true))
                    }
                }
            } else {
                // ---- Play bar layout: a switch for each part; the bar below changes as you go
                if (modern) ModernPageTitle(stringResource(R.string.iptv_gear_play_bar_layout), stringResource(R.string.iptv_gear_play_bar_layout_hint))
                else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                    LiveText(stringResource(R.string.iptv_gear_page_title, stringResource(R.string.iptv_gear_play_bar_layout)), size = 14.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    LiveText(stringResource(R.string.iptv_gear_play_bar_layout_hint), size = 11.sp, color = Color.White.copy(alpha = 0.55f))
                }
                Spacer(Modifier.height(6.dp))
                // Modern (board 54): one column; no Group name (the Modern bar never shows it); Remind me and the
                // Down-for-Quick-Channels hint named as the bar shows them.
                val parts = if (modern) BarPart.ALL.filter { it.first != BarPart.GROUP }.map {
                    when (it.first) {
                        BarPart.BELL -> Triple(it.first, R.string.mpb_remind, it.third)
                        BarPart.RECENT -> Triple(it.first, R.string.mpb_down_for_quick_channels, null)
                        else -> it
                    }
                } else BarPart.ALL
                var firstSet = false
                fun f(): Modifier = if (!firstSet) { firstSet = true; Modifier.focusRequester(first) } else Modifier
                (parts.map { it as Any } + "reset").chunked(if (modern) 1 else 2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { entry ->
                            if (entry is Triple<*, *, *>) {
                                val key = entry.first as String
                                val on = key !in hidden
                                GearRow(Modifier.weight(1f).then(f()), onClick = { onToggle(key) }) { focused ->
                                    Column(Modifier.weight(1f)) {
                                        LiveText(stringResource(entry.second as Int), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                                        (entry.third as Int?)?.let { LiveText(stringResource(it), size = hintSp, color = gearText(focused, dim = true)) }
                                    }
                                    Switch(on, focused)
                                }
                            } else {
                                GearRow(Modifier.weight(1f), onClick = onReset) { focused ->
                                    LiveText(stringResource(R.string.iptv_gear_reset_to_default), size = rowSp, weight = FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                                }
                            }
                        }
                        if (pair.size == 1 && !modern) Spacer(Modifier.weight(1f))
                    }
                }
                // How dark the bar is (OK cycles it). The Modern main page has these three rows itself.
                if (!modern) GearRow(Modifier.fillMaxWidth(), onClick = onBackground) { focused ->
                    Column(Modifier.weight(1f)) {
                        LiveText(stringResource(R.string.iptv_gear_bar_darkness), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                        LiveText(stringResource(R.string.iptv_gear_bar_darkness_hint), size = hintSp, color = gearText(focused, dim = true))
                    }
                    LiveText(
                        when (background) { "darker" -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_standard); "solid" -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_darkest); else -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_lightest) },
                        size = rowSp, weight = FontWeight.Medium, color = gearText(focused)
                    )
                }
                // Quick Channels (the row under the bar): its own page, the same choices as Settings.
                if (!modern) GearRow(Modifier.fillMaxWidth(), onClick = { page = "quick" }) { focused ->
                    Column(Modifier.weight(1f)) {
                        LiveText(stringResource(R.string.iptv_gear_quick_channels), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                        LiveText(stringResource(R.string.iptv_gear_quick_channels_hint), size = hintSp, color = gearText(focused, dim = true))
                    }
                    LiveText(
                        quickChannelsLabel(quickSettings),
                        size = rowSp, weight = FontWeight.Medium, color = gearText(focused)
                    )
                    LiveText("›", size = 15.sp, color = gearText(focused, dim = true))
                }
                // Backups & game channels: headings and order (the same choices as Settings).
                if (!modern) GearRow(Modifier.fillMaxWidth(), onClick = { page = "backups" }) { focused ->
                    Column(Modifier.weight(1f)) {
                        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.choice_name_backup_order), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_gear_hint), size = hintSp, color = gearText(focused, dim = true))
                    }
                    LiveText(
                        com.nuvio.tv.ui.screens.settings.backupGroupByLabel(quickSettings),
                        size = rowSp, weight = FontWeight.Medium, color = gearText(focused)
                    )
                    LiveText("›", size = 15.sp, color = gearText(focused, dim = true))
                }
            }
        }
        // Board 57: hiding asks first (it takes the channel out of the guide and moves on to the next one).
        if (confirmHide) {
            val keep = remember { FocusRequester() }
            LaunchedEffect(Unit) { delay(60); runCatching { keep.requestFocus() } }
            com.nuvio.tv.livetv.mui.MuiDialogFrame(
                title = stringResource(R.string.mpb_hide_confirm_title, channelName),
                subtitle = stringResource(R.string.mpb_hide_confirm_body),
                onClose = { confirmHide = false },
            ) {
                com.nuvio.tv.livetv.mui.MuiDialogButtons {
                    com.nuvio.tv.livetv.mui.MuiPill(stringResource(R.string.mpb_keep_it), selected = false, requester = keep, onClick = { confirmHide = false })
                    com.nuvio.tv.livetv.mui.MuiPill(stringResource(R.string.mpb_hide_channel), selected = false, off = Color(0xFF7A1F25), onClick = { confirmHide = false; onHide() })
                }
            }
        }
    }
    }
}

@Composable
internal fun gearText(focused: Boolean, dim: Boolean = false): Color =
    Color.White.copy(alpha = if (dim) 0.6f else 0.95f)

/** One line in the gear panel: ring highlight when focused. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GearRow(modifier: Modifier, onClick: (() -> Unit)?, content: @Composable RowScope.(Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .muiRowFocus(focused, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .then(
                if (onClick == null) Modifier.focusable()
                else Modifier.combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) { content(focused) }
}

@Composable
private fun SubtitleAdjustmentRow(
    label: String,
    valueLabel: String,
    value: Int,
    range: IntRange,
    step: Int,
    onChange: (Int) -> Unit
) {
    fun change(next: Int): Boolean {
        val clamped = next.coerceIn(range)
        if (clamped == value) return false
        onChange(clamped)
        return true
    }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val back = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT
    val forward = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
    GearRow(
        modifier = Modifier.fillMaxWidth()
            .onPreviewKeyEvent { event ->
                if (event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    back -> change(value - step)
                    forward -> change(value + step)
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            .semantics(mergeDescendants = true) {
                stateDescription = valueLabel
                val steps = (range.last - range.first) / step
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat(), steps - 1)
                setProgress { target ->
                    if (!target.isFinite()) return@setProgress false
                    val index = ((target - range.first) / step).roundToInt().coerceIn(0, steps)
                    change(range.first + index * step)
                }
            },
        onClick = null
    ) { focused ->
        if (ModernLook.on) {
            // Modern Interface (board 29): the value on a slider under its name.
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveText(label, size = rowSp, weight = FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                    LiveSteppedValue(valueLabel, focused, gearText(focused), rowSp, FontWeight.Bold, Modifier.clearAndSetSemantics { })
                }
                Spacer(Modifier.height(6.dp))
                val frac = ((value - range.first).toFloat() / (range.last - range.first).coerceAtLeast(1)).coerceIn(0f, 1f)
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(12.dp).clearAndSetSemantics { }) {
                    Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(2.dp)))
                    Box(Modifier.align(Alignment.CenterStart).width(maxWidth * frac).height(4.dp).background(NuvioTheme.colors.Secondary, RoundedCornerShape(2.dp)))
                    Box(
                        Modifier.align(Alignment.CenterStart).padding(start = (maxWidth - 12.dp) * frac).size(12.dp)
                            .background(Color.White, CircleShape)
                    )
                }
            }
        } else {
            LiveText(label, size = rowSp, weight = FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
            LiveSteppedValue(valueLabel, focused, gearText(focused), rowSp, FontWeight.Bold, Modifier.clearAndSetSemantics { })
        }
    }
}

/** Record / Audio / Subtitles / Favorite: an icon, its name and what it's set to. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GearTile(
    icon: ImageVector,
    label: String,
    value: String?,
    modifier: Modifier,
    iconTint: Color? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier
            .muiRowFocus(focused, RoundedCornerShape(14.dp), com.nuvio.tv.livetv.mui.Mui.Raised.copy(alpha = 0.7f))
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onLongClick = onLongClick, onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, tint = iconTint ?: gearText(focused), modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(3.dp))
        LiveText(label, size = 12.sp, weight = FontWeight.SemiBold, color = gearText(focused))
        LiveText(value ?: " ", size = hintSp, color = gearText(focused, dim = true), maxLines = 1)
    }
}

/** An on / off switch: green when on. */
@Composable
internal fun Switch(on: Boolean, focused: Boolean) {
    val track = when {
        on -> com.nuvio.tv.livetv.mui.Mui.accent
        focused -> Color(0xFF9CA3AF)
        else -> Color.White.copy(alpha = 0.22f)
    }
    Box(Modifier.width(34.dp).height(20.dp).clip(RoundedCornerShape(10.dp)).background(track)) {
        Box(
            Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart).padding(2.dp)
                .size(16.dp).clip(CircleShape).background(if (on) com.nuvio.tv.livetv.mui.Mui.onAccent else Color.White)
        )
    }
}

/** "Off", "1 list" or "N lists": what Quick Channels is set to. */
@Composable
internal fun quickChannelsLabel(s: com.nuvio.tv.livetv.model.LiveTvSettings): String {
    if (!PanelRowLists.shown(s)) return stringResource(R.string.playback_afr_off)
    val n = PanelRowLists.parse(s).count { it.on }
    return if (n == 1) stringResource(R.string.iptv_settings_1_list) else stringResource(R.string.iptv_settings_1_s_lists, n)
}

/** How long the info bar stays up; OK on the gear panel's row steps through these. */
private val INFO_BAR_SECONDS = listOf(3, 5, 8, 10, 15)

/**
 * The gear panel's Quick Channels page (the row under the play bar), with the same choices as
 * Settings: on or off, which list it opens on, its lists (on/off and their order) and adding
 * any group. [adding] shows the "Add a playlist group" page instead. Changes save straight away,
 * so the bar behind the panel shows them.
 */
@Composable
private fun QuickChannelsPages(
    adding: Boolean,
    settings: com.nuvio.tv.livetv.model.LiveTvSettings,
    groups: List<RowGroupOption>,
    first: FocusRequester,
    onUpdate: ((com.nuvio.tv.livetv.model.LiveTvSettings) -> com.nuvio.tv.livetv.model.LiveTvSettings) -> Unit,
    onAdd: () -> Unit
) {
    val lists = PanelRowLists.parse(settings)
    fun save(newLists: List<PanelRowList>) = onUpdate { PanelRowLists.withLists(it, newLists) }

    if (adding) {
        if (ModernLook.on) ModernPageTitle(stringResource(R.string.iptv_gear_add_playlist_group), stringResource(R.string.iptv_gear_ticked_in_row))
        else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
            LiveText(stringResource(R.string.iptv_gear_page_title, stringResource(R.string.iptv_gear_add_playlist_group)), size = 14.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            LiveText(stringResource(R.string.iptv_gear_ticked_in_row), size = 11.sp, color = Color.White.copy(alpha = 0.55f))
        }
        Spacer(Modifier.height(6.dp))
        if (groups.isEmpty()) {
            GearRow(Modifier.fillMaxWidth().focusRequester(first), onClick = {}) { focused ->
                LiveText(stringResource(R.string.iptv_quick_channels_no_groups), size = rowSp, color = gearText(focused), modifier = Modifier.weight(1f))
            }
            return
        }
        val chosen = lists.map { it.id }.toSet()
        Column(
            (if (ModernLook.on) Modifier else Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            var lastHeading: String? = null
            groups.forEachIndexed { i, g ->
                val heading = g.playlist ?: stringResource(R.string.iptv_settings_my_groups_2)
                if (heading != lastHeading) {
                    lastHeading = heading
                    LiveText(
                        heading.uppercase(), size = hintSp, weight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.padding(start = 10.dp, top = if (i == 0) 0.dp else 8.dp, bottom = 2.dp)
                    )
                }
                val on = g.id in chosen
                GearRow(
                    Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                    onClick = {
                        // Ticking adds the group at the end (switched on); unticking takes it out.
                        save(if (on) lists.filter { it.id != g.id } else lists + PanelRowList(g.id, true))
                    }
                ) { focused ->
                    Column(Modifier.weight(1f)) {
                        LiveText(g.name, size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused), maxLines = 1)
                        LiveText(pluralStringResource(R.plurals.iptv_quick_channels_count, g.count, g.count), size = hintSp, color = gearText(focused, dim = true))
                    }
                    Switch(on, focused)
                }
            }
        }
        return
    }

    val names = remember(groups) { groups.associateBy { it.id } }
    val shown = PanelRowLists.shown(settings)
    if (ModernLook.on) ModernPageTitle(stringResource(R.string.iptv_gear_quick_channels), stringResource(R.string.iptv_gear_changes_show_right_away))
    else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
        LiveText(stringResource(R.string.iptv_gear_page_title, stringResource(R.string.iptv_gear_quick_channels)), size = 14.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        LiveText(stringResource(R.string.iptv_gear_changes_show_right_away), size = 11.sp, color = Color.White.copy(alpha = 0.55f))
    }
    Spacer(Modifier.height(6.dp))
    // Everything under the title scrolls, so a long list never pushes the panel off the top.
    Column(
        (if (ModernLook.on) Modifier else Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        GearRow(Modifier.fillMaxWidth().focusRequester(first), onClick = { onUpdate { PanelRowLists.setShown(it, !PanelRowLists.shown(it)) } }) { focused ->
            LiveText(stringResource(R.string.iptv_gear_show_quick_channels), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
            Switch(shown, focused)
        }
        GearRow(Modifier.fillMaxWidth(), onClick = { onUpdate { it.copy(panelRowOpens = if (it.panelRowOpens == "first") "last" else "first") } }) { focused ->
            Column(Modifier.weight(1f)) {
                LiveText(stringResource(R.string.iptv_gear_opens_on), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                LiveText(stringResource(R.string.iptv_quick_channels_opens_on_hint), size = hintSp, color = gearText(focused, dim = true))
            }
            LiveText(stringResource(if (settings.panelRowOpens == "first") R.string.iptv_quick_channels_first_list else R.string.iptv_quick_channels_last_used), size = rowSp, weight = FontWeight.Medium, color = gearText(focused))
        }
        LiveText(
            stringResource(R.string.iptv_gear_lists_hint),
            size = hintSp, weight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.55f),
            modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 2.dp)
        )
        // Keyed by list, so after an arrow moves one, the highlight goes with it (not onto the
        // list that took its place, where a second press moved that one back).
        lists.forEachIndexed { index, l -> androidx.compose.runtime.key(l.id) {
            val (title, subtitle) = when (l.id) {
                PanelRowLists.RECENT -> stringResource(R.string.iptv_quick_channels_recent) to stringResource(R.string.iptv_quick_channels_built_in)
                PanelRowLists.FAVORITES -> stringResource(R.string.iptv_quick_channels_favorites) to stringResource(R.string.iptv_quick_channels_built_in)
                else -> names[l.id]?.let { g -> g.name to (g.playlist?.let { stringResource(R.string.iptv_quick_channels_playlist_group, it) } ?: stringResource(R.string.iptv_quick_channels_your_group)) }
                    ?: (stringResource(R.string.iptv_quick_channels_group_missing) to stringResource(R.string.iptv_quick_channels_group_missing_hint))
            }
            fun move(by: Int) {
                val j = index + by
                if (j !in lists.indices) return
                val m = lists.toMutableList()
                m.add(j, m.removeAt(index))
                save(m)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                GearRow(Modifier.weight(1f), onClick = { save(lists.map { if (it.id == l.id) it.copy(on = !it.on) else it }) }) { focused ->
                    Column(Modifier.weight(1f)) {
                        LiveText(title, size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused), maxLines = 1)
                        LiveText(subtitle, size = hintSp, color = gearText(focused, dim = true), maxLines = 1)
                    }
                    Switch(l.on, focused)
                }
                GearReorderArrows(index, lists.lastIndex, ::move)
            }
        } }
        GearRow(Modifier.fillMaxWidth(), onClick = onAdd) { focused ->
            Column(Modifier.weight(1f)) {
                LiveText(stringResource(R.string.iptv_gear_add_playlist_group_row), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                LiveText(stringResource(R.string.iptv_gear_add_playlist_group_hint), size = hintSp, color = gearText(focused, dim = true))
            }
            LiveText("›", size = 15.sp, color = gearText(focused, dim = true))
        }
        // On the Modern main page already (board 55 leaves it out).
        if (!ModernLook.on) GearRow(
            Modifier.fillMaxWidth(),
            onClick = {
                onUpdate {
                    val i = INFO_BAR_SECONDS.indexOf(it.infoBannerSeconds)
                    it.copy(infoBannerSeconds = INFO_BAR_SECONDS[(i + 1) % INFO_BAR_SECONDS.size])
                }
            }
        ) { focused ->
            Column(Modifier.weight(1f)) {
                LiveText(stringResource(R.string.iptv_gear_info_bar_stays_for), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                LiveText(stringResource(R.string.iptv_gear_info_bar_stays_hint), size = hintSp, color = gearText(focused, dim = true))
            }
            LiveText(pluralStringResource(R.plurals.iptv_settings_seconds, settings.infoBannerSeconds, settings.infoBannerSeconds), size = rowSp, weight = FontWeight.Medium, color = gearText(focused))
        }
    }
}

@Composable
private fun GearReorderArrows(index: Int, lastIndex: Int, onMove: (Int) -> Unit) {
    com.nuvio.tv.ui.screens.settings.ReorderArrows(index, lastIndex, onMove) { up, enabled, modifier, onClick ->
        GearArrow(
            icon = if (up) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            desc = stringResource(if (up) R.string.cd_move_up else R.string.cd_move_down),
            enabled = enabled, modifier = modifier, onClick = onClick
        )
    }
}

/** A small ▲ / ▼ button beside an ordered row. Disabled arrows are skipped by the D-pad. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GearArrow(icon: ImageVector, desc: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(if (ModernLook.on) 40.dp else 34.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (ModernLook.on) Modifier.muiRowFocus(focused, RoundedCornerShape(12.dp), Color.White.copy(alpha = 0.06f))
                else Modifier.background(if (focused) Color.White else Color.Transparent)
            )
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                enabled = enabled, onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = (if (focused && !ModernLook.on) Color(0xFF111111) else Color.White).copy(alpha = if (enabled) 1f else 0.3f),
            modifier = Modifier.size(20.dp)
        )
    }
}

/** [ms] rounded up to the next whole 5 minutes. */
private fun roundUpTo5Min(ms: Long): Long {
    val step = 5 * 60_000L
    return (ms + step - 1) / step * step
}

/**
 * The gear panel's Backups & game channels page: Group by, then the playlist / add-on order and
 * the quality order, each moved with the arrows (as Settings › Live TV › Playback).
 */
@Composable
private fun BackupOrderPage(
    settings: com.nuvio.tv.livetv.model.LiveTvSettings,
    playlists: Map<String, String>,
    addonNames: suspend () -> List<String>,
    first: FocusRequester,
    onUpdate: ((com.nuvio.tv.livetv.model.LiveTvSettings) -> com.nuvio.tv.livetv.model.LiveTvSettings) -> Unit
) {
    val bo = com.nuvio.tv.livetv.model.BackupOrder
    val addons by androidx.compose.runtime.produceState(emptyList<String>()) { value = runCatching { addonNames() }.getOrDefault(emptyList()) }
    val sources = bo.sources(settings, playlists.keys.toList(), addons)
    val qualities = bo.qualities(settings)
    val playlistTag = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_playlist_tag)
    val addonTag = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_addon_tag)
    if (ModernLook.on) ModernPageTitle(stringResource(R.string.choice_name_backup_order), stringResource(R.string.iptv_backup_order_gear_hint))
    else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_gear_page_title, androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.choice_name_backup_order)), size = 14.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
    }
    Spacer(Modifier.height(6.dp))
    @Composable
    fun heading(text: String) = LiveText(
        text.uppercase(), size = hintSp, weight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.55f),
        modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 2.dp)
    )
    @Composable
    fun orderRow(key: String, title: String, subtitle: String?, index: Int, size: Int, onMove: (Int) -> Unit) = androidx.compose.runtime.key(key) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 7.dp)) {
                LiveText(title, size = rowSp, weight = FontWeight.Medium, color = gearText(false), maxLines = 1)
                subtitle?.let { LiveText(it, size = hintSp, color = gearText(false, dim = true), maxLines = 1) }
            }
            GearReorderArrows(index, size - 1, onMove)
        }
    }
    fun <T> moved(l: List<T>, i: Int, by: Int): List<T>? {
        val j = i + by
        if (i < 0 || j !in l.indices) return null
        return l.toMutableList().apply { add(j, removeAt(i)) }
    }
    Column(
        (if (ModernLook.on) Modifier else Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        GearRow(Modifier.fillMaxWidth().focusRequester(first), onClick = {
            onUpdate {
                it.copy(backupGroupBy = when (bo.groupBy(it)) {
                    bo.SOURCE -> bo.QUALITY
                    bo.QUALITY -> bo.NONE
                    else -> bo.SOURCE
                })
            }
        }) { focused ->
            Column(Modifier.weight(1f)) {
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_group_by), size = rowSp, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_group_by_hint), size = hintSp, color = gearText(focused, dim = true), maxLines = 2)
            }
            LiveText(com.nuvio.tv.ui.screens.settings.backupGroupByLabel(settings), size = rowSp, weight = FontWeight.Medium, color = gearText(focused))
        }
        heading(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_sources))
        if (sources.isEmpty()) LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_no_sources), size = 12.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(10.dp))
        sources.forEachIndexed { i, k ->
            val addon = bo.isAddonKey(k)
            orderRow("s:$k", if (addon) bo.addonName(k) else playlists[k] ?: k, if (addon) addonTag else playlistTag, i, sources.size) { by ->
                moved(sources, i, by)?.let { l -> onUpdate { bo.withSources(it, l) } }
            }
        }
        heading(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_qualities))
        qualities.forEachIndexed { i, q ->
            orderRow("q:$q", com.nuvio.tv.ui.screens.settings.backupQualityLabel(q), null, i, qualities.size) { by ->
                moved(qualities, i, by)?.let { l -> onUpdate { bo.withQualities(it, l) } }
            }
        }
        // Preferred groups are added in Settings (it needs a search); here they can be moved.
        val groups = bo.groups(settings)
        if (groups.isNotEmpty()) {
            heading(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_groups))
            groups.forEachIndexed { i, g ->
                orderRow("g:" + bo.groupKey(g.sourceId, g.name), g.name, playlists[g.sourceId] ?: playlistTag, i, groups.size) { by ->
                    moved(groups, i, by)?.let { l -> onUpdate { bo.withGroups(it, l) } }
                }
            }
        }
        if (bo.customized(settings)) {
            GearRow(Modifier.fillMaxWidth(), onClick = { onUpdate { bo.reset(it) } }) { focused ->
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_reset), size = rowSp, weight = FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Text sizes of the panel's rows and their hint lines: larger in the Modern look (boards 53–55). */
private val rowSp: androidx.compose.ui.unit.TextUnit get() = if (ModernLook.on) 15.sp else 13.sp
private val hintSp: androidx.compose.ui.unit.TextUnit get() = if (ModernLook.on) 12.sp else 10.sp

/** A page's heading inside More in the Modern look (boards 54, 55): ‹ and its name, then one line under it. */
@Composable
private fun ModernPageTitle(title: String, hint: String?) {
    Column(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 10.dp)) {
        LiveText(stringResource(R.string.iptv_gear_page_title, title), size = 22.sp, weight = FontWeight.Bold, maxLines = 1)
        if (hint != null) LiveText(hint, size = 14.sp, color = com.nuvio.tv.livetv.mui.Mui.Dim, maxLines = 2, modifier = Modifier.padding(top = 2.dp))
    }
}
