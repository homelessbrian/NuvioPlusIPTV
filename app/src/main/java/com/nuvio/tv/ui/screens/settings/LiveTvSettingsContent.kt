@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.collectAsState
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.LiveSubtitleAppearance
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.model.completePlaylistAddress
import com.nuvio.tv.livetv.model.playlistAddressPrefix
import com.nuvio.tv.livetv.model.ZapMode
import com.nuvio.tv.livetv.model.OpenGroup
import com.nuvio.tv.livetv.ui.LiveTvSettingsViewModel
import com.nuvio.tv.livetv.ui.TextInputDialog
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.collection.NuvioTextField
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.brandWordmarkResource
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal val Context.settingsLocale: java.util.Locale
    get() = resources.configuration.locales[0]

private val LIVE_TV_TITLE = R.string.iptv_settings_live_tv
private val LIVE_TV_SUBTITLE = R.string.iptv_settings_playlists_tv_guide_and_channel_options

/**
 * Live TV settings are one place in Settings with a row of tabs across the top of it (Setup,
 * Guide, Playback, Recordings, Integration): [HUB] is that tabbed page. [ALL] is the old single
 * long list. The others are the tabs themselves.
 */
internal enum class LiveTvPage(
    @androidx.annotation.StringRes val title: Int,
    @androidx.annotation.StringRes val subtitle: Int,
    @androidx.annotation.StringRes val tab: Int = 0
) {
    ALL(R.string.iptv_settings_live_tv, R.string.iptv_settings_playlists_tv_guide_and_channel_options),
    HUB(R.string.iptv_settings_live_tv, R.string.iptv_settings_playlists_tv_guide_and_channel_options),
    MAIN(R.string.iptv_settings_live_tv, R.string.iptv_settings_your_playlists_guides_channels_groups_and_parental_controls, R.string.iptv_settings_setup),
    GUIDE(R.string.iptv_settings_live_tv, R.string.iptv_settings_how_the_guide_looks_and_behaves_while_you, R.string.iptv_settings_guide),
    PLAYBACK(R.string.iptv_settings_live_tv, R.string.iptv_settings_picture_sound_and_pausing, R.string.iptv_settings_playback),
    RECORDINGS(R.string.iptv_settings_live_tv, R.string.iptv_settings_recordings_tab_subtitle, R.string.iptv_settings_recordings),
    ON_DEMAND(R.string.iptv_settings_on_demand, R.string.iptv_settings_movies_and_shows_from_your_provider, R.string.iptv_settings_on_demand),
    INTEGRATION(R.string.iptv_settings_live_tv, R.string.iptv_settings_how_live_tv_shows_up_in_the_rest, R.string.iptv_settings_integration)
}

private val LIVE_TABS = listOf(LiveTvPage.MAIN, LiveTvPage.GUIDE, LiveTvPage.PLAYBACK, LiveTvPage.RECORDINGS, LiveTvPage.INTEGRATION)

/** Every stored choice the rows of each section stand for, for the line at the top. */
private val LIVE_SECTION_KEYS: Map<String, List<String>> = mapOf(
    "sources" to listOf(
        "live/playlist_refresh_hours",
        "live/epg_refresh_hours",
        "live/show_import_progress",
    ),
    "channels" to listOf(
        "live/name_removals",
        "live/clean_channel_names",
        "live/clean_group_names",
        "live/hide_stray_entries",
        "live/hidden_channels",
        "live/hidden_groups",
        "live/custom_groups",
    ),
    "groups" to listOf(
        "live/show_favorites_group",
        "live/show_recent_group",
        "live/show_all_group",
        "live/group_playlist_headings",
        "live/show_group_counts",
        "live/group_icons",
        "live/group_sort",
        "live/group_duplicate_channels",
        "live/channel_sort",
        "live/sequential_numbers",
    ),
    "on_demand" to listOf(
        "live/vod_default_sort",
        "live/vod_merge_duplicates",
        "live/vod_hide_non_english",
        "live/on_demand_play_direct",
        "live/on_demand_addon_posters",
    ),
    "layout" to listOf(
        "live/modern_size",
        "live/modern_full_bar",
        "live/modern_flags",
        "live/show_program_details",
        "live/show_preview",
        "live/small_header",
        "live/show_posters",
        "live/show_playlist_in_info",
        "live/guide_info_hidden",
        "live/show_channel_names",
        "live/detailed_guide_rows",
        "live/two_line_channel_names",
        "live/show_channel_numbers",
        "live/show_channel_logos",
        "live/modern_guide_favorite_badge",
        "live/modern_guide_catchup_badge",
        "live/two_line_program_titles",
        "live/guide_time_slots",
        "live/guide_rows",
        "live/mark_playing_channel",
        "live/show_program_times",
        "live/show_episode_numbers",
        "live/show_now_line",
        "live/show_quality_badges",
        "live/show_frame_rate",
        "live/guide_backdrop",
    ),
    "watching" to listOf(
        "live/simple_live_tv",
        "live/fullscreen_on_select",
        "live/browse_by_channel_name",
        "live/overlay_mode",
        "live/overlay_keep_open",
        "live/overlay_show_details",
        "live/zap_mode",
        "live/channel_surf",
        "live/reverse_zap",
        "live/panel_row",
        "live/panel_row_opens",
        "live/panel_row_last",
        "live/panel_row_lists",
        "live/backup_group_by",
        "live/backup_group_order",
        "live/backup_quality_order",
        "live/backup_source_order",
        "live/panel_background",
        "live/banner_seconds",
    ),
    "picture" to listOf(
        "live/captions_by_default",
        "live/subtitle_size_percent",
        "live/subtitle_vertical_offset_percent",
        "live/audio_passthrough",
        "live/frame_rate_mode",
        "live/timeshift_enabled",
        "live/rewind_always",
        "live/timeshift_minutes",
        "live/catchup_cache",
        "live/catchup_prefer_hls",
        "live/buffer_size",
        "live/adaptive_live_buffer",
        "live/auto_reconnect",
        "live/auto_backup_channel",
    ),
    "opens" to listOf(
        "live/open_group",
        "live/open_live_tv_tab",
        "live/resume_in_preview",
        "live/auto_play_last",
    ),
    "home_preview" to listOf(
        "live/keep_live_on_home",
        "live/preview_home_channels",
        "live/mute_home_preview",
        "live/home_preview_minutes",
    ),
    "clock" to listOf(
        "live/clock_24h",
        "live/clock_mode",
        "live/clock_position",
        "live/clock_size",
        "live/clock_opacity",
        "live/clock_background",
    ),
    "on_demand_more" to listOf(
        "live/clean_vod_group_names",
        "live/on_demand_in_streams",
        "live/on_demand_streams_position",
        "live/on_demand_auto_play",
    ),
    // Listed for completeness; the parental page has no line for all of it (see page_heading).
    "parental" to listOf(
        "live/lock_adult_content",
        "live/lock_logins",
    ),
    "listings" to listOf(
        "live/epg_future_days",
        "live/epg_past_hours",
    ),
    "nuvio" to listOf(
        "live/launcher_card_shape",
        "live/home_row_hidden_profiles",
        "live/home_row_source",
        "live/home_row_title",
        "live/home_row_sort",
        "live/home_row_hide_placeholders",
        "live/home_row_opens_guide",
        "live/home_row_show_next",
        "live/home_row_compact",
    ),
    "search_streams" to listOf(
        "live/search_order",
        "live/search_preview",
    ),
    "recordings" to listOf(
        "live/recording_storage",
        "live/network_folder",
        "shared:livetv_network_folder_info/buffer_mb",
        "live/show_commercial_skip",
        "live/detect_recording_commercials",
        "live/auto_skip_commercials",
        "live/record_pre_minutes",
        "live/record_post_minutes",
        "live/recording_space_rule",
        "live/recording_optimization",
        "live/recording_keep_days",
    ),
    "connection" to listOf(
        "shared:livetv_dns/choice",
    ),
)

private val LIVE_PAGE_KEYS: Map<LiveTvPage, List<String>> = mapOf(
    LiveTvPage.MAIN to listOf("sources", "channels", "groups", "connection"),
    LiveTvPage.ON_DEMAND to listOf("on_demand", "on_demand_more"),
    LiveTvPage.GUIDE to listOf("layout", "listings"),
    LiveTvPage.PLAYBACK to listOf("opens", "home_preview", "watching", "clock", "picture"),
    LiveTvPage.INTEGRATION to listOf("nuvio", "search_streams"),
    LiveTvPage.RECORDINGS to listOf("recordings"),
).mapValues { (_, sections) -> sections.flatMap(LIVE_SECTION_KEYS::getValue) }

private fun guideSlotsLabel(context: Context, slots: Int): String =
    if (slots == com.nuvio.tv.livetv.model.GuideTimeSlots.AUTO) context.getString(R.string.iptv_settings_auto)
    else context.getString(R.string.mui_disp_half_hour_slots, slots)

private fun guideRowsLabel(context: Context, rows: Int): String =
    if (rows == com.nuvio.tv.livetv.model.GuideRowCounts.AUTO) context.getString(R.string.iptv_settings_auto)
    else String.format(java.util.Locale.getDefault(), "%d", rows)

/** The row of tabs across the top of Live TV settings; moving onto one shows it. */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun LiveTabRow(selected: LiveTvPage, first: FocusRequester?, onSelect: (LiveTvPage) -> Unit) {
    val context = LocalContext.current
    // Coming up from the page below lands on the tab you're on, not whichever one is nearest.
    // Only the tab you're on can take focus from outside the row; once focus is in the row, all can.
    var rowHasFocus by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth()
            .horizontalScroll(androidx.compose.foundation.rememberScrollState())
            .onFocusChanged { rowHasFocus = it.hasFocus }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LIVE_TABS.forEach { tab ->
            var focused by remember { mutableStateOf(false) }
            val on = tab == selected
            val shape = androidx.compose.foundation.shape.RoundedCornerShape(50)
            Text(
                context.getString(tab.tab),
                color = if (focused) NuvioTheme.colors.OnSecondary else if (on) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .then(if (on && first != null) Modifier.focusRequester(first) else Modifier)
                    .focusProperties { canFocus = on || rowHasFocus }
                    .clip(shape)
                    .background(
                        when {
                            focused -> NuvioTheme.colors.Secondary
                            on -> androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f)
                            else -> androidx.compose.ui.graphics.Color.White.copy(alpha = 0.06f)
                        }
                    )
                    .onFocusChanged { focused = it.isFocused; if (it.isFocused) onSelect(tab) }
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 18.dp, vertical = 9.dp)
            )
        }
    }
}


/** On the sub-tabs the sections sit open (there are only a few per tab), not folded. */
private val LocalLiveFlat = androidx.compose.runtime.compositionLocalOf { false }

/**
 * Opened from the guide's long-press menu: the same categories and headings as "Live TV & extras",
 * with only the Live TV ones, so Back still returns to the guide.
 */
@Composable
fun LiveTvSettingsScreen(
    onBack: () -> Unit = {},
    /** Opens Settings › Profiles & Sync (Sync & backups). */
    onOpenSharing: (() -> Unit)? = null,
    viewModel: LiveTvSettingsViewModel = hiltViewModel()
) {
    val hub = remember { ExtrasHubState() }
    var opened by remember { mutableStateOf<SettingsCategory?>(null) }
    val first = remember { FocusRequester() }
    val available = setOf(SettingsCategory.LIVE_TV, SettingsCategory.ON_DEMAND)
    LaunchedEffect(opened) {
        delay(150)
        runCatching { first.requestFocus() }
    }
    androidx.activity.compose.BackHandler(enabled = opened != null) { opened = null }
    Box(Modifier.fillMaxSize().padding(horizontal = NuvioTheme.spacing.xxl, vertical = NuvioTheme.spacing.xl)) {
        SettingsWorkspaceSurface(modifier = Modifier.fillMaxSize()) {
            val category = opened
            if (category == null) {
                val syncRow: (@Composable () -> Unit)? = if (onOpenSharing == null) null else { { SyncShortcut(viewModel, onOpenSharing) } }
                ExtrasHubContent(hub, available, first, footer = syncRow) { opened = it }
            } else {
                ExtrasPaneHost(category, hub, available, first) { page ->
                    LiveTvSettingsContent(
                        viewModel = viewModel,
                        page = if (page == SettingsCategory.ON_DEMAND) LiveTvPage.ON_DEMAND else LiveTvPage.HUB
                    )
                }
            }
        }
    }
}

/**
 * Setup Sync, Google Drive and backup files live in Settings › Live TV & extras › Profiles, sync & backup;
 * this row takes you there and says whether syncing is on.
 */
@Composable
private fun SyncShortcut(viewModel: LiveTvSettingsViewModel, onOpen: () -> Unit) {
    val cloud by viewModel.cloudSync.state.collectAsStateWithLifecycle()
    val drive by viewModel.driveSync.state.collectAsStateWithLifecycle()
    val on = if (cloud.available) cloud.signedIn && cloud.enabled else drive.connected
    SettingsActionRow(
        title = stringResource(R.string.live_sync_shortcut_title),
        subtitle = stringResource(if (on) R.string.live_sync_shortcut_on else R.string.live_sync_shortcut_off) +
            " · " + stringResource(R.string.live_sync_shortcut_opens),
        onClick = onOpen,
        trailingIcon = Icons.Default.ChevronRight,
    )
}

/**
 * Recordings settings on their own, opened from the gear on the Recordings page; Back goes
 * back to Recordings.
 */
@Composable
fun RecordingSettingsScreen(
    viewModel: LiveTvSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val first = androidx.compose.runtime.remember { FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150)
        runCatching { first.requestFocus() }
    }
    SettingsStandaloneScaffold(title = context.getString(R.string.iptv_settings_recordings), subtitle = context.getString(R.string.iptv_settings_recordings_tab_subtitle)) {
        LiveTvSettingsContent(viewModel = viewModel, initialFocusRequester = first, page = LiveTvPage.RECORDINGS)
    }
}

/** Match Frame Rate's choices, worded as in Nuvio's own Playback settings. */
private fun frameRateModes(context: Context) = listOf(
    Triple("OFF", context.getString(R.string.playback_afr_off), context.getString(R.string.playback_afr_off_sub)),
    Triple("START", context.getString(R.string.playback_afr_on_start), context.getString(R.string.playback_afr_on_start_sub)),
    Triple("START_STOP", context.getString(R.string.playback_afr_on_start_stop), context.getString(R.string.playback_afr_on_start_stop_sub))
)

private fun clockModes(context: Context) = listOf(
    "always" to context.getString(R.string.iptv_settings_always),
    "panel" to context.getString(R.string.iptv_settings_with_player_controls),
    "never" to context.getString(R.string.iptv_settings_never)
)
private fun clockPositions(context: Context) = listOf(
    "top_left" to context.getString(R.string.iptv_settings_top_left),
    "top_right" to context.getString(R.string.iptv_settings_top_right),
    "bottom_left" to context.getString(R.string.iptv_settings_bottom_left),
    "bottom_right" to context.getString(R.string.iptv_settings_bottom_right)
)
private fun padLabel(context: Context, minutes: Int): String = if (minutes <= 0) context.getString(R.string.playback_afr_off) else context.resources.getQuantityString(R.plurals.iptv_settings_minutes_short, minutes, minutes)

private fun clockSizes(context: Context) = listOf("small" to context.getString(R.string.iptv_settings_small), "medium" to context.getString(R.string.iptv_settings_medium), "large" to context.getString(R.string.iptv_settings_large))

private sealed interface LiveDialog {
    data object AddM3u : LiveDialog
    data object AddXtream : LiveDialog
    data object AddStalker : LiveDialog
    data object AddEpg : LiveDialog
    data object AddFromPhone : LiveDialog
    data object AddFromAddon : LiveDialog
    data class PlaylistActions(val source: PlaylistSource) : LiveDialog
    data class CatchupZone(val source: PlaylistSource) : LiveDialog
    data class EditPlaylist(val source: PlaylistSource) : LiveDialog
    data class EpgActions(val source: EpgSource) : LiveDialog
    data class EditEpg(val source: EpgSource) : LiveDialog
    data object HiddenChannels : LiveDialog
    data object HiddenGroups : LiveDialog
    data class PlaylistGuideShift(val source: PlaylistSource) : LiveDialog
    data class PlaylistGuides(val playlistId: String) : LiveDialog
    data class XtreamLineup(val source: PlaylistSource) : LiveDialog
    data class PlaylistProfiles(val playlistId: String) : LiveDialog
    data class PlaylistCatchupShift(val source: PlaylistSource) : LiveDialog
    data class EpgSourceShift(val source: EpgSource) : LiveDialog
    data object ClockMode : LiveDialog
    data object FrameRate : LiveDialog
    data object RecordPre : LiveDialog
    data object RecordPost : LiveDialog
    data object ClockPosition : LiveDialog
    data object ClockSize : LiveDialog
    data object ClockOpacity : LiveDialog
    data object ZapModeChoice : LiveDialog
    data object OpenGroupChoice : LiveDialog
    data object GuideSlots : LiveDialog
    data object GuideRowCount : LiveDialog
    data object BannerTime : LiveDialog
    data object PlaylistRefresh : LiveDialog
    data object EpgRefresh : LiveDialog
    data object Dns : LiveDialog
    data object FutureDays : LiveDialog
    data object PastHours : LiveDialog
    data object SortChoice : LiveDialog
    data object CustomGroups : LiveDialog
    data object ChannelRow : LiveDialog
    data object BackupOrder : LiveDialog
    data object ConfirmRestore : LiveDialog
    data object BackupPhone : LiveDialog
    data object BackupsOnTv : LiveDialog
    data class ConfirmRestoreBackup(val backup: com.nuvio.tv.livetv.sync.LiveTvBackupFile.Backup) : LiveDialog
    data object PinCheck : LiveDialog
    data object PinNew : LiveDialog
    data object PinRemove : LiveDialog
    /** The PIN before playlist logins are shown or handed out; [then] runs once it's right. */
    data class LoginPin(val then: () -> Unit) : LiveDialog
    data object AdultLockOff : LiveDialog
    data object Reminders : LiveDialog
    data object StartPage : LiveDialog
    data object NameEditor : LiveDialog
    data object PosterTest : LiveDialog
    data object ButtonTester : LiveDialog
    data object LoadReport : LiveDialog
    data object HomeRowSource : LiveDialog
    data object HomeRowTitle : LiveDialog
    data class ConfirmDeletePlaylist(val source: PlaylistSource) : LiveDialog
    data class ConfirmDeleteEpg(val source: EpgSource) : LiveDialog
    /** "Are you sure?" before a reset, clear or similar. */
    data class Confirm(val title: String, val message: String, val label: String, val action: () -> Unit) : LiveDialog
}

private val EPG_OFFSETS = (-48..48).map { it * 30 }

private fun dnsLabel(context: Context, value: com.nuvio.tv.livetv.data.DnsChoice) = when (value) {
    com.nuvio.tv.livetv.data.DnsChoice.SYSTEM -> context.getString(R.string.iptv_settings_dns_system)
    com.nuvio.tv.livetv.data.DnsChoice.CLOUDFLARE -> context.getString(R.string.iptv_settings_dns_cloudflare)
    com.nuvio.tv.livetv.data.DnsChoice.GOOGLE -> context.getString(R.string.iptv_settings_dns_google)
}

private fun dnsDescription(context: Context, value: com.nuvio.tv.livetv.data.DnsChoice) = when (value) {
    com.nuvio.tv.livetv.data.DnsChoice.SYSTEM -> context.getString(R.string.iptv_settings_dns_system_desc)
    else -> context.getString(R.string.iptv_settings_dns_service_desc)
}
private val REFRESH_HOURS = listOf(3, 6, 12, 24, 48, 72, 168)
private val BANNER_SECONDS = listOf(3, 5, 8, 10, 15)
private val FUTURE_DAYS = listOf(1, 2, 3, 5, 7, 10, 14)
private val PAST_HOURS = listOf(6, 12, 24, 48, 72, 168, 336)

/** Time zones offered for a playlist's catch-up (the common ones IPTV servers run on). */
private fun catchupZones(context: Context) = listOf(
    "UTC" to "UTC",
    "Europe/London" to context.getString(R.string.iptv_settings_uk_ireland_london),
    "Europe/Amsterdam" to context.getString(R.string.iptv_settings_central_europe_amsterdam_paris_berlin),
    "Europe/Athens" to context.getString(R.string.iptv_settings_eastern_europe_athens_bucharest),
    "Europe/Istanbul" to context.getString(R.string.iptv_settings_turkey_istanbul),
    "Europe/Moscow" to context.getString(R.string.iptv_settings_moscow),
    "Asia/Dubai" to context.getString(R.string.iptv_settings_gulf_dubai),
    "Asia/Kolkata" to context.getString(R.string.iptv_settings_india),
    "America/New_York" to context.getString(R.string.iptv_settings_us_eastern_new_york),
    "America/Chicago" to context.getString(R.string.iptv_settings_us_central_chicago),
    "America/Denver" to context.getString(R.string.iptv_settings_us_mountain_denver),
    "America/Los_Angeles" to context.getString(R.string.iptv_settings_us_pacific_los_angeles)
)

/** A zone id in words: one of the list's names, else as found (e.g. "GMT+01:00"). */
private fun zoneName(context: Context, id: String): String =
    catchupZones(context).firstOrNull { it.first == id }?.second ?: id

/** The time on that zone's clock now, to match against the provider's. */
private fun zoneClock(context: Context, id: String): String =
    java.text.SimpleDateFormat("HH:mm", context.settingsLocale)
        .apply { timeZone = java.util.TimeZone.getTimeZone(id) }
        .format(java.util.Date())

private fun catchupZoneLabel(context: Context, p: PlaylistSource): String = when {
    p.catchupTimezone.isNotBlank() -> zoneName(context, p.catchupTimezone)
    p.serverTimezone.isNotBlank() -> context.getString(R.string.iptv_settings_automatic_1_s, zoneName(context, p.serverTimezone))
    else -> context.getString(R.string.iptv_settings_automatic)
}

private fun offsetLabel(context: Context, min: Int): String {
    if (min == 0) return context.getString(R.string.iptv_settings_none)
    val sign = if (min > 0) "+" else "−"
    val a = kotlin.math.abs(min)
    return if (a % 60 == 0) context.getString(R.string.iptv_settings_1_s_2_s_h, sign, a / 60) else context.getString(R.string.iptv_settings_1_s_2_s_h_3_s_min, sign, a / 60, a % 60)
}

private fun hoursLabel(context: Context, h: Int): String = when {
    h >= 24 && h % 24 == 0 -> context.resources.getQuantityString(R.plurals.iptv_settings_days, h / 24, h / 24)
    else -> context.resources.getQuantityString(R.plurals.iptv_settings_hours, h, h)
}

/** Typed into the channel name editor, this turns the hidden developer tools on or off. */
private const val DEVELOPER_WORD = "#nuviodev"

private fun openGroupLabel(context: Context, group: OpenGroup): String = when (group) {
    OpenGroup.LAST -> context.getString(R.string.iptv_settings_open_group_last)
    OpenGroup.FAVORITES -> context.getString(R.string.iptv_settings_favorites)
    OpenGroup.DEFAULT -> context.getString(R.string.iptv_settings_open_group_default)
}

private fun openOnLabel(context: Context, page: String): String = when (page) {
    "LIVE_TV" -> context.getString(R.string.iptv_settings_live_tv)
    "ON_DEMAND" -> context.getString(R.string.iptv_settings_on_demand)
    "SPORTS" -> context.getString(R.string.iptv_settings_sports)
    else -> context.getString(R.string.nav_home)
}

private fun sourceStatus(context: Context, enabled: Boolean, updated: Long, error: String?, count: String): String {
    if (!enabled) return context.getString(R.string.iptv_settings_disabled)
    val parts = mutableListOf<String>()
    // A stored Stalker error is English; show it in the user's language when it is a known sentence.
    if (error != null) parts += context.getString(R.string.iptv_settings_error_1_s, com.nuvio.tv.livetv.stalker.StalkerGateway.errorTextForMessage(error)?.resolve(context) ?: error)
    if (updated > 0) {
        parts += count
        parts += context.getString(R.string.iptv_settings_updated_at, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, context.settingsLocale).format(Date(updated)))
    } else if (error == null) {
        parts += context.getString(R.string.iptv_settings_not_downloaded_yet)
    }
    return parts.joinToString(" · ")
}

