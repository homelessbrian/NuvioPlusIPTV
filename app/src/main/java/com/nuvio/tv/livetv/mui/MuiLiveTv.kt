@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.focus.focusRequester

import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.LazyColumn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import com.nuvio.tv.livetv.modern.ModernPrefs
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.KeepScreenAwake
import com.nuvio.tv.livetv.ui.LivePlayerSurface
import com.nuvio.tv.livetv.ui.LiveTvFullscreen
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import com.nuvio.tv.livetv.ui.PauseLiveTvInBackground
import com.nuvio.tv.livetv.ui.aspectModeOf
import com.nuvio.tv.livetv.ui.BarPart
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.livetv.ui.guideBackdrop
import com.nuvio.tv.livetv.ui.rememberChannelChanging
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

private val SIDE = 40.dp
/** "Today" as the guide's picked day: it stays today when midnight passes. */
private const val GUIDE_TODAY = Long.MIN_VALUE

/**
 * Modern Live TV (Settings > Live TV > Look > Modern Interface). Written from scratch for this
 * design: Channels (categories | numbered channels | preview) and Guide (timeline) tabs, and its
 * own full screen. It only reads Live TV's data (channels, guide, favorites, playback).
 *
 * Remote:
 *   OK on a category: shows it and jumps to its first channel     Long OK on a category: category options
 *   OK on a channel: plays it in the preview; OK again: full screen   Long OK on a channel: channel options
 *   Full screen: see LiveTvPlayerScreen (Modern play bar: ModernPlayBar).
 */
