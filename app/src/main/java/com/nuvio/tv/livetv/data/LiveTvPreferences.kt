package com.nuvio.tv.livetv.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.matchFrameRate
import com.nuvio.tv.livetv.model.CustomGroup
import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideListings
import com.nuvio.tv.livetv.model.GuideRowCounts
import com.nuvio.tv.livetv.model.GuideTimeSlots
import com.nuvio.tv.livetv.model.LiveSubtitleAppearance
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.model.OpenGroup
import com.nuvio.tv.livetv.model.Reminder
import com.nuvio.tv.livetv.model.ZapMode
import com.nuvio.tv.livetv.sync.SetupSyncProjection
import com.nuvio.tv.livetv.sync.UsenetBackup
import com.nuvio.tv.livetv.record.NetworkFolderStore
import com.nuvio.tv.livetv.sync.DeviceSettingsBackup
import com.nuvio.tv.remote.RemoteControlCodec
import com.nuvio.tv.livetv.sync.PlaybackSettingsBackup
import com.nuvio.tv.livetv.sync.SyncPart
import com.nuvio.tv.livetv.sync.TvSharedSettingsSync
import com.nuvio.tv.livetv.sync.TvPreferenceSettingsSync
import com.nuvio.tv.livetv.sync.SyncParts
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LiveTvPreferences @Inject internal constructor(
    @ApplicationContext private val context: Context,
    private val profileManager: com.nuvio.tv.core.profile.ProfileManager,
    private val usenetBackup: UsenetBackup,
    private val playbackBackup: PlaybackSettingsBackup,
    private val sharedSettings: TvSharedSettingsSync,
    private val preferenceSettings: TvPreferenceSettingsSync,
    private val sharingNative: com.nuvio.tv.settings.sharing.SharingNative,
) {
    // A provider edit/restore and publication of its staged imports are ordered together.
    // Unrelated playback/display preferences do not wait for a catalogue import.
    private val sourceMutations = Mutex()

    // An Xtream response can arrive after an edit, removal or restore using the same id.
    // Hold the same lock as updatePlaylists/importFromSync only for local publication.
    internal suspend fun publishXtreamArchive(source: PlaylistSource, publish: () -> Unit): Boolean =
        sourceMutations.withLock {
            if (!source.isXtream || !source.liveEnabled || source !in currentPlaylists()) return@withLock false
            publish()
            true
        }

    suspend fun <T> withCurrentPlaylist(source: PlaylistSource, publish: () -> T): T = sourceMutations.withLock {
        val latest = currentPlaylists().firstOrNull { it.id == source.id }
        if (latest == null || !latest.isStalker || latest.stalkerConfig != source.stalkerConfig ||
            latest.enabled != source.enabled || latest.importLive != source.importLive ||
            latest.importVod != source.importVod || latest.useEmbeddedEpg != source.useEmbeddedEpg ||
            latest.guideShiftMinutes != source.guideShiftMinutes || latest.catchupShiftMinutes != source.catchupShiftMinutes
        ) throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.STALE_SESSION)
        publish()
    }

    private val rawStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        produceFile = { context.preferencesDataStoreFile("live_tv") }
    )

    private val store = com.nuvio.tv.settings.sharing.SharingLiveStore(rawStore,profileManager.activeProfileId)

    /**
     * Small, frequently written, this-TV-only data (quality badges, On Demand import times),
     * kept apart so saving it doesn't rewrite and re-read the main settings every time.
     */
    private val deviceStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        produceFile = { context.preferencesDataStoreFile("live_tv_device") }
    )

    private object Keys {
        val remoteButtons = stringPreferencesKey("remote_buttons_v1")
        val playlists = stringPreferencesKey("playlists")
        val epgs = stringPreferencesKey("epg_sources")

        val showInSidebar = booleanPreferencesKey("show_in_sidebar")
        val showImportProgress = booleanPreferencesKey("show_import_progress")
        val showNames = booleanPreferencesKey("show_channel_names")
        val twoLineNames = booleanPreferencesKey("two_line_channel_names")
        val detailedRows = booleanPreferencesKey("detailed_guide_rows")
        val modernGuideFavoriteBadge = booleanPreferencesKey("modern_guide_favorite_badge")
        val modernGuideCatchupBadge = booleanPreferencesKey("modern_guide_catchup_badge")
        val showNumbers = booleanPreferencesKey("show_channel_numbers")
        val markPlaying = booleanPreferencesKey("mark_playing_channel")
        val showLogos = booleanPreferencesKey("show_channel_logos")
        val showPreview = booleanPreferencesKey("show_preview")
        val keepLiveOnHome = booleanPreferencesKey("keep_live_on_home")
        val previewHomeChannels = booleanPreferencesKey("preview_home_channels")
        val muteHomePreview = booleanPreferencesKey("mute_home_preview")
        val homePreviewMinutes = intPreferencesKey("home_preview_minutes")
        val showDetails = booleanPreferencesKey("show_program_details")
        val showFavGroup = booleanPreferencesKey("show_favorites_group")
        val showRecentGroup = booleanPreferencesKey("show_recent_group")
        val compactRows = booleanPreferencesKey("compact_rows")
        val showProgramTimes = booleanPreferencesKey("show_program_times")
        val guideTimeSlots = intPreferencesKey("guide_time_slots")
        val guideRows = intPreferencesKey("guide_rows")
        val twoLineProgramTitles = booleanPreferencesKey("two_line_program_titles")
        val showEpisodeNumbers = booleanPreferencesKey("show_episode_numbers")
        val guideSize = stringPreferencesKey("guide_size")
        val epgOffset = intPreferencesKey("epg_offset_minutes")
        val reverseZap = booleanPreferencesKey("reverse_zap")
        val zapMode = stringPreferencesKey("zap_mode")
        val autoPlayLast = booleanPreferencesKey("auto_play_last")
        val rememberGroup = booleanPreferencesKey("remember_group")
        val openGroup = stringPreferencesKey("open_group")
        val fullscreenOnSelect = booleanPreferencesKey("fullscreen_on_select")
        val bannerSeconds = intPreferencesKey("banner_seconds")
        val playlistRefresh = intPreferencesKey("playlist_refresh_hours")
        val epgRefresh = intPreferencesKey("epg_refresh_hours")
        val epgPast = intPreferencesKey("epg_past_hours")
        val epgFuture = intPreferencesKey("epg_future_days")
        val clock24 = booleanPreferencesKey("clock_24h")
        val autoReconnect = booleanPreferencesKey("auto_reconnect")
        val autoBackupChannel = booleanPreferencesKey("auto_backup_channel")
        val hideStrayEntries = booleanPreferencesKey("hide_stray_entries")
        val catchupCache = booleanPreferencesKey("catchup_cache")
        val channelSort = stringPreferencesKey("channel_sort")
        val solidHighlight = booleanPreferencesKey("solid_highlight")
        val showInSearch = booleanPreferencesKey("show_in_search")
        val guideSearchLive = booleanPreferencesKey("guide_search_live")
        val guideSearchCatalog = booleanPreferencesKey("guide_search_catalog")
        val guideSearchOnDemand = booleanPreferencesKey("guide_search_ondemand")
        val vodSearchLive = booleanPreferencesKey("vod_search_live")
        val vodSearchCatalog = booleanPreferencesKey("vod_search_catalog")
        val vodSearchOnDemand = booleanPreferencesKey("vod_search_ondemand")
        val showAllGroup = booleanPreferencesKey("show_all_group")
        val resumeInPreview = booleanPreferencesKey("resume_in_preview")
        val showGroupCounts = booleanPreferencesKey("show_group_counts")
        val groupIcons = booleanPreferencesKey("group_icons")
        val openLiveTvTab = stringPreferencesKey("open_live_tv_tab")
        val showDownloadButton = booleanPreferencesKey("show_download_button")
        val smallHeader = booleanPreferencesKey("small_header")
        val aspectMode = stringPreferencesKey("aspect_mode")
        val groupDuplicateChannels = booleanPreferencesKey("group_duplicate_channels")
        val guideFilterLanguage = stringPreferencesKey("guide_filter_language")
        val guideFilterIncludeUnknown = booleanPreferencesKey("guide_filter_include_unknown")
        val guideFilterListings = stringPreferencesKey("guide_filter_listings")
        val sequentialNumbers = booleanPreferencesKey("sequential_numbers")
        val overlayMode = booleanPreferencesKey("overlay_mode")
        val overlayKeepOpen = booleanPreferencesKey("overlay_keep_open")
        val overlayShowDetails = booleanPreferencesKey("overlay_show_details")
        val startOnLiveTv = booleanPreferencesKey("start_on_live_tv")
        val startPage = stringPreferencesKey("start_page")
        val openOn = stringPreferencesKey("open_on")
        val launcherCardShape = stringPreferencesKey("launcher_card_shape")
        val logoSourcesOff = stringPreferencesKey("logo_sources_off")
        val catchupPreferHls = booleanPreferencesKey("catchup_prefer_hls")
        val catchupShift = intPreferencesKey("catchup_shift_minutes")
        val parentalPin = stringPreferencesKey("parental_pin")
        val lockAdultContent = booleanPreferencesKey("lock_adult_content")
        val lockLogins = booleanPreferencesKey("lock_logins")
        /** The network folder for recordings (JSON); "" once removed. Synced (Logins part) so other TVs and phones get it. */
        val networkFolder = stringPreferencesKey("network_folder")
        val showQualityBadges = booleanPreferencesKey("show_quality_badges")
        val showFrameRate = booleanPreferencesKey("show_frame_rate")
        val matchFrameRate = booleanPreferencesKey("match_frame_rate")
        val frameRateMode = stringPreferencesKey("frame_rate_mode")
        val onDemandInSidebar = booleanPreferencesKey("on_demand_in_sidebar")
        val onDemandEnabled = booleanPreferencesKey("on_demand_enabled")
        val recordingsInSidebar = booleanPreferencesKey("recordings_in_sidebar")
        val sideMenuOrder = stringPreferencesKey("side_menu_order")
        val sideMenuHidden = stringPreferencesKey("side_menu_hidden")
        val calendarInMenu = booleanPreferencesKey("calendar_in_menu")
        val videosEnabled = booleanPreferencesKey("videos_enabled")
        val musicEnabled = booleanPreferencesKey("music_enabled")
        val musicWhileBrowsing = booleanPreferencesKey("music_while_browsing")
        val musicBackgroundPlay = booleanPreferencesKey("music_background_play")
        val sideMenuLine = booleanPreferencesKey("side_menu_line")
        val sideMenuFit = booleanPreferencesKey("side_menu_fit")
        val calendarUpcomingRow = booleanPreferencesKey("calendar_upcoming_row")
        val calendarNewEpisodeCards = booleanPreferencesKey("calendar_new_episode_cards")
        val calendarHideSpoilers = booleanPreferencesKey("calendar_hide_spoilers")
        val calendarCountry = stringPreferencesKey("calendar_country")
        val calendarSkipNewsTalk = booleanPreferencesKey("calendar_skip_news_talk")
        val calendarView = stringPreferencesKey("calendar_view")
        val calendarOkAction = stringPreferencesKey("calendar_ok_action")
        val calendarHideWatched = booleanPreferencesKey("calendar_hide_watched")
        val calendarSports = booleanPreferencesKey("calendar_sports")
        val calendarFollows = stringPreferencesKey("calendar_follows")
        val calendarHiddenShows = stringPreferencesKey("calendar_hidden_shows")
        /** Profiles kept matched ("1,3" per group): each group shares one copy of its Live TV choices. */
        val profileMatch = stringSetPreferencesKey("profile_match_groups")
        val calendarChannelPicks = stringPreferencesKey("calendar_channel_picks")
        /** "Fix match" picks for recordings and On Demand titles (JSON object), see TitleMatchFixes. */
        val titleMatchFixes = stringPreferencesKey("title_match_fixes")
        val recordingWatched = stringPreferencesKey("recording_watched")
        val calendarPlans = stringPreferencesKey("calendar_plans")
        val onDemandInStreams = booleanPreferencesKey("on_demand_in_streams")
        val onDemandStreamsPosition = stringPreferencesKey("on_demand_streams_position")
        val onDemandAutoPlay = booleanPreferencesKey("on_demand_auto_play")
        val onDemandPlayDirect = booleanPreferencesKey("on_demand_play_direct")
        val searchOrder = stringPreferencesKey("search_order")
        val searchPreview = booleanPreferencesKey("search_preview")
        val searchResultsView = stringPreferencesKey("search_results_view")
        val searchStartGuide = stringPreferencesKey("search_start_guide")
        val searchStartOnDemand = stringPreferencesKey("search_start_ondemand")
        val searchEverythingCatalog = stringPreferencesKey("search_everything_catalog")
        val onDemandAddonPosters = booleanPreferencesKey("on_demand_addon_posters")
        val groupPlaylistHeadings = booleanPreferencesKey("group_playlist_headings")
        /** This TV has had Group by Playlist turned on once (per TV, never synced). */
        val groupPlaylistTurnedOn = booleanPreferencesKey("group_playlist_turned_on_once")
        /** This TV has looked once for channels renamed before renames were followed (per TV). */
        val renamedChannelsChecked = booleanPreferencesKey("renamed_channels_checked")
        /** This TV only: ids of playlists and guides removed here, not yet passed on by sync. */
        val removedSources = stringSetPreferencesKey("removed_sources")
        val nameRemovals = stringPreferencesKey("name_removals")
        val cleanGroupNames = booleanPreferencesKey("clean_group_names")
        val cleanChannelNames = booleanPreferencesKey("clean_channel_names")
        val cleanVodGroupNames = booleanPreferencesKey("clean_vod_group_names")
        val developerTools = booleanPreferencesKey("developer_tools")
        val browseByChannelName = booleanPreferencesKey("browse_by_channel_name")
        val showPlaylistInInfo = booleanPreferencesKey("show_playlist_in_info")
        val showNowLine = booleanPreferencesKey("show_now_line")
        val modernInterface = booleanPreferencesKey("modern_interface")
        val modernMotion = stringPreferencesKey("modern_motion")
        val modernCardGradient = booleanPreferencesKey("modern_card_gradient")
        val modernFullBar = stringPreferencesKey("modern_full_bar")
        val modernFlags = booleanPreferencesKey("modern_flags")
        val modernSize = stringPreferencesKey("modern_size")
        val audioPassthrough = booleanPreferencesKey("audio_passthrough")
        val showPosters = booleanPreferencesKey("show_posters")
        val vodMergeDuplicates = booleanPreferencesKey("vod_merge_duplicates")
        val vodHideNonEnglish = booleanPreferencesKey("vod_hide_non_english")
        val homeRowPlaylistNames = booleanPreferencesKey("home_row_playlist_names")
        val vodDefaultSort = stringPreferencesKey("vod_default_sort")
        val recordingStorage = stringPreferencesKey("recording_storage")
        val recordingSpaceRule = stringPreferencesKey("recording_space_rule")
        val recordingKeepDays = intPreferencesKey("recording_keep_days")
        val showCommercialSkip = booleanPreferencesKey("show_commercial_skip")
        val detectCommercials = booleanPreferencesKey("detect_recording_commercials")
        val autoSkipCommercials = booleanPreferencesKey("auto_skip_commercials")
        val recordingOptimization = stringPreferencesKey("recording_optimization")
        val recordPre = intPreferencesKey("record_pre_minutes")
        val recordPost = intPreferencesKey("record_post_minutes")
        val vodSorts = stringPreferencesKey("vod_sorts")
        /** On Demand: the one playlist this profile shows there (none = every playlist). */
        val vodPlaylist = stringPreferencesKey("vod_playlist")
        /** On Demand: Tidy View on ("1") for this profile: Trending rows and Genres / Directors collections. */
        val vodTidy = stringPreferencesKey("vod_tidy")
        val homeRowEnabled = booleanPreferencesKey("home_row_enabled")
        val homeRowHiddenProfiles = stringSetPreferencesKey("home_row_hidden_profiles")
        val homeRowAboveContinueWatching = booleanPreferencesKey("home_row_above_cw")
        val homeRowSource = stringPreferencesKey("home_row_source")
        val homeRowTitle = stringPreferencesKey("home_row_title")
        val homeRowSort = stringPreferencesKey("home_row_sort")
        val homeRowLimit = intPreferencesKey("home_row_limit")
        val homeRowHidePlaceholders = booleanPreferencesKey("home_row_hide_placeholders")
        val homeRowOpensGuide = booleanPreferencesKey("home_row_opens_guide")
        val homeRowShowNext = booleanPreferencesKey("home_row_show_next")
        val homeRowCompact = booleanPreferencesKey("home_row_compact")
        val bufferSize = stringPreferencesKey("buffer_size")
        val adaptiveLiveBufferEnabled = booleanPreferencesKey("adaptive_live_buffer")
        val groupSort = stringPreferencesKey("group_sort")
        val timeshiftEnabled = booleanPreferencesKey("timeshift_enabled")
        val timeshiftMinutes = intPreferencesKey("timeshift_minutes")
        val rewindAlways = booleanPreferencesKey("rewind_always")
        val captionsByDefault = booleanPreferencesKey("captions_by_default")
        val subtitleSizePercent = intPreferencesKey("subtitle_size_percent")
        val subtitleVerticalOffsetPercent = intPreferencesKey("subtitle_vertical_offset_percent")
        val clockMode = stringPreferencesKey("clock_mode")
        val playlistAccounts = stringPreferencesKey("playlist_accounts")
        val clockPosition = stringPreferencesKey("clock_position")
        val clockSize = stringPreferencesKey("clock_size")
        val clockOpacity = intPreferencesKey("clock_opacity")
        val clockBackground = booleanPreferencesKey("clock_background")
        val panelBackground = stringPreferencesKey("panel_background")
        val guideInfoBackground = stringPreferencesKey("guide_info_background")
        val guideBackdrop = stringPreferencesKey("guide_backdrop")
        val recentInPanel = booleanPreferencesKey("recent_in_panel")
        val panelRow = stringPreferencesKey("panel_row")
        val panelRowLists = stringPreferencesKey("panel_row_lists")
        val panelRowLast = stringPreferencesKey("panel_row_last")
        val panelRowOpens = stringPreferencesKey("panel_row_opens")
        val backupGroupBy = stringPreferencesKey("backup_group_by")
        val backupSourceOrder = stringPreferencesKey("backup_source_order")
        val backupQualityOrder = stringPreferencesKey("backup_quality_order")
        val backupGroupOrder = stringPreferencesKey("backup_group_order")
        val simpleLiveTv = booleanPreferencesKey("simple_live_tv")
        val channelSurf = booleanPreferencesKey("channel_surf")
        val barHidden = stringPreferencesKey("bar_hidden")
        val guideInfoHidden = stringPreferencesKey("guide_info_hidden")
        val launcherRows = stringPreferencesKey("launcher_rows")
        val lockedGroups = stringSetPreferencesKey("locked_groups")
        val favoriteGroups = stringSetPreferencesKey("favorite_groups")
        // Favorites / your own groups you arranged by hand while Name or Number sort is on.
        val ownOrderLists = stringSetPreferencesKey("own_order_lists")
        val collapsedPlaylists = stringSetPreferencesKey("collapsed_playlists")
        val reminders = stringPreferencesKey("reminders")
        val channelQuality = stringPreferencesKey("channel_quality")
        val channelAudio = stringPreferencesKey("channel_audio")
        val channelCaptions = stringPreferencesKey("channel_captions")
        val vodHiddenCategories = stringSetPreferencesKey("vod_hidden_categories")
        /** On Demand Tidy View: parts switched off ("part:<id>") and genres / directors hidden (their folder ids). */
        val vodTidyHidden = stringSetPreferencesKey("vod_tidy_hidden")
        /** On Demand titles taken off Home's On Demand rows (their uids); they stay in On Demand. */
        val vodHiddenHome = stringSetPreferencesKey("vod_hidden_home")
        val vodGroupOrder = stringPreferencesKey("vod_group_order")
        val vodGroupNames = stringPreferencesKey("vod_group_names")
        val onDemandImports = stringPreferencesKey("on_demand_imports")
        val channelOrder = stringPreferencesKey("channel_order")
        val channelCopies = stringPreferencesKey("channel_copies")

        val hiddenChannels = stringSetPreferencesKey("hidden_channels")
        val hiddenGroups = stringSetPreferencesKey("hidden_groups")
        /** Playlists (their ids) a profile doesn't show; the playlists themselves stay shared. */
        val hiddenPlaylists = stringSetPreferencesKey("hidden_playlists")
        val favorites = stringPreferencesKey("favorites")
        val recent = stringPreferencesKey("recent")
        /** Recently watched channel -> the group it was opened from, as JSON. */
        val recentGroups = stringPreferencesKey("recent_groups")
        val lastChannel = stringPreferencesKey("last_channel")
        val previousChannel = stringPreferencesKey("previous_channel")
        val lastGroup = stringPreferencesKey("last_group")
        val channelNames = stringPreferencesKey("channel_names")
        val channelLogos = stringPreferencesKey("channel_logos")
        val channelNumbers = stringPreferencesKey("channel_numbers")
        val groupNames = stringPreferencesKey("group_names")
        val groupOrder = stringPreferencesKey("group_order")
        val customGroups = stringPreferencesKey("custom_groups")
        val epgOverrides = stringPreferencesKey("epg_overrides")
        /** Channel key → PictureShape name, for channels set away from Auto. */
        val pictureShapes = stringPreferencesKey("picture_shapes")
        /** Sports: settings and channel fixes (shared by every profile), as JSON. */
        val sports = stringPreferencesKey("sports")
        /**
         * Sports on or off (Settings → Menu & Features), kept per profile like the other menu
         * choices. The shared Sports settings above still carry the first profile's choice, so
         * older versions and sync keep working; a profile with no copy here follows that one.
         */
        val sportsInSidebar = booleanPreferencesKey("sports_in_sidebar")
        /** Sports: the teams, leagues and names you follow, and game reminders (per profile), as JSON. */
        val sportsMine = stringPreferencesKey("sports_mine")
        /** Live TV and Sports rows added to Nuvio's home screen (per profile), as JSON. */
        val homeRows = stringPreferencesKey("home_live_rows")
    }

    // ---------- Nuvio profiles ----------
    // Favorites, recents, hidden and arranged groups/channels, reminders and On Demand's hidden
    // categories and order are kept per Nuvio profile. Playlists, guides, settings, renames,
    // channel numbers, EPG choices and parental locks stay shared by every profile.
    // The first profile uses the original keys (so nothing moves for it); the others use the same
    // names with "_p<id>" on the end, the same way Nuvio names its own per-profile files.

    internal val currentProfile: Int get() = profileManager.activeProfileId.value
    internal val activeProfileId get() = profileManager.activeProfileId
    internal val activeProfileReady get() = profileManager.activeProfileReady

    private val personalStringKeys: List<Preferences.Key<String>> = listOf(
        Keys.favorites, Keys.recent, Keys.recentGroups, Keys.lastChannel, Keys.previousChannel, Keys.lastGroup,
        Keys.groupOrder, Keys.customGroups, Keys.channelOrder, Keys.channelCopies, Keys.reminders,
        Keys.vodGroupOrder, Keys.vodSorts, Keys.vodPlaylist, Keys.vodTidy, Keys.sportsMine, Keys.homeRows
    )
    private val personalSetKeys: List<Preferences.Key<Set<String>>> = listOf(
        Keys.hiddenChannels, Keys.hiddenGroups, Keys.vodHiddenCategories, Keys.favoriteGroups, Keys.ownOrderLists, Keys.hiddenPlaylists, Keys.vodTidyHidden,
        Keys.vodHiddenHome
    )

    /**
     * The Menu & Features choices (Settings → Menu & Features), kept per profile: which pages are
     * on, their order, the page the app opens on, and how the menu looks. The first profile keeps
     * the original keys; the others use "<key>_p<id>". Sports on/off is [Keys.sportsInSidebar].
     */
    private val menuBoolKeys: List<Preferences.Key<Boolean>> = listOf(
        Keys.showInSidebar, Keys.onDemandEnabled, Keys.onDemandInSidebar, Keys.recordingsInSidebar,
        Keys.calendarInMenu, Keys.sideMenuLine, Keys.sideMenuFit,
        Keys.videosEnabled, Keys.musicEnabled, Keys.musicWhileBrowsing, Keys.musicBackgroundPlay
    )
    // A newly created profile must opt in, even if the first profile uses these pages.
    private val optInPages = setOf(Keys.videosEnabled, Keys.musicEnabled)
    private val menuStringKeys: List<Preferences.Key<String>> = listOf(
        Keys.sideMenuOrder, Keys.openOn, Keys.sideMenuHidden
    )

    /**
     * Where profile [id] keeps [key]. A matched profile keeps its matched choices in its group's one
     * shared copy (under the group's lowest profile); its history and reminders stay its own.
     */
    @JvmName("myString")
    private fun my(key: Preferences.Key<String>, id: Int = currentProfile, g: MatchGroups = matchMemo): Preferences.Key<String> =
        stringPreferencesKey(com.nuvio.tv.settings.sharing.SharingLiveRouting.key(key.name,id,own(key,if(key.name in matchedKeyNames) g.owner(id) else id).name))

    @JvmName("mySet")
    private fun my(key: Preferences.Key<Set<String>>, id: Int = currentProfile, g: MatchGroups = matchMemo): Preferences.Key<Set<String>> =
        stringSetPreferencesKey(com.nuvio.tv.settings.sharing.SharingLiveRouting.key(key.name,id,own(key,if(key.name in matchedKeyNames) g.owner(id) else id).name))

    @JvmName("myBool")
    private fun my(key: Preferences.Key<Boolean>, id: Int = currentProfile, g: MatchGroups = matchMemo): Preferences.Key<Boolean> =
        booleanPreferencesKey(com.nuvio.tv.settings.sharing.SharingLiveRouting.key(key.name,id,own(key,if(key.name in matchedKeyNames) g.owner(id) else id).name))

    /** Profile [id]'s own copy of [key], whatever it is matched with. */
    @JvmName("ownString")
    private fun own(key: Preferences.Key<String>, id: Int): Preferences.Key<String> =
        if (id <= 1) key else stringPreferencesKey("${key.name}_p$id")

    @JvmName("ownSet")
    private fun own(key: Preferences.Key<Set<String>>, id: Int): Preferences.Key<Set<String>> =
        if (id <= 1) key else stringSetPreferencesKey("${key.name}_p$id")

    @JvmName("ownBool")
    private fun own(key: Preferences.Key<Boolean>, id: Int): Preferences.Key<Boolean> =
        if (id <= 1) key else booleanPreferencesKey("${key.name}_p$id")

    /** Groups of matched profiles. A profile in no group is its own owner. */
    private class MatchGroups(val groups: List<Set<Int>>) {
        fun groupOf(id: Int): Set<Int>? = groups.firstOrNull { id in it }
        fun owner(id: Int): Int = groupOf(id)?.minOrNull() ?: id
    }

    private val noMatches = MatchGroups(emptyList())
    private var matchMemoRaw: Set<String>? = null
    @Volatile private var matchMemo: MatchGroups = noMatches

    private fun decodeMatch(raw: Set<String>?): MatchGroups = MatchGroups(
        raw.orEmpty().mapNotNull { e ->
            e.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet().takeIf { it.size >= 2 }
        }
    )

    private fun groupsOf(p: Preferences): MatchGroups {
        val raw = p[Keys.profileMatch]
        synchronized(this) {
            if (raw == matchMemoRaw) return matchMemo
            val g = if (raw.isNullOrEmpty()) noMatches else decodeMatch(raw)
            matchMemoRaw = raw
            matchMemo = g
            return g
        }
    }

    private fun encodeMatch(groups: List<Set<Int>>): Set<String> =
        groups.filter { it.size >= 2 }.map { g -> g.sorted().joinToString(",") }.toSet()

    private fun seededKey(id: Int) = booleanPreferencesKey("profile_seeded_p$id")

    /** The menu choices were made per-profile later than the rest, so they have their own marker. */
    private fun menuSeededKey(id: Int) = booleanPreferencesKey("profile_menu_seeded_p$id")

    /** Sports on/off as the shared Sports settings say (the first profile's choice; on when never set). */
    private fun sportsFlagFromJson(raw: String?): Boolean =
        runCatching { JSONObject(raw ?: "{}").optBoolean("showInSidebar", true) }.getOrDefault(true)

    /** The shared Sports settings with their on/off set to [on] (everything else untouched). */
    private fun withSportsFlag(raw: String?, on: Boolean): String =
        runCatching { JSONObject(raw ?: "{}").put("showInSidebar", on).toString() }.getOrDefault(raw ?: "{}")

    /** Sports on/off for profile [id]: its own copy when it has one, else the shared choice. */
    private fun sportsFlagFor(p: Preferences, id: Int): Boolean =
        p[my(Keys.sportsInSidebar, id, groupsOf(p))] ?: sportsFlagFromJson(p[Keys.sports])
    private val SEEDED = Regex("""^profile_seeded_p(\d+)$""")

    /**
     * The stored data as profile [id] sees it: its own copies of the personal keys put in place
     * of the first profile's. A profile that hasn't been set up yet sees the first profile's.
     */
    private fun profileView(original: Preferences, id: Int): Preferences {
        val p=store.view(original,id)
        if (id <= 1) return p
        val g = groupsOf(p)
        val seeded = p[seededKey(id)] == true || g.groupOf(id) != null
        val m = p.toMutablePreferences()
        personalStringKeys.forEach { k ->
            val own = p[my(k, id, g)]
            if (own != null) m[k] = own else if (seeded) m.remove(k)
        }
        personalSetKeys.forEach { k ->
            val own = p[my(k, id, g)]
            if (own != null) m[k] = own else if (seeded) m.remove(k)
        }
        return m
    }

    /**
     * The first time a profile uses Live TV, it starts with a copy of the first profile's
     * favorites, hidden groups and so on; from then on each profile changes only its own.
     */
    private suspend fun seedProfile(id: Int) {
        if (id <= 1) return
        store.edit { p ->
            if (groupsOf(p).groupOf(id) != null) return@edit
            if (p[seededKey(id)] != true) {
                personalStringKeys.forEach { k -> if (p[my(k, id)] == null) p[k]?.let { p[my(k, id)] = it } }
                personalSetKeys.forEach { k -> if (p[my(k, id)] == null) p[k]?.let { p[my(k, id)] = it } }
                p[seededKey(id)] = true
            }
            // Menu & Features choices became per-profile later: profiles set up before that still
            // start from today's shared menu, so nobody's menu changes on update.
            if (p[menuSeededKey(id)] != true) {
                menuBoolKeys.filterNot { it in optInPages }.forEach { k -> if (p[own(k, id)] == null) p[k]?.let { p[own(k, id)] = it } }
                menuStringKeys.forEach { k -> if (p[own(k, id)] == null) p[k]?.let { p[own(k, id)] = it } }
                if (p[own(Keys.sportsInSidebar, id)] == null) p[own(Keys.sportsInSidebar, id)] = sportsFlagFromJson(p[Keys.sports])
                p[menuSeededKey(id)] = true
            }
        }
    }

    /** What "Copy Settings" carries from one profile to another (history and reminders stay). */
    private val copiedStringKeys: List<Preferences.Key<String>> = listOf(
        Keys.favorites, Keys.groupOrder, Keys.customGroups, Keys.channelOrder, Keys.channelCopies,
        Keys.vodGroupOrder, Keys.vodSorts, Keys.vodPlaylist, Keys.vodTidy, Keys.sportsMine, Keys.homeRows
    )
    private val copiedCalendarKeys: List<Preferences.Key<String>> = listOf(
        Keys.calendarFollows, Keys.calendarHiddenShows
    )

    /** The choices matched profiles share (one copy per group). */
    private val matchedKeyNames: Set<String> =
        (copiedStringKeys + copiedCalendarKeys + menuStringKeys).map { it.name }.toSet() +
            personalSetKeys.map { it.name } +
            (menuBoolKeys + Keys.sportsInSidebar).map { it.name }

    /**
     * Writes profile [from]'s Live TV choices (as [before] shows them to it) into profile [to]'s own
     * copy: favorites, custom groups, group and channel order, hidden groups and channels, On
     * Demand's order and hidden categories, Sports follows, Calendar shows and side-menu pages.
     */
    private fun writeChoices(p: MutablePreferences, before: Preferences, from: Int, to: Int) {
        val src = profileView(before, from)
        copiedStringKeys.forEach { k ->
            val v = src[k]
            if (v != null) p[own(k, to)] = v else p.remove(own(k, to))
        }
        personalSetKeys.forEach { k ->
            val v = src[k]
            if (v != null) p[own(k, to)] = v else p.remove(own(k, to))
        }
        copiedCalendarKeys.forEach { k ->
            val v = mineOrShared(before, k, from)
            if (v.isNotEmpty()) p[own(k, to)] = v else p.remove(own(k, to))
        }
        // The whole Menu & Features setup goes too: which pages are on, their order, the page
        // the app opens on, how the menu looks, and Sports on/off.
        val menuSrc = buildSettings(withMyMenu(before, from))
        p[own(Keys.showInSidebar, to)] = menuSrc.showInSidebar
        p[own(Keys.onDemandEnabled, to)] = menuSrc.onDemandEnabled
        p[own(Keys.onDemandInSidebar, to)] = menuSrc.onDemandInSidebar
        p[own(Keys.recordingsInSidebar, to)] = menuSrc.recordingsInSidebar
        p[own(Keys.calendarInMenu, to)] = menuSrc.calendarInMenu
        p[own(Keys.videosEnabled, to)] = menuSrc.videosEnabled
        p[own(Keys.musicEnabled, to)] = menuSrc.musicEnabled
        p[own(Keys.musicWhileBrowsing, to)] = menuSrc.musicWhileBrowsing
        p[own(Keys.musicBackgroundPlay, to)] = menuSrc.musicBackgroundPlay
        p[own(Keys.sideMenuLine, to)] = menuSrc.sideMenuLine
        p[own(Keys.sideMenuFit, to)] = menuSrc.sideMenuFit
        p[own(Keys.sideMenuOrder, to)] = menuSrc.sideMenuOrder
        p[own(Keys.openOn, to)] = menuSrc.openOn
        p[own(Keys.sideMenuHidden, to)] = menuSrc.sideMenuHidden
        p[own(Keys.sportsInSidebar, to)] = sportsFlagFor(before, from)
        if (to > 1) {
            p[seededKey(to)] = true
            p[menuSeededKey(to)] = true
        }
    }

    /** The Live TV home row shows for each of [targets] exactly when it shows for [sourceId]. */
    private fun followHomeRow(p: MutablePreferences, sourceId: Int, targets: Set<Int>) {
        val rowHidden = p[Keys.homeRowHiddenProfiles].orEmpty()
        val names = targets.map { it.toString() }.toSet()
        p[Keys.homeRowHiddenProfiles] =
            if (sourceId.toString() in rowHidden) rowHidden + names else rowHidden - names
    }

    /**
     * Profile [targetId] gets profile [sourceId]'s Live TV choices and home row, once. Watch history
     * and reminders are kept. Playlists, guides and settings are already shared by every profile.
     * A matched target changes its whole group's shared copy.
     */
    suspend fun copyProfileChoices(sourceId: Int, targetId: Int) {
        if (sourceId == targetId) return
        store.edit { p ->
            val before = p.toPreferences()
            val g = groupsOf(before)
            if (g.owner(sourceId) == g.owner(targetId)) return@edit
            writeChoices(p, before, sourceId, g.owner(targetId))
            followHomeRow(p, sourceId, g.groupOf(targetId) ?: setOf(targetId))
        }
    }

    /** Groups of profiles kept matched (each set has two or more profiles). */
    val profileMatchGroups: Flow<List<Set<Int>>> = store.data
        .map { groupsOf(it).groups }
        .distinctUntilChanged()

    /**
     * [targetId] takes [sourceId]'s Live TV choices and stays matched with it (and with anyone
     * either was already matched with) from now on. The group keeps one copy of its choices;
     * the other members' old copies are removed. History and reminders stay each profile's own.
     */
    suspend fun matchProfiles(sourceId: Int, targetId: Int) {
        if (sourceId == targetId) return
        store.edit { p ->
            val before = p.toPreferences()
            val g = groupsOf(before)
            val a = g.groupOf(sourceId) ?: setOf(sourceId)
            val b = g.groupOf(targetId) ?: setOf(targetId)
            val merged = a + b
            val owner = merged.min()
            writeChoices(p, before, sourceId, owner)
            (merged - owner).forEach { m ->
                (copiedStringKeys + copiedCalendarKeys + menuStringKeys).forEach { k -> p.remove(own(k, m)) }
                personalSetKeys.forEach { k -> p.remove(own(k, m)) }
                (menuBoolKeys + Keys.sportsInSidebar).forEach { k -> p.remove(own(k, m)) }
                if (m > 1) {
                    p[seededKey(m)] = true
                    p[menuSeededKey(m)] = true
                }
            }
            followHomeRow(p, sourceId, merged)
            p[Keys.profileMatch] = encodeMatch(g.groups.filterNot { it == a || it == b } + listOf(merged))
        }
    }

    /**
     * Profile [id] stops matching. With [keepCopy] it keeps a copy of the group's current choices
     * (nothing is lost); a deleted profile doesn't. The rest of the group stays matched.
     */
    suspend fun stopMatching(id: Int, keepCopy: Boolean = true) {
        store.edit { p ->
            val before = p.toPreferences()
            val g = groupsOf(before)
            val group = g.groupOf(id) ?: return@edit
            val owner = group.min()
            val rest = group - id
            if (rest.isNotEmpty()) {
                val newOwner = rest.min()
                if (newOwner != owner) writeChoices(p, before, owner, newOwner)
            }
            if (keepCopy && id != owner) writeChoices(p, before, owner, id)
            p[Keys.profileMatch] = encodeMatch(g.groups.filterNot { it == group } + listOf(rest))
        }
        // Not keeping a copy means the profile itself is going away: take its own copies out too.
        if (!keepCopy) forgetProfile(id)
    }

    /** Takes out everything kept for profile [id] alone (its own copies and set-up markers). */
    suspend fun forgetProfile(id: Int) {
        if (id <= 1) return
        rawStore.edit { p ->
            p.asMap().keys.filter {it.name.endsWith("_p$id")}.forEach {
                @Suppress("UNCHECKED_CAST")
                p.remove(it as Preferences.Key<Any>)
            }
            personalStringKeys.forEach { p.remove(own(it, id)) }
            personalSetKeys.forEach { p.remove(own(it, id)) }
            copiedCalendarKeys.forEach { p.remove(own(it, id)) }
            menuStringKeys.forEach { p.remove(own(it, id)) }
            menuBoolKeys.forEach { p.remove(own(it, id)) }
            p.remove(own(Keys.sportsInSidebar, id))
            p.remove(seededKey(id))
            p.remove(menuSeededKey(id))
        }
        com.nuvio.tv.livetv.startup.StartPage.forget(context, id)
    }

    init {
        // Read only when a report is copied or opened (after this object is fully set up).
        com.nuvio.tv.livetv.model.LiveTvLoadReport.settingsSource = {
            val profile = profileManager.activeProfile?.name?.takeIf { it.isNotBlank() }
                ?: "profile ${profileManager.activeProfileId.value}"
            com.nuvio.tv.livetv.player.Mpeg2Report.lines(context) +
            com.nuvio.tv.livetv.model.LiveTvLoadReport.describeSettings(
                profile, playlists.first(), userState.first(), settings.first()
            )
        }
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            runCatching { turnOnPlaylistGroupsOnce() }
        }
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            profileManager.activeProfileId.collect { id -> runCatching { seedProfile(id) } }
        }
        // What was opened with the PIN locks again on another profile or after a new PIN.
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            com.nuvio.tv.livetv.parental.ParentalControls.relockOnChange(
                kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id ->
                    id to p[Keys.parentalPin].orEmpty()
                }
            )
        }
        // Keeps the matched-profiles list current (it also arrives with a cloud restore).
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            runCatching { store.data.collect { groupsOf(it) } }
        }
    }

    /**
     * Group by Playlist, switched on once for everyone (people with several playlists kept asking
     * where it was): the first time this version starts on a TV. Turned off after that, it stays
     * off: this TV remembers it's been done (kept per TV, not synced) and never does it again.
     */
    private suspend fun turnOnPlaylistGroupsOnce() {
        if (deviceStore.data.first()[Keys.groupPlaylistTurnedOn] == true) return
        store.edit { it[Keys.groupPlaylistHeadings] = true }
        deviceStore.edit { it[Keys.groupPlaylistTurnedOn] = true }
    }

    /**
     * Each screen that watches these lists, settings or user data used to decode them again on
     * every save (every channel change saves). One saved copy is now decoded once and every
     * screen gets the same result; an unchanged result is handed back as the same object, so
     * each screen's "did it change" check is instant.
     */
    private class SnapshotMemo<T> {
        private var a: Any? = null
        private var b: Any? = null
        private var id = Int.MIN_VALUE
        private var has = false
        private var value: T? = null

        @Suppress("UNCHECKED_CAST")
        @Synchronized
        fun get(a: Any, b: Any?, id: Int, compute: () -> T): T {
            if (has && a === this.a && b === this.b && id == this.id) return value as T
            val fresh = compute()
            val result = if (has && fresh == value) value as T else fresh
            this.a = a; this.b = b; this.id = id; value = result; has = true
            return result
        }
    }

    private val playlistsMemo = SnapshotMemo<List<PlaylistSource>>()
    private val epgsMemo = SnapshotMemo<List<EpgSource>>()
    private val settingsMemo = SnapshotMemo<LiveTvSettings>()
    private val userStateMemo = SnapshotMemo<LiveUserState>()

    /** Remote layouts belong to this TV; explicit backups can carry them to a chosen device. */
    val rawRemoteButtons: Flow<String> = store.data.map { it[Keys.remoteButtons].orEmpty() }.distinctUntilChanged()

    suspend fun setRawRemoteButtons(raw: String) {
        com.nuvio.tv.remote.RemoteControlCodec.validate(raw)
        store.edit { if (raw.isEmpty()) it.remove(Keys.remoteButtons) else it[Keys.remoteButtons] = raw }
    }

    /** Reject an edit based on a layout replaced by an explicit backup restore. */
    suspend fun compareAndSetRawRemoteButtons(expectedRaw: String, raw: String): Boolean {
        com.nuvio.tv.remote.RemoteControlCodec.validate(raw)
        var updated = false
        store.edit { p ->
            updated = p[Keys.remoteButtons].orEmpty() == expectedRaw
            if (updated) {
                if (raw.isEmpty()) p.remove(Keys.remoteButtons) else p[Keys.remoteButtons] = raw
            }
        }
        return updated
    }

    /** The network folder for recordings as JSON: null when never set up here or synced, "" once removed. */
    val networkFolderJson: Flow<String?> = store.data.map { it[Keys.networkFolder] }.distinctUntilChanged()

    suspend fun setNetworkFolderJson(json: String) {
        store.edit { it[Keys.networkFolder] = json }
    }

    val playlists: Flow<List<PlaylistSource>> = store.data
        .map { p -> playlistsMemo.get(p, null, 0) { decodePlaylists(p[Keys.playlists]) } }
        .distinctUntilChanged()

    val epgSources: Flow<List<EpgSource>> = store.data
        .map { p -> epgsMemo.get(p, null, 0) { decodeEpgs(p[Keys.epgs]) } }
        .distinctUntilChanged()

    /**
     * The Menu & Features choices are per Nuvio profile. The first profile keeps the original keys.
     * A profile that hasn't made its own choice yet sees the first profile's, so nothing changes
     * for people who already set their menu up. Matched profiles share their group's one copy.
     */
    private fun withMyMenu(original: Preferences, id: Int): Preferences {
        val p=store.view(original,id)
        val g = groupsOf(p)
        var m: MutablePreferences? = null
        fun mut(): MutablePreferences = m ?: p.toMutablePreferences().also { m = it }
        menuBoolKeys.forEach { k ->
            val value = p[my(k, id, g)]
            if (value != null) mut()[k] = value
            else if (k in optInPages && p[k] == true) mut()[k] = false
        }
        menuStringKeys.forEach { k -> p[my(k, id, g)]?.let { mut()[k] = it } }
        return m ?: p
    }

    val settings: Flow<LiveTvSettings> = kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p0, id ->
        settingsMemo.get(p0, null, id) { buildSettings(withMyMenu(p0, id)) }
    }.distinctUntilChanged()
        // The Modern screens paint the picked background colour (Live TV display › Background) without each reading settings.
        .onEach { com.nuvio.tv.livetv.mui.Mui.backdrop = it.guideBackdrop; com.nuvio.tv.livetv.mui.Mui.use24h = it.use24HourClock }

    private fun buildSettings(p: Preferences): LiveTvSettings {
        val d = LiveTvSettings()
        return LiveTvSettings(
            showInSidebar = p[Keys.showInSidebar] ?: d.showInSidebar,
            showChannelNames = p[Keys.showNames] ?: d.showChannelNames,
            twoLineChannelNames = p[Keys.twoLineNames] ?: d.twoLineChannelNames,
            detailedGuideRows = p[Keys.detailedRows] ?: d.detailedGuideRows,
            showGuideFavoriteBadge = p[Keys.modernGuideFavoriteBadge] ?: d.showGuideFavoriteBadge,
            showGuideCatchupBadge = p[Keys.modernGuideCatchupBadge] ?: d.showGuideCatchupBadge,
            showChannelNumbers = p[Keys.showNumbers] ?: d.showChannelNumbers,
            markPlayingChannel = p[Keys.markPlaying] ?: d.markPlayingChannel,
            showChannelLogos = p[Keys.showLogos] ?: d.showChannelLogos,
            showPreview = p[Keys.showPreview] ?: d.showPreview,
            keepLiveOnHome = p[Keys.keepLiveOnHome] ?: d.keepLiveOnHome,
            previewHomeChannels = p[Keys.previewHomeChannels] ?: d.previewHomeChannels,
            muteHomePreview = p[Keys.muteHomePreview] ?: d.muteHomePreview,
            homePreviewMinutes = p[Keys.homePreviewMinutes] ?: d.homePreviewMinutes,
            showProgramDetails = p[Keys.showDetails] ?: d.showProgramDetails,
            showFavoritesGroup = p[Keys.showFavGroup] ?: d.showFavoritesGroup,
            showRecentGroup = p[Keys.showRecentGroup] ?: d.showRecentGroup,
            compactRows = p[Keys.compactRows] ?: d.compactRows,
            showProgramTimes = p[Keys.showProgramTimes] ?: d.showProgramTimes,
            guideTimeSlots = GuideTimeSlots.normalize(p[Keys.guideTimeSlots] ?: d.guideTimeSlots),
            guideRows = GuideRowCounts.normalize(p[Keys.guideRows] ?: d.guideRows),
            twoLineProgramTitles = p[Keys.twoLineProgramTitles] ?: d.twoLineProgramTitles,
            showEpisodeNumbers = p[Keys.showEpisodeNumbers] ?: d.showEpisodeNumbers,
            guideSize = p[Keys.guideSize] ?: d.guideSize,
            epgOffsetMinutes = p[Keys.epgOffset] ?: d.epgOffsetMinutes,
            reverseZap = p[Keys.reverseZap] ?: d.reverseZap,
            zapMode = p[Keys.zapMode]?.let { runCatching { ZapMode.valueOf(it) }.getOrNull() } ?: d.zapMode,
            autoPlayLastChannel = p[Keys.autoPlayLast] ?: d.autoPlayLastChannel,
            rememberLastGroup = p[Keys.rememberGroup] ?: d.rememberLastGroup,
            // Older settings only have the "Open on last group" switch: on = Last group, off = Default group.
            openGroup = p[Keys.openGroup]?.let { runCatching { OpenGroup.valueOf(it) }.getOrNull() }
                ?: if (p[Keys.rememberGroup] ?: d.rememberLastGroup) OpenGroup.LAST else OpenGroup.DEFAULT,
            openFullscreenOnSelect = p[Keys.fullscreenOnSelect] ?: d.openFullscreenOnSelect,
            infoBannerSeconds = p[Keys.bannerSeconds] ?: d.infoBannerSeconds,
            playlistRefreshHours = p[Keys.playlistRefresh] ?: d.playlistRefreshHours,
            epgRefreshHours = p[Keys.epgRefresh] ?: d.epgRefreshHours,
            epgPastHours = p[Keys.epgPast] ?: d.epgPastHours,
            epgFutureDays = p[Keys.epgFuture] ?: d.epgFutureDays,
            use24HourClock = p[Keys.clock24] ?: d.use24HourClock,
            autoReconnect = p[Keys.autoReconnect] ?: d.autoReconnect,
            autoBackupChannel = p[Keys.autoBackupChannel] ?: d.autoBackupChannel,
            hideStrayEntries = p[Keys.hideStrayEntries] ?: d.hideStrayEntries,
            catchupCache = p[Keys.catchupCache] ?: d.catchupCache,
            channelSort = p[Keys.channelSort]?.let { runCatching { ChannelSort.valueOf(it) }.getOrNull() } ?: d.channelSort,
            solidHighlight = p[Keys.solidHighlight] ?: d.solidHighlight,
            showInSearch = p[Keys.showInSearch] ?: d.showInSearch,
            guideSearchLive = p[Keys.guideSearchLive] ?: d.guideSearchLive,
            guideSearchCatalog = p[Keys.guideSearchCatalog] ?: d.guideSearchCatalog,
            guideSearchOnDemand = p[Keys.guideSearchOnDemand] ?: d.guideSearchOnDemand,
            onDemandSearchLive = p[Keys.vodSearchLive] ?: d.onDemandSearchLive,
            onDemandSearchCatalog = p[Keys.vodSearchCatalog] ?: d.onDemandSearchCatalog,
            onDemandSearchOnDemand = p[Keys.vodSearchOnDemand] ?: d.onDemandSearchOnDemand,
            showAllChannelsGroup = p[Keys.showAllGroup] ?: d.showAllChannelsGroup,
            resumeLastInPreview = p[Keys.resumeInPreview] ?: d.resumeLastInPreview,
            showGroupCounts = p[Keys.showGroupCounts] ?: d.showGroupCounts,
            groupIcons = p[Keys.groupIcons] ?: d.groupIcons,
            openLiveTvTab = p[Keys.openLiveTvTab] ?: d.openLiveTvTab,
            showDownloadButton = p[Keys.showDownloadButton] ?: d.showDownloadButton,
            smallHeader = p[Keys.smallHeader] ?: d.smallHeader,
            aspectMode = p[Keys.aspectMode] ?: d.aspectMode,
            groupDuplicateChannels = p[Keys.groupDuplicateChannels] ?: d.groupDuplicateChannels,
            guideFilterLanguage = p[Keys.guideFilterLanguage] ?: d.guideFilterLanguage,
            guideFilterIncludeUnknown = p[Keys.guideFilterIncludeUnknown] ?: d.guideFilterIncludeUnknown,
            guideFilterListings = p[Keys.guideFilterListings] ?: d.guideFilterListings,
            sequentialNumbers = p[Keys.sequentialNumbers] ?: d.sequentialNumbers,
            overlayMode = p[Keys.overlayMode] ?: d.overlayMode,
            overlayKeepOpen = p[Keys.overlayKeepOpen] ?: d.overlayKeepOpen,
            overlayShowDetails = p[Keys.overlayShowDetails] ?: d.overlayShowDetails,
            startOnLiveTv = p[Keys.startOnLiveTv] ?: d.startOnLiveTv,
            startPage = p[Keys.startPage] ?: d.startPage,
            openOn = p[Keys.openOn] ?: d.openOn,
            launcherCardShape = p[Keys.launcherCardShape] ?: d.launcherCardShape,
            logoSourcesOff = p[Keys.logoSourcesOff] ?: d.logoSourcesOff,
            catchupPreferHls = p[Keys.catchupPreferHls] ?: d.catchupPreferHls,
            catchupShiftMinutes = p[Keys.catchupShift] ?: d.catchupShiftMinutes,
            parentalPin = p[Keys.parentalPin] ?: d.parentalPin,
            lockAdultContent = p[Keys.lockAdultContent] ?: d.lockAdultContent,
            lockLogins = p[Keys.lockLogins] ?: d.lockLogins,
            showQualityBadges = p[Keys.showQualityBadges] ?: d.showQualityBadges,
            showFrameRate = p[Keys.showFrameRate] ?: d.showFrameRate,
            // Before the three choices it was on or off; on worked like "On start/stop".
            frameRateMode = p[Keys.frameRateMode] ?: if (p[Keys.matchFrameRate] == true) "START_STOP" else d.frameRateMode,
            onDemandInSidebar = p[Keys.onDemandInSidebar] ?: d.onDemandInSidebar,
            // Missing on older setups: On, so "off" from before becomes "Off the menu only" (stream list and Search come back).
            onDemandEnabled = p[Keys.onDemandEnabled] ?: d.onDemandEnabled,
            recordingsInSidebar = p[Keys.recordingsInSidebar] ?: d.recordingsInSidebar,
            sideMenuOrder = p[Keys.sideMenuOrder] ?: d.sideMenuOrder,
            sideMenuHidden = p[Keys.sideMenuHidden] ?: d.sideMenuHidden,
            calendarInMenu = p[Keys.calendarInMenu] ?: d.calendarInMenu,
            videosEnabled = p[Keys.videosEnabled] ?: d.videosEnabled,
            musicEnabled = p[Keys.musicEnabled] ?: d.musicEnabled,
            musicWhileBrowsing = p[Keys.musicWhileBrowsing] ?: d.musicWhileBrowsing,
            musicBackgroundPlay = p[Keys.musicBackgroundPlay] ?: d.musicBackgroundPlay,
            sideMenuLine = p[Keys.sideMenuLine] ?: d.sideMenuLine,
            sideMenuFit = p[Keys.sideMenuFit] ?: d.sideMenuFit,
            calendarUpcomingRow = p[Keys.calendarUpcomingRow] ?: d.calendarUpcomingRow,
            calendarNewEpisodeCards = p[Keys.calendarNewEpisodeCards] ?: d.calendarNewEpisodeCards,
            calendarHideSpoilers = p[Keys.calendarHideSpoilers] ?: d.calendarHideSpoilers,
            calendarCountry = p[Keys.calendarCountry] ?: d.calendarCountry,
            calendarSkipNewsTalk = p[Keys.calendarSkipNewsTalk] ?: d.calendarSkipNewsTalk,
            calendarView = p[Keys.calendarView] ?: d.calendarView,
            calendarOkAction = p[Keys.calendarOkAction] ?: d.calendarOkAction,
            calendarHideWatched = p[Keys.calendarHideWatched] ?: d.calendarHideWatched,
            calendarSports = p[Keys.calendarSports] ?: d.calendarSports,
            onDemandInStreams = p[Keys.onDemandInStreams] ?: d.onDemandInStreams,
            onDemandStreamsPosition = p[Keys.onDemandStreamsPosition] ?: d.onDemandStreamsPosition,
            onDemandAutoPlay = p[Keys.onDemandAutoPlay] ?: d.onDemandAutoPlay,
            onDemandPlayDirect = p[Keys.onDemandPlayDirect] ?: d.onDemandPlayDirect,
            searchOrder = p[Keys.searchOrder] ?: d.searchOrder,
            searchPreview = p[Keys.searchPreview] ?: d.searchPreview,
            searchResultsView = p[Keys.searchResultsView] ?: d.searchResultsView,
            searchStartGuide = p[Keys.searchStartGuide] ?: d.searchStartGuide,
            searchStartOnDemand = p[Keys.searchStartOnDemand] ?: d.searchStartOnDemand,
            searchEverythingCatalog = p[Keys.searchEverythingCatalog] ?: d.searchEverythingCatalog,
            onDemandAddonPosters = p[Keys.onDemandAddonPosters] ?: d.onDemandAddonPosters,
            groupPlaylistHeadings = p[Keys.groupPlaylistHeadings] ?: d.groupPlaylistHeadings,
            nameRemovals = p[Keys.nameRemovals] ?: d.nameRemovals,
            cleanGroupNames = p[Keys.cleanGroupNames] ?: d.cleanGroupNames,
            cleanChannelNames = p[Keys.cleanChannelNames] ?: d.cleanChannelNames,
            cleanVodGroupNames = p[Keys.cleanVodGroupNames] ?: d.cleanVodGroupNames,
            developerTools = p[Keys.developerTools] ?: d.developerTools,
            browseByChannelName = p[Keys.browseByChannelName] ?: d.browseByChannelName,
            showPlaylistInInfo = p[Keys.showPlaylistInInfo] ?: d.showPlaylistInInfo,
            showNowLine = p[Keys.showNowLine] ?: d.showNowLine,
            modernInterface = p[Keys.modernInterface] ?: d.modernInterface,
            modernMotion = p[Keys.modernMotion] ?: d.modernMotion,
            modernCardGradient = p[Keys.modernCardGradient] ?: d.modernCardGradient,
            modernFullBar = p[Keys.modernFullBar] ?: d.modernFullBar,
            modernFlags = p[Keys.modernFlags] ?: d.modernFlags,
            // Guide Size was replaced by Interface size: a TV that never picked an Interface size
            // keeps the size it had picked for the guide.
            modernSize = p[Keys.modernSize] ?: when (p[Keys.guideSize]?.ifBlank { null } ?: if (p[Keys.compactRows] == true) "COMPACT" else "") {
                "COMPACT" -> "compact"
                "LARGE" -> "large"
                "XLARGE" -> "xlarge"
                else -> d.modernSize
            },
            audioPassthrough = p[Keys.audioPassthrough] ?: d.audioPassthrough,
            showPosters = p[Keys.showPosters] ?: d.showPosters,
            vodMergeDuplicates = p[Keys.vodMergeDuplicates] ?: d.vodMergeDuplicates,
            vodHideNonEnglish = p[Keys.vodHideNonEnglish] ?: d.vodHideNonEnglish,
            homeRowPlaylistNames = p[Keys.homeRowPlaylistNames] ?: d.homeRowPlaylistNames,
            vodDefaultSort = p[Keys.vodDefaultSort] ?: d.vodDefaultSort,
            recordingStorage = p[Keys.recordingStorage] ?: d.recordingStorage,
            recordingSpaceRule = p[Keys.recordingSpaceRule] ?: d.recordingSpaceRule,
            recordingKeepDays = p[Keys.recordingKeepDays] ?: d.recordingKeepDays,
            showCommercialSkip = p[Keys.showCommercialSkip] ?: d.showCommercialSkip,
            detectCommercials = p[Keys.detectCommercials] ?: d.detectCommercials,
            autoSkipCommercials = p[Keys.autoSkipCommercials] ?: d.autoSkipCommercials,
            recordingOptimization = p[Keys.recordingOptimization]?.takeIf { it == "HEVC" } ?: "OFF",
            recordPreMinutes = p[Keys.recordPre] ?: d.recordPreMinutes,
            recordPostMinutes = p[Keys.recordPost] ?: d.recordPostMinutes,
            // The row used to be on/off for the whole app. Turned off before (with no per-profile
            // choice saved yet): that was done from the main profile, so it stays off there only.
            homeRowEnabled = true,
            homeRowHiddenProfiles = p[Keys.homeRowHiddenProfiles]?.mapNotNull { it.toIntOrNull() }?.toSet()
                ?: if (p[Keys.homeRowEnabled] == false) setOf(1) else emptySet(),
            homeRowAboveContinueWatching = p[Keys.homeRowAboveContinueWatching] ?: d.homeRowAboveContinueWatching,
            homeRowSource = p[Keys.homeRowSource] ?: d.homeRowSource,
            homeRowTitle = p[Keys.homeRowTitle] ?: d.homeRowTitle,
            homeRowSort = p[Keys.homeRowSort] ?: d.homeRowSort,
            homeRowLimit = p[Keys.homeRowLimit] ?: d.homeRowLimit,
            homeRowHidePlaceholders = p[Keys.homeRowHidePlaceholders] ?: d.homeRowHidePlaceholders,
            homeRowOpensGuide = p[Keys.homeRowOpensGuide] ?: d.homeRowOpensGuide,
            homeRowShowNext = p[Keys.homeRowShowNext] ?: d.homeRowShowNext,
            homeRowCompact = p[Keys.homeRowCompact] ?: d.homeRowCompact,
            bufferSize = p[Keys.bufferSize] ?: d.bufferSize,
            adaptiveLiveBufferEnabled = p[Keys.adaptiveLiveBufferEnabled] ?: d.adaptiveLiveBufferEnabled,
            groupSort = p[Keys.groupSort] ?: d.groupSort,
            timeshiftEnabled = p[Keys.timeshiftEnabled] ?: d.timeshiftEnabled,
            timeshiftMinutes = p[Keys.timeshiftMinutes] ?: d.timeshiftMinutes,
            rewindAlways = p[Keys.rewindAlways] ?: d.rewindAlways,
            captionsByDefault = p[Keys.captionsByDefault] ?: d.captionsByDefault,
            subtitleAppearance = LiveSubtitleAppearance(
                sizePercent = p[Keys.subtitleSizePercent] ?: d.subtitleAppearance.sizePercent,
                verticalOffsetPercent = p[Keys.subtitleVerticalOffsetPercent] ?: d.subtitleAppearance.verticalOffsetPercent
            ).clamped(),
            clockMode = p[Keys.clockMode] ?: d.clockMode,
            clockPosition = p[Keys.clockPosition] ?: d.clockPosition,
            clockSize = p[Keys.clockSize] ?: d.clockSize,
            clockOpacity = p[Keys.clockOpacity] ?: d.clockOpacity,
            clockBackground = p[Keys.clockBackground] ?: d.clockBackground,
            panelBackground = p[Keys.panelBackground] ?: d.panelBackground,
            guideInfoBackground = p[Keys.guideInfoBackground] ?: d.guideInfoBackground,
            guideBackdrop = p[Keys.guideBackdrop] ?: d.guideBackdrop,
            recentInPanel = p[Keys.recentInPanel] ?: d.recentInPanel,
            // Before the choice existed it was an on / off switch for Recent.
            panelRow = p[Keys.panelRow] ?: if (p[Keys.recentInPanel] == false) "OFF" else d.panelRow,
            panelRowLists = p[Keys.panelRowLists] ?: d.panelRowLists,
            panelRowLast = p[Keys.panelRowLast] ?: d.panelRowLast,
            panelRowOpens = p[Keys.panelRowOpens] ?: d.panelRowOpens,
            backupGroupBy = p[Keys.backupGroupBy] ?: d.backupGroupBy,
            backupSourceOrder = p[Keys.backupSourceOrder] ?: d.backupSourceOrder,
            backupQualityOrder = p[Keys.backupQualityOrder] ?: d.backupQualityOrder,
            backupGroupOrder = p[Keys.backupGroupOrder] ?: d.backupGroupOrder,
            simpleLiveTv = p[Keys.simpleLiveTv] ?: d.simpleLiveTv,
            channelSurf = p[Keys.channelSurf] ?: d.channelSurf,
            barHidden = p[Keys.barHidden] ?: d.barHidden,
            guideInfoHidden = p[Keys.guideInfoHidden] ?: d.guideInfoHidden,
            launcherRows = p[Keys.launcherRows] ?: d.launcherRows,
            showImportProgress = p[Keys.showImportProgress] ?: d.showImportProgress
        )
    }

    /**
     * Channels and groups hidden in every profile that uses Live TV. No one sees them, so the
     * guide doesn't store their listings (big providers' hidden groups made the guide database
     * many times bigger than what anyone looks at).
     */
    val hiddenEverywhere: Flow<HiddenEverywhere> = store.data.map { p ->
        val ids = listOf(1) + p.asMap().keys.mapNotNull { k ->
            SEEDED.find(k.name)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { runCatching { p[booleanPreferencesKey(k.name)] }.getOrNull() == true }
        }
        HiddenEverywhere(ids.distinct().map { id ->
            val v = profileView(p, id)
            val hiddenGroups = v[Keys.hiddenGroups] ?: emptySet()
            // Channels this profile still shows somewhere else: in Favorites, in a group of its
            // own, or copied into another group. Their own group being hidden doesn't hide them.
            // Kept by the original channel's tag: listings are stored per original channel.
            val kept = HashSet<String>()
            decodeStringList(v[Keys.favorites]).forEach { kept += ChannelPlacement.baseKeyOf(it) }
            decodeCustomGroups(v[Keys.customGroups]).forEach { g ->
                if (g.id !in hiddenGroups) g.channelKeys.forEach { kept += ChannelPlacement.baseKeyOf(it) }
            }
            decodeListMap(v[Keys.channelCopies]).forEach { (groupId, keys) ->
                if (groupId !in hiddenGroups) keys.forEach { kept += ChannelPlacement.baseKeyOf(it) }
            }
            HiddenView(v[Keys.hiddenChannels] ?: emptySet(), hiddenGroups, kept)
        })
    }.distinctUntilChanged()

    suspend fun currentHiddenEverywhere(): HiddenEverywhere = hiddenEverywhere.first()

    /**
     * Older phone versions named a playlist's built-in guide differently from the TV, so a channel
     * matched to it by hand there (and synced here) pointed at a guide this TV didn't know. Old
     * name -> this TV's name, filled in by the repository from the current built-in guides.
     */
    private val guideIdAliases = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())

    fun setGuideIdAliases(aliases: Map<String, String>) { guideIdAliases.value = aliases }

    private fun LiveUserState.withGuideAliases(aliases: Map<String, String>): LiveUserState {
        if (aliases.isEmpty() || epgOverrides.values.none { it.sourceId in aliases }) return this
        return copy(epgOverrides = epgOverrides.mapValues { (_, a) -> aliases[a.sourceId]?.let { a.copy(sourceId = it) } ?: a })
    }

    val userState: Flow<LiveUserState> = kotlinx.coroutines.flow.combine(store.data, deviceStore.data, profileManager.activeProfileId, guideIdAliases) { p0, d, id, aliases ->
        userStateMemo.get(p0, d, id) { buildUserState(profileView(p0, id), d) }.withGuideAliases(aliases)
    // Read off the main thread: this runs on every settings change, and on a slow box with
    // memory nearly full it used to hold up the screen until Android closed the app.
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    private fun buildUserState(p: Preferences, d: Preferences): LiveUserState =
        LiveUserState(
            hiddenChannels = p[Keys.hiddenChannels] ?: emptySet(),
            hiddenGroups = p[Keys.hiddenGroups] ?: emptySet(),
            hiddenPlaylists = p[Keys.hiddenPlaylists] ?: emptySet(),
            favorites = decodeStringList(p[Keys.favorites]),
            recent = decodeStringList(p[Keys.recent]),
            recentGroups = decodeStringMap(p[Keys.recentGroups]),
            lastChannelKey = p[Keys.lastChannel],
            previousChannelKey = p[Keys.previousChannel],
            // Older versions could remember Search without its query. Use the normal opening group instead.
            lastGroupId = p[Keys.lastGroup]?.takeUnless { it == ChannelGroup.SEARCH },
            channelNames = decodeStringMap(p[Keys.channelNames]),
            channelLogos = decodeStringMap(p[Keys.channelLogos]),
            channelNumbers = decodeStringMap(p[Keys.channelNumbers]).mapNotNull { (k, v) -> v.toIntOrNull()?.let { k to it } }.toMap(),
            groupNames = decodeStringMap(p[Keys.groupNames]),
            groupOrder = decodeStringList(p[Keys.groupOrder]),
            customGroups = decodeCustomGroups(p[Keys.customGroups]),
            epgOverrides = decodeStringMap(p[Keys.epgOverrides]).mapNotNull { (k, v) ->
                val parts = v.split(EPG_SEP, limit = 2)
                if (parts.size == 2) k to com.nuvio.tv.livetv.model.EpgAssignment(parts[0], parts[1]) else null
            }.toMap(),
            channelOrder = decodeListMap(p[Keys.channelOrder]),
            channelCopies = decodeListMap(p[Keys.channelCopies]),
            lockedGroups = p[Keys.lockedGroups] ?: emptySet(),
            favoriteGroups = p[Keys.favoriteGroups] ?: emptySet(),
            ownOrderLists = p[Keys.ownOrderLists] ?: emptySet(),
            reminders = decodeReminders(p[Keys.reminders]),
            channelQuality = decodeStringMap(d[Keys.channelQuality] ?: p[Keys.channelQuality]),
            channelAudio = decodeStringMap(p[Keys.channelAudio]),
            channelCaptions = decodeStringMap(p[Keys.channelCaptions]),
            vodHiddenCategories = p[Keys.vodHiddenCategories] ?: emptySet(),
            vodGroupOrder = decodeStringList(p[Keys.vodGroupOrder]),
            vodGroupNames = decodeStringMap(p[Keys.vodGroupNames]),
            vodSorts = decodeStringMap(p[Keys.vodSorts]),
            vodPlaylist = p[Keys.vodPlaylist]?.takeIf { it.isNotBlank() },
            vodTidy = p[Keys.vodTidy] == "1",
            vodTidyHidden = p[Keys.vodTidyHidden] ?: emptySet(),
            vodHiddenHome = p[Keys.vodHiddenHome] ?: emptySet()
        )

    suspend fun currentPlaylists(): List<PlaylistSource> = playlists.first()
    suspend fun currentEpgSources(): List<EpgSource> = epgSources.first()
    suspend fun currentSettings(): LiveTvSettings = settings.first()

    // ---------- sources ----------

    suspend fun updatePlaylists(transform: (List<PlaylistSource>) -> List<PlaylistSource>) = sourceMutations.withLock {
        var removed = emptySet<String>()
        store.edit { p ->
            val before = decodePlaylists(p[Keys.playlists])
            val after = transform(before)
            removed = before.map { it.id }.toSet() - after.map { it.id }.toSet()
            p[Keys.playlists] = encodePlaylists(after)
        }
        noteRemovedSources(removed)
    }

    suspend fun updateEpgSources(transform: (List<EpgSource>) -> List<EpgSource>) = sourceMutations.withLock {
        var removed = emptySet<String>()
        store.edit { p ->
            val before = decodeEpgs(p[Keys.epgs])
            val after = transform(before)
            removed = before.map { it.id }.toSet() - after.map { it.id }.toSet()
            p[Keys.epgs] = encodeEpgs(after)
        }
        noteRemovedSources(removed)
    }

    /**
     * The old Guide Time Shift and Catch-Up Time Shift (one value for everything) moved onto each
     * playlist and guide source, which now have their own. A source that already has its own
     * shift keeps it. Then the old values go back to 0, so nothing is moved twice. Runs whenever
     * an old value is found: after updating, and after a setup from an older version is synced
     * or restored. Returns whether anything changed.
     */
    suspend fun moveTimeShiftsToSources(): Boolean = sourceMutations.withLock {
        var moved = false
        store.edit { p -> moved = moveTimeShifts(p) }
        moved
    }

    private fun moveTimeShifts(p: androidx.datastore.preferences.core.MutablePreferences): Boolean {
        val guide = p[Keys.epgOffset] ?: 0
        val catchup = p[Keys.catchupShift] ?: 0
        if (guide == 0 && catchup == 0) return false
        val playlists = decodePlaylists(p[Keys.playlists])
        if (playlists.isNotEmpty()) {
            p[Keys.playlists] = encodePlaylists(playlists.map {
                it.copy(
                    guideShiftMinutes = if (it.guideShiftMinutes == 0) guide else it.guideShiftMinutes,
                    catchupShiftMinutes = if (it.catchupShiftMinutes == 0) catchup else it.catchupShiftMinutes
                )
            })
        }
        val epgs = decodeEpgs(p[Keys.epgs])
        if (epgs.isNotEmpty() && guide != 0) {
            p[Keys.epgs] = encodeEpgs(epgs.map { if (it.shiftMinutes == 0) it.copy(shiftMinutes = guide) else it })
        }
        p[Keys.epgOffset] = 0
        p[Keys.catchupShift] = 0
        return true
    }

    // Playlists and guides removed on this TV (by you), until Google Drive sync has passed that on.
    // Sync only takes a source out of the saved copy when it's listed here, so a TV that simply
    // never had a playlist (or lost it) can't delete it from your other TVs.
    private suspend fun noteRemovedSources(ids: Set<String>) {
        val clean = ids.filter { it.isNotBlank() }
        if (clean.isEmpty()) return
        deviceStore.edit { it[Keys.removedSources] = (it[Keys.removedSources] ?: emptySet()) + clean }
    }

    suspend fun removedSourceIds(): Set<String> = deviceStore.data.first()[Keys.removedSources] ?: emptySet()

    suspend fun forgetRemovedSources(ids: Set<String>) {
        if (ids.isEmpty()) return
        deviceStore.edit { it[Keys.removedSources] = (it[Keys.removedSources] ?: emptySet()) - ids }
    }

    // ---------- calendar (synced with the rest of Live TV's settings) ----------

    // Each Nuvio profile has its own followed and hidden shows, and a profile starts with none.
    // The first profile keeps the original keys; the others use the same names with "_p<id>".
    private fun mineOrShared(p: Preferences, key: Preferences.Key<String>, id: Int): String =
        p[my(key, id, groupsOf(p))] ?: ""

    private suspend fun editMine(key: Preferences.Key<String>, transform: (String) -> String) {
        val me = currentProfile
        store.edit { it[my(key, me)] = transform(mineOrShared(it, key, me)) }
    }

    /** Shows whose bell is rung (this profile's): a JSON list (see CalendarFollow). */
    val calendarFollows: Flow<String> = kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id ->
        mineOrShared(p, Keys.calendarFollows, id)
    }.distinctUntilChanged()

    suspend fun editCalendarFollows(transform: (String) -> String) = editMine(Keys.calendarFollows, transform)

    /** Shows hidden from this profile's Calendar: a JSON list of { id, name }. */
    val calendarHiddenShows: Flow<String> = kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id ->
        mineOrShared(p, Keys.calendarHiddenShows, id)
    }.distinctUntilChanged()

    suspend fun editCalendarHiddenShows(transform: (String) -> String) = editMine(Keys.calendarHiddenShows, transform)

    /** The channel picked for each network ("Always use the channel I pick for FX"): a JSON object. */
    val calendarChannelPicks: Flow<String> = store.data.map { it[Keys.calendarChannelPicks] ?: "" }.distinctUntilChanged()

    suspend fun editCalendarChannelPicks(transform: (String) -> String) {
        store.edit { it[Keys.calendarChannelPicks] = transform(it[Keys.calendarChannelPicks] ?: "") }
    }

    /** "Fix match": the title picked by hand for a recorded show or an On Demand title (JSON object). */
    val titleMatchFixes: Flow<String> = store.data.map { it[Keys.titleMatchFixes] ?: "" }.distinctUntilChanged()

    suspend fun editTitleMatchFixes(transform: (String) -> String) {
        store.edit { it[Keys.titleMatchFixes] = transform(it[Keys.titleMatchFixes] ?: "") }
    }

    /** Where you'd got to in each recording (JSON object), kept the same on every TV and phone by account sync. */
    val recordingWatched: Flow<String> = store.data.map { it[Keys.recordingWatched] ?: "" }.distinctUntilChanged()

    suspend fun editRecordingWatched(transform: (String) -> String) {
        store.edit {
            val before = it[Keys.recordingWatched] ?: ""
            val after = transform(before)
            if (after != before) it[Keys.recordingWatched] = after
        }
    }

    /** The Calendar's Live TV plans ("record when it's in my guide", "record every new episode"), as JSON. */
    val calendarPlans: Flow<String> = store.data.map { it[Keys.calendarPlans] ?: "" }.distinctUntilChanged()

    suspend fun editCalendarPlans(transform: (String) -> String) {
        store.edit { it[Keys.calendarPlans] = transform(it[Keys.calendarPlans] ?: "") }
    }

    // ---------- settings ----------

    internal val guideChannelFilters = store.data.map { readGuideChannelFilters(it) }.distinctUntilChanged()

    internal suspend fun editGuideChannelFilters(transform: (GuideChannelFilters) -> GuideChannelFilters) {
        store.edit { values ->
            val before = readGuideChannelFilters(values)
            val after = transform(before)
            if (after.language != before.language) values[Keys.guideFilterLanguage] = after.language
            if (after.includeUnknown != before.includeUnknown) values[Keys.guideFilterIncludeUnknown] = after.includeUnknown
            if (after.listings != before.listings) values[Keys.guideFilterListings] = after.listings.name
        }
    }

    private fun readGuideChannelFilters(values: Preferences) = GuideChannelFilters(
        language = values[Keys.guideFilterLanguage].orEmpty(),
        includeUnknown = values[Keys.guideFilterIncludeUnknown] ?: true,
        listings = GuideListings.entries.firstOrNull { it.name == values[Keys.guideFilterListings] } ?: GuideListings.ALL,
    )

    internal suspend fun toggleModernGuideFavoriteBadge() {
        store.edit { it[Keys.modernGuideFavoriteBadge] = !(it[Keys.modernGuideFavoriteBadge] ?: true) }
    }

    internal suspend fun toggleModernGuideCatchupBadge() {
        store.edit { it[Keys.modernGuideCatchupBadge] = !(it[Keys.modernGuideCatchupBadge] ?: true) }
    }

    suspend fun updateSettings(transform: (LiveTvSettings) -> LiveTvSettings) {
        store.edit { p ->
            val previous = buildSettings(withMyMenu(p, currentProfile))
            val next = transform(previous)
            // A first compression edit must not materialize portable defaults and trigger sync.
            if (previous.recordingOptimization != next.recordingOptimization &&
                previous.copy(recordingOptimization = next.recordingOptimization) == next) {
                p[Keys.recordingOptimization] = if (next.recordingOptimization == "HEVC") "HEVC" else "OFF"
            } else writeSettings(p, next)
        }
    }

    private fun writeSettings(p: MutablePreferences, s: LiveTvSettings) {
        // Menu & Features choices belong to the profile in use (matched profiles: their group's
        // one copy). Every other setting stays shared, exactly as before. A menu choice is only
        // written to a profile's own copy when it changed, so saving some other setting never
        // freezes today's menu into that profile or touches another profile's menu.
        val menuOwner = groupsOf(p).owner(currentProfile)
        val seenMenu = buildSettings(withMyMenu(p.toPreferences(), currentProfile))
        fun putMenuBool(k: Preferences.Key<Boolean>, v: Boolean, seen: Boolean) {
            if (menuOwner <= 1) p[k] = v else if (v != seen) p[own(k, menuOwner)] = v
        }
        fun putMenuString(k: Preferences.Key<String>, v: String, seen: String) {
            if (menuOwner <= 1) p[k] = v else if (v != seen) p[own(k, menuOwner)] = v
        }
        putMenuBool(Keys.showInSidebar, s.showInSidebar, seenMenu.showInSidebar)
        p[Keys.showNames] = s.showChannelNames
        p[Keys.twoLineNames] = s.twoLineChannelNames
        p[Keys.detailedRows] = s.detailedGuideRows
        if (s.showGuideFavoriteBadge != seenMenu.showGuideFavoriteBadge) {
            p[Keys.modernGuideFavoriteBadge] = s.showGuideFavoriteBadge
        }

        if (s.showGuideCatchupBadge != seenMenu.showGuideCatchupBadge) {
            p[Keys.modernGuideCatchupBadge] = s.showGuideCatchupBadge
        }
        p[Keys.showNumbers] = s.showChannelNumbers
        p[Keys.markPlaying] = s.markPlayingChannel
        p[Keys.showLogos] = s.showChannelLogos
        p[Keys.showPreview] = s.showPreview
        p[Keys.keepLiveOnHome] = s.keepLiveOnHome
        p[Keys.previewHomeChannels] = s.previewHomeChannels
        p[Keys.muteHomePreview] = s.muteHomePreview
        p[Keys.homePreviewMinutes] = s.homePreviewMinutes
        p[Keys.showDetails] = s.showProgramDetails
        p[Keys.showFavGroup] = s.showFavoritesGroup
        p[Keys.showRecentGroup] = s.showRecentGroup
        p[Keys.compactRows] = s.compactRows
        p[Keys.showProgramTimes] = s.showProgramTimes
        p[Keys.guideTimeSlots] = GuideTimeSlots.normalize(s.guideTimeSlots)
        p[Keys.guideRows] = GuideRowCounts.normalize(s.guideRows)
        p[Keys.twoLineProgramTitles] = s.twoLineProgramTitles
        p[Keys.showEpisodeNumbers] = s.showEpisodeNumbers
        p[Keys.guideSize] = s.guideSize
        p[Keys.epgOffset] = s.epgOffsetMinutes
        p[Keys.reverseZap] = s.reverseZap
        p[Keys.zapMode] = s.zapMode.name
        p[Keys.autoPlayLast] = s.autoPlayLastChannel
        p[Keys.rememberGroup] = s.openGroup == OpenGroup.LAST
        p[Keys.openGroup] = s.openGroup.name
        p[Keys.fullscreenOnSelect] = s.openFullscreenOnSelect
        p[Keys.bannerSeconds] = s.infoBannerSeconds
        p[Keys.playlistRefresh] = s.playlistRefreshHours
        p[Keys.epgRefresh] = s.epgRefreshHours
        p[Keys.epgPast] = s.epgPastHours
        p[Keys.epgFuture] = s.epgFutureDays
        p[Keys.clock24] = s.use24HourClock
        p[Keys.autoReconnect] = s.autoReconnect
        p[Keys.autoBackupChannel] = s.autoBackupChannel
        p[Keys.hideStrayEntries] = s.hideStrayEntries
        p[Keys.catchupCache] = s.catchupCache
        p[Keys.channelSort] = s.channelSort.name
        p[Keys.solidHighlight] = s.solidHighlight
        p[Keys.showInSearch] = s.showInSearch
        p[Keys.guideSearchLive] = s.guideSearchLive
        p[Keys.guideSearchCatalog] = s.guideSearchCatalog
        p[Keys.guideSearchOnDemand] = s.guideSearchOnDemand
        p[Keys.vodSearchLive] = s.onDemandSearchLive
        p[Keys.vodSearchCatalog] = s.onDemandSearchCatalog
        p[Keys.vodSearchOnDemand] = s.onDemandSearchOnDemand
        p[Keys.showAllGroup] = s.showAllChannelsGroup
        p[Keys.resumeInPreview] = s.resumeLastInPreview
        p[Keys.showGroupCounts] = s.showGroupCounts
        p[Keys.groupIcons] = s.groupIcons
        p[Keys.openLiveTvTab] = s.openLiveTvTab
        p[Keys.showDownloadButton] = s.showDownloadButton
        p[Keys.smallHeader] = s.smallHeader
        p[Keys.aspectMode] = s.aspectMode
        p[Keys.groupDuplicateChannels] = s.groupDuplicateChannels
        p[Keys.guideFilterLanguage] = s.guideFilterLanguage
        p[Keys.guideFilterIncludeUnknown] = s.guideFilterIncludeUnknown
        p[Keys.guideFilterListings] = s.guideFilterListings
        p[Keys.sequentialNumbers] = s.sequentialNumbers
        p[Keys.overlayMode] = s.overlayMode
        p[Keys.overlayKeepOpen] = s.overlayKeepOpen
        p[Keys.overlayShowDetails] = s.overlayShowDetails
        p[Keys.startOnLiveTv] = s.startOnLiveTv
        p[Keys.startPage] = s.startPage
        putMenuString(Keys.openOn, s.openOn, seenMenu.openOn)
        p[Keys.launcherCardShape] = s.launcherCardShape
        p[Keys.logoSourcesOff] = s.logoSourcesOff
        p[Keys.catchupPreferHls] = s.catchupPreferHls
        p[Keys.catchupShift] = s.catchupShiftMinutes
        p[Keys.parentalPin] = s.parentalPin
        p[Keys.lockAdultContent] = s.lockAdultContent
        p[Keys.lockLogins] = s.lockLogins
        p[Keys.showQualityBadges] = s.showQualityBadges
        p[Keys.showFrameRate] = s.showFrameRate
        p[Keys.frameRateMode] = s.frameRateMode
        p[Keys.matchFrameRate] = s.matchFrameRate
        putMenuBool(Keys.onDemandInSidebar, s.onDemandInSidebar, seenMenu.onDemandInSidebar)
        putMenuBool(Keys.onDemandEnabled, s.onDemandEnabled, seenMenu.onDemandEnabled)
        putMenuBool(Keys.recordingsInSidebar, s.recordingsInSidebar, seenMenu.recordingsInSidebar)
        putMenuString(Keys.sideMenuOrder, s.sideMenuOrder, seenMenu.sideMenuOrder)
        putMenuString(Keys.sideMenuHidden, s.sideMenuHidden, seenMenu.sideMenuHidden)
        putMenuBool(Keys.calendarInMenu, s.calendarInMenu, seenMenu.calendarInMenu)
        putMenuBool(Keys.videosEnabled, s.videosEnabled, seenMenu.videosEnabled)
        putMenuBool(Keys.musicEnabled, s.musicEnabled, seenMenu.musicEnabled)
        putMenuBool(Keys.musicWhileBrowsing, s.musicWhileBrowsing, seenMenu.musicWhileBrowsing)
        putMenuBool(Keys.musicBackgroundPlay, s.musicBackgroundPlay, seenMenu.musicBackgroundPlay)
        putMenuBool(Keys.sideMenuLine, s.sideMenuLine, seenMenu.sideMenuLine)
        putMenuBool(Keys.sideMenuFit, s.sideMenuFit, seenMenu.sideMenuFit)
        p[Keys.calendarUpcomingRow] = s.calendarUpcomingRow
        p[Keys.calendarNewEpisodeCards] = s.calendarNewEpisodeCards
        p[Keys.calendarHideSpoilers] = s.calendarHideSpoilers
        p[Keys.calendarCountry] = s.calendarCountry
        p[Keys.calendarSkipNewsTalk] = s.calendarSkipNewsTalk
        p[Keys.calendarView] = s.calendarView
        p[Keys.calendarOkAction] = s.calendarOkAction
        p[Keys.calendarHideWatched] = s.calendarHideWatched
        p[Keys.calendarSports] = s.calendarSports
        p[Keys.onDemandInStreams] = s.onDemandInStreams
        p[Keys.onDemandStreamsPosition] = s.onDemandStreamsPosition
        p[Keys.onDemandAutoPlay] = s.onDemandAutoPlay
        p[Keys.onDemandPlayDirect] = s.onDemandPlayDirect
        p[Keys.searchOrder] = s.searchOrder
        p[Keys.searchPreview] = s.searchPreview
        p[Keys.searchResultsView] = s.searchResultsView
        p[Keys.searchStartGuide] = s.searchStartGuide
        p[Keys.searchStartOnDemand] = s.searchStartOnDemand
        p[Keys.searchEverythingCatalog] = s.searchEverythingCatalog
        p[Keys.onDemandAddonPosters] = s.onDemandAddonPosters
        p[Keys.groupPlaylistHeadings] = s.groupPlaylistHeadings
        p[Keys.nameRemovals] = s.nameRemovals
        p[Keys.cleanGroupNames] = s.cleanGroupNames
        p[Keys.cleanChannelNames] = s.cleanChannelNames
        p[Keys.cleanVodGroupNames] = s.cleanVodGroupNames
        p[Keys.developerTools] = s.developerTools
        p[Keys.browseByChannelName] = s.browseByChannelName
        p[Keys.showPlaylistInInfo] = s.showPlaylistInInfo
        p[Keys.showNowLine] = s.showNowLine
        p[Keys.modernInterface] = s.modernInterface
        p[Keys.modernMotion] = s.modernMotion
        p[Keys.modernCardGradient] = s.modernCardGradient
        p[Keys.modernFullBar] = s.modernFullBar
        p[Keys.modernFlags] = s.modernFlags
        p[Keys.modernSize] = s.modernSize
        p[Keys.audioPassthrough] = s.audioPassthrough
        p[Keys.showPosters] = s.showPosters
        p[Keys.vodMergeDuplicates] = s.vodMergeDuplicates
        p[Keys.vodHideNonEnglish] = s.vodHideNonEnglish
        p[Keys.homeRowPlaylistNames] = s.homeRowPlaylistNames
        p[Keys.vodDefaultSort] = s.vodDefaultSort
        p[Keys.recordingStorage] = s.recordingStorage
        p[Keys.recordingSpaceRule] = s.recordingSpaceRule
        p[Keys.recordingKeepDays] = s.recordingKeepDays
        p[Keys.showCommercialSkip] = s.showCommercialSkip
        p[Keys.detectCommercials] = s.detectCommercials
        p[Keys.autoSkipCommercials] = s.autoSkipCommercials
        p[Keys.recordingOptimization] = if (s.recordingOptimization == "HEVC") "HEVC" else "OFF"
        p[Keys.recordPre] = s.recordPreMinutes
        p[Keys.recordPost] = s.recordPostMinutes
        p[Keys.homeRowEnabled] = s.homeRowEnabled
        p[Keys.homeRowHiddenProfiles] = s.homeRowHiddenProfiles.map { it.toString() }.toSet()
        // Matched profiles show or hide the Live TV home row together.
        groupsOf(p).groupOf(currentProfile)?.let { group -> followHomeRow(p, currentProfile, group - currentProfile) }
        p[Keys.homeRowAboveContinueWatching] = s.homeRowAboveContinueWatching
        p[Keys.homeRowSource] = s.homeRowSource
        p[Keys.homeRowTitle] = s.homeRowTitle
        p[Keys.homeRowSort] = s.homeRowSort
        p[Keys.homeRowLimit] = s.homeRowLimit
        p[Keys.homeRowHidePlaceholders] = s.homeRowHidePlaceholders
        p[Keys.homeRowOpensGuide] = s.homeRowOpensGuide
        p[Keys.homeRowShowNext] = s.homeRowShowNext
        p[Keys.homeRowCompact] = s.homeRowCompact
        p[Keys.bufferSize] = s.bufferSize
        p[Keys.adaptiveLiveBufferEnabled] = s.adaptiveLiveBufferEnabled
        p[Keys.groupSort] = s.groupSort
        p[Keys.timeshiftEnabled] = s.timeshiftEnabled
        p[Keys.timeshiftMinutes] = s.timeshiftMinutes
        p[Keys.rewindAlways] = s.rewindAlways
        p[Keys.captionsByDefault] = s.captionsByDefault
        val subtitleAppearance = s.subtitleAppearance.clamped()
        p[Keys.subtitleSizePercent] = subtitleAppearance.sizePercent
        p[Keys.subtitleVerticalOffsetPercent] = subtitleAppearance.verticalOffsetPercent
        p[Keys.clockMode] = s.clockMode
        p[Keys.clockPosition] = s.clockPosition
        p[Keys.clockSize] = s.clockSize
        p[Keys.clockOpacity] = s.clockOpacity
        p[Keys.clockBackground] = s.clockBackground
        p[Keys.panelBackground] = s.panelBackground
        p[Keys.guideInfoBackground] = s.guideInfoBackground
        p[Keys.guideBackdrop] = s.guideBackdrop
        p[Keys.recentInPanel] = s.recentInPanel
        p[Keys.panelRow] = s.panelRow
        p[Keys.panelRowLists] = s.panelRowLists
        p[Keys.panelRowLast] = s.panelRowLast
        p[Keys.panelRowOpens] = s.panelRowOpens
        p[Keys.backupGroupBy] = s.backupGroupBy
        p[Keys.backupSourceOrder] = s.backupSourceOrder
        p[Keys.backupQualityOrder] = s.backupQualityOrder
        p[Keys.backupGroupOrder] = s.backupGroupOrder
        p[Keys.simpleLiveTv] = s.simpleLiveTv
        p[Keys.channelSurf] = s.channelSurf
        p[Keys.barHidden] = s.barHidden
        p[Keys.guideInfoHidden] = s.guideInfoHidden
        p[Keys.launcherRows] = s.launcherRows
        p[Keys.showImportProgress] = s.showImportProgress
    }

    // ---------- channel management ----------

    suspend fun setChannelName(key: String, name: String?) {
        store.edit { p ->
            val m = decodeStringMap(p[Keys.channelNames]).toMutableMap()
            if (name.isNullOrBlank()) m.remove(key) else m[key] = name.trim()
            p[Keys.channelNames] = encodeStringMap(m)
        }
    }

    /** The logo picked for a channel ("Change Logo"); null puts its own back. */
    /**
     * The kind of catch-up link each playlist answers (see LiveTvPlayerHooks.catchupForms), kept
     * on this TV across restarts (not synced: it's about this TV's connection to the provider).
     * Without it, the first replay after every restart went through every kind of link again.
     */
    private val catchupLinkPrefs by lazy { context.getSharedPreferences("livetv_catchup_links", Context.MODE_PRIVATE) }

    fun catchupLinkForms(): Map<String, String> =
        runCatching { catchupLinkPrefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap() }.getOrDefault(emptyMap())

    fun setCatchupLinkForm(playlistId: String, form: String) {
        runCatching { catchupLinkPrefs.edit().putString(playlistId, form).apply() }
    }

    /**
     * Forgets what was learned about HLS catch-up (the "HLS failed here" time and a remembered
     * plain HLS/TS link kind) for one playlist, or every playlist when [playlistId] is null.
     * Other link kinds (php, other clock…) are kept: they're about how the provider's links look.
     */
    suspend fun forgetLearnedCatchupHls(playlistId: String? = null) {
        runCatching {
            val e = catchupLinkPrefs.edit()
            catchupLinkPrefs.all.forEach { (k, v) ->
                val form = v as? String ?: return@forEach
                if ((playlistId == null || k == playlistId) && (form.startsWith("hls") || form.startsWith("ts"))) e.remove(k)
            }
            e.apply()
        }
        updatePlaylists { l ->
            l.map { if ((playlistId == null || it.id == playlistId) && it.catchupNoHlsSince != 0L) it.copy(catchupNoHlsSince = 0L) else it }
        }
    }

    private val oncePrefs by lazy { context.getSharedPreferences("livetv_once", Context.MODE_PRIVATE) }

    /** [forgetLearnedCatchupHls] for every playlist, once on this TV (after the update that changed how it's learned). */
    suspend fun forgetLearnedCatchupHlsOnce() {
        val key = "catchup_hls_relearn_1"
        if (runCatching { oncePrefs.getBoolean(key, false) }.getOrDefault(true)) return
        forgetLearnedCatchupHls(null)
        runCatching { oncePrefs.edit().putBoolean(key, true).apply() }
    }

    suspend fun setChannelLogo(key: String, url: String?) {
        store.edit { p ->
            val m = decodeStringMap(p[Keys.channelLogos]).toMutableMap()
            if (url.isNullOrBlank()) m.remove(key) else m[key] = url.trim()
            p[Keys.channelLogos] = encodeStringMap(m)
        }
    }

    suspend fun setChannelNumber(key: String, number: Int?) {
        store.edit { p ->
            val m = decodeStringMap(p[Keys.channelNumbers]).toMutableMap()
            if (number == null) m.remove(key) else m[key] = number.toString()
            p[Keys.channelNumbers] = encodeStringMap(m)
        }
    }

    /** Several channel numbers in one write (a channel moved one place swaps numbers with the one it passes). */
    suspend fun setChannelNumbers(numbers: Map<String, Int?>) {
        store.edit { p ->
            val m = decodeStringMap(p[Keys.channelNumbers]).toMutableMap()
            for ((key, n) in numbers) if (n == null) m.remove(key) else m[key] = n.toString()
            p[Keys.channelNumbers] = encodeStringMap(m)
        }
    }

    suspend fun setGroupName(groupId: String, name: String?) {
        if (groupId.startsWith(com.nuvio.tv.livetv.model.ChannelGroup.CUSTOM_PREFIX)) {
            updateCustomGroups { list -> list.map { if (it.id == groupId && !name.isNullOrBlank()) it.copy(name = name.trim()) else it } }
            return
        }
        store.edit { p ->
            val m = decodeStringMap(p[Keys.groupNames]).toMutableMap()
            if (name.isNullOrBlank()) m.remove(groupId) else m[groupId] = name.trim()
            p[Keys.groupNames] = encodeStringMap(m)
        }
    }

    /** Moves [groupId] within [currentOrder] (the order currently shown) and saves the result. */
    suspend fun moveGroup(groupId: String, delta: Int, currentOrder: List<String>) {
        val order = currentOrder.toMutableList()
        val i = order.indexOf(groupId)
        if (i < 0) return
        order.removeAt(i)
        order.add((i + delta).coerceIn(0, order.size), groupId)
        store.edit { it[my(Keys.groupOrder)] = encodeStringList(order) }
    }

    suspend fun createCustomGroup(name: String): String {
        val id = com.nuvio.tv.livetv.model.ChannelGroup.CUSTOM_PREFIX + java.util.UUID.randomUUID().toString().take(8)
        updateCustomGroups { it + CustomGroup(id, name.trim().ifBlank { context.withAppLocale().getString(R.string.iptv_guide_my_group) }) }
        return id
    }

    suspend fun deleteCustomGroup(groupId: String) = updateCustomGroups { list -> list.filterNot { it.id == groupId } }

    suspend fun addToCustomGroup(groupId: String, key: String) = updateCustomGroups { list ->
        // A channel in one of your own groups is a spot of its own, with its own tag.
        val spot = ChannelPlacement.keyFor(key, groupId)
        list.map { if (it.id == groupId && spot !in it.channelKeys) it.copy(channelKeys = it.channelKeys + spot) else it }
    }

    /** Adds all [keys] to one of your own groups in a single save (the ones already there are skipped). */
    suspend fun addManyToCustomGroup(groupId: String, keys: List<String>) = updateCustomGroups { list ->
        val spots = keys.map { ChannelPlacement.keyFor(it, groupId) }
        list.map { g ->
            if (g.id != groupId) g
            else g.copy(channelKeys = g.channelKeys + spots.filter { it !in g.channelKeys }.distinct())
        }
    }

    /** Copies all [keys] into a playlist group in a single save (the ones already copied there are skipped). */
    suspend fun copyChannels(groupId: String, keys: List<String>) {
        store.edit { p ->
            val m = decodeListMap(p[my(Keys.channelCopies)]).toMutableMap()
            val cur = m[groupId].orEmpty()
            // Each copy gets its own tag for its spot in this group (see ChannelPlacement).
            val add = keys.map { ChannelPlacement.keyFor(it, groupId) }.filter { it !in cur }.distinct()
            if (add.isNotEmpty()) m[groupId] = cur + add
            p[my(Keys.channelCopies)] = encodeListMap(m)
        }
    }

    suspend fun removeFromCustomGroup(groupId: String, key: String) = updateCustomGroups { list ->
        val spot = ChannelPlacement.keyFor(key, groupId)
        list.map { if (it.id == groupId) it.copy(channelKeys = it.channelKeys - spot - key) else it }
    }

    /** Moves a channel one spot in a custom group. Returns 1 if it moved, 0 if already at that end, -1 if not in the group. */
    suspend fun moveInCustomGroup(groupId: String, key: String, delta: Int): Int {
        var result = -1
        updateCustomGroups { list ->
            list.map { g ->
                if (g.id != groupId) return@map g
                val keys = g.channelKeys.toMutableList()
                val spot = ChannelPlacement.keyFor(key, groupId)
                val i = keys.indexOf(spot).takeIf { it >= 0 } ?: keys.indexOf(key)
                if (i < 0) return@map g
                val target = (i + delta).coerceIn(0, keys.lastIndex)
                if (target == i) { result = 0; return@map g }
                val moved = keys.removeAt(i)
                keys.add(target, moved)
                result = 1
                g.copy(channelKeys = keys)
            }
        }
        return result
    }

    suspend fun setEpgOverride(key: String, assignment: com.nuvio.tv.livetv.model.EpgAssignment?) {
        store.edit { p ->
            val m = decodeStringMap(p[Keys.epgOverrides]).toMutableMap()
            if (assignment == null) m.remove(key) else m[key] = assignment.sourceId + EPG_SEP + assignment.xmltvId
            p[Keys.epgOverrides] = encodeStringMap(m)
        }
    }

    /** Picture shape chosen per channel (channels left on Auto aren't listed). */
    val pictureShapes: Flow<Map<String, String>> = store.data.map { decodeStringMap(it[Keys.pictureShapes]) }

    // ---------- Sports ----------
    // Kept with Live TV's settings so Google Drive sync carries them to your other TVs too.

    /** Sports settings and channel fixes (JSON, read by the Sports page). */
    val sportsSettingsJson: Flow<String?> = store.data.map { it[Keys.sports] }.distinctUntilChanged()

    /**
     * Sports on/off for the profile in use (Settings → Menu & Features): its own copy when it has
     * one, null when it hasn't chosen yet (then the shared Sports settings' choice stands).
     */
    val sportsShowInSidebar: Flow<Boolean?> =
        kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id ->
            p[my(Keys.sportsInSidebar, id, groupsOf(p))]
        }.distinctUntilChanged()

    /** Sports on/off for the profile in use, right now (its own copy, else the shared choice). */
    suspend fun sportsShowInSidebarNow(): Boolean {
        val p = store.data.first()
        return sportsFlagFor(p, currentProfile)
    }

    /** Sports on/off for the profile in use (matched profiles: their group's one copy). */
    suspend fun setSportsShowInSidebar(on: Boolean) {
        store.edit { p ->
            val owner = groupsOf(p).owner(currentProfile)
            p[own(Keys.sportsInSidebar, owner)] = on
            // The first profile's choice also stays in the shared Sports settings, where older
            // versions and sync read it.
            if (owner <= 1) p[Keys.sports] = withSportsFlag(p[Keys.sports], on)
        }
    }

    /** What this profile follows in Sports (JSON). */
    val sportsMineJson: Flow<String?> =
        kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id -> profileView(p, id)[Keys.sportsMine] }
            .distinctUntilChanged()

    /** This profile's Live TV and Sports rows on Nuvio's home screen (JSON). */
    val homeRowsJson: Flow<String?> =
        kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id -> profileView(p, id)[Keys.homeRows] }
            .distinctUntilChanged()

    suspend fun editHomeRows(transform: (String?) -> String) {
        store.edit { p ->
            val id = currentProfile
            p[my(Keys.homeRows, id)] = transform(profileView(p, id)[Keys.homeRows])
        }
    }

    suspend fun editSportsSettings(transform: (String?) -> String) {
        store.edit { p ->
            val before = p[Keys.sports]
            val after = transform(before)
            val owner = groupsOf(p).owner(currentProfile)
            if (owner <= 1) {
                // The first profile: the shared settings are its copy; its own on/off follows them.
                p[Keys.sports] = after
                p[Keys.sportsInSidebar] = sportsFlagFromJson(after)
            } else {
                // Other profiles: the shared settings keep the first profile's on/off. If this
                // edit changed the on/off, that change is this profile's own choice. The change
                // is measured against this profile's own on/off before the edit (the edit starts
                // from what this profile sees), not the shared settings' on/off.
                val newFlag = sportsFlagFromJson(after)
                if (newFlag != sportsFlagFor(p, currentProfile)) p[own(Keys.sportsInSidebar, owner)] = newFlag
                p[Keys.sports] = withSportsFlag(after, sportsFlagFromJson(before))
            }
        }
    }

    suspend fun editSportsMine(transform: (String?) -> String) {
        store.edit { p ->
            val id = currentProfile
            p[my(Keys.sportsMine, id)] = transform(profileView(p, id)[Keys.sportsMine])
        }
    }

    suspend fun setPictureShape(key: String, shape: com.nuvio.tv.livetv.player.PictureShape) {
        // A stream choice, shared by every spot the channel appears in: kept on the original.
        val base = ChannelPlacement.baseKeyOf(key)
        store.edit { p ->
            val m = decodeStringMap(p[Keys.pictureShapes]).toMutableMap()
            if (shape == com.nuvio.tv.livetv.player.PictureShape.AUTO) m.remove(base) else m[base] = shape.name
            p[Keys.pictureShapes] = encodeStringMap(m)
        }
    }

    suspend fun clearEpgOverrides() {
        store.edit { it[Keys.epgOverrides] = encodeStringMap(emptyMap()) }
    }

    // ---------- parental controls, reminders, quality, On Demand ----------

    suspend fun setGroupLocked(groupId: String, locked: Boolean) {
        store.edit { p ->
            val cur = p[Keys.lockedGroups] ?: emptySet()
            p[Keys.lockedGroups] = if (locked) cur + groupId else cur - groupId
            if (locked) com.nuvio.tv.livetv.parental.ParentalControls.relock(groupId)
        }
    }

    suspend fun addReminder(r: Reminder) {
        // A reminder is about the show on the stream, whichever spot it was set from.
        val base = r.copy(channelKey = ChannelPlacement.baseKeyOf(r.channelKey))
        store.edit { p ->
            val cur = decodeReminders(p[my(Keys.reminders)]).filterNot { it.channelKey == base.channelKey && it.startMs == base.startMs }
            p[my(Keys.reminders)] = encodeReminders((cur + base).sortedBy { it.startMs })
        }
    }

    suspend fun removeReminder(channelKey: String, startMs: Long) {
        val base = ChannelPlacement.baseKeyOf(channelKey)
        store.edit { p ->
            p[my(Keys.reminders)] = encodeReminders(
                decodeReminders(p[my(Keys.reminders)]).filterNot { it.channelKey == base && it.startMs == startMs }
            )
        }
    }

    // ---------- reminders of every profile (a show can start while any of them is in use) ----------

    private val reminderOwner = Regex("^(?:reminders|sports_mine)_p(\\d+)$")

    /** The profiles that may have reminders of their own, the active one included. */
    private fun reminderProfiles(p: Preferences): Set<Int> =
        setOf(1, currentProfile) + p.asMap().keys.mapNotNull { reminderOwner.matchEntire(it.name)?.groupValues?.get(1)?.toIntOrNull() }

    suspend fun allReminders(): List<Reminder> {
        val p = rawStore.data.first()
        val groups = groupsOf(p)
        return reminderProfiles(p).flatMap { decodeReminders(p[my(Keys.reminders, it, groups)]) }
            .distinctBy { it.channelKey to it.startMs }.sortedBy { it.startMs }
    }

    private suspend fun editEveryProfilesReminders(keep: (Reminder) -> Boolean) {
        rawStore.edit { p ->
            val groups = groupsOf(p)
            reminderProfiles(p).forEach { id ->
                val key = my(Keys.reminders, id, groups)
                val cur = decodeReminders(p[key])
                val kept = cur.filter(keep)
                if (kept.size != cur.size) p[key] = encodeReminders(kept)
            }
        }
    }

    /** A reminder that was shown is done, on every profile that had it. */
    suspend fun removeReminderEverywhere(channelKey: String, startMs: Long) {
        val base = ChannelPlacement.baseKeyOf(channelKey)
        editEveryProfilesReminders { it.channelKey != base || it.startMs != startMs }
    }

    /** Drops reminders for shows that started more than [graceMs] ago, on every profile. */
    suspend fun pruneEveryProfilesReminders(now: Long, graceMs: Long = 30 * 60_000L) =
        editEveryProfilesReminders { it.startMs + graceMs > now }

    private fun othersSportsKeys(p: Preferences): Set<Preferences.Key<String>> {
        val groups = groupsOf(p)
        return reminderProfiles(p).mapTo(LinkedHashSet()) { my(Keys.sportsMine, it, groups) } - my(Keys.sportsMine, currentProfile, groups)
    }

    /** The Sports follows (with their game reminders) of every profile but the active one. */
    suspend fun othersSportsMine(): List<String> {
        val p = rawStore.data.first()
        return othersSportsKeys(p).mapNotNull { p[it] }
    }

    /** Changes the Sports follows of every profile but the active one; null leaves one as it is. */
    suspend fun editOthersSportsMine(transform: (String) -> String?) {
        rawStore.edit { p ->
            othersSportsKeys(p).forEach { key -> p[key]?.let(transform)?.let { p[key] = it } }
        }
    }

    /** The audio track picked on a channel, used every time it plays (null forgets it). */
    suspend fun setChannelAudio(key: String, audio: String?) {
        // A stream choice, shared by every spot the channel appears in: kept on the original.
        val base = ChannelPlacement.baseKeyOf(key)
        store.edit { p ->
            val m = decodeStringMap(p[Keys.channelAudio]).toMutableMap()
            if (audio == null) m.remove(base) else m[base] = audio
            p[Keys.channelAudio] = encodeStringMap(m)
        }
    }

    /** The caption choice made on a channel, used every time it plays (null forgets it). */
    suspend fun setChannelCaptions(key: String, captions: String?) {
        val base = ChannelPlacement.baseKeyOf(key)
        store.edit { p ->
            val m = decodeStringMap(p[Keys.channelCaptions]).toMutableMap()
            if (captions == null) m.remove(base) else m[base] = captions
            p[Keys.channelCaptions] = encodeStringMap(m)
        }
    }

    suspend fun setChannelQuality(key: String, quality: String) {
        // A stream choice, shared by every spot the channel appears in: kept on the original.
        val base = ChannelPlacement.baseKeyOf(key)
        // Older versions kept these in the main settings: move them over once.
        val legacy = store.data.first()[Keys.channelQuality]
        if (legacy != null) store.edit { it.remove(Keys.channelQuality) }
        deviceStore.edit { p ->
            val m = decodeStringMap(p[Keys.channelQuality] ?: legacy).toMutableMap()
            if (m[base] == quality && p[Keys.channelQuality] != null) return@edit
            m[base] = quality
            p[Keys.channelQuality] = encodeStringMap(m)
        }
    }

    /** On Demand: one category's sort (null = back to the default sort). */
    suspend fun setVodSort(uid: String, sort: String?) {
        store.edit { p ->
            val m = decodeStringMap(profileView(p, currentProfile)[Keys.vodSorts]).toMutableMap()
            if (sort == null) m.remove(uid) else m[uid] = sort
            p[my(Keys.vodSorts)] = encodeStringMap(m)
        }
    }

    /** On Demand: show only this playlist there (null = every playlist). */
    suspend fun setVodPlaylist(playlistId: String?) {
        store.edit { p -> if (playlistId.isNullOrBlank()) p.remove(my(Keys.vodPlaylist)) else p[my(Keys.vodPlaylist)] = playlistId }
    }

    /** Home's "Remove from Home" on an On Demand card: the title stops showing on Home (it stays in On Demand). */
    suspend fun hideVodOnHome(uid: String) {
        store.edit { p -> p[my(Keys.vodHiddenHome)] = (p[my(Keys.vodHiddenHome)] ?: emptySet()) + uid }
    }

    /** On Demand Tidy View: what this profile has switched off or hidden (see [Keys.vodTidyHidden]). */
    suspend fun setVodTidyHidden(hidden: Set<String>) {
        store.edit { p -> if (hidden.isEmpty()) p.remove(my(Keys.vodTidyHidden)) else p[my(Keys.vodTidyHidden)] = hidden }
    }

    /** On Demand: Tidy View on or off for this profile. */
    suspend fun setVodTidy(on: Boolean) {
        store.edit { p -> if (on) p[my(Keys.vodTidy)] = "1" else p.remove(my(Keys.vodTidy)) }
    }

    /** On Demand: every category's sort at once (Manage VOD Groups → Done). */
    suspend fun setVodSorts(sorts: Map<String, String>) {
        store.edit { p -> p[my(Keys.vodSorts)] = encodeStringMap(sorts) }
    }

    /** Manage VOD Groups: which groups show, their order and names, saved together (Done). */
    suspend fun saveVodGroups(hidden: Set<String>, order: List<String>, names: Map<String, String>) {
        store.edit { p ->
            p[my(Keys.vodHiddenCategories)] = hidden
            p[my(Keys.vodGroupOrder)] = encodeStringList(order)
            p[Keys.vodGroupNames] = encodeStringMap(names.filterValues { it.isNotBlank() })
        }
    }

    suspend fun updateVodHiddenCategories(show: Set<String>, hide: Set<String>) {
        store.edit { p ->
            val cur = p[my(Keys.vodHiddenCategories)] ?: emptySet()
            p[my(Keys.vodHiddenCategories)] = (cur - show) + hide
        }
    }

    /** Account details per playlist (expiry, connections), as the provider last reported them. */
    val playlistAccounts: Flow<Map<String, com.nuvio.tv.livetv.model.PlaylistAccount>> = deviceStore.data.map { p ->
        val out = HashMap<String, com.nuvio.tv.livetv.model.PlaylistAccount>()
        runCatching {
            val o = JSONObject(p[Keys.playlistAccounts] ?: "{}")
            o.keys().forEach { id ->
                val a = o.optJSONObject(id) ?: return@forEach
                out[id] = com.nuvio.tv.livetv.model.PlaylistAccount(
                    expiresAtMs = a.optLong("exp"),
                    status = a.optString("status"),
                    maxConnections = a.optInt("max"),
                    activeConnections = a.optInt("active"),
                    checkedAtMs = a.optLong("checked")
                )
            }
        }
        out
    }.distinctUntilChanged()

    suspend fun setPlaylistAccount(playlistId: String, a: com.nuvio.tv.livetv.model.PlaylistAccount?) {
        deviceStore.edit { p ->
            val o = runCatching { JSONObject(p[Keys.playlistAccounts] ?: "{}") }.getOrDefault(JSONObject())
            if (a == null) o.remove(playlistId)
            else o.put(playlistId, JSONObject().put("exp", a.expiresAtMs).put("status", a.status)
                .put("max", a.maxConnections).put("active", a.activeConnections).put("checked", a.checkedAtMs))
            p[Keys.playlistAccounts] = o.toString()
        }
    }

    /** When each provider's On Demand catalog was last imported (per TV, not synced). */
    suspend fun onDemandImportTimes(): Map<String, Long> =
        decodeStringMap(deviceStore.data.first()[Keys.onDemandImports] ?: store.data.first()[Keys.onDemandImports])
            .mapValues { it.value.toLongOrNull() ?: 0L }

    suspend fun setOnDemandImportTime(playlistId: String, time: Long) {
        val legacy = store.data.first()[Keys.onDemandImports]
        if (legacy != null) store.edit { it.remove(Keys.onDemandImports) }
        deviceStore.edit { p ->
            val m = decodeStringMap(p[Keys.onDemandImports] ?: legacy).toMutableMap()
            m[playlistId] = time.toString()
            p[Keys.onDemandImports] = encodeStringMap(m)
        }
    }

    suspend fun clearVodHiddenCategories() {
        store.edit { it[my(Keys.vodHiddenCategories)] = emptySet() }
    }

    private fun decodeReminders(raw: String?): List<Reminder> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Reminder(o.optString("k"), o.optString("c"), o.optString("t"), o.optLong("s"))
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeReminders(list: List<Reminder>): String {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("k", it.channelKey).put("c", it.channelName).put("t", it.title).put("s", it.startMs)) }
        return arr.toString()
    }

    /**
     * Takes out everything kept for channels and groups of the deleted playlists [deletedIds]: hidden
     * groups and channels, favorites, recents, custom groups' channels, channel copies and orders,
     * group order, reminders, renames and per-channel choices, for every profile. Deleting a
     * playlist used to leave all of it behind (hundreds of hidden groups still listed in
     * Settings, custom groups counting channels that were gone).
     *
     * Never "every playlist this device doesn't have": with playlists left out of sync, another
     * device's favorites are for playlists only it has, and taking them out here wiped them there.
     *
     * Only what clearly belongs to a deleted playlist goes: channel keys start with the
     * playlist's id ("<id>|…") and its group ids with "<id>::" when there is more than one
     * playlist. Group names without a playlist id (a single playlist's) can't be told apart and
     * are left alone. Returns how many entries were taken out.
     */
    suspend fun forgetDeletedPlaylists(deletedIds: Set<String>): Int {
        var removed = 0
        fun deadOwner(owner: String) = owner in deletedIds
        fun deadChannel(key: String) = deadOwner(key.substringBefore('|', ""))
        fun deadGroup(id: String) = deadOwner(id.substringBefore("::", ""))
        fun <T> keep(list: List<T>, dead: (T) -> Boolean): List<T> = list.filterNot(dead).also { removed += list.size - it.size }
        store.edit { p ->
            for ((key, value) in p.asMap().toList()) {
                val name = key.name
                val base = name.replace(PROFILE_SUFFIX, "")
                if (value is Set<*>) {
                    val dead: ((String) -> Boolean) = when (base) {
                        "hidden_channels" -> ::deadChannel
                        "hidden_groups", "locked_groups", "favorite_groups" -> ::deadGroup
                        "collapsed_playlists", "hidden_playlists" -> ::deadOwner
                        else -> continue
                    }
                    val set = value.filterIsInstance<String>()
                    val kept = keep(set, dead)
                    if (kept.size != set.size) p[stringSetPreferencesKey(name)] = kept.toSet()
                    continue
                }
                val raw = value as? String ?: continue
                val strKey = stringPreferencesKey(name)
                when (base) {
                    "favorites", "recent" -> {
                        val list = decodeStringList(raw)
                        val kept = keep(list, ::deadChannel)
                        if (kept.size != list.size) p[strKey] = encodeStringList(kept)
                    }
                    "group_order" -> {
                        val list = decodeStringList(raw)
                        val kept = keep(list, ::deadGroup)
                        if (kept.size != list.size) p[strKey] = encodeStringList(kept)
                    }
                    "last_channel", "previous_channel" -> if (deadChannel(raw)) { p.remove(strKey); removed++ }
                    "last_group" -> if (deadGroup(raw)) { p.remove(strKey); removed++ }
                    "custom_groups" -> {
                        val groups = decodeCustomGroups(raw)
                        val before = removed
                        val kept = groups.map { g -> g.copy(channelKeys = keep(g.channelKeys, ::deadChannel)) }
                        if (removed != before) p[strKey] = encodeCustomGroups(kept)
                    }
                    "channel_order", "channel_copies" -> {
                        val map = decodeListMap(raw)
                        val before = removed
                        val kept = LinkedHashMap<String, List<String>>()
                        map.forEach { (groupId, keys) ->
                            if (deadGroup(groupId)) removed++ else kept[groupId] = keep(keys, ::deadChannel)
                        }
                        if (removed != before) p[strKey] = encodeListMap(kept)
                    }
                    "recent_groups" -> {
                        val map = decodeStringMap(raw)
                        val kept = map.filterNot { (k, v) -> deadChannel(k) || deadGroup(v) }
                        if (kept.size != map.size) { removed += map.size - kept.size; p[strKey] = encodeStringMap(kept) }
                    }
                    "group_names" -> {
                        val map = decodeStringMap(raw)
                        val kept = map.filterKeys { !deadGroup(it) }
                        if (kept.size != map.size) { removed += map.size - kept.size; p[strKey] = encodeStringMap(kept) }
                    }
                    "channel_names", "channel_logos", "channel_numbers", "epg_overrides", "picture_shapes",
                    "channel_quality", "channel_audio", "channel_captions" -> {
                        val map = decodeStringMap(raw)
                        val kept = map.filterKeys { !deadChannel(it) }
                        if (kept.size != map.size) { removed += map.size - kept.size; p[strKey] = encodeStringMap(kept) }
                    }
                    "reminders" -> {
                        val list = decodeReminders(raw)
                        val kept = keep(list) { deadChannel(it.channelKey) }
                        if (kept.size != list.size) p[strKey] = encodeReminders(kept)
                    }
                }
            }
        }
        return removed
    }

    /** Saves the order of a playlist group or All channels (Reorder channels). */
    suspend fun setChannelOrder(groupId: String, keys: List<String>) {
        store.edit { p ->
            val m = decodeListMap(p[my(Keys.channelOrder)]).toMutableMap()
            m[groupId] = keys
            p[my(Keys.channelOrder)] = encodeListMap(m)
        }
    }

    suspend fun setFavoritesOrder(keys: List<String>) {
        store.edit { p ->
            val cur = decodeStringList(p[my(Keys.favorites)])
            // Keep any favorites that weren't in the list (e.g. hidden ones) at the end.
            p[my(Keys.favorites)] = encodeStringList(keys.filter { it in cur } + cur.filter { it !in keys })
        }
    }

    suspend fun setCustomGroupOrder(groupId: String, keys: List<String>) = updateCustomGroups { list ->
        list.map { g ->
            if (g.id != groupId) g
            else g.copy(channelKeys = keys.filter { it in g.channelKeys } + g.channelKeys.filter { it !in keys })
        }
    }

    /** Copies a channel into another playlist group (it stays in its own group too). */
    suspend fun copyChannel(groupId: String, key: String) {
        store.edit { p ->
            val m = decodeListMap(p[my(Keys.channelCopies)]).toMutableMap()
            val cur = m[groupId].orEmpty()
            // The copy gets its own tag for its spot in this group (see ChannelPlacement).
            val spot = ChannelPlacement.keyFor(key, groupId)
            if (spot !in cur) m[groupId] = cur + spot
            p[my(Keys.channelCopies)] = encodeListMap(m)
        }
    }

    suspend fun removeChannelCopy(groupId: String, key: String) {
        store.edit { p ->
            val m = decodeListMap(p[my(Keys.channelCopies)]).toMutableMap()
            val spot = ChannelPlacement.keyFor(key, groupId)
            m[groupId] = m[groupId].orEmpty() - spot - key
            if (m[groupId].isNullOrEmpty()) m.remove(groupId)
            p[my(Keys.channelCopies)] = encodeListMap(m)
        }
    }

    suspend fun resetChannelOrder() {
        store.edit { it[my(Keys.channelOrder)] = encodeListMap(emptyMap()) }
    }

    suspend fun clearChannelCopies() {
        store.edit { it[my(Keys.channelCopies)] = encodeListMap(emptyMap()) }
    }

    suspend fun resetChannelEdits() {
        store.edit {
            it[Keys.channelNames] = encodeStringMap(emptyMap())
            it[Keys.channelNumbers] = encodeStringMap(emptyMap())
        }
    }

    suspend fun resetGroupEdits() {
        store.edit {
            it[Keys.groupNames] = encodeStringMap(emptyMap())
            it[my(Keys.groupOrder)] = encodeStringList(emptyList())
        }
    }

    private suspend fun updateCustomGroups(transform: (List<CustomGroup>) -> List<CustomGroup>) {
        store.edit { p -> p[my(Keys.customGroups)] = encodeCustomGroups(transform(decodeCustomGroups(p[my(Keys.customGroups)]))) }
    }

    // ---------- per-channel state ----------

    suspend fun setChannelHidden(key: String, hidden: Boolean) {
        store.edit { p ->
            val cur = p[my(Keys.hiddenChannels)] ?: emptySet()
            p[my(Keys.hiddenChannels)] = if (hidden) cur + key else cur - key
        }
    }

    /** Applies a batch of group show/hide changes at once (Manage visibility for groups). */
    suspend fun updateHiddenGroups(show: Set<String>, hide: Set<String>) {
        store.edit { p ->
            val cur = p[my(Keys.hiddenGroups)] ?: emptySet()
            p[my(Keys.hiddenGroups)] = (cur - show) + hide
        }
    }

    /** Applies a batch of show/hide changes at once (Manage visibility). */
    suspend fun updateHiddenChannels(show: Set<String>, hide: Set<String>) {
        store.edit { p ->
            val cur = p[my(Keys.hiddenChannels)] ?: emptySet()
            p[my(Keys.hiddenChannels)] = (cur - show) + hide
        }
    }

    suspend fun clearHiddenChannels() {
        store.edit { it[my(Keys.hiddenChannels)] = emptySet() }
    }

    /** Which playlists each profile doesn't show (profile id → playlist ids). */
    val hiddenPlaylistsByProfile: Flow<Map<Int, Set<String>>> =
        kotlinx.coroutines.flow.combine(store.data, profileManager.profiles) { p, profiles ->
            profiles.associate { it.id to (profileView(p, it.id)[Keys.hiddenPlaylists] ?: emptySet()) }
        }.distinctUntilChanged()

    /** Shows or hides playlist [playlistId] on profile [profileId] (profiles kept matched change together). */
    suspend fun setPlaylistShownOn(playlistId: String, profileId: Int, shown: Boolean) {
        if (playlistId.isBlank()) return
        store.edit { p ->
            val key = my(Keys.hiddenPlaylists, profileId)
            val cur = profileView(p, profileId)[Keys.hiddenPlaylists] ?: emptySet()
            p[key] = if (shown) cur - playlistId else cur + playlistId
        }
    }

    suspend fun setGroupHidden(groupId: String, hidden: Boolean) {
        store.edit { p ->
            val cur = p[my(Keys.hiddenGroups)] ?: emptySet()
            p[my(Keys.hiddenGroups)] = if (hidden) cur + groupId else cur - groupId
        }
    }

    /** Stars a group (or takes the star off), for this profile. */
    suspend fun setGroupFavorite(groupId: String, favorite: Boolean) {
        store.edit { p ->
            val cur = p[my(Keys.favoriteGroups)] ?: emptySet()
            p[my(Keys.favoriteGroups)] = if (favorite) cur + groupId else cur - groupId
        }
    }

    suspend fun clearHiddenGroups() {
        store.edit { it[my(Keys.hiddenGroups)] = emptySet() }
    }

    suspend fun toggleFavorite(key: String) {
        store.edit { p ->
            val cur = decodeStringList(p[my(Keys.favorites)])
            p[my(Keys.favorites)] = encodeStringList(if (key in cur) cur - key else cur + key)
        }
    }

    /**
     * Pick favorites (several at once): of [inList], exactly [chosen] are favorites afterwards.
     * One save; favorites outside [inList] keep their place, new ones go at the end in list order.
     */
    suspend fun setFavoritesIn(inList: List<String>, chosen: Set<String>) {
        store.edit { p ->
            val cur = decodeStringList(p[my(Keys.favorites)])
            val inSet = inList.toHashSet()
            val kept = cur.filter { it !in inSet || it in chosen }
            val keptSet = kept.toHashSet()
            p[my(Keys.favorites)] = encodeStringList(kept + inList.filter { it in chosen && it !in keptSet }.distinct())
        }
    }

    /** Moves a favorite one spot. Returns 1 if it moved, 0 if already at that end, -1 if not in the list. */
    suspend fun moveFavorite(key: String, delta: Int): Int {
        var result = -1
        store.edit { p ->
            val cur = decodeStringList(p[my(Keys.favorites)]).toMutableList()
            val idx = cur.indexOf(key)
            if (idx < 0) return@edit
            val target = (idx + delta).coerceIn(0, cur.lastIndex)
            if (target == idx) { result = 0; return@edit }
            cur.removeAt(idx)
            cur.add(target, key)
            p[my(Keys.favorites)] = encodeStringList(cur)
            result = 1
        }
        return result
    }

    /** Favorites (or one of your own groups) now keeps your hand-made order even with Name / Number sort. */
    suspend fun markOwnOrder(listId: String) {
        store.edit { p ->
            val cur = p[my(Keys.ownOrderLists)] ?: emptySet()
            if (listId !in cur) p[my(Keys.ownOrderLists)] = cur + listId
        }
    }

    /** Picking a channel sort again: Favorites and your own groups follow it again. */
    suspend fun clearOwnOrder() {
        store.edit { p -> if (!p[my(Keys.ownOrderLists)].isNullOrEmpty()) p[my(Keys.ownOrderLists)] = emptySet() }
    }

    suspend fun clearFavorites() {
        store.edit { it[my(Keys.favorites)] = encodeStringList(emptyList()) }
    }

    // ---------- Channels renamed in the playlist ----------
    // Everything kept per channel key, in every profile: favorites, recents, last channels,
    // hidden channels, groups you made, channel order and copies, reminders, and the per-channel
    // renames, logos, numbers, guide choices, picture shapes, audio, quality and captions.

    private val keyLists = setOf("favorites", "recent")
    private val keySingles = setOf("last_channel", "previous_channel")
    private val keyListMaps = setOf("channel_order", "channel_copies")
    private val keyMaps = setOf(
        "channel_names", "channel_logos", "channel_numbers", "epg_overrides",
        "picture_shapes", "channel_audio", "channel_quality", "channel_captions", "recent_groups"
    )

    suspend fun renamedChannelsChecked(): Boolean = deviceStore.data.first()[Keys.renamedChannelsChecked] == true

    suspend fun setRenamedChannelsChecked() {
        deviceStore.edit { it[Keys.renamedChannelsChecked] = true }
    }

    /** Every channel key something is saved for (see above). Copies count as their original. */
    suspend fun channelKeysInUse(): Set<String> {
        val out = HashSet<String>()
        fun collect(p: Preferences) = p.asMap().forEach { (k, v) ->
            val base = k.name.replace(PROFILE_SUFFIX, "")
            when (base) {
                in keyLists -> decodeStringList(v as? String).forEach { out += ChannelPlacement.baseKeyOf(it) }
                in keySingles -> (v as? String)?.takeIf { it.isNotEmpty() }?.let { out += ChannelPlacement.baseKeyOf(it) }
                "hidden_channels" -> (v as? Set<*>)?.forEach { if (it is String) out += ChannelPlacement.baseKeyOf(it) }
                "custom_groups" -> decodeCustomGroups(v as? String).forEach { g -> g.channelKeys.forEach { out += ChannelPlacement.baseKeyOf(it) } }
                in keyListMaps -> decodeListMap(v as? String).values.forEach { list -> list.forEach { out += ChannelPlacement.baseKeyOf(it) } }
                "reminders" -> decodeReminders(v as? String).forEach { out += ChannelPlacement.baseKeyOf(it.channelKey) }
                in keyMaps -> decodeStringMap(v as? String).keys.forEach { out += ChannelPlacement.baseKeyOf(it) }
            }
        }
        collect(store.data.first())
        collect(deviceStore.data.first())
        return out
    }

    /**
     * Moves everything saved for each old key ([moves]: old → new) to the new key, in every
     * profile, in one save. Where the new key already has its own value, that one is kept.
     */
    suspend fun moveChannelKeys(moves: Map<String, String>) {
        if (moves.isEmpty()) return
        // A copy's tag moves with its original: same spot, new original tag.
        fun m(k: String): String {
            val group = ChannelPlacement.groupOf(k)
            return if (group != null) moves[ChannelPlacement.baseKeyOf(k)]?.let { ChannelPlacement.keyFor(it, group) } ?: k
                else moves[k] ?: k
        }
        fun movedKey(k: String): Boolean = m(k) != k
        fun <V> moveMap(map: Map<String, V>): Map<String, V> {
            val out = LinkedHashMap<String, V>()
            map.forEach { (k, v) -> if (!movedKey(k)) out[k] = v }
            map.forEach { (k, v) -> if (movedKey(k)) { val nk = m(k); if (nk !in out) out[nk] = v } }
            return out
        }
        fun moveIn(p: MutablePreferences) {
            p.asMap().toList().forEach { (k, v) ->
                val base = k.name.replace(PROFILE_SUFFIX, "")
                if (v is Set<*>) {
                    if (base != "hidden_channels") return@forEach
                    val set = v.filterIsInstance<String>()
                    if (set.none { movedKey(it) }) return@forEach
                    p[stringSetPreferencesKey(k.name)] = set.mapTo(LinkedHashSet(), ::m)
                    return@forEach
                }
                val raw = v as? String ?: return@forEach
                // Only saved again when one of the moved keys is really in it.
                val moved: String? = when (base) {
                    in keyLists -> decodeStringList(raw).takeIf { l -> l.any { movedKey(it) } }
                        ?.let { l -> encodeStringList(l.map(::m).distinct()) }
                    in keySingles -> raw.takeIf { movedKey(it) }?.let { m(it) }
                    "custom_groups" -> decodeCustomGroups(raw).takeIf { l -> l.any { g -> g.channelKeys.any { movedKey(it) } } }
                        ?.let { l -> encodeCustomGroups(l.map { g -> g.copy(channelKeys = g.channelKeys.map(::m).distinct()) }) }
                    in keyListMaps -> decodeListMap(raw).takeIf { mp -> mp.values.any { l -> l.any { movedKey(it) } } }
                        ?.let { mp -> encodeListMap(mp.mapValues { (_, l) -> l.map(::m).distinct() }) }
                    "reminders" -> decodeReminders(raw).takeIf { l -> l.any { movedKey(it.channelKey) } }
                        ?.let { l -> encodeReminders(l.map { it.copy(channelKey = m(it.channelKey)) }) }
                    in keyMaps -> decodeStringMap(raw).takeIf { mp -> mp.keys.any { movedKey(it) } }
                        ?.let { mp -> encodeStringMap(moveMap(mp)) }
                    else -> null
                }
                if (moved != null) p[stringPreferencesKey(k.name)] = moved
            }
        }
        store.edit { moveIn(it) }
        deviceStore.edit { moveIn(it) }
    }

    /**
     * Copies made before they had tags of their own (saved as the original channel's tag)
     * are given their spot tags (see ChannelPlacement), in every profile: copies into
     * playlist groups, channels in groups of your own, and the saved order of a group a
     * copy sits in. A channel that was hidden stays hidden in every spot it was hidden
     * from (its new copy spots are hidden too, only for copies converted here, so nothing
     * reappears and a spot shown again by hand stays shown). Favorites, renames, numbers,
     * logos and guide choices stay on the original, which copies fall back to. Safe to run
     * again: spots already converted are left as they are. Returns how many spots changed.
     */
    suspend fun convertCopiesToPlacements(channels: List<com.nuvio.tv.livetv.model.LiveChannel>): Int {
        val homeGroupOf = channels.associate { it.key to it.groupId }
        var changed = 0
        store.edit { p ->
            val byName = p.asMap().entries.associate { it.key.name to it.value }
            val suffixes = byName.keys.map { name -> PROFILE_SUFFIX.find(name)?.value ?: "" }.distinct()
            for (suffix in suffixes) {
                val copiesName = Keys.channelCopies.name + suffix
                val customName = Keys.customGroups.name + suffix
                val orderName = Keys.channelOrder.name + suffix
                val hiddenName = Keys.hiddenChannels.name + suffix
                val copies = decodeListMap(byName[copiesName] as? String)
                val custom = decodeCustomGroups(byName[customName] as? String)
                if (copies.isEmpty() && custom.isEmpty()) continue
                // Spots converted in this run: (group id, original tag).
                val convertedNow = HashSet<Pair<String, String>>()
                val newCopies = copies.mapValues { (groupId, keys) ->
                    keys.map { k ->
                        if (ChannelPlacement.isPlacement(k)) k
                        else ChannelPlacement.keyFor(k, groupId).also { convertedNow += groupId to k; changed++ }
                    }
                }
                val newCustom = custom.map { g ->
                    g.copy(channelKeys = g.channelKeys.map { k ->
                        if (ChannelPlacement.isPlacement(k)) k
                        else ChannelPlacement.keyFor(k, g.id).also { convertedNow += g.id to k; changed++ }
                    })
                }
                if (newCopies != copies) p[stringPreferencesKey(copiesName)] = encodeListMap(newCopies)
                if (newCustom != custom) p[stringPreferencesKey(customName)] = encodeCustomGroups(newCustom)
                // A hidden original hid its copies too: keep those spots hidden (converted ones only).
                val hidden = (byName[hiddenName] as? Set<*>)?.filterIsInstance<String>()?.toSet()
                if (!hidden.isNullOrEmpty() && convertedNow.isNotEmpty()) {
                    val added = convertedNow.filter { it.second in hidden }
                        .map { ChannelPlacement.keyFor(it.second, it.first) }
                    if (added.isNotEmpty()) p[stringSetPreferencesKey(hiddenName)] = hidden + added
                }
                // Saved group order: a copy's place in its group keeps its place under its new tag.
                val order = decodeListMap(byName[orderName] as? String)
                if (order.isNotEmpty()) {
                    val newOrder = order.mapValues { (groupId, keys) ->
                        keys.map { k ->
                            if (ChannelPlacement.isPlacement(k)) k
                            else {
                                val spot = ChannelPlacement.keyFor(k, groupId)
                                if (spot in newCopies[groupId].orEmpty() && homeGroupOf[k] != groupId) spot else k
                            }
                        }
                    }
                    if (newOrder != order) p[stringPreferencesKey(orderName)] = encodeListMap(newOrder)
                }
            }
        }
        return changed
    }

    suspend fun clearRecent() {
        store.edit {
            it[my(Keys.recent)] = encodeStringList(emptyList())
            it[my(Keys.recentGroups)] = encodeStringMap(emptyMap())
        }
    }

    /** Takes one channel out of Recently Watched (and forgets the group it was opened from). */
    suspend fun removeRecent(key: String) {
        store.edit { p ->
            p[my(Keys.recent)] = encodeStringList(decodeStringList(p[my(Keys.recent)]).filter { it != key })
            p[my(Keys.recentGroups)] = encodeStringMap(decodeStringMap(p[my(Keys.recentGroups)]).filterKeys { it != key })
        }
    }

    /** Remembers the group [key] was opened from, for Recently Watched (only channels still in it are kept). */
    suspend fun setRecentGroup(key: String, groupId: String) {
        // Recently Watched is kept on the original channel, whichever spot it was opened from.
        val base = ChannelPlacement.baseKeyOf(key)
        store.edit { p ->
            val recent = decodeStringList(p[my(Keys.recent)]).toSet()
            val map = decodeStringMap(p[my(Keys.recentGroups)]).filterKeys { it in recent && it != base }
            p[my(Keys.recentGroups)] = encodeStringMap(map + (base to groupId))
        }
    }

    /**
     * [addToRecent] false: adult channels, which never go in Recently watched. [backupOf]: the
     * channel this one is a backup of (it wouldn't play, or the copy was picked from Backups).
     * The channel before stays the one watched before that, so Last Channel doesn't go back to
     * the channel that was just left for its backup.
     */
    suspend fun recordWatched(key: String, addToRecent: Boolean = true, backupOf: String? = null) {
        // Last/previous/recent are kept on the original channel, whichever spot was watched.
        val base = ChannelPlacement.baseKeyOf(key)
        // A game must not replace the last/previous Live TV channel, even for auto-resume.
        val sourceId = base.substringBefore('|')
        if (currentPlaylists().any { it.id == sourceId && it.sportsOnly }) return
        store.edit { p ->
            val last = p[my(Keys.lastChannel)]
            val stoodInFor = backupOf?.let { ChannelPlacement.baseKeyOf(it) }
            if (last != null && last != base && last != stoodInFor) p[my(Keys.previousChannel)] = last
            p[my(Keys.lastChannel)] = base
            if (addToRecent) {
                val recent = decodeStringList(p[my(Keys.recent)]).filter { it != base }
                p[my(Keys.recent)] = encodeStringList((listOf(base) + recent).take(30))
            }
        }
    }

    suspend fun setLastGroup(groupId: String) {
        // A search is temporary. Keep the last real group even when playback starts in the results.
        if (groupId == ChannelGroup.SEARCH) return
        store.edit { it[my(Keys.lastGroup)] = groupId }
    }

    /** Playlists folded away in the guide's group list; kept between visits. */
    suspend fun collapsedPlaylists(): Set<String> =
        store.data.first()[my(Keys.collapsedPlaylists)] ?: emptySet()

    suspend fun setCollapsedPlaylists(ids: Set<String>) {
        store.edit { it[my(Keys.collapsedPlaylists)] = ids }
    }

    // ---------- Google Drive sync ----------

    /**
     * Only portable setup changes trigger automatic export. The initial stored snapshot still
     * emits once, as before; callers drop it because startup performs its own reconciliation.
     * VPN profiles/selections live outside DataStore and use their existing backup observer.
     */
    val changes: Flow<Unit> = channelFlow {
        val externalChanges = Channel<Unit>(Channel.CONFLATED)
        // Listen before taking the initial stored snapshot. A native edit during startup is
        // buffered until after the initial emission, so callers' drop(1) cannot discard it.
        val observers = mutableListOf<AutoCloseable>()
        try {
            observers += com.nuvio.vpn.android.VpnPlaybackProtection.observeBackupChanges { externalChanges.trySend(Unit) }
            observers += usenetBackup.observeChanges { externalChanges.trySend(Unit) }
            observers += playbackBackup.observeChanges { externalChanges.trySend(Unit) }
            launch { com.nuvio.tv.settings.sharing.SharingPolicy.state.drop(1).collect { externalChanges.trySend(Unit) } }
            launch { sharingNative.changes.drop(1).collect { externalChanges.trySend(Unit) } }
            launch { com.nuvio.tv.settings.sharing.SharingPolicy.events.drop(1).collect {externalChanges.trySend(Unit)} }
            observers += sharedSettings.observeChanges { externalChanges.trySend(Unit) }
            val preferenceSnapshotReady = kotlinx.coroutines.CompletableDeferred<Unit>()
            launch {
                preferenceSettings.changes.collect {
                    if (!preferenceSnapshotReady.complete(Unit)) externalChanges.trySend(Unit)
                }
            }
            val projection = SetupSyncProjection({ DeviceSettingsBackup.isRecordingOptimization(it) ||
                (it in SYNC_EXCLUDED && DeviceSettingsBackup.wireName(it) == null) }, ::syncString)
            var previous = projection.values(store.data.first())
            preferenceSnapshotReady.await()
            send(Unit)
            launch { for (change in externalChanges) send(Unit) }
            store.data.collect { stored ->
                val current = projection.values(stored)
                if (current != previous) {
                    previous = current
                    send(Unit)
                }
            }
        } finally {
            observers.asReversed().forEach { it.close() }
            externalChanges.close()
        }
    }

    /** Kept identical for change detection and the portable backup payload. */
    private fun syncString(name: String, value: String): String = when (name) {
        Keys.playlists.name -> encodePlaylists(decodePlaylists(value).map {
            it.copy(lastUpdatedMs = 0, lastError = null, channelCount = 0, serverTimezone = "", catchupNoHlsSince = 0L)
        })
        Keys.epgs.name -> encodeEpgs(decodeEpgs(value).map {
            it.copy(lastUpdatedMs = 0, lastError = null, programCount = 0, fallbackUserAgent = "")
        })
        else -> value
    }

    private fun isExternalBackupKey(name: String): Boolean =
        name == com.nuvio.tv.settings.sharing.SharingBackup.KEY || name == com.nuvio.tv.settings.sharing.SharingPolicy.KEY || name.startsWith(com.nuvio.tv.settings.sharing.SharingTransfer.PREFIX + "tv_") ||
        TvSharedSettingsSync.isFamily(name) || name == com.nuvio.vpn.android.VpnBackup.KEY || name == DeviceSettingsBackup.KEY ||
            name == DeviceSettingsBackup.NETWORK_FOLDER || UsenetBackup.isKey(name) || PlaybackSettingsBackup.isKey(name)

    /** Older clients can preserve unknown keys in DataStore. Move secrets into their owner. */
    private suspend fun migrateLegacyUsenet() {
        val legacy = JSONObject()
        store.data.first().asMap().forEach { (key, value) ->
            if (UsenetBackup.isKey(key.name) && value is String) {
                legacy.put(key.name, JSONObject().put("t", "str").put("v", value))
            }
        }
        if (legacy.length() == 0) return
        // Never stops sync: entries that can't be adopted yet stay here (they aren't synced from here).
        val keep = runCatching { usenetBackup.migrateLegacy(legacy) }.getOrElse { return }
        store.edit { p ->
            p.asMap().keys.filter { UsenetBackup.isKey(it.name) && it.name !in keep }.forEach {
                @Suppress("UNCHECKED_CAST")
                p.remove(it as Preferences.Key<Any>)
            }
        }
    }

    /**
     * Everything worth carrying to another TV, as JSON: sources, settings, favorites, hidden
     * channels, groups, renames and EPG assignments. Left out: what this TV last watched, and
     * download status (last updated, errors, counts), which differs per TV and changes constantly.
     */
    internal suspend fun sharingRead(profile: Int, fields: List<com.nuvio.tv.settings.sharing.SharingField>): Map<String,kotlinx.serialization.json.JsonElement> {
        val raw = rawStore.data.first()
        val visible = withMyMenu(profileView(raw,profile),profile).toMutablePreferences()
        fun value(p: Preferences,key: String) = p.asMap().entries.firstOrNull { it.key.name == key }?.value?.let(com.nuvio.tv.settings.sharing.SharingValue::encode)
        com.nuvio.tv.settings.sharing.SharingLiveRouting.project(profile,{value(raw,it)},{value(visible,it)}) { key,v -> com.nuvio.tv.settings.sharing.SharingNative.put(visible,key,v) }
        return fields.mapNotNull { f -> com.nuvio.tv.settings.sharing.SharingSnapshot.read(value(visible,f.key),f)?.let { f.id to it } }.toMap()
    }
    internal suspend fun sharingWrite(profile: Int, fields: List<com.nuvio.tv.settings.sharing.SharingField>, values: Map<String,kotlinx.serialization.json.JsonElement>,guard:()->Unit={},shared:Boolean=false) {
        rawStore.edit { p ->
            guard()
            for ((key,group) in fields.groupBy { it.key }) {
                val target = if(group.all { !it.profiled }) key else com.nuvio.tv.settings.sharing.SharingLiveRouting.slot(key,profile,if(shared) com.nuvio.tv.settings.sharing.SharingScope.ALL_PROFILES else com.nuvio.tv.settings.sharing.SharingScope.THIS_PROFILE)
                val old = p.asMap().entries.firstOrNull { it.key.name == target }?.value?.let(com.nuvio.tv.settings.sharing.SharingValue::encode)
                var value=com.nuvio.tv.settings.sharing.SharingSnapshot.patch(old,group,values)
                if(key==RemoteControlCodec.KEY) {
                    fun text(v:kotlinx.serialization.json.JsonElement?)=((v as? kotlinx.serialization.json.JsonObject)?.get("v") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                    value=com.nuvio.tv.settings.sharing.SharingValue.encode(RemoteControlCodec.fromSharedDevice(text(value),text(old)))
                }
                com.nuvio.tv.settings.sharing.SharingNative.put(p,target,value)
            }
        }
    }

    private suspend fun sharingExport(out: JSONObject,backup:Boolean=false) {
        val rules=com.nuvio.tv.settings.sharing.SharingPolicy.current
        for(profile in sharingNative.profileList().map { it.id }.ifEmpty { listOf(1) }) {
            val fields = com.nuvio.tv.settings.sharing.SharingCatalog.fields.filter {
                (it.profiled || profile == 1) &&
                    (if (backup) !it.ownerManaged && (it.owner != "live" || it.profiled) else it.canBridge) &&
                    (backup || rules.canSync(it, profile)) &&
                    (backup || rules.isManaged(it, profile) || it.directBridge) &&
                    (backup || !rules.handledByNuvio(it, profile))
            }
            val values=sharingNative.read(profile,fields.filter { it.owner!="live" })+sharingRead(profile,fields.filter { it.owner=="live" })
            for(field in fields) {
                val value=if(field.owner=="live" && field.key==RemoteControlCodec.KEY) {
                    val raw=((values[field.id] as? kotlinx.serialization.json.JsonObject)?.get("v") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                    com.nuvio.tv.settings.sharing.SharingValue.encode(RemoteControlCodec.forRestoredDevice(raw))
                } else values[field.id]
                out.put(com.nuvio.tv.settings.sharing.SharingTransfer.wire(field,profile),JSONObject(com.nuvio.tv.settings.sharing.SharingTransfer.entry(field,profile,value).toString()))
            }
        }
    }
    private suspend fun sharingRestore(data: JSONObject,backup:Boolean=false) {
        val available=sharingNative.profileList().mapTo(HashSet()) { it.id }.ifEmpty { setOf(1) }
        val entries=data.keys().asSequence().mapNotNull { key ->
            com.nuvio.tv.settings.sharing.SharingTransfer.incoming(key,kotlinx.serialization.json.Json.parseToJsonElement(data.get(key).toString()),backup)
        }.toList().filter { it.profile in available && sharingNative.alive(it.profile) }
        if(entries.isEmpty()) return
        for(e in entries) if(e.field.owner=="live" && e.field.key==RemoteControlCodec.KEY && e.value!=null) {
            val raw=((e.value as? kotlinx.serialization.json.JsonObject)?.get("v") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            RemoteControlCodec.validate(raw)
        }
        var rules=com.nuvio.tv.settings.sharing.SharingPolicy.current
        val prior=rules
        val pinned=if(backup) emptyList() else entries.filter {it.field.profiled && it.scope==com.nuvio.tv.settings.sharing.SharingScope.ALL_PROFILES}
            .flatMap {e->prior.privateSyncOverrides(e.field,available).map {e.field to it}}.distinct()
        for((field,profile) in pinned) {
            val values=if(field.owner=="live") sharingRead(profile,listOf(field)) else sharingNative.read(profile,listOf(field))
            if(field.owner=="live") sharingWrite(profile,listOf(field),values) else sharingNative.write(profile,listOf(field),values)
            rules=rules.withScope(field,profile,com.nuvio.tv.settings.sharing.SharingScope.THIS_PROFILE).manage(field,profile)
        }
        for(e in entries) if(e.field.profiled) rules=if(e.shared) rules.copy(allProfiles=rules.allProfiles+e.field.id,revision=rules.revision+1) else if(e.scope==com.nuvio.tv.settings.sharing.SharingScope.ALL_PROFILES) rules.join(e.field,e.profile) else rules.withScope(e.field,e.profile,com.nuvio.tv.settings.sharing.SharingScope.THIS_PROFILE).manage(e.field,e.profile)
        for((slot,group) in entries.groupBy {it.profile to (it.scope==com.nuvio.tv.settings.sharing.SharingScope.ALL_PROFILES)}) {
            val values=group.mapNotNull {e->e.value?.let {e.field.id to it}}.toMap()
            val live=group.filter {it.field.owner=="live"}.map {it.field}
            val native=group.filter {it.field.owner!="live"}.map {it.field}
            if(live.isNotEmpty()) sharingWrite(slot.first,live,values,shared=slot.second)
            sharingNative.write(slot.first,native,values,shared=slot.second)
        }
        if(rules.encode()!=com.nuvio.tv.settings.sharing.SharingPolicy.current.encode()) com.nuvio.tv.settings.sharing.SharingPolicy.save(rules)
    }

    suspend fun exportForSync(): JSONObject {
        val sharingStamp=com.nuvio.tv.settings.sharing.SharingTransactions.snapshot()
        migrateLegacyUsenet()
        val p = rawStore.data.first()
        val out = JSONObject()
        p.asMap().forEach { (key, value) ->
            val name = key.name
            if (DeviceSettingsBackup.isRecordingOptimization(name)) return@forEach
            val wire = DeviceSettingsBackup.wireName(name)
            if (wire == null && (name in SYNC_EXCLUDED || isExternalBackupKey(name))) return@forEach
            val entry = when (value) {
                is Boolean -> JSONObject().put("t", "b").put("v", value)
                is Int -> JSONObject().put("t", "i").put("v", value)
                is Long -> JSONObject().put("t", "l").put("v", value)
                is Set<*> -> JSONObject().put("t", "s").put("v", JSONArray(value.map { it.toString() }))
                is String -> {
                    JSONObject().put("t", "str").put("v", syncString(name, value))
                }
                else -> null
            } ?: return@forEach
            out.put(wire ?: name, entry)
        }
        // Include the untouched opt-in default, so an explicit settings-only restore
        // can turn cleanup back off on a device where it was previously enabled.
        if (!out.has(Keys.cleanVodGroupNames.name)) {
            out.put(Keys.cleanVodGroupNames.name, JSONObject().put("t", "b").put("v", false))
        }
        val vpnKey = stringPreferencesKey(com.nuvio.vpn.android.VpnBackup.KEY)
        val vpn = com.nuvio.vpn.android.VpnBackup.prepareExport(context, p[vpnKey])
        if (p[vpnKey] != null) rawStore.edit { it.remove(vpnKey) }
        out.put(com.nuvio.vpn.android.VpnBackup.KEY, JSONObject().put("t", "str").put("v", vpn))
        usenetBackup.exportInto(out)
        playbackBackup.exportInto(out)
        sharedSettings.exportInto(out)
        preferenceSettings.exportInto(out)
        sharingExport(out)
        com.nuvio.tv.settings.sharing.SharingTransactions.verify(sharingStamp)
        return DeviceSettingsBackup.withoutRecordingOptimization(out)
    }

    /** A deliberate backup also includes playback choices that automatic sync keeps on each TV. */
    suspend fun exportForBackup(includeNetworkFolder: Boolean = true): JSONObject {
        val sharingStamp=com.nuvio.tv.settings.sharing.SharingTransactions.snapshot()
        val data = exportForSync()
        val sharingValues=JSONObject();sharingExport(sharingValues,true)
        data.put(com.nuvio.tv.settings.sharing.SharingBackup.KEY,JSONObject(com.nuvio.tv.settings.sharing.SharingBackup.encode((kotlinx.serialization.json.Json.parseToJsonElement(sharingValues.toString()) as kotlinx.serialization.json.JsonObject)).toString()))
        data.put(com.nuvio.tv.settings.sharing.SharingPolicy.KEY,JSONObject().put("t","str").put("v",com.nuvio.tv.settings.sharing.SharingPolicy.current.encode()))
        playbackBackup.exportInto(data, includeDefaults = true)
        val local = JSONObject()
        val stored = rawStore.data.first()
        val effective = buildSettings(stored)
        fun boolean(name: String, value: Boolean) { local.put(name, JSONObject().put("t", "b").put("v", value)) }
        fun string(name: String, value: String) { local.put(name, JSONObject().put("t", "str").put("v", value)) }
        string("recording_optimization", effective.recordingOptimization)
        boolean("audio_passthrough", effective.audioPassthrough)
        boolean("adaptive_live_buffer", effective.adaptiveLiveBufferEnabled)
        boolean("match_frame_rate", effective.matchFrameRate)
        string("buffer_size", effective.bufferSize)
        string("frame_rate_mode", effective.frameRateMode)
        string("aspect_mode", effective.aspectMode)
        if (includeNetworkFolder) {
            NetworkFolderStore.config(context)?.let { string(DeviceSettingsBackup.NETWORK_FOLDER, NetworkFolderStore.toJson(it)) }
        }
        stored.asMap().forEach { (key, value) ->
            if (DeviceSettingsBackup.includes(key.name)) {
                if (!local.has(key.name)) local.put(key.name, JSONObject().put("t", if (value is Boolean) "b" else "str").put("v", value))
            }
        }
        com.nuvio.tv.settings.sharing.SharingTransactions.verify(sharingStamp)
        return data.put(DeviceSettingsBackup.KEY, DeviceSettingsBackup.encode(local, playbackBackup.exportDeviceSettings()))
    }

    /** Explicit settings-only backups are valid too; automatic sync retains its empty-source guard. */
    fun canRestoreBackup(data: JSONObject): Boolean = syncHasSources(data) || DeviceSettingsBackup.decode(data) != null ||
        DeviceSettingsBackup.legacyRecordingOptimization(data).length() > 0

    /** Explicit file/Drive restore; old backups without device choices leave them untouched. */
    suspend fun importFromBackup(data: JSONObject): Set<String> {
        val sharingBackup=com.nuvio.tv.settings.sharing.SharingBackup.decode((kotlinx.serialization.json.Json.parseToJsonElement(data.toString()) as kotlinx.serialization.json.JsonObject))
        sharingBackup?.second?.forEach { (key,value) -> com.nuvio.tv.settings.sharing.SharingTransfer.incoming(key,value,true) }
        val device = DeviceSettingsBackup.decode(data)
        val local = DeviceSettingsBackup.legacyRecordingOptimization(data)
        device?.getJSONObject("liveTv")?.let { choices ->
            choices.keys().forEach { name -> local.put(name, choices.get(name)) }
        }
        device?.let { playbackBackup.validateDeviceSettings(it.getJSONObject("playback")) }
        // A backup carries assignments, but cannot prove which physical keys this TV has.
        val restoredRemote = device?.getJSONObject("liveTv")?.optJSONObject(RemoteControlCodec.KEY)
            ?.getString("v")?.let(RemoteControlCodec::forRestoredDevice)
        usenetBackup.validate(data)
        playbackBackup.validate(data)
        sharedSettings.validate(data)
        preferenceSettings.validate(data)
        DeviceSettingsBackup.validateLiveChoices(data)
        // A settings-only backup must not empty the target's existing providers or VPN profiles.
        val setup = if ((device != null || local.length() > 0) && !syncHasSources(data)) exportForSync().also { current ->
            data.keys().forEach { name ->
                if (SyncParts.partOf(name) !in setOf(SyncPart.LOGINS, SyncPart.VPN)) current.put(name, data.get(name))
            }
        } else data
        val changed = importFromSync(setup)
        DeviceSettingsBackup.networkFolder(device)?.let { folder ->
            check(kotlinx.coroutines.withContext(Dispatchers.IO) { NetworkFolderStore.restoreFromBackup(context, folder) }) {
                "Unable to restore the network folder"
            }
        }
        if (local.length() > 0) {
            rawStore.edit { p ->
                local.keys().forEach { name ->
                    if (DeviceSettingsBackup.includes(name) && (DeviceSettingsBackup.isRecordingOptimization(name) ||
                        DeviceSettingsBackup.wireName(name)?.let(data::has) != true)) {
                        val entry = local.getJSONObject(name)
                        when (entry.getString("t")) {
                            "b" -> p[booleanPreferencesKey(name)] = entry.getBoolean("v")
                            "str" -> p[stringPreferencesKey(name)] = if (name == RemoteControlCodec.KEY)
                                requireNotNull(restoredRemote) else entry.getString("v")
                        }
                    }
                }
            }
        }
        device?.let {
            playbackBackup.restoreDeviceSettings(TvSharedSettingsSync.legacyPlaybackChoices(it.getJSONObject("playback"), data))
        }
        data.optJSONObject(com.nuvio.tv.settings.sharing.SharingPolicy.KEY)?.optString("v")?.let { policy ->
            com.nuvio.tv.settings.sharing.SharingPolicy.save(com.nuvio.tv.settings.sharing.SharingRules.decode(policy))
        }
        sharingBackup?.let { (rules,values) ->
            val token=com.nuvio.tv.settings.sharing.SharingTransactions.begin()
            try {
                sharingRestore(JSONObject(values.toString()),true)
                com.nuvio.tv.settings.sharing.SharingPolicy.save(rules)
            } finally { com.nuvio.tv.settings.sharing.SharingTransactions.finish(token) }
        }
        return changed
    }

    /** Whether a setup from [exportForSync] has any playlist or guide in it. */
    fun syncHasSources(data: JSONObject?): Boolean {
        if (data == null) return false
        fun raw(key: String) = data.optJSONObject(key)?.optString("v")
        return UsenetBackup.hasSources(data) ||
            runCatching { (JSONObject(raw(com.nuvio.vpn.android.VpnBackup.KEY).orEmpty()).optJSONArray("profiles")?.length() ?: 0) > 0 }.getOrDefault(false) ||
            runCatching { decodePlaylists(raw(Keys.playlists.name)).isNotEmpty() }.getOrDefault(false) ||
            runCatching { decodeEpgs(raw(Keys.epgs.name)).isNotEmpty() }.getOrDefault(false)
    }

    /** Replaces this TV's Live TV setup with [incoming] from [exportForSync], keeping per-TV state. */
    suspend fun importFromSync(incoming: JSONObject): Set<String> = sourceMutations.withLock {
        val sharingTransaction=com.nuvio.tv.settings.sharing.SharingTransactions.begin()
        try {

        // Filter before portable adapters inspect aliases, as well as before DataStore writes.
        val data = DeviceSettingsBackup.withoutRecordingOptimization(incoming, stripDeviceSnapshot = true)
        usenetBackup.validate(data)
        playbackBackup.validate(data)
        sharedSettings.validate(data)
        preferenceSettings.validate(data)
        DeviceSettingsBackup.validateLiveChoices(data)
        migrateLegacyUsenet()
        data.optJSONObject(com.nuvio.vpn.android.VpnBackup.KEY)?.optString("v")?.let {
            com.nuvio.vpn.android.VpnBackup.restoreSetup(context, it)
        }
        usenetBackup.restoreFrom(data)
        playbackBackup.restoreFrom(data)
        sharedSettings.restoreFrom(data)
        preferenceSettings.restoreFrom(data)
        // Playlists whose address or login changed, and guides whose link or user agent changed: they need downloading again.
        val changed = HashSet<String>()
        rawStore.edit { p ->
            val localPlaylists = decodePlaylists(p[Keys.playlists]).associateBy { it.id }
            val localEpgs = decodeEpgs(p[Keys.epgs]).associateBy { it.id }
            // Remove synced keys the other TV doesn't have, then write everything it does.
            p.asMap().keys.filter { !DeviceSettingsBackup.isRecordingOptimization(it.name) &&
                (isExternalBackupKey(it.name) || (it.name !in SYNC_EXCLUDED && !data.has(it.name))) }.forEach {
                @Suppress("UNCHECKED_CAST")
                p.remove(it as Preferences.Key<Any>)
            }
            data.keys().forEach { wire ->
                val nativeName = DeviceSettingsBackup.localName(wire)
                val name = nativeName ?: wire
                if (DeviceSettingsBackup.isRecordingOptimization(wire) || DeviceSettingsBackup.isRecordingOptimization(name)) return@forEach
                if (nativeName == null && (name in SYNC_EXCLUDED || isExternalBackupKey(name))) return@forEach
                val e = data.optJSONObject(wire) ?: return@forEach
                val subtitleRange = when (name) {
                    Keys.subtitleSizePercent.name -> LiveSubtitleAppearance.SIZE_RANGE
                    Keys.subtitleVerticalOffsetPercent.name -> LiveSubtitleAppearance.VERTICAL_OFFSET_RANGE
                    else -> null
                }
                if (subtitleRange != null) {
                    val value = e.opt("v") as? Number
                    if (e.optString("t") == "i" && value != null) {
                        p[intPreferencesKey(name)] =
                            value.toLong().coerceIn(subtitleRange.first.toLong(), subtitleRange.last.toLong()).toInt()
                    }
                    return@forEach
                }
                when (e.optString("t")) {
                    "b" -> p[booleanPreferencesKey(name)] = e.optBoolean("v")
                    "i" -> p[intPreferencesKey(name)] = e.optInt("v")
                    "l" -> p[androidx.datastore.preferences.core.longPreferencesKey(name)] = e.optLong("v")
                    "s" -> {
                        val arr = e.optJSONArray("v") ?: JSONArray()
                        p[stringSetPreferencesKey(name)] = (0 until arr.length()).map { arr.getString(it) }.toSet()
                    }
                    "str" -> {
                        var v = e.optString("v")
                        // Keep this TV's download status for sources it already had.
                        if (name == Keys.playlists.name) {
                            v = encodePlaylists(decodePlaylists(v).map { r ->
                                localPlaylists[r.id]?.let { l ->
                                    if (l.url != r.url || l.xtreamServer != r.xtreamServer || l.xtreamUsername != r.xtreamUsername ||
                                        l.xtreamPassword != r.xtreamPassword || l.sourceType != r.sourceType || l.stalkerConfig != r.stalkerConfig || l.userAgent != r.userAgent || l.streamFormat != r.streamFormat
                                    ) changed += r.id
                                    val sameLogin = l.isXtream && r.isXtream && l.xtreamServer == r.xtreamServer &&
                                        l.xtreamUsername == r.xtreamUsername && l.xtreamPassword == r.xtreamPassword
                                    val lineupUrl = r.lineupM3uUrl ?: l.lineupM3uUrl.takeIf { sameLogin }
                                    val backupHosts = r.xtreamBackupHosts ?: l.xtreamBackupHosts.takeIf { sameLogin }
                                    if (l.xtreamBackupHosts.orEmpty() != backupHosts.orEmpty()) changed += r.id
                                    if (l.lineupM3uUrl != lineupUrl) changed += r.id
                                    r.copy(
                                        lineupM3uUrl = lineupUrl,
                                        xtreamBackupHosts = backupHosts,
                                        lastUpdatedMs = l.lastUpdatedMs, lastError = l.lastError, channelCount = l.channelCount,
                                        serverTimezone = l.serverTimezone, catchupNoHlsSince = l.catchupNoHlsSince,
                                        dispatcharr = l.dispatcharr || r.dispatcharr,
                                        fallbackUserAgent = l.fallbackUserAgent.ifBlank { r.fallbackUserAgent }
                                    )
                                } ?: r
                            })
                        } else if (name == Keys.epgs.name) {
                            v = encodeEpgs(decodeEpgs(v).map { r ->
                                localEpgs[r.id]?.let { l ->
                                    // A new link or user agent from the other TV: downloaded again.
                                    if (l.url != r.url || l.userAgent != r.userAgent) changed += r.id
                                    r.copy(
                                        lastUpdatedMs = l.lastUpdatedMs, lastError = l.lastError, programCount = l.programCount,
                                        fallbackUserAgent = if (l.url == r.url) l.fallbackUserAgent.ifBlank { r.fallbackUserAgent } else ""
                                    )
                                } ?: r
                            })
                        }
                        p[stringPreferencesKey(name)] = v
                    }
                }
            }
            // A setup from an older version: its one-for-everything time shifts onto each source.
            moveTimeShifts(p)
        }
        sharingRestore(data)
        // A changed portal identity must refresh its catalogue too, even when the source id is unchanged.
        val portalIds = currentPlaylists().filter { it.isStalker }.mapTo(HashSet()) { it.id }
        (changed intersect portalIds).forEach { setOnDemandImportTime(it, 0L) }
        changed

        } finally { com.nuvio.tv.settings.sharing.SharingTransactions.finish(sharingTransaction) }
    }

    // ---------- JSON helpers ----------

    private fun decodePlaylists(raw: String?): List<PlaylistSource> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                PlaylistSource(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    url = o.optString("url"),
                    enabled = o.optBoolean("enabled", true),
                    userAgent = o.optString("userAgent"),
                    fallbackUserAgent = o.optString("fallbackUserAgent"),
                    useEmbeddedEpg = o.optBoolean("useEmbeddedEpg", true),
                    xtreamServer = o.optString("xtreamServer"),
                    xtreamUsername = o.optString("xtreamUsername"),
                    xtreamPassword = o.optString("xtreamPassword"),
                    xtreamBackupHosts = o.optJSONArray("xtreamBackupHosts")?.let { hosts ->
                        (0 until hosts.length()).map { hosts.optString(it) }
                    },
                    lastUpdatedMs = o.optLong("lastUpdatedMs"),
                    lastError = o.optString("lastError").ifBlank { null },
                    channelCount = o.optInt("channelCount"),
                    // Logins from before On Demand existed stay off until you switch them on.
                    importVod = o.optBoolean("importVod", false),
                    importLive = o.optBoolean("importLive", true),
                    sportsOnly = o.optBoolean("sportsOnly", false),
                    streamFormat = o.optString("streamFormat").ifBlank { "auto" },
                    serverTimezone = o.optString("serverTimezone"),
                    catchupTimezone = o.optString("catchupTimezone"),
                    catchupNoHlsSince = o.optLong("catchupNoHlsSince", 0L),
                    catchupFormat = o.optString("catchupFormat"),
                    logoSource = o.optString("logoSource").ifBlank { "playlist" },
                    guideShiftMinutes = o.optInt("guideShiftMinutes", 0),
                    catchupShiftMinutes = o.optInt("catchupShiftMinutes", 0),
                    guidesOff = o.optJSONArray("guidesOff")?.let { a -> (0 until a.length()).mapNotNullTo(HashSet()) { a.optString(it).ifBlank { null } } }.orEmpty(),
                    sourceType = o.optString("sourceType").ifBlank { o.optString("providerKind").ifBlank { if (o.optJSONObject("stalkerConfig") != null || o.optJSONObject("stalker") != null) "stalker" else "" } },
                    stalkerConfig = (o.optJSONObject("stalkerConfig") ?: o.optJSONObject("stalker"))?.let { value ->
                        runCatching { com.nuvio.stalker.StalkerConfig.fromJson(kotlinx.serialization.json.Json.parseToJsonElement(value.toString()) as kotlinx.serialization.json.JsonObject) }.getOrNull()
                    },
                    linkServer = o.optString("linkServer"),
                    linkUsername = o.optString("linkUsername"),
                    linkPassword = o.optString("linkPassword"),
                    vodInPlaylist = o.optBoolean("vodInPlaylist", false),
                    vodSwitchSet = o.optBoolean("vodSwitchSet", false),
                    addonType = o.optString("addonType"),
                    addonCatalog = o.optString("addonCatalog"),
                    guideNameMatch = o.optBoolean("guideNameMatch", true),
                    dispatcharr = o.optBoolean("dispatcharr", false),
                    lineupM3uUrl = if (o.has("lineupM3uUrl")) o.optString("lineupM3uUrl") else null
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodePlaylists(list: List<PlaylistSource>): String {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id).put("name", s.name).put("url", s.url)
                    .put("enabled", s.enabled).put("userAgent", s.userAgent)
                    .put("fallbackUserAgent", s.fallbackUserAgent)
                    .put("useEmbeddedEpg", s.useEmbeddedEpg)
                    .put("xtreamServer", s.xtreamServer).put("xtreamUsername", s.xtreamUsername)
                    .put("xtreamPassword", s.xtreamPassword)
                    .apply { s.xtreamBackupHosts?.let { put("xtreamBackupHosts", org.json.JSONArray(it)) } }
                    .put("linkServer", s.linkServer).put("linkUsername", s.linkUsername)
                    .put("linkPassword", s.linkPassword).put("vodInPlaylist", s.vodInPlaylist).put("vodSwitchSet", s.vodSwitchSet)
                    .put("lastUpdatedMs", s.lastUpdatedMs).put("lastError", s.lastError ?: "")
                    .put("channelCount", s.channelCount)
                    .put("importVod", s.importVod)
                    .put("importLive", s.importLive)
                    .apply { if (s.sportsOnly) put("sportsOnly", true) }
                    .put("streamFormat", s.streamFormat)
                    .put("serverTimezone", s.serverTimezone)
                    .put("catchupTimezone", s.catchupTimezone)
                    .put("catchupNoHlsSince", s.catchupNoHlsSince)
                    .apply { if (s.catchupFormat.isNotBlank()) put("catchupFormat", s.catchupFormat) }
                    .put("logoSource", s.logoSource)
                    .put("guideShiftMinutes", s.guideShiftMinutes)
                    .put("catchupShiftMinutes", s.catchupShiftMinutes)
                    .apply {
                        if (s.dispatcharr) put("dispatcharr", true)
                        if (s.isXtream) s.lineupM3uUrl?.let { put("lineupM3uUrl", it) }
                        if (s.addonCatalog.isNotBlank()) put("addonType", s.addonType).put("addonCatalog", s.addonCatalog)
                        if (!s.guideNameMatch) put("guideNameMatch", false)
                        if (s.guidesOff.isNotEmpty()) put("guidesOff", JSONArray(s.guidesOff.sorted()))
                        val type = if (s.isStalker) "stalker" else s.sourceType
                        if (type.isNotBlank()) put("sourceType", type)
                        s.stalkerConfig?.let { put("stalkerConfig", JSONObject(it.toJson().toString())) }
                    }
            )
        }
        return arr.toString()
    }

    private fun decodeEpgs(raw: String?): List<EpgSource> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                EpgSource(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    url = o.optString("url"),
                    enabled = o.optBoolean("enabled", true),
                    lastUpdatedMs = o.optLong("lastUpdatedMs"),
                    lastError = o.optString("lastError").ifBlank { null },
                    programCount = o.optInt("programCount"),
                    shiftMinutes = o.optInt("shiftMinutes", 0),
                    userAgent = o.optString("userAgent"),
                    fallbackUserAgent = o.optString("fallbackUserAgent")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeEpgs(list: List<EpgSource>): String {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id).put("name", s.name).put("url", s.url)
                    .put("enabled", s.enabled).put("lastUpdatedMs", s.lastUpdatedMs)
                    .put("lastError", s.lastError ?: "").put("programCount", s.programCount)
                    .put("shiftMinutes", s.shiftMinutes)
                    .put("userAgent", s.userAgent).put("fallbackUserAgent", s.fallbackUserAgent)
            )
        }
        return arr.toString()
    }

    private fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getString(it) }
        }.getOrDefault(emptyList())
    }

    private fun encodeStringList(list: List<String>): String = JSONArray(list).toString()

    private companion object {
        const val EPG_SEP = "\u0001"
        /**
         * Per-TV keys that sync never copies. Playback choices depend on this TV's screen, sound,
         * connection and memory, so each TV keeps its own.
         */
        private val SYNC_EXCLUDED_BASE = setOf(
            "last_channel", "previous_channel", "last_group", "recent", "on_demand_imports", "channel_quality", "developer_tools", "recording_storage", "detect_recording_commercials", "recording_optimization",
            "audio_passthrough", "buffer_size", "adaptive_live_buffer", "match_frame_rate", "frame_rate_mode", "aspect_mode", "remote_buttons_v1"
        )
        private val PROFILE_SUFFIX = Regex("""_p\d+$""")
        /** Also matches each profile's own copy ("recent_p2"). */
        val SYNC_EXCLUDED = object : AbstractSet<String>() {
            override val size get() = SYNC_EXCLUDED_BASE.size
            override fun iterator() = SYNC_EXCLUDED_BASE.iterator()
            override fun contains(element: String) = element.replace(PROFILE_SUFFIX, "") in SYNC_EXCLUDED_BASE
        }
    }

    private fun decodeListMap(raw: String?): Map<String, List<String>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            o.keys().asSequence().associateWith { k ->
                val arr = o.optJSONArray(k) ?: JSONArray()
                (0 until arr.length()).map { arr.getString(it) }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeListMap(map: Map<String, List<String>>): String {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, JSONArray(v)) }
        return o.toString()
    }

    private fun decodeStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            o.keys().asSequence().associateWith { o.optString(it) }
        }.getOrDefault(emptyMap())
    }

    private fun encodeStringMap(map: Map<String, String>): String {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        return o.toString()
    }

    private fun decodeCustomGroups(raw: String?): List<CustomGroup> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val keys = o.optJSONArray("keys")
                CustomGroup(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    channelKeys = if (keys == null) emptyList() else (0 until keys.length()).map { keys.getString(it) }
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeCustomGroups(list: List<CustomGroup>): String {
        val arr = JSONArray()
        list.forEach { g ->
            arr.put(JSONObject().put("id", g.id).put("name", g.name).put("keys", JSONArray(g.channelKeys)))
        }
        return arr.toString()
    }
}

/** Each profile's hidden channels and hidden groups (see [LiveTvPreferences.hiddenEverywhere]). */
/** One profile's hidden channels and groups, and the channels it shows elsewhere anyway. */
data class HiddenView(val channels: Set<String>, val groups: Set<String>, val kept: Set<String> = emptySet())

data class HiddenEverywhere(private val views: List<HiddenView>) {
    /**
     * True when no profile shows this channel (hidden itself, or its group is). A channel in
     * Favorites, in a group you made, or copied into another group is shown: its listings are
     * kept even when its own group is hidden. (They weren't: channels in your own groups whose
     * provider group was hidden had almost no guide.)
     */
    fun hides(channelKey: String, groupId: String): Boolean =
        views.isNotEmpty() && views.all { v ->
            channelKey !in v.kept && (channelKey in v.channels || groupId in v.groups)
        }
}