@Composable
internal fun LiveTvSettingsContent(
    viewModel: LiveTvSettingsViewModel = hiltViewModel(),
    initialFocusRequester: FocusRequester? = null,
    page: LiveTvPage = LiveTvPage.ALL
) {
    val context = LocalContext.current
    // HUB: one Live TV page with its own row of tabs; the tab picked is the page shown.
    val hub = page == LiveTvPage.HUB
    val jump = LocalSettingsSearchJump.current
    var tab by remember(jump) { mutableStateOf(jump?.destination?.livePage ?: LiveTvPage.MAIN) }
    /** Inside "Live TV & extras": only these sections, under that menu's own title and headings. */
    val only = LocalExtrasSections.current
    @Suppress("NAME_SHADOWING") val page = if (hub) tab else page
    fun show(p: LiveTvPage) = only == null && (page == LiveTvPage.ALL || page == p)
    fun showSection(p: LiveTvPage, key: String) = if (only != null) key in only else show(p)
    val flat = only != null || (page != LiveTvPage.ALL && page != LiveTvPage.MAIN)
    /** The first section takes the focus when you come in from the list on the left (the tab row does, in a hub). */
    val firstRequester = if (hub) null else initialFocusRequester.unlessHeadings()
    fun firstFocus(p: LiveTvPage): FocusRequester? = firstRequester.takeIf { page == p }
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val epgs by viewModel.epgSources.collectAsStateWithLifecycle()
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val user by viewModel.userState.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val hiddenPlaylistsByProfile by viewModel.hiddenPlaylistsByProfile.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<LiveDialog?>(null) }
    /** The backup file section's last result ("Saved to …", "Restored"), shown as its summary. */
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var dnsChoice by remember { mutableStateOf(com.nuvio.tv.livetv.data.ForkDns.choice) }
    val drive by viewModel.driveSync.state.collectAsStateWithLifecycle()
    val developerToolsOn by com.nuvio.tv.livetv.model.DeveloperTools.enabled.collectAsStateWithLifecycle()
    val onDemandHas by viewModel.onDemand.hasContent.collectAsStateWithLifecycle()
    val onDemandStatus by viewModel.onDemand.status.collectAsStateWithLifecycle()
    var pinWrong by remember { mutableStateOf(false) }

    fun update(t: (LiveTvSettings) -> LiveTvSettings) = viewModel.update(t)

    // Every section starts folded; OK on its header opens or closes it (not remembered).
    var open by remember(jump) { mutableStateOf(setOfNotNull(jump?.destination?.section)) }
    fun toggle(key: String) { open = if (key in open) open - key else open + key }
    /** Asks before doing something that can't simply be undone. */
    fun confirm(title: String, message: String, label: String, action: () -> Unit) {
        dialog = LiveDialog.Confirm(title, message, label, action)
    }
    val hasPin = s.parentalPin.length >= 4
    /** Runs [go] now, or after the PIN when playlist logins are locked. */
    fun withLogins(go: () -> Unit) {
        if (com.nuvio.tv.livetv.parental.ParentalControls.loginsLocked(s)) { pinWrong = false; dialog = LiveDialog.LoginPin(go) } else go()
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        SettingsDetailHeader(
            title = context.getString(page.title),
            subtitle = if (status.loading && !flat) (status.message ?: context.getString(R.string.iptv_settings_updating)) else context.getString(page.subtitle)
        )
        // Live TV switched off (Settings → Menu & Features): say so, with a way to turn it back on.
        if (!s.showInSidebar) {
            SettingsGroupCard {
                SettingsActionRow(
                    title = context.getString(R.string.iptv_settings_live_tv_is_turned_off),
                    subtitle = context.getString(R.string.iptv_settings_the_guide_its_row_on_home_and_everything),
                    value = context.getString(R.string.iptv_settings_turn_on),
                    onClick = { update { it.copy(showInSidebar = true) } }
                )
            }
        }
        if (hub && only == null) LiveTabRow(selected = tab, first = initialFocusRequester, onSelect = { tab = it })
        SettingChoices {
            androidx.compose.runtime.key(page) {
            androidx.compose.runtime.CompositionLocalProvider(LocalLiveFlat provides flat) {
            val listState = rememberSettingsSearchListState()
            val settleScope = androidx.compose.runtime.rememberCoroutineScope()
            val hiddenTop = with(androidx.compose.ui.platform.LocalDensity.current) { 150.dp.toPx() }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onPreviewKeyEvent { e ->
                        // Going up onto the first rows of a section: bring its heading into view too
                        // (it was left cut off at the top, as if behind the tabs).
                        if (e.key == Key.DirectionUp && e.type == KeyEventType.KeyDown) {
                            settleScope.launch {
                                kotlinx.coroutines.delay(90)
                                val top = listState.layoutInfo.visibleItemsInfo.firstOrNull()
                                if (top != null && top.offset < 0 && top.offset > -hiddenTop) listState.animateScrollToItem(top.index)
                            }
                        }
                        false
                    },
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
            ) {
                if (s.showInSidebar && only != null) item(key = "page_heading") {
                    ChoicePageLine(remember(only) { only.filter { it != "parental" }.flatMap { LIVE_SECTION_KEYS[it].orEmpty() } })
                }
                if (s.showInSidebar && show(LiveTvPage.MAIN)) item(key = "page_main") { ChoicePageLine(LIVE_PAGE_KEYS.getValue(LiveTvPage.MAIN)) }

            // ------------------------------------------------------------ Playlists & Guides
                if (showSection(LiveTvPage.MAIN, "sources")) item(key = "sources") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_playlists_guides),
                        summary = if (status.loading) (status.message ?: context.getString(R.string.iptv_settings_updating))
                        else context.getString(R.string.iptv_settings_source_counts, context.resources.getQuantityString(R.plurals.iptv_settings_playlist_count, playlists.size, playlists.size), context.resources.getQuantityString(R.plurals.iptv_settings_guide_count, epgs.size, epgs.size)),
                        icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                        open = "sources" in open,
                        onToggle = { toggle("sources") }
                    ) {
                        SubHeading(context.getString(R.string.iptv_settings_playlists))
                        SettingsActionRow(
                            title = context.getString(R.string.iptv_settings_add_from_your_phone),
                            subtitle = context.getString(R.string.iptv_settings_scan_a_qr_code_then_paste_your_playlist),
                            leadingIcon = Icons.Default.PhoneAndroid,
                            onClick = { dialog = LiveDialog.AddFromPhone }
                        )
                        if (status.loading) LoadingLine(status.message ?: context.getString(R.string.iptv_settings_updating))
                        playlists.forEach { pl ->
                            val account = accounts[pl.id]
                            val expiring = pl.enabled && account?.expiringSoon() == true
                            SettingsActionRow(
                                title = pl.name + when { pl.isStalker -> context.getString(R.string.iptv_settings_stalker); pl.isXtream -> context.getString(R.string.iptv_settings_xtream); pl.isAddon -> context.getString(R.string.iptv_addon_suffix); else -> "" },
                                subtitle = when {
                                    pl.hasCatalog && pl.enabled && !pl.importLive && pl.importVod -> context.getString(R.string.iptv_settings_movies_series_only_tv_channels_off)
                                    pl.hasCatalog && pl.enabled && !pl.importLive && !pl.importVod -> context.getString(R.string.iptv_settings_nothing_included_turn_on_tv_channels_or_movies)
                                    else -> sourceStatus(context, pl.enabled, pl.lastUpdatedMs, pl.lastError, context.resources.getQuantityString(R.plurals.iptv_settings_channel_count, pl.channelCount, pl.channelCount)) +
                                        (if (pl.liveEnabled && pl.sportsOnly) " · " + context.getString(R.string.iptv_settings_sports_only) else "") +
                                        (if (pl.hasVod && pl.importVod && pl.enabled) context.getString(R.string.iptv_settings_movies_series) else "")
                                } + (account?.let { expiryLabel(context, it) }?.let { context.getString(R.string.iptv_settings_expires_1_s, it) } ?: ""),
                                value = when {
                                    !pl.enabled -> context.getString(R.string.playback_afr_off)
                                    expiring && (account?.expiresAtMs ?: 0L) <= System.currentTimeMillis() -> context.getString(R.string.iptv_settings_expired)
                                    expiring -> context.getString(R.string.iptv_settings_expires_soon)
                                    else -> context.getString(R.string.iptv_settings_on)
                                },
                                valueColor = if (expiring) NuvioTheme.colors.Error else NuvioTheme.colors.TextSecondary,
                                leadingIcon = Icons.Default.LiveTv,
                                onClick = { dialog = LiveDialog.PlaylistActions(pl) }
                            )
                        }
                        SettingsActionRow(
                            title = context.getString(R.string.iptv_settings_add_m3u_playlist),
                            subtitle = context.getString(R.string.iptv_settings_a_channel_list_from_the_m3u_link_your),
                            leadingIcon = Icons.Default.Add,
                            onClick = { dialog = LiveDialog.AddM3u }
                        )
                        SettingsActionRow(
                            title = context.getString(R.string.iptv_settings_add_xtream_codes_login),
                            subtitle = context.getString(R.string.iptv_settings_sign_in_with_the_server_username_and_password),
                            leadingIcon = Icons.Default.Add,
                            onClick = { dialog = LiveDialog.AddXtream }
                        )
                        SettingsActionRow(
                            title = context.getString(R.string.iptv_settings_add_stalker_ministra_portal),
                            subtitle = context.getString(R.string.iptv_settings_use_the_portal_url_and_mac_address_supplied),
                            leadingIcon = Icons.Default.Add,
                            onClick = { dialog = LiveDialog.AddStalker }
                        )
                        SettingsActionRow(
                            title = context.getString(R.string.iptv_addon_add_title),
                            subtitle = context.getString(R.string.iptv_addon_add_subtitle),
                            leadingIcon = Icons.Default.Add,
                            onClick = { dialog = LiveDialog.AddFromAddon }
                        )
                        SubHeading(context.getString(R.string.iptv_settings_tv_guides_epg))
                        epgs.forEach { e ->
                            SettingsActionRow(
                                title = e.name,
                                subtitle = sourceStatus(context, e.enabled, e.lastUpdatedMs, e.lastError, context.resources.getQuantityString(R.plurals.iptv_settings_program_count, e.programCount, e.programCount)),
                                value = if (e.enabled) context.getString(R.string.iptv_settings_on) else context.getString(R.string.playback_afr_off),
                                leadingIcon = Icons.Default.Link,
                                onClick = { dialog = LiveDialog.EpgActions(e) }
                            )
                        }
                        SettingsActionRow(
                            title = context.getString(R.string.iptv_settings_add_epg_source),
                            subtitle = context.getString(R.string.iptv_settings_extra_tv_listings_from_an_xmltv_link_ending),
                            leadingIcon = Icons.Default.Add,
                            onClick = { dialog = LiveDialog.AddEpg }
                        )
                        SubHeading(context.getString(R.string.iptv_settings_updates))
                        SettingsActionRow(
                            title = context.getString(R.string.iptv_settings_update_everything_now),
                            subtitle = context.getString(R.string.iptv_settings_downloads_the_latest_channels_and_listings_instead_of),
                            leadingIcon = Icons.Default.Refresh,
                            onClick = { viewModel.refreshAll() }
                        )
                        ChoiceRow(context.getString(R.string.iptv_settings_check_playlists_for_updates_every), "live/playlist_refresh_hours") {
                            SettingsActionRow(
                                context.getString(R.string.iptv_settings_check_playlists_for_updates_every), context.getString(R.string.iptv_settings_how_often_channel_lists_are_downloaded_again_from),
                                hoursLabel(context, s.playlistRefreshHours), onClick = { dialog = LiveDialog.PlaylistRefresh }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_check_guides_for_updates_every), "live/epg_refresh_hours") {
                            SettingsActionRow(
                                context.getString(R.string.iptv_settings_check_guides_for_updates_every), context.getString(R.string.iptv_settings_how_often_tv_listings_are_downloaded_again),
                                hoursLabel(context, s.epgRefreshHours), onClick = { dialog = LiveDialog.EpgRefresh }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_update_banners), "live/show_import_progress") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_update_banners),
                                context.getString(R.string.iptv_settings_show_playlist_epg_and_on_demand_update_progress),
                                s.showImportProgress,
                                { update { it.copy(showImportProgress = !it.showImportProgress) } }
                            )
                        }
                    }
                }

                // ------------------------------------------------------------ Channels
                if (showSection(LiveTvPage.MAIN, "channels")) item(key = "channels") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_channels),
                        summary = context.getString(R.string.iptv_settings_name_cleanup_hidden_channels_and_groups_your_groups),
                        icon = Icons.Default.LiveTv,
                        open = "channels" in open,
                        onToggle = { toggle("channels") }
                    ) {
                        Text(
                            text = context.getString(R.string.iptv_settings_tip_long_press_a_channel_in_the_guide),
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextSecondary,
                            modifier = Modifier.padding(horizontal = NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.sm)
                        )
                        SubHeading(context.getString(R.string.iptv_settings_channel_names))
                        ChoiceRow(context.getString(R.string.iptv_settings_channel_name_cleanup), "live/name_removals") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_channel_name_cleanup),
                                subtitle = context.getString(R.string.iptv_settings_words_to_take_off_the_start_or_end),
                                value = com.nuvio.tv.livetv.model.ChannelNameEditor.terms(s.nameRemovals).size.let { if (it == 0) context.getString(R.string.playback_afr_off) else context.resources.getQuantityString(R.plurals.iptv_settings_removed_count, it, it) },
                                onClick = { dialog = LiveDialog.NameEditor }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_auto_clean_channel_names), "live/clean_channel_names") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_auto_clean_channel_names),
                                context.getString(R.string.iptv_settings_auto_clean_channel_names_summary),
                                s.cleanChannelNames,
                                { update { it.copy(cleanChannelNames = !it.cleanChannelNames) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_also_clean_group_names), "live/clean_group_names") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_also_clean_group_names),
                                context.getString(R.string.iptv_settings_take_the_same_words_off_group_names_too),
                                s.cleanGroupNames,
                                { update { it.copy(cleanGroupNames = !it.cleanGroupNames) } }
                            )
                        }
                        if (s.nameRemovals.isBlank()) {
                            SettingsActionRow(
                                context.getString(R.string.iptv_settings_add_common_prefixes_suffixes),
                                context.getString(R.string.iptv_settings_fills_in_1_s, com.nuvio.tv.livetv.model.ChannelNameEditor.COMMON),
                                onClick = { update { it.copy(nameRemovals = com.nuvio.tv.livetv.model.ChannelNameEditor.COMMON) } }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_hidden_your_groups))
                        ChoiceRow(context.getString(R.string.iptv_settings_hide_stray_entries), "live/hide_stray_entries") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_hide_stray_entries),
                                context.getString(R.string.iptv_settings_hide_stray_entries_desc),
                                s.hideStrayEntries,
                                { viewModel.toggleHideStrayEntries() }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_hidden_channels), "live/hidden_channels") {
                            SettingsActionRow(context.getString(R.string.iptv_settings_hidden_channels), context.getString(R.string.iptv_settings_channels_you_hid_select_one_to_show_it), "${user.hiddenChannels.size}", leadingIcon = Icons.Default.VisibilityOff, onClick = { dialog = LiveDialog.HiddenChannels })
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_hidden_groups), "live/hidden_groups") {
                            SettingsActionRow(context.getString(R.string.iptv_settings_hidden_groups), context.getString(R.string.iptv_settings_groups_you_hid_select_one_to_show_it), "${user.hiddenGroups.size}", leadingIcon = Icons.Default.VisibilityOff, onClick = { dialog = LiveDialog.HiddenGroups })
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_my_groups), "live/custom_groups") {
                            SettingsActionRow(context.getString(R.string.iptv_settings_my_groups), context.getString(R.string.iptv_settings_groups_you_created_select_one_to_delete_it), "${user.customGroups.size}", onClick = { dialog = LiveDialog.CustomGroups })
                        }
                        SubHeading(context.getString(R.string.iptv_settings_clear_reset))
                        SettingsActionRow(context.getString(R.string.iptv_settings_clear_favorites), context.getString(R.string.iptv_settings_removes_every_channel_from_favorites), "${user.favorites.size}", onClick = {
                            confirm(context.getString(R.string.iptv_settings_clear_favorites_2), context.getString(R.string.iptv_settings_every_channel_is_taken_out_of_favorites), context.getString(R.string.action_clear)) { viewModel.clearFavorites() }
                        })
                        SettingsActionRow(context.getString(R.string.iptv_settings_clear_recently_watched), context.getString(R.string.iptv_settings_empties_the_recently_watched_group), "${user.recent.size}", onClick = {
                            confirm(context.getString(R.string.iptv_settings_clear_recently_watched_2), context.getString(R.string.iptv_settings_the_recently_watched_group_is_emptied), context.getString(R.string.action_clear)) { viewModel.clearRecent() }
                        })
                        SettingsActionRow(
                            context.getString(R.string.iptv_settings_reset_channel_names_numbers), context.getString(R.string.iptv_settings_puts_back_the_names_and_numbers_from_your),
                            "${(user.channelNames.keys + user.channelNumbers.keys).size}",
                            onClick = {
                                confirm(context.getString(R.string.iptv_settings_reset_channel_names_and_numbers), context.getString(R.string.iptv_settings_every_channel_you_renamed_or_renumbered_goes_back), context.getString(R.string.iptv_settings_reset)) { viewModel.resetChannelEdits() }
                            }
                        )
                        SettingsActionRow(context.getString(R.string.iptv_settings_reset_group_names_order), context.getString(R.string.iptv_settings_puts_back_the_group_names_and_order_from), onClick = {
                            confirm(context.getString(R.string.iptv_settings_reset_group_names_and_order), context.getString(R.string.iptv_settings_renamed_groups_get_their_playlist_names_back_and), context.getString(R.string.iptv_settings_reset)) { viewModel.resetGroupEdits() }
                        })
                        SettingsActionRow(
                            context.getString(R.string.iptv_settings_reset_channel_order), context.getString(R.string.iptv_settings_undoes_reorder_channels_in_every_group),
                            "${user.channelOrder.size}", onClick = {
                                confirm(context.getString(R.string.iptv_settings_reset_channel_order_2), context.getString(R.string.iptv_settings_every_group_goes_back_to_its_normal_channel), context.getString(R.string.iptv_settings_reset)) { viewModel.resetChannelOrder() }
                            }
                        )
                        SettingsActionRow(
                            context.getString(R.string.iptv_settings_remove_copied_channels), context.getString(R.string.iptv_settings_takes_out_every_channel_you_copied_into_another),
                            "${user.channelCopies.values.sumOf { it.size }}", onClick = {
                                confirm(context.getString(R.string.iptv_settings_remove_copied_channels_2), context.getString(R.string.iptv_settings_every_channel_you_copied_into_another_group_is), context.getString(R.string.iptv_settings_remove)) { viewModel.clearChannelCopies() }
                            }
                        )
                        SettingsActionRow(
                            context.getString(R.string.iptv_settings_reset_epg_assignments),
                            context.getString(R.string.iptv_settings_channels_you_assigned_a_guide_to_go_back),
                            "${user.epgOverrides.size}",
                            onClick = {
                                confirm(context.getString(R.string.iptv_settings_reset_epg_assignments_2), context.getString(R.string.iptv_settings_every_channel_you_assigned_a_guide_to_or), context.getString(R.string.iptv_settings_reset)) { viewModel.resetEpgAssignments() }
                            }
                        )
                    }
                }

                // ------------------------------------------------------------ Groups
                if (showSection(LiveTvPage.MAIN, "groups")) item(key = "groups") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_groups),
                        summary = context.getString(R.string.iptv_settings_the_group_list_on_the_left_of_the),
                        icon = Icons.Default.Folder,
                        open = "groups" in open,
                        onToggle = { toggle("groups") }
                    ) {
                        SubHeading(context.getString(R.string.iptv_settings_built_in_groups))
                        ChoiceRow(context.getString(R.string.iptv_settings_show_favorites), "live/show_favorites_group") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_favorites),
                                context.getString(R.string.iptv_settings_the_group_of_channels_you_ve_marked_as),
                                s.showFavoritesGroup,
                                { update { it.copy(showFavoritesGroup = !it.showFavoritesGroup) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_recently_watched), "live/show_recent_group") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_recently_watched),
                                context.getString(R.string.iptv_settings_the_group_of_channels_you_watched_last),
                                s.showRecentGroup,
                                { update { it.copy(showRecentGroup = !it.showRecentGroup) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_all_channels), "live/show_all_group") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_all_channels),
                                context.getString(R.string.iptv_settings_the_group_with_every_channel_in_it),
                                s.showAllChannelsGroup,
                                { update { it.copy(showAllChannelsGroup = !it.showAllChannelsGroup) } }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_the_list))
                        ChoiceRow(context.getString(R.string.iptv_settings_group_by_playlist), "live/group_playlist_headings") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_group_by_playlist),
                                context.getString(R.string.iptv_settings_with_more_than_one_playlist_each_playlist_s),
                                s.groupPlaylistHeadings,
                                { update { it.copy(groupPlaylistHeadings = !it.groupPlaylistHeadings) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_channel_counts), "live/show_group_counts") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_channel_counts),
                                context.getString(R.string.iptv_settings_the_number_of_channels_next_to_each_group),
                                s.showGroupCounts,
                                { update { it.copy(showGroupCounts = !it.showGroupCounts) } }
                            )
                        }
                        // The flag or icon in front of each group.
                        ChoiceRow(context.getString(R.string.mui_set_group_icons), "live/group_icons") {
                            SettingsToggleRow(
                                context.getString(R.string.mui_set_group_icons),
                                context.getString(R.string.mui_set_group_icons_summary),
                                s.groupIcons,
                                { update { it.copy(groupIcons = !it.groupIcons) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_group_order), "live/group_sort") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_group_order),
                                subtitle = context.getString(R.string.iptv_settings_how_the_group_list_is_sorted_your_order),
                                value = when (s.groupSort) { "playlist" -> context.getString(R.string.iptv_settings_playlist_order); "name" -> context.getString(R.string.iptv_settings_name_a_z); else -> context.getString(R.string.iptv_settings_your_order) },
                                onClick = {
                                    update { st -> st.copy(groupSort = when (st.groupSort) { "custom" -> "playlist"; "playlist" -> "name"; else -> "custom" }) }
                                }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_channels_in_a_group))
                        ChoiceRow(context.getString(R.string.iptv_group_duplicate_channels), "live/group_duplicate_channels") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_group_duplicate_channels),
                                context.getString(R.string.iptv_group_duplicate_channels_hint),
                                s.groupDuplicateChannels,
                                { update { it.copy(groupDuplicateChannels = !it.groupDuplicateChannels) } }
                            )
                        }
                        if (s.groupDuplicateChannels) ChannelChecksSetting(viewModel.channelChecksRepository)
                        ChoiceRow(context.getString(R.string.iptv_settings_channel_order), "live/channel_sort") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_channel_order),
                                subtitle = context.getString(R.string.iptv_settings_how_channels_are_sorted_in_every_group_favorites),
                                value = when (s.channelSort) {
                                    ChannelSort.PLAYLIST -> context.getString(R.string.iptv_settings_playlist_order)
                                    ChannelSort.NUMBER -> context.getString(R.string.iptv_settings_channel_number)
                                    ChannelSort.NAME -> context.getString(R.string.iptv_settings_name)
                                },
                                onClick = { dialog = LiveDialog.SortChoice }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_number_channels_1_2_3_in_each_group), "live/sequential_numbers") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_number_channels_1_2_3_in_each_group),
                                context.getString(R.string.iptv_settings_replaces_the_playlist_s_numbers_with_each_channel),
                                s.sequentialNumbers,
                                { update { it.copy(sequentialNumbers = !it.sequentialNumbers) } }
                            )
                        }
                    }
                }
            if (showSection(LiveTvPage.ON_DEMAND, "page_on_demand")) item(key = "page_on_demand") { ChoicePageLine(LIVE_PAGE_KEYS.getValue(LiveTvPage.ON_DEMAND)) }


                // ------------------------------------------------------------ On Demand
                if (showSection(LiveTvPage.ON_DEMAND, "on_demand")) item(key = "on_demand") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_on_demand),
                        summary = when {
                            onDemandStatus.loading -> onDemandStatus.message ?: context.getString(R.string.iptv_settings_importing_movies_and_series)
                            !onDemandHas -> context.getString(R.string.iptv_settings_nothing_imported_yet)
                            else -> context.getString(R.string.iptv_settings_movies_series_imported) + when {
                                !s.onDemandEnabled -> context.getString(R.string.iptv_settings_switched_off)
                                s.onDemandInSidebar -> context.getString(R.string.iptv_settings_in_the_side_menu)
                                else -> ""
                            }
                        },
                        icon = Icons.Default.Movie,
                        open = "on_demand" in open,
                        onToggle = { toggle("on_demand") },
                        focusFirst = firstFocus(LiveTvPage.ON_DEMAND)
                    ) {
                        Text(
                            text = context.getString(R.string.iptv_settings_movies_and_series_from_xtream_logins_with_movies),
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextSecondary,
                            modifier = Modifier.padding(horizontal = NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.sm)
                        )
                        if (onDemandStatus.loading) LoadingLine(onDemandStatus.message ?: context.getString(R.string.iptv_settings_importing_movies_and_series))
                        SubHeading(context.getString(R.string.iptv_settings_providers))
                        SettingsActionRow(
                            context.getString(R.string.iptv_settings_update_movies_series_now),
                            onDemandStatus.message ?: if (onDemandHas) context.getString(R.string.iptv_settings_imported_updates_once_a_day_by_itself) else context.getString(R.string.iptv_settings_nothing_imported_yet),
                            onClick = { viewModel.onDemand.refreshNow() }
                        )
                        // One switch per Xtream login (logins added before On Demand start switched off).
                        playlists.filter { it.hasVod }.forEach { pl ->
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_movies_series_from_1_s, pl.name),
                                if (pl.importVod) context.getString(R.string.iptv_settings_included) else context.getString(R.string.iptv_settings_not_included_switch_on_to_import_this_provider),
                                pl.importVod,
                                { viewModel.savePlaylist(pl.copy(importVod = !pl.importVod, vodSwitchSet = true)) }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_browsing))
                        var pickingSort by remember { mutableStateOf(false) }
                        val defaultSort = com.nuvio.tv.livetv.ondemand.VodSort.parse(s.vodDefaultSort)?.first
                            ?: com.nuvio.tv.livetv.ondemand.VodSort.DEFAULT
                        ChoiceRow(context.getString(R.string.iptv_settings_default_sort_order), "live/vod_default_sort") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_default_sort_order),
                                subtitle = context.getString(R.string.iptv_settings_how_each_group_is_sorted_unless_you_pick),
                                value = stringResource(com.nuvio.tv.livetv.ondemand.vodSortLabelResource(defaultSort)),
                                onClick = { pickingSort = true }
                            )
                        }
                        if (pickingSort) com.nuvio.tv.livetv.ondemand.VodSortPicker(
                            title = context.getString(R.string.iptv_settings_default_sort_order),
                            current = defaultSort,
                            onPick = { picked ->
                                pickingSort = false
                                val p = picked ?: com.nuvio.tv.livetv.ondemand.VodSort.DEFAULT
                                update { it.copy(vodDefaultSort = com.nuvio.tv.livetv.ondemand.VodSort.encode(p)) }
                            },
                            onDismiss = { pickingSort = false }
                        )
                        ChoiceRow(context.getString(R.string.iptv_settings_merge_duplicates), "live/vod_merge_duplicates") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_merge_duplicates),
                                context.getString(R.string.iptv_settings_shows_each_movie_or_series_once_even_when),
                                s.vodMergeDuplicates,
                                { update { it.copy(vodMergeDuplicates = !it.vodMergeDuplicates) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_hide_non_english_titles), "live/vod_hide_non_english") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_hide_non_english_titles),
                                context.getString(R.string.iptv_settings_hide_non_english_titles_sub),
                                s.vodHideNonEnglish,
                                { update { it.copy(vodHideNonEnglish = !it.vodHideNonEnglish) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_play_straight_from_my_provider), "live/on_demand_play_direct") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_play_straight_from_my_provider),
                                context.getString(R.string.iptv_settings_play_on_a_title_opened_from_on_demand),
                                s.onDemandPlayDirect,
                                { update { it.copy(onDemandPlayDirect = !it.onDemandPlayDirect) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_use_posters_from_my_addons), "live/on_demand_addon_posters") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_use_posters_from_my_addons),
                                context.getString(R.string.iptv_settings_your_addons_posters_where_they_have_the_title),
                                s.onDemandAddonPosters,
                                { update { it.copy(onDemandAddonPosters = !it.onDemandAddonPosters) } }
                            )
                        }
                        SettingsActionRow(
                            context.getString(R.string.iptv_settings_show_hidden_categories), context.getString(R.string.iptv_settings_brings_back_every_on_demand_category_you_hid),
                            "${user.vodHiddenCategories.size}", onClick = {
                                confirm(context.getString(R.string.iptv_settings_show_hidden_categories_2), context.getString(R.string.iptv_settings_every_on_demand_category_you_hid_comes_back), context.getString(R.string.iptv_settings_show)) { viewModel.clearVodHidden() }
                            }
                        )
                    }
                }
            if (s.showInSidebar && show(LiveTvPage.GUIDE)) item(key = "page_guide") { ChoicePageLine(LIVE_PAGE_KEYS.getValue(LiveTvPage.GUIDE)) }


                // ------------------------------------------------------------ Guide Layout
                if (showSection(LiveTvPage.GUIDE, "layout")) item(key = "layout") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_guide_layout),
                        summary = context.getString(R.string.iptv_settings_what_the_guide_shows_and_how_much_fits),
                        icon = Icons.Default.GridView,
                        open = "layout" in open,
                        onToggle = { toggle("layout") },
                        focusFirst = firstFocus(LiveTvPage.GUIDE)
                    ) {
                        SubHeading(context.getString(R.string.iptv_settings_look))
                        ChoiceRow(context.getString(R.string.iptv_settings_modern_size), "live/modern_size") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_modern_size),
                                subtitle = context.getString(R.string.iptv_settings_modern_size_summary),
                                value = com.nuvio.tv.livetv.modern.modernOptionLabel(context, s.modernSize),
                                onClick = { update { it.copy(modernSize = com.nuvio.tv.livetv.modern.modernNext(it.modernSize, listOf("compact", "default", "large", "xlarge"))) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_modern_full_bar), "live/modern_full_bar") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_modern_full_bar),
                                subtitle = context.getString(R.string.iptv_settings_modern_full_bar_summary),
                                value = com.nuvio.tv.livetv.modern.modernOptionLabel(context, if (s.modernFullBar == "full") "fade" else s.modernFullBar),
                                onClick = { update { it.copy(modernFullBar = com.nuvio.tv.livetv.modern.modernNext(if (it.modernFullBar == "full") "fade" else it.modernFullBar, listOf("fade", "panel"))) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_modern_flags), "live/modern_flags") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_modern_flags),
                                context.getString(R.string.iptv_settings_modern_flags_summary),
                                s.modernFlags,
                                { update { it.copy(modernFlags = !it.modernFlags) } }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_top_of_the_guide))
                        ChoiceRow(context.getString(R.string.iptv_settings_show_info_panel), "live/show_program_details") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_info_panel),
                                context.getString(R.string.iptv_settings_the_panel_with_the_highlighted_show_s_poster),
                                s.showProgramDetails,
                                { update { it.copy(showProgramDetails = !it.showProgramDetails) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_preview_window), "live/show_preview") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_preview_window),
                                context.getString(R.string.iptv_settings_the_small_video_of_the_highlighted_channel_in),
                                s.showPreview,
                                { update { it.copy(showPreview = !it.showPreview) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_smaller_info_panel_preview), "live/small_header") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_smaller_info_panel_preview),
                                context.getString(R.string.iptv_settings_shrinks_the_top_of_the_guide_to_about),
                                s.smallHeader,
                                { update { it.copy(smallHeader = !it.smallHeader) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_posters), "live/show_posters") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_posters),
                                context.getString(R.string.iptv_settings_posters_for_what_s_on_from_your_addons),
                                s.showPosters,
                                { update { it.copy(showPosters = !it.showPosters) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.mui_disp_artwork), "live/guide_info_hidden") {
                            SettingsToggleRow(
                                context.getString(R.string.mui_disp_artwork),
                                context.getString(R.string.mui_disp_artwork_note),
                                com.nuvio.tv.livetv.ui.BarPart.POSTER !in com.nuvio.tv.livetv.ui.BarPart.parse(s.guideInfoHidden),
                                {
                                    update {
                                        val cur = com.nuvio.tv.livetv.ui.BarPart.parse(it.guideInfoHidden)
                                        val part = com.nuvio.tv.livetv.ui.BarPart.POSTER
                                        it.copy(guideInfoHidden = com.nuvio.tv.livetv.ui.BarPart.join(if (part in cur) cur - part else cur + part))
                                    }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_playlist_name_in_info_panel), "live/show_playlist_in_info") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_playlist_name_in_info_panel),
                                context.getString(R.string.iptv_settings_which_playlist_the_highlighted_channel_comes_from),
                                s.showPlaylistInInfo,
                                { update { it.copy(showPlaylistInInfo = !it.showPlaylistInInfo) } }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_info_panel_parts))
                        ChoiceRow(context.getString(R.string.iptv_settings_show_channel_name_logo), "live/guide_info_hidden") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_channel_name_logo),
                                context.getString(R.string.iptv_settings_the_channel_line_at_the_top_of_the),
                                com.nuvio.tv.livetv.ui.GuideInfoPart.CHANNEL !in com.nuvio.tv.livetv.ui.BarPart.parse(s.guideInfoHidden),
                                {
                                    update {
                                        val cur = com.nuvio.tv.livetv.ui.BarPart.parse(it.guideInfoHidden)
                                        val key = com.nuvio.tv.livetv.ui.GuideInfoPart.CHANNEL
                                        it.copy(guideInfoHidden = com.nuvio.tv.livetv.ui.BarPart.join(if (key in cur) cur - key else cur + key))
                                    }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_live_catch_up_tags), "live/guide_info_hidden") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_live_catch_up_tags),
                                context.getString(R.string.iptv_settings_the_small_tags_beside_the_channel_name),
                                com.nuvio.tv.livetv.ui.GuideInfoPart.TAGS !in com.nuvio.tv.livetv.ui.BarPart.parse(s.guideInfoHidden),
                                {
                                    update {
                                        val cur = com.nuvio.tv.livetv.ui.BarPart.parse(it.guideInfoHidden)
                                        val key = com.nuvio.tv.livetv.ui.GuideInfoPart.TAGS
                                        it.copy(guideInfoHidden = com.nuvio.tv.livetv.ui.BarPart.join(if (key in cur) cur - key else cur + key))
                                    }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_title), "live/guide_info_hidden") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_title),
                                context.getString(R.string.iptv_settings_the_big_show_title),
                                com.nuvio.tv.livetv.ui.GuideInfoPart.TITLE !in com.nuvio.tv.livetv.ui.BarPart.parse(s.guideInfoHidden),
                                {
                                    update {
                                        val cur = com.nuvio.tv.livetv.ui.BarPart.parse(it.guideInfoHidden)
                                        val key = com.nuvio.tv.livetv.ui.GuideInfoPart.TITLE
                                        it.copy(guideInfoHidden = com.nuvio.tv.livetv.ui.BarPart.join(if (key in cur) cur - key else cur + key))
                                    }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_start_end_time), "live/guide_info_hidden") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_start_end_time),
                                context.getString(R.string.iptv_settings_like_8_00_pm_9_00_pm),
                                com.nuvio.tv.livetv.ui.GuideInfoPart.TIME !in com.nuvio.tv.livetv.ui.BarPart.parse(s.guideInfoHidden),
                                {
                                    update {
                                        val cur = com.nuvio.tv.livetv.ui.BarPart.parse(it.guideInfoHidden)
                                        val key = com.nuvio.tv.livetv.ui.GuideInfoPart.TIME
                                        it.copy(guideInfoHidden = com.nuvio.tv.livetv.ui.BarPart.join(if (key in cur) cur - key else cur + key))
                                    }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_time_left), "live/guide_info_hidden") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_time_left),
                                context.getString(R.string.iptv_settings_like_25_min_left),
                                com.nuvio.tv.livetv.ui.GuideInfoPart.LEFT !in com.nuvio.tv.livetv.ui.BarPart.parse(s.guideInfoHidden),
                                {
                                    update {
                                        val cur = com.nuvio.tv.livetv.ui.BarPart.parse(it.guideInfoHidden)
                                        val key = com.nuvio.tv.livetv.ui.GuideInfoPart.LEFT
                                        it.copy(guideInfoHidden = com.nuvio.tv.livetv.ui.BarPart.join(if (key in cur) cur - key else cur + key))
                                    }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_category), "live/guide_info_hidden") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_category),
                                context.getString(R.string.iptv_settings_like_drama_or_sports),
                                com.nuvio.tv.livetv.ui.GuideInfoPart.CATEGORY !in com.nuvio.tv.livetv.ui.BarPart.parse(s.guideInfoHidden),
                                {
                                    update {
                                        val cur = com.nuvio.tv.livetv.ui.BarPart.parse(it.guideInfoHidden)
                                        val key = com.nuvio.tv.livetv.ui.GuideInfoPart.CATEGORY
                                        it.copy(guideInfoHidden = com.nuvio.tv.livetv.ui.BarPart.join(if (key in cur) cur - key else cur + key))
                                    }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_progress_bar), "live/guide_info_hidden") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_progress_bar),
                                context.getString(R.string.iptv_settings_how_far_into_the_show_you_are),
                                com.nuvio.tv.livetv.ui.GuideInfoPart.PROGRESS !in com.nuvio.tv.livetv.ui.BarPart.parse(s.guideInfoHidden),
                                {
                                    update {
                                        val cur = com.nuvio.tv.livetv.ui.BarPart.parse(it.guideInfoHidden)
                                        val key = com.nuvio.tv.livetv.ui.GuideInfoPart.PROGRESS
                                        it.copy(guideInfoHidden = com.nuvio.tv.livetv.ui.BarPart.join(if (key in cur) cur - key else cur + key))
                                    }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_description), "live/guide_info_hidden") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_description),
                                context.getString(R.string.iptv_settings_the_text_about_the_show),
                                com.nuvio.tv.livetv.ui.GuideInfoPart.DESCRIPTION !in com.nuvio.tv.livetv.ui.BarPart.parse(s.guideInfoHidden),
                                {
                                    update {
                                        val cur = com.nuvio.tv.livetv.ui.BarPart.parse(it.guideInfoHidden)
                                        val key = com.nuvio.tv.livetv.ui.GuideInfoPart.DESCRIPTION
                                        it.copy(guideInfoHidden = com.nuvio.tv.livetv.ui.BarPart.join(if (key in cur) cur - key else cur + key))
                                    }
                                }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_channel_rows))
                        ChoiceRow(context.getString(R.string.iptv_settings_show_channel_names), "live/show_channel_names") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_channel_names),
                                context.getString(R.string.iptv_settings_off_just_numbers_and_logos_which_leaves_more),
                                s.showChannelNames,
                                { update { it.copy(showChannelNames = !it.showChannelNames) } }
                            )
                        }
                        if (s.showChannelNames) {
                            ChoiceRow(context.getString(R.string.iptv_settings_detailed_guide_rows), "live/detailed_guide_rows") {
                                SettingsToggleRow(
                                    context.getString(R.string.iptv_settings_detailed_guide_rows),
                                    context.getString(R.string.iptv_settings_detailed_guide_rows_desc),
                                    s.detailedGuideRows,
                                    { update { it.copy(detailedGuideRows = !it.detailedGuideRows) } }
                                )
                            }
                            if (!s.detailedGuideRows) {
                                ChoiceRow(context.getString(R.string.iptv_settings_two_line_channel_names), "live/two_line_channel_names") {
                                    SettingsToggleRow(
                                        context.getString(R.string.iptv_settings_two_line_channel_names),
                                        context.getString(R.string.iptv_settings_two_line_channel_names_desc),
                                        s.twoLineChannelNames,
                                        { update { it.copy(twoLineChannelNames = !it.twoLineChannelNames) } }
                                    )
                                }
                            }
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_channel_numbers), "live/show_channel_numbers") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_channel_numbers),
                                context.getString(R.string.iptv_settings_the_number_in_front_of_each_channel),
                                s.showChannelNumbers,
                                { update { it.copy(showChannelNumbers = !it.showChannelNumbers) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_channel_logos), "live/show_channel_logos") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_channel_logos),
                                context.getString(R.string.iptv_settings_the_logo_in_front_of_each_channel_name),
                                s.showChannelLogos,
                                { update { it.copy(showChannelLogos = !it.showChannelLogos) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.mui_guide_favorite_badge), "live/modern_guide_favorite_badge") {
                            SettingsToggleRow(
                                context.getString(R.string.mui_guide_favorite_badge),
                                null,
                                s.showGuideFavoriteBadge,
                                { update { it.copy(showGuideFavoriteBadge = !it.showGuideFavoriteBadge) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.mui_guide_catchup_badge), "live/modern_guide_catchup_badge") {
                            SettingsToggleRow(
                                context.getString(R.string.mui_guide_catchup_badge),
                                null,
                                s.showGuideCatchupBadge,
                                { update { it.copy(showGuideCatchupBadge = !it.showGuideCatchupBadge) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_outline_the_playing_channel), "live/mark_playing_channel") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_outline_the_playing_channel),
                                context.getString(R.string.iptv_settings_a_red_outline_around_the_channel_you_re),
                                s.markPlayingChannel,
                                { update { it.copy(markPlayingChannel = !it.markPlayingChannel) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.mui_disp_two_line_program_titles), "live/two_line_program_titles") {
                            SettingsToggleRow(
                                context.getString(R.string.mui_disp_two_line_program_titles),
                                context.getString(R.string.mui_disp_two_line_program_titles_note),
                                s.twoLineProgramTitles,
                                { update { it.copy(twoLineProgramTitles = !it.twoLineProgramTitles) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.mui_disp_time_slots), "live/guide_time_slots") {
                            SettingsActionRow(
                                title = context.getString(R.string.mui_disp_time_slots),
                                subtitle = null,
                                value = guideSlotsLabel(context, s.guideTimeSlots),
                                onClick = { dialog = LiveDialog.GuideSlots }
                            )
                        }
                        ChoiceRow(context.getString(R.string.mui_disp_rows), "live/guide_rows") {
                            SettingsActionRow(
                                title = context.getString(R.string.mui_disp_rows),
                                subtitle = null,
                                value = guideRowsLabel(context, com.nuvio.tv.livetv.mui.guideRowShown(com.nuvio.tv.livetv.mui.GuideRowFit.rows, s.guideRows)),
                                onClick = { dialog = LiveDialog.GuideRowCount }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_times_in_the_guide), "live/show_program_times") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_times_in_the_guide),
                                context.getString(R.string.iptv_settings_each_show_s_start_and_end_time_under),
                                s.showProgramTimes,
                                { update { it.copy(showProgramTimes = !it.showProgramTimes) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_episode_numbers), "live/show_episode_numbers") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_episode_numbers),
                                context.getString(R.string.iptv_settings_episode_numbers_like_s2_e5_after_show_titles),
                                s.showEpisodeNumbers,
                                { update { it.copy(showEpisodeNumbers = !it.showEpisodeNumbers) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_show_the_now_line), "live/show_now_line") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_show_the_now_line),
                                context.getString(R.string.iptv_settings_the_line_that_marks_the_current_time_across),
                                s.showNowLine,
                                { update { it.copy(showNowLine = !it.showNowLine) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_quality_badges), "live/show_quality_badges") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_quality_badges),
                                context.getString(R.string.iptv_settings_4k_fhd_hd_or_sd_next_to_channels),
                                s.showQualityBadges,
                                { update { it.copy(showQualityBadges = !it.showQualityBadges) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_frame_rate_on_the_info_bar), "live/show_frame_rate") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_frame_rate_on_the_info_bar),
                                context.getString(R.string.iptv_settings_shows_how_smooth_the_channel_is_25_30),
                                s.showFrameRate,
                                { update { it.copy(showFrameRate = !it.showFrameRate) } }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_look))
                        ChoiceRow(context.getString(R.string.iptv_settings_guide_sports_background), "live/guide_backdrop") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_guide_sports_background),
                                subtitle = context.getString(R.string.iptv_settings_the_backdrop_behind_the_tv_guide_and_the),
                                value = guideBackdropLabel(context, s.guideBackdrop),
                                onClick = { update { it.copy(guideBackdrop = com.nuvio.tv.livetv.ui.GuideBackdrops.next(it.guideBackdrop)) } }
                            )
                        }
                    }
                }
            if (s.showInSidebar && show(LiveTvPage.PLAYBACK)) item(key = "page_playback") { ChoicePageLine(LIVE_PAGE_KEYS.getValue(LiveTvPage.PLAYBACK)) }


                // ------------------------------------------------------------ Watching
                if (showSection(LiveTvPage.PLAYBACK, "watching")) item(key = "watching") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_opening_channel_surfing),
                        summary = context.getString(R.string.iptv_settings_opening_live_tv_changing_channels_the_info_bar),
                        icon = Icons.Default.PlayCircleFilled,
                        open = "watching" in open,
                        onToggle = { toggle("watching") },
                        focusFirst = firstFocus(LiveTvPage.PLAYBACK),
                    ) {
                        SubHeading(context.getString(R.string.iptv_settings_moving_around))
                        ChoiceRow(context.getString(R.string.iptv_settings_simple_live_tv), "live/simple_live_tv") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_simple_live_tv),
                                context.getString(R.string.iptv_settings_simple_live_tv_description),
                                s.simpleLiveTv,
                                { update { it.copy(simpleLiveTv = !it.simpleLiveTv) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_ok_opens_full_screen), "live/fullscreen_on_select") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_ok_opens_full_screen),
                                context.getString(R.string.iptv_settings_ok_on_a_show_goes_straight_to_full),
                                s.openFullscreenOnSelect,
                                { update { it.copy(openFullscreenOnSelect = !it.openFullscreenOnSelect) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.choice_name_browse_names), "live/browse_by_channel_name") {
                            SettingsToggleRow(
                                context.getString(R.string.choice_name_browse_names),
                                context.getString(R.string.iptv_settings_picking_a_group_lands_on_the_channel_names),
                                s.browseByChannelName,
                                { update { it.copy(browseByChannelName = !it.browseByChannelName) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.choice_name_overlay), "live/overlay_mode") {
                            SettingsToggleRow(
                                context.getString(R.string.choice_name_overlay),
                                context.getString(R.string.iptv_settings_left_while_watching_shows_channels_and_schedules_over),
                                s.overlayMode,
                                { update { it.copy(overlayMode = !it.overlayMode) } }
                            )
                        }
                        // Shown either way: it also covers the Backups lists and the Multiview picker.
                        ChoiceRow(context.getString(R.string.iptv_settings_overlay_keep_list_open_when_changing_channel), "live/overlay_keep_open") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_overlay_keep_list_open_when_changing_channel),
                                context.getString(R.string.choice_keep_open_hint),
                                s.overlayKeepOpen,
                                { update { it.copy(overlayKeepOpen = !it.overlayKeepOpen) } }
                            )
                        }
                        if (s.overlayMode) {
                            ChoiceRow(context.getString(R.string.choice_name_overlay_details), "live/overlay_show_details") {
                                SettingsToggleRow(
                                    context.getString(R.string.choice_name_overlay_details),
                                    context.getString(R.string.iptv_settings_the_highlighted_channel_s_upcoming_shows_and_what),
                                    s.overlayShowDetails,
                                    { update { it.copy(overlayShowDetails = !it.overlayShowDetails) } }
                                )
                            }
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_channel_up_down_moves_within), "live/zap_mode") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_channel_up_down_moves_within),
                                subtitle = context.getString(R.string.iptv_settings_which_channels_up_and_down_or_ch_and),
                                value = if (s.zapMode == ZapMode.GROUP) context.getString(R.string.iptv_settings_current_group) else context.getString(R.string.iptv_settings_all_channels),
                                onClick = { dialog = LiveDialog.ZapModeChoice }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_channel_surfing_browse_before_switching), "live/channel_surf") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_channel_surfing_browse_before_switching),
                                context.getString(R.string.iptv_settings_up_down_and_ch_ch_show_what_s),
                                s.channelSurf,
                                { update { it.copy(channelSurf = !it.channelSurf) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_reverse_channel_up_down), "live/reverse_zap") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_reverse_channel_up_down),
                                context.getString(R.string.iptv_settings_up_goes_to_the_previous_channel_instead_of),
                                s.reverseZap,
                                { update { it.copy(reverseZap = !it.reverseZap) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_quick_channels), "live/panel_row", "live/panel_row_opens", "live/panel_row_last", "live/panel_row_lists") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_quick_channels),
                                subtitle = context.getString(R.string.iptv_settings_shortcuts_under_the_play_bar_press_ok_while),
                                value = if (!com.nuvio.tv.livetv.model.PanelRowLists.shown(s)) context.getString(R.string.playback_afr_off) else {
                                    val n = com.nuvio.tv.livetv.model.PanelRowLists.parse(s).count { it.on }
                                    if (n == 1) context.getString(R.string.iptv_settings_1_list) else context.getString(R.string.iptv_settings_1_s_lists, n)
                                },
                                onClick = { dialog = LiveDialog.ChannelRow }
                            )
                        }
                        ChoiceRow(context.getString(R.string.choice_name_backup_order), "live/backup_group_by", "live/backup_group_order", "live/backup_quality_order", "live/backup_source_order") {
                            SettingsActionRow(
                                title = context.getString(R.string.choice_name_backup_order),
                                subtitle = context.getString(R.string.iptv_backup_order_row_subtitle),
                                value = backupGroupByLabel(s),
                                onClick = { dialog = LiveDialog.BackupOrder }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_play_bar_background), "live/panel_background") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_play_bar_background),
                                subtitle = context.getString(R.string.iptv_settings_how_dark_the_play_bar_is_standard_or),
                                value = when (s.panelBackground) { "darker" -> context.getString(R.string.iptv_settings_standard); "solid" -> context.getString(R.string.iptv_settings_darkest); else -> context.getString(R.string.iptv_settings_lightest) },
                                onClick = {
                                    update {
                                        it.copy(panelBackground = when (it.panelBackground) { "standard" -> "darker"; "darker" -> "solid"; else -> "standard" })
                                    }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_info_bar_stays_for), "live/banner_seconds") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_info_bar_stays_for),
                                subtitle = context.getString(R.string.iptv_settings_how_long_the_show_info_stays_on_screen),
                                value = context.getString(R.string.iptv_settings_1_s_seconds, s.infoBannerSeconds),
                                onClick = { dialog = LiveDialog.BannerTime }
                            )
                        }
                    }
                }

                // ------------------------------------------------------------ Picture, Sound & Clock
                if (showSection(LiveTvPage.PLAYBACK, "picture")) item(key = "picture") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_picture_sound_clock),
                        summary = context.getString(R.string.iptv_settings_the_clock_frame_rate_pausing_and_catch_up),
                        icon = Icons.Default.PlayCircleFilled,
                        open = "picture" in open,
                        onToggle = { toggle("picture") }
                    ) {
                        SubHeading(context.getString(R.string.iptv_settings_picture_sound))
                        ChoiceRow(context.getString(R.string.iptv_settings_captions_on_by_default), "live/captions_by_default") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_captions_on_by_default),
                                context.getString(R.string.iptv_settings_turns_captions_on_when_a_channel_has_them),
                                s.captionsByDefault,
                                { update { it.copy(captionsByDefault = !it.captionsByDefault) } }
                            )
                        }
                        val appearance = s.subtitleAppearance
                        ChoiceRow(context.getString(R.string.live_tv_subtitle_size), "live/subtitle_size_percent") {
                            SliderSettingsItem(
                                title = context.getString(R.string.live_tv_subtitle_size),
                                value = appearance.sizePercent,
                                valueText = context.getString(R.string.live_tv_subtitle_size_percent, appearance.sizePercent),
                                minValue = LiveSubtitleAppearance.SIZE_RANGE.first,
                                maxValue = LiveSubtitleAppearance.SIZE_RANGE.last,
                                step = LiveSubtitleAppearance.SIZE_STEP,
                                onValueChange = { size ->
                                    update { it.copy(subtitleAppearance = it.subtitleAppearance.copy(sizePercent = size)) }
                                }
                            )
                        }
                        val position = appearance.verticalOffsetPercent
                        ChoiceRow(context.getString(R.string.live_tv_subtitle_position), "live/subtitle_vertical_offset_percent") {
                            SliderSettingsItem(
                                title = context.getString(R.string.live_tv_subtitle_position),
                                value = position,
                                valueText = when {
                                    position > 0 -> context.getString(R.string.live_tv_subtitle_position_higher, position)
                                    position < 0 -> context.getString(R.string.live_tv_subtitle_position_lower, -position)
                                    else -> context.getString(R.string.live_tv_subtitle_position_default)
                                },
                                minValue = LiveSubtitleAppearance.VERTICAL_OFFSET_RANGE.first,
                                maxValue = LiveSubtitleAppearance.VERTICAL_OFFSET_RANGE.last,
                                step = LiveSubtitleAppearance.VERTICAL_OFFSET_STEP,
                                onValueChange = { offset ->
                                    update {
                                        it.copy(subtitleAppearance = it.subtitleAppearance.copy(verticalOffsetPercent = offset))
                                    }
                                }
                            )
                        }
                        // Audio sync is set per channel from the play bar's Audio page; here it can be cleared everywhere.
                        com.nuvio.tv.livetv.player.ChannelAudioSync.init(context)
                        val audioSynced = com.nuvio.tv.livetv.player.ChannelAudioSync.values.collectAsState().value.size
                        SettingsActionRow(
                            title = context.getString(R.string.iptv_audio_sync_settings),
                            subtitle = context.getString(R.string.iptv_audio_sync_settings_hint),
                            value = if (audioSynced == 0) context.getString(R.string.iptv_audio_sync_none)
                                else context.getString(R.string.iptv_audio_sync_reset_all, audioSynced),
                            onClick = { if (audioSynced > 0) com.nuvio.tv.livetv.player.ChannelAudioSync.clearAll() }
                        )
                        ChoiceRow(context.getString(R.string.iptv_settings_audio_passthrough), "live/audio_passthrough") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_audio_passthrough),
                                context.getString(R.string.iptv_settings_sends_dolby_audio_untouched_to_your_tv_or),
                                s.audioPassthrough,
                                { update { it.copy(audioPassthrough = !it.audioPassthrough) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_match_frame_rate), "live/frame_rate_mode") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_match_frame_rate),
                                subtitle = context.getString(R.string.iptv_settings_switches_the_tv_to_the_video_s_frame),
                                value = frameRateModes(context).firstOrNull { it.first == s.frameRateMode }?.second ?: context.getString(R.string.playback_afr_off),
                                onClick = { dialog = LiveDialog.FrameRate }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_pause_catch_up))
                        ChoiceRow(context.getString(R.string.iptv_settings_pause_and_rewind_live_tv), "live/timeshift_enabled") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_pause_and_rewind_live_tv),
                                context.getString(R.string.iptv_settings_on_channels_without_catch_up_pausing_records_the),
                                s.timeshiftEnabled,
                                { update { it.copy(timeshiftEnabled = !it.timeshiftEnabled) } }
                            )
                        }
                        if (s.timeshiftEnabled) ChoiceRow(context.getString(R.string.iptv_settings_rewind_anytime), "live/rewind_always") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_rewind_anytime),
                                context.getString(R.string.iptv_settings_full_screen_channels_keep_a_rolling_recording_so),
                                s.rewindAlways,
                                { update { it.copy(rewindAlways = !it.rewindAlways) } }
                            )
                        }
                        if (s.timeshiftEnabled) {
                            // Longer buffers when recordings go to a USB drive (far more room).
                            val onDrive = s.recordingStorage.isNotEmpty()
                            // 10 minutes by default: Fire TV Sticks and similar have little free space.
                            val lengths = if (onDrive) listOf(10, 15, 30, 60, 120, 240) else listOf(10, 15, 30, 60, 120)
                            ChoiceRow(context.getString(R.string.iptv_settings_keep_up_to), "live/timeshift_minutes") {
                                SettingsActionRow(
                                    title = context.getString(R.string.iptv_settings_keep_up_to),
                                    subtitle = context.getString(R.string.iptv_settings_how_far_back_you_can_go_saved_to),
                                    value = context.getString(R.string.iptv_settings_buffer_estimate, context.resources.getQuantityString(R.plurals.iptv_settings_minutes_short, s.timeshiftMinutes, s.timeshiftMinutes), (s.timeshiftMinutes * 35).let { mb -> if (mb >= 1000) context.getString(R.string.iptv_settings_1f_gb, mb / 1024f) else context.getString(R.string.iptv_settings_1_s_mb, mb) }),
                                    onClick = {
                                        update { st ->
                                            val i = lengths.indexOf(st.timeshiftMinutes)
                                            st.copy(timeshiftMinutes = lengths[if (i < 0) 1 else (i + 1) % lengths.size])
                                        }
                                    }
                                )
                            }
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_faster_catch_up_skipping), "live/catchup_cache") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_faster_catch_up_skipping),
                                context.getString(R.string.iptv_settings_saves_a_replay_to_the_device_while_you),
                                s.catchupCache,
                                { update { it.copy(catchupCache = !it.catchupCache) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_prefer_hls_for_catch_up), "live/catchup_prefer_hls") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_prefer_hls_for_catch_up),
                                context.getString(R.string.iptv_settings_asks_xtream_providers_for_replays_in_hls_m3u8),
                                s.catchupPreferHls,
                                { viewModel.setCatchupPreferHls(!s.catchupPreferHls) }
                            )
                        }
                        SettingsNote(context.getString(R.string.iptv_settings_catch_up_time_shift_is_set_for_each))
                        SubHeading(context.getString(R.string.iptv_settings_connection))
                        ChoiceRow(context.getString(R.string.iptv_settings_buffer_size), "live/buffer_size") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_buffer_size),
                                subtitle = context.getString(R.string.iptv_settings_larger_rides_out_a_slow_connection_or_provider),
                                value = when (s.bufferSize) { "none" -> context.getString(R.string.iptv_settings_none); "small" -> context.getString(R.string.iptv_settings_small); "large" -> context.getString(R.string.iptv_settings_large); "xlarge" -> context.getString(R.string.iptv_settings_extra_large_2); else -> context.getString(R.string.iptv_settings_normal) },
                                onClick = {
                                    update { st -> st.copy(bufferSize = when (st.bufferSize) { "none" -> "small"; "small" -> "normal"; "normal" -> "large"; "large" -> "xlarge"; else -> "none" }) }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_adaptive_live_buffer), "live/adaptive_live_buffer") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_adaptive_live_buffer),
                                context.getString(R.string.iptv_settings_adaptive_live_buffer_description),
                                s.adaptiveLiveBufferEnabled,
                                { update { it.copy(adaptiveLiveBufferEnabled = !it.adaptiveLiveBufferEnabled) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_reconnect_automatically), "live/auto_reconnect") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_reconnect_automatically),
                                context.getString(R.string.iptv_settings_tries_the_stream_again_by_itself_if_it),
                                s.autoReconnect,
                                { update { it.copy(autoReconnect = !it.autoReconnect) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_switch_to_a_backup_channel), "live/auto_backup_channel") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_switch_to_a_backup_channel),
                                context.getString(R.string.iptv_settings_backup_channel_description),
                                s.autoBackupChannel,
                                { update { it.copy(autoBackupChannel = !it.autoBackupChannel) } }
                            )
                        }
                    }
                }

                // ------------------------------------------------------------ Guide Listings
                if (showSection(LiveTvPage.GUIDE, "listings")) item(key = "listings") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_guide_listings),
                        summary = context.getString(R.string.iptv_settings_how_far_the_guide_reaches),
                        icon = Icons.Default.Schedule,
                        open = "listings" in open,
                        onToggle = { toggle("listings") }
                    ) {
                        ChoiceRow(context.getString(R.string.iptv_settings_days_ahead), "live/epg_future_days") {
                            SettingsActionRow(
                                context.getString(R.string.iptv_settings_days_ahead), context.getString(R.string.iptv_settings_how_far_into_the_future_the_guide_keeps),
                                if (s.epgFutureDays == 1) context.getString(R.string.iptv_settings_1_day) else context.getString(R.string.iptv_settings_1_s_days, s.epgFutureDays), onClick = { dialog = LiveDialog.FutureDays }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_past_shows_kept), "live/epg_past_hours") {
                            SettingsActionRow(
                                context.getString(R.string.iptv_settings_past_shows_kept), context.getString(R.string.iptv_settings_how_far_back_the_guide_keeps_shows_for),
                                hoursLabel(context, s.epgPastHours), onClick = { dialog = LiveDialog.PastHours }
                            )
                        }
                        SettingsNote(context.getString(R.string.iptv_settings_guide_time_shift_is_set_for_each_guide))
                        val clearContext = androidx.compose.ui.platform.LocalContext.current
                        SettingsActionRow(
                            context.getString(R.string.iptv_settings_clear_posters_and_show_info),
                            context.getString(R.string.iptv_settings_forgets_the_posters_and_show_info_found_for),
                            onClick = {
                                confirm(
                                    context.getString(R.string.iptv_settings_clear_posters_and_show_info_2),
                                    context.getString(R.string.iptv_settings_live_tv_forgets_every_poster_and_show_description),
                                    context.getString(R.string.action_clear)
                                ) {
                                    viewModel.clearPosterData()
                                    android.widget.Toast.makeText(clearContext, context.getString(R.string.iptv_settings_posters_and_show_info_cleared), android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
            if (s.showInSidebar && show(LiveTvPage.INTEGRATION)) item(key = "page_integration") { ChoicePageLine(LIVE_PAGE_KEYS.getValue(LiveTvPage.INTEGRATION)) }


                // ------------------------------------------------------------ Home Screen & Nuvio
                if (showSection(LiveTvPage.INTEGRATION, "nuvio")) item(key = "nuvio") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_home_screen_nuvio),
                        summary = context.getString(R.string.iptv_settings_the_live_tv_row_inside_nuvio_s_home),
                        icon = Icons.Default.Home,
                        open = "nuvio" in open,
                        onToggle = { toggle("nuvio") },
                        focusFirst = firstFocus(LiveTvPage.INTEGRATION)
                    ) {
                        // ---- Live TV row on the home screen
                        // On or off for the Nuvio profile in use (each profile has its own choice).
                        val homeProfileContext = androidx.compose.ui.platform.LocalContext.current
                        val homeProfileId by remember {
                            dagger.hilt.android.EntryPointAccessors.fromApplication(
                                homeProfileContext.applicationContext, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java
                            ).profileManager()
                        }.activeProfileId.collectAsStateWithLifecycle()
                        val homeRowOn = homeProfileId !in s.homeRowHiddenProfiles
                        // Options with several choices open a list to pick from (they used to change
                        // to the next choice on every press, like a switch).
                        var picking by remember { mutableStateOf<String?>(null) }
                        val shapeChoices = listOf(
                            "WIDE" to context.getString(R.string.iptv_settings_wide),
                            "TALL" to context.getString(R.string.iptv_settings_tall),
                            "SQUARE" to context.getString(R.string.iptv_settings_square)
                        )
                        val orderChoices = listOf(
                            "yours" to context.getString(R.string.iptv_settings_your_order),
                            "number" to context.getString(R.string.iptv_settings_channel_number),
                            "ending" to context.getString(R.string.iptv_settings_ending_soonest)
                        )
                        when (picking) {
                            "launcher_shape" -> SettingsSingleChoiceDialog(
                                title = context.getString(R.string.iptv_settings_card_shape),
                                options = shapeChoices.map { (v, t) -> SettingsPickerOption(v, t) },
                                selectedValue = s.launcherCardShape.ifBlank { "WIDE" },
                                onOptionSelected = { v ->
                                    picking = null
                                    update { st -> st.copy(launcherCardShape = v) }
                                    com.nuvio.tv.livetv.home.LiveTvLauncherRows.refresh(homeProfileContext, afterMs = 1_500)
                                },
                                onDismiss = { picking = null }
                            )
                            "row_order" -> SettingsSingleChoiceDialog(
                                title = context.getString(R.string.iptv_settings_row_order),
                                options = orderChoices.map { (v, t) -> SettingsPickerOption(v, t) },
                                selectedValue = s.homeRowSort.ifBlank { "yours" },
                                onOptionSelected = { v -> picking = null; update { st -> st.copy(homeRowSort = v) } },
                                onDismiss = { picking = null }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_rows_on_your_tv_s_home_screen))
                        ChoiceRow(context.getString(R.string.iptv_settings_card_shape), "live/launcher_card_shape") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_card_shape),
                                subtitle = context.getString(R.string.iptv_settings_match_your_launcher_s_row_wide_for_google),
                                value = when (s.launcherCardShape) { "TALL" -> context.getString(R.string.iptv_settings_tall); "SQUARE" -> context.getString(R.string.iptv_settings_square); else -> context.getString(R.string.iptv_settings_wide) },
                                onClick = { picking = "launcher_shape" }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_row_inside_nuvio_s_home_page))
                        ChoiceRow(context.getString(R.string.iptv_settings_live_tv_row_on_the_home_screen), "live/home_row_hidden_profiles") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_live_tv_row_on_the_home_screen),
                                context.getString(R.string.iptv_settings_for_this_profile_tucked_above_your_top_row),
                                homeRowOn,
                                {
                                    update { st ->
                                        st.copy(
                                            homeRowHiddenProfiles = if (homeProfileId in st.homeRowHiddenProfiles) st.homeRowHiddenProfiles - homeProfileId
                                            else st.homeRowHiddenProfiles + homeProfileId
                                        )
                                    }
                                }
                            )
                        }
                        if (homeRowOn) {
                            ChoiceRow(context.getString(R.string.iptv_settings_channels_in_the_row), "live/home_row_source") {
                                SettingsActionRow(
                                    title = context.getString(R.string.iptv_settings_channels_in_the_row),
                                    subtitle = context.getString(R.string.iptv_settings_which_channels_appear_favorites_recently_watched_or_one),
                                    value = when (s.homeRowSource) {
                                        "favorites", "" -> context.getString(R.string.iptv_settings_favorites)
                                        "recent" -> context.getString(R.string.iptv_settings_recently_watched)
                                        else -> user.customGroups.firstOrNull { it.id == s.homeRowSource }?.name ?: context.getString(R.string.iptv_settings_favorites)
                                    },
                                    onClick = { dialog = LiveDialog.HomeRowSource }
                                )
                            }
                            ChoiceRow(context.getString(R.string.iptv_settings_row_title), "live/home_row_title") {
                                SettingsActionRow(
                                    title = context.getString(R.string.iptv_settings_row_title),
                                    subtitle = context.getString(R.string.iptv_settings_the_name_shown_above_the_row),
                                    value = s.homeRowTitle.ifBlank { context.getString(R.string.iptv_settings_live_tv) },
                                    onClick = { dialog = LiveDialog.HomeRowTitle }
                                )
                            }
                            ChoiceRow(context.getString(R.string.iptv_settings_row_order), "live/home_row_sort") {
                                SettingsActionRow(
                                    title = context.getString(R.string.iptv_settings_row_order),
                                    subtitle = context.getString(R.string.iptv_settings_your_order_channel_number_or_the_shows_ending),
                                    value = when (s.homeRowSort) { "number" -> context.getString(R.string.iptv_settings_channel_number); "ending" -> context.getString(R.string.iptv_settings_ending_soonest); else -> context.getString(R.string.iptv_settings_your_order) },
                                    onClick = { picking = "row_order" }
                                )
                            }
                            ChoiceRow(context.getString(R.string.iptv_settings_hide_channels_with_no_listings), "live/home_row_hide_placeholders") {
                                SettingsToggleRow(
                                    context.getString(R.string.iptv_settings_hide_channels_with_no_listings),
                                    context.getString(R.string.iptv_settings_leaves_out_channels_showing_only_programming_or_no),
                                    s.homeRowHidePlaceholders,
                                    { update { it.copy(homeRowHidePlaceholders = !it.homeRowHidePlaceholders) } }
                                )
                            }
                            ChoiceRow(context.getString(R.string.iptv_settings_ok_opens_the_guide), "live/home_row_opens_guide") {
                                SettingsToggleRow(
                                    context.getString(R.string.iptv_settings_ok_opens_the_guide),
                                    context.getString(R.string.iptv_settings_off_ok_plays_the_channel_full_screen_on),
                                    s.homeRowOpensGuide,
                                    { update { it.copy(homeRowOpensGuide = !it.homeRowOpensGuide) } }
                                )
                            }
                            ChoiceRow(context.getString(R.string.iptv_settings_show_what_s_next), "live/home_row_show_next") {
                                SettingsToggleRow(
                                    context.getString(R.string.iptv_settings_show_what_s_next),
                                    context.getString(R.string.iptv_settings_a_next_9_00_the_news_line_on),
                                    s.homeRowShowNext,
                                    { update { it.copy(homeRowShowNext = !it.homeRowShowNext) } }
                                )
                            }
                            ChoiceRow(context.getString(R.string.iptv_settings_compact_cards), "live/home_row_compact") {
                                SettingsToggleRow(
                                    context.getString(R.string.iptv_settings_compact_cards),
                                    context.getString(R.string.iptv_settings_just_the_logo_and_the_show_name),
                                    s.homeRowCompact,
                                    { update { it.copy(homeRowCompact = !it.homeRowCompact) } }
                                )
                            }
                        }
                    }
                }

                // ------------------------------------------------------------ Search & Streams
                if (showSection(LiveTvPage.INTEGRATION, "search_streams")) item(key = "search_streams") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_search_results_order),
                        summary = "",
                        icon = Icons.Default.Search,
                        open = "search_streams" in open,
                        onToggle = { toggle("search_streams") }
                    ) {
                        ChoiceRow(context.getString(R.string.iptv_settings_search_results_order), "live/search_order") {
                            Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
                                SearchOrderList(
                                    order = com.nuvio.tv.livetv.ui.parseSearchOrder(s.searchOrder),
                                    onChange = { newOrder -> update { it.copy(searchOrder = newOrder.joinToString(",")) } }
                                )
                            }
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_preview_channels_behind_search), "live/search_preview") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_preview_channels_behind_search),
                                context.getString(R.string.iptv_settings_ok_on_a_channel_plays_it_behind_the),
                                s.searchPreview,
                                { update { it.copy(searchPreview = !it.searchPreview) } }
                            )
                        }
                    }
                }

                if (showSection(LiveTvPage.PLAYBACK, "opens")) item(key = "opens") {
                    LiveSection(
                        title = context.getString(R.string.extras_when_live_opens),
                        summary = "",
                        icon = Icons.Default.PlayCircleFilled,
                        open = "opens" in open,
                        onToggle = { toggle("opens") }
                    ) {
                        ChoiceRow(context.getString(R.string.choice_name_start_group), "live/open_group") {
                            SettingsActionRow(
                                title = context.getString(R.string.choice_name_start_group),
                                subtitle = context.getString(R.string.iptv_settings_open_live_tv_on_summary),
                                value = openGroupLabel(context, s.openGroup),
                                onClick = { dialog = LiveDialog.OpenGroupChoice }
                            )
                        }
                        // Which tab (Guide or Channels) Live TV opens on.
                        ChoiceRow(context.getString(R.string.choice_name_start_page), "live/open_live_tv_tab") {
                            SettingsActionRow(
                                title = context.getString(R.string.choice_name_start_page),
                                subtitle = context.getString(R.string.mui_set_open_tab_summary),
                                value = context.getString(when (s.openLiveTvTab) { "channels" -> R.string.mui_channels; "last" -> R.string.mui_set_open_tab_last; else -> R.string.mui_guide }),
                                onClick = { update { it.copy(openLiveTvTab = com.nuvio.tv.livetv.modern.modernNext(it.openLiveTvTab, listOf("guide", "channels", "last"))) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_play_last_channel_in_the_preview), "live/resume_in_preview") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_play_last_channel_in_the_preview),
                                context.getString(R.string.iptv_settings_opening_live_tv_starts_the_channel_you_watched),
                                s.resumeLastInPreview,
                                { update { it.copy(resumeLastInPreview = !it.resumeLastInPreview) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_start_in_full_screen), "live/auto_play_last") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_start_in_full_screen),
                                context.getString(R.string.iptv_settings_the_first_time_you_open_live_tv_after),
                                s.autoPlayLastChannel,
                                { update { it.copy(autoPlayLastChannel = !it.autoPlayLastChannel) } }
                            )
                        }
                    }
                }

                if (showSection(LiveTvPage.PLAYBACK, "home_preview")) item(key = "home_preview") {
                    LiveSection(
                        title = context.getString(R.string.home_live_heading),
                        summary = "",
                        icon = Icons.Default.PlayCircleFilled,
                        open = "home_preview" in open,
                        onToggle = { toggle("home_preview") }
                    ) {
                        ChoiceRow(context.getString(R.string.home_live_keep), "live/keep_live_on_home") {
                            SettingsToggleRow(
                                context.getString(R.string.home_live_keep),
                                context.getString(R.string.home_live_keep_hint),
                                s.keepLiveOnHome,
                                { update { it.copy(keepLiveOnHome = !it.keepLiveOnHome) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.home_live_rows), "live/preview_home_channels") {
                            SettingsToggleRow(
                                context.getString(R.string.home_live_rows),
                                context.getString(R.string.home_live_rows_hint),
                                s.previewHomeChannels,
                                { update { it.copy(previewHomeChannels = !it.previewHomeChannels) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.home_live_mute), "live/mute_home_preview") {
                            SettingsToggleRow(
                                context.getString(R.string.home_live_mute),
                                context.getString(R.string.home_live_mute_hint),
                                s.muteHomePreview,
                                { update { it.copy(muteHomePreview = !it.muteHomePreview) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.home_live_timeout), "live/home_preview_minutes") {
                            SettingsActionRow(
                                title = context.getString(R.string.home_live_timeout),
                                subtitle = context.getString(R.string.home_live_timeout_hint),
                                value = if (s.homePreviewMinutes > 0) context.getString(R.string.iptv_gear_sleep_minutes, s.homePreviewMinutes)
                                    else context.getString(R.string.home_live_never),
                                onClick = { update { it.copy(homePreviewMinutes = when (it.homePreviewMinutes) {
                                    0 -> 5
                                    5 -> 15
                                    15 -> 30
                                    30 -> 60
                                    else -> 0
                                }) } }
                            )
                        }
                    }
                }

                if (showSection(LiveTvPage.PLAYBACK, "clock")) item(key = "clock") {
                    LiveSection(
                        title = context.getString(R.string.extras_clock),
                        summary = "",
                        icon = Icons.Default.PlayCircleFilled,
                        open = "clock" in open,
                        onToggle = { toggle("clock") }
                    ) {
                        ChoiceRow(context.getString(R.string.iptv_settings_show_clock), "live/clock_mode") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_show_clock),
                                subtitle = context.getString(R.string.iptv_settings_a_clock_in_the_corner_while_you_watch),
                                value = clockModes(context).firstOrNull { it.first == s.clockMode }?.second ?: context.getString(R.string.iptv_settings_with_player_controls),
                                onClick = { dialog = LiveDialog.ClockMode }
                            )
                        }
                        if (s.clockMode == "always") {
                            ChoiceRow(context.getString(R.string.iptv_settings_clock_position), "live/clock_position") {
                                SettingsActionRow(
                                    title = context.getString(R.string.iptv_settings_clock_position),
                                    subtitle = context.getString(R.string.iptv_settings_which_corner_of_the_screen),
                                    value = clockPositions(context).firstOrNull { it.first == s.clockPosition }?.second ?: context.getString(R.string.iptv_settings_top_right),
                                    onClick = { dialog = LiveDialog.ClockPosition }
                                )
                            }
                            ChoiceRow(context.getString(R.string.iptv_settings_clock_size), "live/clock_size") {
                                SettingsActionRow(
                                    title = context.getString(R.string.iptv_settings_clock_size),
                                    subtitle = context.getString(R.string.iptv_settings_how_big_the_time_is),
                                    value = clockSizes(context).firstOrNull { it.first == s.clockSize }?.second ?: context.getString(R.string.iptv_settings_medium),
                                    onClick = { dialog = LiveDialog.ClockSize }
                                )
                            }
                            ChoiceRow(context.getString(R.string.iptv_settings_clock_opacity), "live/clock_opacity") {
                                SettingsActionRow(
                                    title = context.getString(R.string.iptv_settings_clock_opacity),
                                    subtitle = context.getString(R.string.iptv_settings_lower_is_more_see_through_so_it_doesn),
                                    value = "${s.clockOpacity}%",
                                    onClick = { dialog = LiveDialog.ClockOpacity }
                                )
                            }
                            ChoiceRow(context.getString(R.string.iptv_settings_clock_background), "live/clock_background") {
                                SettingsToggleRow(
                                    context.getString(R.string.iptv_settings_clock_background),
                                    context.getString(R.string.iptv_settings_a_soft_dark_box_behind_the_time_so),
                                    s.clockBackground,
                                    { update { it.copy(clockBackground = !it.clockBackground) } }
                                )
                            }
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_24_hour_clock), "live/clock_24h") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_24_hour_clock),
                                context.getString(R.string.iptv_settings_times_like_20_30_instead_of_8_30),
                                s.use24HourClock,
                                { update { it.copy(use24HourClock = !it.use24HourClock) } }
                            )
                        }
                    }
                }

                if (showSection(LiveTvPage.ON_DEMAND, "on_demand_more")) item(key = "on_demand_more") {
                    var pickingStreamsPosition by remember { mutableStateOf(false) }
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_on_demand),
                        summary = "",
                        icon = Icons.Default.Movie,
                        open = "on_demand_more" in open,
                        onToggle = { toggle("on_demand_more") }
                    ) {
                        ChoiceRow(context.getString(R.string.iptv_settings_clean_vod_group_names), "live/clean_vod_group_names") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_clean_vod_group_names),
                                context.getString(R.string.iptv_settings_clean_vod_group_names_description),
                                s.cleanVodGroupNames,
                                { update { it.copy(cleanVodGroupNames = !it.cleanVodGroupNames) } }
                            )
                        }
                        SubHeading(context.getString(R.string.iptv_settings_streams_list))
                        ChoiceRow(context.getString(R.string.iptv_settings_on_demand_in_streams), "live/on_demand_in_streams") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_on_demand_in_streams),
                                context.getString(R.string.iptv_settings_your_provider_s_copy_offered_with_your_addon),
                                s.onDemandInStreams,
                                { update { it.copy(onDemandInStreams = !it.onDemandInStreams) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_on_demand_tab_position), "live/on_demand_streams_position") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_on_demand_tab_position),
                                subtitle = context.getString(R.string.iptv_settings_where_its_tab_goes_in_the_stream_list),
                                value = streamsPositionLabel(context, s.onDemandStreamsPosition),
                                onClick = { pickingStreamsPosition = true }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_let_auto_play_pick_on_demand), "live/on_demand_auto_play") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_let_auto_play_pick_on_demand),
                                context.getString(R.string.iptv_settings_only_when_its_tab_is_first_and_auto),
                                s.onDemandAutoPlay,
                                { update { it.copy(onDemandAutoPlay = !it.onDemandAutoPlay) } }
                            )
                        }
                        if (pickingStreamsPosition) SettingsSingleChoiceDialog(
                            title = context.getString(R.string.iptv_settings_on_demand_tab_position_2),
                            options = listOf("FIRST", "AFTER_FIRST", "LAST").map { SettingsPickerOption(it, streamsPositionLabel(context, it)) },
                            selectedValue = s.onDemandStreamsPosition,
                            onOptionSelected = { v -> update { it.copy(onDemandStreamsPosition = v) }; pickingStreamsPosition = false },
                            onDismiss = { pickingStreamsPosition = false }
                        )
                    }
                }

                // ------------------------------------------------------------ Parental Controls
                if (showSection(LiveTvPage.MAIN, "parental")) item(key = "parental") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_parental_controls),
                        summary = if (hasPin) context.getString(R.string.iptv_settings_on_1_s_locked, user.lockedGroups.size) else context.getString(R.string.playback_afr_off),
                        icon = Icons.Default.Lock,
                        open = "parental" in open,
                        onToggle = { toggle("parental") }
                    ) {
                        Text(
                            text = context.getString(R.string.iptv_settings_locked_groups_and_categories_need_the_pin_to),
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextSecondary,
                            modifier = Modifier.padding(horizontal = NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.sm)
                        )
                        // Turning the controls off removes the row you were on: go back to the PIN row.
                        val pinRow = remember { FocusRequester() }
                        var hadPin by remember { mutableStateOf(hasPin) }
                        LaunchedEffect(hasPin) {
                            if (hadPin && !hasPin) {
                                delay(150)
                                runCatching { pinRow.requestFocus() }
                            }
                            hadPin = hasPin
                        }
                        SettingsActionRow(
                            if (hasPin) context.getString(R.string.iptv_settings_change_pin) else context.getString(R.string.iptv_settings_set_a_pin),
                            if (hasPin) context.getString(R.string.iptv_settings_parental_controls_are_on) else context.getString(R.string.iptv_settings_turns_parental_controls_on),
                            onClick = { pinWrong = false; dialog = if (hasPin) LiveDialog.PinCheck else LiveDialog.PinNew },
                            // Searching "Parental lock" lands here.
                            modifier = Modifier.focusRequester(pinRow).settingsSearchTarget(context.getString(R.string.extras_parental), true)
                        )
                        if (hasPin) {
                            ChoiceRow(context.getString(R.string.iptv_settings_lock_adult_content_automatically), "live/lock_adult_content") {
                                SettingsToggleRow(
                                    context.getString(R.string.iptv_settings_lock_adult_content_automatically),
                                    context.getString(R.string.iptv_settings_locks_groups_and_categories_with_names_like_adult),
                                    s.lockAdultContent,
                                    {
                                        if (!s.lockAdultContent) update { it.copy(lockAdultContent = true) }
                                        else { pinWrong = false; dialog = LiveDialog.AdultLockOff }
                                    }
                                )
                            }
                            // Turning it on is free; turning it off needs the PIN (unless already entered).
                            ChoiceRow(context.getString(R.string.iptv_settings_lock_playlist_logins), "live/lock_logins") {
                                SettingsToggleRow(
                                    context.getString(R.string.iptv_settings_lock_playlist_logins),
                                    context.getString(R.string.iptv_settings_lock_playlist_logins_description),
                                    s.lockLogins,
                                    {
                                        if (!s.lockLogins) update { it.copy(lockLogins = true) }
                                        else withLogins { update { it.copy(lockLogins = false) } }
                                    }
                                )
                            }
                            SettingsActionRow(
                                context.getString(R.string.iptv_settings_turn_off_parental_controls), context.getString(R.string.iptv_settings_removes_the_pin_your_locked_groups_are_remembered),
                                context.getString(R.string.iptv_settings_1_s_locked, user.lockedGroups.size),
                                onClick = { pinWrong = false; dialog = LiveDialog.PinRemove }
                            )
                        }
                    }
                }

                // ------------------------------------------------------------ Reminders
                if (showSection(LiveTvPage.GUIDE, "reminders")) item(key = "reminders") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_reminders),
                        summary = if (user.reminders.isEmpty()) context.getString(R.string.iptv_settings_none_set) else context.getString(R.string.iptv_settings_1_s_upcoming, user.reminders.size),
                        icon = Icons.Default.Notifications,
                        open = "reminders" in open,
                        onToggle = { toggle("reminders") }
                    ) {
                        SettingsActionRow(
                            context.getString(R.string.iptv_settings_upcoming_reminders),
                            context.getString(R.string.iptv_settings_set_from_a_show_s_info_in_the),
                            "${user.reminders.size}",
                            onClick = { dialog = LiveDialog.Reminders }
                        )
                    }
                }
            if (s.showInSidebar && show(LiveTvPage.RECORDINGS)) item(key = "page_recordings") { ChoicePageLine(LIVE_PAGE_KEYS.getValue(LiveTvPage.RECORDINGS)) }


                // ------------------------------------------------------------ Recordings
                if (showSection(LiveTvPage.RECORDINGS, "recordings")) item(key = "recordings") {
                    val recContext = androidx.compose.ui.platform.LocalContext.current
                    // Drives come and go: read again whenever the section is opened (or the network folder changes).
                    var networkVersion by remember { mutableStateOf(0) }
                    val drives = remember("recordings" in open, networkVersion) { com.nuvio.tv.livetv.record.RecordingStorage.choices(recContext) }
                    val driveProblems = remember("recordings" in open, networkVersion) { com.nuvio.tv.livetv.record.RecordingStorage.problems(recContext) }
                    val chosen = drives.firstOrNull { it.id == s.recordingStorage }
                    fun driveLabel(c: com.nuvio.tv.livetv.record.RecordingStorage.Choice) =
                        // A network folder that hasn't said how big it is: no "0 MB free".
                        if (c.isNetwork && c.totalBytes <= 0) c.label
                        else c.label + " · " + com.nuvio.tv.livetv.record.RecordingStorage.sizeLabel(c.freeBytes, context.settingsLocale) + context.getString(R.string.iptv_settings_free)
                    var pickingDrive by remember { mutableStateOf(false) }
                    var pickingOptimization by remember { mutableStateOf(false) }
                    var pickingFolder by remember { mutableStateOf(false) }
                    // The drive open in "where on this drive" (its key), and the drive a folder is being picked on.
                    var openPlace by remember { mutableStateOf<String?>(null) }
                    var folderDrive by remember { mutableStateOf<String?>(null) }
                    // The network folder's own menu (use / change / remove), from Save Recordings To.
                    var openNetworkPlace by remember { mutableStateOf(false) }
                    val places = remember(drives, s.recordingStorage) { com.nuvio.tv.livetv.record.RecordingStorage.places(recContext, s.recordingStorage, drives) }
                    fun useStorage(placeKey: String, id: String) {
                        com.nuvio.tv.livetv.record.DriveFolders.setLastUsed(recContext, placeKey, id)
                        update { it.copy(recordingStorage = id) }
                    }
                    // Waiting for "All files access" to be turned on in Android's settings: the folder
                    // picker opens by itself once it is (checked every second for a few minutes).
                    var waitingAccess by remember { mutableStateOf(false) }
                    LaunchedEffect(waitingAccess) {
                        var tries = 0
                        while (waitingAccess && tries++ < 300) {
                            delay(1_000)
                            if (com.nuvio.tv.livetv.record.DriveFolders.hasAccess(recContext)) { waitingAccess = false; pickingFolder = true }
                        }
                        waitingAccess = false
                    }
                    fun chooseFolder(driveKey: String? = null) {
                        folderDrive = driveKey
                        val folders = com.nuvio.tv.livetv.record.DriveFolders
                        when {
                            !folders.supported() -> confirm(
                                context.getString(R.string.iptv_drive_folder_title),
                                context.getString(R.string.iptv_drive_folder_unsupported),
                                context.getString(android.R.string.ok)
                            ) { }
                            folders.hasAccess(recContext) -> pickingFolder = true
                            else -> confirm(
                                context.getString(R.string.iptv_drive_folder_access_title),
                                context.getString(
                                    if (android.os.Build.VERSION.SDK_INT >= 30) R.string.iptv_drive_folder_access_message
                                    else R.string.iptv_drive_folder_access_message_legacy
                                ),
                                context.getString(R.string.iptv_drive_folder_access_open)
                            ) {
                                if (folders.openAccessSettings(recContext)) waitingAccess = true
                                else com.nuvio.tv.livetv.record.LiveTvNotice.show(
                                    context.getString(
                                        if (android.os.Build.VERSION.SDK_INT >= 30) R.string.iptv_drive_folder_access_missing
                                        else R.string.iptv_drive_folder_access_missing_legacy
                                    )
                                )
                            }
                        }
                    }
                    var editingNetwork by remember { mutableStateOf(false) }
                    var pickingNetworkLocation by remember { mutableStateOf(false) }
                    var switchingNetworkLocation by remember { mutableStateOf(false) }
                    val networkConfig = remember(networkVersion) { com.nuvio.tv.livetv.record.NetworkFolderStore.config(recContext) }
                    val homeLabel = context.getString(R.string.iptv_network_location_home)
                    val awayLabel = context.getString(R.string.iptv_network_location_away)
                    var pickingNetworkSpace by remember { mutableStateOf(false) }
                    var pickingKeepDays by remember { mutableStateOf(false) }
                    fun keepDaysLabel(days: Int) =
                        if (days <= 0) context.getString(R.string.iptv_settings_never)
                        else context.getString(R.string.iptv_settings_recording_keep_days_n, days)
                    var networkSpaceMb by remember { mutableStateOf(com.nuvio.tv.livetv.record.NetworkFolderStore.bufferMb(recContext)) }
                    fun networkSpaceLabel(mb: Int) = com.nuvio.tv.livetv.record.RecordingStorage.sizeLabel(mb.toLong() * 1024 * 1024, context.settingsLocale)
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_recordings),
                        summary = context.getString(R.string.iptv_settings_saved_to) + (chosen?.label ?: if (s.recordingStorage.isEmpty()) context.getString(R.string.iptv_settings_this_device) else context.getString(R.string.iptv_settings_a_drive_that_isn_t_plugged_in)),
                        icon = Icons.Default.FiberManualRecord,
                        open = "recordings" in open,
                        onToggle = { toggle("recordings") },
                        focusFirst = firstFocus(LiveTvPage.RECORDINGS)
                    ) {
                        ChoiceRow(context.getString(R.string.iptv_settings_save_recordings_to), "live/recording_storage") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_save_recordings_to),
                                subtitle = if (chosen == null && s.recordingStorage.isNotEmpty())
                                    context.getString(R.string.iptv_settings_the_chosen_drive_isn_t_plugged_in_recordings)
                                else context.getString(R.string.iptv_settings_where_new_recordings_go_to_move_ones_already),
                                value = chosen?.label ?: context.getString(R.string.iptv_settings_this_device),
                                onClick = { pickingDrive = true }
                            )
                        }
                        // Saving to the network folder: which folder, and how much may wait on this device.
                        if (chosen?.isNetwork == true || networkConfig != null) {
                            ChoiceRow(context.getString(R.string.iptv_settings_network_folder), "live/network_folder") {
                                SettingsActionRow(
                                    title = context.getString(R.string.iptv_settings_network_folder),
                                    subtitle = context.getString(R.string.iptv_settings_network_folder_row_subtitle),
                                    value = networkConfig?.activeLabel.orEmpty(),
                                    enabled = !switchingNetworkLocation,
                                    onClick = { withLogins { editingNetwork = true } }
                                )
                            }
                            if (networkConfig != null && networkConfig.awayHost.isNotBlank()) {
                                SettingsActionRow(
                                    title = context.getString(R.string.iptv_network_location),
                                    subtitle = context.getString(R.string.iptv_network_location_description),
                                    value = if (networkConfig.awaySelected) awayLabel else homeLabel,
                                    trailingIcon = Icons.Default.ExpandMore,
                                    onClick = { if (!switchingNetworkLocation) withLogins { pickingNetworkLocation = true } }
                                )
                            }
                        }
                        if (chosen?.isNetwork == true) {
                            ChoiceRow(context.getString(R.string.iptv_settings_network_space), "shared:livetv_network_folder_info/buffer_mb") {
                                SettingsActionRow(
                                    title = context.getString(R.string.iptv_settings_network_space),
                                    subtitle = context.getString(R.string.iptv_settings_network_space_subtitle),
                                    value = networkSpaceLabel(networkSpaceMb),
                                    onClick = { pickingNetworkSpace = true }
                                )
                            }
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_skip_commercials), "live/show_commercial_skip") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_settings_skip_commercials),
                                context.getString(R.string.iptv_settings_skip_commercials_summary),
                                s.showCommercialSkip,
                                { update { it.copy(showCommercialSkip = !it.showCommercialSkip) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_dvr_detect), "live/detect_recording_commercials") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_dvr_detect),
                                context.getString(R.string.iptv_dvr_detect_summary),
                                s.detectCommercials,
                                { update { it.copy(detectCommercials = !it.detectCommercials,
                                    showCommercialSkip = it.showCommercialSkip || !it.detectCommercials) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_dvr_auto_skip), "live/auto_skip_commercials") {
                            SettingsToggleRow(
                                context.getString(R.string.iptv_dvr_auto_skip),
                                context.getString(R.string.iptv_dvr_auto_skip_summary),
                                s.autoSkipCommercials,
                                { update { it.copy(autoSkipCommercials = !it.autoSkipCommercials,
                                    detectCommercials = it.detectCommercials || !it.autoSkipCommercials) } }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_start_recording_early), "live/record_pre_minutes") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_start_recording_early),
                                subtitle = context.getString(R.string.iptv_settings_starts_this_long_before_the_show_in_case),
                                value = padLabel(context, s.recordPreMinutes),
                                onClick = { dialog = LiveDialog.RecordPre }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_keep_recording_after), "live/record_post_minutes") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_keep_recording_after),
                                subtitle = context.getString(R.string.iptv_settings_keeps_going_this_long_after_the_show_in),
                                value = padLabel(context, s.recordPostMinutes),
                                onClick = { dialog = LiveDialog.RecordPost }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_settings_when_storage_runs_low), "live/recording_space_rule") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_when_storage_runs_low),
                                subtitle = if (s.recordingSpaceRule == "DELETE_OLDEST") context.getString(R.string.iptv_settings_the_oldest_recordings_on_that_drive_are_deleted)
                                else context.getString(R.string.iptv_settings_recording_stops_nothing_is_deleted),
                                value = if (s.recordingSpaceRule == "DELETE_OLDEST") context.getString(R.string.iptv_settings_delete_oldest) else context.getString(R.string.iptv_settings_stop_recording),
                                onClick = {
                                    if (s.recordingSpaceRule == "DELETE_OLDEST") update { it.copy(recordingSpaceRule = "STOP") }
                                    else confirm(
                                        context.getString(R.string.iptv_settings_delete_old_recordings),
                                        context.getString(R.string.iptv_settings_when_space_runs_low_the_oldest_recordings_on),
                                        context.getString(R.string.iptv_settings_turn_on)
                                    ) { update { it.copy(recordingSpaceRule = "DELETE_OLDEST") } }
                                }
                            )
                        }
                        ChoiceRow(context.getString(R.string.iptv_recording_optimization), "live/recording_optimization") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_recording_optimization),
                                subtitle = context.getString(R.string.iptv_recording_optimization_note),
                                value = if (s.recordingOptimization == "HEVC") "HEVC" else context.getString(R.string.iptv_recording_optimization_off),
                                onClick = { pickingOptimization = true }
                            )
                        }
                        if (pickingOptimization) SettingsSingleChoiceDialog(
                            title = context.getString(R.string.iptv_recording_optimization),
                            options = listOf(SettingsPickerOption("OFF", context.getString(R.string.iptv_recording_optimization_off)), SettingsPickerOption("HEVC", "HEVC")),
                            selectedValue = s.recordingOptimization,
                            onOptionSelected = { mode -> pickingOptimization = false; update { it.copy(recordingOptimization = mode) } },
                            onDismiss = { pickingOptimization = false },
                            subtitle = context.getString(R.string.iptv_recording_optimization_note)
                        )
                        ChoiceRow(context.getString(R.string.iptv_settings_delete_recordings_after), "live/recording_keep_days") {
                            SettingsActionRow(
                                title = context.getString(R.string.iptv_settings_delete_recordings_after),
                                subtitle = if (s.recordingKeepDays > 0) context.getString(R.string.iptv_settings_delete_recordings_after_on)
                                else context.getString(R.string.iptv_settings_delete_recordings_after_off),
                                value = keepDaysLabel(s.recordingKeepDays),
                                onClick = { pickingKeepDays = true }
                            )
                        }
                        if (pickingKeepDays) SettingsSingleChoiceDialog(
                            title = context.getString(R.string.iptv_settings_delete_recordings_after),
                            options = listOf(0, 3, 5, 7, 10, 14, 30).map { SettingsPickerOption(it, keepDaysLabel(it)) },
                            selectedValue = s.recordingKeepDays,
                            onOptionSelected = { days ->
                                pickingKeepDays = false
                                update { it.copy(recordingKeepDays = days) }
                            },
                            onDismiss = { pickingKeepDays = false },
                            subtitle = context.getString(R.string.iptv_settings_delete_recordings_after_note)
                        )
                        if (pickingDrive) SaveRecordingsToDialog(
                            places = places,
                            current = chosen?.id ?: s.recordingStorage,
                            problems = driveProblems,
                            locale = context.settingsLocale,
                            onPlace = { p ->
                                val c = p.choice
                                // The network folder opens use / change / remove; this device and a drive
                                // open "where on it" (so a folder on the box can still be picked). Before
                                // Android 11 folders can't be picked, so this device is used straight away.
                                val direct = p.isDevice && p.folders.isEmpty() && !com.nuvio.tv.livetv.record.DriveFolders.supported()
                                if (p.isNetwork) {
                                    pickingDrive = false
                                    openNetworkPlace = true
                                } else if (c != null && direct) {
                                    pickingDrive = false
                                    useStorage(p.key, c.id)
                                } else {
                                    pickingDrive = false
                                    openPlace = p.key
                                }
                            },
                            onSetUpNetwork = {
                                pickingDrive = false
                                withLogins { editingNetwork = true }
                            },
                            onProblem = { p ->
                                pickingDrive = false
                                confirm(context.getString(R.string.iptv_settings_1_s_can_t_be_used_2, p.label), p.reason, context.getString(android.R.string.ok)) { }
                            },
                            onNotListed = {
                                pickingDrive = false
                                confirm(
                                    context.getString(R.string.iptv_settings_drive_not_listed),
                                    context.getString(R.string.iptv_settings_missing_drive_help),
                                    context.getString(android.R.string.ok)
                                ) { }
                            },
                            onDismiss = { pickingDrive = false }
                        )
                        if (openNetworkPlace) {
                            val place = places.firstOrNull { it.isNetwork }
                            if (place == null) openNetworkPlace = false
                            else NetworkPlaceDialog(
                                place = place,
                                current = chosen?.id ?: s.recordingStorage,
                                onUse = {
                                    openNetworkPlace = false
                                    place.choice?.let { useStorage(place.key, it.id) }
                                },
                                onChange = {
                                    openNetworkPlace = false
                                    withLogins { editingNetwork = true }
                                },
                                onRemove = {
                                    openNetworkPlace = false
                                    withLogins {
                                        confirm(
                                            context.getString(R.string.iptv_place_network_remove),
                                            context.getString(R.string.iptv_place_network_remove_message, place.label),
                                            context.getString(R.string.iptv_place_network_remove)
                                        ) {
                                            if (com.nuvio.tv.livetv.record.NetworkFolderStore.save(recContext, null)) {
                                                networkVersion++
                                                if (s.recordingStorage == com.nuvio.tv.livetv.record.NetworkFolderStore.STORAGE_ID) update { it.copy(recordingStorage = "") }
                                            }
                                        }
                                    }
                                },
                                onDismiss = { openNetworkPlace = false; pickingDrive = true }
                            )
                        }
                        openPlace?.let { key ->
                            val place = places.firstOrNull { it.key == key }
                            if (place == null) openPlace = null
                            else DrivePlaceDialog(
                                place = place,
                                current = chosen?.id ?: s.recordingStorage,
                                locale = context.settingsLocale,
                                onUse = { c ->
                                    openPlace = null
                                    useStorage(place.key, c.id)
                                },
                                onChooseFolder = {
                                    openPlace = null
                                    chooseFolder(place.key)
                                },
                                onForget = { c ->
                                    openPlace = null
                                    val name = com.nuvio.tv.livetv.record.RecordingStorage.folderName(c) ?: context.getString(R.string.iptv_place_top_of_drive)
                                    confirm(
                                        context.getString(R.string.iptv_place_forget, name),
                                        context.getString(R.string.iptv_drive_folder_forget_message, place.label + " › " + name),
                                        context.getString(R.string.iptv_drive_folder_forget_button)
                                    ) {
                                        com.nuvio.tv.livetv.record.DriveFolders.parse(c.id)?.let { com.nuvio.tv.livetv.record.DriveFolders.remove(recContext, it) }
                                        networkVersion++
                                        if (s.recordingStorage == c.id) update { it.copy(recordingStorage = "") }
                                    }
                                },
                                onDismiss = { openPlace = null; pickingDrive = true }
                            )
                        }
                        if (pickingFolder) DriveFolderDialog(
                            locale = context.settingsLocale,
                            startDrive = folderDrive,
                            onDismiss = { pickingFolder = false },
                            onChosen = { id ->
                                pickingFolder = false
                                networkVersion++
                                useStorage(com.nuvio.tv.livetv.record.DriveFolders.parse(id)?.drive ?: folderDrive.orEmpty(), id)
                            }
                        )
                        if (editingNetwork) NetworkFolderDialog(
                            onDismiss = { editingNetwork = false },
                            onSaved = {
                                editingNetwork = false
                                networkVersion++
                                if (networkConfig == null) {
                                    update { it.copy(recordingStorage = com.nuvio.tv.livetv.record.NetworkFolderStore.STORAGE_ID) }
                                }
                            },
                            onRemoved = {
                                editingNetwork = false
                                networkVersion++
                                if (s.recordingStorage == com.nuvio.tv.livetv.record.NetworkFolderStore.STORAGE_ID) update { it.copy(recordingStorage = "") }
                            }
                        )
                        if (pickingNetworkLocation && networkConfig != null) SettingsSingleChoiceDialog(
                            title = context.getString(R.string.iptv_network_location),
                            options = listOf(
                                SettingsPickerOption(false, homeLabel, description = networkConfig.host),
                                SettingsPickerOption(true, awayLabel, description = networkConfig.awayHost),
                            ),
                            selectedValue = networkConfig.awaySelected,
                            onOptionSelected = { away ->
                                pickingNetworkLocation = false
                                switchingNetworkLocation = true
                                settleScope.launch {
                                    val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        com.nuvio.tv.livetv.record.NetworkFolderStore.selectLocation(recContext, away)
                                    }
                                    switchingNetworkLocation = false
                                    if (saved) networkVersion++
                                    else com.nuvio.tv.livetv.record.LiveTvNotice.show(context.getString(R.string.iptv_network_save_failed))
                                }
                            },
                            onDismiss = { pickingNetworkLocation = false }
                        )
                        if (pickingNetworkSpace) SettingsSingleChoiceDialog(
                            title = context.getString(R.string.iptv_settings_network_space),
                            options = com.nuvio.tv.livetv.record.NetworkFolderStore.BUFFER_CHOICES_MB.map { mb ->
                                SettingsPickerOption(
                                    mb,
                                    if (mb == com.nuvio.tv.livetv.record.NetworkFolderStore.BUFFER_CHOICES_MB.first())
                                        context.getString(R.string.iptv_settings_network_space_smallest, networkSpaceLabel(mb))
                                    else networkSpaceLabel(mb)
                                )
                            },
                            selectedValue = networkSpaceMb,
                            onOptionSelected = { mb ->
                                com.nuvio.tv.livetv.record.NetworkFolderStore.setBufferMb(recContext, mb)
                                networkSpaceMb = mb
                                pickingNetworkSpace = false
                            },
                            onDismiss = { pickingNetworkSpace = false }
                        )
                    }
                }

                // Downloads (where they save, quality): Settings › Downloads.

                // ------------------------------------------------------------ Connection
                if (showSection(LiveTvPage.MAIN, "connection")) item(key = "connection") {
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_connection),
                        summary = "",
                        icon = Icons.Default.Public,
                        open = "connection" in open,
                        onToggle = { toggle("connection") }
                    ) {
                        ChoiceRow(context.getString(R.string.iptv_settings_dns), "shared:livetv_dns/choice") {
                            SettingsActionRow(
                                context.getString(R.string.iptv_settings_dns),
                                context.getString(R.string.iptv_settings_dns_subtitle),
                                dnsLabel(context, dnsChoice), onClick = { dialog = LiveDialog.Dns }
                            )
                        }
                    }
                }

                // ------------------------------------------------------------ Help
                if (showSection(LiveTvPage.MAIN, "help")) item(key = "help") {
                    val crashContext = androidx.compose.ui.platform.LocalContext.current
                    LiveSection(
                        title = context.getString(R.string.iptv_settings_help),
                        summary = context.getString(R.string.iptv_settings_crash_report_start_up_report),
                        icon = Icons.AutoMirrored.Filled.Help,
                        open = "help" in open,
                        onToggle = { toggle("help") }
                    ) {
                        SettingsActionRow(
                            context.getString(R.string.iptv_settings_crash_report),
                            context.getString(R.string.iptv_settings_the_last_time_the_app_crashed_froze_or),
                            onClick = { com.nuvio.tv.livetv.crash.CrashCatcher.openLastReport(crashContext) }
                        )
                        SettingsActionRow(
                            context.getString(R.string.iptv_settings_start_up_report),
                            context.getString(R.string.iptv_settings_what_live_tv_did_while_loading_this_time),
                            onClick = { dialog = LiveDialog.LoadReport }
                        )
                        // Hidden developer tools: only shown after typing the secret word into the
                        // channel name cleanup (see NameEditor below).
                        if (developerToolsOn) {
                            SubHeading(context.getString(R.string.iptv_settings_developer_tools))
                            SettingsActionRow(
                                context.getString(R.string.iptv_settings_test_poster_lookup),
                                context.getString(R.string.iptv_settings_what_your_addons_return_for_a_title),
                                onClick = { dialog = LiveDialog.PosterTest }
                            )
                            SettingsActionRow(
                                context.getString(R.string.iptv_settings_remote_button_tester),
                                context.getString(R.string.iptv_settings_shows_every_button_the_remote_sends),
                                onClick = { dialog = LiveDialog.ButtonTester }
                            )
                        }
                    }
                }
            }
            } // LocalLiveFlat
            }
        } // key(page)
    }

    drive.signIn?.let { prompt ->
        DriveSignInDialog(prompt = prompt, onCancel = { viewModel.driveSync.cancelSignIn() })
    }

    // ---------------------------------------------------------------- dialogs
    val close = { dialog = null }
    when (val d = dialog) {
        null -> Unit
        LiveDialog.AddM3u -> AddPlaylistDialog(PlaylistKind.M3U, viewModel, close)
        LiveDialog.AddXtream -> AddPlaylistDialog(PlaylistKind.XTREAM, viewModel, close)
        LiveDialog.AddStalker -> AddPlaylistDialog(PlaylistKind.STALKER, viewModel, close)
        LiveDialog.AddFromPhone -> AddFromPhoneDialog(viewModel = viewModel, onDismiss = close)
        LiveDialog.AddFromAddon -> AddFromAddonDialog(viewModel = viewModel, playlists = playlists, onDismiss = close)
        LiveDialog.AddEpg -> SourceFormDialog(
            title = context.getString(R.string.iptv_settings_add_epg_source_2),
            fields = listOf(
                FormField(context.getString(R.string.iptv_settings_name), context.getString(R.string.iptv_settings_guide)),
                FormField(context.getString(R.string.iptv_settings_xmltv_url), "http://…/epg.xml.gz"),
                FormField(context.getString(R.string.iptv_settings_user_agent_optional), "")
            ),
            onDismiss = close,
            addressAt = 1,
            onSave = { v, _ -> viewModel.addEpg(v[0], v[1], v[2]); close() }
        )
        is LiveDialog.PlaylistActions -> ActionListDialog(
            title = d.source.name,
            // The account, as the provider last reported it: a line under the name (it can wrap),
            // not a button, since there's nothing to do with it.
            subtitle = accounts[d.source.id]?.let { a ->
                val parts = listOfNotNull(
                    a.status.takeIf { it.isNotBlank() },
                    expiryLabel(context, a)?.let { context.getString(R.string.iptv_settings_expires_1_s_2, it) } ?: context.getString(R.string.iptv_settings_no_expiry_date),
                    a.maxConnections.takeIf { it > 0 }?.let { context.getString(R.string.iptv_settings_1_s_of_2_s_connections_in_use, a.activeConnections, it) }
                )
                context.getString(R.string.iptv_settings_account_details, parts.joinToString(" · "))
            },
            actions = listOfNotNull(
                context.getString(R.string.iptv_settings_edit) to { withLogins { dialog = LiveDialog.EditPlaylist(d.source) } },
                if (d.source.isXtream) context.getString(
                    if (d.source.lineupM3uUrl.isNullOrBlank()) R.string.iptv_settings_xtream_lineup_provider else R.string.iptv_settings_xtream_lineup_m3u
                ) to { withLogins { dialog = LiveDialog.XtreamLineup(d.source) } } else null,
                context.getString(R.string.iptv_settings_update_now) to { viewModel.updatePlaylistNow(playlists.latest(d.source)); close() },
                if (d.source.liveEnabled) context.getString(
                    R.string.iptv_settings_sports_only_value,
                    context.getString(if (d.source.sportsOnly) R.string.iptv_settings_on else R.string.iptv_settings_off)
                ) to {
                    viewModel.setSportsOnly(d.source.id, !d.source.sportsOnly)
                    close()
                } else null,
                (if (d.source.enabled) context.getString(R.string.iptv_settings_disable) else context.getString(R.string.iptv_settings_enable)) to { viewModel.setPlaylistEnabled(d.source.id, !d.source.enabled); close() },
                context.getString(R.string.iptv_settings_delete_playlist) to { dialog = LiveDialog.ConfirmDeletePlaylist(d.source) },
                // Add-on lists: their channels get listings by channel name; off when the matches are wrong.
                if (d.source.isAddon) context.getString(if (d.source.guideNameMatch) R.string.iptv_addon_guide_matching_on else R.string.iptv_addon_guide_matching_off) to {
                    viewModel.setGuideNameMatch(d.source.id, !d.source.guideNameMatch)
                    close()
                } else null,
                // Whose channel logos to show: the playlist's own or the guide's (each falls back
                // to the other when it has none).
                (if (d.source.logoSource == "epg") context.getString(R.string.iptv_settings_logos_prefer_logos_from_epg) else context.getString(R.string.iptv_settings_logos_prefer_logos_from_playlist)) to {
                    viewModel.setPlaylistLogoSource(d.source.id, if (d.source.logoSource == "epg") "playlist" else "epg")
                    close()
                },
                // Which stream format to ask for. Xtream: Auto follows what the account allows.
                // M3U links: Auto keeps the playlist's own links; TS / HLS switch links that can
                // be switched (Xtream-style links, Dispatcharr).
                if (!d.source.isStalker && !d.source.isAddon) (context.getString(R.string.iptv_settings_stream_format) + when (d.source.streamFormat) {
                    "ts" -> "TS"; "m3u8" -> "HLS (m3u8)"; else -> if (d.source.isXtream) context.getString(R.string.iptv_settings_auto) else context.getString(R.string.iptv_settings_as_in_playlist)
                }) to {
                    val next = when (d.source.streamFormat) { "auto" -> "ts"; "ts" -> "m3u8"; else -> "auto" }
                    viewModel.savePlaylist(playlists.latest(d.source).copy(streamFormat = next))
                    close()
                } else null,
                // Which clock replay links are written in. Automatic: the one the provider's
                // server reports (or that the app worked out); pick one when that's wrong.
                if (!d.source.isStalker && !d.source.isAddon) (context.getString(R.string.iptv_settings_catchup_zone_value, catchupZoneLabel(context, d.source))) to { dialog = LiveDialog.CatchupZone(d.source) } else null,
                // Which kind of replay link to ask for: Automatic (the app works it out), or HLS / TS
                // always, for when the app gets it wrong. Picking one starts it fresh.
                if (!d.source.isStalker && !d.source.isAddon) context.getString(
                    R.string.choice_name_replay_links,
                    when (d.source.catchupFormat) {
                        "hls" -> context.getString(R.string.iptv_settings_catchup_format_always, "HLS")
                        "ts" -> context.getString(R.string.iptv_settings_catchup_format_always, "TS")
                        else -> context.getString(R.string.iptv_settings_automatic)
                    }
                ) to {
                    viewModel.setPlaylistCatchupFormat(d.source.id, when (d.source.catchupFormat) { "" -> "hls"; "hls" -> "ts"; else -> "" })
                    close()
                } else null,
                // Time shifts for this playlist: its built-in guide, and its catch-up.
                // Which guides this playlist's channels get their listings from.
                guidesValue(context, d.source, playlists, epgs, viewModel.playlistsWithOwnGuide(playlists))?.let {
                    context.getString(R.string.iptv_settings_guides_value, it) to { dialog = LiveDialog.PlaylistGuides(d.source.id) }
                },
                (context.getString(R.string.iptv_settings_guide_shift_value, offsetLabel(context, d.source.guideShiftMinutes))).takeIf { d.source.liveEnabled }?.let {
                    it to { dialog = LiveDialog.PlaylistGuideShift(d.source) }
                },
                (context.getString(R.string.iptv_settings_catchup_shift_value, offsetLabel(context, d.source.catchupShiftMinutes))).takeIf { d.source.liveEnabled && !d.source.isStalker && !d.source.isAddon }?.let {
                    it to { dialog = LiveDialog.PlaylistCatchupShift(d.source) }
                },
                // Which Nuvio profiles see this playlist (with more than one profile, or when it's
                // still hidden on a profile, e.g. set when there were more or from sync, so it can
                // be shown again).
                if (profiles.size > 1 || profiles.any { d.source.id in hiddenPlaylistsByProfile[it.id].orEmpty() }) {
                    val shownOn = profiles.count { d.source.id !in hiddenPlaylistsByProfile[it.id].orEmpty() }
                    context.getString(
                        R.string.iptv_settings_show_on_profiles_value,
                        if (shownOn == profiles.size) context.getString(R.string.iptv_settings_show_on_profiles_all)
                        else context.getString(R.string.iptv_settings_show_on_profiles_count, shownOn, profiles.size)
                    ) to { dialog = LiveDialog.PlaylistProfiles(d.source.id) }
                } else null,
                context.getString(R.string.iptv_settings_move_up) to { viewModel.movePlaylist(d.source.id, -1); close() },
                context.getString(R.string.iptv_settings_move_down) to { viewModel.movePlaylist(d.source.id, 1); close() }
            ),
            onDismiss = close
        )
        is LiveDialog.CatchupZone -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_catch_up_time_zone_2),
            subtitle = context.getString(R.string.iptv_settings_catchup_zone_description, d.source.name),
            options = listOf(
                SettingsPickerOption(
                    "", context.getString(R.string.iptv_settings_automatic),
                    description = d.source.serverTimezone.takeIf { it.isNotBlank() }?.let { context.getString(R.string.iptv_settings_found_1_s, zoneName(context, it)) } ?: context.getString(R.string.iptv_settings_not_found_yet)
                )
            ) + catchupZones(context).map { (id, name) -> SettingsPickerOption(id, name, trailing = zoneClock(context, id)) },
            selectedValue = d.source.catchupTimezone,
            onOptionSelected = { v -> viewModel.setPlaylistCatchupZone(d.source.id, v); close() },
            onDismiss = close,
            maxHeight = 420.dp
        )
        is LiveDialog.XtreamLineup -> SourceFormDialog(
            title = context.getString(R.string.iptv_settings_xtream_lineup_title),
            subtitle = context.getString(R.string.iptv_settings_xtream_lineup_description),
            fields = listOf(FormField(context.getString(R.string.iptv_settings_xtream_lineup_url),
                "https://…/playlist.m3u", d.source.lineupM3uUrl.orEmpty(), defaultHttp = true)),
            onDismiss = close,
            validate = { values ->
                val url = values.single()
                if (url.isBlank() || url.toHttpUrlOrNull() != null) null
                else context.getString(R.string.iptv_settings_xtream_lineup_invalid_url)
            },
            onSave = { values, _ ->
                viewModel.setXtreamLineup(d.source.id, values.single())
                close()
            }
        )
        is LiveDialog.EditPlaylist -> {
            val src = d.source
            if (src.isAddon) {
                // An add-on list: only its name can be changed (the rest comes from the add-on).
                SourceFormDialog(
                    title = context.getString(R.string.iptv_settings_edit_playlist),
                    fields = listOf(FormField(context.getString(R.string.iptv_settings_name), "", src.name)),
                    onDismiss = close,
                    onSave = { v, _ ->
                        if (v[0].isNotBlank() && v[0] != src.name) viewModel.savePlaylist(playlists.latest(src).copy(name = v[0].trim()))
                        close()
                    }
                )
            } else if (src.isStalker) {
                StalkerSourceDialog(src, hidePassword = com.nuvio.tv.livetv.parental.ParentalControls.hideLogins(s), onDismiss = close, onSave = { name, config, guide, vod, live, _, sports ->
                    viewModel.savePlaylist(playlists.latest(src).copy(name = name.ifBlank { src.name }, sourceType = "stalker", stalkerConfig = config,
                        useEmbeddedEpg = guide, importVod = vod, importLive = live, sportsOnly = sports))
                    close()
                })
            } else if (src.isXtream) {
                SourceFormDialog(
                    title = context.getString(R.string.iptv_settings_edit_xtream_login),
                    fields = listOf(
                        FormField(context.getString(R.string.iptv_settings_name), "", src.name),
                        FormField(context.getString(R.string.iptv_settings_server), "", src.xtreamServer, defaultHttp = true),
                        FormField(context.getString(R.string.iptv_settings_username), "", src.xtreamUsername),
                        FormField(context.getString(R.string.iptv_settings_password), "", src.xtreamPassword, secret = com.nuvio.tv.livetv.parental.ParentalControls.hideLogins(s)),
                        FormField(context.getString(R.string.iptv_settings_user_agent_optional), "", src.userAgent),
                        FormField(context.getString(R.string.iptv_xtream_backup_hosts), "https://backup.example, http://backup2.example:8080",
                            src.xtreamBackupHosts.joinToString())
                    ),
                    validate = { values ->
                        context.getString(R.string.iptv_xtream_backup_hosts_error)
                            .takeIf { com.nuvio.tv.livetv.model.XtreamBackupHosts.parse(values[5], values[1]) == null }
                    },
                    toggle = context.getString(R.string.iptv_settings_load_built_in_guide) to src.useEmbeddedEpg,
                    toggleLive = context.getString(R.string.iptv_settings_include_tv_channels) to src.importLive,
                    toggle2 = context.getString(R.string.iptv_settings_include_movies_series_on_demand) to src.importVod,
                    onDismiss = close,
                    onSave = { _, _ -> },
                    addressAt = 1,
                    sportsOnly = src.sportsOnly,
                    onSaveAll = { v, t, vod, live, sports ->
                        viewModel.savePlaylist(
                            playlists.latest(src).copy(
                                name = v[0].ifBlank { src.name }, xtreamServer = v[1], xtreamUsername = v[2], xtreamPassword = v[3],
                                userAgent = v[4], useEmbeddedEpg = t, importVod = vod, importLive = live, sportsOnly = sports,
                                xtreamBackupHosts = checkNotNull(com.nuvio.tv.livetv.model.XtreamBackupHosts.parse(v[5], v[1]))
                            )
                        )
                        close()
                    }
                )
            } else {
                SourceFormDialog(
                    title = context.getString(R.string.iptv_settings_edit_playlist),
                    fields = listOf(
                        FormField(context.getString(R.string.iptv_settings_name), "", src.name),
                        FormField(context.getString(R.string.iptv_settings_playlist_url), "", src.url, defaultHttp = true),
                        FormField(context.getString(R.string.iptv_settings_user_agent_optional), "", src.userAgent)
                    ),
                    toggle = context.getString(R.string.iptv_settings_load_guide_linked_in_playlist) to src.useEmbeddedEpg,
                    toggle2 = context.getString(R.string.iptv_settings_include_movies_series_on_demand) to src.importVod,
                    onDismiss = close,
                    onSave = { _, _ -> },
                    addressAt = 1,
                    sportsOnly = src.sportsOnly,
                    onSaveAll = { v, t, vod, _, sports ->
                        viewModel.savePlaylist(
                            playlists.latest(src).copy(
                                name = v[0].ifBlank { src.name }, url = v[1], userAgent = v[2], useEmbeddedEpg = t, importVod = vod,
                                sportsOnly = sports, vodSwitchSet = playlists.latest(src).vodSwitchSet || vod != src.importVod
                            )
                        )
                        close()
                    }
                )
            }
        }
        is LiveDialog.EpgActions -> ActionListDialog(
            title = d.source.name,
            actions = listOf(
                context.getString(R.string.iptv_settings_edit) to { withLogins { dialog = LiveDialog.EditEpg(d.source) } },
                context.getString(R.string.iptv_settings_update_now) to { viewModel.saveEpg(epgs.latest(d.source)); close() },
                (context.getString(R.string.iptv_settings_time_shift_value, offsetLabel(context, d.source.shiftMinutes))) to { dialog = LiveDialog.EpgSourceShift(d.source) },
                (if (d.source.enabled) context.getString(R.string.iptv_settings_disable) else context.getString(R.string.iptv_settings_enable)) to { viewModel.setEpgEnabled(d.source.id, !d.source.enabled); close() },
                context.getString(R.string.iptv_settings_delete_epg_source) to { dialog = LiveDialog.ConfirmDeleteEpg(d.source) }
            ),
            onDismiss = close
        )
        LiveDialog.PinCheck -> TextInputDialog(
            title = if (pinWrong) context.getString(R.string.iptv_settings_wrong_pin_try_again) else context.getString(R.string.iptv_settings_enter_your_current_pin),
            initial = "", hint = context.getString(R.string.iptv_settings_current_pin), confirmLabel = context.getString(R.string.iptv_settings_next), numeric = true, secret = true,
            onDismiss = close,
            onConfirm = { if (it.trim() == s.parentalPin) { pinWrong = false; dialog = LiveDialog.PinNew } else pinWrong = true }
        )
        LiveDialog.PinNew -> TextInputDialog(
            title = if (pinWrong) context.getString(R.string.iptv_settings_the_pin_needs_4_to_8_digits) else context.getString(R.string.iptv_settings_choose_a_pin_4_to_8_digits),
            initial = "", hint = context.getString(R.string.iptv_settings_new_pin), confirmLabel = context.getString(R.string.action_save), numeric = true,
            onDismiss = close,
            onConfirm = { pin ->
                val p = pin.trim()
                if (p.length in 4..8 && p.all { it.isDigit() }) { update { it.copy(parentalPin = p) }; close() } else pinWrong = true
            }
        )
        LiveDialog.AdultLockOff -> TextInputDialog(
            title = if (pinWrong) context.getString(R.string.iptv_settings_wrong_pin_try_again) else context.getString(R.string.iptv_settings_enter_your_current_pin),
            initial = "", hint = "PIN", confirmLabel = context.getString(R.string.iptv_settings_turn_off), numeric = true, secret = true,
            onDismiss = close,
            onConfirm = {
                if (com.nuvio.tv.livetv.parental.ParentalControls.checkPin(it, s)) { update { st -> st.copy(lockAdultContent = false) }; close() }
                else pinWrong = true
            }
        )
        LiveDialog.PinRemove -> TextInputDialog(
            title = if (pinWrong) context.getString(R.string.iptv_settings_wrong_pin_try_again) else context.getString(R.string.iptv_settings_enter_your_pin_to_turn_parental_controls_off),
            initial = "", hint = "PIN", confirmLabel = context.getString(R.string.iptv_settings_turn_off), numeric = true, secret = true,
            onDismiss = close,
            onConfirm = { if (it.trim() == s.parentalPin) { update { st -> st.copy(parentalPin = "") }; close() } else pinWrong = true }
        )
        is LiveDialog.LoginPin -> TextInputDialog(
            title = if (pinWrong) context.getString(R.string.iptv_settings_wrong_pin_try_again) else context.getString(R.string.iptv_settings_enter_pin_for_logins),
            initial = "", hint = "PIN", confirmLabel = context.getString(R.string.iptv_settings_next), numeric = true, secret = true,
            onDismiss = close,
            onConfirm = {
                if (com.nuvio.tv.livetv.parental.ParentalControls.unlockLogins(it, s)) { pinWrong = false; close(); d.then() }
                else pinWrong = true
            }
        )
        LiveDialog.HomeRowSource -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_channels_in_the_row_2),
            options = buildList {
                add(SettingsPickerOption("favorites", context.getString(R.string.iptv_settings_favorites)))
                add(SettingsPickerOption("recent", context.getString(R.string.iptv_settings_recently_watched)))
                user.customGroups.forEach { add(SettingsPickerOption(it.id, it.name)) }
            },
            selectedValue = s.homeRowSource.ifBlank { "favorites" },
            onOptionSelected = { v -> update { it.copy(homeRowSource = v) }; close() },
            onDismiss = close
        )
        LiveDialog.HomeRowTitle -> TextInputDialog(
            title = context.getString(R.string.iptv_settings_home_row_title),
            initial = s.homeRowTitle,
            hint = context.getString(R.string.iptv_settings_live_tv),
            confirmLabel = context.getString(R.string.action_save),
            onDismiss = close,
            onConfirm = { t -> update { it.copy(homeRowTitle = t.trim()) }; close() }
        )
        LiveDialog.ButtonTester -> com.nuvio.tv.livetv.ui.RemoteButtonTester(onClose = close)
        LiveDialog.LoadReport -> com.nuvio.tv.livetv.ui.LoadReportDialog(onDismiss = close)
        LiveDialog.PosterTest -> {
            val result by viewModel.posterTest.collectAsStateWithLifecycle()
            if (result == null) {
                TextInputDialog(
                    title = context.getString(R.string.iptv_settings_test_poster_lookup_2),
                    initial = "",
                    hint = context.getString(R.string.iptv_settings_e_g_family_guy),
                    confirmLabel = context.getString(R.string.iptv_settings_test),
                    onDismiss = close,
                    onConfirm = { viewModel.testPoster(it) }
                )
            } else {
                NuvioDialog(onDismiss = { viewModel.posterTest.value = null; close() }, title = context.getString(R.string.iptv_settings_poster_lookup), width = 720.dp) {
                    Text(
                        text = result.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.heightIn(max = 320.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())
                    )
                    SettingsDialogActionRow {
                        SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = { viewModel.posterTest.value = null; close() }, primary = true)
                    }
                }
            }
        }
        LiveDialog.NameEditor -> TextInputDialog(
            title = context.getString(R.string.iptv_settings_prefixes_and_suffixes_to_remove),
            initial = s.nameRemovals,
            hint = context.getString(R.string.iptv_settings_e_g_usa_us_uk_24_7_fhd),
            confirmLabel = context.getString(R.string.action_save),
            onDismiss = close,
            onConfirm = { text ->
                // Secret word: turns the hidden developer tools on or off instead of saving.
                if (text.trim().equals(DEVELOPER_WORD, ignoreCase = true)) {
                    com.nuvio.tv.livetv.model.DeveloperTools.toggle() // until the app next starts
                } else {
                    update { it.copy(nameRemovals = text.trim()) }
                }
                close()
            }
        )
        LiveDialog.StartPage -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_open_the_app_on),
            // Live TV while it's in the menu; On Demand once something has been imported.
            options = buildList {
                add(SettingsPickerOption("HOME", context.getString(R.string.nav_home)))
                if (s.showInSidebar) add(SettingsPickerOption("LIVE_TV", context.getString(R.string.iptv_settings_live_tv)))
                if (onDemandHas) add(SettingsPickerOption("ON_DEMAND", context.getString(R.string.iptv_settings_on_demand)))
                add(SettingsPickerOption("SPORTS", context.getString(R.string.iptv_settings_sports)))
            },
            selectedValue = s.openOn,
            onOptionSelected = { v -> update { it.copy(openOn = v) }; close() },
            onDismiss = close
        )
        LiveDialog.Reminders -> ActionListDialog(
            title = if (user.reminders.isEmpty()) context.getString(R.string.iptv_settings_no_reminders) else context.getString(R.string.iptv_settings_reminders_select_to_remove),
            actions = user.reminders.map { r ->
                val whenText = java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(context.settingsLocale, "EEEjm"), context.settingsLocale).format(java.util.Date(r.startMs))
                "$whenText · ${r.title} · ${r.channelName}" to { viewModel.removeReminder(r.channelKey, r.startMs); Unit }
            }.ifEmpty { listOf(context.getString(R.string.action_close) to close) },
            onDismiss = close
        )
        is LiveDialog.Confirm -> ConfirmDeleteDialog(
            title = d.title,
            message = d.message,
            onDismiss = close,
            onConfirm = { d.action(); close() },
            confirmLabel = d.label
        )
        LiveDialog.ConfirmRestore -> {
            // When the saved copy was made, and on which TV: restoring an old copy puts back old
            // playlists and logins (a provider's old address, an old password).
            var loaded by remember { mutableStateOf(false) }
            var info by remember { mutableStateOf<com.nuvio.tv.livetv.sync.LiveTvDriveSync.BackupInfo?>(null) }
            LaunchedEffect(Unit) {
                info = runCatching { viewModel.driveSync.backupInfo() }.getOrNull()
                loaded = true
            }
            ConfirmDeleteDialog(
                title = context.getString(R.string.iptv_settings_restore_from_google_drive),
                message = restoreMessage(context, loaded, info, viewModel.driveSync.localChangedAt()),
                onDismiss = close,
                onConfirm = { viewModel.driveSync.restoreNow(); close() },
                confirmLabel = context.getString(R.string.iptv_settings_restore)
            )
        }
        is LiveDialog.ConfirmDeletePlaylist -> ConfirmDeleteDialog(
            title = context.getString(R.string.iptv_settings_delete_1_s, d.source.name),
            message = context.getString(R.string.iptv_settings_its_1_s_channels_leave_the_guide_favorites, d.source.channelCount),
            onDismiss = close,
            onConfirm = { viewModel.removePlaylist(d.source.id); close() }
        )
        is LiveDialog.ConfirmDeleteEpg -> ConfirmDeleteDialog(
            title = context.getString(R.string.iptv_settings_delete_1_s, d.source.name),
            message = context.getString(R.string.iptv_settings_channels_using_this_guide_go_back_to_other),
            onDismiss = close,
            onConfirm = { viewModel.removeEpg(d.source.id); close() }
        )
        is LiveDialog.EditEpg -> SourceFormDialog(
            title = context.getString(R.string.iptv_settings_edit_epg_source),
            fields = listOf(
                FormField(context.getString(R.string.iptv_settings_name), "", d.source.name),
                FormField(context.getString(R.string.iptv_settings_xmltv_url), "", d.source.url),
                FormField(context.getString(R.string.iptv_settings_user_agent_optional), "", d.source.userAgent)
            ),
            onDismiss = close,
            addressAt = 1,
            onSave = { v, _ -> viewModel.saveEpg(epgs.latest(d.source).copy(name = v[0].ifBlank { d.source.name }, url = v[1], userAgent = v[2])); close() }
        )
        LiveDialog.HiddenChannels -> UnhideDialog(
            title = context.getString(R.string.iptv_settings_hidden_channels_2),
            entries = user.hiddenChannels.sorted().map { it to viewModel.channelLabel(it) },
            onUnhide = { viewModel.unhideChannel(it) },
            onUnhideAll = { viewModel.unhideAllChannels(); close() },
            onDismiss = close
        )
        LiveDialog.HiddenGroups -> UnhideDialog(
            title = context.getString(R.string.iptv_settings_hidden_groups_2),
            entries = user.hiddenGroups.sorted().map { it to viewModel.groupLabel(it) },
            onUnhide = { viewModel.unhideGroup(it) },
            onUnhideAll = { viewModel.unhideAllGroups(); close() },
            onDismiss = close
        )
        LiveDialog.BackupPhone -> BackupPhoneDialog(
            viewModel = viewModel,
            onBackup = { b -> dialog = LiveDialog.ConfirmRestoreBackup(b) },
            onDismiss = close
        )
        LiveDialog.BackupsOnTv -> BackupsOnTvDialog(
            viewModel = viewModel,
            onPick = { b -> dialog = LiveDialog.ConfirmRestoreBackup(b) },
            onDismiss = close
        )
        is LiveDialog.ConfirmRestoreBackup -> {
            val b = d.backup
            val whenText = if (b.createdAt > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, context.settingsLocale).format(Date(b.createdAt)) else ""
            ConfirmDeleteDialog(
                title = context.getString(R.string.iptv_backup_restore_confirm_title),
                message = context.getString(R.string.iptv_backup_restore_confirm_message, whenText, b.device.ifBlank { "?" }),
                confirmLabel = context.getString(R.string.iptv_backup_restore_confirm_button),
                onConfirm = {
                    close()
                    backupMessage = context.getString(R.string.iptv_backup_restoring)
                    viewModel.restoreBackup(b) { ok ->
                        backupMessage = context.getString(if (ok) R.string.iptv_backup_restored else R.string.iptv_backup_restore_failed)
                    }
                },
                onDismiss = close
            )
        }
        is LiveDialog.PlaylistProfiles -> {
            val src = playlists.firstOrNull { it.id == d.playlistId }
            if (src == null) LaunchedEffect(Unit) { close() } else PlaylistProfilesDialog(
                source = src,
                profiles = profiles,
                hidden = hiddenPlaylistsByProfile,
                onToggle = { profileId, shown -> viewModel.setPlaylistShownOn(src.id, profileId, shown) },
                onDismiss = close
            )
        }
        is LiveDialog.PlaylistGuides -> {
            val src = playlists.firstOrNull { it.id == d.playlistId }
            if (src == null) LaunchedEffect(Unit) { close() } else PlaylistGuidesDialog(
                source = src,
                rows = guideRows(context, src, playlists, epgs, viewModel.playlistsWithOwnGuide(playlists)),
                onOwnGuide = { on -> viewModel.savePlaylist(src.copy(useEmbeddedEpg = on)) },
                onGuide = { key, on -> viewModel.setPlaylistGuide(src.id, key, on) },
                onDismiss = close
            )
        }
        is LiveDialog.PlaylistGuideShift -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_guide_time_shift_1_s, d.source.name),
            subtitle = context.getString(R.string.iptv_settings_moves_this_playlist_s_built_in_guide_earlier),
            options = EPG_OFFSETS.map { SettingsPickerOption(it, offsetLabel(context, it)) },
            selectedValue = d.source.guideShiftMinutes,
            onOptionSelected = { v -> viewModel.setPlaylistGuideShift(d.source.id, v); close() },
            onDismiss = close
        )
        is LiveDialog.EpgSourceShift -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_time_shift_1_s, d.source.name),
            subtitle = context.getString(R.string.iptv_settings_moves_this_guide_s_listings_earlier_or_later),
            options = EPG_OFFSETS.map { SettingsPickerOption(it, offsetLabel(context, it)) },
            selectedValue = d.source.shiftMinutes,
            onOptionSelected = { v -> viewModel.setEpgShift(d.source.id, v); close() },
            onDismiss = close
        )
        LiveDialog.RecordPre -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_start_recording_early_2),
            options = listOf(0, 1, 2, 5, 10, 15).map { SettingsPickerOption(it, padLabel(context, it)) },
            selectedValue = s.recordPreMinutes,
            onOptionSelected = { v -> update { it.copy(recordPreMinutes = v) }; close() },
            onDismiss = close
        )
        LiveDialog.RecordPost -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_keep_recording_after_2),
            options = listOf(0, 2, 5, 10, 15, 30).map { SettingsPickerOption(it, padLabel(context, it)) },
            selectedValue = s.recordPostMinutes,
            onOptionSelected = { v -> update { it.copy(recordPostMinutes = v) }; close() },
            onDismiss = close
        )
        LiveDialog.FrameRate -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_match_frame_rate),
            options = frameRateModes(context).map { (v, t, d) -> SettingsPickerOption(v, t, description = d) },
            selectedValue = s.frameRateMode,
            onOptionSelected = { v -> update { it.copy(frameRateMode = v) }; close() },
            onDismiss = close
        )
        LiveDialog.ClockMode -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_show_clock_2),
            options = clockModes(context).map { SettingsPickerOption(it.first, it.second) },
            selectedValue = s.clockMode,
            onOptionSelected = { v -> update { it.copy(clockMode = v) }; close() },
            onDismiss = close
        )
        LiveDialog.ClockPosition -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_clock_position_2),
            options = clockPositions(context).map { SettingsPickerOption(it.first, it.second) },
            selectedValue = s.clockPosition,
            onOptionSelected = { v -> update { it.copy(clockPosition = v) }; close() },
            onDismiss = close
        )
        LiveDialog.ClockSize -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_clock_size_2),
            options = clockSizes(context).map { SettingsPickerOption(it.first, it.second) },
            selectedValue = s.clockSize,
            onOptionSelected = { v -> update { it.copy(clockSize = v) }; close() },
            onDismiss = close
        )
        LiveDialog.ClockOpacity -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_clock_opacity_2),
            options = listOf(30, 50, 70, 100).map { SettingsPickerOption(it, "$it%") },
            selectedValue = s.clockOpacity,
            onOptionSelected = { v -> update { it.copy(clockOpacity = v) }; close() },
            onDismiss = close
        )
        is LiveDialog.PlaylistCatchupShift -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_catch_up_time_shift_1_s, d.source.name),
            subtitle = context.getString(R.string.iptv_settings_if_replays_start_the_show_before_or_after),
            options = EPG_OFFSETS.map { SettingsPickerOption(it, offsetLabel(context, it)) },
            selectedValue = d.source.catchupShiftMinutes,
            onOptionSelected = { v -> viewModel.setPlaylistCatchupShift(d.source.id, v); close() },
            onDismiss = close
        )
        LiveDialog.GuideSlots -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.mui_disp_time_slots),
            options = com.nuvio.tv.livetv.model.GuideTimeSlots.choices.map { SettingsPickerOption(it, guideSlotsLabel(context, it)) },
            selectedValue = s.guideTimeSlots,
            onOptionSelected = { v -> update { it.copy(guideTimeSlots = v) }; close() },
            onDismiss = close
        )
        LiveDialog.GuideRowCount -> {
            // The same choices as the guide's own Display panel: no more rows than it has room for.
            val fit = com.nuvio.tv.livetv.mui.GuideRowFit.rows
            val current = com.nuvio.tv.livetv.mui.guideRowShown(fit, s.guideRows)
            SettingsSingleChoiceDialog(
                title = context.getString(R.string.mui_disp_rows),
                options = com.nuvio.tv.livetv.mui.guideRowChoices(fit, current).map { SettingsPickerOption(it, guideRowsLabel(context, it)) },
                selectedValue = current,
                onOptionSelected = { v -> if (v != current) update { it.copy(guideRows = v) }; close() },
                onDismiss = close
            )
        }
        LiveDialog.OpenGroupChoice -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.choice_name_start_group),
            options = listOf(
                SettingsPickerOption(OpenGroup.LAST, openGroupLabel(context, OpenGroup.LAST), context.getString(R.string.iptv_settings_open_group_last_desc)),
                SettingsPickerOption(OpenGroup.FAVORITES, openGroupLabel(context, OpenGroup.FAVORITES), context.getString(R.string.iptv_settings_open_group_favorites_desc)),
                SettingsPickerOption(OpenGroup.DEFAULT, openGroupLabel(context, OpenGroup.DEFAULT), context.getString(R.string.iptv_settings_open_group_default_desc))
            ),
            selectedValue = s.openGroup,
            onOptionSelected = { v -> update { it.copy(openGroup = v, rememberLastGroup = v == OpenGroup.LAST) }; close() },
            onDismiss = close
        )
        LiveDialog.ZapModeChoice -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_channel_up_down_switches_within),
            options = listOf(
                SettingsPickerOption(ZapMode.GROUP, context.getString(R.string.iptv_settings_current_group)),
                SettingsPickerOption(ZapMode.ALL, context.getString(R.string.iptv_settings_all_channels))
            ),
            selectedValue = s.zapMode,
            onOptionSelected = { v -> update { it.copy(zapMode = v) }; close() },
            onDismiss = close
        )
        LiveDialog.BannerTime -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_info_banner_duration),
            options = BANNER_SECONDS.map { SettingsPickerOption(it, context.resources.getQuantityString(R.plurals.iptv_settings_seconds, it, it)) },
            selectedValue = s.infoBannerSeconds,
            onOptionSelected = { v -> update { it.copy(infoBannerSeconds = v) }; close() },
            onDismiss = close
        )
        LiveDialog.PlaylistRefresh -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_update_playlists_every),
            options = REFRESH_HOURS.map { SettingsPickerOption(it, hoursLabel(context, it)) },
            selectedValue = s.playlistRefreshHours,
            onOptionSelected = { v -> update { it.copy(playlistRefreshHours = v) }; close() },
            onDismiss = close
        )
        LiveDialog.Dns -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_dns),
            subtitle = context.getString(R.string.iptv_settings_dns_dialog_subtitle),
            options = com.nuvio.tv.livetv.data.DnsChoice.entries.map { SettingsPickerOption(it, dnsLabel(context, it), description = dnsDescription(context, it)) },
            selectedValue = dnsChoice,
            onOptionSelected = { v -> com.nuvio.tv.livetv.data.ForkDns.set(context, v); dnsChoice = v; close() },
            onDismiss = close
        )
        LiveDialog.EpgRefresh -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_update_guides_every),
            options = REFRESH_HOURS.map { SettingsPickerOption(it, hoursLabel(context, it)) },
            selectedValue = s.epgRefreshHours,
            onOptionSelected = { v -> update { it.copy(epgRefreshHours = v) }; close() },
            onDismiss = close
        )
        LiveDialog.FutureDays -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_guide_days_ahead),
            options = FUTURE_DAYS.map { SettingsPickerOption(it, context.resources.getQuantityString(R.plurals.iptv_settings_days, it, it)) },
            selectedValue = s.epgFutureDays,
            onOptionSelected = { v -> viewModel.updateAndReloadEpg { it.copy(epgFutureDays = v) }; close() },
            onDismiss = close
        )
        LiveDialog.SortChoice -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_channel_order_2),
            options = listOf(
                SettingsPickerOption(ChannelSort.PLAYLIST, context.getString(R.string.iptv_settings_playlist_order)),
                SettingsPickerOption(ChannelSort.NUMBER, context.getString(R.string.iptv_settings_channel_number)),
                SettingsPickerOption(ChannelSort.NAME, context.getString(R.string.iptv_settings_name_a_z))
            ),
            selectedValue = s.channelSort,
            onOptionSelected = { v -> viewModel.setChannelSort(v); close() },
            onDismiss = close
        )
        LiveDialog.CustomGroups -> UnhideDialog(
            title = context.getString(R.string.iptv_settings_my_groups_2),
            entries = user.customGroups.map { it.id to "${it.name} (${it.channelKeys.size})" },
            onUnhide = { viewModel.deleteCustomGroup(it) },
            onUnhideAll = { user.customGroups.forEach { g -> viewModel.deleteCustomGroup(g.id) }; close() },
            onDismiss = close,
            itemAction = context.getString(R.string.action_delete),
            allLabel = context.getString(R.string.iptv_settings_delete_all),
            emptyText = context.getString(R.string.iptv_settings_you_haven_t_made_any_groups_yet_long),
            hintText = context.getString(R.string.iptv_settings_select_a_group_to_delete_it_the_channels)
        )
        LiveDialog.ChannelRow -> ChannelRowDialog(
            settings = s,
            groups = remember(playlists, user.customGroups, user.groupNames) { viewModel.rowGroupOptions() },
            onUpdate = { t -> update(t) },
            onDismiss = close
        )
        LiveDialog.BackupOrder -> BackupOrderDialog(
            settings = s,
            playlists = playlists,
            addonNames = { viewModel.liveStreamAddonNames() },
            groupNames = { id -> viewModel.groupNames(id) },
            onUpdate = { t -> update(t) },
            onDismiss = close
        )
        LiveDialog.PastHours -> SettingsSingleChoiceDialog(
            title = context.getString(R.string.iptv_settings_past_guide_kept),
            options = PAST_HOURS.map { SettingsPickerOption(it, hoursLabel(context, it)) },
            selectedValue = s.epgPastHours,
            onOptionSelected = { v -> viewModel.updateAndReloadEpg { it.copy(epgPastHours = v) }; close() },
            onDismiss = close
        )
    }
}