@Composable
internal fun MuiLiveTvScreen(
    onOpenSettings: () -> Unit,
    onOpenRecordings: () -> Unit,
    onOpenMultiview: () -> Unit,
    onReturnTo: (String) -> Unit,
    onReturnToSports: () -> Unit,
    /** "Find and stream in Nuvio": the show's page when it is a known title, else Nuvio's search. */
    onFindInNuvio: (String) -> Unit = {},
    onOpenNuvioTitle: (com.nuvio.tv.livetv.ui.NuvioTitle) -> Unit = {},
    /** The player bar's Sports button. */
    onOpenSports: () -> Unit = {},
    /** The play bar's Sports Multiview (a game's streams side by side). */
    onOpenSportsMultiview: (Int, String?) -> Unit = { _, _ -> onOpenMultiview() },
    /** Quick Channels' Games list: the game you're watching on its Sports page. */
    onOpenSportsGame: (String) -> Unit = {},
    /** True while the floating navigation pill sits in the top-left corner: the top bar starts after it. */
    reserveNavPill: Boolean = false,
    /** True when the page that took over is somewhere else than Live TV's own pages (settings, recordings, search…). */
    leftLiveTv: () -> Boolean = { true },
    viewModel: LiveTvViewModel = hiltViewModel(),
) {
    val vm = viewModel
    // Left Live TV for somewhere else: Recently Watched shows its real order when you come back (as in the classic guide).
    val leftCheck = androidx.compose.runtime.rememberUpdatedState(leftLiveTv)
    val guideProfile = remember(vm) { vm.activeProfileId.value }
    androidx.compose.runtime.DisposableEffect(vm) {
        onDispose { if (leftCheck.value()) vm.leaveLiveTv(guideProfile) }
    }
    val ui by vm.uiState.collectAsStateWithLifecycle()
    val pb by vm.playbackState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val user by vm.userState.collectAsStateWithLifecycle()
    val programs by vm.programs.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val all by vm.displayChannels.collectAsStateWithLifecycle()
    val shapes by vm.pictureShapes.collectAsStateWithLifecycle()

    // The picture quality a channel really played at, remembered per channel (shown at the end of its row).
    LaunchedEffect(pb.channelKey, pb.videoHeight, pb.catchupTitle) {
        val k = pb.channelKey
        if (k != null && pb.catchupTitle == null && pb.videoHeight > 0) vm.recordQuality(k, pb.videoHeight)
    }

    var full by remember { mutableStateOf(false) }
    // A recording or replay opened straight into full screen gets a video surface of its own, made at
    // full size, and starts only once that's on screen, as in the classic player. Reusing the
    // hidden/mini picture's surface (resized to full screen just as a local recording's decoder opens
    // on it) made some boxes (Amlogic) route HD video through their video composer: black picture,
    // sound fine. Live channels keep the shared surface (their first frame comes seconds later).
    var archiveSurface by remember { mutableStateOf(false) }
    var archiveAttached by remember { mutableStateOf<kotlinx.coroutines.CompletableDeferred<Unit>?>(null) }
    LaunchedEffect(full) { if (!full) { archiveSurface = false; archiveAttached = null } }
    // Left full screen before a past show could start: it doesn't start behind your back.
    var wasFullForReplay by remember { mutableStateOf(false) }
    LaunchedEffect(full) { if (wasFullForReplay && !full) vm.cancelWaitingReplay(); wasFullForReplay = full }
    suspend fun openArchiveFullScreen() {
        val attached = kotlinx.coroutines.CompletableDeferred<Unit>()
        archiveAttached = attached
        archiveSurface = true
        full = true
        kotlinx.coroutines.withTimeoutOrNull(1_500) { attached.await() }
        // Let it take its full-screen place on the display before the decoder opens on it.
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        kotlinx.coroutines.delay(ARCHIVE_SURFACE_SETTLE_MS)
    }
    // Settings > Live TV > Opening Live TV > "Open Live TV on tab": the Guide (the default), Channels, or the tab used
    // last on this TV (kept on the TV only, not synced).
    val appCtx = androidx.compose.ui.platform.LocalContext.current
    val tabStore = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("mui_live_tv", android.content.Context.MODE_PRIVATE)
    fun openingTab() = when (vm.settings.value.openLiveTvTab) {
        "channels" -> 0
        "last" -> tabStore.getInt("last_tab", 1)
        else -> 1
    }
    var tab by rememberSaveable { mutableIntStateOf(openingTab()) }
    // Right after the app starts the saved settings may not be read yet: pick the opening tab again once they are.
    var tabFromSettings by rememberSaveable { mutableStateOf(vm.settingsLoaded.value) }
    val settingsLoaded by vm.settingsLoaded.collectAsStateWithLifecycle()
    LaunchedEffect(settingsLoaded) {
        if (settingsLoaded && !tabFromSettings) { tabFromSettings = true; tab = openingTab() }
    }
    LaunchedEffect(tab, tabFromSettings) { if (tabFromSettings) tabStore.edit().putInt("last_tab", tab).apply() }

    var guideShowMenu by remember { mutableStateOf<Pair<LiveChannel, EpgProgram?>?>(null) }
    var guideProgramInfo by remember { mutableStateOf<Pair<LiveChannel, EpgProgram>?>(null) }
    var guideFixMatch by remember { mutableStateOf<Pair<LiveChannel, EpgProgram>?>(null) }
    var guideCellFocus by remember { mutableStateOf<FocusRequester?>(null) }
    var guideEpochDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var pastShowsFor by remember { mutableStateOf<LiveChannel?>(null) }
    var channelMenu by remember { mutableStateOf<LiveChannel?>(null) }
    // The guide show "Channel options" was opened from (its show items are then about that show).
    var channelMenuShow by remember { mutableStateOf<EpgProgram?>(null) }
    var groupMenu by remember { mutableStateOf<ChannelGroup?>(null) }
    var pinFor by remember { mutableStateOf<ChannelGroup?>(null) }
    var toolsOpen by remember { mutableStateOf(false) }
    var displayOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    // A search just sent from the guide, until its results have the highlight.
    var sentSearch by remember { mutableStateOf<String?>(null) }
    // The remote's own buttons (as in the classic guide): a channel number being typed, the channel it jumps to, and Back held.
    var numberBuffer by remember { mutableStateOf("") }
    var guideJumpKey by remember { mutableStateOf<String?>(null) }
    var backStartedHere by remember { mutableStateOf(false) }
    // Hold OK on a playlist heading: that playlist's menu (rename, guide matching, update now).
    var playlistMenu by remember { mutableStateOf<String?>(null) }
    var renamingPlaylist by remember { mutableStateOf(false) }
    // Choose stream: the copies of one station.
    var stationPicker by remember { mutableStateOf<LiveChannel?>(null) }
    val hostActivity = run {
        var c: android.content.Context? = androidx.compose.ui.platform.LocalContext.current
        while (c is android.content.ContextWrapper && c !is com.nuvio.tv.MainActivity) c = c.baseContext
        c as? com.nuvio.tv.MainActivity
    }
    // Set by the category list: the group whose first channel should take the focus once it has loaded.
    var jumpGroup by remember { mutableStateOf<String?>(null) }
    var focusKey by remember { mutableStateOf<String?>(null) }
    var groupFocusTick by remember { mutableIntStateOf(0) }
    var groupRestoreTick by remember { mutableIntStateOf(0) }
    var focusTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(numberBuffer) {
        if (numberBuffer.isEmpty()) return@LaunchedEffect
        delay(1_200)
        val n = numberBuffer.toIntOrNull()
        numberBuffer = ""
        if (n == null) return@LaunchedEffect
        val target = ui.channels.firstOrNull { it.number == n } ?: vm.channelByNumber(n) ?: return@LaunchedEffect
        ui.groupToReach(target)?.let(vm::selectGroup)
        if (tab == 1) guideJumpKey = target.key else { focusKey = target.key; focusTick++ }
    }
    LaunchedEffect(pb.channelKey, pb.catchupTitle, settings.keepLiveOnHome, settings.showPreview, full) {
        vm.playback.guidePreview = pb.channelKey?.takeIf {
            settings.keepLiveOnHome && settings.showPreview && !full && pb.catchupTitle == null &&
                vm.activeProfileId.value == guideProfile && vm.playback.sportsProbeChannel?.key == it
        }?.let { guideProfile to it }
    }
    var lastChannel by remember { mutableStateOf<String?>(null) }
    // Kept here (not inside the browse page) so coming back from full screen or from a menu keeps the
    // position instead of starting again from the top.
    val channelState = rememberLazyListState()
    val groupState = rememberLazyListState()

    DisposableEffect(Unit) {
        vm.playback.attach()
        onDispose { vm.playback.detach() }
    }
    PauseLiveTvInBackground(vm.playback)
    KeepScreenAwake(pb.channelKey != null)
    LaunchedEffect(full) { LiveTvFullscreen.active.value = full }
    // Which channel was playing when full screen opened. Coming back to the list with that same channel
    // still playing, the lists stay exactly where they were (no re-centring, no category change); only
    // when you zapped to another channel in full screen does the list move to the one you are watching.
    var fullEnteredOn by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(full) { if (full) fullEnteredOn = pb.channelKey }
    // Opening Live TV itself, not passing through to full screen (Home, Sports, Multiview) or coming back from it:
    // only then does "Open Live TV On" (Favorites / Default group) pick the group.
    val openedForFull = remember {
        LiveTvFullscreen.pending || com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value != null
    }
    var wasFull by remember { mutableStateOf(false) }
    LaunchedEffect(full) { if (full) wasFull = true }
    // Only when the list had been shown before: arriving straight in full screen (from Sports or Multiview)
    // there is no earlier position, so the list opens on the channel's own category.
    val screenScope = rememberCoroutineScope()
    var listWasShown by remember { mutableStateOf(false) }
    // (Not counted while the screen is only passing through the list on its way into full screen.)
    LaunchedEffect(full) { if (!full) { delay(700); listWasShown = true } }
    val keepListPosition = !full && listWasShown && fullEnteredOn != null && fullEnteredOn == pb.channelKey
    DisposableEffect(Unit) { onDispose { LiveTvFullscreen.active.value = false } }

    // A channel played from one of your own groups (or Favorites) is a copy of the playlist's channel with its own
    // key, which is not in the plain channel list: find it in the group on screen, else as that copy of the original.
    if (pb.channelKey != null && com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) {
        val version by vm.guideGeneration.collectAsStateWithLifecycle()
        LaunchedEffect(pb.channelKey, version, now, settings.epgOffsetMinutes) {
            vm.loadChannelWindow(listOfNotNull(pb.channelKey))
        }
    }
    val origin = remember(pb.channelKey, ui, vm.activeProfileId.value) { vm.backupReturn(pb.channelKey, ui) }
    val previewedBackupRow = origin?.takeIf { it.group == ui.selectedGroupId && pb.catchupTitle == null }?.row
    val playing = remember(pb.channelKey, all, ui.channels) {
        pb.channelKey?.let { k ->
            ui.channels.firstOrNull { it.key == k } ?: all.firstOrNull { it.key == k }
                ?: if (com.nuvio.tv.livetv.model.ChannelPlacement.isPlacement(k)) {
                    val base = com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(k)
                    all.firstOrNull { it.key == base }?.let { com.nuvio.tv.livetv.model.placedChannel(it, k, user) }
                } else null
        }
    }
    // The channel the full-screen player shows: a live channel from the list, or the video now playing
    // (a highlight, which is not in the list). The list itself keeps `playing` (null for a video).
    val playerChannel = playing ?: vm.playback.playingChannel
    var previewRect by remember { mutableStateOf<Rect?>(null) }
    // Each tab reports its own video box (Channels: the preview; Guide: the info panel's box).
    LaunchedEffect(tab) { previewRect = null }
    var rootPos by remember { mutableStateOf(Offset.Zero) }
    val toolsFocus = remember { FocusRequester() }
    val focusScope = rememberCoroutineScope()
    fun restoreFocus(requester: FocusRequester?) {
        if (requester == null) return
        focusScope.launch {
            withFrameNanos { }
            runCatching { requester.requestFocus() }
        }
    }

    fun enterFullscreen() {
        vm.markFullscreenOpened()
        full = true
    }

    fun goFull(channel: LiveChannel? = null) {
        if (channel != null) {
            // This channel, not a past show picked a moment ago that hasn't started yet.
            vm.cancelWaitingReplay()
            if (!pb.playsLive(channel.key)) vm.preview(channel, startFullscreen = true)
        }
        if (channel != null || vm.playback.playingChannel != null || pb.channelKey != null || vm.replayWaiting) enterFullscreen()
    }

    LaunchedEffect(settings.showPreview, full) {
        if (!settings.showPreview && !full && !LiveTvFullscreen.pending && pb.channelKey != null) {
            vm.playback.stop()
        }
    }

    // Leaving full screen lands in Live TV on the channel that is playing (its category selected, its row selected).
    // Anything opened from Sports (a game, a league channel, a highlight or replay) goes back to Sports instead, as in
    // the classic look; a video (highlight, replay) is stopped on the way, since it has no channel to keep playing.
    val exit = remember { MuiFullScreenExit() }
    fun exitFull(viaBack: Boolean, stop: Boolean = false) {
        val isVideo = pb.channelKey?.startsWith("video:") == true
        val to = exit.leave(com.nuvio.tv.livetv.sports.SportsLaunch::takeReturnToSports)
        if (to == MuiFullScreenExit.To.ALREADY_LEFT) return
        if (to == MuiFullScreenExit.To.SPORTS) {
            if (isVideo || stop) vm.playback.stop()
            // Navigate while still full screen, and do not clear the full flag: the navigation pops Live TV,
            // so the screen is gone before the list could show. Clearing it first flashed the Live TV
            // channel list for a frame before Sports appeared.
            onReturnToSports()
            return
        }
        com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn()
        full = false
        val recordingReturn = com.nuvio.tv.livetv.record.RecordingLaunch.takeReturn()
        if (recordingReturn != null || vm.catchup.value?.recordingId != null) {
            vm.stopRecordingPlayback()
            if (recordingReturn != null) onReturnTo(recordingReturn)
        }
    }

    // Back that nothing on the page takes (the guide's group list, the Channels tab's categories, the top bar)
    // opens Nuvio's side menu, like the other menu pages; Back from the menu then goes to Home. Registered before
    // everything else on the page, so the guide, lists and panels still take Back first.
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current
    val pageSidebarOpen = com.nuvio.tv.LocalSidebarExpanded.current
    BackHandler(enabled = !full && !pageSidebarOpen && settings.showInSidebar) { openSidebar() }

    // Use the fullscreen exit path when Android delivers Back through the dispatcher instead of the player.
    BackHandler(enabled = full) { exitFull(true) }

    // A replay or highlight that played to its end goes back where it was opened (Sports), not Live TV.
    // finishClip already stopped the player, so there is nothing left for exitFull to stop.
    LaunchedEffect(Unit) {
        vm.playback.videoFinished.collect {
            exitFull(true)
        }
    }

    // Opening: a full screen request from Sports / Home / Reminders, a recording or replay, the
    // "start in full screen" setting, or "resume the last channel in the preview".
    LaunchedEffect(Unit) {
        if (LiveTvFullscreen.pending) {
            LiveTvFullscreen.pending = false
            com.nuvio.tv.livetv.record.RecordingLaunch.take()?.let { r ->
                listWasShown = false
                openArchiveFullScreen()
                if (!vm.playRecording(r.recordingId, r.fromStart, r.poster)) {
                    full = false
                    LiveTvNotice.show(appCtx.getString(R.string.iptv_guide_recording_cant_play))
                    com.nuvio.tv.livetv.record.RecordingLaunch.takeReturn()?.let { onReturnTo(it) }
                    return@LaunchedEffect
                }
            }
            com.nuvio.tv.livetv.sports.SportsLaunch.takeCatchup()?.let { c ->
                vm.sportsChannelByKey(c.channelKey)?.let { ch ->
                    openArchiveFullScreen()
                    vm.playCatchup(ch, c.program, ask = false)
                }
            }
            listWasShown = false // straight into full screen: no earlier list position to keep
            full = true
            return@LaunchedEffect
        }
        com.nuvio.tv.livetv.sports.SportsLaunch.takeCatchup()?.let { c ->
            val ch = vm.sportsChannelByKey(c.channelKey)
            if (ch != null) {
                openArchiveFullScreen()
                if (vm.playCatchup(ch, c.program, ask = false)) return@LaunchedEffect
                full = false
            }
        }
        if (vm.playbackState.value.channelKey == null) {
            val auto = vm.autoPlayCandidate()
            if (auto != null) { vm.preview(auto, ask = false); full = true; return@LaunchedEffect }
            vm.resumeCandidate()?.let { vm.preview(it, ask = false) }
        }
    }
    val requests by LiveTvFullscreen.requests.collectAsStateWithLifecycle()
    LaunchedEffect(requests) {
        if (requests > 0 && LiveTvFullscreen.pending) {
            LiveTvFullscreen.pending = false
            exit.openedAgain()
            full = true
        }
    }

    // Coming back from Multiview to one channel: the redesigned screen takes the hand-off itself (it used to
    // fall back to the classic Live TV for this).
    val handoff by com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.collectAsStateWithLifecycle()
    val pendingHandoff = handoff
    if (pendingHandoff != null) {
        val source: com.nuvio.tv.livetv.sports.SportsWatchViewModel = hiltViewModel()
        DisposableEffect(source, pendingHandoff) {
            val lease = source.acquireViewing()
            onDispose {
                lease.close()
                com.nuvio.tv.livetv.sports.SportsWatchLaunch.cancelSingleHandoff(pendingHandoff)
            }
        }
        LaunchedEffect(pendingHandoff) {
            val h = pendingHandoff
            val channel = kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                kotlinx.coroutines.flow.combine(source.currentProfile, source.allowedChannels) { profile, allowed ->
                    profile to allowed.firstOrNull { it.key == h.channelKey && source.mayPlay(it) }
                }.first { (profile, channel) -> profile != h.profileId || channel != null }.second
            }
            if (com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value != h) return@LaunchedEffect
            if (channel == null || source.currentProfile.value != h.profileId || !source.mayPlay(channel)) {
                vm.playback.stop()
                com.nuvio.tv.livetv.sports.SportsWatchLaunch.cancelSingleHandoff(h)
                LiveTvNotice.show(appCtx.getString(R.string.iptv_guide_stream_unavailable))
                return@LaunchedEffect
            }
            vm.preview(channel, ask = false)
            listWasShown = false // the list may have shown while the hand-off waited: open it on the channel's own category
            full = true
            com.nuvio.tv.livetv.sports.SportsWatchLaunch.finishSingleHandoff(h, source.currentProfile.value)
        }
    }

    // The real screen density, before MuiScale changes it (the full-screen play bar uses it).
    val realDensity = LocalDensity.current
    // Shows' descriptions and what a 24/7 channel plays, for the play bar, overlay and info panels (the classic guide
    // gives these too; without them the play bar had no description).
    androidx.compose.runtime.CompositionLocalProvider(
        com.nuvio.tv.livetv.ui.LocalShowDetails provides { key, p -> vm.details(key, p) },
        com.nuvio.tv.livetv.ui.LocalGuideDetailsVersion provides com.nuvio.tv.livetv.ui.GuideDetailsVersion(
            vm.guideGeneration.collectAsStateWithLifecycle().value, settings.epgOffsetMinutes
        ),
        com.nuvio.tv.livetv.ui.LocalChannelAbout provides { ch, title -> vm.channelAbout(ch, title) },
    ) {
    MuiTheme {
    MuiScale(designWidthDp = 1280f) {
    // Guide display > Background color: "Auto" keeps the new look's flat background; any other choice paints that backdrop.
    androidx.compose.runtime.SideEffect { Mui.backdrop = settings.guideBackdrop }
    val backdrop = if (full) Modifier.background(Color.Black) else Modifier.muiScreenBackground()
    val noPrevious = stringResource(R.string.remote_no_previous_channel)
    val overlayOpen = channelMenu != null || groupMenu != null || pinFor != null || toolsOpen || displayOpen || searchOpen ||
        pastShowsFor != null || guideShowMenu != null || guideProgramInfo != null || guideFixMatch != null ||
        playlistMenu != null || stationPicker != null
    // Observe the highlighted channel only inside the feed checks. A focus move should not
    // recompose the entire browse screen, even when duplicate grouping is enabled.
    if (!full && !overlayOpen && settings.groupDuplicateChannels) {
        val checks: @Composable () -> Unit = {
            lastChannel?.let { k -> com.nuvio.tv.livetv.ui.stationChecks(vm, k, ui.alternatives(k)) }
        }
        checks()
    }
    // Observe key activity only while a preview can return to full screen. Updating the
    // idle timer on key down/up should never invalidate the whole browse screen.
    var lastKeyAt by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(full, overlayOpen, pb.channelKey, windowFocused) {
        if (full || overlayOpen || !windowFocused || pb.channelKey == null) return@LaunchedEffect
        snapshotFlow { lastKeyAt }.collectLatest { last ->
            val wait = GUIDE_IDLE_FULL_SCREEN_MS - (System.currentTimeMillis() - last)
            delay(wait.coerceAtLeast(5_000L))
            if (last != lastKeyAt || vm.playbackState.value.channelKey == null || vm.playbackState.value.error != null) return@collectLatest
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Guide left alone for 2 min: full screen")
            goFull()
        }
    }
    LaunchedEffect(full, windowFocused) { lastKeyAt = System.currentTimeMillis() }
    val remoteUnavailable = stringResource(R.string.remote_action_unavailable)
    val favoriteAdded = stringResource(R.string.remote_favorite_added)
    val favoriteRemoved = stringResource(R.string.remote_favorite_removed)
    MuiGuideRemoteActions(
        enabled = !full && !overlayOpen,
        onChannelMenu = {
            val ch = lastChannel?.let { vm.channelByKey(it) }
            if (ch == null) LiveTvNotice.show(remoteUnavailable)
            else { channelMenuShow = null; channelMenu = ch }
        },
        onFullscreen = { if (pb.channelKey != null) goFull() else LiveTvNotice.show(remoteUnavailable) },
        onSearch = {
            com.nuvio.tv.livetv.ui.LiveTvSearchBridge.origin.value = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.GUIDE
            onFindInNuvio("")
        },
        onLastChannel = {
            vm.previousChannel()?.let { ch ->
                if (!vm.settings.value.showPreview || vm.settings.value.openFullscreenOnSelect) goFull(ch) else vm.preview(ch)
            } ?: LiveTvNotice.show(noPrevious)
        },
        onFavorite = {
            val ch = lastChannel?.let { vm.channelByKey(it) }
                ?.takeIf { it.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID }
            if (ch == null) LiveTvNotice.show(remoteUnavailable)
            else {
                val was = ch.key in vm.userState.value.favorites
                vm.toggleFavorite(ch)
                // The strings' one blank is the channel's name.
                LiveTvNotice.show((if (was) favoriteRemoved else favoriteAdded).format(ch.name))
            }
        },
        onStop = { if (pb.channelKey != null) vm.playback.stop() else LiveTvNotice.show(remoteUnavailable) },
    )
    Box(
        Modifier.fillMaxSize().muiKeySound().then(backdrop).onGloballyPositioned { rootPos = it.positionInWindow() }
            .onPreviewKeyEvent { e ->
                lastKeyAt = System.currentTimeMillis()
                if (full || overlayOpen) return@onPreviewKeyEvent false
                val native = e.nativeKeyEvent
                val down = e.type == KeyEventType.KeyDown
                val first = down && native.repeatCount == 0
                val playingNow = pb.channelKey != null
                // Play / Pause: straight to full screen on what is playing.
                if (first && playingNow && (e.key == Key.MediaPlayPause || e.key == Key.MediaPlay)) { goFull(); return@onPreviewKeyEvent true }
                // Stop: stops what is playing in the preview.
                if (native.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_STOP) {
                    if (first && playingNow) vm.playback.stop()
                    return@onPreviewKeyEvent playingNow
                }
                // The remote's Search button.
                if (first && e.key == Key.Search) {
                    com.nuvio.tv.livetv.ui.LiveTvSearchBridge.origin.value = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.GUIDE
                    onFindInNuvio("")
                    return@onPreviewKeyEvent true
                }
                // Menu / Info: the options of the channel the highlight is on.
                if (first && (e.key == Key.Menu || e.key == Key.Info)) {
                    val ch = lastChannel?.let { vm.channelByKey(it) } ?: return@onPreviewKeyEvent false
                    channelMenuShow = null
                    channelMenu = ch
                    return@onPreviewKeyEvent true
                }
                // Last channel: back to the one before.
                if (first && native.keyCode == android.view.KeyEvent.KEYCODE_LAST_CHANNEL) {
                    vm.previousChannel()?.let { ch ->
                        if (!vm.settings.value.showPreview || vm.settings.value.openFullscreenOnSelect) goFull(ch) else vm.preview(ch)
                    } ?: LiveTvNotice.show(noPrevious)
                    return@onPreviewKeyEvent true
                }
                // 0-9: type a channel number; the highlight goes there a moment after the last digit.
                if (down && native.keyCode in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9) {
                    if (native.repeatCount == 0 && numberBuffer.length < 5) numberBuffer += (native.keyCode - android.view.KeyEvent.KEYCODE_0).toString()
                    return@onPreviewKeyEvent true
                }
                // Hold Back: straight back to full screen on what is playing.
                if (e.key != Key.Back) return@onPreviewKeyEvent false
                when {
                    down && native.repeatCount == 0 && !native.isLongPress -> { backStartedHere = true; false }
                    // Remotes that repeat a held button: act while it is still held.
                    down -> {
                        if (!backStartedHere || !playingNow) return@onPreviewKeyEvent false
                        backStartedHere = false
                        // The rest of this Back press is swallowed, so letting go does not also count as a normal Back.
                        hostActivity?.longPressBackHeld?.value = true
                        goFull()
                        true
                    }
                    // Remotes that do not repeat (many Fire TV and Google TV remotes): half a second or more counts as a hold.
                    e.type == KeyEventType.KeyUp -> {
                        val started = backStartedHere
                        backStartedHere = false
                        if (started && playingNow && native.eventTime - native.downTime >= 500) { goFull(); true } else false
                    }
                    else -> false
                }
            },
    ) {
        Box(Modifier.fillMaxSize()) {
            if (!full) {
                MuiBrowse(
                    vm = vm, ui = ui, programs = programs, now = now, use24h = settings.use24HourClock,
                    favorites = user.favorites, playing = if (origin != null) playerChannel else playing, videoHeight = pb.videoHeight, tab = tab,
                    replayTitle = pb.catchupTitle,
                    guidePlayingKey = origin?.row ?: playing?.key,
                    qualities = if (settings.showQualityBadges) user.channelQuality else emptyMap(),
                    guessQuality = settings.showQualityBadges,
                    followKey = channelMenu?.key,
                    followGroup = groupMenu?.id,
                    channelState = channelState, groupState = groupState, reserveNavPill = reserveNavPill,
                    keepPosition = keepListPosition,
                    fromMenu = fullEnteredOn == null,
                    opening = !openedForFull && !wasFull,
                    focusKey = focusKey?.let { ui.rowKey(it) }, onFocusKeyUsed = { focusKey = null },
                    jumpGroup = jumpGroup, onJumpUsed = { jumpGroup = null },
                    groupFocusTick = groupFocusTick,
                    groupRestoreTick = groupRestoreTick,
                    promptOpen = searchOpen || pinFor != null,
                    searchSent = sentSearch != null,
                    searchReady = sentSearch != null && ui.selectedGroupId == ChannelGroup.SEARCH && ui.searchQuery == sentSearch,
                    onSearchShown = { sentSearch = null },
                    focusTick = focusTick,
                    onChannelFocus = { lastChannel = it },
                    onTab = { tab = it },
                    onSearch = { sentSearch = null; searchOpen = true },
                    onShowMenu = { ch, p ->
                        guideCellFocus = MuiFocusMemory.last
                        guideShowMenu = ch to p
                    },
                    guideEpochDay = guideEpochDay,
                    onGuideDay = { guideEpochDay = it },
                    onPastShows = { pastShowsFor = it },
                    settings = settings,
                    toolsFocus = toolsFocus,
                    onTools = { toolsOpen = true },
                    onFocusRestored = { focusKey = null },
                    onPickGroup = { g ->
                        if (g.locked) pinFor = g else { vm.selectGroup(g.id); jumpGroup = g.id }
                    },
                    onGroupMenu = { groupMenu = it },
                    onChannelOk = { ch ->
                        if (previewedBackupRow == ch.key) goFull()
                        else if (!settings.showPreview || settings.openFullscreenOnSelect || pb.playsLive(ch.key)) goFull(ch)
                        else vm.preview(ch)
                    },
                    onChannelMenu = { channelMenuShow = null; channelMenu = it },
                    onWatch = { ch -> goFull(ch) },
                    // The guide follows Show preview / open full screen on select too, as the classic guide does.
                    onGuideOk = { ch ->
                        if (previewedBackupRow == ch.key) goFull()
                        else if (!settings.showPreview || settings.openFullscreenOnSelect || pb.playsLive(ch.key)) goFull(ch)
                        else vm.previewGuideChannel(ch)
                    },
                    // With "Group duplicate channels" on, a copy's number goes to the row it is folded into.
                    guideJumpKey = guideJumpKey?.let { ui.rowKey(it) }, onGuideJumpUsed = { guideJumpKey = null },
                    onPlaylistMenu = { playlistMenu = it },
                    onWatchArchive = ::enterFullscreen,
                    onMounted = { onPlaying -> focusKey = if (onPlaying) origin?.row ?: playing?.key else null; groupFocusTick++ },
                    onPreviewRect = { previewRect = it },
                )
            }
            val r = previewRect
            // Inside MuiScale a dp is bigger or smaller than a real one: size the video from the scaled density.
            val sd = LocalDensity.current
            val videoModifier = when {
                full -> Modifier.fillMaxSize()
                // From the left edge in every language, as the box was measured: in Arabic and Hebrew the video started from
                // the right edge and landed beside its box.
                settings.showPreview && r != null -> Modifier
                    .align(androidx.compose.ui.AbsoluteAlignment.TopLeft)
                    .absoluteOffset { IntOffset((r.left - rootPos.x).roundToInt(), (r.top - rootPos.y).roundToInt()) }
                    .size(with(sd) { r.width.toDp() }, with(sd) { r.height.toDp() })
                    .clip(RoundedCornerShape(14.dp))
                else -> Modifier.size(1.dp)
            }
            // A recording/replay in full screen: a fresh surface (see archiveSurface).
            androidx.compose.runtime.key(full && archiveSurface) { LivePlayerSurface(
                player = vm.playback.player,
                subtitleAppearance = settings.subtitleAppearance,
                channelChanging = rememberChannelChanging(vm.playback),
                useSurfaceView = true,
                modifier = videoModifier,
                // The mini player has rounded corners like the panel around it; full screen is square.
                cornerRadiusPx = if (!full && settings.showPreview && r != null) with(sd) { 14.dp.toPx() } else 0f,
                onAttached = {
                    vm.playback.onSurfaceAttached()
                    if (full && archiveSurface) archiveAttached?.complete(Unit)
                },
                aspectMode = if (full) aspectModeOf(settings.aspectMode) else null,
                pictureShape = com.nuvio.tv.livetv.player.PictureShape.of(pb.channelKey?.let { shapes[it] }),
            ) }
            // Full screen: channels, catch-up, recordings, highlights and trailers all get the Modern play bar
            // (with every feature of the full player), drawn at real size times Interface size rather than
            // this screen's own scale.
            if (full) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalDensity provides androidx.compose.ui.unit.Density(realDensity.density * ModernPrefs.sizeFactor, realDensity.fontScale),
                ) {
                    com.nuvio.tv.livetv.ui.LiveTvPlayerScreen(
                        onBack = { exitFull(true) },
                        onStop = { vm.playback.stop(); exitFull(true, stop = true) },
                        onBackToGroups = { com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn(); exitFull(true) },
                        onOpenGuide = {
                            com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn()
                            com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn()
                            if (vm.catchup.value?.recordingId != null) vm.stopRecordingPlayback()
                            full = false; tab = 1
                        },
                        onFindInNuvio = {
                            com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn()
                            com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn()
                            full = false; onFindInNuvio("")
                        },
                        onOpenNuvioTitle = { t ->
                            com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn()
                            com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn()
                            full = false; onOpenNuvioTitle(t)
                        },
                        embedded = true,
                        onOpenSettings = onOpenSettings,
                        onOpenSportsMultiview = { panes -> onOpenSportsMultiview(panes, pb.channelKey) },
                        onOpenMultiview = { key ->
                            com.nuvio.tv.livetv.multiview.MultiviewQueue.preparePrimary(
                                vm.activeProfileId.value, key?.let(com.nuvio.tv.livetv.model.ChannelPlacement::baseKeyOf)
                            )
                            onOpenMultiview()
                        },
                        onOpenSportsGame = { id ->
                            com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn()
                            com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn()
                            onOpenSportsGame(id)
                        },
                        viewModel = vm,
                    )
                }
            }
        }

        channelMenu?.let { ch ->
            MuiChannelOptions(vm, ch, isFavorite = ch.key in user.favorites, channels = ui.channels, groupId = ui.selectedGroupId,
                streamCount = ui.alternatives(ch.key).size,
                onChooseStream = { channelMenu = null; channelMenuShow = null; stationPicker = ch },
                onWatchFull = { goFull() },
                onWatch = { c -> goFull(c) },
                onOpenSettings = onOpenSettings, onFindInNuvio = onFindInNuvio, onOpenNuvioTitle = onOpenNuvioTitle,
                pickedShow = channelMenuShow,
                onClose = { channelMenu = null; channelMenuShow = null; focusKey = lastChannel ?: playing?.key; focusTick++ })
        }
        groupMenu?.let { g -> MuiCategoryOptions(vm, g, onClose = { groupMenu = null; groupRestoreTick++ }) }
        pinFor?.let { g ->
            var pinWrong by remember(g.id) { mutableStateOf(0) }
            MuiPinDialog(
                title = stringResource(R.string.iptv_guide_pin_locked_title, g.title), subtitle = null, confirmLabel = stringResource(R.string.profile_pin_unlock_action),
                wrongCount = pinWrong,
                onDone = { pin ->
                    if (vm.unlockGroup(g, pin)) { vm.selectGroup(g.id); if (tab == 0) jumpGroup = g.id; pinFor = null }
                    else pinWrong++
                },
                onClose = { pinFor = null },
            )
        }
        if (searchOpen) {
            MuiTextPrompt(
                title = stringResource(R.string.mui_search_channels), initial = ui.searchQuery,
                onDone = { q ->
                    searchOpen = false
                    // An empty box only leaves search results: sent from any other group, it used to switch groups.
                    if (q.isBlank()) { if (ui.selectedGroupId == ChannelGroup.SEARCH) vm.leaveSearch() } else { vm.setSearchQuery(q); if (tab == 0) jumpGroup = ChannelGroup.SEARCH else sentSearch = q }
                },
                onClose = { searchOpen = false },
            )
        }
        pastShowsFor?.let { ch ->
            MuiArchiveSheet(
                vm, ch, onBack = { pastShowsFor = null },
                onPlay = { pastShowsFor = null; goFull() },
                onFindTitle = { t -> pastShowsFor = null; onOpenNuvioTitle(t) },
                onFindSearch = { q -> pastShowsFor = null; onFindInNuvio(q) },
            )
        }
        guideShowMenu?.let { (ch, opened) ->
            // A guide update can replace the show while its menu is open: Record and Remind me are for the new one.
            val p = opened?.let { guideMenuShow(programs[ch.key].orEmpty(), it, now) }
            MuiGuideShowMenu(
                vm, ch, p, now, settings.use24HourClock,
                onWatch = { c -> goFull(c) },
                onWatchArchive = ::enterFullscreen,
                onChannelMenu = { channelMenuShow = p; channelMenu = it },
                onProgramInfo = { guideProgramInfo = ch to it },
                onFixMatch = { guideFixMatch = ch to it },
                onClose = { guideShowMenu = null; restoreFocus(guideCellFocus) },
                onHandOff = { guideShowMenu = null },
            )
        }
        guideProgramInfo?.let { (ch, p) ->
            GuideProgramDescription(vm, ch, p) { guideProgramInfo = null; restoreFocus(guideCellFocus) }
        }
        guideFixMatch?.let { (ch, p) ->
            com.nuvio.tv.livetv.ui.GuideFixMatch(vm, p, ch) { guideFixMatch = null; restoreFocus(guideCellFocus) }
        }
        if (displayOpen) MuiGuideDisplayPanel(
            vm, onClose = { displayOpen = false; restoreFocus(toolsFocus) }, onSettings = onOpenSettings,
            startTab = if (tab == 0) MuiDisplayTab.GROUPS else MuiDisplayTab.GUIDE,
        )
        // Another channel picked while live TV is paused or behind live: changing loses that place.
        val leavePaused by vm.leavePaused.collectAsStateWithLifecycle()
        DisposableEffect(vm) {
            vm.canAskToLeave = true
            onDispose { vm.canAskToLeave = false; vm.answerLeavePaused(false) }
        }
        if (leavePaused != null) MuiLeavePausedDialog(
            onKeep = { vm.answerLeavePaused(false) },
            onLeave = { vm.answerLeavePaused(true) },
        )
        // A channel number being typed on the remote.
        if (numberBuffer.isNotEmpty()) {
            Box(Modifier.fillMaxSize().padding(top = 70.dp), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Mui.Card).padding(horizontal = 26.dp, vertical = 12.dp)) {
                    MuiText(numberBuffer, size = 34, weight = FontWeight.Bold)
                }
            }
        }
        // Choose stream: the copies of one station.
        stationPicker?.let { station ->
            com.nuvio.tv.livetv.ui.GroupedGuideChannelPicker(
                vm, station, ui.alternatives(station.key), programs, pb.channelKey, now,
                use24h = settings.use24HourClock,
                onDismiss = { stationPicker = null },
                onPick = { feed ->
                    stationPicker = null
                    val live = pb.playsLive(feed.key)
                    val fullscreen = !settings.showPreview || settings.openFullscreenOnSelect || live
                    if (!live) vm.previewBackup(feed, station, startFullscreen = fullscreen)
                    if (fullscreen) enterFullscreen()
                },
            )
        }
        // Hold OK on a playlist heading: rename it, and for add-on lists the guide matching and an update.
        playlistMenu?.let { id ->
            val names by vm.playlistNames.collectAsStateWithLifecycle()
            val addon by vm.addonPlaylists.collectAsStateWithLifecycle()
            val name = names[id]
            val matching = addon[id]
            when {
                name == null -> playlistMenu = null
                renamingPlaylist -> MuiTextPrompt(
                    title = stringResource(R.string.iptv_guide_rename_playlist_title),
                    initial = name,
                    hint = stringResource(R.string.iptv_guide_playlist_name_hint),
                    onDone = { vm.renamePlaylist(id, it); renamingPlaylist = false; playlistMenu = null },
                    onClose = { renamingPlaylist = false },
                )
                else -> MuiMenu(
                    title = name,
                    onClose = { playlistMenu = null },
                    items = buildList {
                        add(MuiItem(stringResource(R.string.iptv_guide_rename_playlist), icon = Icons.Filled.Edit) { renamingPlaylist = true })
                        if (matching != null) {
                            add(MuiItem(stringResource(if (matching) R.string.iptv_addon_guide_matching_on else R.string.iptv_addon_guide_matching_off)) {
                                vm.setGuideNameMatch(id, !matching); playlistMenu = null
                            })
                            add(MuiItem(stringResource(R.string.iptv_settings_update_now), icon = Icons.Filled.Sync) {
                                vm.updatePlaylistNow(id); playlistMenu = null
                            })
                        }
                    },
                )
            }
        }
        if (toolsOpen) {
            // Manage groups / Manage channels open in place of the menu; Back returns to their line.
            var managing by remember { mutableStateOf<String?>(null) }
            var toolsLine by remember { mutableIntStateOf(0) }
            val closeTools = { toolsOpen = false; restoreFocus(toolsFocus) }
            val group = ui.groups.firstOrNull { it.id == ui.selectedGroupId && it.id != ChannelGroup.SEARCH }
            when (managing) {
                "groups" -> MuiGroupVisibility(vm, onBack = { managing = null }, onDone = closeTools)
                "channels" -> MuiChannelVisibility(vm, onBack = { managing = null }, onDone = closeTools)
                else -> MuiMenu(
                    title = stringResource(R.string.mui_live_tv), subtitle = stringResource(R.string.mui_tools), onClose = closeTools,
                    focusIndex = toolsLine,
                    items = buildList {
                        add(MuiItem(stringResource(R.string.mui_search), hint = stringResource(R.string.mui_search_hint), icon = Icons.Filled.Search) {
                            toolsOpen = false
                            com.nuvio.tv.livetv.ui.LiveTvSearchBridge.origin.value = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.GUIDE
                            onFindInNuvio("")
                        })
                        add(MuiItem(stringResource(R.string.mui_disp_title), hint = stringResource(R.string.mui_disp_hint), icon = Icons.Filled.Tune) { toolsOpen = false; displayOpen = true })
                        if (ui.hasSources) {
                            add(MuiItem(stringResource(R.string.mui_tools_groups), hint = stringResource(R.string.mui_tools_groups_hint), icon = Icons.Filled.Visibility) { toolsLine = 2; managing = "groups" })
                            if (group != null) {
                                add(MuiItem(stringResource(R.string.mui_tools_channels), hint = stringResource(R.string.mui_tools_channels_hint, group.title), icon = Icons.Filled.Visibility) { toolsLine = 3; managing = "channels" })
                            }
                        }
                        add(MuiItem(stringResource(R.string.mui_live_tv_settings), icon = Icons.Filled.Settings) { toolsOpen = false; onOpenSettings() })
                        add(MuiItem(stringResource(R.string.mui_recordings), icon = Icons.Filled.RadioButtonChecked) { toolsOpen = false; onOpenRecordings() })
                        add(MuiItem(stringResource(R.string.mui_multiview), icon = Icons.Filled.GridView) { toolsOpen = false; onOpenMultiview() })
                        add(MuiItem(stringResource(R.string.mui_refresh_playlists_and_guide), icon = Icons.Filled.Refresh) { toolsOpen = false; vm.refresh() })
                    },
                )
            }
        }
    }
    }
    }
    }
}

