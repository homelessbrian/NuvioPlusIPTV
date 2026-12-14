@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.focus.focusRequester

import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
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
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import com.nuvio.tv.livetv.modern.ModernPrefs
import kotlinx.coroutines.launch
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
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.livetv.ui.guideBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private val SIDE = 40.dp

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
    viewModel: LiveTvViewModel = hiltViewModel(),
) {
    val vm = viewModel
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
    // Settings > Live TV > Opening Live TV > "Open Live TV on tab": the Guide (the default), Channels, or the tab used
    // last on this TV (kept on the TV only, not synced).
    val tabStore = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("mui_live_tv", android.content.Context.MODE_PRIVATE)
    var tab by rememberSaveable {
        mutableIntStateOf(
            when (vm.settings.value.openLiveTvTab) {
                "channels" -> 0
                "last" -> tabStore.getInt("last_tab", 1)
                else -> 1
            }
        )
    }
    LaunchedEffect(tab) { tabStore.edit().putInt("last_tab", tab).apply() }
    var guideGroupsOpen by remember { mutableStateOf(false) }
    var guideShowMenu by remember { mutableStateOf<Pair<LiveChannel, EpgProgram?>?>(null) }
    var guideProgramInfo by remember { mutableStateOf<Pair<LiveChannel, EpgProgram>?>(null) }
    var guideFixMatch by remember { mutableStateOf<Pair<LiveChannel, EpgProgram>?>(null) }
    var guideCellFocus by remember { mutableStateOf<FocusRequester?>(null) }
    var guideEpochDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var pastShowsFor by remember { mutableStateOf<LiveChannel?>(null) }
    var channelMenu by remember { mutableStateOf<LiveChannel?>(null) }
    var groupMenu by remember { mutableStateOf<ChannelGroup?>(null) }
    var pinFor by remember { mutableStateOf<ChannelGroup?>(null) }
    var toolsOpen by remember { mutableStateOf(false) }
    var displayOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    // Set by the category list: the group whose first channel should take the focus once it has loaded.
    var jumpGroup by remember { mutableStateOf<String?>(null) }
    var focusKey by remember { mutableStateOf<String?>(null) }
    var groupFocusTick by remember { mutableIntStateOf(0) }
    var groupRestoreTick by remember { mutableIntStateOf(0) }
    var focusTick by remember { mutableIntStateOf(0) }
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
    // Only when the list had been shown before: arriving straight in full screen (from Sports or Multiview)
    // there is no earlier position, so the list opens on the channel's own category.
    val screenScope = rememberCoroutineScope()
    var listWasShown by remember { mutableStateOf(false) }
    // (Not counted while the screen is only passing through the list on its way into full screen.)
    LaunchedEffect(full) { if (!full) { delay(700); listWasShown = true } }
    val keepListPosition = !full && listWasShown && fullEnteredOn != null && fullEnteredOn == pb.channelKey
    DisposableEffect(Unit) { onDispose { LiveTvFullscreen.active.value = false } }

    val playing = remember(pb.channelKey, all) { pb.channelKey?.let { k -> all.firstOrNull { it.key == k } } }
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
        if (channel != null && pb.channelKey != channel.key) vm.preview(channel, startFullscreen = true)
        if (channel != null || vm.playback.playingChannel != null || pb.channelKey != null) enterFullscreen()
    }

    LaunchedEffect(settings.showPreview, full) {
        if (!settings.showPreview && !full && !LiveTvFullscreen.pending && pb.channelKey != null) {
            vm.playback.stop()
        }
    }

    // Leaving full screen lands in Live TV on the channel that is playing (its category selected, its row selected).
    // Anything opened from Sports (a game, a league channel, a highlight or replay) goes back to Sports instead, as in
    // the classic look; a video (highlight, replay) is stopped on the way, since it has no channel to keep playing.
    fun exitFull(viaBack: Boolean, stop: Boolean = false) {
        val isVideo = pb.channelKey?.startsWith("video:") == true
        if (com.nuvio.tv.livetv.sports.SportsLaunch.takeReturnToSports()) {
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

    // Use the fullscreen exit path when Android delivers Back through the dispatcher instead of the player.
    BackHandler(enabled = full) { exitFull(true) }

    // A replay or highlight that played to its end goes back where it was opened (Sports), not Live TV.
    // finishClip already stopped the player, so the channel key is gone and exitFull's video check
    // cannot tell it was a video; takeReturnToSports is the signal that it was opened from Sports.
    LaunchedEffect(Unit) {
        vm.playback.videoFinished.collect {
            if (com.nuvio.tv.livetv.sports.SportsLaunch.takeReturnToSports()) {
                onReturnToSports()
            } else {
                exitFull(true)
            }
        }
    }

    // Opening: a full screen request from Sports / Home / Reminders, a recording or replay, the
    // "start in full screen" setting, or "resume the last channel in the preview".
    LaunchedEffect(Unit) {
        if (LiveTvFullscreen.pending) {
            LiveTvFullscreen.pending = false
            com.nuvio.tv.livetv.record.RecordingLaunch.take()?.let { r ->
                if (!vm.playRecording(r.recordingId, r.fromStart, r.poster)) {
                    LiveTvNotice.show("That recording can't be played")
                    com.nuvio.tv.livetv.record.RecordingLaunch.takeReturn()?.let { onReturnTo(it) }
                    return@LaunchedEffect
                }
            }
            com.nuvio.tv.livetv.sports.SportsLaunch.takeCatchup()?.let { c ->
                vm.channelByKey(c.channelKey)?.let { ch -> vm.playCatchup(ch, c.program) }
            }
            listWasShown = false // straight into full screen: no earlier list position to keep
            full = true
            return@LaunchedEffect
        }
        com.nuvio.tv.livetv.sports.SportsLaunch.takeCatchup()?.let { c ->
            val ch = vm.channelByKey(c.channelKey)
            if (ch != null && vm.playCatchup(ch, c.program)) { full = true; return@LaunchedEffect }
        }
        if (vm.playbackState.value.channelKey == null) {
            val auto = vm.autoPlayCandidate()
            if (auto != null) { vm.preview(auto); full = true; return@LaunchedEffect }
            vm.resumeCandidate()?.let { vm.preview(it) }
        }
    }
    val requests by LiveTvFullscreen.requests.collectAsStateWithLifecycle()
    LaunchedEffect(requests) {
        if (requests > 0 && LiveTvFullscreen.pending) {
            LiveTvFullscreen.pending = false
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
                LiveTvNotice.show("This stream is no longer available for this profile.")
                return@LaunchedEffect
            }
            vm.preview(channel)
            // No "back to Sports" here: quitting full screen opens this list on the channel (category, selection, playing).
            com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn()
            com.nuvio.tv.livetv.sports.SportsLaunch.pickGame(h.eventId, channel.key)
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
        com.nuvio.tv.livetv.ui.LocalChannelAbout provides { ch, title -> vm.channelAbout(ch, title) },
    ) {
    MuiTheme {
    MuiScale(designWidthDp = if (full) 1280f else 1200f) {
    // Guide display > Background color: "Auto" keeps the new look's flat background; any other choice paints that backdrop.
    androidx.compose.runtime.SideEffect { Mui.backdrop = settings.guideBackdrop }
    val backdrop = if (full) Modifier.background(Color.Black) else Modifier.muiScreenBackground()
    Box(Modifier.fillMaxSize().muiKeySound().then(backdrop).onGloballyPositioned { rootPos = it.positionInWindow() }) {
        Box(Modifier.fillMaxSize()) {
            if (!full) {
                MuiBrowse(
                    vm = vm, ui = ui, programs = programs, now = now, use24h = settings.use24HourClock,
                    favorites = user.favorites, playing = playing, videoHeight = pb.videoHeight, tab = tab,
                    qualities = if (settings.showQualityBadges) user.channelQuality else emptyMap(),
                    guessQuality = settings.showQualityBadges,
                    followKey = channelMenu?.key,
                    followGroup = groupMenu?.id,
                    channelState = channelState, groupState = groupState, reserveNavPill = reserveNavPill,
                    keepPosition = keepListPosition,
                    focusKey = focusKey, onFocusKeyUsed = { focusKey = null },
                    jumpGroup = jumpGroup, onJumpUsed = { jumpGroup = null },
                    groupFocusTick = groupFocusTick,
                    groupRestoreTick = groupRestoreTick,
                    focusTick = focusTick,
                    onChannelFocus = { lastChannel = it },
                    onTab = { tab = it },
                    onSearch = { searchOpen = true },
                    onNuvioSearch = {
                        com.nuvio.tv.livetv.ui.LiveTvSearchBridge.origin.value = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.GUIDE
                        onFindInNuvio("")
                    },
                    onOpenGroups = { guideGroupsOpen = true },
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
                        if (!settings.showPreview || settings.openFullscreenOnSelect || pb.channelKey == ch.key) goFull(ch)
                        else vm.preview(ch)
                    },
                    onChannelMenu = { channelMenu = it },
                    onWatch = { ch -> goFull(ch) },
                    onWatchArchive = ::enterFullscreen,
                    onMounted = { focusKey = playing?.key; groupFocusTick++ },
                    onPreviewRect = { previewRect = it },
                )
            }
            val r = previewRect
            // Inside MuiScale a dp is bigger or smaller than a real one: size the video from the scaled density.
            val sd = LocalDensity.current
            val videoModifier = when {
                full -> Modifier.fillMaxSize()
                settings.showPreview && r != null -> Modifier
                    .offset { IntOffset((r.left - rootPos.x).roundToInt(), (r.top - rootPos.y).roundToInt()) }
                    .size(with(sd) { r.width.toDp() }, with(sd) { r.height.toDp() })
                    .clip(RoundedCornerShape(14.dp))
                else -> Modifier.size(1.dp)
            }
            LivePlayerSurface(
                player = vm.playback.player,
                subtitleAppearance = settings.subtitleAppearance,
                useSurfaceView = true,
                modifier = videoModifier,
                // The mini player has rounded corners like the panel around it; full screen is square.
                cornerRadiusPx = if (!full && settings.showPreview && r != null) with(sd) { 14.dp.toPx() } else 0f,
                onAttached = { vm.playback.onSurfaceAttached() },
                aspectMode = if (full) aspectModeOf(settings.aspectMode) else null,
                pictureShape = com.nuvio.tv.livetv.player.PictureShape.of(pb.channelKey?.let { shapes[it] }),
            )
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
                onWatchFull = { goFull() },
                onWatch = { c -> goFull(c) },
                onOpenSettings = onOpenSettings, onFindInNuvio = onFindInNuvio, onOpenNuvioTitle = onOpenNuvioTitle,
                onClose = { channelMenu = null; focusKey = lastChannel ?: playing?.key; focusTick++ })
        }
        groupMenu?.let { g -> MuiCategoryOptions(vm, g, onClose = { groupMenu = null; groupRestoreTick++ }) }
        pinFor?.let { g ->
            var pinWrong by remember(g.id) { mutableStateOf(0) }
            MuiPinDialog(
                title = "Enter your PIN", subtitle = g.title, confirmLabel = "Unlock",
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
                    if (q.isBlank()) vm.leaveSearch() else { vm.setSearchQuery(q); jumpGroup = ChannelGroup.SEARCH }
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
        guideShowMenu?.let { (ch, p) ->
            MuiGuideShowMenu(
                vm, ch, p, now, settings.use24HourClock,
                onWatch = { c -> goFull(c) },
                onWatchArchive = ::enterFullscreen,
                onChannelMenu = { channelMenu = it },
                onProgramInfo = { guideProgramInfo = ch to it },
                onFixMatch = { guideFixMatch = ch to it },
                onClose = { guideShowMenu = null; restoreFocus(guideCellFocus) },
            )
        }
        guideProgramInfo?.let { (ch, p) ->
            GuideProgramDescription(vm, ch, p) { guideProgramInfo = null; restoreFocus(guideCellFocus) }
        }
        guideFixMatch?.let { (ch, p) ->
            com.nuvio.tv.livetv.ui.GuideFixMatch(vm, p, ch) { guideFixMatch = null; restoreFocus(guideCellFocus) }
        }
        if (guideGroupsOpen) {
            MuiGroupPanel(
                vm = vm,
                groups = ui.groups.filter { it.id != ChannelGroup.SEARCH }, selectedId = ui.selectedGroupId, settings = settings,
                onPick = { g ->
                    guideGroupsOpen = false
                    if (g.locked) pinFor = g else vm.selectGroup(g.id)
                },
                onClose = { guideGroupsOpen = false },
            )
        }
        if (displayOpen) MuiGuideDisplayPanel(
            vm, onClose = { displayOpen = false; restoreFocus(toolsFocus) }, onSettings = onOpenSettings,
            startTab = if (tab == 0) MuiDisplayTab.GROUPS else MuiDisplayTab.GUIDE,
        )
        if (toolsOpen) {
            MuiMenu(
                title = stringResource(R.string.mui_live_tv), subtitle = stringResource(R.string.mui_tools), onClose = {
                    toolsOpen = false
                    restoreFocus(toolsFocus)
                },
                items = listOf(
                    MuiItem(stringResource(R.string.mui_search), hint = stringResource(R.string.mui_search_hint), icon = Icons.Filled.Search) {
                        toolsOpen = false
                        com.nuvio.tv.livetv.ui.LiveTvSearchBridge.origin.value = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.GUIDE
                        onFindInNuvio("")
                    },
                    MuiItem(stringResource(R.string.mui_disp_title), hint = stringResource(R.string.mui_disp_hint), icon = Icons.Filled.Tune) { toolsOpen = false; displayOpen = true },
                    MuiItem(stringResource(R.string.mui_live_tv_settings)) { toolsOpen = false; onOpenSettings() },
                    MuiItem(stringResource(R.string.mui_recordings)) { toolsOpen = false; onOpenRecordings() },
                    MuiItem(stringResource(R.string.mui_multiview)) { toolsOpen = false; onOpenMultiview() },
                    MuiItem(stringResource(R.string.mui_refresh_playlists_and_guide)) { toolsOpen = false; vm.refresh() },
                ),
            )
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
    focusKey: String?,
    onFocusKeyUsed: () -> Unit,
    jumpGroup: String?,
    onJumpUsed: () -> Unit,
    groupFocusTick: Int,
    groupRestoreTick: Int,
    focusTick: Int,
    onChannelFocus: (String) -> Unit,
    onTab: (Int) -> Unit,
    onSearch: () -> Unit,
    /** The round Search button: Nuvio's full search, opened as a search from the guide. */
    onNuvioSearch: () -> Unit = {},
    /** The guide's group list (side panel). */
    onOpenGroups: () -> Unit = {},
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
    onChannelMenu: (LiveChannel) -> Unit,
    onWatch: (LiveChannel) -> Unit,
    onWatchArchive: () -> Unit,
    onMounted: () -> Unit,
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
    LaunchedEffect(Unit) {
        arrivalGroup = if (keepPosition) null else playing?.let { vm.groupToShow(it) }
        arrivalKnown = true
        arrivalGroup?.let { vm.selectGroup(it) }
        onMounted()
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
        if (groupFocusTick > 0 && playing == null) {
            val idx = selIdx().coerceAtLeast(0)
            groupState.centerOn(idx, groupRowPx)
            delay(60)
            grab(groupReq, tabReq0)
        }
    }
    LaunchedEffect(groupRestoreTick) {
        if (groupRestoreTick > 0) {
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

    PrefetchLogos(channelState, remember(ui.channels) { ui.channels.map { it.logo } })
    val clock = remember(now / 60_000L, use24h) {
        SimpleDateFormat(if (use24h) "EEE d MMM · HH:mm" else "EEE d MMM · h:mm a", Locale.getDefault()).format(Date(now))
    }
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val firstGuideDate = Instant.ofEpochMilli(now - settings.epgPastHours.coerceAtLeast(1) * 3_600_000L).atZone(zone).toLocalDate()
    val lastGuideDate = today.plusDays(settings.epgFutureDays.coerceAtLeast(1).toLong())
    val guideDate = guideEpochDay?.let(LocalDate::ofEpochDay)?.coerceIn(firstGuideDate, lastGuideDate)
    // Design frame: the same margin on both sides (and the bottom), so Channels and Guide line up and
    // nothing touches or passes the screen edge; the pills sit 27 from the top.
    Column(
        Modifier.fillMaxSize().muiTopBarInset(reserveNavPill, 27.dp, 50.dp).padding(start = MuiMargin, end = MuiMargin, bottom = MuiMargin)
            .onFocusChanged { browseHasFocus = it.hasFocus }
            .muiHoldLeftStopsAtEdge(),
    ) {
        // ---- top bar: coming up from the lists always lands on the tab you are on
        Row(
            // The floating navigation pill sits in the top-left corner: the tabs start after its measured edge.
            Modifier.fillMaxWidth().height(50.dp).muiNavPillInset(reserveNavPill, MuiMargin)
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
            MuiPill(stringResource(R.string.iptv_settings_channels), selected = tab == 0, requester = tabReq0, vector = Icons.Filled.Tv, modifier = downToList, height = MuiTopBarHeight, onClick = { onTab(0) })
            Spacer(Modifier.width(10.dp))
            MuiPill(stringResource(R.string.iptv_settings_guide), selected = tab == 1, requester = tabReq1, vector = Icons.Filled.CalendarMonth, modifier = downToList, height = MuiTopBarHeight, onClick = { onTab(1) })
            if (tab == 1) {
                val day = guideDate ?: today
                val dateLabel = remember(day, zone) {
                    val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
                    SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(start))
                }
                Spacer(Modifier.width(16.dp))
                MuiRoundButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.mui_guide_previous_day), size = 34.dp) {
                    if (day > firstGuideDate) onGuideDay(day.minusDays(1).toEpochDay())
                }
                MuiPill(dateLabel, selected = day == today, height = 36.dp, onClick = { onGuideDay(today.toEpochDay()) })
                MuiRoundButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.mui_guide_next_day), size = 34.dp) {
                    if (day < lastGuideDate) onGuideDay(day.plusDays(1).toEpochDay())
                }
            }
            val guideFilters = vm.guideFilters.collectAsStateWithLifecycle().value
            if (tab == 1 && guideFilters.active) {
                // The board's small "Filtered · English" tag, so channels a filter hides aren't taken for missing ones.
                Spacer(Modifier.width(14.dp))
                MuiText(
                    stringResource(R.string.livetv_guide_filtered) +
                        if (guideFilters.listings == com.nuvio.tv.livetv.model.GuideListings.ALL) " · " + com.nuvio.tv.livetv.ui.guideLanguageLabel(guideFilters.language) else "",
                    size = 14, weight = FontWeight.SemiBold, color = Mui.accent
                )
            }
            Spacer(Modifier.weight(1f))
            MuiRoundButton(Icons.Filled.Search, stringResource(R.string.nav_search), size = MuiTopBarHeight, onClick = onNuvioSearch)
            Spacer(Modifier.width(10.dp))
            MuiTopRound(Icons.Filled.Tune, stringResource(R.string.mui_guide_tools), requester = toolsFocus, onClick = onTools)
            Spacer(Modifier.width(18.dp))
            MuiText(clock, size = 15, weight = FontWeight.SemiBold, color = Mui.Dim)
        }
        Spacer(Modifier.height(if (tab == 1) 16.dp else 29.dp))

        if (tab == 1) {
            MuiGuide(
                vm = vm, channels = ui.channels, programs = programs, now = now, use24h = use24h,
                playingKey = playing?.key,
                groupTitle = groups.firstOrNull { it.id == ui.selectedGroupId }?.title ?: "",
                groupId = ui.selectedGroupId,
                onWatch = onWatch, onWatchArchive = onWatchArchive, onChannelMenu = onChannelMenu,
                pickedDate = guideDate,
                onPreviewRect = onPreviewRect, playing = playing,
                onOpenGroups = onOpenGroups,
                onShowMenu = onShowMenu,
                onUpToTabs = { runCatching { tabReq1.requestFocus() } },
            )
            return@Column
        }

        Row(
            Modifier.fillMaxSize().onFocusChanged { cardsHasFocus = it.hasFocus },
            horizontalArrangement = Arrangement.spacedBy(17.dp),
        ) {
            // ---- categories
            Box(Modifier.weight(260f).fillMaxHeight().muiCard().onFocusChanged { groupsHasFocus = it.hasFocus }) {
                MuiCenterScroll {
                LazyColumn(
                    Modifier.fillMaxSize().muiRememberFocus(groupReq), state = groupState,
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 7.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    itemsIndexed(rows, key = { _, e -> e.key }) { i, e ->
                        if (e.heading != null) {
                            val holdsSelected = groups.any { it.id == ui.selectedGroupId && it.section == e.heading }
                            MuiPlaylistHeading(
                                e, folded = e.heading in collapsed, holdsSelected = holdsSelected,
                                requester = if (holdsSelected && e.heading in collapsed) groupReq else null,
                                modifier = if (i == rows.lastIndex) Modifier.focusProperties { down = FocusRequester.Cancel } else Modifier,
                                onOk = { vm.togglePlaylistCollapsed(e.heading) },
                            )
                            return@itemsIndexed
                        }
                        val g = e.group
                        val selected = g != null && g.id == ui.selectedGroupId
                        CategoryRow(
                            g, selected, if (selected) groupReq else null,
                            showCount = settings.showGroupCounts, showIcon = settings.groupIcons,
                            modifier = if (i == rows.lastIndex) Modifier.focusProperties { down = FocusRequester.Cancel } else Modifier,
                            onOk = { if (g == null || g.id == ChannelGroup.SEARCH) onSearch() else onPickGroup(g) },
                            onLong = { if (g != null && g.id != ChannelGroup.SEARCH) onGroupMenu(g) },
                        )
                    }
                }
                }
                ListFade(Modifier.align(Alignment.BottomCenter))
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
                if (ui.channels.isEmpty()) {
                    MuiText(
                        if (!ui.hasSources) stringResource(R.string.mui_add_playlist_hint) else stringResource(R.string.mui_no_channels_here),
                        size = 17, color = Mui.Dim, modifier = Modifier.padding(24.dp),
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
                            playing = ch.key == playing?.key, favorite = ch.key in favorites, quality = qualities[ch.key] ?: guessedQuality,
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
                ListFade(Modifier.align(Alignment.BottomCenter))
            }

            // ---- preview + info
            Box(Modifier.weight(387f).fillMaxHeight().muiCard()) {
                PreviewInfo(
                    playing = playing, programs = programs, now = now, use24h = use24h,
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

/** The soft fade where the lists run off the bottom of their card. */
@Composable
private fun ListFade(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(70.dp)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Mui.Card))),
    )
}

/** A vector icon for categories that have no country flag, picked from the words in the title. */
private fun categoryIcon(title: String): ImageVector {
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
        modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), scale = 1f, ring = false,
        requester = requester, onClick = onOk, onLong = onLong, fill = Mui.Focus,
    ) { focused ->
        val lit = selected || focused
        val accent = Mui.accent
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp))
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
        modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), scale = 1f, ring = false,
        requester = requester, onClick = onOk, onLong = onLong, fill = Mui.Focus,
        onFocusChange = { if (it) onFocus() },
    ) { focused ->
        val accent = Mui.accent
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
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
                    MuiText(ch.name, size = 17, weight = FontWeight.SemiBold, maxLines = if (settings.twoLineChannelNames && cur == null) 2 else 1, modifier = Modifier.weight(1f, fill = false))
                    // Catch-up channels: a small replay mark after the name (board 42).
                    if (ch.catchup != null) Icon(Icons.Filled.History, null, tint = Mui.Dim, modifier = Modifier.padding(start = 6.dp).size(15.dp))
                }
                if (cur != null) MuiText(cur.title, size = if (settings.showChannelNames) 15 else 17, color = if (settings.showChannelNames) Mui.Dim else Mui.Text)
                else if (!settings.showChannelNames && !settings.showChannelLogos) MuiText(ch.name, size = 17, weight = FontWeight.SemiBold)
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

@Composable
private fun PreviewInfo(
    playing: LiveChannel?,
    programs: Map<String, List<EpgProgram>>,
    now: Long,
    use24h: Boolean,
    quality: String?,
    onOptions: () -> Unit,
    onRect: (Rect) -> Unit,
    onPastShows: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        // The video sits here (the screen draws it into this box).
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Color.Black)
            .onGloballyPositioned { onRect(it.boundsInWindow()) }) {
            if (playing != null) MuiLiveTag(Modifier.align(Alignment.TopStart).padding(10.dp), dot = true, solid = true)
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
        val next = list?.firstOrNull { it.startMs >= now && it !== cur }
        if (cur == null && next == null) {
            // No guide: the empty state sits at the left, straight under the picture.
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                MuiText(playing.name, size = 17, weight = FontWeight.Bold, maxLines = 2)
                MuiText(stringResource(R.string.mui_no_guide_for_this_channel), size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
            }
        } else Row(Modifier.padding(horizontal = 0.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.width(75.dp).padding(start = 0.dp)) {
                if (cur != null) {
                    MuiText(formatClock(cur.startMs, use24h), size = 15, weight = FontWeight.SemiBold)
                    MuiLiveTag(Modifier.padding(top = 6.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                MuiText(cur?.title ?: "No guide for this channel", size = 17, weight = FontWeight.Bold, maxLines = 2)
                MuiText(listOfNotNull(cur?.category, playing.name).joinToString(" · "), size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp))
                if (cur != null) {
                    MuiProgress(cur.progress(now), Modifier.padding(top = 10.dp), height = 4.dp)
                    MuiText("${((cur.stopMs - now) / 60_000L).coerceAtLeast(0)} min left", size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        if (next != null) {
            Box(Modifier.padding(top = 14.dp, bottom = 14.dp, start = 75.dp).fillMaxWidth().height(1.dp).background(Mui.Line))
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.width(75.dp)) {
                    MuiText(formatClock(next.startMs, use24h), size = 15, color = Mui.Dim, weight = FontWeight.SemiBold)
                    MuiNextTag(Modifier.padding(top = 6.dp))
                }
                Column(Modifier.weight(1f)) {
                    MuiText(next.title, size = 17, weight = FontWeight.Bold, color = Mui.Dim)
                    MuiText(next.category ?: "", size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.padding(start = 6.dp, end = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            MuiText(stringResource(R.string.mui_hold_ok_for_channel_options), size = 14, color = Mui.Dim, maxLines = 2, modifier = Modifier.weight(1f))
            // Past shows (board 42): channels with catch-up list what can still be replayed.
            val pastDays = playing.catchup?.days?.coerceIn(1, 14)
            if (pastDays != null) {
                Spacer(Modifier.width(12.dp))
                MuiPill(stringResource(R.string.mui_past_pill, pastDays), selected = false, vector = Icons.Filled.History, height = 42.dp, off = Mui.Raised, onClick = onPastShows)
            }
            Spacer(Modifier.width(12.dp))
            MuiPill(stringResource(R.string.mui_options), selected = false, vector = Icons.Filled.MoreHoriz, height = 42.dp, off = Mui.Raised, onClick = onOptions)
        }
    }
}

/**
 * The guide's group list, as in the classic guide: hidden off the left edge, it slides in over the channel names
 * (Left on the first show of a row, or OK on the group name above the times) and slides away again. OK on a group
 * shows it in the guide from its first channel; Right or Back puts the list away and the highlight goes back to the
 * show you were on. Same rows as the Channels tab's group list (playlist headings fold with OK).
 */
@Composable
private fun MuiGroupPanel(
    vm: com.nuvio.tv.livetv.ui.LiveTvViewModel,
    groups: List<ChannelGroup>,
    selectedId: String,
    settings: com.nuvio.tv.livetv.model.LiveTvSettings,
    onPick: (ChannelGroup) -> Unit,
    onClose: () -> Unit,
) {
    val collapsed by vm.collapsedPlaylists.collectAsStateWithLifecycle()
    val playlistNames by vm.playlistNames.collectAsStateWithLifecycle()
    val rows = remember(groups, collapsed, playlistNames, settings.groupPlaylistHeadings) {
        muiGroupEntries(groups, settings.groupPlaylistHeadings, collapsed, playlistNames)
    }
    val at = muiSelectedIndex(rows, selectedId, groups).coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (at - 4).coerceAtLeast(0))
    val req = remember { FocusRequester() }
    // Slides in from the left edge; closing slides it back out before it goes.
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    var closing by remember { mutableStateOf(false) }
    fun close() { if (!closing) { closing = true; shown.targetState = false } }
    LaunchedEffect(shown.currentState, shown.targetState) {
        if (closing && !shown.currentState && shown.isIdle) onClose()
    }
    LaunchedEffect(Unit) {
        repeat(6) { delay(50); if (runCatching { req.requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
    }
    BackHandler { close() }
    MuiReturnFocusOnClose()
    MuiScale {
        Box(
            Modifier.fillMaxSize()
                // Back closes on key-up; Left stays in the list (never the side menu), Right puts the list away.
                .onPreviewKeyEvent { e ->
                    when (e.key) {
                        Key.Back, Key.Escape -> { if (e.type == KeyEventType.KeyUp) close(); true }
                        Key.DirectionRight -> { if (e.type == KeyEventType.KeyDown) close(); true }
                        Key.DirectionLeft -> true
                        else -> false
                    }
                },
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visibleState = shown,
                enter = androidx.compose.animation.slideInHorizontally(muiPanelMove()) { -it } + androidx.compose.animation.fadeIn(muiPanelMove()),
                exit = androidx.compose.animation.slideOutHorizontally(muiPanelMove()) { -it } + androidx.compose.animation.fadeOut(muiPanelMove()),
            ) {
                Column(
                    Modifier.fillMaxHeight().width(340.dp)
                        .clip(RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp))
                        .background(Mui.Panel)
                        .padding(start = MuiMargin, end = 14.dp, top = 28.dp, bottom = 12.dp)
                        .focusProperties { exit = { FocusRequester.Cancel } }
                        .focusGroup(),
                ) {
                    MuiText(stringResource(R.string.mui_groups), size = 22, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, bottom = 12.dp))
                    Box(Modifier.fillMaxWidth().weight(1f)) { MuiCenterScroll {
                        LazyColumn(
                            Modifier.fillMaxSize(), state = state,
                            contentPadding = PaddingValues(top = 6.dp, bottom = 30.dp, start = 4.dp, end = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            itemsIndexed(rows, key = { _, e -> e.key }) { i, e ->
                                val h = e.heading
                                if (h != null) {
                                    MuiPlaylistHeading(
                                        e, folded = h in collapsed, holdsSelected = groups.any { it.id == selectedId && it.section == h },
                                        requester = if (i == at) req else null,
                                        onOk = { vm.togglePlaylistCollapsed(h) },
                                    )
                                } else e.group?.let { g ->
                                    CategoryRow(
                                        g, g.id == selectedId, if (i == at) req else null,
                                        showCount = settings.showGroupCounts, showIcon = settings.groupIcons,
                                        onOk = { onPick(g) }, onLong = {},
                                    )
                                }
                            }
                        }
                    } }
                }
            }
        }
    }
}

/** The group list's slide (a quick ease, like the classic guide's group column). */
private fun <T> muiPanelMove(): androidx.compose.animation.core.FiniteAnimationSpec<T> =
    androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing)


/** One row of a group list: a group (null: the Search row), or a playlist's heading ([heading] = its id). */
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
) {
    MuiFocusBox(
        modifier.fillMaxWidth().padding(top = 6.dp), shape = RoundedCornerShape(12.dp), scale = 1f, ring = false,
        requester = requester, onClick = onOk, fill = Mui.Focus,
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (folded) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown, null,
                tint = if (focused) Mui.Text else Mui.accent, modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            MuiText(e.headingName.uppercase(), size = 14, weight = FontWeight.Bold, color = if (focused) Mui.Text else Mui.accent, modifier = Modifier.weight(1f))
            // Folded with the group you are in inside it: a dot instead of the count, so you can tell where it went.
            MuiText(if (folded && holdsSelected) "•" else "${e.headingCount}", size = 14, weight = FontWeight.SemiBold, color = Mui.Dim)
        }
    }
}