// ==================================================================== loading line

/** A spinner and what's happening, while playlists, guides or On Demand are downloading. */
@Composable
private fun LoadingLine(message: String) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        com.nuvio.tv.livetv.ui.LoadingSpinner()
        androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
        Text(text = message, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
    }
}

// ==================================================================== Google Drive sync

/** Google Drive sign-in: a QR code and a code to type on the phone. */
@Composable
internal fun DriveSignInDialog(prompt: com.nuvio.tv.livetv.sync.SignInPrompt, onCancel: () -> Unit) {
    val context = LocalContext.current
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { cancelFocus.requestFocus() }
    }
    // Same layout as Nuvio's other QR sign-ins (debrid, Simkl): instructions, QR code, then the code.
    val qrBitmap = remember(prompt.qrUrl) {
        runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(prompt.qrUrl, 420, margin = 1) }.getOrNull()
    }
    val shortUrl = prompt.url.removePrefix("https://").removePrefix("http://")
    NuvioDialog(onDismiss = onCancel, title = context.getString(R.string.iptv_settings_connect_google_drive), width = 560.dp) {
        Text(
            text = context.getString(R.string.iptv_settings_scan_the_qr_code_with_your_phone_or, shortUrl),
            style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextSecondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        if (qrBitmap != null) {
            androidx.compose.foundation.Image(
                bitmap = qrBitmap.asImageBitmap(),
                contentDescription = context.getString(R.string.iptv_settings_qr_code),
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(196.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit
            )
        }
        Text(
            text = prompt.userCode,
            style = MaterialTheme.typography.displaySmall,
            color = NuvioTheme.colors.Secondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = shortUrl,
            style = MaterialTheme.typography.titleMedium,
            color = NuvioTheme.colors.TextPrimary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = context.getString(R.string.iptv_settings_waiting_for_you_to_allow_access_this_screen),
            style = MaterialTheme.typography.bodySmall,
            color = NuvioTheme.colors.TextSecondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        SettingsDialogActionRow(horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.foundation.layout.Box(Modifier.focusRequester(cancelFocus)) {
                SettingsDialogActionButton(text = context.getString(R.string.action_cancel), onClick = onCancel)
            }
        }
    }
}

// ==================================================================== dialogs

/**
 * "Back up or restore with your phone": a QR code opens a page on the home network where the
 * phone saves this TV's backup file or sends one back. A file sent back is only restored after
 * Restore is chosen on the TV.
 */
@Composable
internal fun BackupPhoneDialog(
    viewModel: LiveTvSettingsViewModel,
    onBackup: (com.nuvio.tv.livetv.sync.LiveTvBackupFile.Backup) -> Unit,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val closeFocus = remember { FocusRequester() }
    var handle by remember { mutableStateOf<com.nuvio.tv.livetv.crash.BackupPhoneServer.Handle?>(null) }
    var noNetwork by remember { mutableStateOf(false) }
    val logoRes = com.nuvio.tv.livetv.branding.LiveTvBranding.iptvWordmark(NuvioTheme.currentTheme.brandWordmarkResource)
    val accentArgb = NuvioTheme.colors.Secondary.toArgb()
    val tvName = remember(context) {
        runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
            ?: context.getString(R.string.iptv_settings_your_tv)
    }
    val phoneTexts = remember(context, tvName) { com.nuvio.tv.livetv.crash.BackupPhoneServer.Texts.from(context.resources, tvName) }
    val logoBytes = remember(context, logoRes) {
        runCatching { context.resources.openRawResource(logoRes).use { it.readBytes() } }.getOrNull()
    }
    val checkTv = remember(context) { context.getString(R.string.iptv_backup_phone_check_tv) }
    val currentOnBackup by androidx.compose.runtime.rememberUpdatedState(onBackup)
    androidx.compose.runtime.DisposableEffect(phoneTexts, logoBytes, accentArgb, viewModel) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val h = com.nuvio.tv.livetv.crash.BackupPhoneServer.start(
            texts = phoneTexts,
            accent = String.format(java.util.Locale.US, "#%06X", accentArgb and 0xFFFFFF),
            logo = { logoBytes },
            backup = { runCatching { kotlinx.coroutines.runBlocking { viewModel.backupFile() } }.getOrNull() },
            onRestore = { b ->
                main.post { currentOnBackup(b) }
                checkTv
            }
        )
        handle = h
        noNetwork = h == null
        onDispose { h?.stop() }
    }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { closeFocus.requestFocus() }
    }
    val qrBitmap = remember(handle?.url) {
        handle?.url?.let { runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(it, 420, margin = 1) }.getOrNull() }
    }
    NuvioDialog(onDismiss = onDismiss, title = context.getString(R.string.iptv_backup_with_phone), width = 620.dp) {
        if (noNetwork) {
            Text(
                text = context.getString(R.string.iptv_settings_connect_this_tv_to_your_home_wi_fi),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            androidx.compose.foundation.layout.Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                qrBitmap?.let {
                    androidx.compose.foundation.Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = context.getString(R.string.iptv_settings_qr_code),
                        modifier = Modifier.size(196.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                ) {
                    Text(
                        text = context.getString(R.string.iptv_backup_phone_steps),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.colors.TextSecondary
                    )
                    handle?.url?.let {
                        Text(
                            text = context.getString(R.string.iptv_settings_phone_address, it.removePrefix("http://")),
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextPrimary
                        )
                    }
                }
            }
            Text(
                text = context.getString(R.string.iptv_backup_private_note),
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SettingsDialogActionRow(horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.foundation.layout.Box(Modifier.focusRequester(closeFocus)) {
                SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = onDismiss)
            }
        }
    }
}

/** The backups saved on this TV (Downloads › Nuvio + IPTV), newest first: pick one to restore. */
@Composable
internal fun BackupsOnTvDialog(
    viewModel: LiveTvSettingsViewModel,
    onPick: (com.nuvio.tv.livetv.sync.LiveTvBackupFile.Backup) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val first = remember { FocusRequester() }
    var saved by remember { mutableStateOf<List<com.nuvio.tv.livetv.sync.LiveTvBackupFile.Saved>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        saved = viewModel.tvBackups()
        delay(80)
        runCatching { first.requestFocus() }
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = context.getString(R.string.iptv_backup_restore_on_tv),
        subtitle = context.getString(R.string.iptv_backup_restore_on_tv_description),
        width = 620.dp
    ) {
        val list = saved
        if (list != null && list.isEmpty()) {
            Text(
                text = context.getString(R.string.iptv_backup_none_on_tv),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (!list.isNullOrEmpty()) {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
            ) {
                itemsIndexed(list, key = { _, s -> s.ref }) { i, s ->
                    SettingsActionRow(
                        title = s.name,
                        subtitle = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, context.settingsLocale).format(Date(s.modifiedMs)),
                        onClick = {
                            scope.launch {
                                val b = viewModel.readTvBackup(s)
                                if (b != null) onPick(b) else problem = context.getString(R.string.iptv_backup_not_a_backup)
                            }
                        },
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                    )
                }
            }
        }
        problem?.let { Text(text = it, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary) }
        SettingsDialogActionRow {
            androidx.compose.foundation.layout.Box(if (list.isNullOrEmpty()) Modifier.focusRequester(first) else Modifier) {
                SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = onDismiss)
            }
        }
    }
}