@Composable
private fun MuiBrowse(
    vm: LiveTvViewModel,
    ui: com.nuvio.tv.livetv.ui.LiveTvUiState,
    programs: Map<String, List<EpgProgram>>,
    now: Long,
    use24h: Boolean,
    favorites: List<String>,
    playing: LiveChannel?,
    /** The past show playing instead of the channel live (null: live). */
    replayTitle: String? = null,
    guidePlayingKey: String?,
    videoHeight: Int,
    qualities: Map<String, String> = emptyMap(),
    /** Show the quality a channel's name announces while no played quality is known yet. */
    guessQuality: Boolean = false,
    /** The channel whose options drawer is open: while it is moved up or down the list follows it. */
    followKey: String? = null,
    /** The category whose options drawer is open: while it is moved the category list follows it. */
    followGroup: String? = null,
    tab: Int,
    channelState: LazyListState,
    groupState: LazyListState,
    reserveNavPill: Boolean,
    /** Coming back from full screen on the same channel: do not move the lists. */
    keepPosition: Boolean = false,
    fromMenu: Boolean,
    /** Live TV was just opened: "Open Live TV On" picks the group. */
    opening: Boolean,
    focusKey: String?,
    onFocusKeyUsed: () -> Unit,
    jumpGroup: String?,
    onJumpUsed: () -> Unit,
    groupFocusTick: Int,
    groupRestoreTick: Int,
    promptOpen: Boolean,
    searchSent: Boolean,
    searchReady: Boolean,
    onSearchShown: () -> Unit,
    focusTick: Int,
    onChannelFocus: (String) -> Unit,
    onTab: (Int) -> Unit,
    /** Search (the Search row at the top of the group lists): filters the guide to matching channels and shows. */
    onSearch: () -> Unit,
    /** A show's menu in the guide (the screen draws it, over everything). */
    /** Opens the Past shows panel of a channel with catch-up (board 43). */
    onPastShows: (LiveChannel) -> Unit = {},
    onShowMenu: (LiveChannel, EpgProgram?) -> Unit = { _, _ -> },
    guideEpochDay: Long?,
    onGuideDay: (Long) -> Unit,
    settings: com.nuvio.tv.livetv.model.LiveTvSettings = com.nuvio.tv.livetv.model.LiveTvSettings(),
    toolsFocus: FocusRequester,
    onTools: () -> Unit,
    onFocusRestored: () -> Unit,
    onPickGroup: (ChannelGroup) -> Unit,
    onGroupMenu: (ChannelGroup) -> Unit,
    onChannelOk: (LiveChannel) -> Unit,
    /** OK on a channel or a show on now in the guide. */
    onGuideOk: (LiveChannel) -> Unit = onChannelOk,
    guideJumpKey: String? = null,
    onGuideJumpUsed: () -> Unit = {},
    /** Hold OK on a playlist heading: that playlist's menu. */
    onPlaylistMenu: (String) -> Unit = {},
    onChannelMenu: (LiveChannel) -> Unit,
    onWatch: (LiveChannel) -> Unit,
    onWatchArchive: () -> Unit,
    /** The page is ready for the highlight: on the playing channel (true), or on the group when that channel isn't in it. */
    onMounted: (onPlaying: Boolean) -> Unit,
    onPreviewRect: (Rect?) -> Unit,
) {
    val channelReq = remember { FocusRequester() }
    val wrapReq = remember { FocusRequester() }
    var wrapKey by remember { mutableStateOf<String?>(null) }
    var focusedIdx by remember { mutableIntStateOf(-1) }
    var heldAtTopSince by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    /** A tap on Up / Down at an end of the channel list: where it goes round to, once the key comes back up. */
    var endTap by remember { mutableStateOf<Int?>(null) }
    val groupReq = remember { FocusRequester() }
    val tabReq0 = remember { FocusRequester() }
    val tabReq1 = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val k = LocalMuiK.current
    val groupRowPx = with(density) { 53.dp.toPx() }
    val channelRowPx = with(density) { 55.dp.toPx() }

    // Moving a channel up or down from its options: the list keeps that channel in the middle, in view,
    // while the drawer is open (the rows underneath change places, the cursor does not jump).
    val followIdx = if (followKey != null) ui.channels.indexOfFirst { it.key == followKey } else -1
    var followSeen by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    LaunchedEffect(followKey, followIdx) {
        if (followKey == null) { followSeen = -1; return@LaunchedEffect }
        val before = followSeen
        followSeen = followIdx
        if (before >= 0 && followIdx >= 0 && before != followIdx) {
            withFrameNanos { }
            channelState.centerOn(followIdx, channelRowPx)
        }
    }

    // While the navigation menu is open it owns the remote: nothing here may pull the focus back.
    val sidebarOpen by rememberUpdatedState(com.nuvio.tv.LocalSidebarExpanded.current)
    var browseHasFocus by remember { mutableStateOf(false) }
    var cardsHasFocus by remember { mutableStateOf(false) }
    var groupsHasFocus by remember { mutableStateOf(false) }

    /** Puts the focus on the first of [reqs] that takes it, retrying while rows are still being composed. */
    suspend fun grab(vararg reqs: FocusRequester): Boolean {
        repeat(10) {
            if (sidebarOpen) return false
            for (r in reqs) {
                runCatching { r.requestFocus() }
                withFrameNanos { }
                if (browseHasFocus) return true
            }
            delay(60)
        }
        return false
    }

    val groups = remember(ui.groups, ui.selectedGroupId) {
        ui.groups.filter { it.id != ChannelGroup.SEARCH || it.id == ui.selectedGroupId }
    }
    // Search is the first row of the category list, above Favorites; null stands for it until a search is on.
    // Playlist headings (Settings › Live TV › Groups › Group by playlist), folded ones staying folded (saved).
    val collapsed by vm.collapsedPlaylists.collectAsStateWithLifecycle()
    val playlistNames by vm.playlistNames.collectAsStateWithLifecycle()
    val rows: List<MuiGroupEntry> = remember(groups, collapsed, playlistNames, settings.groupPlaylistHeadings) {
        val search = groups.firstOrNull { it.id == ChannelGroup.SEARCH }
        listOf(MuiGroupEntry(search)) + muiGroupEntries(groups, settings.groupPlaylistHeadings, collapsed, playlistNames)
    }
    /** Where the selected group is in the list (its playlist's heading while that playlist is folded). */
    fun selIdx(): Int = muiSelectedIndex(rows, ui.selectedGroupId, groups)

    // Moving a category from its options: the category list keeps that category in the middle, in view.
    val followGroupIdx = if (followGroup != null) rows.indexOfFirst { it.heading == null && it.group?.id == followGroup } else -1
    var followGroupSeen by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    LaunchedEffect(followGroup, followGroupIdx) {
        if (followGroup == null) { followGroupSeen = -1; return@LaunchedEffect }
        val before = followGroupSeen
        followGroupSeen = followGroupIdx
        if (before >= 0 && followGroupIdx >= 0 && before != followGroupIdx) {
            withFrameNanos { }
            groupState.centerOn(followGroupIdx, groupRowPx)
        }
    }

    // On arriving (also when coming back from full screen): show the playing channel's group, centre
    // it in the category list, and centre the playing channel in the channel list.
    var arrivalGroup by remember { mutableStateOf<String?>(null) }
    var arrivalKnown by remember { mutableStateOf(playing == null || keepPosition) }
    var arrival by remember { mutableStateOf(playing != null && !keepPosition) }
    var groupCentered by remember { mutableStateOf(keepPosition) }
    // Opened on Favorites / the default group while a channel from another group plays: the highlight goes on the group.
    var openedElsewhere by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (opening && !keepPosition) {
            // Nothing to show yet (the app just started): the remote gets its place now, the group follows.
            val early = playing == null && ui.groups.none { it.count > 0 }
            if (early) onMounted(true)
            // Favorites or Default group: Live TV starts there every time it's opened (as in the classic guide),
            // not on the group from earlier or the playing channel's group.
            if (!vm.opensOnLastGroup()) {
                val group = vm.openingGroup()
                if (group != null) {
                    arrivalGroup = group
                    if (vm.uiState.value.selectedGroupId != group) groupCentered = false
                    vm.selectGroup(group)
                    // Until its channels are on screen, so the highlight doesn't land on the group before.
                    kotlinx.coroutines.withTimeoutOrNull(2_000L) { vm.uiState.first { it.selectedGroupId == group } }
                    withFrameNanos { }
                    withFrameNanos { }
                }
                arrivalKnown = true
                val onPlaying = playing == null || vm.uiState.value.channels.any { it.key == guidePlayingKey }
                if (!onPlaying) { arrival = false; openedElsewhere = true }
                if (!early) onMounted(onPlaying)
                return@LaunchedEffect
            }
            if (early) return@LaunchedEffect
        }
        arrivalGroup = if (keepPosition) null else playing?.let { vm.groupToShow(it, fromMenu) }
        arrivalKnown = true
        arrivalGroup?.let { vm.selectGroup(it) }
        onMounted(true)
    }
    LaunchedEffect(ui.selectedGroupId, rows.size, arrivalKnown) {
        if (groupCentered || !arrivalKnown) return@LaunchedEffect
        val idx = selIdx()
        if (idx < 0) return@LaunchedEffect
        if (arrivalGroup != null && ui.selectedGroupId != arrivalGroup) return@LaunchedEffect
        groupState.centerOn(idx, groupRowPx)
        groupCentered = true
    }
    // OK on a category: once its channels are in, jump to the first one. Also when that category is the one
    // already selected (nothing loads then, so this runs straight away). The focus is taken BEFORE the request
    // is cleared: clearing it first restarted this effect and cancelled the focus move half way.
    LaunchedEffect(jumpGroup, ui.selectedGroupId, ui.channels) {
        val target = jumpGroup ?: return@LaunchedEffect
        if (ui.selectedGroupId == target && ui.channels.isNotEmpty()) {
            onFocusKeyUsed() // a stale "focus this channel" would leave the first row without the focus target
            wrapKey = null // so would having gone round the end of the list onto it
            channelState.scrollToItem(0)
            withFrameNanos { }
            withFrameNanos { }
            var landed = false
            repeat(10) {
                if (landed || sidebarOpen) return@repeat
                runCatching { channelReq.requestFocus() }
                withFrameNanos { }
                if (browseHasFocus && !groupsHasFocus) landed = true else delay(60)
            }
            onJumpUsed()
        }
    }
    LaunchedEffect(jumpGroup) { if (jumpGroup != null) channelState.scrollToItem(0) }
    // Focus a given channel (the playing one on arrival, the one you were on after a menu closes).
    // Falls back to the category list and then the tabs, so the focus is never left nowhere.
    LaunchedEffect(focusKey, focusTick, ui.channels) {
        val key = focusKey ?: return@LaunchedEffect
        val idx = ui.channels.indexOfFirst { it.key == key }
        if (idx >= 0) {
            val shown = channelState.layoutInfo.visibleItemsInfo.any { it.index == idx }
            if (arrival || !shown) channelState.centerOn(idx, channelRowPx)
            arrival = false
            withFrameNanos { }
            withFrameNanos { }
            grab(channelReq, groupReq, if (tab == 1) tabReq1 else tabReq0)
        } else if (ui.channels.isNotEmpty() || !ui.hasSources) {
            grab(groupReq, tabReq0)
        } else return@LaunchedEffect
        onFocusRestored()
    }
    LaunchedEffect(groupFocusTick) {
        if (groupFocusTick > 0 && (playing == null || openedElsewhere)) {
            if (tab == 1) {
                // The category list is not mounted in Guide. While its first rows load,
                // let the remote land on Guide without taking focus back when data arrives.
                if (ui.channels.isEmpty() && !browseHasFocus) grab(tabReq1)
                return@LaunchedEffect
            }
            val idx = selIdx().coerceAtLeast(0)
            groupState.centerOn(idx, groupRowPx)
            delay(60)
            grab(groupReq, tabReq0)
        }
    }
    LaunchedEffect(groupRestoreTick) {
        if (groupRestoreTick > 0 && tab == 0) {
            val idx = selIdx()
            if (idx >= 0 && groupState.layoutInfo.visibleItemsInfo.none { it.index == idx }) groupState.centerOn(idx, groupRowPx)
            delay(40)
            grab(groupReq, tabReq0)
        }
    }

    // Back inside the channel list (or the preview) goes to the categories; Back there does what it always did.
    BackHandler(enabled = tab == 0 && cardsHasFocus && !groupsHasFocus) {
        scope.launch {
            val idx = selIdx()
            if (idx >= 0 && groupState.layoutInfo.visibleItemsInfo.none { it.index == idx }) groupState.centerOn(idx, groupRowPx)
            withFrameNanos { }
            grab(groupReq, tabReq0)
        }
    }

    if (tab == 0 && com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) {
        val block by remember(channelState) {
            androidx.compose.runtime.derivedStateOf { channelState.firstVisibleItemIndex / 8 }
        }
        com.nuvio.tv.livetv.ui.ChannelGuideWindow(vm, ui.channels, block * 8, now, settings.epgOffsetMinutes)
    }
    if (tab == 0) PrefetchLogos(channelState, remember(ui.channels) { ui.channels.map { it.logo } })
    val clock = remember(now / 60_000L, use24h) {
        SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(now)) + " · " + formatClock(now, use24h)
    }
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val firstGuideDate = Instant.ofEpochMilli(now - settings.epgPastHours.coerceAtLeast(1) * 3_600_000L).atZone(zone).toLocalDate()
    val lastGuideDate = today.plusDays(settings.epgFutureDays.coerceAtLeast(1).toLong())
    val guideDate = guideEpochDay?.let { if (it == GUIDE_TODAY) today else LocalDate.ofEpochDay(it) }?.coerceIn(firstGuideDate, lastGuideDate)
    // Guide preview sizing contributed by ghbarker (2026) for Nuvio + IPTV.
    // https://github.com/homelessbrian/NuvioPlusIPTV/pull/383
    // The preview and the toolbar share the same end column. Without artwork the
    // picture can use the full bar and its gap, even in the smaller header.
    val guide = tab == 1
    val panelHeight = if (settings.smallHeader) 104.dp else 156.dp
    val previewWidth = if (guide && settings.showPreview) {
        (panelHeight + MuiTopBarRowHeight + 23.dp + guidePreviewDrop(LocalLayoutDirection.current, settings.smallHeader)) * (16f / 9f)
    } else 0.dp
    val endInset = if (previewWidth > 0.dp) previewWidth + 20.dp else 0.dp
    // Design frame: the same margin on both sides (and the bottom), so Channels and Guide line up; the pills sit 27
    // from the top. Only the guide's shows run on to the right and bottom edges of the screen, like the rows in Sports:
    // stopping short of them, the empty strip after the fade made the fade look more than twice as wide. (The guide runs
    // left to right in every language, so these are the real left and right.) A chosen number of rows fills the space
    // exactly and has no fade, so it keeps its small gap at the bottom.
    val guideToEdge = guide && com.nuvio.tv.livetv.model.GuideRowCounts.normalize(settings.guideRows) == com.nuvio.tv.livetv.model.GuideRowCounts.AUTO
    Column(
        Modifier.fillMaxSize().muiTopBarInset(reserveNavPill, 27.dp, 50.dp)
            .absolutePadding(left = MuiMargin, right = if (guide) 0.dp else MuiMargin, bottom = if (guideToEdge) 0.dp else if (guide) 4.dp else MuiMargin)
            .onFocusChanged { browseHasFocus = it.hasFocus }
            .muiHoldLeftStopsAtEdge(),
    ) {
        // ---- top bar: coming up from the lists always lands on the tab you are on
        Row(
            // The floating navigation pill sits in the top-left corner: the tabs start after its measured edge.
            Modifier.fillMaxWidth().absolutePadding(right = if (guide) MuiMargin else 0.dp).height(MuiTopBarRowHeight).padding(end = endInset).muiNavPillInset(reserveNavPill, MuiMargin)
                .focusProperties { enter = { if (tab == 1) tabReq1 else tabReq0 } }
                .focusGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Down from the Channels tab lands on the category you are in, not on whichever row is below it.
            val downToList = Modifier.onPreviewKeyEvent { e ->
                if (tab == 0 && e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) {
                    scope.launch {
                        val idx = selIdx()
                        if (idx >= 0 && groupState.layoutInfo.visibleItemsInfo.none { it.index == idx }) groupState.centerOn(idx, groupRowPx)
                        withFrameNanos { }
                        grab(groupReq, channelReq)
                    }
                    true
                } else false
            }
            // Like the round top buttons: the tab you are on shows its name, the other is just its icon until highlighted.
            MuiTopRound(Icons.Filled.CalendarMonth, stringResource(R.string.iptv_settings_guide), selected = tab == 1, modifier = downToList, requester = tabReq1, showName = tab == 1, onClick = { onTab(1) })
            Spacer(Modifier.width(10.dp))
            MuiTopRound(Icons.Filled.Tv, stringResource(R.string.iptv_settings_channels), selected = tab == 0, modifier = downToList, requester = tabReq0, showName = tab == 0, onClick = { onTab(0) })
            if (guide) {
                Spacer(Modifier.width(MuiTopBarGap))
                MuiRoundButton(Icons.Filled.Search, stringResource(R.string.nav_search), size = MuiTopBarHeight, onClick = onSearch)
                Spacer(Modifier.width(MuiTopBarGap))
            } else Spacer(Modifier.weight(1f))
            MuiTopRound(Icons.Filled.Tune, stringResource(R.string.mui_guide_tools), requester = toolsFocus, onClick = onTools)
            Spacer(Modifier.width(18.dp))
            if (guide) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    val guideFilters = vm.guideFilters.collectAsStateWithLifecycle().value
                    val compact = maxWidth < if (guideFilters.active) 395.dp else 205.dp
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MuiBarClock(if (compact) formatClock(now, use24h) else clock)
                        if (guideFilters.active) {
                            val coverage by vm.guideFilterCoverage.collectAsStateWithLifecycle()
                            val status = com.nuvio.tv.livetv.ui.guideListingFilterStatus(guideFilters, coverage)
                            val language = if (guideFilters.listings == com.nuvio.tv.livetv.model.GuideListings.ALL)
                                " · " + com.nuvio.tv.livetv.ui.guideLanguageLabel(guideFilters.language) else ""
                            Spacer(Modifier.width(14.dp))
                            MuiText(
                                status ?: (stringResource(R.string.livetv_guide_filtered) + language),
                                size = 14, weight = FontWeight.SemiBold, color = Mui.accent
                            )
                        }
                    }
                }
            } else MuiBarClock(clock)
        }
        Spacer(Modifier.height(if (tab == 1) 8.dp else 29.dp))

        if (tab == 1) {
            val loadingChannels = if (ui.channels.isEmpty()) {
                val status by vm.status.collectAsStateWithLifecycle()
                // A prepared guide always has its Search group, even with zero channels.
                ui.groups.isEmpty() || (ui.hasSources && !status.loadedOnce && status.error == null)
            } else false
            MuiGuide(
                vm = vm, channels = ui.channels, programs = programs, now = now, use24h = use24h,
                loadingChannels = loadingChannels,
                playingKey = guidePlayingKey,
                groupTitle = groups.firstOrNull { it.id == ui.selectedGroupId }?.title ?: "",
                groupId = ui.selectedGroupId,
                onWatch = onWatch, onWatchArchive = onWatchArchive, onChannelMenu = onChannelMenu,
                pickedDate = guideDate,
                onPreviewRect = onPreviewRect, playing = playing, previewWidth = previewWidth,
                groups = groups,
                onPickLocked = onPickGroup,
                onGroupMenu = onGroupMenu,
                onSearch = onSearch,
                searchQuery = ui.searchQuery,
                searchingShows = ui.searchingShows,
                onShowMenu = onShowMenu,
                onBackToToday = { onGuideDay(GUIDE_TODAY) },
                onUpToTabs = { runCatching { tabReq1.requestFocus() } },
                onChannelOk = onGuideOk, onChannelFocus = onChannelFocus,
                jumpKey = guideJumpKey, onJumpUsed = onGuideJumpUsed,
                onPlaylistMenu = onPlaylistMenu,
                groupRestoreTick = groupRestoreTick, promptOpen = promptOpen,
                searchSent = searchSent, searchReady = searchReady, onSearchShown = onSearchShown,
            )
            return@Column
        }

        Row(
            Modifier.fillMaxSize().onFocusChanged { cardsHasFocus = it.hasFocus },
            horizontalArrangement = Arrangement.spacedBy(17.dp),
        ) {
            // ---- categories
            val categoryFocus = remember(groupState, scope) { MuiCategoryFocus(groupState, scope) }
            Box(Modifier.weight(260f).fillMaxHeight().muiCard().onFocusChanged { groupsHasFocus = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    event.key == Key.DirectionUp && event.type == KeyEventType.KeyDown && categoryFocus.up(rows) { false }
                }) {
                MuiCenterScroll {
                LazyColumn(
                    Modifier.fillMaxSize().muiRememberFocus(groupReq), state = groupState,
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 7.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    itemsIndexed(rows, key = { _, e -> e.key }) { i, e ->
                        val holdsSelected = if (e.heading != null) groups.any { it.id == ui.selectedGroupId && it.section == e.heading }
                            else e.group?.id == ui.selectedGroupId
                        val selectedTarget = holdsSelected && (e.heading == null || e.heading in collapsed)
                        val requester = if (selectedTarget) groupReq else remember(e.key) { FocusRequester() }
                        val categoryModifier = categoryFocus.attach(e.key, requester).then(
                            if (i == rows.lastIndex) Modifier.focusProperties { down = FocusRequester.Cancel } else Modifier
                        )
                        if (e.heading != null) {
                            MuiPlaylistHeading(
                                e, folded = e.heading in collapsed, holdsSelected = holdsSelected,
                                requester = requester, modifier = categoryModifier,
                                onOk = { vm.togglePlaylistCollapsed(e.heading) },
                                onLong = { onPlaylistMenu(e.heading) },
                            )
                            return@itemsIndexed
                        }
                        val g = e.group
                        val selected = g != null && g.id == ui.selectedGroupId
                        CategoryRow(
                            g, selected, requester,
                            showCount = settings.showGroupCounts, showIcon = settings.groupIcons,
                            modifier = categoryModifier,
                            onOk = { if (g == null || g.id == ChannelGroup.SEARCH) onSearch() else onPickGroup(g) },
                            onLong = { if (g != null && g.id != ChannelGroup.SEARCH) onGroupMenu(g) },
                        )
                    }
                }
                }
                ListFade(groupState, Modifier.align(Alignment.BottomCenter))
            }

            // ---- channels
            val towardCategories = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Key.DirectionRight else Key.DirectionLeft
            Box(
                Modifier.weight(458f).fillMaxHeight().muiCard()
                    // Left (the way to the categories) goes to the category you are in, centred in its list,
                    // never to whichever category happens to sit level with the channel.
                    .onPreviewKeyEvent { e ->
                        // Up / Down at the ends of the list: a tap goes round to the other end; holding stops at the
                        // end, and Up held on at the first channel goes up to the tabs (onto the tab you are on).
                        val upKey = e.key == Key.DirectionUp
                        val vertical = upKey || e.key == Key.DirectionDown
                        // A tap at an end goes round once the key comes back up; a hold (the key repeating) stays
                        // put, and Up held on there goes up to the tabs. Going round on the first key event made a
                        // hold impossible: the list had already jumped to the other end.
                        if (vertical && e.type == KeyEventType.KeyUp) {
                            heldAtTopSince = 0L
                            val to = endTap ?: return@onPreviewKeyEvent false
                            endTap = null
                            // A hold on a remote that sends no repeats: stay at the end, or go up to the tabs.
                            if (guideKeyWasHeld(e.nativeKeyEvent.downTime, e.nativeKeyEvent.eventTime)) {
                                if (upKey) runCatching { tabReq0.requestFocus() }
                                return@onPreviewKeyEvent true
                            }
                            scope.launch {
                                wrapKey = ui.channels.getOrNull(to)?.key ?: return@launch
                                channelState.scrollToItem(if (to > 0) (to - 6).coerceAtLeast(0) else 0)
                                withFrameNanos { }
                                withFrameNanos { }
                                runCatching { wrapReq.requestFocus() }
                            }
                            return@onPreviewKeyEvent true
                        }
                        if (vertical && e.type == KeyEventType.KeyDown && ui.channels.isNotEmpty()) {
                            val atEnd = if (upKey) focusedIdx == 0 else focusedIdx == ui.channels.lastIndex
                            if (!atEnd || focusedIdx < 0) { heldAtTopSince = 0L; endTap = null; return@onPreviewKeyEvent false }
                            if (e.nativeKeyEvent.repeatCount == 0) {
                                val to = if (upKey) ui.channels.lastIndex else 0
                                endTap = to.takeIf { it != focusedIdx }
                            } else {
                                endTap = null
                                if (upKey) {
                                    val t = android.os.SystemClock.uptimeMillis()
                                    if (heldAtTopSince == 0L) heldAtTopSince = t
                                    else if (t - heldAtTopSince > 400L) { heldAtTopSince = 0L; runCatching { tabReq0.requestFocus() } }
                                }
                            }
                            return@onPreviewKeyEvent true
                        }
                        // CH+ / CH- and Page Up / Down: eight channels at a time.
                        val pageUp = e.key == Key.PageUp || e.key == Key.ChannelUp
                        if ((pageUp || e.key == Key.PageDown || e.key == Key.ChannelDown) && ui.channels.isNotEmpty()) {
                            if (e.type == KeyEventType.KeyDown && focusedIdx >= 0) {
                                val to = (focusedIdx + if (pageUp) -8 else 8).coerceIn(0, ui.channels.lastIndex)
                                if (to != focusedIdx) scope.launch {
                                    wrapKey = ui.channels[to].key
                                    channelState.scrollToItem(if (to > 0) (to - 6).coerceAtLeast(0) else 0)
                                    withFrameNanos { }
                                    withFrameNanos { }
                                    runCatching { wrapReq.requestFocus() }
                                }
                            }
                            return@onPreviewKeyEvent true
                        }
                        if (e.key == towardCategories) {
                            if (e.type == KeyEventType.KeyDown) {
                                scope.launch {
                                    val idx = selIdx()
                                    if (idx >= 0) groupState.centerOn(idx, groupRowPx)
                                    withFrameNanos { }
                                    grab(groupReq, tabReq0)
                                }
                            }
                            true
                        } else false
                    },
            ) {
                if (ui.channels.isEmpty() && !(ui.selectedGroupId == ChannelGroup.SEARCH && ui.searchingShows)) {
                    MuiText(
                        muiEmptyChannelsText(vm, ui.selectedGroupId, ui.searchQuery, ui.hasSources),
                        size = 17, color = Mui.Dim, maxLines = 6, modifier = Modifier.padding(24.dp),
                    )
                }
                MuiCenterScroll {
                LazyColumn(
                    Modifier.fillMaxSize().muiRememberFocus(channelReq), state = channelState,
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    itemsIndexed(ui.channels, key = { _, c -> c.key }) { i, ch ->
                        val isFirstOrTarget = if (focusKey != null) ch.key == focusKey else ch.key == ui.channels.first().key
                        // Before it has ever played, the quality its own name or category announces (no network).
                        val guessedQuality = if (guessQuality) remember(ch.key, ch.name, ch.group) { com.nuvio.tv.livetv.model.QualityGuess.of(ch.name, ch.group) } else null
                        ChannelRow(
                            ch = ch, list = programs[ch.key], now = now,
                            playing = ch.key == guidePlayingKey && settings.markPlayingChannel, favorite = ch.key in favorites, quality = qualities[ch.key] ?: guessedQuality,
                            requester = if (ch.key == wrapKey) wrapReq else if (isFirstOrTarget) channelReq else null,
                            settings = settings,
                            // The ends of the list never jump to the tabs or to some category (the key handler above
                            // wraps a tap round to the other end instead).
                            modifier = Modifier.focusProperties {
                                if (i == 0) up = FocusRequester.Cancel
                                if (i == ui.channels.lastIndex) down = FocusRequester.Cancel
                            },
                            onOk = { onChannelOk(ch) }, onLong = { onChannelMenu(ch) },
                            onFocus = { focusedIdx = i; onChannelFocus(ch.key); if (wrapKey != null && wrapKey != ch.key) wrapKey = null },
                        )
                    }
                }
                }
                ListFade(channelState, Modifier.align(Alignment.BottomCenter))
            }

            // ---- preview + info
            Box(Modifier.weight(387f).fillMaxHeight().muiCard()) {
                PreviewInfo(
                    playing = playing, replayTitle = replayTitle, programs = programs, now = now, use24h = use24h,
                    quality = qualityLabel(videoHeight),
                    onOptions = { playing?.let(onChannelMenu) }, onRect = onPreviewRect,
                    onPastShows = { playing?.let(onPastShows) },
                )
            }
        }
    }
}