/** Settings › Add channels from an add-on: the channel lists your installed add-ons offer, one to pick. */
@Composable
private fun AddFromAddonDialog(viewModel: LiveTvSettingsViewModel, playlists: List<PlaylistSource>, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // The channel lists your installed add-ons offer (null while they're looked at).
    var lists by remember { mutableStateOf<List<com.nuvio.tv.livetv.data.AddonChannels.ListChoice>?>(null) }
    LaunchedEffect(Unit) { lists = viewModel.addonChannelLists() }
    val found = lists
    when {
        found == null -> ActionListDialog(
            title = context.getString(R.string.iptv_addon_pick_title),
            subtitle = context.getString(R.string.iptv_addon_pick_loading),
            actions = listOf(context.getString(R.string.action_close) to onDismiss),
            onDismiss = onDismiss
        )
        found.isEmpty() -> ActionListDialog(
            title = context.getString(R.string.iptv_addon_pick_title),
            subtitle = context.getString(R.string.iptv_addon_pick_empty),
            actions = listOf(context.getString(R.string.action_close) to onDismiss),
            onDismiss = onDismiss
        )
        else -> ActionListDialog(
            title = context.getString(R.string.iptv_addon_pick_title),
            subtitle = context.getString(R.string.iptv_addon_pick_hint),
            actions = found.map { choice ->
                val added = playlists.any {
                    it.isAddon && it.url == choice.addon.baseUrl && it.addonType == choice.catalog.apiType && it.addonCatalog == choice.catalog.id
                }
                val label = choice.listName + "  ·  " + choice.addonName + if (added) "  ·  " + context.getString(R.string.iptv_addon_pick_added) else ""
                label to {
                    if (!added) viewModel.addAddonList(choice)
                    onDismiss()
                }
            },
            onDismiss = onDismiss
        )
    }
}

/** The phone page while it's open: its address and QR code, and what has been added from it so far. */
internal class AddFromPhone(
    val url: String?,
    val qr: android.graphics.Bitmap?,
    val noNetwork: Boolean,
    val added: List<String>
)

/**
 * "Add from your phone": a QR code opens a page on the home network where a playlist link, an
 * Xtream login or an EPG link can be pasted on the phone. Whatever is sent is added right away
 * (the code in the address means only someone who can see this screen can use it). The page is
 * there for as long as this stays on screen.
 */
@Composable
internal fun rememberAddFromPhone(viewModel: LiveTvSettingsViewModel): AddFromPhone {
    val context = androidx.compose.ui.platform.LocalContext.current
    var handle by remember { mutableStateOf<com.nuvio.tv.livetv.crash.AddFromPhoneServer.Handle?>(null) }
    var noNetwork by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf(listOf<String>()) }
    val logoRes = com.nuvio.tv.livetv.branding.LiveTvBranding.iptvWordmark(NuvioTheme.currentTheme.brandWordmarkResource)
    val accentArgb = NuvioTheme.colors.Secondary.toArgb()
    val phoneLocale = context.settingsLocale
    val tvName = remember(context) {
        runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
            ?: context.getString(R.string.iptv_settings_your_tv)
    }
    val phoneTexts = remember(context, tvName) {
        com.nuvio.tv.livetv.crash.AddFromPhoneServer.Texts.from(context.resources, tvName)
    }
    val logoBytes = remember(context, logoRes) {
        runCatching { context.resources.openRawResource(logoRes).use { it.readBytes() } }.getOrNull()
    }
    // The server holds immutable text/bytes only, so no Activity survives in its callbacks.
    val receiptTemplates = remember(context) {
        listOf(
            R.string.iptv_settings_1_s_guide,
            R.string.iptv_settings_added_1_s_it_s_loading_on_your,
            R.string.iptv_settings_added_playlist_guide,
            R.string.iptv_settings_playlist,
            R.string.iptv_settings_playlist_1_s,
            R.string.iptv_settings_tv_guide_1_s,
            R.string.iptv_settings_xtream_login_1_s,
            R.string.iptv_settings_stalker_portal,
            R.string.iptv_settings_stalker_portal_1_s,
            R.string.iptv_settings_1_s_and_its_guide
        ).associateWith { context.getString(it) }
    }
    androidx.compose.runtime.DisposableEffect(phoneTexts, phoneLocale, logoBytes, accentArgb, viewModel) {
        fun receipt(id: Int, vararg args: Any): String =
            String.format(phoneLocale, receiptTemplates.getValue(id), *args)
        com.nuvio.tv.livetv.data.GuideUploads.init(context.filesDir)
        val h = com.nuvio.tv.livetv.crash.AddFromPhoneServer.start(
            texts = phoneTexts,
            accent = String.format(java.util.Locale.US, "#%06X", accentArgb and 0xFFFFFF),
            logo = { logoBytes }
        ) { e ->
            val line = when (e.kind) {
                "xtream" -> {
                    val name = e.name.ifBlank { "Xtream" }
                    viewModel.addXtream(name, e.server, e.username, e.password, importVod = e.includeVod, importLive = e.includeLive, epgUrl = e.epgUrl)
                    receipt(R.string.iptv_settings_xtream_login_1_s, name).let {
                        if (e.epgUrl.isNotBlank()) receipt(R.string.iptv_settings_1_s_and_its_guide, it) else it
                    }
                }
                "stalker" -> {
                    val name = e.name.ifBlank { receipt(R.string.iptv_settings_stalker_portal) }
                    val config = e.stalker ?: error("no portal")
                    viewModel.addStalker(name, config, importVod = e.includeVod, importLive = e.includeLive, epgUrl = e.epgUrl)
                    receipt(R.string.iptv_settings_stalker_portal_1_s, name).let {
                        if (e.epgUrl.isNotBlank()) receipt(R.string.iptv_settings_1_s_and_its_guide, it) else it
                    }
                }
                "epg" -> {
                    val name = e.name.ifBlank { "EPG" }
                    viewModel.addEpg(name, e.url, e.userAgent)
                    receipt(R.string.iptv_settings_tv_guide_1_s, name)
                }
                // A guide file from the phone: a newer file with the same name replaces that guide's copy.
                "epgfile" -> {
                    val name = e.name.ifBlank { "EPG" }
                    val same = viewModel.epgSources.value.firstOrNull {
                        com.nuvio.tv.livetv.data.GuideUploads.isUpload(it.url) && it.name.equals(name, ignoreCase = true)
                    }
                    if (same != null) viewModel.saveEpg(same.copy(url = e.url, lastError = null)) else viewModel.addEpg(name, e.url)
                    receipt(R.string.iptv_settings_tv_guide_1_s, name)
                }
                else -> {
                    val name = e.name.ifBlank { receipt(R.string.iptv_settings_playlist) }
                    // The guide link goes with the playlist (switched on for it only), like the TV's own form.
                    viewModel.addPlaylist(name, e.url, e.userAgent, epgUrl = e.epgUrl, importVod = e.includeVod)
                    if (e.epgUrl.isNotBlank()) receipt(R.string.iptv_settings_added_playlist_guide, name) else receipt(R.string.iptv_settings_playlist_1_s, name)
                }
            }
            added = added + line
            receipt(R.string.iptv_settings_added_1_s_it_s_loading_on_your, line)
        }
        handle = h
        noNetwork = h == null
        onDispose { h?.stop() }
    }
    val qrBitmap = remember(handle?.url) {
        handle?.url?.let { runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(it, 420, margin = 1) }.getOrNull() }
    }
    return AddFromPhone(handle?.url, qrBitmap, noNetwork, added)
}