/** Scrolls so that item [index] lands in the middle of the list (or as near as the ends allow). */
private suspend fun LazyListState.centerOn(index: Int, rowPx: Float) {
    val view = layoutInfo.viewportSize.height.toFloat()
    val rows = if (view > 0f) view / rowPx else 8f
    scrollToItem((index - ((rows - 1f) / 2f).toInt()).coerceAtLeast(0))
}

/** 1080 / 720 / 4K label from the stream's height, or null when it is not known yet. */
internal fun qualityLabel(height: Int): String? = when {
    height >= 2000 -> "4K"
    height >= 1000 -> "1080p"
    height >= 700 -> "720p"
    height > 0 -> "${height}p"
    else -> null
}

/**
 * The soft fade where the lists run off the bottom of their card, the same strip as the guide's. Only the row cut off
 * there fades, never a whole one (it can be the row you are on), so there is none at the end of a list.
 */
@Composable
private fun ListFade(state: LazyListState, modifier: Modifier = Modifier) {
    val strip = muiFadePx()
    val card = Mui.Card
    Box(
        modifier.fillMaxWidth().height(muiFade()).drawBehind {
            val h = strip.coerceAtMost(state.cutOffRowPx().toFloat())
            if (h > 0f) drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(listOf(card.copy(alpha = 0f), card), startY = size.height - h, endY = size.height),
                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h),
            )
        },
    )
}

/** A vector icon for categories that have no country flag, picked from the words in the title. */
internal fun categoryIcon(title: String): ImageVector {
    val t = title.lowercase()
    return when {
        listOf("sport", "football", "soccer", "match", "liga", "premier", "nba", "nfl", "ufc", "dazn", "bein").any { it in t } -> Icons.Filled.SportsSoccer
        listOf("movie", "cinema", "film", "vod").any { it in t } -> Icons.Filled.Movie
        listOf("news", "info", "actualit").any { it in t } -> Icons.Filled.Info
        listOf("kid", "child", "cartoon", "junior", "anime").any { it in t } -> Icons.Filled.ChildCare
        listOf("music", "musique", "mtv", "hits").any { it in t } -> Icons.Filled.MusicNote
        listOf("radio").any { it in t } -> Icons.Filled.Radio
        listOf("doc", "discovery", "nature", "history", "explor").any { it in t } -> Icons.Filled.Explore
        listOf("world", "global", "inter", "4k", "uhd", "hd").any { it in t } -> Icons.Filled.Public
        else -> Icons.Filled.Tv
    }
}

@Composable
private fun CategoryRow(
    g: ChannelGroup?,
    selected: Boolean,
    requester: FocusRequester?,
    modifier: Modifier = Modifier,
    /** Show Channel Counts (Settings › Live TV › Groups). */
    showCount: Boolean = true,
    /** Group icons (Settings › Live TV › Groups): the flag or icon in front of the name. */
    showIcon: Boolean = true,
    onOk: () -> Unit,
    onLong: () -> Unit,
) {
    MuiFocusBox(
        modifier.fillMaxWidth(), shape = MuiListTileShape, scale = 1f, ring = false,
        requester = requester, onClick = onOk, onLong = onLong, fill = Mui.Focus,
    ) { focused ->
        val lit = selected || focused
        val accent = Mui.accent
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(MuiListTileShape)
                // The category you are in stays tinted in the accent colour with a bar at its edge,
                // whichever list the cursor is in.
                .background(if (selected) accent.copy(alpha = 0.16f) else Color.Transparent)
                .drawBehind {
                    if (selected) {
                        drawRoundRect(
                            accent, Offset(0f, size.height * 0.24f), Size(4.dp.toPx(), size.height * 0.52f),
                            androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        )
                    }
                }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // A 24 px slot so every name lines up: Search / Favorites / Recents / All channels have
            // their own icon, countries their flag, everything else an icon picked from its name.
            if (showIcon) Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                val tint = if (lit) Mui.Text else Mui.Dim
                when (g?.id) {
                    null, ChannelGroup.SEARCH -> Icon(Icons.Filled.Search, null, tint = tint, modifier = Modifier.size(22.dp))
                    ChannelGroup.FAVORITES -> Icon(Icons.Filled.Star, null, tint = Mui.Star, modifier = Modifier.size(22.dp))
                    ChannelGroup.RECENT -> Icon(Icons.Filled.History, null, tint = tint, modifier = Modifier.size(22.dp))
                    ChannelGroup.ALL -> Icon(Icons.Filled.GridView, null, tint = tint, modifier = Modifier.size(20.dp))
                    else -> {
                        val title = g?.title.orEmpty()
                        val flag = remember(title) { ModernPrefs.flags && MuiFlags.detect(title) != null }
                        if (flag) MuiFlagFor(title, 24.dp)
                        else Icon(categoryIcon(title), null, tint = tint, modifier = Modifier.size(21.dp))
                    }
                }
            }
            if (showIcon) Spacer(Modifier.width(15.dp))
            MuiText(
                when (g?.id) { null -> stringResource(R.string.mui_search); ChannelGroup.RECENT -> stringResource(R.string.mui_recents); else -> g?.title.orEmpty() },
                size = 17, weight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (lit) Mui.Text else Mui.Dim, modifier = Modifier.weight(1f),
            )
            if (g?.locked == true) Icon(Icons.Filled.Lock, null, tint = Mui.Dim, modifier = Modifier.padding(end = 6.dp).size(15.dp))
            if (g != null && showCount) MuiText("${g.count}", size = 16, weight = FontWeight.SemiBold, color = Mui.Dim)
        }
    }
}