@Composable
private fun AddFromPhoneDialog(viewModel: LiveTvSettingsViewModel, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val closeFocus = remember { FocusRequester() }
    val phone = rememberAddFromPhone(viewModel)
    val added = phone.added
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { closeFocus.requestFocus() }
    }
    NuvioDialog(onDismiss = onDismiss, title = context.getString(R.string.iptv_settings_add_from_your_phone), width = 620.dp) {
        if (phone.noNetwork) {
            Text(
                text = context.getString(R.string.iptv_settings_connect_this_tv_to_your_home_wi_fi),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            androidx.compose.foundation.layout.Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                phone.qr?.let {
                    androidx.compose.foundation.Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = context.getString(R.string.iptv_settings_qr_code),
                        modifier = Modifier.size(196.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                ) {
                    Text(
                        text = context.getString(R.string.iptv_settings_1_put_your_phone_on_the_same_wi),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.colors.TextSecondary
                    )
                    phone.url?.let {
                        Text(
                            text = context.getString(R.string.iptv_settings_phone_address, it.removePrefix("http://")),
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextPrimary
                        )
                    }
                }
            }
            Text(
                text = if (added.isEmpty()) context.getString(R.string.iptv_settings_waiting_for_your_phone_you_can_add_more)
                else context.getString(R.string.iptv_settings_added_items, added.joinToString(" · ")),
                style = MaterialTheme.typography.bodySmall,
                color = if (added.isEmpty()) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.Secondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SettingsDialogActionRow(horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.foundation.layout.Box(Modifier.focusRequester(closeFocus)) {
                SettingsDialogActionButton(text = if (added.isEmpty()) context.getString(R.string.action_close) else context.getString(R.string.iptv_settings_done), onClick = onDismiss)
            }
        }
    }
}

/** One switch in a playlist's Guides settings. [key]: null for the playlist's own built-in guide. */
private data class GuideRow(val key: String?, val title: String, val subtitle: String?, val on: Boolean)

/**
 * A playlist's Guides switches: its own built-in guide, every guide added under EPG sources, and
 * the other playlists' built-in guides. Everything is on until switched off.
 */
private fun guideRows(
    context: Context,
    source: PlaylistSource,
    playlists: List<PlaylistSource>,
    epgs: List<EpgSource>,
    withOwnGuide: Set<String>
): List<GuideRow> {
    fun host(u: String) = runCatching { java.net.URI(u.trim()).host }.getOrNull()?.removePrefix("www.")
    val rows = ArrayList<GuideRow>()
    rows += GuideRow(null, context.getString(R.string.iptv_settings_guides_own), null, source.useEmbeddedEpg)
    epgs.filter { it.enabled && it.url.isNotBlank() }.forEach { g ->
        rows += GuideRow(g.id, g.name, host(g.url), g.id !in source.guidesOff)
    }
    playlists.filter { it.id != source.id && it.liveEnabled && it.useEmbeddedEpg && it.id in withOwnGuide }.forEach { o ->
        val key = PlaylistSource.builtInGuideKey(o.id)
        rows += GuideRow(key, context.getString(R.string.iptv_settings_1_s_guide, o.name), null, key !in source.guidesOff)
    }
    return rows
}

/** "All" or "2 of 3" for the playlist's Guides entry; null when it has no TV channels. */
private fun guidesValue(
    context: Context,
    source: PlaylistSource,
    playlists: List<PlaylistSource>,
    epgs: List<EpgSource>,
    withOwnGuide: Set<String>
): String? {
    if (!source.liveEnabled) return null
    val rows = guideRows(context, source, playlists, epgs, withOwnGuide)
    val on = rows.count { it.on }
    return if (on == rows.size) context.getString(R.string.iptv_settings_guides_all)
    else context.getString(R.string.iptv_settings_guides_count, on, rows.size)
}

@Composable
private fun PlaylistProfilesDialog(
    source: PlaylistSource,
    profiles: List<com.nuvio.tv.domain.model.UserProfile>,
    hidden: Map<Int, Set<String>>,
    onToggle: (Int, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { first.requestFocus() }
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = context.getString(R.string.iptv_settings_show_on_profiles),
        subtitle = context.getString(R.string.iptv_settings_show_on_profiles_description, source.name),
        width = 560.dp
    ) {
        LazyColumn(
            modifier = Modifier.heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
        ) {
            itemsIndexed(profiles, key = { _, p -> p.id }) { i, p ->
                val shown = source.id !in hidden[p.id].orEmpty()
                SettingsToggleRow(
                    title = p.name,
                    subtitle = null,
                    checked = shown,
                    onToggle = { onToggle(p.id, !shown) },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = context.getString(R.string.iptv_settings_done), onClick = onDismiss, primary = true)
        }
    }
}

@Composable
private fun PlaylistGuidesDialog(
    source: PlaylistSource,
    rows: List<GuideRow>,
    onOwnGuide: (Boolean) -> Unit,
    onGuide: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { first.requestFocus() }
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = context.getString(R.string.iptv_settings_guides),
        subtitle = context.getString(R.string.iptv_settings_guides_description, source.name),
        width = 560.dp
    ) {
        LazyColumn(
            modifier = Modifier.heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
        ) {
            itemsIndexed(rows, key = { _, r -> r.key ?: "__own__" }) { i, r ->
                SettingsToggleRow(
                    title = r.title,
                    subtitle = r.subtitle,
                    checked = r.on,
                    onToggle = { if (r.key == null) onOwnGuide(!r.on) else onGuide(r.key, !r.on) },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
        if (rows.size <= 1) {
            Text(
                text = context.getString(R.string.iptv_settings_guides_none_added),
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = context.getString(R.string.iptv_settings_done), onClick = onDismiss, primary = true)
        }
    }
}

/** The kinds of playlist that can be typed in with the remote. */
internal enum class PlaylistKind { M3U, XTREAM, STALKER }

/** The form for a new playlist, in Settings and in first-time setup. */
@Composable
internal fun AddPlaylistDialog(kind: PlaylistKind, viewModel: LiveTvSettingsViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    when (kind) {
        PlaylistKind.M3U -> SourceFormDialog(
            title = context.getString(R.string.iptv_settings_add_m3u_playlist_2),
            fields = listOf(
                FormField(context.getString(R.string.iptv_settings_name), context.getString(R.string.iptv_settings_my_provider)),
                FormField(context.getString(R.string.iptv_settings_playlist_url), "…/playlist.m3u", defaultHttp = true),
                FormField(context.getString(R.string.iptv_settings_guide_link_optional), "http://…/epg.xml.gz"),
                FormField(context.getString(R.string.iptv_settings_user_agent_optional), context.getString(R.string.iptv_settings_leave_empty_for_default))
            ),
            onDismiss = onDismiss,
            onSave = { _, _ -> },
            addressAt = 1,
            toggle2 = context.getString(R.string.iptv_settings_include_movies_series_on_demand) to true,
            onSaveAll = { v, _, vod, _, sports ->
                viewModel.addPlaylist(v[0], v[1], v[3], epgUrl = v[2], importVod = vod, sportsOnly = sports)
                onDismiss()
            }
        )
        PlaylistKind.XTREAM -> SourceFormDialog(
            title = context.getString(R.string.iptv_settings_add_xtream_codes_login_2),
            fields = listOf(
                FormField(context.getString(R.string.iptv_settings_name), context.getString(R.string.iptv_settings_my_provider)),
                FormField(context.getString(R.string.iptv_settings_server), "host:port", defaultHttp = true),
                FormField(context.getString(R.string.iptv_settings_username), ""),
                FormField(context.getString(R.string.iptv_settings_password), ""),
                FormField(context.getString(R.string.iptv_settings_guide_link_optional), "http://…/epg.xml.gz"),
                FormField(context.getString(R.string.iptv_xtream_backup_hosts), "https://backup.example, http://backup2.example:8080")
            ),
            validate = { values ->
                context.getString(R.string.iptv_xtream_backup_hosts_error)
                    .takeIf { com.nuvio.tv.livetv.model.XtreamBackupHosts.parse(values[5], values[1]) == null }
            },
            onDismiss = onDismiss,
            onSave = { _, _ -> },
            addressAt = 1,
            toggleLive = context.getString(R.string.iptv_settings_include_tv_channels) to true,
            toggle2 = context.getString(R.string.iptv_settings_include_movies_series_on_demand) to true,
            onSaveAll = { v, _, vod, live, sports ->
                viewModel.addXtream(v[0], v[1], v[2], v[3], importVod = vod, importLive = live, epgUrl = v[4], sportsOnly = sports,
                    backupHosts = checkNotNull(com.nuvio.tv.livetv.model.XtreamBackupHosts.parse(v[5], v[1])))
                onDismiss()
            }
        )
        PlaylistKind.STALKER -> StalkerSourceDialog(
            onDismiss = onDismiss,
            onSave = { name, config, guide, vod, live, epgUrl, sports ->
                viewModel.addStalker(name, config, vod, live, guide, epgUrl, sports)
                onDismiss()
            }
        )
    }
}

/** Provider identity is explicit; no MAC/device identifiers are generated or guessed. */
@Composable
private fun StalkerSourceDialog(
    source: PlaylistSource? = null,
    hidePassword: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (String, com.nuvio.stalker.StalkerConfig, Boolean, Boolean, Boolean, String, Boolean) -> Unit
) {
    val context = LocalContext.current
    val config = source?.stalkerConfig
    // Adding: a guide link box after the MAC address (o = 1 moves the fields after it along).
    val o = if (source == null) 1 else 0
    SourceFormDialog(
        title = if (source == null) context.getString(R.string.iptv_settings_add_stalker_ministra_portal_2) else context.getString(R.string.iptv_settings_edit_stalker_ministra_portal),
        fields = listOf(
            FormField(context.getString(R.string.iptv_settings_name), context.getString(R.string.iptv_settings_my_provider), source?.name.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_portal_url), "https://…/stalker_portal/c/", config?.portalUrl.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_provider_issued_mac_address), "00:00:00:00:00:00", config?.mac.orEmpty())
        ) + listOfNotNull(
            FormField(context.getString(R.string.iptv_settings_guide_link_optional), "http://…/epg.xml.gz").takeIf { source == null }
        ) + listOf(
            FormField(context.getString(R.string.iptv_settings_username_optional), "", config?.username.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_password_optional), "", config?.password.orEmpty(), secret = hidePassword),
            FormField(context.getString(R.string.stalker_box_type), "", config?.boxType ?: com.nuvio.stalker.StalkerBoxTypes.DEFAULT, choices = com.nuvio.stalker.StalkerBoxTypes.ALL),
            FormField(context.getString(R.string.iptv_settings_serial_number_optional), "", config?.serialNumber.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_device_id_optional), "", config?.deviceId.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_device_id_2_optional), "", config?.deviceId2.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_signature_optional), "", config?.signature.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_provider_time_zone), "UTC", config?.timezone ?: "UTC"),
            FormField(context.getString(R.string.iptv_settings_language), "en", config?.language ?: "en")
        ),
        advancedFrom = 3 + o,
        preserveWhitespaceAt = setOf(3, 4, 6, 7, 8, 9).map { it + o }.toSet(),
        validate = { values ->
            val address = runCatching { java.net.URI(values[1]) }.getOrNull()
            when {
                address?.scheme?.lowercase() !in listOf("http", "https") || address?.host.isNullOrBlank() || address?.rawUserInfo != null -> context.getString(R.string.iptv_settings_enter_the_full_http_or_https_portal_url)
                !Regex("^[0-9a-fA-F]{2}([:-][0-9a-fA-F]{2}){5}$").matches(values[2]) -> context.getString(R.string.iptv_settings_enter_the_mac_address_supplied_by_your_provider)
                else -> null
            }
        },
        toggle = context.getString(R.string.iptv_settings_load_built_in_guide) to (source?.useEmbeddedEpg ?: true),
        toggleLive = context.getString(R.string.iptv_settings_include_tv_channels) to (source?.importLive ?: true),
        toggle2 = context.getString(R.string.iptv_settings_include_movies_series_on_demand) to (source?.importVod ?: true),
        onDismiss = onDismiss,
        onSave = { _, _ -> },
        sportsOnly = source?.sportsOnly ?: false,
        onSaveAll = { values, guide, vod, live, sports ->
            onSave(values[0], com.nuvio.stalker.StalkerConfig(values[1], values[2], values[3 + o], values[4 + o], values[6 + o],
                values[7 + o], values[8 + o], values[9 + o], values[10 + o].ifBlank { "UTC" }, values[11 + o].ifBlank { "en" },
                com.nuvio.stalker.StalkerBoxTypes.known(values[5 + o])), guide, vod, live,
                if (o == 1) values[3] else "", sports)
        }
    )
}