@Composable
private fun ChannelRow(
    ch: LiveChannel,
    list: List<EpgProgram>?,
    now: Long,
    playing: Boolean,
    favorite: Boolean,
    quality: String? = null,
    requester: FocusRequester?,
    modifier: Modifier = Modifier,
    /** Show Channel Numbers / Logos / Names (Settings › Live TV › Channels). */
    settings: com.nuvio.tv.livetv.model.LiveTvSettings = com.nuvio.tv.livetv.model.LiveTvSettings(),
    onOk: () -> Unit,
    onLong: () -> Unit,
    onFocus: () -> Unit,
) {
    val cur = list?.firstOrNull { now >= it.startMs && now < it.stopMs }
    MuiFocusBox(
        modifier.fillMaxWidth(), shape = MuiListTileShape, scale = 1f, ring = false,
        requester = requester, onClick = onOk, onLong = onLong, fill = Mui.Focus,
        onFocusChange = { if (it) onFocus() },
    ) { focused ->
        val accent = Mui.accent
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(MuiListTileShape)
                .background(if (playing) accent.copy(alpha = 0.16f) else Color.Transparent)
                .drawBehind {
                    // The cursor: a bold accent bar at the row's edge while you browse channels.
                    if (focused) {
                        drawRoundRect(
                            accent, Offset(0f, size.height * 0.18f), Size(5.dp.toPx(), size.height * 0.64f),
                            androidx.compose.ui.geometry.CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
                        )
                    }
                }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (settings.showChannelNumbers) MuiText("${ch.number}", size = 16, weight = FontWeight.Medium, color = Mui.Dim, modifier = Modifier.width(57.dp))
            if (settings.showChannelLogos) {
                MuiLogo(ch.logo, 42.dp, name = ch.name)
                Spacer(Modifier.width(15.dp))
            }
            Column(Modifier.weight(1f)) {
                // Names off: the show on now takes the first line (numbers and logos say which channel it is).
                if (settings.showChannelNames) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (settings.twoLineChannelNames && cur == null) MuiTwoLineName(ch.name, 0.dp, size = 17, modifier = Modifier.weight(1f, fill = false))
                    else MuiText(ch.name, size = 17, weight = FontWeight.SemiBold, keepEnd = true, modifier = Modifier.weight(1f, fill = false))
                    // Catch-up channels: a small replay mark after the name (board 42).
                    if (ch.catchup != null) Icon(Icons.Filled.History, null, tint = Mui.Dim, modifier = Modifier.padding(start = 6.dp).size(15.dp))
                }
                // "(New)", "New:", "Live:" in the title become NEW / LIVE tags, as in the guide.
                if (cur != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    val marks = com.nuvio.tv.livetv.ui.titleMarks(cur.title)
                    MuiText(marks.title, size = if (settings.showChannelNames) 15 else 17, color = if (settings.showChannelNames) Mui.Dim else Mui.Text, modifier = Modifier.weight(1f, fill = false))
                    if (marks.live) GuideTitleTag(stringResource(R.string.home_hero_live), Mui.Live)
                    if (marks.isNew) GuideTitleTag(stringResource(R.string.iptv_panel_new), Mui.accent)
                }
                // Nothing listed and names off: the channel's name, so the row is never blank.
                else if (!settings.showChannelNames) MuiText(ch.name, size = 17, weight = FontWeight.SemiBold, color = if (settings.showChannelLogos) Mui.Dim else Mui.Text)
            }
            if (favorite) Icon(Icons.Filled.Star, null, tint = Mui.Star, modifier = Modifier.padding(start = 8.dp).size(20.dp))
            if (playing) MuiPlayingBars(Modifier.padding(start = 10.dp), color = accent, size = 22.dp)
            // SD / HD / FHD / 4K at the right end, from the last real picture size of this channel.
            if (quality != null) MuiQualityBadge(quality, focused, Modifier.padding(start = 10.dp))
        }
    }
}

/** A small outlined tag; always the last thing in a channel row so the tags line up. */
@Composable
internal fun MuiQualityBadge(text: String, emphasised: Boolean, modifier: Modifier = Modifier) {
    val c = if (emphasised) Mui.Text else Mui.Dim
    Box(
        modifier.border(1.dp, c.copy(alpha = 0.7f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) { MuiText(text, size = 12, weight = FontWeight.Bold, color = c) }
}

/** The room for the times on the Channels preview: as designed, or more where the LIVE and NEXT tags are longer words. */
@Composable
private fun previewTimesWidth(): androidx.compose.ui.unit.Dp {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val base = androidx.compose.material3.LocalTextStyle.current
    val density = LocalDensity.current
    val live = stringResource(R.string.home_hero_live)
    val next = stringResource(R.string.home_hero_next)
    return remember(live, next, base, density) {
        val text = maxOf(
            measurer.measure(live, base.copy(fontSize = 14.sp), maxLines = 1).size.width,
            measurer.measure(next, base.copy(fontSize = 13.sp), maxLines = 1).size.width,
        )
        // The tag's own padding (9 on each side), and a gap before the titles.
        (with(density) { text.toDp() } + 18.dp + 10.dp).coerceIn(75.dp, 150.dp)
    }
}

@Composable
private fun PreviewInfo(
    playing: LiveChannel?,
    /** The past show playing in the preview, instead of the channel live. */
    replayTitle: String?,
    programs: Map<String, List<EpgProgram>>,
    now: Long,
    use24h: Boolean,
    quality: String?,
    onOptions: () -> Unit,
    onRect: (Rect) -> Unit,
    onPastShows: () -> Unit = {},
) {
    val timesW = previewTimesWidth()
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        // The video sits here (the screen draws it into this box).
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Color.Black)
            .onGloballyPositioned { onRect(it.boundsInWindow()) }) {
            if (playing != null && replayTitle == null) MuiLiveTag(Modifier.align(Alignment.TopStart).padding(10.dp), dot = true, solid = true)
            if (playing != null && quality != null) {
                Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000))
                    .padding(horizontal = 9.dp, vertical = 3.dp)) { MuiText(quality, size = 14, weight = FontWeight.SemiBold) }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (playing == null) {
            Column(Modifier.padding(horizontal = 6.dp)) {
                MuiText(stringResource(R.string.mui_pick_a_channel_to_watch), size = 17, weight = FontWeight.Bold)
                MuiText(stringResource(R.string.mui_ok_plays_it_here_ok_again_opens_it_ful), size = 14, color = Mui.Dim, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
            }
            return@Column
        }
        val list = programs[playing.key]
        val cur = list?.firstOrNull { now >= it.startMs && now < it.stopMs }
        val next = if (replayTitle != null) null else list?.firstOrNull { it.startMs >= now && it !== cur }
        if (replayTitle != null) {
            // What's on the channel now isn't what the picture shows.
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                MuiText(replayTitle, size = 17, weight = FontWeight.Bold, maxLines = 2)
                MuiText("${stringResource(R.string.iptv_guide_catch_up)} · ${playing.name}", size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
            }
        } else if (cur == null && next == null) {
            // No guide: the empty state sits at the left, straight under the picture.
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                MuiText(playing.name, size = 17, weight = FontWeight.Bold, maxLines = 2)
                MuiText(stringResource(R.string.mui_no_guide_for_this_channel), size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
            }
        } else Row(Modifier.padding(horizontal = 0.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.width(timesW).padding(start = 0.dp)) {
                if (cur != null) {
                    MuiText(formatClock(cur.startMs, use24h), size = 15, weight = FontWeight.SemiBold)
                    MuiLiveTag(Modifier.padding(top = 6.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                val curMarks = cur?.let { com.nuvio.tv.livetv.ui.titleMarks(it.title) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MuiText(curMarks?.title ?: stringResource(R.string.mui_no_guide_for_this_channel), size = 17, weight = FontWeight.Bold, maxLines = 2, modifier = Modifier.weight(1f, fill = false))
                    if (curMarks?.isNew == true) GuideTitleTag(stringResource(R.string.iptv_panel_new), Mui.accent)
                }
                MuiText(listOfNotNull(cur?.category, playing.name).joinToString(" · "), size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp))
                if (cur != null) {
                    MuiProgress(cur.progress(now), Modifier.padding(top = 10.dp), height = 4.dp)
                    MuiText(stringResource(R.string.home_hero_min_left, ((cur.stopMs - now) / 60_000L).coerceAtLeast(0).toInt()), size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        if (next != null) {
            Box(Modifier.padding(top = 14.dp, bottom = 14.dp, start = timesW).fillMaxWidth().height(1.dp).background(Mui.Line))
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.width(timesW)) {
                    MuiText(formatClock(next.startMs, use24h), size = 15, color = Mui.Dim, weight = FontWeight.SemiBold)
                    MuiNextTag(Modifier.padding(top = 6.dp))
                }
                Column(Modifier.weight(1f)) {
                    val nextMarks = com.nuvio.tv.livetv.ui.titleMarks(next.title)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MuiText(nextMarks.title, size = 17, weight = FontWeight.Bold, color = Mui.Dim, modifier = Modifier.weight(1f, fill = false))
                        if (nextMarks.live) GuideTitleTag(stringResource(R.string.home_hero_live), Mui.Live)
                        if (nextMarks.isNew) GuideTitleTag(stringResource(R.string.iptv_panel_new), Mui.accent)
                    }
                    MuiText(next.category ?: "", size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        // Past shows (board 42): channels with catch-up list what can still be replayed.
        val pastDays = playing.catchup?.days?.coerceIn(1, 14)
        val options = @Composable { height: androidx.compose.ui.unit.Dp ->
            MuiPill(stringResource(R.string.mui_options), selected = false, vector = Icons.Filled.MoreHoriz, height = height, off = Mui.Raised, onClick = onOptions)
        }
        if (pastDays == null) {
            Spacer(Modifier.weight(1f))
            Row(Modifier.padding(start = 6.dp, end = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                MuiText(stringResource(R.string.mui_hold_ok_for_channel_options), size = 14, color = Mui.Dim, maxLines = 2, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                options(42.dp)
            }
        } else PreviewButtons(
            past = stringResource(R.string.mui_past_pill, pastDays), onPastShows = onPastShows, options = options,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(start = 6.dp, end = 4.dp, bottom = 2.dp),
        )
    }
}

/**
 * The buttons under the preview of a channel with catch-up, in the room left at the bottom: beside each other where both
 * names fit, else one above the other. The hint goes above them where there is height for it, else beside Options.
 */
@Composable
private fun PreviewButtons(past: String, onPastShows: () -> Unit, options: @Composable (height: androidx.compose.ui.unit.Dp) -> Unit, modifier: Modifier) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = 17.sp)
    val optionsName = stringResource(R.string.mui_options)
    val hint = stringResource(R.string.mui_hold_ok_for_channel_options)
    val density = LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.BottomEnd) {
        val (pastW, optionsW) = remember(past, optionsName, style, density) {
            with(density) { listOf(past, optionsName).map { measurer.measure(it, style, maxLines = 1).size.width.toDp() } }
        }
        val plan = previewButtonsPlan(pastW, optionsW, maxWidth, maxHeight)
        val pastButton = @Composable { m: Modifier ->
            MuiPill(past, selected = false, modifier = m, vector = Icons.Filled.History, height = plan.pill, off = Mui.Raised, size = plan.pastSize, onClick = onPastShows)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (plan.hint == PreviewHint.ABOVE) {
                MuiText(hint, size = 14, color = Mui.Dim, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
            }
            if (plan.stacked) {
                pastButton(Modifier)
                Spacer(Modifier.height(plan.gap))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (plan.hint == PreviewHint.BESIDE) {
                        MuiText(hint, size = 13, color = Mui.Dim, maxLines = 2, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                    }
                    options(plan.pill)
                }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                pastButton(Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(12.dp))
                options(plan.pill)
            }
        }
    }
}

/** Where "Hold OK for channel options" goes: on its own line, beside Options, or nowhere. */
internal enum class PreviewHint { ABOVE, BESIDE, NONE }

internal data class PreviewButtonsPlan(
    val stacked: Boolean,
    val pill: androidx.compose.ui.unit.Dp,
    val gap: androidx.compose.ui.unit.Dp,
    /** The past shows name's text size: smaller where the name is too long for a line of its own. */
    val pastSize: Int,
    val hint: PreviewHint,
)

/** Fits [PreviewButtons] into [width] x [height]. [past] and [options]: how wide the names are at the normal text size (17). */
internal fun previewButtonsPlan(
    past: androidx.compose.ui.unit.Dp,
    options: androidx.compose.ui.unit.Dp,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
): PreviewButtonsPlan {
    // Around each name: 15 dp at both ends, a 17 dp icon and 10 dp after it. 12 dp between the buttons, 2 dp to spare.
    val stacked = past + options + 128.dp > width && height >= 82.dp
    val tight = stacked && height < 92.dp
    val room = width - 59.dp
    val pastSize = if (stacked && past > room) (17 * (room / past)).toInt().coerceIn(12, 17) else 17
    val hint = when {
        height >= (if (stacked) 92.dp else 42.dp) + 28.dp -> PreviewHint.ABOVE
        stacked -> PreviewHint.BESIDE
        else -> PreviewHint.NONE
    }
    return PreviewButtonsPlan(stacked, pill = if (tight) 38.dp else 42.dp, gap = if (tight) 6.dp else 8.dp, pastSize = pastSize, hint = hint)
}

/** One row of a group list: a group (null: the Search row), or a playlist's heading ([heading] = its id). */
// Category focus navigation contributed by ghbarker (2026) for Nuvio + IPTV.
// https://github.com/homelessbrian/NuvioPlusIPTV/pull/380
/** Step to the adjacent category, including when that row is just beyond the lazy viewport. */
internal class MuiCategoryFocus(private val list: LazyListState, private val scope: CoroutineScope) {
    private val requesters = HashMap<String, FocusRequester>()
    private var focused: String? = null
    private var moving: Job? = null

    @Composable
    fun attach(key: String, requester: FocusRequester): Modifier {
        DisposableEffect(key, requester) {
            requesters[key] = requester
            onDispose { if (requesters[key] === requester) requesters.remove(key) }
        }
        return Modifier.onFocusChanged { state ->
            if (state.isFocused) focused = key
            else if (focused == key) focused = null
        }
    }

    fun up(rows: List<MuiGroupEntry>, onTop: () -> Boolean): Boolean {
        val from = focused
        val index = rows.indexOfFirst { it.key == from }
        if (index < 0) return false
        if (moving?.isActive == true) return true
        if (index == 0) return onTop()
        val target = rows[index - 1].key
        moving = scope.launch {
            if (list.layoutInfo.visibleItemsInfo.none { it.key == target }) {
                list.scrollToItem((index - 2).coerceAtLeast(0))
                withFrameNanos { }
            }
            if (focused == from) runCatching { requesters[target]?.requestFocus() }
        }
        return true
    }
}

internal data class MuiGroupEntry(
    val group: ChannelGroup?,
    val heading: String? = null,
    val headingName: String = "",
    val headingCount: Int = 0,
) {
    val key: String get() = heading?.let { "head:$it" } ?: group?.id ?: "*search"
}

/**
 * The group list with playlist headings, as in the classic look: favourite and built-in groups first, then each
 * playlist's heading with its groups under it (none while the playlist is folded). Without headings, or with one
 * playlist, just the groups.
 */
internal fun muiGroupEntries(groups: List<ChannelGroup>, headings: Boolean, collapsed: Set<String>, names: Map<String, String>): List<MuiGroupEntry> {
    val listed = groups.filter { it.id != ChannelGroup.SEARCH }
    if (!headings || listed.mapNotNull { it.sourceId }.distinct().size <= 1) return listed.map { MuiGroupEntry(it) }
    val out = ArrayList<MuiGroupEntry>()
    listed.filter { it.section == null }.forEach { out += MuiGroupEntry(it) }
    listed.mapNotNull { it.section }.distinct().forEach { src ->
        val mine = listed.filter { it.section == src }
        out += MuiGroupEntry(null, heading = src, headingName = names[src] ?: src, headingCount = mine.size)
        if (src !in collapsed) mine.forEach { out += MuiGroupEntry(it) }
    }
    return out
}

/** The row of the selected group; while its playlist is folded, that playlist's heading. */
internal fun muiSelectedIndex(rows: List<MuiGroupEntry>, selectedId: String, groups: List<ChannelGroup>): Int {
    val i = rows.indexOfFirst { it.heading == null && (it.group?.id ?: "") == selectedId }
    if (i >= 0) return i
    val src = groups.firstOrNull { it.id == selectedId }?.section ?: return -1
    return rows.indexOfFirst { it.heading == src }
}

/** A playlist's heading in a group list: ▾ / ▸, its name and how many groups it has. OK folds or unfolds it. */
@Composable
private fun MuiPlaylistHeading(
    e: MuiGroupEntry,
    folded: Boolean,
    holdsSelected: Boolean,
    requester: FocusRequester?,
    modifier: Modifier = Modifier,
    onOk: () -> Unit,
    onLong: (() -> Unit)? = null,
) {
    MuiFocusBox(
        modifier.fillMaxWidth().padding(top = 6.dp), shape = RoundedCornerShape(12.dp), scale = 1f, ring = false,
        requester = requester, onClick = onOk, onLong = onLong, fill = Mui.Focus,
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (folded) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown, null,
                tint = if (focused) Mui.Text else Mui.accent, modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            MuiText(e.headingName.uppercase(), size = 14, weight = FontWeight.Bold, color = if (focused) Mui.Text else Mui.accent, modifier = Modifier.weight(1f))
            // Folded with the group you are in inside it: a dot instead of the count, so you can tell where it went.
            MuiText(if (folded && holdsSelected) "•" else "${e.headingCount}", size = 14, weight = FontWeight.SemiBold, color = Mui.Dim)
        }
    }
}

/** The guide or channel list left alone this long while something plays: back to full screen (as in the classic guide). */
private const val GUIDE_IDLE_FULL_SCREEN_MS = 2 * 60_000L

/**
 * What an empty channel list says (as the classic guide did): no playlists yet, still loading (a first import can take
 * minutes), Channel filters hiding everything, a search with no matches, or simply nothing in this group.
 */
@Composable
internal fun muiEmptyChannelsText(vm: LiveTvViewModel, groupId: String, searchQuery: String, hasSources: Boolean): String {
    val status by vm.status.collectAsStateWithLifecycle()
    val filters by vm.guideFilters.collectAsStateWithLifecycle()
    val coverage by vm.guideFilterCoverage.collectAsStateWithLifecycle()
    return when {
        !hasSources -> stringResource(R.string.mui_add_playlist_hint)
        status.loading -> (status.message ?: stringResource(R.string.iptv_backup_order_loading)) + "\n" + stringResource(R.string.iptv_guide_loading_body)
        filters.active -> com.nuvio.tv.livetv.ui.guideFilterMessage(filters, coverage) + "\n" + stringResource(
            if (filters.language.isNotEmpty() && filters.language != com.nuvio.tv.livetv.model.GuideChannelLanguages.UNKNOWN && !filters.includeUnknown)
                R.string.livetv_guide_filter_unknown_help else R.string.livetv_guide_filter_empty_help
        )
        groupId == ChannelGroup.SEARCH && searchQuery.isNotBlank() -> stringResource(R.string.iptv_guide_no_channels_match, searchQuery)
        else -> stringResource(R.string.mui_no_channels_here)
    }
}

/** After a recording/replay's own full-screen surface is up, before its decoder opens on it. */
private const val ARCHIVE_SURFACE_SETTLE_MS = 300L