private data class FormField(
    val label: String,
    val hint: String,
    val initial: String = "",
    val defaultHttp: Boolean = false,
    /** Shown as dots (passwords, when playlist logins are locked). */
    val secret: Boolean = false,
    /** Picked from this list instead of typed. */
    val choices: List<String> = emptyList()
)

@Composable
private fun SourceFormDialog(
    title: String,
    fields: List<FormField>,
    onDismiss: () -> Unit,
    onSave: (List<String>, Boolean) -> Unit,
    toggle: Pair<String, Boolean>? = null,
    /** Import movies and series independently of the live channel switches. */
    toggle2: Pair<String, Boolean>? = null,
    sportsOnly: Boolean = false,
    /** Xtream: "Include TV channels", shown first. Its value goes to [onSaveAll]. */
    toggleLive: Pair<String, Boolean>? = null,
    onSaveAll: ((values: List<String>, guide: Boolean, vod: Boolean, live: Boolean, sports: Boolean) -> Unit)? = null,
    advancedFrom: Int? = null,
    validate: ((List<String>) -> String?)? = null,
    preserveWhitespaceAt: Set<Int> = emptySet(),
    subtitle: String? = null,
    /** The field that holds the address: Save says so and keeps the form open while it's empty. */
    addressAt: Int? = null
) {
    val context = LocalContext.current
    val values = remember { fields.map { mutableStateOf(it.initial) } }
    var showAdvanced by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<Int?>(null) }
    var toggleValue by remember { mutableStateOf(toggle?.second ?: true) }
    var toggle2Value by remember { mutableStateOf(toggle2?.second ?: true) }
    var toggleLiveValue by remember { mutableStateOf(toggleLive?.second ?: true) }
    var sportsOnlyValue by remember { mutableStateOf(sportsOnly) }
    val firstField = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { firstField.requestFocus() }
    }
    NuvioDialog(onDismiss = onDismiss, title = title, subtitle = subtitle, width = 620.dp) {
        // The fields scroll inside the dialog, so Save and Cancel always stay on screen
        // (with a user agent field and the guide switch, they used to fall off the bottom).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 300.dp)
                .verticalScroll(androidx.compose.foundation.rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
        fields.forEachIndexed { i, field ->
            if (advancedFrom != null && i == advancedFrom) SettingsToggleRow(
                title = context.getString(R.string.iptv_settings_advanced_provider_settings), subtitle = context.getString(R.string.iptv_settings_only_enter_values_supplied_by_your_provider),
                checked = showAdvanced, onToggle = { showAdvanced = !showAdvanced })
            if (field.choices.isNotEmpty()) {
                if (advancedFrom == null || i < advancedFrom || showAdvanced) SettingsActionRow(
                    title = field.label, subtitle = null, value = values[i].value, onClick = { choosing = i })
            } else if (advancedFrom == null || i < advancedFrom || showAdvanced) Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
                Text(
                    text = field.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary
                )
                NuvioTextField(
                    value = values[i].value,
                    onValueChange = { values[i].value = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = field.hint,
                    prefixText = if (field.defaultHttp) playlistAddressPrefix(values[i].value) else null,
                    focusRequester = if (i == 0) firstField else null,
                    secret = field.secret
                )
            }
        }
        if (toggleLive != null) {
            SettingsToggleRow(
                title = toggleLive.first,
                subtitle = context.getString(R.string.iptv_settings_adds_the_provider_s_live_channels_to_the),
                checked = toggleLiveValue,
                onToggle = { toggleLiveValue = !toggleLiveValue }
            )
        }
        if (onSaveAll != null && toggleLiveValue) {
            SettingsToggleRow(
                title = context.getString(R.string.iptv_settings_sports_only),
                subtitle = context.getString(R.string.iptv_settings_sports_only_help),
                checked = sportsOnlyValue,
                onToggle = { sportsOnlyValue = !sportsOnlyValue }
            )
        }
        // The guide switch only matters when TV channels are included.
        if (toggle != null && (toggleLive == null || toggleLiveValue)) {
            SettingsToggleRow(
                title = toggle.first,
                subtitle = null,
                checked = toggleValue,
                onToggle = { toggleValue = !toggleValue }
            )
        }
        if (toggle2 != null) {
            SettingsToggleRow(
                title = toggle2.first,
                subtitle = context.getString(R.string.iptv_settings_adds_the_provider_s_movies_and_series_to),
                checked = toggle2Value,
                onToggle = { toggle2Value = !toggle2Value }
            )
        }
        }
        formError?.let { Text(it, color = NuvioTheme.colors.Error, style = MaterialTheme.typography.bodySmall) }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = context.getString(R.string.action_cancel), onClick = onDismiss)
            SettingsDialogActionButton(
                text = context.getString(R.string.action_save),
                onClick = {
                    val v = values.mapIndexed { i, value ->
                        when {
                            fields[i].defaultHttp -> completePlaylistAddress(value.value)
                            i in preserveWhitespaceAt -> value.value
                            else -> value.value.trim()
                        }
                    }
                    formError = if (addressAt != null && v[addressAt].isBlank()) context.getString(R.string.iptv_settings_enter_the_address)
                        else validate?.invoke(v)
                    if (formError == null) when {
                        onSaveAll != null -> onSaveAll(v, toggleValue, toggle2Value, toggleLiveValue, sportsOnlyValue)
                        else -> onSave(v, toggleValue)
                    }
                },
                primary = true
            )
        }
    }
    choosing?.let { i ->
        ActionListDialog(
            title = fields[i].label,
            actions = fields[i].choices.map { choice ->
                (if (choice == values[i].value) "$choice  ✓" else choice) to { values[i].value = choice; choosing = null }
            },
            onDismiss = { choosing = null }
        )
    }
}

@Composable
private fun ActionListDialog(
    title: String,
    actions: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
    /** A line of information under the title (wraps when it's long). */
    subtitle: String? = null
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { first.requestFocus() }
    }
    NuvioDialog(onDismiss = onDismiss, title = title, subtitle = subtitle, width = 460.dp) {
        // Scrollable: on a 1080p TV not every option fits, and the last ones were unreachable.
        LazyColumn(
            modifier = Modifier.heightIn(max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
        ) {
            itemsIndexed(actions) { i, (label, action) ->
                SettingsActionRow(
                    title = label,
                    subtitle = null,
                    onClick = action,
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
    }
}

@Composable
internal fun ConfirmDeleteDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmLabel: String = stringResource(R.string.action_delete)
) {
    val context = LocalContext.current
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { cancelFocus.requestFocus() }
    }
    NuvioDialog(onDismiss = onDismiss, title = title, subtitle = message, width = 520.dp) {
        SettingsDialogActionRow {
            // Cancel is focused first, so a stray OK press can't delete anything.
            androidx.compose.foundation.layout.Box(Modifier.focusRequester(cancelFocus)) {
                SettingsDialogActionButton(text = context.getString(R.string.action_cancel), onClick = onDismiss)
            }
            SettingsDialogActionButton(text = confirmLabel, onClick = onConfirm, primary = true)
        }
    }
}

/** The restore prompt's text: what's replaced, when the saved copy was made and where, and a warning when it's old. */
internal fun restoreMessage(context: Context, loaded: Boolean, info: com.nuvio.tv.livetv.sync.LiveTvDriveSync.BackupInfo?, localChangedAt: Long): String {
    val base = context.getString(R.string.iptv_settings_this_tv_s_live_tv_setup_playlists_guides)
    if (!loaded) return context.getString(R.string.iptv_settings_1_s_checking_when_it_was_saved, base)
    if (info == null || info.savedAtMs <= 0L) return base
    val now = System.currentTimeMillis()
    val days = ((now - info.savedAtMs) / (24 * 60 * 60_000L)).toInt()
    val ago = when {
        now - info.savedAtMs < 60 * 60_000L -> context.getString(R.string.iptv_settings_less_than_an_hour_ago)
        days < 1 -> context.getString(R.string.iptv_settings_today)
        days == 1 -> context.getString(R.string.iptv_settings_yesterday)
        days < 14 -> context.resources.getQuantityString(R.plurals.iptv_settings_days_ago, days, days)
        days < 60 -> context.resources.getQuantityString(R.plurals.iptv_settings_weeks_ago, days / 7, days / 7)
        else -> context.resources.getQuantityString(R.plurals.iptv_settings_months_ago, days / 30, days / 30)
    }
    val stamp = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, context.settingsLocale).format(java.util.Date(info.savedAtMs))
    val where = if (info.fromThisTv) context.getString(R.string.iptv_settings_this_tv) else info.device
    val saved = context.getString(R.string.iptv_settings_saved_1_s_on_2_s_3_s, stamp, where, ago)
    val warning = when {
        localChangedAt > info.savedAtMs + 60_000L ->
            context.getString(R.string.iptv_settings_this_tv_has_changes_made_after_that_copy)
        days >= 7 ->
            context.getString(R.string.iptv_settings_that_copy_is_1_s_if_your_playlists, ago)
        else -> null
    }
    return listOfNotNull(base, saved, warning).joinToString("\n\n")
}

@Composable
private fun UnhideDialog(
    title: String,
    entries: List<Pair<String, String>>,
    onUnhide: (String) -> Unit,
    onUnhideAll: () -> Unit,
    onDismiss: () -> Unit,
    itemAction: String = stringResource(R.string.iptv_settings_show),
    allLabel: String = stringResource(R.string.iptv_settings_show_all),
    emptyText: String = stringResource(R.string.iptv_settings_nothing_is_hidden),
    hintText: String = stringResource(R.string.iptv_settings_select_an_item_to_show_it_again)
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { first.requestFocus() }
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = title,
        subtitle = if (entries.isEmpty()) emptyText else hintText,
        width = 560.dp
    ) {
        if (entries.isEmpty()) {
            SettingsDialogActionRow {
                SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = onDismiss, primary = true)
            }
        } else {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
            ) {
                item(key = "__all__") {
                    SettingsActionRow(
                        title = allLabel,
                        subtitle = null,
                        value = "${entries.size}",
                        onClick = onUnhideAll,
                        modifier = Modifier.focusRequester(first)
                    )
                }
                items(entries, key = { it.first }) { (key, label) ->
                    SettingsActionRow(title = label, subtitle = null, value = itemAction, onClick = { onUnhide(key) })
                }
            }
        }
    }
}

/**
 * One folding section of Live TV settings, in Nuvio's own settings style: a header row with the
 * section's icon, name and a one-line summary; OK opens or closes it.
 */
@Composable
private fun LiveSection(
    title: String,
    summary: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    open: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    /** Flat tabs: the first section takes the focus coming in (its first row). */
    focusFirst: FocusRequester? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    if (LocalLiveFlat.current) {
        // A sub-tab: sections sit open under a plain heading (nothing to fold, only a few per tab).
        // Under one heading of "Live TV & extras" the heading already names the card.
        val named = LocalExtrasSections.current?.size != 1
        Column(
            if (focusFirst != null) Modifier.focusRequester(focusFirst).focusGroup() else Modifier
        ) {
            SettingsGroupCard {
                if (named) androidx.compose.foundation.layout.Row(
                    modifier = Modifier.padding(start = NuvioTheme.spacing.lg, top = NuvioTheme.spacing.sm, end = NuvioTheme.spacing.lg, bottom = NuvioTheme.spacing.xxs),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    androidx.tv.material3.Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(text = title, style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary)
                        if (summary.isNotEmpty()) Text(text = summary, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
                    }
                }
                content()
            }
        }
        return
    }
    SettingsGroupCard {
        SettingsActionRow(
            title = title,
            subtitle = summary,
            leadingIcon = icon,
            trailingIcon = if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            onClick = onToggle,
            modifier = modifier
        )
        if (open) content()
    }
}

/** A small label inside an open section ("Top of the Guide"), like Nuvio's group titles. */
@Composable
private fun SettingsNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = NuvioTheme.colors.TextSecondary,
        modifier = Modifier.padding(horizontal = NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.sm)
    )
}

@Composable
private fun SubHeading(text: String) {
    val context = LocalContext.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = NuvioTheme.colors.TextTertiary,
        modifier = Modifier.padding(start = NuvioTheme.spacing.lg, top = NuvioTheme.spacing.sm, bottom = NuvioTheme.spacing.xxs)
    )
}

private fun streamsPositionLabel(context: Context, v: String): String = when (v) {
    "FIRST" -> context.getString(R.string.iptv_settings_first)
    "AFTER_FIRST" -> context.getString(R.string.iptv_settings_after_the_first_addon)
    else -> context.getString(R.string.iptv_settings_last)
}

private fun searchSectionLabel(context: Context, kind: String): String = when (kind) {
    "live" -> context.getString(R.string.iptv_settings_live_tv_channels)
    "ondemand" -> context.getString(R.string.iptv_settings_on_demand_your_provider)
    else -> context.getString(R.string.iptv_settings_nuvio_catalogs_addons)
}

/**
 * The search sections in order. OK picks one up (it's marked), Up and Down move it, OK again
 * puts it down: the same way Reorder groups works in the guide.
 */
@Composable
private fun SearchOrderList(order: List<String>, onChange: (List<String>) -> Unit) {
    val context = LocalContext.current
    var moving by remember { mutableStateOf<String?>(null) }
    val requesters = remember { order.associateWith { FocusRequester() } }
    val note = LocalSettingsRowNote.current
    order.forEachIndexed { i, kind -> androidx.compose.runtime.key(kind) {
        val isMoving = moving == kind
        // Who the order applies to is said once, under the first row.
        androidx.compose.runtime.CompositionLocalProvider(LocalSettingsRowNote provides note.takeIf { i == 0 }) {
        SettingsActionRow(
            title = "${i + 1}   ${searchSectionLabel(context, kind)}",
            subtitle = if (isMoving) context.getString(R.string.iptv_settings_up_down_to_move_it_ok_to_put) else null,
            value = if (isMoving) context.getString(R.string.iptv_settings_moving) else null,
            onClick = { moving = if (isMoving) null else kind },
            modifier = Modifier
                .focusRequester(requesters.getValue(kind))
                .onPreviewKeyEvent { e ->
                    if (!isMoving || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val step = when (e.key) {
                        Key.DirectionUp -> -1
                        Key.DirectionDown -> 1
                        else -> return@onPreviewKeyEvent false
                    }
                    val to = i + step
                    if (to in order.indices) {
                        onChange(order.toMutableList().apply { add(to, removeAt(i)) })
                    }
                    true // stays on the row being moved
                }
        )
        }
    } }
    // The moved row keeps the highlight in its new place.
    LaunchedEffect(order, moving) {
        moving?.let { runCatching { requesters.getValue(it).requestFocus() } }
    }
}



/** Translate display labels without changing stored theme or sync identifiers. */
private fun guideBackdropLabel(context: Context, id: String): String = context.getString(
    when (com.nuvio.tv.livetv.ui.GuideBackdrops.normalize(id)) {
        "onyx" -> R.string.iptv_settings_backdrop_onyx
        "original" -> R.string.iptv_settings_backdrop_original
        "arctic" -> R.string.iptv_settings_backdrop_arctic
        "emerald" -> R.string.iptv_settings_backdrop_emerald
        "rose" -> R.string.iptv_settings_backdrop_rose
        "copper" -> R.string.iptv_settings_backdrop_copper
        "graphite" -> R.string.iptv_settings_backdrop_graphite
        else -> R.string.iptv_settings_backdrop_match_theme
    }
)

internal fun syncPartLabels(context: Context, part: com.nuvio.tv.livetv.sync.SyncPart): Pair<String, String> {
    val (title, description) = when (part) {
        com.nuvio.tv.livetv.sync.SyncPart.LOGINS -> R.string.iptv_settings_sync_logins to R.string.iptv_settings_sync_logins_description
        com.nuvio.tv.livetv.sync.SyncPart.VPN -> R.string.iptv_settings_sync_vpn to R.string.iptv_settings_sync_vpn_description
        com.nuvio.tv.livetv.sync.SyncPart.FAVORITES -> R.string.iptv_settings_sync_favorites to R.string.iptv_settings_sync_favorites_description
        com.nuvio.tv.livetv.sync.SyncPart.HOME_ROWS -> R.string.iptv_settings_sync_home_rows to R.string.iptv_settings_sync_home_rows_description
        com.nuvio.tv.livetv.sync.SyncPart.SPORTS -> R.string.iptv_settings_sports to R.string.iptv_settings_sync_sports_description
        com.nuvio.tv.livetv.sync.SyncPart.CALENDAR -> R.string.iptv_settings_sync_calendar to R.string.iptv_settings_sync_calendar_description
        com.nuvio.tv.livetv.sync.SyncPart.BEHAVIOR -> R.string.iptv_settings_sync_behavior to R.string.iptv_settings_sync_behavior_description
        com.nuvio.tv.livetv.sync.SyncPart.LOOK -> R.string.iptv_settings_sync_look to R.string.iptv_settings_sync_look_description
    }
    return context.getString(title) to context.getString(description)
}

private fun expiryLabel(context: Context, account: com.nuvio.tv.livetv.model.PlaylistAccount): String? =
    account.expiryLabel(locale = context.settingsLocale) { days, expired ->
        when {
            expired -> context.getString(R.string.iptv_settings_expiry_expired)
            days <= 0 -> context.getString(R.string.iptv_settings_today)
            else -> context.resources.getQuantityString(R.plurals.iptv_settings_days, days.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), days)
        }
    }
