package com.nuvio.tv.livetv.ui

import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import com.nuvio.tv.remote.RemoteAction
import com.nuvio.tv.remote.RemoteScreen
import com.nuvio.tv.remote.host.RemoteActionHost

import com.nuvio.tv.livetv.data.LiveTvRepository
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.livetv.data.CatchupUrlBuilder
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelNameSchedule
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.guide.GuideEventTitles
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.descriptionText
import com.nuvio.tv.livetv.model.guideTitleWithSub
import com.nuvio.tv.livetv.model.subTitle
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.OpenGroup
import com.nuvio.tv.livetv.model.effectiveGuideSize
import com.nuvio.tv.ui.theme.NuvioTheme
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.hazeEffect
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.ui.util.tryRequestFocus

private const val SLOT_MS = 30L * 60L * 1000L
private const val WINDOW_MS = 2L * 60L * 60L * 1000L

private enum class GuideColumn { CHANNEL, PROGRAM }

/** What the cursor currently sits on in a channel row. */
private data class GuideBlock(val startMs: Long, val stopMs: Long, val program: EpgProgram?)

private data class MenuTarget(val channel: LiveChannel, val block: GuideBlock?)

private fun EpgProgram.titleForGuide(englishEvent: Boolean): String =
    if (englishEvent) preferredEnglishEventTitle() ?: title else title

private fun EpgProgram.infoTitleForGuide(englishEvent: Boolean, noInfoText: String? = null): String {
    val displayTitle = titleForGuide(englishEvent)
    val text = titleMarks(displayTitle).title
    // A listing with no real show shows the translated placeholder; the stored title
    // stays English so the placeholder checks keep matching it.
    val shown = if (noInfoText != null && LiveTvRepository.isPlaceholderTitle(text)) noInfoText else text
    val subtitle = subTitle?.takeUnless {
        englishEvent && (displayTitle != title || GuideEventTitles.isClearlyNonEnglish(it))
    }
    return guideTitleWithSub(shown, subtitle)
}

private fun floorSlot(ms: Long) = ms - Math.floorMod(ms, SLOT_MS)

private const val HOUR_BLOCK_MS = 60L * 60L * 1000L

/** Reuse prepared listings while the channel's guide inputs stay unchanged. */
@Composable
private fun rememberGuidePrograms(ch: LiveChannel?, list: List<EpgProgram>, nowMs: Long, pastHours: Int): List<EpgProgram> {
    val noGuideTitle = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_program_guide)
    return remember(ch?.key, ch?.catchup?.days, list, Math.floorDiv(nowMs, HOUR_BLOCK_MS), pastHours, noGuideTitle) {
        if (ch == null) emptyList() else prepareGuidePrograms(ch, list, nowMs, pastHours, noGuideTitle)
    }
}

/** The first midnight (device time) after [ms]. */
private fun nextMidnight(ms: Long): Long = java.util.Calendar.getInstance().apply {
    timeInMillis = ms
    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    add(java.util.Calendar.DAY_OF_MONTH, 1)
}.timeInMillis

@Composable
fun LiveTvGuideScreen(
    onOpenFullscreen: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRecordings: () -> Unit = {},
    onFindInNuvio: () -> Unit = {},
    onOpenNuvioSearch: () -> Unit = onFindInNuvio,
    /** Find & stream: the show's movie or series page in Nuvio (one clear match). */
    onOpenNuvioTitle: (NuvioTitle) -> Unit = { onFindInNuvio() },
    onReturnToSports: () -> Unit = {},
    /** A recording played here from Recordings or the Calendar: Back goes back to that screen (its route). */
    onReturnTo: (String) -> Unit = {},
    viewModel: LiveTvViewModel = hiltViewModel(),
    onOpenMultiview: () -> Unit = {},
    onOpenSportsMultiview: (Int, String?) -> Unit = { _, _ -> onOpenMultiview() },
    /** Full screen, the Channel Row's Games list: the game you're watching, on the Sports page. */
    onOpenSportsGame: (String) -> Unit = {},
    /** Asked when this screen goes away: false when it's only a Live TV screen on top (full screen, settings…) that Back returns from. */
    leftLiveTv: () -> Boolean = { true },
    isCurrentDestination: Boolean = true,
) {
    // Left Live TV for somewhere else: Recently Watched shows its real order when you come back.
    val leftCheck = androidx.compose.runtime.rememberUpdatedState(leftLiveTv)
    androidx.compose.runtime.DisposableEffect(viewModel) {
        val profile = viewModel.activeProfileId.value
        onDispose { if (leftCheck.value()) viewModel.leaveLiveTv(profile) }
    }
    // Hold the first draw until the saved settings and menu look are read. Before that the guide
    // only has the built-in defaults, and it drew one frame of the old look, then redrew.
    val settingsLoaded by viewModel.settingsLoaded.collectAsStateWithLifecycle()
    val menuLoaded by viewModel.menuStyleLoaded.collectAsStateWithLifecycle()
    var startupChecked by remember(viewModel) { mutableStateOf(false) }
    var startFullscreen by remember(viewModel) { mutableStateOf(false) }
    DisposableEffect(viewModel) {
        onDispose { if (startFullscreen) LiveTvFullscreen.active.value = false }
    }
    LaunchedEffect(settingsLoaded, viewModel) {
        if (!settingsLoaded || startupChecked) return@LaunchedEffect
        fun mayStartLastChannel() = !LiveTvFullscreen.pending &&
            com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value == null &&
            viewModel.playbackState.value.channelKey == null

        if (mayStartLastChannel()) {
            // The guide's normal path still handles a missing cache or a first import. Give
            // an existing channel list a short head start while reading the menu preferences.
            viewModel.autoPlayCandidate(waitForChannelsMs = 550, consumeOnMiss = false)?.let { channel ->
                if (mayStartLastChannel()) {
                    startFullscreen = true
                    LiveTvFullscreen.active.value = true
                    viewModel.preview(channel)
                }
            }
        }
        startupChecked = true
    }
    if (!settingsLoaded || !startupChecked || (!menuLoaded && !startFullscreen)) {
        Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background))
        return
    }
    // Modern Interface: the guide reads its grays through NuvioTheme.colors, so one wrapper restyles it.
    ModernGuideTheme {
        LiveTvGuideScreenBody(
            onOpenFullscreen = onOpenFullscreen,
            onOpenSettings = onOpenSettings,
            onOpenRecordings = onOpenRecordings,
            onOpenMultiview = onOpenMultiview,
            onOpenSportsMultiview = onOpenSportsMultiview,
            onFindInNuvio = onFindInNuvio,
            onOpenNuvioSearch = onOpenNuvioSearch,
            onOpenNuvioTitle = onOpenNuvioTitle,
            onReturnToSports = onReturnToSports,
            onReturnTo = onReturnTo,
            onOpenSportsGame = onOpenSportsGame,
            isCurrentDestination = isCurrentDestination,
            viewModel = viewModel,
            initialFullscreen = startFullscreen,
        )
    }
}

@Composable
private fun LiveTvGuideScreenBody(
    onOpenFullscreen: () -> Unit,
    onOpenSettings: () -> Unit,
    /** Opens Recordings (the ● button beside the ⚙). */
    onOpenRecordings: () -> Unit = {},
    onOpenMultiview: () -> Unit = {},
    onOpenSportsMultiview: (Int, String?) -> Unit = { _, _ -> onOpenMultiview() },
    onFindInNuvio: () -> Unit = {},
    onOpenNuvioSearch: () -> Unit = onFindInNuvio,
    onOpenNuvioTitle: (NuvioTitle) -> Unit = { onFindInNuvio() },
    /** Full screen was opened from the Sports page: Back goes back there. */
    onReturnToSports: () -> Unit = {},
    onReturnTo: (String) -> Unit = {},
    onOpenSportsGame: (String) -> Unit = {},
    isCurrentDestination: Boolean = true,
    viewModel: LiveTvViewModel = hiltViewModel(),
    initialFullscreen: Boolean = false,
) {
    // Full screen happens right here, TiviMate style: the same video view grows from the
    // preview window to the whole screen and back. The picture never moves to a different
    // view, which is what froze it (or left it loading) on some TVs.
    // Decide before drawing, including when an existing guide receives another request.
    // Multiview handoffs still wait for their profile/channel checks below.
    // Android 8.0 boxes (older Sony and similar) have little CPU and graphics to spare: the
    // guide does less work in the background there (see legacyGuide below).
    val legacyGuide = android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.O
    val queuedSportsHandoff by com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.collectAsStateWithLifecycle()
    var fullscreenShown by remember { mutableStateOf(initialFullscreen) }
    val fullscreen by remember {
        derivedStateOf {
            fullscreenShown || (LiveTvFullscreen.pending && queuedSportsHandoff == null &&
                com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value == null)
        }
    }
    val sportsHandoffOnOpen = remember {
        com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value != null
    }
    // For the smoothness line in the start-up report: guide and full screen counted apart.
    val perfView = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(fullscreen) {
        runCatching {
            androidx.metrics.performance.PerformanceMetricsState.getHolderForHierarchy(perfView).state
                ?.putState("LiveTv", if (fullscreen) "Live TV full screen" else "Live TV guide")
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            runCatching {
                androidx.metrics.performance.PerformanceMetricsState.getHolderForHierarchy(perfView).state?.removeState("LiveTv")
            }
        }
    }
    // Where you were browsing when you held Back / pressed Play to go full screen; restored
    // when you come back, so you return to the channel you had selected.
    var savedSpot by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var exitFullscreenTick by remember { mutableIntStateOf(0) }
    // Back to the guide with the preview window off: the channel stopped, still highlighted.
    var stoppedKey by remember { mutableStateOf<String?>(null) }
    // Full screen asked for from elsewhere and about to open: the guide mustn't take the
    // highlight meanwhile (it used to land on the hidden group list behind the video, so OK and
    // Back did nothing until pressed several times).
    var fullscreenComing by remember { mutableStateOf(false) }
    fun goFullscreen() {
        fullscreenShown = true
    }
    fun openMultiview(channelKey: String?) {
        com.nuvio.tv.livetv.multiview.MultiviewQueue.preparePrimary(
            viewModel.activeProfileId.value, channelKey?.let(ChannelPlacement::baseKeyOf)
        )
        onOpenMultiview()
    }
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val channelFilters by viewModel.guideFilters.collectAsStateWithLifecycle()
    val filterCoverage by viewModel.guideFilterCoverage.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val user by viewModel.userState.collectAsStateWithLifecycle()
    // Channels being recorded, and the show being recorded (for the REC dot). Uses the show's own
    // times when known, so extra time after it doesn't also put a dot on the next show.
    val recordingsList by viewModel.recordings.collectAsStateWithLifecycle()
    // Recording progress changes frequently. Only invalidate the guide when a REC span changes.
    val recordingUntil by remember(viewModel) {
        derivedStateOf {
            recordingsList.asSequence().filter { it.isRecording }.associate {
                it.channelKey to if (it.programStopMs > it.programStartMs && it.programStartMs > 0L) {
                    it.programStartMs to it.programStopMs
                } else {
                    it.startedAtMs to it.stopAtMs
                }
            }
        }
    }
    val schedulesList by viewModel.schedules.collectAsStateWithLifecycle()
    val seriesList by viewModel.seriesRules.collectAsStateWithLifecycle()
    // Shows set to record, by channel (for the red dot in the guide).
    val scheduledStarts = remember(schedulesList) { schedulesList.groupBy({ it.channel.key }, { it.startMs }).mapValues { it.value.toSet() } }
    // Reminders by channel, worked out once (each row used to filter the whole list itself, and
    // got a new set every redraw, so no row could ever skip redrawing).
    val reminderStartsByChannel = remember(user.reminders) {
        user.reminders.groupBy({ it.channelKey }, { it.startMs }).mapValues { it.value.toSet() }
    }
    // The guide's width, measured once for every row (see ProgramArea).
    var gridWidthPx by remember { mutableIntStateOf(0) }
    var gridHeightPx by remember { mutableIntStateOf(0) }

    /** The Record item for a show, or null when it can't be recorded (already over, no catch-up). */
    @androidx.annotation.StringRes
    fun recordLabel(ch: LiveChannel, p: EpgProgram?): Int? {
        p ?: return null
        if (p.channelNameSchedule != null) return null
        val nowMs = System.currentTimeMillis()
        val onNow = nowMs >= p.startMs && nowMs < p.stopMs
        return when {
            onNow && (recordingUntil.containsKey(ch.key) ||
                recordingUntil.containsKey(com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key))) -> com.nuvio.tv.R.string.livetv_backups_stop_recording
            p.startMs in (scheduledStarts[ch.key] ?: scheduledStarts[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)]).orEmpty() -> com.nuvio.tv.R.string.livetv_backups_cancel_recording
            p.stopMs <= nowMs -> if (CatchupUrlBuilder.isAvailable(ch, p, nowMs)) com.nuvio.tv.R.string.iptv_guide_save_to_recordings else null
            else -> com.nuvio.tv.R.string.livetv_backups_record
        }
    }
    @androidx.annotation.StringRes
    fun seriesLabel(ch: LiveChannel, p: EpgProgram?): Int? {
        p ?: return null
        if (p.channelNameSchedule != null) return null
        if (p.stopMs <= System.currentTimeMillis()) return null
        val n = com.nuvio.tv.livetv.data.LiveTvRepository.normalize(titleMarks(p.title).title)
        return if (seriesList.any { !it.matchKeyword && it.channel.key == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key) && it.norm == n }) com.nuvio.tv.R.string.livetv_backups_stop_recording_series else com.nuvio.tv.R.string.livetv_backups_record_series
    }
    fun doRecord(ch: LiveChannel, p: EpgProgram) {
        val nowMs = System.currentTimeMillis()
        if (nowMs >= p.startMs && nowMs < p.stopMs && (recordingUntil.containsKey(ch.key) ||
                recordingUntil.containsKey(com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)))) viewModel.toggleRecording(ch)
        else viewModel.toggleScheduled(ch, p)
    }
    fun doSeries(ch: LiveChannel, p: EpgProgram, newOnly: Boolean = false) {
        com.nuvio.tv.livetv.record.LiveTvNotice.show(viewModel.toggleSeries(ch, p, newOnly))
    }
    val programs by viewModel.programs.collectAsStateWithLifecycle()
    val presentation by viewModel.guidePresentation.collectAsStateWithLifecycle()
    val displayPrograms = presentation.programOverrides
    val liveEventName = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_guide_dedicated_event)
    fun guideChannelName(ch: LiveChannel): String {
        val label = presentation.eventLabels[ch.key]
        return if (label?.replaceName == true && ch.key !in user.channelNames) label.englishName ?: liveEventName
        else ch.name
    }
    val status by viewModel.status.collectAsStateWithLifecycle()
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    // A channel playing in the preview window: keep the TV awake (no screen saver), like full
    // screen does (full screen keeps it awake too; see KeepScreenAwake).
    val previewPlaying = playback.channelKey != null && (playback.isPlaying || playback.isBuffering) && !playback.userPaused
    KeepScreenAwake(previewPlaying)
    val now by viewModel.now.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // For notices shown from effects and click handlers (where stringResource can't be called).
    val noticeContext = androidx.compose.ui.platform.LocalContext.current

    PauseLiveTvInBackground(viewModel.playback)

    // Keep the shared player alive while the guide is on screen.
    DisposableEffect(Unit) {
        viewModel.playback.attach()
        onDispose { viewModel.playback.detach() }
    }
    // Multiview releases the panes before sending this key. The current guide can receive
    // it as soon as it starts, even if the navigation transition delays RESUMED.
    val sportsHandoff = queuedSportsHandoff
    if (sportsHandoff != null && isCurrentDestination) {
        val source = if (sportsHandoff.sportsSource) {
            hiltViewModel<com.nuvio.tv.livetv.sports.SportsWatchViewModel>()
        } else null
        val owner = LocalLifecycleOwner.current
        DisposableEffect(source, sportsHandoff) {
            val lease = source?.acquireViewing()
            onDispose {
                lease?.close()
                // Leaving before resolution abandons this request, without clearing a newer one.
                com.nuvio.tv.livetv.sports.SportsWatchLaunch.cancelSingleHandoff(sportsHandoff)
            }
        }
        LaunchedEffect(sportsHandoff, owner) {
            val handoff = sportsHandoff
            fullscreenComing = true
            owner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            val channel = withTimeoutOrNull(15_000L) {
                if (source == null) viewModel.awaitMultiviewPlaylistChannel(handoff.profileId, handoff.channelKey)
                else combine(source.currentProfile, source.allowedChannels) { profile, allowed ->
                    profile to allowed.firstOrNull { it.key == handoff.channelKey && source.mayPlay(it) }
                }.first { (profile, channel) -> profile != handoff.profileId || channel != null }.second
            }
            owner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            if (com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value != handoff) return@LaunchedEffect
            LiveTvFullscreen.pending = false
            val profile = viewModel.activeProfileId.value
            if (channel == null || profile != handoff.profileId ||
                !(source?.mayPlay(channel) ?: viewModel.mayResumeMultiviewPlaylistChannel(profile, channel))) {
                viewModel.playback.stop()
                fullscreenShown = false
                fullscreenComing = false
                com.nuvio.tv.livetv.sports.SportsWatchLaunch.cancelSingleHandoff(handoff)
                com.nuvio.tv.livetv.record.LiveTvNotice.show(noticeContext.getString(com.nuvio.tv.R.string.iptv_guide_stream_unavailable))
                return@LaunchedEffect
            }
            viewModel.preview(channel)
            fullscreenShown = true
            fullscreenComing = false
            com.nuvio.tv.livetv.sports.SportsWatchLaunch.finishSingleHandoff(handoff, profile)
        }
    }
    // Preview window off: nothing plays behind the guide. Not when the guide is only on its way
    // to full screen (a game opened from Sports, the home screen row, a reminder, search…):
    // stopping then left full screen on "Nothing playing".
    LaunchedEffect(settings.showPreview) {
        if (!settings.showPreview && !LiveTvFullscreen.pending && !fullscreenComing && !fullscreen &&
            com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value == null) viewModel.playback.stop()
    }

    val gridFocus = remember { FocusRequester() }
    val groupsFocus = remember { FocusRequester() }
    val contentFocus = LocalContentFocusRequester.current

    var column by remember { mutableStateOf(GuideColumn.CHANNEL) }
    var row by remember { mutableIntStateOf(0) }
    var cursorMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var windowStart by remember { mutableLongStateOf(floorSlot(System.currentTimeMillis())) }
    // Going back in time on catch-up channels: fetch their full catch-up archive (many guide
    // files only reach about a day back; the provider keeps up to a week or more).
    var pendingGroupId by remember { mutableStateOf<String?>(null) }
    // The group list slides in from the left when you press Left, and slides away again when
    // you pick a group or go back to the channels, giving the guide the full width.
    var groupsOpen by remember { mutableStateOf(false) }
    var leftTapPending by remember { mutableStateOf(false) }
    // Up on the first channel: a tap wraps to the last, holding it goes to the ⚙ in the top bar.
    var upTopPending by remember { mutableStateOf(false) }
    var upTopFired by remember { mutableStateOf(false) }
    var upTopJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Holding Up down the list: when it gets to the top it stops there; held on a moment, it goes to the ⚙.
    var heldTopSince by remember { mutableStateOf(0L) }
    var lastVerticalAt by remember { mutableStateOf(0L) }
    var okHoldJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var okDuringScroll by remember { mutableStateOf(false) }
    var lastHeldLeftAt by remember { mutableStateOf(0L) }
    // "Browse by channel name": the highlight is on the channel name itself (OK plays it,
    // Right steps into its shows, Left opens the groups).
    var nameFocus by remember { mutableStateOf(false) }
    var focusGroupsOnOpen by remember { mutableStateOf(false) }
    // Manage visibility (TiviMate style): every channel in the group, hidden ones included.
    var visibilityMode by remember { mutableStateOf(false) }
    // Reorder channels: on while reordering (several channels can be moved one after another);
    // the channel picked up (null between moves), and the group's list while you move them.
    var reorderActive by remember { mutableStateOf(false) }
    var reorderKey by remember { mutableStateOf<String?>(null) }
    var reorderList by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var reorderGroupId by remember { mutableStateOf("") }
    var copyPickerFor by remember { mutableStateOf<LiveChannel?>(null) }
    // After saving a new order, keep showing it until the group reloads in that order
    // (otherwise the cursor lands on the channel's old spot for a moment).
    var savedOrder by remember { mutableStateOf<List<LiveChannel>?>(null) }
    // Reorder groups: the group being moved, and the group order while you move it.
    var groupReorderId by remember { mutableStateOf<String?>(null) }
    // Reorder groups is open (a group in hand or not), the groups ticked to move together
    // (hold OK), and where the highlight goes after a move.
    var groupReorderMode by remember { mutableStateOf(false) }
    var groupTicked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var groupReorderFocus by remember { mutableStateOf<String?>(null) }
    var groupWorking by remember { mutableStateOf<List<ChannelGroup>>(emptyList()) }
    // Manage visibility for groups: every group (hidden ones too) and which ones are hidden.
    var groupVisibilityList by remember { mutableStateOf<List<ChannelGroup>?>(null) }
    var groupHiddenPending by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Manage group visibility: the group highlighted in it, and a group to put the highlight on
    // (scrolled to first; the number makes each ask new). Opening, saving and the hide/show all
    // question keep you where you were instead of going back to the top of the list.
    var groupVisibilityFocus by remember { mutableStateOf<String?>(null) }
    var savingGroupVisibility by remember { mutableStateOf(false) }
    var groupJump by remember { mutableStateOf<Pair<String, Int>?>(null) }
    fun jumpToGroup(id: String?) { if (id != null) groupJump = id to ((groupJump?.second ?: 0) + 1) }
    // Hide all / show all (Left / Right while managing visibility) ask first: one stray Left
    // used to hide everything.
    var bulkVisibility by remember { mutableStateOf<BulkVisibility?>(null) }
    // Parental controls: the group waiting for its PIN (and whether that removes the lock).
    var pinGroup by remember { mutableStateOf<ChannelGroup?>(null) }
    var pinWrong by remember { mutableStateOf(false) }
    var pinRemovesLock by remember { mutableStateOf(false) }
    val playlistNames by viewModel.playlistNames.collectAsStateWithLifecycle()
    val addonPlaylists by viewModel.addonPlaylists.collectAsStateWithLifecycle()
    val collapsedPlaylists by viewModel.collapsedPlaylists.collectAsStateWithLifecycle()
    var savedMovedKey by remember { mutableStateOf<String?>(null) }
    var visibilityChannels by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var pendingHidden by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Pick favorites (several at once, TiviMate style): a group's channels, ★ on the ones picked.
    var favoritesMode by remember { mutableStateOf(false) }
    var favoritesChannels by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var pendingFavorites by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Copy channels to a group (several at once): a group's channels, ✓ on the ones picked.
    var copyPickMode by remember { mutableStateOf(false) }
    var copyPickChannels by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var copyPicked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var copyTargetPicker by remember { mutableStateOf(false) }
    // A channel to move the cursor to once it's in the list (after a group switch, etc).
    var highlightKey by remember { mutableStateOf<String?>(null) }
    val groupsListState = rememberLazyListState()
    var menuTarget by remember { mutableStateOf<MenuTarget?>(null) }
    /** Fix match open for this show (hold OK on it → Fix match). */
    var fixMatchFor by remember { mutableStateOf<Pair<EpgProgram, LiveChannel>?>(null) }
    var guideGearOpen by remember { mutableStateOf(false) }
    var guideFiltersOpen by remember { mutableStateOf(false) }
    val guideGearFocus = remember { FocusRequester() }
    val groupSearchFocus = remember { FocusRequester() }
    /** Schedule a Recording (long-press menu): the channel it's for. */
    var manualRecordingFor by remember { mutableStateOf<LiveChannel?>(null) }
    var infoTarget by remember { mutableStateOf<MenuTarget?>(null) }
    var stationPicker by remember { mutableStateOf<LiveChannel?>(null) }
    // Program info opened from the hold-OK menu: Back goes back to that menu (on Program info).
    var infoFromMenu by remember { mutableStateOf(false) }
    var menuOnInfo by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    // Shows search: the words searched for while its results are open, and kept while one of
    // them is open in Information (Back there goes back to the results).
    var showsQuery by remember { mutableStateOf<String?>(null) }
    var showsReopen by remember { mutableStateOf<String?>(null) }
    var textPrompt by remember { mutableStateOf<TextPrompt?>(null) }
    var groupMenu by remember { mutableStateOf<ChannelGroup?>(null) }
    // A playlist's heading held: its menu (rename; add-on lists also guide matching, update now).
    var playlistMenu by remember { mutableStateOf<String?>(null) }
    var epgPickerFor by remember { mutableStateOf<LiveChannel?>(null) }
    var logoPickerFor by remember { mutableStateOf<LiveChannel?>(null) }
    var logoPanelFocusTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(epgPickerFor) { if (epgPickerFor != null) viewModel.ensureEpgDetails() }
    // The guides' channel lists are only kept while Assign EPG or the logo picker is open.
    val epgListsOpen = epgPickerFor != null || logoPickerFor != null
    DisposableEffect(epgListsOpen) { onDispose { if (epgListsOpen) viewModel.releaseEpgLists() } }
    var epgPanelFocusTick by remember { mutableIntStateOf(0) }
    val epgSources by viewModel.epgSources.collectAsStateWithLifecycle()
    val epgListsLoading by viewModel.epgListsLoading.collectAsStateWithLifecycle()
    val epgAutoMatches by viewModel.epgAutoMatches.collectAsStateWithLifecycle()
    val menuStyle by viewModel.menuStyle.collectAsStateWithLifecycle()
    val panelHaze = remember { dev.chrisbanes.haze.HazeState() }
    var gridFocused by remember { mutableStateOf(false) }
    var longPressFired by remember { mutableStateOf(false) }
    var numberBuffer by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    // "Unassigned channels" (from the Assign EPG panel): only channels with no guide data.
    var epgUnassignedOnly by remember { mutableStateOf(false) }
    val partialGuide by viewModel.guideIsPartial.collectAsStateWithLifecycle()
    val guideGeneration by viewModel.guideGeneration.collectAsStateWithLifecycle()
    if (playback.channelKey != null && com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) {
        LaunchedEffect(playback.channelKey, guideGeneration, now, settings.epgOffsetMinutes) {
            viewModel.loadChannelWindow(listOfNotNull(playback.channelKey))
        }
    }
    val unassigned = if (epgUnassignedOnly && partialGuide) {
        val profile by viewModel.activeProfileId.collectAsStateWithLifecycle()
        var found by remember(ui.channels, profile, guideGeneration, settings.epgOffsetMinutes) {
            mutableStateOf<List<LiveChannel>?>(null)
        }
        LaunchedEffect(ui.channels, profile, guideGeneration, settings.epgOffsetMinutes, now / 60_000L) {
            viewModel.unassignedChannels(ui.channels)?.let { found = it }
        }
        found
    } else null
    val channels = when {
        visibilityMode -> visibilityChannels
        favoritesMode -> favoritesChannels
        copyPickMode -> copyPickChannels
        reorderActive -> reorderList
        savedOrder != null -> savedOrder!!
        // Keep the original list stable while checking the selected group in SQLite.
        unassigned != null -> unassigned
        epgUnassignedOnly && !partialGuide -> remember(ui.channels, programs) {
            ui.channels.filter { programs[it.key].isNullOrEmpty() }
        }
        else -> ui.channels
    }
    fun finishChannelVisibility() {
        val all = visibilityChannels
        val shown = all.filter { it.key !in pendingHidden }
        val keep = all.getOrNull(row)?.takeIf { it.key !in pendingHidden }
            ?: all.drop(row + 1).firstOrNull { it.key !in pendingHidden }
            ?: all.take(row).lastOrNull { it.key !in pendingHidden }
        val slot = (row - listState.firstVisibleItemIndex).coerceAtLeast(0)
        val slotOffset = listState.firstVisibleItemScrollOffset
        viewModel.saveVisibility(all, pendingHidden)
        val rows = ui.stations?.rows(shown)
        savedOrder = rows?.channels ?: shown
        savedMovedKey = keep?.key
        visibilityMode = false
        row = savedOrder.orEmpty().indexOfFirst { it.key == ui.rowKey(keep?.key, rows) }.coerceAtLeast(0)
        scope.launch {
            delay(40)
            listState.scrollToItem((row - slot).coerceAtLeast(0), if (row - slot >= 0) slotOffset else 0)
            runCatching { gridFocus.requestFocus() }
        }
    }
    fun finishGroupVisibility() {
        if (savingGroupVisibility) return
        val all = groupVisibilityList ?: return
        val hidden = groupHiddenPending
        val previouslyHidden = viewModel.userState.value.hiddenGroups
        val changed = all.map { it.id }.filter { (it in previouslyHidden) != (it in hidden) }
        val selected = viewModel.uiState.value.selectedGroupId
        val at = all.indexOfFirst { it.id == groupVisibilityFocus }
        // Keep the working list on screen until the guide has published the saved groups.
        savingGroupVisibility = true
        scope.launch {
            try {
                val savedGroups = if (changed.isEmpty()) viewModel.uiState.value else {
                    viewModel.saveGroupVisibility(all, hidden)
                    withTimeoutOrNull(1_000L) {
                        viewModel.uiState.first { state ->
                            val visible = state.groups.mapTo(HashSet()) { it.id }
                            changed.all { id -> (id !in visible) == (id in hidden) }
                        }
                    } ?: viewModel.uiState.value
                }
                val visible = savedGroups.groups.mapTo(HashSet()) { it.id }
                val keep = all.getOrNull(at)?.takeIf { it.id !in hidden && it.id in visible }
                    ?: all.drop(at + 1).firstOrNull { it.id !in hidden && it.id in visible }
                    ?: all.take(at.coerceAtLeast(0)).lastOrNull { it.id !in hidden && it.id in visible }
                if (selected in hidden) {
                    viewModel.selectGroup(keep?.id ?: savedGroups.defaultGroupId)
                }
                groupVisibilityList = null
                groupVisibilityFocus = null
                jumpToGroup(keep?.id ?: savedGroups.defaultGroupId)
            } catch (_: java.io.IOException) {
                com.nuvio.tv.livetv.record.LiveTvNotice.show(noticeContext.getString(com.nuvio.tv.R.string.iptv_guide_save_visibility_failed))
            } finally {
                savingGroupVisibility = false
            }
        }
    }
    val selectedGroupTitle = ui.groups.firstOrNull { it.id == ui.selectedGroupId }?.title
        ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_all_channels)
    // The group on screen gets its listings for every day ahead (Guide Days Ahead), in the
    // background, so scrolling ahead in it doesn't run out after half a day.
    // Also after a guide update, which keeps only the hours around now in memory.
    // A new block starts every eight rows, so moving one row rarely schedules more I/O.
    val rangeStep = row / 8
    val rangeKeys = remember(channels, rangeStep) {
        val from = (rangeStep * 8 - 8).coerceIn(0, channels.size)
        channels.subList(from, minOf(from + 40, channels.size)).map { it.key }
    }
    val windowDuration = guideWindowMs(settings)
    if (!fullscreen) StalkerGuideRows(viewModel, listState, channels,
        if (now in windowStart until windowStart + windowDuration) floorSlot(now) else windowStart)
    LaunchedEffect(windowStart, windowDuration, rangeKeys, guideGeneration, settings.epgOffsetMinutes) {
        viewModel.ensureGuideRange(windowStart - 2 * 3_600_000L,
            windowStart + windowDuration + 6 * 3_600_000L, rangeKeys)
    }
    if (!legacyGuide && !fullscreen && rangeKeys.isNotEmpty()) {
        LaunchedEffect(rangeKeys, guideGeneration, settings.epgOffsetMinutes, settings.epgFutureDays) {
            delay(400)
            viewModel.ensureGroupFullRange(rangeKeys)
        }
    }

    // A different group opens at its top. (It used to jump to the playing channel when that
    // channel was in the group too, e.g. after playing it from Favorites.) Opening Live TV and
    // coming back from full screen still land on the playing channel: that goes through
    // highlightKey below. The list just changing size keeps the cursor where it is.
    var cursorGroupId by remember { mutableStateOf<String?>(null) }
    var previousRows by remember { mutableStateOf(emptyList<LiveChannel>()) }
    var previouslyGrouped by remember { mutableStateOf(false) }
    LaunchedEffect(ui.selectedGroupId, channels.size, ui.stations) {
        val keep = if (previouslyGrouped || ui.stations != null) previousRows.getOrNull(row)?.key else null
        previousRows = channels
        previouslyGrouped = ui.stations != null
        if (highlightKey != null) return@LaunchedEffect
        val groupChanged = cursorGroupId != null && cursorGroupId != ui.selectedGroupId
        val first = cursorGroupId == null
        cursorGroupId = ui.selectedGroupId
        if (groupChanged) {
            row = 0
            listState.scrollToItem(0)
        } else if (first) {
            val playingKey = ui.rowKey(playback.channelKey)
            val playingIdx = if (playingKey == null) -1 else channels.indexOfFirst { it.key == playingKey }
            row = if (playingIdx >= 0) playingIdx else row.coerceIn(0, (channels.size - 1).coerceAtLeast(0))
            listState.scrollToItem((row - 2).coerceAtLeast(0))
        } else {
            val at = ui.rowKey(keep)?.let { key -> channels.indexOfFirst { it.key == key } } ?: -1
            row = if (at >= 0) at else row.coerceIn(0, (channels.size - 1).coerceAtLeast(0))
        }
    }
    // Keep the window anchored on "now" while the user is not browsing ahead.
    LaunchedEffect(now) {
        if (column == GuideColumn.CHANNEL) {
            windowStart = floorSlot(now)
            cursorMs = now
        }
    }
    // Opening Live TV from the menu: show the group list on the group you last watched in.
    // Coming back from full screen: stay on the channel.
    LaunchedEffect(Unit) {
        delay(150)
        if (fullscreenComing || fullscreen) return@LaunchedEffect
        val returning = viewModel.consumeReturningFromFullscreen()
        val toGroups = returning && viewModel.consumeGroupsOnReturn()
        if (returning && !toGroups) {
            nameFocus = viewModel.settings.value.browseByChannelName
            runCatching { gridFocus.requestFocus() }
        } else {
            val loaded = viewModel.awaitGroups()
            // "Open on" Favorites or Default group: opening Live TV starts there every time
            // (not the group from earlier in this session, or the last channel's group).
            if (!returning && viewModel.settings.value.openGroup != OpenGroup.LAST && loaded != null) {
                viewModel.selectGroup(viewModel.openingGroupId(loaded))
            }
            delay(100)
            focusGroupsOnOpen = true
        }
    }
    LaunchedEffect(numberBuffer) {
        if (numberBuffer.isEmpty()) return@LaunchedEffect
        delay(1_200)
        val n = numberBuffer.toIntOrNull()
        numberBuffer = ""
        if (n != null) {
            val idx = channels.indexOfFirst { it.number == n }
            if (idx >= 0) {
                row = idx
                // The list follows: the highlight used to move to a row that was off screen.
                val shown = listState.layoutInfo.visibleItemsInfo
                val whole = shown.filter { it.offset >= listState.layoutInfo.viewportStartOffset &&
                    it.offset + it.size <= listState.layoutInfo.viewportEndOffset }.map { it.index }
                if (idx !in whole) runCatching { listState.scrollToItem((idx - 3).coerceAtLeast(0)) }
            } else {
                viewModel.channelByNumber(n)?.let { target ->
                    viewModel.selectGroup(ui.groupFor(target))
                    highlightKey = target.key
                }
            }
        }
    }

    /** Leaving full screen for the guide with the preview window off: playing stops (nothing to see it in). */
    fun stopIfNoPreview() {
        if (settings.showPreview) return
        stoppedKey = playback.channelKey
        viewModel.playback.stop()
    }
    /** Stop playback (the remote's Stop button or a button given that action), preview or not. */
    fun stopPlaying() {
        if (playback.channelKey == null) return
        stoppedKey = playback.channelKey
        viewModel.playback.stop()
    }
    fun focusGroups() {
        groupsOpen = true
        // If the group on screen sits in a folded playlist, unfold it so it can take focus.
        ui.groups.firstOrNull { it.id == ui.selectedGroupId }?.sourceId?.let { src ->
            if (src in viewModel.collapsedPlaylists.value) viewModel.togglePlaylistCollapsed(src)
        }
        scope.launch {
            // Let an unfolded playlist's groups appear first.
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            // Where the group really is in the list. With playlist headings, the headings are
            // rows too and folded playlists' groups aren't, so counting groups alone pointed
            // somewhere else: on a second playlist the group was never scrolled into view, and
            // Left from the channels (or from full screen) couldn't reach the groups at all.
            val idx = groupListIndex(
                ui.groups, ui.selectedGroupId, settings.groupPlaylistHeadings, viewModel.collapsedPlaylists.value
            ).coerceAtLeast(0)
            // Only a tile that is wholly on screen is left where it is: one that is partly cut off
            // would be scrolled into view by a fraction of a row, out of line with the channels.
            val gInfo = groupsListState.layoutInfo
            val visible = gInfo.visibleItemsInfo
                .filter { it.offset >= gInfo.viewportStartOffset && it.offset + it.size <= gInfo.viewportEndOffset }
                .map { it.index }
            if (idx !in visible) runCatching { groupsListState.scrollToItem((idx - 3).coerceAtLeast(0)) }
            // Try a few times: the group's tile has to be on screen before it can take focus.
            for (attempt in 0 until 4) {
                repeat(3) { androidx.compose.runtime.withFrameNanos { } }
                if (fullscreenComing || fullscreen) break
                if (groupsFocus.tryRequestFocus()) break
                runCatching { groupsListState.scrollToItem((idx - 3).coerceAtLeast(0)) }
            }
        }
    }

    // The group tiles line up with the channel rows because both lists only ever move a whole
    // row at a time (the group list does it in `stepGroup`, like the channel list's `moveRow`).
    // Nothing slides the group list into line afterwards any more: that slide was the jump.

    LaunchedEffect(windowStart < System.currentTimeMillis() - 6 * 3_600_000L, row / 6, channels.size) {
        if (windowStart >= System.currentTimeMillis() - 6 * 3_600_000L || channels.isEmpty()) return@LaunchedEffect
        delay(300)
        val from = (row - 6).coerceAtLeast(0)
        val to = (row + 14).coerceAtMost(channels.size)
        viewModel.loadCatchupArchive(channels.subList(from, to))
    }
    // Channels on screen with nothing from the guide file: ask the provider's API for them.
    LaunchedEffect(row / 6, channels, guideGeneration, status.loadedOnce) {
        if (channels.isEmpty() || (!status.loadedOnce && guideGeneration == 0)) return@LaunchedEffect
        delay(600)
        val from = (row - 6).coerceAtLeast(0)
        val to = (row + 14).coerceAtMost(channels.size)
        viewModel.loadMissingListings(channels.subList(from, to))
    }
    // Leaving full screen: the guide lands on the channel you were watching (in its group,
    // at the current time), not where you'd been browsing before going full screen.
    LaunchedEffect(exitFullscreenTick) {
        if (exitFullscreenTick == 0) return@LaunchedEffect
        val spot = savedSpot
        savedSpot = null
        val playing = playback.channelKey ?: stoppedKey
        stoppedKey = null
        if (playing != null) {
            // The group you watched it in (a Quick Channels list: Favorites, your own group…) if it
            // was another one; else stay in the group you were in if the channel's there;
            // otherwise its own group.
            val u = viewModel.userState.value
            val watchedIn = u.lastGroupId
            val playingCh = viewModel.channelByKey(playing)
            val origin = viewModel.backupReturn(playing, ui)
            if (origin != null) {
                if (origin.group != ui.selectedGroupId) viewModel.selectGroup(origin.group)
            } else if (watchedIn != null && watchedIn != ui.selectedGroupId && playingCh != null &&
                ui.groups.any { it.id == watchedIn } && channelInGroup(playingCh, watchedIn, u)
            ) {
                viewModel.selectGroup(watchedIn)
            } else if (channels.none { it.key == ui.rowKey(playing) }) {
                viewModel.displayChannels.value.firstOrNull { it.key == playing }?.groupId?.let { viewModel.selectGroup(it) }
            }
            highlightKey = origin?.row ?: playing
            windowStart = floorSlot(System.currentTimeMillis())
        } else if (spot != null) {
            viewModel.selectGroup(spot.first)
            spot.second?.let { highlightKey = it }
        }
        groupsOpen = false
        delay(80)
        runCatching { gridFocus.requestFocus() }
    }
    LaunchedEffect(fullscreen) { LiveTvFullscreen.active.value = fullscreen }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            LiveTvFullscreen.active.value = false
            com.nuvio.tv.livetv.sports.SportsLaunch.dropReturn()
        }
    }
    // Full screen asked for from elsewhere (home screen row, reminders, search…).
    val fullscreenRequests by LiveTvFullscreen.requests.collectAsStateWithLifecycle()
    LaunchedEffect(fullscreenRequests) {
        if (com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value != null) return@LaunchedEffect
        if (!LiveTvFullscreen.pending) return@LaunchedEffect
        fullscreenComing = true
        fullscreenShown = true
        LiveTvFullscreen.pending = false
        // A recording picked in Recordings or the Calendar.
        com.nuvio.tv.livetv.record.RecordingLaunch.take()?.let { r ->
            if (!viewModel.playRecording(r.recordingId, r.fromStart, r.poster)) {
                com.nuvio.tv.livetv.record.LiveTvNotice.show(
                    noticeContext.getString(
                        if (viewModel.recordingStillStarting(r.recordingId)) com.nuvio.tv.R.string.iptv_guide_recording_still_starting
                        else com.nuvio.tv.R.string.iptv_guide_recording_cant_play
                    )
                )
                fullscreenShown = false
                com.nuvio.tv.livetv.record.RecordingLaunch.takeReturn()?.let { onReturnTo(it) }
                fullscreenComing = false
                return@LaunchedEffect
            }
        }
        // Sports: a replay asked for while the guide was already open.
        com.nuvio.tv.livetv.sports.SportsLaunch.takeCatchup()?.let { c ->
            viewModel.sportsChannelByKey(c.channelKey)?.let { ch -> viewModel.playCatchup(ch, c.program) }
        }
    }
    LaunchedEffect(focusGroupsOnOpen) {
        if (focusGroupsOnOpen) {
            focusGroupsOnOpen = false
            focusGroups()
        }
    }

    // Moving through the group column shows that group straight away (Search opens on OK).
    LaunchedEffect(pendingGroupId) {
        val id = pendingGroupId ?: return@LaunchedEffect
        delay(350)
        if (id != ChannelGroup.SEARCH && id != ui.selectedGroupId) {
            viewModel.selectGroup(id)
            row = 0
            column = GuideColumn.CHANNEL
            windowStart = floorSlot(now)
            cursorMs = now
        }
    }

    // Opening Live TV (or coming back from full screen):
    //  1. "Auto-play last channel" (once per app launch) goes straight to full screen.
    //  2. Otherwise, if something is already playing, highlight it.
    //  3. Otherwise "Resume last channel in preview" starts the last channel in the preview.
    LaunchedEffect(Unit) {
        if (sportsHandoffOnOpen || com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value != null) return@LaunchedEffect
        // Sports: "Watch from the start" on a game (a replay through the channel's catch-up).
        com.nuvio.tv.livetv.sports.SportsLaunch.takeCatchup()?.let { c ->
            val ch = viewModel.sportsChannelByKey(c.channelKey)
            if (ch != null && viewModel.playCatchup(ch, c.program)) {
                goFullscreen()
                return@LaunchedEffect
            }
        }
        if (viewModel.playbackState.value.channelKey == null) viewModel.autoPlayCandidate()?.let { ch ->
            viewModel.preview(ch, startFullscreen = true)
            goFullscreen()
            return@LaunchedEffect
        }
        val target = viewModel.channelByKey(viewModel.playbackState.value.channelKey)
            ?: viewModel.resumeCandidate()?.also { viewModel.preview(it) }
            ?: return@LaunchedEffect
        // Only change group when coming back from full screen, or when "Open on" is Last group.
        // Then it's the group you watched in (a custom group stays a custom group), not the
        // channel's original playlist group. With Favorites / Default group the channel is only
        // highlighted when it's in the group Live TV opened on.
        val fromFullscreen = viewModel.isReturningFromFullscreen()
        val mayChangeGroup = fromFullscreen || viewModel.settings.value.openGroup == OpenGroup.LAST
        val group = viewModel.groupToShow(target, fromMenu = !fromFullscreen)
        if (group != null) {
            if (!mayChangeGroup) return@LaunchedEffect
            viewModel.selectGroup(group)
        }
        highlightKey = viewModel.backupReturn(target.key)?.row ?: target.key
    }
    LaunchedEffect(highlightKey, channels) {
        val key = highlightKey ?: return@LaunchedEffect
        val targetKey = ui.rowKey(key)
        val idx = channels.indexOfFirst { it.key == targetKey }
        if (idx < 0) return@LaunchedEffect
        row = idx
        column = GuideColumn.CHANNEL
        cursorGroupId = ui.selectedGroupId
        listState.scrollToItem((idx - 2).coerceAtLeast(0))
        highlightKey = null
    }

    // Back: leave program browsing, then leave a group for All channels, then open Nuvio's menu.
    val sidebarExpanded = com.nuvio.tv.LocalSidebarExpanded.current
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current
    // Right from Nuvio's menu back into Live TV: back to the group you left from. Left to
    // itself, the highlight went to whatever tile sat level with the menu item (often several
    // groups up, or the search button at the top of the list).
    var sidebarWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(sidebarExpanded) {
        if (sidebarExpanded) sidebarWasOpen = true
        else if (sidebarWasOpen) {
            sidebarWasOpen = false
            if (!fullscreen) focusGroups()
        }
    }
    BackHandler(enabled = !sidebarExpanded) {
        when {
            column == GuideColumn.PROGRAM -> {
                column = GuideColumn.CHANNEL
                windowStart = floorSlot(now)
                cursorMs = now
            }
            // Browse by channel name: from the shows, Back goes to the channel name first.
            settings.browseByChannelName && !nameFocus && !groupsOpen -> nameFocus = true
            // Back from search results: the group you were in before searching.
            ui.selectedGroupId == ChannelGroup.SEARCH && !groupsOpen -> {
                viewModel.leaveSearch()
                row = 0
                column = GuideColumn.CHANNEL
                windowStart = floorSlot(now)
                cursorMs = now
                scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
            }
            // Back from the channels: the group list, with the group you're in highlighted.
            !groupsOpen -> focusGroups()
            else -> openSidebar()
        }
    }

    fun findInNuvio(program: EpgProgram, channel: LiveChannel?) {
        // One clear match: its page in Nuvio. Otherwise search (for a series with a
        // "Show - Episode" title, the show's name).
        viewModel.findInNuvio(program, channel, onTitle = onOpenNuvioTitle) { title ->
            LiveTvSearchBridge.request(title)
            onFindInNuvio()
        }
    }

    val focusedChannel = channels.getOrNull(row)
    val focusedPrograms = rememberGuidePrograms(
        focusedChannel, (displayPrograms[focusedChannel?.key] ?: programs[focusedChannel?.key]).orEmpty(),
        now, settings.epgPastHours,
    )

    fun blockAt(list: List<EpgProgram>, at: Long): GuideBlock {
        list.firstOrNull { at >= it.startMs && at < it.stopMs }?.let { return GuideBlock(it.startMs, it.stopMs, it) }
        // A gap between two listed shows: the whole gap is one block (one highlight, one press
        // of Right to get past it), like a show with no information.
        val before = list.lastOrNull { it.stopMs <= at }
        val after = list.firstOrNull { it.startMs > at }
        // Already aired on a catch-up channel: an hour at a time, so each part can be replayed.
        if (at < now && focusedChannel?.catchup != null) {
            val hourStart = at - Math.floorMod(at, 3_600_000L)
            val s = maxOf(hourStart, before?.stopMs ?: Long.MIN_VALUE)
            val e = minOf(hourStart + 3_600_000L, after?.startMs ?: Long.MAX_VALUE, now)
            if (e > s) return GuideBlock(s, e, null)
        }
        if (before != null && after != null) return GuideBlock(before.stopMs, after.startMs, null)
        // Before the first or after the last listing (or no listings at all): 30 minute slots,
        // trimmed against the neighbouring show.
        var s = floorSlot(at)
        var e = s + SLOT_MS
        before?.let { if (it.stopMs > s) s = it.stopMs }
        after?.let { if (it.startMs < e) e = it.startMs }
        return GuideBlock(s, e, null)
    }

    val focusTime = if (column == GuideColumn.PROGRAM) cursorMs else now
    val focusedBlock = remember(focusedChannel, focusedPrograms, focusTime, now) {
        focusedChannel?.let { blockAt(focusedPrograms, focusTime) }
    }

    // A future portal listing may gain its archive id only after it airs. Refresh the
    // selected past schedule when browsing it; opening the guide does not fan out requests.
    LaunchedEffect(focusedChannel?.key, focusedBlock?.program?.startMs, focusedBlock?.program?.channelNameSchedule,
        focusedBlock?.program?.providerSourceIdentity, focusedBlock?.program?.providerProgramId, column) {
        val channel = focusedChannel ?: return@LaunchedEffect
        val program = focusedBlock?.program ?: return@LaunchedEffect
        if (program.channelNameSchedule != null || column != GuideColumn.PROGRAM || channel.stalkerRef == null ||
            program.stopMs > System.currentTimeMillis() || (!program.providerProgramId.isNullOrBlank() &&
                program.providerSourceIdentity == channel.stalkerRef.sourceIdentity)
        ) return@LaunchedEffect
        delay(300)
        viewModel.ensureChannelSchedule(channel.key)
    }

    // Poster for the highlighted show in the info panel (what Nuvio's catalogs would show).
    // While browsing the group list, the info panel stays on what's playing in the preview;
    // it only follows the highlight when you're moving through the channels themselves.
    val browsingGroups = groupsOpen && !gridFocused
    val playingChannel = if (browsingGroups) viewModel.shownChannel(playback.channelKey) else null
    val playingRowKey = remember(playback.channelKey, ui, viewModel.activeProfileId.value) {
        viewModel.backupReturn(playback.channelKey, ui)?.takeIf { it.group == ui.selectedGroupId }?.row
    }
        ?: ui.rowKey(playback.channelKey ?: if (!settings.showPreview) user.lastChannelKey else null)
    val headerChannel = if (browsingGroups && playingChannel != null) playingChannel else focusedChannel
    val headerBlock = if (browsingGroups && playingChannel != null) {
        val headerPrograms = if (playingChannel.key == focusedChannel?.key) focusedPrograms
        else rememberGuidePrograms(playingChannel, (displayPrograms[playingChannel.key] ?: programs[playingChannel.key]).orEmpty(), now, settings.epgPastHours)
        blockAt(headerPrograms, now)
    } else focusedBlock
    val rowFocusedBlock by androidx.compose.runtime.rememberUpdatedState(focusedBlock)
    val headerProgramKey = headerChannel?.key to headerBlock?.program?.startMs
    val headerPoster by androidx.compose.runtime.produceState<String?>(initialValue = null, headerProgramKey, headerBlock?.program?.channelNameSchedule, viewModel.matchFixes.collectAsState().value) {
        value = null
        if (!settings.showProgramDetails || headerBlock?.program?.channelNameSchedule != null) return@produceState
        // 24/7 channels with no real listings (no guide, or one long block named after the
        // channel): the show's poster, by the channel's name.
        val ch = headerChannel
        if (ch != null && com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(ch, headerBlock?.program)) {
            delay(if (legacyGuide) 800L else 250L)
            value = viewModel.channelPoster(ch, headerBlock?.program)
            return@produceState
        }
        val p = headerBlock?.program ?: return@produceState
        // Your poster service's poster; the guide's own image for the show only if it has none.
        // (The channel logo shows meanwhile, so one picture doesn't flash into another.)
        if (LiveTvRepository.isPlaceholderTitle(p.title)) return@produceState // channel logo
        delay(if (legacyGuide) 800L else 250L) // don't look up every show while scrolling quickly (slower on Android 8.0)
        value = viewModel.posterFor(p.title, p, headerChannel) ?: p.icon?.takeIf { it.isNotBlank() }
    }

    fun ensureRowVisible(target: Int) {
        scope.launch {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) return@launch
            // The first row wholly on screen: at the bottom of a list that's a little taller than
            // the screen, the top row is partly hidden behind the timeline. Going back up to it
            // (or wrapping round from the bottom) used to leave it there, cut off.
            val first = visible.firstOrNull { it.offset >= info.viewportStartOffset }?.index ?: visible.first().index
            val fullyVisible = visible.count { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
            val last = first + (fullyVisible - 1).coerceAtLeast(0)
            when {
                target < first -> listState.scrollToItem(target)
                target > last -> listState.scrollToItem((target - fullyVisible + 1).coerceAtLeast(0))
            }
        }
    }
    LaunchedEffect(savedOrder, ui.channels) {
        val order = savedOrder ?: return@LaunchedEffect
        if (ui.channels.map { it.key } != order.map { it.key }) {
            delay(3_000) // the reload normally arrives well before this
        }
        val moved = savedMovedKey
        savedOrder = null
        savedMovedKey = null
        val movedKey = ui.rowKey(moved)
        val idx = ui.channels.indexOfFirst { it.key == movedKey }
        if (idx >= 0) {
            row = idx
            ensureRowVisible(idx)
        }
    }

    fun playChannel(ch: LiveChannel, station: LiveChannel? = null) {
        val selectedRow = station?.key ?: ch.key
        val alreadyPreviewing = playback.channelKey != null && playingRowKey == selectedRow && playback.catchupTitle == null
        val startFullscreen = !settings.showPreview || settings.openFullscreenOnSelect || alreadyPreviewing
        if (station != null) {
            if (playback.channelKey != ch.key || playback.catchupTitle != null) viewModel.previewBackup(ch, station, startFullscreen)
        } else if (!alreadyPreviewing || playback.channelKey == ch.key) {
            viewModel.previewGuideChannel(ch, startFullscreen = startFullscreen)
        }
        if (startFullscreen) goFullscreen()
    }

    fun activate() {
        if (!ui.hasSources) { onOpenSettings(); return }
        val ch = focusedChannel ?: return
        if (column == GuideColumn.CHANNEL) { playChannel(ch); return }
        val block = focusedBlock ?: return
        when {
            now >= block.startMs && now < block.stopMs -> playChannel(ch)
            block.stopMs <= now && block.program != null &&
                CatchupUrlBuilder.isAvailable(ch, block.program, now) -> {
                if (viewModel.playCatchup(ch, block.program)) goFullscreen()
            }
            // A time with nothing listed (or only "No information"): replayed by the clock,
            // named after the channel. Portals replay listed shows only.
            block.stopMs <= now && block.program == null && ch.stalkerRef == null &&
                CatchupUrlBuilder.isAvailable(ch.catchup, block.startMs, now) -> {
                if (viewModel.playCatchup(ch, EpgProgram(startMs = block.startMs, stopMs = block.stopMs, title = ch.name))) goFullscreen()
            }
            else -> { infoFromMenu = false; infoTarget = MenuTarget(ch, block) }
        }
    }

    fun moveRow(delta: Int) {
        if (channels.isEmpty()) return
        row = when {
            // One step past the end wraps around; paging stops at the ends.
            delta == 1 && row == channels.lastIndex -> 0
            delta == -1 && row == 0 -> channels.lastIndex
            else -> (row + delta).coerceIn(0, channels.lastIndex)
        }
        ensureRowVisible(row)
    }

    // The cursor is always on a program. "CHANNEL" now just means "resting on what's on now"
    // (the guide keeps following the clock); "PROGRAM" means browsing ahead or back in time.
    fun moveRight() {
        if (focusedChannel == null) return
        if (column == GuideColumn.CHANNEL) {
            column = GuideColumn.PROGRAM
            cursorMs = now
        }
        val block = blockAt(focusedPrograms, cursorMs)
        val limit = now + settings.epgFutureDays * 24L * 60 * 60 * 1000
        if (block.stopMs >= limit) return
        cursorMs = block.stopMs
        while (cursorMs >= windowStart + guideWindowMs(settings) - SLOT_MS / 2) windowStart += SLOT_MS
    }

    fun resetToNow() {
        column = GuideColumn.CHANNEL
        windowStart = floorSlot(now)
        cursorMs = now
    }

    /** True when the cursor is on what's on now. */
    fun isAtNow(): Boolean {
        if (focusedChannel == null) return true
        if (column == GuideColumn.CHANNEL) return true
        val b = blockAt(focusedPrograms, cursorMs)
        return now >= b.startMs && now < b.stopMs
    }

    /**
     * Left. A tap on what's on now opens the groups (catch-up or not). Holding Left on a
     * catch-up channel goes back into earlier shows; once you're there, each Left steps back.
     */
    fun moveLeft(held: Boolean = false) {
        val ch = focusedChannel ?: run {
            // An empty group (Favorites with nothing in it, a search with no results): the
            // screen says "Press left to pick another group", so Left has to open the groups.
            if (!held) { if (settings.browseByChannelName) nameFocus = true else focusGroups() }
            return
        }
        val from = if (column == GuideColumn.CHANNEL) now else cursorMs
        val block = blockAt(focusedPrograms, from)
        val atNow = now >= block.startMs && now < block.stopMs
        val earliest = if (ch.catchup != null) {
            floorSlot(now - (ch.catchup.days.coerceAtMost(14) * 24L * 60 * 60 * 1000).coerceAtMost(settings.epgPastHours * 60L * 60 * 1000))
        } else floorSlot(now)
        if (atNow && !held) {
            resetToNow()
            if (settings.browseByChannelName) nameFocus = true else focusGroups()
            return
        }
        // At the oldest show (or no catch-up on this channel): a tap opens the groups; holding
        // just stays put.
        if (block.startMs <= earliest || (ch.catchup == null && block.startMs <= now)) {
            if (!held) {
                resetToNow()
                if (settings.browseByChannelName) nameFocus = true else focusGroups()
            }
            return
        }
        column = GuideColumn.PROGRAM
        cursorMs = block.startMs - 1
        while (cursorMs < windowStart) windowStart -= SLOT_MS
        // Stepping back onto what's on now: rest there, so the next Left opens the groups.
        val landed = blockAt(focusedPrograms, cursorMs)
        if (now >= landed.startMs && now < landed.stopMs && ch.catchup == null) resetToNow()
    }

    CompositionLocalProvider(LocalGuideDarkness provides settings.guideInfoBackground) {
    val remoteContext = androidx.compose.ui.platform.LocalContext.current
    val hostActivity = remoteContext as? com.nuvio.tv.MainActivity
    // Where the preview window is (the video view sits there when not full screen).
    var rootBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var previewBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var headerGlassBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // Only a Back press that *started* in the guide counts as "hold Back" here.
    var backPressStartedHere by remember { mutableStateOf(false) }
    // Guide left alone for 2 minutes while a channel plays in the preview, with the guide itself
    // on screen (not a menu, a dialog or the side menu): back to full screen.
    var lastKeyAt by remember { mutableStateOf(System.currentTimeMillis()) }
    var guideHasFocus by remember { mutableStateOf(false) }
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val idleMinutes = GUIDE_IDLE_FULL_SCREEN_MINUTES
    // Coming back from full screen or closing a dialog starts the wait again.
    if (windowFocused && guideHasFocus && gridFocused && !fullscreen && !groupsOpen && !guideGearOpen &&
        !visibilityMode && !favoritesMode && !copyPickMode && !reorderActive && !epgUnassignedOnly) {
        focusedChannel?.let { stationChecks(viewModel, it.key, ui.alternatives(it.key)) }
    }
    LaunchedEffect(windowFocused, fullscreen) { lastKeyAt = System.currentTimeMillis() }
    // The ⚙ panel open counts as in use, and never stays up over full screen.
    LaunchedEffect(fullscreen) {
        if (fullscreen) {
            guideGearOpen = false
            guideFiltersOpen = false
        }
    }
    LaunchedEffect(idleMinutes, lastKeyAt, fullscreen, guideHasFocus, windowFocused, playback.channelKey, guideGearOpen, stationPicker) {
        if (idleMinutes <= 0 || fullscreen || guideGearOpen || stationPicker != null || !guideHasFocus || !windowFocused || playback.channelKey == null) return@LaunchedEffect
        val wait = idleMinutes * 60_000L - (System.currentTimeMillis() - lastKeyAt)
        delay(wait.coerceAtLeast(5_000L))
        if (viewModel.playbackState.value.channelKey == null || viewModel.playbackState.value.error != null) return@LaunchedEffect
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Guide left alone for $idleMinutes min: full screen")
        // Same as going full screen yourself: remember where you were, and use the playing
        // channel's group so Up / Down work from it.
        savedSpot = ui.selectedGroupId to focusedChannel?.key
        viewModel.channelByKey(viewModel.playbackState.value.channelKey)?.let { playing ->
            viewModel.groupToShow(playing)?.let { viewModel.selectGroup(it) }
        }
        goFullscreen()
    }
    fun returnToPlaying() {
        savedSpot = ui.selectedGroupId to focusedChannel?.key
        scope.launch {
            viewModel.channelByKey(playback.channelKey)?.let { playing ->
                viewModel.groupToShow(playing)?.let { viewModel.selectGroup(it) }
            }
            goFullscreen()
        }
    }
    RemoteActionHost(
        screen = RemoteScreen.TV_GUIDE,
        enabled = !fullscreen && !fullscreenComing && gridFocused && !groupsOpen &&
            !visibilityMode && !reorderActive && !groupReorderMode && !favoritesMode && !copyPickMode &&
            !copyTargetPicker && copyPickerFor == null && pinGroup == null && menuTarget == null &&
            !guideGearOpen && manualRecordingFor == null && infoTarget == null && stationPicker == null && !searchOpen &&
            textPrompt == null && groupMenu == null && playlistMenu == null && !epgListsOpen
    ) { action ->
        lastKeyAt = System.currentTimeMillis()
        fun unavailable() = com.nuvio.tv.livetv.record.LiveTvNotice.show(
            remoteContext.getString(com.nuvio.tv.R.string.remote_action_unavailable))
        when (action) {
            RemoteAction.ACTIVATE -> { activate(); true }
            RemoteAction.CHANNEL_MENU -> {
                val channel = focusedChannel
                if (channel == null) unavailable()
                else { menuOnInfo = false; menuTarget = MenuTarget(channel, focusedBlock) }
                true
            }
            RemoteAction.RETURN_FULLSCREEN -> {
                if (playback.channelKey != null) returnToPlaying() else unavailable()
                true
            }
            RemoteAction.SEARCH -> {
                LiveTvSearchBridge.origin.value = LiveTvSearchBridge.GUIDE
                onOpenNuvioSearch()
                true
            }
            RemoteAction.PAGE_UP -> { moveRow(-8); true }
            RemoteAction.PAGE_DOWN -> { moveRow(8); true }
            RemoteAction.LAST_CHANNEL -> {
                val channel = viewModel.previousChannel()
                if (channel == null) com.nuvio.tv.livetv.record.LiveTvNotice.show(
                    remoteContext.getString(com.nuvio.tv.R.string.remote_no_previous_channel))
                else playChannel(channel)
                true
            }
            RemoteAction.TOGGLE_FAVORITE -> {
                val channel = focusedChannel?.takeIf { it.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID }
                if (channel == null) unavailable()
                else {
                    val was = channel.key in viewModel.userState.value.favorites
                    viewModel.toggleFavorite(channel)
                    com.nuvio.tv.livetv.record.LiveTvNotice.show(remoteContext.getString(
                        if (was) com.nuvio.tv.R.string.remote_favorite_removed else com.nuvio.tv.R.string.remote_favorite_added, channel.name))
                }
                true
            }
            RemoteAction.STOP_PLAYBACK -> {
                if (playback.channelKey != null) stopPlaying() else unavailable()
                true
            }
            RemoteAction.NONE -> true
            else -> false
        }
    }
    FrameMeter("Guide")
    androidx.compose.runtime.CompositionLocalProvider(
        LocalShowDetails provides { key, p -> viewModel.details(key, p) },
        LocalGuideDetailsVersion provides GuideDetailsVersion(guideGeneration, settings.epgOffsetMinutes),
        LocalChannelAbout provides { ch, title -> viewModel.channelAbout(ch, title) },
        LocalRepeatLiveTextMarquee provides false
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .guideBackdrop(settings.guideBackdrop)
            .onGloballyPositioned { rootBounds = it.boundsInRoot() }
            .onFocusChanged {
                if (it.hasFocus && !guideHasFocus) lastKeyAt = System.currentTimeMillis()
                guideHasFocus = it.hasFocus
            }
            .onPreviewKeyEvent { e ->
                lastKeyAt = System.currentTimeMillis()
                // Full screen handles its own keys.
                if (fullscreen) return@onPreviewKeyEvent false
                val playingNow = playback.channelKey != null
                // Play/Pause on the remote: straight to full screen on what's playing. Works on
                // every remote, including ones that can't report a held Back button.
                if (e.type == KeyEventType.KeyDown && playingNow && e.nativeKeyEvent.repeatCount == 0 &&
                    (e.key == Key.MediaPlayPause || e.key == Key.MediaPlay)
                ) {
                    returnToPlaying()
                    return@onPreviewKeyEvent true
                }
                // Stop on the remote: stops the preview.
                if (e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_STOP) {
                    if (e.type == KeyEventType.KeyDown && playingNow && e.nativeKeyEvent.repeatCount == 0) stopPlaying()
                    return@onPreviewKeyEvent playingNow
                }
                // Hold Back: straight back to full screen on what's playing.
                if (e.key != Key.Back) return@onPreviewKeyEvent false
                val native = e.nativeKeyEvent
                when {
                    e.type == KeyEventType.KeyDown && native.repeatCount == 0 && !native.isLongPress -> {
                        backPressStartedHere = true
                        false
                    }
                    // Remotes that repeat a held button: act while it's still held.
                    e.type == KeyEventType.KeyDown -> {
                        if (!backPressStartedHere || !playingNow) return@onPreviewKeyEvent false
                        backPressStartedHere = false
                        // Nuvio then swallows the rest of this Back press (so letting go doesn't
                        // also count as a normal Back and leave full screen again).
                        hostActivity?.longPressBackHeld?.value = true
                        returnToPlaying()
                        true
                    }
                    // Remotes that don't repeat (many Fire TV and Google TV remotes): a press
                    // held for half a second or more counts as "hold", judged on release.
                    e.type == KeyEventType.KeyUp -> {
                        val started = backPressStartedHere
                        backPressStartedHere = false
                        if (started && playingNow && native.eventTime - native.downTime >= 500) {
                            returnToPlaying()
                            true
                        } else false
                    }
                    else -> false
                }
            }
    ) {
        // A soft glow in the theme color behind the info panel and preview (fades into the guide).
        if (!ModernLook.on && (settings.showProgramDetails || settings.showPreview)) {
            // Stops before the channel rows, so the guide itself keeps the theme's own colors.
            ThemeGlow(settings.guideBackdrop, Modifier.fillMaxWidth().height(if (settings.smallHeader) 150.dp else 220.dp))
        }
        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (menuStyle == LiveMenuStyle.MODERN_BLUR) Modifier.hazeSource(state = panelHaze)
                    else Modifier
                )
        ) {
            // ---------------------------------------------------------------- header
            GuideHeader(
                channel = headerChannel,
                channelName = headerChannel?.let(::guideChannelName).orEmpty(),
                englishEvent = headerChannel?.key in presentation.eventLabels ||
                    headerChannel?.key?.let { com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(it) } in presentation.eventLabels,
                block = headerBlock,
                poster = headerPoster,
                onSurfaceAttached = { viewModel.playback.onSurfaceAttached() },
                onPreviewBounds = { previewBounds = it },
                onGlassBounds = { headerGlassBounds = it },
                gearFocus = guideGearFocus,
                onGear = { guideGearOpen = true },
                // Down from the ● / ⚙ in the info bar: to Search when the group list is showing,
                // otherwise to the top channel.
                onGearDown = {
                    val toSearch = groupsOpen && ui.groups.any { it.id == ChannelGroup.SEARCH } &&
                        groupSearchFocus.tryRequestFocus()
                    if (!toSearch) runCatching { gridFocus.requestFocus() }
                },
                onRecordings = onOpenRecordings,
                onMultiview = {
                    val playback = viewModel.playback.state.value
                    openMultiview(playback.channelKey.takeIf {
                        playback.catchupTitle == null && viewModel.playback.recordingPlayback.value == null
                    })
                },
                playlistName = if (settings.showPlaylistInInfo) headerChannel?.sourceId?.let { playlistNames[it] } else null,
                settings = settings,
                now = now,
                showPreview = settings.showPreview,
                player = viewModel.playback.player,
                playingKey = playback.channelKey,
                playbackBuffering = playback.isBuffering,
                playbackError = playback.error,
                catchupTitle = playback.catchupTitle,
                status = status.message.takeIf { settings.showImportProgress && status.loading && !status.silent }
            )

            // ---------------------------------------------------------------- groups + guide
            ColumnPart { // Its own part of the guide screen (see [BoxPart]).
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = 56.dp)
            ) {
                // As wide as the longest group name needs, up to the full width (190dp) and never
                // below a small minimum. Based on every group, so it doesn't move while browsing.
                val groupsFullWidth = 190.dp * guideScale(settings).coerceAtLeast(1f)
                val groupsTextMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
                val groupsDensity = androidx.compose.ui.platform.LocalDensity.current
                val groupsFontSize = (14f * guideScale(settings)).sp
                val searchLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nav_search)
                val groupsFitWidth = remember(ui.groups, groupsFullWidth, groupsFontSize, groupsTextMeasurer, groupsDensity, searchLabel) {
                    // Left gap 12 + right gap 10 + the list's own right gap 8, room for a count or
                    // icon (about 40), and a little slack.
                    val extra = 12.dp + 10.dp + 8.dp + 40.dp + 8.dp
                    val maxTextWidth = with(groupsDensity) { (groupsFullWidth - extra).toPx() }
                    val style = androidx.compose.ui.text.TextStyle(
                        fontSize = groupsFontSize,
                        fontWeight = FontWeight.SemiBold
                    )
                    fun widthOf(title: String) =
                        groupsTextMeasurer.measure(title, style, maxLines = 1).size.width

                    var longest = widthOf(searchLabel)
                    for (group in ui.groups) {
                        if (longest >= maxTextWidth) break
                        longest = maxOf(longest, widthOf(group.title))
                    }
                    with(groupsDensity) { longest.toDp() } + extra
                }.coerceIn(minOf(130.dp, groupsFullWidth), groupsFullWidth)
                val groupsWidth by androidx.compose.animation.core.animateDpAsState(
                    targetValue = if (groupsOpen) groupsFitWidth else 0.dp,
                    animationSpec = if (legacyGuide) androidx.compose.animation.core.tween(0) else com.nuvio.tv.livetv.modern.modernMove(220),
                    label = "groupsWidth"
                )
                if (groupsWidth > 1.dp) androidx.compose.runtime.CompositionLocalProvider(LocalGuideScale provides guideScale(settings)) { GroupColumn(
                    width = groupsWidth,
                    // A channel row's height minus its 2dp above and below.
                    tileHeight = guideRowHeight(settings) - 4.dp,
                    groups = when {
                        groupVisibilityList != null -> groupVisibilityList!!
                        groupReorderMode -> ui.groups.filter { it.special } + groupWorking.map { g ->
                            if (g.id in groupTicked) g.copy(title = "✓  " + g.title) else g
                        }
                        else -> ui.groups
                    },
                    hiddenPending = if (groupVisibilityList != null) groupHiddenPending else null,
                    onToggleGroupVisible = { id ->
                        groupHiddenPending = if (id in groupHiddenPending) groupHiddenPending - id else groupHiddenPending + id
                    },
                    onHideAllGroups = { bulkVisibility = BulkVisibility.HIDE_GROUPS },
                    onShowAllGroups = { bulkVisibility = BulkVisibility.SHOW_GROUPS },
                    onVisibilityFocus = { groupVisibilityFocus = it },
                    jumpTo = groupJump,
                    onJumped = { groupJump = null },
                    onVisibilityDone = ::finishGroupVisibility,
                    savingVisibility = savingGroupVisibility,
                    playlistNames = playlistNames,
                    showPlaylistHeadings = settings.groupPlaylistHeadings,
                    collapsed = collapsedPlaylists,
                    onToggleCollapse = { viewModel.togglePlaylistCollapsed(it) },
                    menuPlaylists = playlistNames.keys,
                    onPlaylistMenu = { playlistMenu = it },
                    reorderingId = groupReorderId,
                    reorderMode = groupReorderMode,
                    reorderFocusId = groupReorderFocus,
                    onReorderOk = { id ->
                        // OK: pick the group up to move it, or put it down.
                        if (groupReorderId != null) { groupReorderFocus = groupReorderId; groupReorderId = null }
                        else { groupTicked = emptySet(); groupReorderId = id }
                    },
                    onReorderTick = { id ->
                        // Hold OK: tick it (or untick), to move several at once.
                        groupReorderId?.let { groupReorderFocus = it }
                        groupReorderId = null
                        groupTicked = if (id in groupTicked) groupTicked - id else groupTicked + id
                        groupReorderFocus = id
                    },
                    onReorderEnds = { toTop, focusedId ->
                        // Left: straight to the top. Right: straight to the bottom. The ticked
                        // groups (in their order), else the one in hand, else the highlighted one.
                        val ids = groupTicked.ifEmpty { setOfNotNull(groupReorderId ?: focusedId) }
                        val moving = groupWorking.filter { it.id in ids }
                        if (moving.isNotEmpty()) {
                            val rest = groupWorking.filter { it.id !in ids }
                            groupWorking = if (toTop) moving + rest else rest + moving
                            val lead = moving.first().id
                            if (groupReorderId == null) groupReorderFocus = lead
                            groupTicked = emptySet()
                            scope.launch {
                                val index = ui.groups.count { it.special && it.id != ChannelGroup.SEARCH } + groupWorking.indexOfFirst { it.id == lead }
                                runCatching { groupsListState.scrollToItem((index - 3).coerceAtLeast(0)) }
                                androidx.compose.runtime.withFrameNanos { }
                                runCatching { groupsFocus.requestFocus() }
                            }
                        }
                    },
                    onReorderMove = { delta ->
                        val from = groupWorking.indexOfFirst { it.id == groupReorderId }
                        val to = from + delta
                        if (from >= 0 && to in groupWorking.indices) {
                            groupWorking = groupWorking.toMutableList().apply { add(to, removeAt(from)) }
                            scope.launch {
                                val index = ui.groups.count { it.special && it.id != ChannelGroup.SEARCH } + to
                                runCatching { groupsListState.scrollToItem((index - 3).coerceAtLeast(0)) }
                            }
                        }
                    },
                    onReorderDone = {
                        viewModel.saveGroupOrder(groupWorking.map { it.id })
                        groupReorderId = null
                        groupReorderMode = false
                        groupTicked = emptySet()
                        groupReorderFocus = null
                    },
                    selectedId = ui.selectedGroupId,
                    showCounts = settings.showGroupCounts,
                    listState = groupsListState,
                    focusRequester = groupsFocus,
                    onFocusGroup = { g -> pendingGroupId = g.id },
                    onSelect = { g ->
                        if (g.locked) {
                            // Parental controls: ask for the PIN first.
                            pinGroup = g
                            pinWrong = false
                        } else if (g.id == ChannelGroup.SEARCH) {
                            // Filters the guide to the channels that match (like the phone app).
                            searchOpen = true
                        } else {
                            if (g.id != ui.selectedGroupId) {
                                viewModel.selectGroup(g.id)
                                row = 0
                            }
                            resetToNow()
                            groupsOpen = false
                            nameFocus = settings.browseByChannelName
                            scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                        }
                    },
                    onGroupMenu = { g -> if (!g.special || g.id == ChannelGroup.RECENT) groupMenu = g },
                    searchFocusRequester = groupSearchFocus,
                    onRight = {
                        column = GuideColumn.CHANNEL
                        groupsOpen = false
                        nameFocus = settings.browseByChannelName
                        runCatching { gridFocus.requestFocus() }
                    }
                ) }
                RowPart { // Its own part of the guide screen (see [BoxPart]).
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    // ---------------------------------------------------------------- time ruler
                    val dayLabels = rememberGuideDayLabels()
                    val gridWidth = with(androidx.compose.ui.platform.LocalDensity.current) { gridWidthPx.toDp() }
                    val channelColWidth = channelColumnWidth(settings, gridWidth)
                    val programAreaWidth: Dp? = if (gridWidthPx <= 0) null else gridWidth - channelColWidth
                    // Tight rows so at least 8 channels fit even with the info panel and preview on.
                    val rowHeight = guideRowHeight(settings)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp * guideScale(settings).coerceAtLeast(1f))
                            .padding(end = 24.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Date and time above the channels (like TiviMate), or the Unassigned filter.
                        Row(Modifier.width(channelColWidth).padding(start = 8.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            LiveText(
                                if (epgUnassignedOnly) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_unassigned_channels) else dayLabels.label(windowStart, now),
                                color = NuvioTheme.colors.TextPrimary,
                                size = (13f * guideScale(settings)).sp,
                                weight = FontWeight.Bold,
                                maxLines = 1
                            )
                            // Channel filters on: a small reminder, so filtered-out channels don't look missing.
                            if (!epgUnassignedOnly && channelFilters.active) {
                                Spacer(Modifier.width(6.dp))
                                GuideFilteredTag(channelFilters, filterCoverage, guideScale(settings), Modifier.weight(1f, fill = false))
                            }
                        }
                        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            val w = maxWidth
                            // The next day starts in view: a tag at midnight ("Tomorrow · Fri").
                            val midnight = nextMidnight(windowStart)
                            val showMidnight = midnight < windowStart + guideWindowMs(settings)
                            for (i in 0 until (guideWindowMs(settings) / SLOT_MS).toInt()) {
                                val t = windowStart + i * SLOT_MS
                                if (showMidnight && t == midnight) continue
                                LiveText(
                                    text = dayLabels.dayClock(t, now, settings.use24HourClock),
                                    modifier = Modifier
                                        .offset(x = w * (i * SLOT_MS / guideWindowMs(settings).toFloat()))
                                        .align(Alignment.CenterStart)
                                        .padding(start = 6.dp),
                                    color = NuvioTheme.colors.TextSecondary,
                                    size = (13f * guideScale(settings)).sp
                                )
                            }
                            // The current time at the right end (past the last time label).
                            LiveText(
                                formatClock(now, settings.use24HourClock),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(guideSurface())
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                                color = NuvioTheme.colors.TextPrimary,
                                size = (14f * guideScale(settings)).sp,
                                weight = FontWeight.Bold
                            )
                            if (showMidnight) {
                                LiveTag(
                                    dayLabels.midnightBadge(midnight, now),
                                    NuvioTheme.colors.FocusBackground,
                                    NuvioTheme.colors.FocusRing,
                                    Modifier
                                        .offset(x = w * ((midnight - windowStart) / guideWindowMs(settings).toFloat()) + 4.dp)
                                        .align(Alignment.CenterStart)
                                )
                            }
                        }
                    }

                    // ---------------------------------------------------------------- grid
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(end = 24.dp, bottom = 12.dp)
                            .focusRequester(gridFocus)
                            .focusRequester(contentFocus)
                            .onFocusChanged {
                                gridFocused = it.hasFocus || it.isFocused
                                // Back on the channels: the group list slides away.
                                if (gridFocused) groupsOpen = false
                            }
                            .onPreviewKeyEvent { event ->
                                val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                                if (reorderActive) {
                                    // A channel picked up: Up/Down moves it, OK puts it down (still
                                    // reordering, so another can be picked). Nothing picked: Up/Down
                                    // moves the highlight, OK picks that channel up. Back saves it all.
                                    fun scrollTo(target: Int) {
                                        // After the list has been redrawn in its new order: the list
                                        // keeps its place by channel, so scrolling straight away was
                                        // undone and a channel moved past the top went off screen.
                                        scope.launch {
                                            androidx.compose.runtime.withFrameNanos { }
                                            androidx.compose.runtime.withFrameNanos { }
                                            ensureRowVisible(target)
                                        }
                                    }
                                    if (event.type == KeyEventType.KeyDown) {
                                        val picked = reorderKey
                                        val from = if (picked != null) reorderList.indexOfFirst { it.key == picked } else row
                                        fun moveTo(to: Int) {
                                            if (from < 0 || to !in reorderList.indices || to == from) return
                                            if (picked != null) reorderList = reorderList.toMutableList().apply { add(to, removeAt(from)) }
                                            row = to
                                            if (picked != null) scrollTo(to) else ensureRowVisible(to)
                                        }
                                        when {
                                            event.key == Key.DirectionUp -> moveTo(from - 1)
                                            event.key == Key.DirectionDown -> moveTo(from + 1)
                                            event.key == Key.PageUp || event.key == Key.ChannelUp -> moveTo((from - 8).coerceAtLeast(0))
                                            event.key == Key.PageDown || event.key == Key.ChannelDown -> moveTo((from + 8).coerceAtMost(reorderList.lastIndex))
                                            event.key == Key.Back && event.nativeKeyEvent.repeatCount == 0 -> {
                                                viewModel.saveOrder(reorderGroupId, reorderList.map { it.key })
                                                savedOrder = ui.stations?.rows(reorderList)?.channels ?: reorderList
                                                savedMovedKey = reorderKey ?: reorderList.getOrNull(row)?.key
                                                reorderKey = null
                                                reorderActive = false
                                            }
                                        }
                                    } else if (isOk && event.type == KeyEventType.KeyUp) {
                                        reorderKey = if (reorderKey != null) null else reorderList.getOrNull(row)?.key
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (visibilityMode) {
                                    // OK: show/hide · Left: hide all · Right: show all · Back: save and return
                                    val down = event.type == KeyEventType.KeyDown
                                    when {
                                        isOk && event.type == KeyEventType.KeyUp -> {
                                            channels.getOrNull(row)?.let { ch ->
                                                pendingHidden = if (ch.key in pendingHidden) pendingHidden - ch.key else pendingHidden + ch.key
                                            }
                                        }
                                        !down -> Unit
                                        event.key == Key.DirectionUp -> moveRow(-1)
                                        event.key == Key.DirectionDown -> moveRow(1)
                                        event.key == Key.PageUp || event.key == Key.ChannelUp -> moveRow(-8)
                                        event.key == Key.PageDown || event.key == Key.ChannelDown -> moveRow(8)
                                        event.key == Key.DirectionLeft -> bulkVisibility = BulkVisibility.HIDE_CHANNELS
                                        event.key == Key.DirectionRight -> bulkVisibility = BulkVisibility.SHOW_CHANNELS
                                        event.key == Key.Back -> finishChannelVisibility()
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (copyPickMode) {
                                    // OK: pick or unpick · Left: none · Right: all · Back: choose the group
                                    val down = event.type == KeyEventType.KeyDown
                                    when {
                                        isOk && event.type == KeyEventType.KeyUp -> {
                                            channels.getOrNull(row)?.let { ch ->
                                                copyPicked = if (ch.key in copyPicked) copyPicked - ch.key else copyPicked + ch.key
                                            }
                                        }
                                        !down -> Unit
                                        event.key == Key.DirectionUp -> moveRow(-1)
                                        event.key == Key.DirectionDown -> moveRow(1)
                                        event.key == Key.PageUp || event.key == Key.ChannelUp -> moveRow(-8)
                                        event.key == Key.PageDown || event.key == Key.ChannelDown -> moveRow(8)
                                        event.key == Key.DirectionLeft -> copyPicked = emptySet()
                                        event.key == Key.DirectionRight -> copyPicked = channels.map { it.key }.toSet()
                                        event.key == Key.Back -> {
                                            if (copyPicked.isEmpty()) copyPickMode = false else copyTargetPicker = true
                                        }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (favoritesMode) {
                                    // OK: add or remove · Left: none · Right: all · Back: save and return
                                    val down = event.type == KeyEventType.KeyDown
                                    when {
                                        isOk && event.type == KeyEventType.KeyUp -> {
                                            channels.getOrNull(row)?.let { ch ->
                                                pendingFavorites = if (ch.key in pendingFavorites) pendingFavorites - ch.key else pendingFavorites + ch.key
                                            }
                                        }
                                        !down -> Unit
                                        event.key == Key.DirectionUp -> moveRow(-1)
                                        event.key == Key.DirectionDown -> moveRow(1)
                                        event.key == Key.PageUp || event.key == Key.ChannelUp -> moveRow(-8)
                                        event.key == Key.PageDown || event.key == Key.ChannelDown -> moveRow(8)
                                        event.key == Key.DirectionLeft -> pendingFavorites = pendingFavorites - favoritesChannels.map { it.key }.toSet()
                                        event.key == Key.DirectionRight -> pendingFavorites = pendingFavorites + favoritesChannels.map { it.key }
                                        event.key == Key.Back -> {
                                            val all = favoritesChannels
                                            val before = all.count { it.key in user.favorites }
                                            val after = all.count { it.key in pendingFavorites }
                                            viewModel.saveFavorites(all, pendingFavorites)
                                            favoritesMode = false
                                            com.nuvio.tv.livetv.record.LiveTvNotice.show(
                                                when {
                                                    after == before -> noticeContext.getString(
                                                        if (after == 1) com.nuvio.tv.R.string.iptv_guide_favorites_in_group_one
                                                        else com.nuvio.tv.R.string.iptv_guide_favorites_in_group_other, after)
                                                    after > before -> noticeContext.getString(com.nuvio.tv.R.string.iptv_guide_added_to_favorites, after - before)
                                                    else -> noticeContext.getString(com.nuvio.tv.R.string.iptv_guide_removed_from_favorites, before - after)
                                                }
                                            )
                                        }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                // Change Logo open: Right goes into the panel for the highlighted channel.
                                if (logoPickerFor != null && event.key == Key.DirectionRight) {
                                    if (event.type == KeyEventType.KeyDown) {
                                        focusedChannel?.let { logoPickerFor = it }
                                        logoPanelFocusTick++
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                // Assign EPG open: Right goes into the panel for the highlighted channel.
                                if (epgPickerFor != null && event.key == Key.DirectionRight) {
                                    if (event.type == KeyEventType.KeyDown) {
                                        focusedChannel?.let { epgPickerFor = it }
                                        epgPanelFocusTick++
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                // Remember Up/Down presses: some remotes (clickable rings, e.g. on some
                                // JVC Google TVs) also send OK with them, which would play the
                                // highlighted channel while just scrolling.
                                if (event.type == KeyEventType.KeyDown &&
                                    (event.key == Key.DirectionUp || event.key == Key.DirectionDown)
                                ) lastVerticalAt = event.nativeKeyEvent.eventTime
                                if (isOk && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                    okDuringScroll = event.nativeKeyEvent.eventTime - lastVerticalAt < OK_WITH_ARROW_MS
                                }
                                if (isOk && okDuringScroll) {
                                    // Part of an Up/Down press: ignore this OK entirely.
                                    if (event.type == KeyEventType.KeyUp) okDuringScroll = false
                                    return@onPreviewKeyEvent true
                                }
                                if (isOk) {
                                    fun openMenu() {
                                        longPressFired = true
                                        focusedChannel?.let { menuOnInfo = false; menuTarget = MenuTarget(it, focusedBlock) }
                                    }
                                    if (event.type == KeyEventType.KeyDown) {
                                        if (event.nativeKeyEvent.repeatCount == 0) {
                                            // A new press: forget a long press whose release went to a dialog.
                                            longPressFired = false
                                            // Long press by time held, not only by repeats: some remotes
                                            // (HDMI-CEC TV remotes, e.g. Samsung on a Shield) never repeat.
                                            okHoldJob?.cancel()
                                            okHoldJob = scope.launch {
                                                delay(LONG_PRESS_MS)
                                                if (!longPressFired) openMenu()
                                            }
                                        } else if (!longPressFired) {
                                            okHoldJob?.cancel()
                                            openMenu()
                                        }
                                        return@onPreviewKeyEvent true
                                    }
                                    if (event.type == KeyEventType.KeyUp) {
                                        okHoldJob?.cancel()
                                        val heldMs = event.nativeKeyEvent.eventTime - event.nativeKeyEvent.downTime
                                        when {
                                            longPressFired -> longPressFired = false
                                            heldMs >= LONG_PRESS_MS -> { openMenu(); longPressFired = false }
                                            else -> activate()
                                        }
                                        return@onPreviewKeyEvent true
                                    }
                                }
                                // Left, TiviMate style: a tap on what's on now opens the groups; holding
                                // Left goes back into earlier shows (catch-up). The tap is acted on
                                // when the button is let go, so a hold never opens the groups first.
                                if (nameFocus && (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)) {
                                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                        if (event.key == Key.DirectionLeft) focusGroups()
                                        else { nameFocus = false; resetToNow() }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (event.key == Key.DirectionLeft) {
                                    val held = event.nativeKeyEvent.repeatCount >= 1 || event.nativeKeyEvent.isLongPress
                                    if (event.type == KeyEventType.KeyDown) {
                                        if (!held && isAtNow()) {
                                            leftTapPending = true
                                        } else if (held && event.nativeKeyEvent.eventTime - lastHeldLeftAt < HELD_STEP_MS) {
                                            // Holding Left: step back at a readable pace (about 6
                                            // shows a second), not every repeat the remote sends.
                                        } else {
                                            if (held) lastHeldLeftAt = event.nativeKeyEvent.eventTime
                                            leftTapPending = false
                                            moveLeft(held)
                                        }
                                    } else if (event.type == KeyEventType.KeyUp && leftTapPending) {
                                        leftTapPending = false
                                        moveLeft(held = false)
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (event.key == Key.DirectionUp && event.type == KeyEventType.KeyUp) heldTopSince = 0L
                                if (event.key == Key.DirectionUp && event.type == KeyEventType.KeyUp && upTopPending) {
                                    upTopPending = false
                                    upTopJob?.cancel()
                                    if (!upTopFired) moveRow(-1)
                                    return@onPreviewKeyEvent true
                                }
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                val code = event.nativeKeyEvent.keyCode
                                when {
                                    event.key == Key.DirectionUp -> {
                                        // Up from the first channel reaches the ⚙ in the top bar.
                                        if (upTopPending) {
                                            // Held at the top: wait for the long press (or the release).
                                        } else if (row == 0 && channels.size == 1 && !visibilityMode) {
                                            // Only one channel (a short Favorites or Recent list): there is
                                            // nowhere to wrap to, so Up goes straight to the ⚙.
                                            runCatching { guideGearFocus.requestFocus() }
                                        } else if (row == 0 && event.nativeKeyEvent.repeatCount == 0 && !visibilityMode && channels.size > 1) {
                                            upTopPending = true
                                            upTopFired = false
                                            upTopJob?.cancel()
                                            upTopJob = scope.launch {
                                                delay(LONG_PRESS_MS)
                                                upTopFired = true
                                                // The press is over for the list: its release goes to the ⚙, so
                                                // nothing here cleared this and the next Up was swallowed.
                                                upTopPending = false
                                                runCatching { guideGearFocus.requestFocus() }
                                            }
                                        } else if (row == 0 && event.nativeKeyEvent.repeatCount > 0 && !visibilityMode && channels.size > 1) {
                                            // Scrolled up to the top while holding: stay there (no wrap-around);
                                            // held on for another moment, on to the ⚙.
                                            val nowMs = android.os.SystemClock.uptimeMillis()
                                            if (heldTopSince == 0L) heldTopSince = nowMs
                                            else if (heldTopSince > 0L && nowMs - heldTopSince >= 600L) {
                                                heldTopSince = -1L
                                                runCatching { guideGearFocus.requestFocus() }
                                            }
                                        } else moveRow(-1)
                                        true
                                    }
                                    event.key == Key.DirectionDown -> { moveRow(1); true }
                                    event.key == Key.PageUp || event.key == Key.ChannelUp -> { moveRow(-8); true }
                                    event.key == Key.PageDown || event.key == Key.ChannelDown -> { moveRow(8); true }
                                    event.key == Key.DirectionRight -> { moveRight(); true }
                                    event.key == Key.MediaFastForward -> { repeat(4) { moveRight() }; true }
                                    event.key == Key.MediaRewind -> { repeat(4) { moveLeft(held = true) }; true }
                                    event.key == Key.Menu || event.key == Key.Info -> {
                                        focusedChannel?.let { menuOnInfo = false; menuTarget = MenuTarget(it, focusedBlock) }
                                        true
                                    }
                                            event.key == Key.Search -> { LiveTvSearchBridge.origin.value = LiveTvSearchBridge.GUIDE; onOpenNuvioSearch(); true }
                                    code in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> {
                                        if (numberBuffer.length < 5) numberBuffer += (code - android.view.KeyEvent.KEYCODE_0).toString()
                                        true
                                    }
                                    code == android.view.KeyEvent.KEYCODE_LAST_CHANNEL -> {
                                        viewModel.previousChannel()?.let { playChannel(it) }
                                        true
                                    }
                                    else -> false
                                }
                            }
                            .focusable()
                    ) {
                        when {
                            !ui.hasSources -> EmptyGuideMessage(
                                title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_playlists_title),
                                body = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_playlists_body),
                                action = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_playlists_action)
                            )
                            channels.isEmpty() && status.loading -> EmptyGuideMessage(
                                title = status.message ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_loading),
                                body = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_loading_body),
                                action = null
                            )
                            channels.isEmpty() && channelFilters.active -> EmptyGuideMessage(
                                title = guideFilterMessage(channelFilters, filterCoverage),
                                body = androidx.compose.ui.res.stringResource(
                                    if (channelFilters.language.isNotEmpty() &&
                                        channelFilters.language != com.nuvio.tv.livetv.model.GuideChannelLanguages.UNKNOWN &&
                                        !channelFilters.includeUnknown
                                    ) com.nuvio.tv.R.string.livetv_guide_filter_unknown_help
                                    else com.nuvio.tv.R.string.livetv_guide_filter_empty_help
                                ),
                                action = null
                            )
                            // Still looking for matching shows: no "no matches" message yet.
                            channels.isEmpty() && ui.selectedGroupId == ChannelGroup.SEARCH && ui.searchingShows -> {}
                            channels.isEmpty() && ui.selectedGroupId == ChannelGroup.SEARCH -> EmptyGuideMessage(
                                title = if (ui.searchQuery.isBlank()) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_search_channels)
                                    else androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_channels_match, ui.searchQuery),
                                body = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_search_empty_body),
                                action = null
                            )
                            channels.isEmpty() -> EmptyGuideMessage(
                                title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_channels_in_group),
                                body = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_pick_another_group),
                                action = null
                            )
                            else -> {
                                val numberDigits = remember(channels) { channels.maxOfOrNull { it.number.toString().length }?.coerceAtLeast(1) ?: 1 }
                                val programTextMeasurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 128)
                                // The channel list can only ever rest on a whole row, like the group list:
                                // the part of the screen that is left over after the last whole row
                                // is added as empty space at the end, so at the bottom of a group the
                                // list no longer stops part-way between rows (which put the channel
                                // rows out of line with the group tiles).
                                val gridDensity = androidx.compose.ui.platform.LocalDensity.current
                                val endPadding = with(gridDensity) {
                                    val pitch = rowHeight.toPx()
                                    val left = if (pitch > 0f && gridHeightPx > 0) gridHeightPx % pitch else 0f
                                    if (left < 1f || pitch - left < 1f) 0.dp else left.toDp()
                                }
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize().onSizeChanged {
                                        if (it.width != gridWidthPx) gridWidthPx = it.width
                                        if (it.height != gridHeightPx) gridHeightPx = it.height
                                    },
                                    contentPadding = PaddingValues(bottom = endPadding),
                                    userScrollEnabled = false
                                ) {
                                    itemsIndexed(channels, key = { _, c -> c.key }) { index, ch ->
                                        // Moving the cursor should invalidate the old and new rows only.
                                        val selectedRow by remember(index) {
                                            derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) { index == row }
                                        }
                                        androidx.compose.runtime.CompositionLocalProvider(LocalGuideScale provides guideScale(settings)) { GuideRow(
                                            channel = ch,
                                            channelName = guideChannelName(ch),
                                            englishEvent = ch.key in presentation.eventLabels ||
                                                com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key) in presentation.eventLabels,
                                            programs = rememberGuidePrograms(ch, (displayPrograms[ch.key] ?: programs[ch.key]).orEmpty(), now, settings.epgPastHours),
                                            programTextMeasurer = programTextMeasurer,
                                            settings = settings,
                                            rowHeight = rowHeight,
                                            channelColWidth = channelColWidth,
                                            numberDigits = numberDigits,
                                            windowStart = windowStart,
                                            now = now,
                                            isFavorite = if (favoritesMode) ch.key in pendingFavorites else ch.key in user.favorites,
                                            // Preview window off: nothing plays behind the guide, so mark the channel last watched.
                                            isPlaying = ch.key == playingRowKey,
                                            focusColumn = if (selectedRow && (gridFocused || epgPickerFor != null || logoPickerFor != null) && !nameFocus && !reorderActive) column else null,
                                            focusedBlock = if (selectedRow) rowFocusedBlock else null,
                                            visible = if (visibilityMode) ch.key !in pendingHidden else null,
                                            picked = if (copyPickMode) ch.key in copyPicked else null,
                                            onToggleVisibility = if (visibilityMode) ({
                                                row = index
                                                pendingHidden = if (ch.key in pendingHidden) pendingHidden - ch.key else pendingHidden + ch.key
                                                runCatching { gridFocus.requestFocus() }
                                            }) else null,
                                            moving = reorderKey == ch.key,
                                            reorderMode = reorderActive,
                                            nameFocused = (selectedRow && gridFocused && nameFocus) ||
                                                (reorderActive && reorderKey == null && selectedRow),
                                            quality = if (settings.showQualityBadges) user.channelQuality[ch.key]
                                                ?: user.channelQuality[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)] else null,
                                            reminderStarts = (reminderStartsByChannel[ch.key]
                                                ?: reminderStartsByChannel[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)]).orEmpty(),
                                            recordingSpan = recordingUntil[ch.key]
                                                ?: recordingUntil[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)],
                                            scheduledStarts = (scheduledStarts[ch.key]
                                                ?: scheduledStarts[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)]).orEmpty(),
                                            programAreaWidth = programAreaWidth
                                        ) }
                                    }
                                }
                                // "Now" line across the program area (can be hidden in settings).
                                if (settings.showNowLine && now in windowStart until windowStart + guideWindowMs(settings)) {
                                    BoxWithConstraints(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = channelColWidth)
                                    ) {
                                        val x = maxWidth * ((now - windowStart) / guideWindowMs(settings).toFloat())
                                        Box(
                                            modifier = Modifier
                                                .offset(x = x)
                                                .width(2.dp)
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(1.dp))
                                                .background(NuvioTheme.colors.Secondary.copy(alpha = 0.9f))
                                        )
                                        Box(
                                            modifier = Modifier
                                                .offset(x = x - 4.dp)
                                                .size(10.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(NuvioTheme.colors.Secondary)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
            }
        }
        }

        // Loading status in the top corner (the clock now sits above the channel list).
        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        // ---------------------------------------------------------------- the video
        // One video view for the preview window and full screen: it just changes size. Drawn
        // right after the guide itself, so menus and panels (Assign EPG, channel menu…) cover
        // it instead of the video showing through them.
        val density = androidx.compose.ui.platform.LocalDensity.current
        val pb = previewBounds
        val rb = rootBounds
        val videoModifier = when {
            fullscreen -> Modifier.fillMaxSize()
            pb != null && rb != null && pb.width > 1f -> with(density) {
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset((pb.left - rb.left).toInt(), (pb.top - rb.top).toInt()) }
                    .size(pb.width.toDp(), pb.height.toDp())
            }
            // Preview hidden: keep the view (so nothing has to be rebuilt), out of sight.
            else -> Modifier.size(1.dp)
        }
        // Full screen: black behind the picture, so channels that don't fill the screen (other
        // shapes, 4:3) show black bars instead of the guide underneath.
        if (fullscreen) Box(Modifier.fillMaxSize().background(Color.Black))
        val shapes by viewModel.pictureShapes.collectAsStateWithLifecycle()
        val pictureShapeNow = viewModel.pictureShapeOf(playback.channelKey)
        LivePlayerSurface(
            player = viewModel.playback.player,
            subtitleAppearance = settings.subtitleAppearance,
            channelChanging = rememberChannelChanging(viewModel.playback),
            useSurfaceView = true,
            modifier = videoModifier,
            onAttached = { viewModel.playback.onSurfaceAttached() },
            aspectMode = if (fullscreen) aspectModeOf(settings.aspectMode) else null,
            pictureShape = pictureShapeNow
        )
        // Rounded corners for the preview. The video surface can't be clipped to a rounded
        // shape on most TVs, so its four corners are painted over in exactly what's behind
        // them (the background and the theme glow), which looks the same.
        if (!fullscreen && pb != null && rb != null && pb.width > 1f) {
            val bg = NuvioTheme.colors.Background
            val backdropResolved = resolveBackdrop(settings.guideBackdrop)
            val accent = NuvioTheme.colors.Secondary
            val glowTop = NuvioTheme.colors.BackgroundElevated
            val showGlow = !ModernLook.on && (settings.showProgramDetails || settings.showPreview)
            val glowH = with(density) { (if (settings.smallHeader) 150.dp else 220.dp).toPx() }
            val gc = guideInfoGlass(settings.guideInfoBackground)
            val corner = with(density) { liveCorner().toPx() }
            val left = pb.left - rb.left
            val top = pb.top - rb.top
            val rootW = rb.width
            with(density) {
                androidx.compose.foundation.Canvas(
                    Modifier
                        .offset { androidx.compose.ui.unit.IntOffset(left.toInt(), top.toInt()) }
                        .size(pb.width.toDp(), pb.height.toDp())
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                ) {
                    // Exactly what's behind the window: the guide's freeform backdrop.
                    translate(-left, -top) {
                        drawGuideBackdrop(backdropResolved, rootW, rb.height)
                        if (showGlow) drawThemeGlow(accent, glowTop, rootW, glowH, backdropResolved)
                        // The preview sits on the header's glass panel; paint that too.
                        val gb = headerGlassBounds
                        if (gb != null) {
                            val gl = gb.left - rb.left
                            val gt = gb.top - rb.top
                            val gr = (if (settings.smallHeader) 16.dp else 20.dp).toPx()
                            drawRoundRect(
                                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                    listOf(gc.copy(alpha = (gc.alpha - 0.06f).coerceAtLeast(0f)), gc),
                                    startY = gt, endY = gt + gb.height
                                ),
                                topLeft = androidx.compose.ui.geometry.Offset(gl, gt),
                                size = androidx.compose.ui.geometry.Size(gb.width, gb.height),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(gr, gr)
                            )
                        }
                    }
                    // Cut the rounded window back out, leaving only the corners.
                    drawRoundRect(
                        color = Color.Black,
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner),
                        blendMode = androidx.compose.ui.graphics.BlendMode.Clear
                    )
                }
            }
        }
        // The preview's own messages, drawn over the video.
        if (!fullscreen && pb != null && rb != null && pb.width > 1f) {
            val showLoading = rememberDelayedTrue(playback.isBuffering && playback.error == null, 1_200)
            val recStarting by viewModel.playback.recordingStarting.collectAsStateWithLifecycle()
            val text = when {
                playback.channelKey == null -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_press_ok_preview)
                playback.error != null -> null // shown with its reason below
                recStarting -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_starting_recording)
                showLoading -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_loading)
                else -> null
            }
            with(density) {
                Box(
                    modifier = Modifier
                        .offset { androidx.compose.ui.unit.IntOffset((pb.left - rb.left).toInt(), (pb.top - rb.top).toInt()) }
                        .size(pb.width.toDp(), pb.height.toDp()),
                    contentAlignment = Alignment.Center
                ) {
                    text?.let { LiveText(it, color = NuvioTheme.colors.TextSecondary, size = 14.sp) }
                    playback.error?.let { PlayerStatusMessage(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_reconnecting), it, compact = true) }
                    playback.catchupTitle?.let {
                        LiveText(
                            androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_archive_label, it),
                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            color = Color.White, size = 11.sp
                        )
                    }
                }
            }
        }
        }
        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        if (settings.showImportProgress && !fullscreen && (settings.showProgramDetails || settings.showPreview) && status.loading && !status.silent) {
            status.message?.let {
                LiveText(
                    it,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 32.dp),
                    color = NuvioTheme.colors.TextSecondary,
                    size = 12.sp
                )
            }
        }

        if (groupVisibilityList != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 36.dp, bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_manage_group_visibility), size = 15.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_ok_show_hide_group), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_left_hide_all), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_right_show_all), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_back_save_return), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
            }
        }
        if (groupReorderMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 36.dp, bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_reorder_groups), size = 15.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                val hint: @Composable (String) -> Unit = { LiveText(it, color = NuvioTheme.colors.TextSecondary, size = 13.sp) }
                when {
                    groupTicked.isNotEmpty() -> {
                        hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_selected_count, groupTicked.size))
                        hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_move_ends))
                        hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_hold_ok_select))
                    }
                    groupReorderId != null -> {
                        hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_up_down_move_group))
                        hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_left_right_ends))
                        hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_ok_put_down))
                    }
                    else -> {
                        hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_up_down_choose_group))
                        hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_ok_pick_up))
                        hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_left_right_send_ends))
                        hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_hold_ok_select_several))
                    }
                }
                hint(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_back_save))
            }
        }
        if (reorderActive) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 36.dp, bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_reorder_channels), size = 15.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                if (reorderKey != null) {
                    LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_up_down_move_channel), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                    LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_ch_move_8), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                    LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_ok_place_here), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                } else {
                    LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_up_down_choose_channel), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                    LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_ok_select_move), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                }
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_back_save_finish), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
            }
        }
        if (copyPickMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 36.dp, bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_copy_channels_to_group), size = 15.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_picked_count, copyPicked.size, copyPickChannels.size), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_ok_pick_unpick), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_left_pick_none), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_right_pick_all), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(if (copyPicked.isEmpty()) com.nuvio.tv.R.string.iptv_guide_hint_back_cancel else com.nuvio.tv.R.string.iptv_guide_hint_back_choose_group), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
            }
        }
        if (favoritesMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 36.dp, bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_pick_favorites), size = 15.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_picked_count, favoritesChannels.count { it.key in pendingFavorites }, favoritesChannels.size), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_ok_add_remove_star), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_left_remove_all), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_right_add_all), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_back_save_return), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
            }
        }
        if (visibilityMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 36.dp, bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_manage_visibility), size = 15.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_ok_show_hide_channel), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_left_hide_all), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_right_show_all), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hint_back_save_return), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
            }
        }

        // ---------------------------------------------------------------- Change EPG panel
        epgPickerFor?.let { ch ->
            val closePanel = {
                epgPickerFor = null
                viewModel.commitEpgChanges() // the guide updates once, with all your changes
                scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                Unit
            }
            BackHandler { closePanel() }
            // The guides' channel lists, if they weren't saved from last time.
            LaunchedEffect(Unit) { viewModel.ensureEpgLists() }
            // Moving through the channels with the panel open: the panel follows.
            val fc = focusedChannel
            LaunchedEffect(fc?.key, gridFocused) {
                if (gridFocused && fc != null && fc.key != ch.key) epgPickerFor = fc
            }
            // Only the guides switched on for this channel's playlist (its Guides settings).
            val chSources = remember(epgSources, ch.sourceId) {
                epgSources.filter { it.playlistIds == null || ch.sourceId in it.playlistIds }
            }
            EpgSidePanel(
                channel = ch,
                sources = chSources,
                // This spot's own guide when it has one, otherwise the original's.
                current = viewModel.pickedEpg(ch.key, user),
                automatic = epgAutoMatches[ch.key]
                    ?: epgAutoMatches[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)],
                loading = status.loading || epgListsLoading,
                statusMessage = status.message.takeIf { status.loading && !status.silent }
                    ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_reading_guide_lists).takeIf { epgListsLoading },
                unassignedOnly = epgUnassignedOnly,
                onToggleUnassigned = { epgUnassignedOnly = !epgUnassignedOnly },
                onFullScan = { viewModel.fullEpgScan() },
                style = menuStyle,
                hazeState = panelHaze,
                modifier = Modifier.align(Alignment.CenterEnd),
                // Assign, then back to the channel list with the panel still open: move to the
                // next channel and press Right to assign it too. Back closes the panel.
                onPick = { src, entry ->
                    viewModel.setChannelEpg(ch, src.sourceId, entry.id)
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                onUnassign = {
                    viewModel.unassignChannelEpg(ch)
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                onLeft = { runCatching { gridFocus.requestFocus() } },
                focusTick = epgPanelFocusTick
            )
        }

        // ---------------------------------------------------------------- Change Logo panel
        logoPickerFor?.let { picked ->
            val closeLogoPanel = {
                logoPickerFor = null
                scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                Unit
            }
            BackHandler { closeLogoPanel() }
            // Moving through the channels with the panel open: the panel follows.
            val fcLogo = focusedChannel
            LaunchedEffect(fcLogo?.key, gridFocused) {
                if (gridFocused && fcLogo != null && fcLogo.key != picked.key) logoPickerFor = fcLogo
            }
            // The channel as shown now (so a new pick shows straight away in the panel).
            val shown by viewModel.displayChannels.collectAsStateWithLifecycle()
            val ch = ui.channels.firstOrNull { it.key == picked.key }
                ?: shown.firstOrNull { it.key == picked.key } ?: picked
            LogoSidePanel(
                channel = ch,
                viewModel = viewModel,
                style = menuStyle,
                hazeState = panelHaze,
                modifier = Modifier.align(Alignment.CenterEnd),
                onDone = closeLogoPanel,
                onLeft = { runCatching { gridFocus.requestFocus() } },
                focusTick = logoPanelFocusTick
            )
        }
        }

        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        // ---------------------------------------------------------------- dialogs
        manualRecordingFor?.let { ch ->
            com.nuvio.tv.livetv.record.ManualRecordingDialog(
                channel = ch,
                use24h = settings.use24HourClock,
                onSchedule = { title, start, stop, days ->
                    manualRecordingFor = null
                    com.nuvio.tv.livetv.record.LiveTvNotice.show(viewModel.scheduler.addManual(ch, title, start, stop, days))
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                onKeyword = { keyword -> viewModel.scheduler.addKeyword(ch, keyword) },
                onDismiss = {
                    manualRecordingFor = null
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                }
            )
        }
        stationPicker?.let { station ->
            GroupedGuideChannelPicker(
                viewModel, station, ui.alternatives(station.key), programs, playback.channelKey, now,
                use24h = settings.use24HourClock,
                onDismiss = { stationPicker = null; lastKeyAt = System.currentTimeMillis() },
                onPick = { stationPicker = null; playChannel(it, station) },
            )
        }
        menuTarget?.let { target ->
            // Resolved here for the click handlers below (stringResource can't run inside them).
            val removedRecentText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_removed_recent)
            val renameChannelText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_rename_channel)
            val renameHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_rename_hint)
            val channelNumberText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_channel_number)
            val numberHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_number_hint)
            ChannelContextMenu(
                target = target,
                streamCount = ui.alternatives(target.channel.key).size,
                onChooseStream = { menuTarget = null; stationPicker = target.channel },
                channelName = guideChannelName(target.channel),
                englishEvent = target.channel.key in presentation.eventLabels ||
                    com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(target.channel.key) in presentation.eventLabels,
                reminderSet = target.block?.program?.let { p -> user.reminders.any { it.channelKey == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(target.channel.key) && it.startMs == p.startMs } } == true,
                onRemind = { p -> viewModel.toggleReminder(target.channel, p); menuTarget = null },
                recordLabel = recordLabel(target.channel, target.block?.program),
                onRecord = { p -> menuTarget = null; doRecord(target.channel, p) },
                seriesLabel = seriesLabel(target.channel, target.block?.program),
                onSeries = { p -> menuTarget = null; doSeries(target.channel, p) },
                onSeriesNew = { p -> menuTarget = null; doSeries(target.channel, p, newOnly = true) },
                onScheduleRecording = { menuTarget = null; manualRecordingFor = target.channel },
                canRestart = viewModel.canWatchFromStart(target.channel),
                restartLabel = androidx.compose.ui.res.stringResource(viewModel.restartLabel(target.channel)),
                onRestart = {
                    menuTarget = null
                    if (viewModel.watchFromStart(target.channel)) goFullscreen()
                },
                isFavorite = target.channel.key in user.favorites,
                inFavoritesGroup = ui.selectedGroupId == ChannelGroup.FAVORITES,
                inRecentGroup = ui.selectedGroupId == ChannelGroup.RECENT,
                onRemoveRecent = {
                    viewModel.removeFromRecent(target.channel.key)
                    menuTarget = null
                    com.nuvio.tv.livetv.record.LiveTvNotice.show(removedRecentText)
                },
                now = now,
                onDismiss = { menuTarget = null },
                onWatch = { menuTarget = null; viewModel.preview(target.channel, startFullscreen = true); goFullscreen() },
                onCatchup = { program ->
                    menuTarget = null
                    if (viewModel.playCatchup(target.channel, program)) goFullscreen()
                },
                onToggleFavorite = { viewModel.toggleFavorite(target.channel); menuTarget = null },
                onMoveFavorite = { d ->
                    viewModel.moveFavorite(target.channel, d)
                    row = (row + d).coerceIn(0, (channels.size - 1).coerceAtLeast(0))
                },
                customGroupId = ui.selectedGroupId.takeIf { it.startsWith(ChannelGroup.CUSTOM_PREFIX) },
                onMoveInGroup = { gid, d ->
                    viewModel.moveInGroup(gid, target.channel, d)
                    row = (row + d).coerceIn(0, (channels.size - 1).coerceAtLeast(0))
                },
                onRemoveFromGroup = { gid -> viewModel.removeFromGroup(gid, target.channel); menuTarget = null },
                onRename = {
                    menuTarget = null
                    textPrompt = TextPrompt(
                        title = renameChannelText,
                        initial = target.channel.name,
                        hint = renameHintText,
                        onConfirm = { viewModel.renameChannel(target.channel, it) }
                    )
                },
                onChangeEpg = { menuTarget = null; epgPickerFor = target.channel },
                onChangeLogo = { menuTarget = null; logoPickerFor = target.channel },
                onRenumber = {
                    menuTarget = null
                    textPrompt = TextPrompt(
                        title = channelNumberText,
                        initial = target.channel.number.toString(),
                        hint = numberHintText,
                        numeric = true,
                        onConfirm = { viewModel.setChannelNumber(target.channel, it.trim().toIntOrNull()) }
                    )
                },
                onHide = {
                    viewModel.hideChannel(target.channel)
                    menuTarget = null
                },
                canReorder = viewModel.canReorder(ui.selectedGroupId),
                onReorder = {
                    menuTarget = null
                    reorderGroupId = ui.selectedGroupId
                    reorderList = if (ui.stations == null) channels else ui.ungroupedChannels
                    reorderActive = true
                    reorderKey = target.channel.key
                    row = reorderList.indexOfFirst { it.key == target.channel.key }.coerceAtLeast(0)
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                onCopy = { menuTarget = null; copyPickerFor = target.channel },
                onCopyMany = {
                    menuTarget = null
                    copyPickChannels = if (ui.stations == null) channels else ui.ungroupedChannels
                    copyPicked = setOf(target.channel.key)
                    copyPickMode = true
                    row = copyPickChannels.indexOfFirst { it.key == target.channel.key }.coerceAtLeast(0)
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                isCopyHere = viewModel.isCopyIn(ui.selectedGroupId, target.channel),
                onRemoveCopy = { viewModel.removeCopy(ui.selectedGroupId, target.channel); menuTarget = null },
                onPickFavorites = {
                    menuTarget = null
                    val list = if (ui.stations == null) channels else ui.ungroupedChannels
                    favoritesChannels = list
                    // Every channel listed keeps its star: with duplicates grouped, a favorite that
                    // wasn't its station's row started unticked and was removed on Back.
                    pendingFavorites = user.favorites.toSet() intersect list.map { it.key }.toSet()
                    favoritesMode = true
                    row = favoritesChannels.indexOfFirst { it.key == target.channel.key }.coerceAtLeast(0)
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                onManageVisibility = {
                    menuTarget = null
                    val list = viewModel.channelsWithHidden()
                    // Where the channel sits on screen now, so it stays right there once the
                    // hidden channels are back in the list. (The list used to jump: hidden
                    // channels above it pushed everything down, off what you'd picked.)
                    val oldIdx = channels.indexOfFirst { it.key == target.channel.key }.takeIf { it >= 0 } ?: row
                    val slot = (oldIdx - listState.firstVisibleItemIndex).coerceAtLeast(0)
                    val slotOffset = listState.firstVisibleItemScrollOffset
                    visibilityChannels = list
                    pendingHidden = user.hiddenChannels intersect list.map { it.key }.toSet()
                    visibilityMode = true
                    row = list.indexOfFirst { it.key == target.channel.key }.coerceAtLeast(0)
                    scope.launch {
                        delay(40) // once the longer list is in place
                        listState.scrollToItem((row - slot).coerceAtLeast(0), if (row - slot >= 0) slotOffset else 0)
                        delay(20)
                        runCatching { gridFocus.requestFocus() }
                    }
                },
                onHideGroup = {
                    viewModel.hideGroup(target.channel.groupId)
                    menuTarget = null
                },
                onProgramInfo = { menuTarget = null; infoFromMenu = true; infoTarget = target },
                focusProgramInfo = menuOnInfo,
                streamProgram = if (target.block?.program?.channelNameSchedule != null) null
                    else target.block?.program ?: viewModel.currentProgram(target.channel.key),
                onFindInNuvio = { p -> menuTarget = null; findInNuvio(p, target.channel) },
                onFixMatch = if (viewModel.canFixMatch(target.block?.program ?: viewModel.currentProgram(target.channel.key), target.channel))
                    { p -> menuTarget = null; fixMatchFor = p to target.channel } else null,
                onSearch = { menuTarget = null; LiveTvSearchBridge.origin.value = LiveTvSearchBridge.GUIDE; onOpenNuvioSearch() },
                onRefresh = { menuTarget = null; viewModel.refresh() },
                onGuideDisplay = { menuTarget = null; guideGearOpen = true },
                onSettings = { menuTarget = null; onOpenSettings() }
            )
        }
        fixMatchFor?.let { (p, ch) ->
            GuideFixMatch(viewModel, p, ch, onDone = {
                fixMatchFor = null
                scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
            })
        }
        if (guideGearOpen && guideFiltersOpen) {
            GuideFiltersPanel(
                state = viewModel.guideFilterSession,
                onDismiss = { guideFiltersOpen = false }
            )
        } else if (guideGearOpen) {
            GuideGearPanel(
                settings = settings,
                onChange = { f -> viewModel.updateSettings(f) },
                filtersActive = channelFilters.active,
                onFilters = { guideFiltersOpen = true },
                onSettings = { guideGearOpen = false; onOpenSettings() },
                onDismiss = { guideGearOpen = false; scope.launch { delay(60); runCatching { gridFocus.requestFocus() } } }
            )
        }
        infoTarget?.let { target ->
            ProgramInfoDialog(
                target = target,
                channelName = guideChannelName(target.channel),
                englishEvent = target.channel.key in presentation.eventLabels ||
                    com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(target.channel.key) in presentation.eventLabels,
                now = now,
                use24h = settings.use24HourClock,
                showEpisode = settings.showEpisodeNumbers,
                onDismiss = {
                    infoTarget = null
                    if (infoFromMenu) { menuOnInfo = true; menuTarget = target }
                    showsReopen?.let { showsQuery = it }
                    showsReopen = null
                },
                onFind = { p -> infoTarget = null; findInNuvio(p, target.channel) },
                onWatch = { infoTarget = null; playChannel(target.channel) },
                onCatchup = { p ->
                    infoTarget = null
                    if (viewModel.playCatchup(target.channel, p)) goFullscreen()
                },
                reminderSet = target.block?.program?.let { p -> user.reminders.any { it.channelKey == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(target.channel.key) && it.startMs == p.startMs } } == true,
                onRemind = { p -> viewModel.toggleReminder(target.channel, p); infoTarget = null },
                recordLabel = recordLabel(target.channel, target.block?.program),
                onRecord = { p -> infoTarget = null; doRecord(target.channel, p) },
                canRestart = viewModel.canWatchFromStart(target.channel),
                onRestart = {
                    infoTarget = null
                    if (viewModel.watchFromStart(target.channel)) goFullscreen()
                }
            )
        }
        }
        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        textPrompt?.let { prompt ->
            TextInputDialog(
                title = prompt.title,
                initial = prompt.initial,
                hint = prompt.hint,
                confirmLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_save),
                numeric = prompt.numeric,
                onDismiss = { textPrompt = null },
                onConfirm = { value -> prompt.onConfirm(value); textPrompt = null }
            )
        }
        pinGroup?.let { g ->
            TextInputDialog(
                title = when {
                    pinWrong -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_wrong_pin_try_again)
                    pinRemovesLock -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_pin_enter_remove_lock)
                    else -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_pin_locked_title, g.title)
                },
                initial = "",
                hint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_od_pin),
                confirmLabel = androidx.compose.ui.res.stringResource(if (pinRemovesLock) com.nuvio.tv.R.string.iptv_guide_remove_lock else com.nuvio.tv.R.string.iptv_od_unlock),
                numeric = true,
                onDismiss = { pinGroup = null; pinRemovesLock = false },
                onConfirm = { pin ->
                    if (pinRemovesLock) {
                        if (viewModel.checkPin(pin)) { viewModel.setGroupLocked(g.id, false); pinGroup = null; pinRemovesLock = false } else pinWrong = true
                    } else if (viewModel.unlockGroup(g, pin)) {
                        pinGroup = null
                        viewModel.selectGroup(g.id)
                        groupsOpen = false
                        scope.launch { delay(80); runCatching { gridFocus.requestFocus() } }
                    } else pinWrong = true
                }
            )
        }
        copyPickerFor?.let { ch ->
            val newGroupTitleText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_new_group)
            val groupNameHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_group_name_hint)
            GroupPickerDialog(
                channel = ch,
                groups = viewModel.copyTargets(ch),
                title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_copy_to_title, ch.name),
                onDismiss = { copyPickerFor = null },
                onPick = { g -> viewModel.copyToGroup(g.id, ch); copyPickerFor = null },
                onNewGroup = {
                    copyPickerFor = null
                    textPrompt = TextPrompt(
                        title = newGroupTitleText,
                        initial = "",
                        hint = groupNameHintText,
                        onConfirm = { name -> viewModel.createGroupWith(name, ch) }
                    )
                }
            )
        }
        if (copyTargetPicker) {
            val picks = copyPickChannels.filter { it.key in copyPicked }
            val newGroupTitleText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_new_group)
            val groupNameHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_group_name_hint)
            GroupPickerDialog(
                channel = null,
                groups = viewModel.bulkCopyTargets(),
                title = androidx.compose.ui.res.stringResource(
                    if (picks.size == 1) com.nuvio.tv.R.string.iptv_guide_copy_channels_title_one
                    else com.nuvio.tv.R.string.iptv_guide_copy_channels_title_other, picks.size),
                onDismiss = { copyTargetPicker = false },
                onPick = { g ->
                    val added = viewModel.copyChannelsToGroup(g.id, picks)
                    copyTargetPicker = false
                    copyPickMode = false
                    com.nuvio.tv.livetv.record.LiveTvNotice.show(
                        if (added == 0) noticeContext.getString(com.nuvio.tv.R.string.iptv_guide_already_in_group, g.title)
                        else noticeContext.getString(
                            if (added == 1) com.nuvio.tv.R.string.iptv_guide_copied_channels_one
                            else com.nuvio.tv.R.string.iptv_guide_copied_channels_other, added, g.title)
                    )
                },
                onNewGroup = {
                    copyTargetPicker = false
                    textPrompt = TextPrompt(
                        title = newGroupTitleText,
                        initial = "",
                        hint = groupNameHintText,
                        onConfirm = { name ->
                            viewModel.createGroupWithChannels(name, picks)
                            copyPickMode = false
                            com.nuvio.tv.livetv.record.LiveTvNotice.show(
                                noticeContext.getString(
                                    if (picks.size == 1) com.nuvio.tv.R.string.iptv_guide_copied_channels_one
                                    else com.nuvio.tv.R.string.iptv_guide_copied_channels_other,
                                    picks.size, name.trim().ifBlank { noticeContext.getString(com.nuvio.tv.R.string.iptv_guide_my_group) })
                            )
                        }
                    )
                }
            )
        }
        playlistMenu?.let { id ->
            val name = playlistNames[id]
            if (name == null) {
                playlistMenu = null
            } else {
                // Add-on lists also get their guide matching switch and Update now.
                val matching = addonPlaylists[id]
                val onText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_addon_guide_matching_on)
                val offText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_addon_guide_matching_off)
                val updateText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_update_now)
                val renameText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_rename_playlist)
                val renameTitle = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_rename_playlist_title)
                val renameHint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_playlist_name_hint)
                ActionMenuDialog(
                    title = name,
                    actions = buildList {
                        add(renameText to {
                            playlistMenu = null
                            textPrompt = TextPrompt(
                                title = renameTitle,
                                initial = name,
                                hint = renameHint,
                                onConfirm = { viewModel.renamePlaylist(id, it) }
                            )
                        })
                        if (matching != null) {
                            // Listings by channel name: off when they're wrong for this list.
                            add((if (matching) onText else offText) to {
                                viewModel.setGuideNameMatch(id, !matching); playlistMenu = null
                            })
                            add(updateText to { viewModel.updatePlaylistNow(id); playlistMenu = null })
                        }
                    },
                    onDismiss = { playlistMenu = null }
                )
            }
        }
        bulkVisibility?.let { bulk ->
            val forGroups = bulk == BulkVisibility.HIDE_GROUPS || bulk == BulkVisibility.SHOW_GROUPS
            val hide = bulk == BulkVisibility.HIDE_GROUPS || bulk == BulkVisibility.HIDE_CHANNELS
            fun close() {
                bulkVisibility = null
                // Back where you were in the list.
                if (forGroups) jumpToGroup(groupVisibilityFocus)
                else scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
            }
            ActionMenuDialog(
                title = androidx.compose.ui.res.stringResource(when (bulk) {
                    BulkVisibility.HIDE_GROUPS -> com.nuvio.tv.R.string.iptv_guide_hide_all_groups
                    BulkVisibility.SHOW_GROUPS -> com.nuvio.tv.R.string.iptv_guide_show_all_groups
                    BulkVisibility.HIDE_CHANNELS -> com.nuvio.tv.R.string.iptv_guide_hide_all_channels
                    BulkVisibility.SHOW_CHANNELS -> com.nuvio.tv.R.string.iptv_guide_show_all_channels
                }),
                // Cancel first, so a stray OK changes nothing.
                actions = listOf(
                    androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_cancel) to { close() },
                    androidx.compose.ui.res.stringResource(if (hide) com.nuvio.tv.R.string.iptv_guide_hide_all else com.nuvio.tv.R.string.iptv_settings_show_all) to {
                        when (bulk) {
                            BulkVisibility.HIDE_GROUPS -> groupHiddenPending = groupVisibilityList.orEmpty().map { it.id }.toSet()
                            BulkVisibility.SHOW_GROUPS -> groupHiddenPending = emptySet()
                            BulkVisibility.HIDE_CHANNELS -> pendingHidden = visibilityChannels.map { it.key }.toSet()
                            BulkVisibility.SHOW_CHANNELS -> pendingHidden = emptySet()
                        }
                        close()
                    }
                ),
                onDismiss = { close() }
            )
        }
        groupMenu?.let { g ->
            val isCustom = g.id.startsWith(ChannelGroup.CUSTOM_PREFIX)
            val favAddText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_add_favorite_group)
            val favRemoveText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_remove_favorite_group)
            // Resolved here: buildList below isn't a composable scope.
            val clearRecentText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_clear_recent)
            val recentClearedText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_recent_cleared)
            val renameGroupMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_rename_group_menu)
            val renameGroupText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_od_rename_group)
            val groupNameHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_group_name_hint)
            val renameHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_rename_hint)
            val removeLockMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_remove_parental_lock)
            val lockWithPinText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_lock_with_pin)
            val pickFavoritesMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_pick_favorites_menu)
            val copyChannelsMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_copy_channels_menu)
            val manageVisibilityMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_manage_visibility_menu)
            val reorderGroupsMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_reorder_groups_menu)
            val moveUpText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_move_up)
            val moveDownText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_move_down)
            val newGroupMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_new_group_menu)
            val newGroupText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_new_group)
            val hideGroupText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hide_group)
            val deleteGroupText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_delete_group)
            val sortAzText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_sort_a_z)
            ActionMenuDialog(
                title = g.title,
                actions = buildList {
                    if (g.id == ChannelGroup.RECENT) {
                        add(clearRecentText to {
                            groupMenu = null
                            viewModel.clearRecent()
                            com.nuvio.tv.livetv.record.LiveTvNotice.show(recentClearedText)
                        })
                        return@buildList
                    }
                    add(renameGroupMenuText to {
                        groupMenu = null
                        textPrompt = TextPrompt(
                            title = renameGroupText,
                            initial = g.title,
                            hint = if (isCustom) groupNameHintText else renameHintText,
                            onConfirm = { viewModel.renameGroup(g.id, it) }
                        )
                    })
                    if (viewModel.isGroupFavorite(g.id)) add(favRemoveText to {
                        viewModel.setGroupFavorite(g.id, false); groupMenu = null
                    }) else add(favAddText to {
                        viewModel.setGroupFavorite(g.id, true); groupMenu = null
                    })
                    // Favorites / your own groups: put them in A–Z order once (you can still move channels after).
                    if ((g.id == ChannelGroup.FAVORITES || isCustom) && g.count > 1) add(sortAzText to {
                        groupMenu = null
                        viewModel.sortListByName(g.id)
                    })
                    if (viewModel.parentalEnabled()) {
                        if (viewModel.isGroupLockSet(g.id)) add(removeLockMenuText to {
                            groupMenu = null
                            pinRemovesLock = true
                            pinWrong = false
                            pinGroup = g
                        }) else add(lockWithPinText to {
                            groupMenu = null
                            viewModel.setGroupLocked(g.id, true)
                            if (ui.selectedGroupId == g.id) viewModel.selectGroup(ui.defaultGroupId)
                        })
                    }
                    if (g.id != ChannelGroup.FAVORITES && g.id != ChannelGroup.RECENT && g.id != ChannelGroup.SEARCH) add(pickFavoritesMenuText to {
                        groupMenu = null
                        val list = viewModel.channelsInGroup(g.id)
                        if (list.isEmpty()) {
                            com.nuvio.tv.livetv.record.LiveTvNotice.show(noticeContext.getString(com.nuvio.tv.R.string.iptv_guide_no_channels_in, g.title))
                        } else {
                            if (ui.selectedGroupId != g.id) viewModel.selectGroup(g.id)
                            favoritesChannels = list
                            pendingFavorites = user.favorites.toSet() intersect list.map { it.key }.toSet()
                            favoritesMode = true
                            row = 0
                            groupsOpen = false
                            nameFocus = settings.browseByChannelName
                            scope.launch { delay(80); listState.scrollToItem(0); runCatching { gridFocus.requestFocus() } }
                        }
                    })
                    if (g.id != ChannelGroup.RECENT && g.id != ChannelGroup.SEARCH) add(copyChannelsMenuText to {
                        groupMenu = null
                        val list = viewModel.channelsInGroup(g.id)
                        if (list.isEmpty()) {
                            com.nuvio.tv.livetv.record.LiveTvNotice.show(noticeContext.getString(com.nuvio.tv.R.string.iptv_guide_no_channels_in, g.title))
                        } else {
                            if (ui.selectedGroupId != g.id) viewModel.selectGroup(g.id)
                            copyPickChannels = list
                            copyPicked = emptySet()
                            copyPickMode = true
                            row = 0
                            groupsOpen = false
                            nameFocus = settings.browseByChannelName
                            scope.launch { delay(80); listState.scrollToItem(0); runCatching { gridFocus.requestFocus() } }
                        }
                    })
                    add(manageVisibilityMenuText to {
                        groupMenu = null
                        val all = viewModel.groupsWithHidden()
                        groupVisibilityList = all
                        groupHiddenPending = user.hiddenGroups intersect all.map { it.id }.toSet()
                        // Starts on the group you opened it from, not back at the top.
                        if (all.any { it.id == g.id }) { groupVisibilityFocus = g.id; jumpToGroup(g.id) }
                        else scope.launch { delay(80); runCatching { groupsFocus.requestFocus() } }
                    })
                    add(reorderGroupsMenuText to {
                        groupMenu = null
                        groupWorking = ui.groups.filter { !it.special }
                        groupReorderId = g.id
                        groupReorderMode = true
                        groupTicked = emptySet()
                        groupReorderFocus = g.id
                        scope.launch { delay(80); runCatching { groupsFocus.requestFocus() } }
                    })
                    add(moveUpText to { viewModel.moveGroup(g.id, -1) })
                    add(moveDownText to { viewModel.moveGroup(g.id, 1) })
                    add(newGroupMenuText to {
                        groupMenu = null
                        textPrompt = TextPrompt(
                            title = newGroupText, initial = "", hint = groupNameHintText,
                            onConfirm = { name -> viewModel.createGroupWith(name, null) }
                        )
                    })
                    add(hideGroupText to { viewModel.hideGroup(g.id); groupMenu = null })
                    if (isCustom) add(deleteGroupText to { viewModel.deleteGroup(g.id); groupMenu = null })
                },
                onDismiss = { groupMenu = null }
            )
        }
        // Left Information some other way (watching, a reminder…): the results aren't reopened later.
        LaunchedEffect(infoTarget) { if (infoTarget == null) showsReopen = null }
        showsQuery?.let { q ->
            GuideShowResults(
                query = q,
                viewModel = viewModel,
                channels = ui.allVisibleChannels,
                now = now,
                use24h = settings.use24HourClock,
                onPick = { ch, p ->
                    showsReopen = q
                    showsQuery = null
                    infoFromMenu = false
                    infoTarget = MenuTarget(ch, GuideBlock(p.startMs, p.stopMs, p))
                },
                onDismiss = { showsQuery = null }
            )
        }
        if (searchOpen) {
            SearchDialog(
                initial = ui.searchQuery,
                onShows = { q -> searchOpen = false; showsQuery = q },
                onDismiss = { searchOpen = false },
                onSearch = { q ->
                    searchOpen = false
                    viewModel.setSearchQuery(q)
                    groupsOpen = false
                    column = GuideColumn.CHANNEL
                    row = 0
                    resetToNow()
                    scope.launch { delay(80); runCatching { gridFocus.requestFocus() } }
                }
            )
        }

        if (numberBuffer.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 24.dp, end = 32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NuvioTheme.colors.BackgroundElevated)
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                LiveText(numberBuffer, size = 34.sp, weight = FontWeight.Bold)
            }
        }
        }
    
        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        // ---------------------------------------------------------------- full screen
        if (fullscreen) {
            // Back, or Stop (a remote button): Stop leaves the same way but nothing keeps playing.
            fun leaveFullscreen(stop: Boolean) {
                fullscreenComing = false
                val recordingReturn = com.nuvio.tv.livetv.record.RecordingLaunch.takeReturn()
                if (recordingReturn != null || viewModel.catchup.value?.recordingId != null) {
                    // A recording from Recordings / the Calendar: its spot is kept, and Back goes back there.
                    viewModel.stopRecordingPlayback()
                    fullscreenShown = false
                    if (recordingReturn != null) onReturnTo(recordingReturn) else exitFullscreenTick++
                } else if (com.nuvio.tv.livetv.sports.SportsLaunch.takeReturnToSports()) {
                    if (stop) stopPlaying()
                    // Keep the picture full screen throughout the transition back to Sports.
                    onReturnToSports()
                } else {
                    if (stop) stopPlaying() else stopIfNoPreview()
                    fullscreenShown = false; exitFullscreenTick++
                }
            }
            LiveTvPlayerScreen(
                onBack = { leaveFullscreen(stop = false) },
                onStop = { leaveFullscreen(stop = true) },
                onFindInNuvio = { com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn(); com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn(); fullscreenComing = false; fullscreenShown = false; exitFullscreenTick++; onFindInNuvio() },
                onOpenNuvioTitle = { t -> com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn(); com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn(); fullscreenComing = false; fullscreenShown = false; exitFullscreenTick++; onOpenNuvioTitle(t) },
                onOpenGuide = {
                    // The TV Guide tile: the guide itself, never back to Sports or Recordings.
                    com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn()
                    com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn()
                    fullscreenComing = false
                    if (viewModel.catchup.value?.recordingId != null) viewModel.stopRecordingPlayback()
                    else stopIfNoPreview()
                    fullscreenShown = false; exitFullscreenTick++
                },
                onBackToGroups = { com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn(); com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn(); fullscreenComing = false; stopIfNoPreview(); fullscreenShown = false; savedSpot = null; exitFullscreenTick++; focusGroups() },
                embedded = true,
                onOpenSettings = onOpenSettings,
                onOpenSportsMultiview = { panes -> onOpenSportsMultiview(panes, playback.channelKey) },
                onOpenMultiview = ::openMultiview,
                onOpenSportsGame = { id ->
                    // Leaving full screen for the Sports page: Back there comes back to full screen.
                    com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn()
                    com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn()
                    fullscreenComing = false
                    onOpenSportsGame(id)
                },
                viewModel = viewModel
            )
        }
        }
    }
    }
    }
}

// Only split numbered feeds. Keep ordinary channel names, times and punctuation intact.
private val numberedFeed = Regex("""^(.{1,48}?\s#?\d{1,5})\s*(?::(?!\d{2}\b)|[-–]\s+)\s*(.+)$""")
private val feedSuffix = Regex("""^(.+?)\s+\(([^()]{1,40})\)$""")

internal fun guideFeedLabel(name: String): Pair<String, String?> {
    val feed = numberedFeed.matchEntire(name.trim()) ?: return name to null
    val (label, title) = feed.destructured
    val suffix = feedSuffix.matchEntire(title) ?: return title to label
    val (game, station) = suffix.destructured
    return game to "$station  ·  $label"
}

private val LiveTvSettings.detailedNames get() = showChannelNames && detailedGuideRows

private fun channelColumnWidth(s: LiveTvSettings, gridWidth: Dp): Dp {
    // Wider with a bigger Guide Size, so longer names still fit at the bigger text.
    val k = guideScale(s).coerceAtLeast(1f)
    if (s.detailedNames) {
        // The channel number shares the feed line. Reserve room for the program grid.
        val target = (if (s.showChannelLogos) 370.dp else 318.dp) * k
        return if (gridWidth > 0.dp) minOf(target, gridWidth * 0.56f) else target
    }
    var w = 16.dp
    if (s.showChannelNumbers) w += 52.dp * k
    if (s.showChannelLogos) w += 72.dp * k
    if (s.showChannelNames) w += 150.dp * k
    return w.coerceAtLeast(80.dp)
}

// ==================================================================== header

@Composable
private fun channelNameScheduleLabel(schedule: ChannelNameSchedule): String =
    androidx.compose.ui.res.stringResource(
        if (schedule == ChannelNameSchedule.ESTIMATED_END) com.nuvio.tv.R.string.livetv_guide_channel_name_estimated
        else com.nuvio.tv.R.string.livetv_guide_channel_name_schedule,
    )

@Composable
private fun GuideHeader(
    channel: LiveChannel?,
    channelName: String,
    englishEvent: Boolean,
    block: GuideBlock?,
    poster: String?,
    /** Which playlist the channel comes from (setting "Show playlist in info panel"). */
    playlistName: String?,
    settings: LiveTvSettings,
    now: Long,
    showPreview: Boolean,
    player: androidx.media3.common.Player?,
    playingKey: String?,
    playbackBuffering: Boolean,
    playbackError: String?,
    catchupTitle: String?,
    status: String?,
    /** The preview took over the picture (the player checks the picture actually starts). */
    onSurfaceAttached: () -> Unit = {},
    /** Where the preview window is on screen (null when it isn't shown). */
    onPreviewBounds: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
    /** Where the header's glass panel is (the preview sits on it). */
    onGlassBounds: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
    /** The ⚙ that opens the Guide display panel (Up from the first channel reaches it). */
    gearFocus: FocusRequester = FocusRequester(),
    onGear: () -> Unit = {},
    onGearDown: () -> Unit = {},
    /** Opens Recordings (the ● beside the ⚙). */
    onRecordings: () -> Unit = {},
    onMultiview: () -> Unit = {}
) {
    if (!settings.showProgramDetails && !showPreview) {
        Row(
            // Info panel and preview both off: just a slim bar with the clock.
            modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 24.dp, top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_live_tv), size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            status?.let { LiveText(it, color = NuvioTheme.colors.TextSecondary, size = 13.sp) }
            Spacer(Modifier.width(16.dp))
            GuideMultiviewButton(onOpen = onMultiview, onDown = onGearDown)
            Spacer(Modifier.width(6.dp))
            GuideRecordingsButton(onOpen = onRecordings, onDown = onGearDown)
            Spacer(Modifier.width(6.dp))
            GuideGearButton(Modifier.focusRequester(gearFocus), onOpen = onGear, onDown = onGearDown)
            Spacer(Modifier.width(10.dp))
            Row(
                modifier = Modifier.glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiveText(formatClock(now, settings.use24HourClock), size = 16.sp, weight = FontWeight.SemiBold)
            }
        }
        return
    }
    // Standard or small ("Small info & preview"): the small one leaves room for more channels.
    val small = settings.smallHeader
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (small) 116.dp else 176.dp)
            .padding(start = 56.dp, end = 24.dp, top = if (small) 12.dp else 20.dp, bottom = if (small) 4.dp else 6.dp)
            .onGloballyPositioned { onGlassBounds(it.boundsInRoot()) }
            .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(if (small) 16.dp else 20.dp))
            .padding(horizontal = 18.dp, vertical = if (small) 8.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (small) 16.dp else 20.dp)
    ) {
        // Posters off: just the channel logo, in a logo-shaped space (not a poster box).
        if (settings.showProgramDetails && channel != null && !settings.showPosters) {
            Box(
                modifier = Modifier.width(if (small) 96.dp else 130.dp).fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                ChannelLogo(channel.logo, backup = channel.logoBackup, size = if (small) 46.dp else 64.dp)
            }
        }
        // Poster of the highlighted show (channel logo when there isn't one).
        if (settings.showProgramDetails && channel != null && settings.showPosters) {
            val posterShape = RoundedCornerShape(liveCorner())
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(2f / 3f)
                    .clip(posterShape)
                    .background(guideSurface())
                    .border(1.dp, Color.White.copy(alpha = 0.10f), posterShape),
                contentAlignment = Alignment.Center
            ) {
                // A game on now (one the Sports hub knows): a game card in the poster's place.
                val game = com.nuvio.tv.livetv.sports.rememberLiveGameOn(channel.key)
                    ?.takeIf { block != null && now in block.startMs until block.stopMs }
                if (game != null) {
                    com.nuvio.tv.livetv.sports.SportsPosterCard(game, Modifier.fillMaxSize())
                } else if (!poster.isNullOrBlank()) {
                    LivePosterImage(poster, Modifier.fillMaxSize()) {
                        ChannelLogo(channel.logo, backup = channel.logoBackup, size = if (small) 24.dp else 34.dp)
                    }
                } else {
                    ChannelLogo(channel.logo, backup = channel.logoBackup, size = if (small) 24.dp else 34.dp)
                }
            }
        }
        // Each part of the panel can be switched off on its own (⚙ → Guide display).
        val hid = remember(settings.guideInfoHidden) { BarPart.parse(settings.guideInfoHidden) }
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            if (settings.showProgramDetails && channel != null) {
                if (!small && (GuideInfoPart.CHANNEL !in hid || GuideInfoPart.TAGS !in hid)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (GuideInfoPart.CHANNEL !in hid) {
                        if (settings.showChannelLogos) {
                            ChannelLogo(channel.logo, backup = channel.logoBackup, size = 28.dp)
                            Spacer(Modifier.width(10.dp))
                        }
                        val label = buildString {
                            if (settings.showChannelNumbers) append("${channel.number}  ")
                            append(channelName)
                            playlistName?.let { append("  ·  $it") }
                        }
                        LiveText(label, color = NuvioTheme.colors.TextSecondary, size = 14.sp, weight = FontWeight.Medium, marquee = settings.detailedNames)
                        }
                        // On now (red LIVE tag) and catch-up, as tags beside the channel.
                        if (GuideInfoPart.TAGS !in hid && block != null && block.program?.channelNameSchedule == null &&
                            now in block.startMs until block.stopMs) {
                            Spacer(Modifier.width(10.dp))
                            LiveTag(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.home_hero_live), LIVE_RED, Color.White)
                        }
                        if (GuideInfoPart.TAGS !in hid && channel.catchup != null && block?.program?.channelNameSchedule == null) {
                            Spacer(Modifier.width(6.dp))
                            LiveTag(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_panel_catch_up), Color.Transparent, NuvioTheme.colors.TextSecondary,
                                Modifier.border(1.dp, NuvioTheme.colors.Border, RoundedCornerShape(5.dp)))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                val schedule = block?.program?.channelNameSchedule
                val p = if (schedule == null) rememberShowDetails(channel.key, block?.program) else block?.program
                if (GuideInfoPart.TITLE !in hid) {
                    LiveText(
                        text = p?.infoTitleForGuide(englishEvent, androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_information)) ?: channelName,
                        modifier = Modifier.fillMaxWidth(),
                        size = if (small) 22.sp else 28.sp,
                        weight = FontWeight.ExtraBold,
                        maxLines = 1,
                        marquee = true
                    )
                    Spacer(Modifier.height(if (small) 2.dp else 4.dp))
                }
                if (block != null) {
                    val dayLabels = rememberGuideDayLabels()
                    val sourceLabel = schedule?.let { channelNameScheduleLabel(it) }
                    val catchUpText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_catch_up)
                    val headerContext = androidx.compose.ui.platform.LocalContext.current
                    val meta = buildList {
                        if (GuideInfoPart.TIME !in hid) add(dayLabels.dayClock(block.startMs, now, settings.use24HourClock) + " – " + formatClock(block.stopMs, settings.use24HourClock))
                        if (schedule == null && GuideInfoPart.LEFT !in hid && now in block.startMs until block.stopMs) add(minutesLeftLabel(headerContext, block.stopMs, now))
                        sourceLabel?.let { add(it) }
                        p?.episode?.takeIf { settings.showEpisodeNumbers }?.let { add(it) }
                        if (GuideInfoPart.CATEGORY !in hid) p?.category?.let { add(it) }
                        // The standard panel shows catch-up as a tag; the small one has no room for it.
                        if (small && channel.catchup != null && schedule == null) add(catchUpText)
                        // The small info panel has no channel line, so the playlist goes here.
                        if (small) playlistName?.let { add(it) }
                    }.joinToString("  ·  ")
                    if (meta.isNotBlank()) LiveText(meta, color = NuvioTheme.colors.TextSecondary, size = if (small) 13.sp else 14.sp)
                    if (schedule == null && GuideInfoPart.PROGRESS !in hid && now in block.startMs until block.stopMs) {
                        Spacer(Modifier.height(if (small) 4.dp else 6.dp))
                        ProgressBar(fraction = ((now - block.startMs).toFloat() / (block.stopMs - block.startMs).coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                }
                Spacer(Modifier.height(if (small) 4.dp else 6.dp))
                // 24/7 channels (no episode info): what the channel plays, from your addons.
                val about = if (schedule == null) rememberChannelAbout(channel, p) else null
                if (GuideInfoPart.DESCRIPTION !in hid && about != null) {
                    aboutLine(about).takeIf { it.isNotBlank() }?.let {
                        LiveText(it, color = NuvioTheme.colors.TextSecondary, size = if (small) 13.sp else 14.sp)
                        Spacer(Modifier.height(if (small) 2.dp else 4.dp))
                    }
                }
                // As many lines as fit in the space left (it was one line on the small panel and
                // two on the standard one, however much room there was).
                if (GuideInfoPart.DESCRIPTION in hid) Spacer(Modifier.weight(1f))
                else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val textSize = if (small) 13.sp else 14.sp
                    val lineHeight = with(androidx.compose.ui.platform.LocalDensity.current) { textSize.toDp() } * 1.45f
                    val lines = (maxHeight / lineHeight).toInt().coerceIn(1, 8)
                    ScrollingDescription(
                        text = about?.description?.takeIf { it.isNotBlank() }
                            ?: p?.descriptionText ?: if (p == null) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_program_info) else "",
                        color = NuvioTheme.colors.TextSecondary,
                        size = textSize,
                        maxLines = lines
                    )
                }
            } else if (status != null) {
                LiveText(status, color = NuvioTheme.colors.TextSecondary)
            }
        }
        // Recordings (●) and the ⚙ for the guide's display settings, in the corner of the panel.
        Row {
            GuideMultiviewButton(onOpen = onMultiview, onDown = onGearDown)
            Spacer(Modifier.width(6.dp))
            GuideRecordingsButton(onOpen = onRecordings, onDown = onGearDown)
            Spacer(Modifier.width(6.dp))
            GuideGearButton(Modifier.focusRequester(gearFocus), onOpen = onGear, onDown = onGearDown)
        }
        // Preview only (info panel off): keep it at the right, as usual.
        if (showPreview) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(liveCorner()))
                    .background(Color.Black)
            ) {
                // The video itself is drawn by the guide, over this spot (one view for the
                // preview and full screen); this just reports where the preview window is.
                Box(Modifier.fillMaxSize().onGloballyPositioned { onPreviewBounds(it.boundsInRoot()) })
                androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onPreviewBounds(null) } }
                val overlay = when {
                    playingKey == null -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_press_ok_preview)
                    playbackError != null -> null // shown with its reason below
                    playbackBuffering -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_backup_order_loading)
                    else -> null
                }
                overlay?.let {
                    LiveText(it, modifier = Modifier.align(Alignment.Center), color = NuvioTheme.colors.TextSecondary, size = 14.sp)
                }
                playbackError?.let {
                    PlayerStatusMessage(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_reconnecting), it, modifier = Modifier.align(Alignment.Center), compact = true)
                }
                catchupTitle?.let {
                    LiveText(
                        androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_archive_label, it),
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
                        size = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
internal fun ProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    /** Overrides for when the bar sits on a solid highlight (otherwise it'd vanish into it). */
    color: Color? = null,
    trackColor: Color? = null
) {
    Box(
        modifier = modifier
            .width(260.dp)
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(trackColor ?: NuvioTheme.colors.Border)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction)
                .background(color ?: NuvioTheme.colors.Secondary)
        )
    }
}

// ==================================================================== rows

@Composable
private fun GuideRow(
    channel: LiveChannel,
    channelName: String,
    englishEvent: Boolean,
    programs: List<EpgProgram>,
    programTextMeasurer: androidx.compose.ui.text.TextMeasurer,
    settings: LiveTvSettings,
    rowHeight: Dp,
    channelColWidth: Dp,
    /** Digits in the longest channel number in this list: the number column is just that wide. */
    numberDigits: Int = 4,
    windowStart: Long,
    now: Long,
    isFavorite: Boolean,
    isPlaying: Boolean,
    focusColumn: GuideColumn?,
    focusedBlock: GuideBlock?,
    /** In Manage visibility: true = shown, false = hidden. Null otherwise. */
    visible: Boolean? = null,
    /** In Copy channels to a group: true = picked, false = not. Null otherwise. */
    picked: Boolean? = null,
    onToggleVisibility: (() -> Unit)? = null,
    /** Picked up to be moved with "Reorder channels". */
    moving: Boolean = false,
    /** "Reorder channels" is on: every channel shows the move marker. */
    reorderMode: Boolean = false,
    /** "Browse by channel name": this row's channel name has the highlight. */
    nameFocused: Boolean = false,
    /** Picture quality seen when this channel last played ("4K", "FHD", "HD", "SD"). */
    quality: String? = null,
    /** Start times of this channel's shows you've set a reminder for. */
    reminderStarts: Set<Long> = emptySet(),
    /** Being recorded: from when to when (shows in this span get a red REC dot). */
    recordingSpan: Pair<Long, Long>? = null,
    /** Start times of shows set to record (a red dot too). */
    scheduledStarts: Set<Long> = emptySet(),
    /** Width of the shows part of the row, measured once for the whole guide (null: measure here). */
    programAreaWidth: Dp? = null
) {
    val windowEnd = windowStart + guideWindowMs(settings)
    val cellShape = RoundedCornerShape(liveCorner())
    val modern = ModernLook.on
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .padding(vertical = 2.dp)
            .graphicsLayer { alpha = if (visible == false) 0.45f else 1f }
            .then(if (onToggleVisibility != null) Modifier.clickable(onClick = onToggleVisibility) else Modifier)
    ) {
        // Channel cell
        // The channel cell is never highlighted; the program under the cursor is.
        // …except while it's being moved with Reorder channels.
        val channelFocused = moving || nameFocused
        // The channel that's playing: a red outline around its channel cell (not the shows).
        // (A glow drawn behind the see-through cell showed as darker boxes inside it.)
        val playingMark = isPlaying && settings.markPlayingChannel && !reorderMode && !moving && !nameFocused
        // The channel picked up to move: its own color (gold), apart from the highlight.
        val cell = if (moving) LiveCellColors(NuvioTheme.colors.Rating, NuvioTheme.colors.Rating, Color.Black)
            else if (modern) com.nuvio.tv.livetv.modern.modernRowColors(nameFocused, isPlaying)
            else liveCellColors(focused = nameFocused, idle = guideSurface())
        Row(
            modifier = Modifier
                .width(channelColWidth)
                .fillMaxHeight()
                .padding(end = 6.dp)
                .glassTile(
                    cell.background,
                    // Modern: the playing channel is the grey row with a LIVE tag, not a red outline.
                    if (playingMark && !modern) NuvioTheme.colors.Error
                    else if (cell.border == Color.Transparent) (if (modern) Color.Transparent else GuideGlassEdge) else cell.border,
                    cellShape,
                    // Same as the group tiles: thin, and thicker only when highlighted (the red
                    // playing outline stays thick so it can still be seen).
                    edgeWidth = if (channelFocused || (playingMark && !modern)) 2.dp else 1.dp
                )
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (settings.detailedNames) {
                if (settings.showChannelLogos) {
                    ChannelLogo(channel.logo, backup = channel.logoBackup, size = gdp(26f))
                    Spacer(Modifier.width(10.dp))
                }
                val label = remember(channelName) { guideFeedLabel(channelName) }
                val subtitle = remember(label, settings.showChannelNumbers, channel.number) {
                    listOfNotNull(label.second, channel.number.takeIf { settings.showChannelNumbers }?.toString())
                        .joinToString("  ·  ")
                }
                Column(Modifier.weight(1f)) {
                    LiveText(label.first, color = cell.text, size = gsp(14f), weight = FontWeight.SemiBold,
                        lineHeight = gsp(17f), marquee = focusColumn != null || nameFocused || moving)
                    if (subtitle.isNotBlank()) {
                        LiveText(subtitle, color = cell.text.copy(alpha = 0.78f), size = gsp(12f),
                            lineHeight = gsp(15f))
                    }
                }
            } else {
                if (settings.showChannelNumbers) {
                    LiveText(
                        channel.number.toString(),
                        // Wide enough for this list's longest number, right-aligned so every number
                        // sits the same short distance from the logo regardless of digit count
                        // (previously left-aligned, which pushed short numbers like "7" away from
                        // the logo by the width of the group's longest number, e.g. "1205").
                        modifier = Modifier.width(gdp(9f * numberDigits + 4f)),
                        align = TextAlign.End,
                        color = if (channelFocused) cell.text else NuvioTheme.colors.TextSecondary,
                        size = gsp(14f),
                        weight = FontWeight.Medium
                    )
                    Spacer(Modifier.width(6.dp))
                }
                if (settings.showChannelLogos) {
                    ChannelLogo(channel.logo, backup = channel.logoBackup, size = (rowHeight - 12.dp).coerceAtLeast(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                if (settings.showChannelNames) {
                    val lines = if (settings.twoLineChannelNames) 2 else 1
                    LiveText(
                        channelName,
                        modifier = Modifier.weight(1f),
                        color = cell.text,
                        size = gsp(14f),
                        weight = if (isPlaying) FontWeight.Bold else FontWeight.Normal,
                        maxLines = lines,
                        lineHeight = if (lines > 1) gsp(16f) else androidx.compose.ui.unit.TextUnit.Unspecified,
                        marquee = lines == 1 && (focusColumn != null || nameFocused || moving)
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
            if (modern && playingMark) {
                com.nuvio.tv.livetv.modern.ModernLiveTag()
                Spacer(Modifier.width(6.dp))
            }
            // Quality badge, from the last time this channel played. (Not while managing
            // visibility, so the eye at the end always has room.)
            if (quality != null && !reorderMode && !moving && visible == null) {
                LiveText(
                    quality,
                    modifier = Modifier
                        .border(1.dp, if (channelFocused) cell.text else NuvioTheme.colors.TextTertiary, RoundedCornerShape(3.dp))
                        .padding(horizontal = 3.dp),
                    color = if (channelFocused) cell.text else NuvioTheme.colors.TextSecondary,
                    size = gsp(9f),
                    weight = FontWeight.Bold
                )
                Spacer(Modifier.width(4.dp))
            }
            // Catch-up available on this channel (not while managing visibility, like quality).
            if (channel.catchup != null && !reorderMode && !moving && visible == null) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_catch_up),
                    tint = if (channelFocused) cell.text else NuvioTheme.colors.TextSecondary,
                    modifier = Modifier.size(gdp(14f))
                )
                Spacer(Modifier.width(3.dp))
            }
            if (isFavorite && !reorderMode && !moving) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = null,
                    tint = NuvioTheme.colors.Rating,
                    modifier = Modifier.size(gdp(14f))
                )
            }
            // Reordering: every channel shows the up/down marker; the one picked up in its color.
            if (reorderMode || moving) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.SwapVert,
                    contentDescription = androidx.compose.ui.res.stringResource(if (moving) com.nuvio.tv.R.string.iptv_settings_moving else com.nuvio.tv.R.string.iptv_guide_can_be_moved),
                    tint = if (moving || nameFocused) cell.text else NuvioTheme.colors.TextSecondary,
                    modifier = Modifier.size(gdp(18f))
                )
            }
            // Copy channels to a group: a tick on the channels picked.
            if (picked == true) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_picked),
                    tint = if (channelFocused || nameFocused) cell.text else NuvioTheme.colors.Secondary,
                    modifier = Modifier.size(gdp(16f))
                )
            }
            // Manage visibility: an eye for shown channels, a crossed-out eye for hidden ones.
            if (visible != null) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = if (visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = androidx.compose.ui.res.stringResource(if (visible) com.nuvio.tv.R.string.iptv_guide_shown else com.nuvio.tv.R.string.iptv_guide_hidden),
                    // On the highlight, the highlight's text color (the accent color vanished on it).
                    tint = when {
                        channelFocused || nameFocused -> cell.text.copy(alpha = if (visible) 1f else 0.6f)
                        visible -> NuvioTheme.colors.Secondary
                        else -> NuvioTheme.colors.TextTertiary
                    },
                    modifier = Modifier.size(gdp(18f))
                )
            }
        }

        // Program blocks
        ProgramArea(programAreaWidth, Modifier.weight(1f).fillMaxHeight()) { totalW ->
            fun xOf(t: Long): Dp = totalW * ((t.coerceIn(windowStart, windowEnd) - windowStart) / guideWindowMs(settings).toFloat())

            // Worked out once per change of shows or time window, not on every redraw.
            val laid = remember(programs, windowStart, windowEnd) { layOutRow(programs, windowStart, windowEnd) }
            val visible = laid.visible
            // Highlighted in the program column: the whole empty row lights up, keeping its text
            // (in bold), instead of a small half-hour "No information" block.
            // (Also while the highlight is on the channel itself: a show lights up then too, and
            // the empty row showed a half-hour "No information" block instead.)
            val emptyRowFocused = visible.isEmpty() && focusColumn != null
            if (visible.isEmpty()) {
                val emptyColors = liveCellColors(
                    focused = emptyRowFocused,
                    idle = guideSurface().copy(alpha = 0.55f)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 3.dp)
                        .clip(cellShape)
                        .background(emptyColors.background)
                        .border(2.dp, if (emptyColors.border == Color.Transparent) Color.White.copy(alpha = 0.09f) else emptyColors.border, cellShape)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    androidx.compose.material3.Text(
                        // The channel's name, so you can see what the row is (24/7 channels'
                        // names also say what's on). Dim and italic: nothing's actually listed.
                        text = channelName,
                        color = if (emptyRowFocused) emptyColors.text else NuvioTheme.colors.TextTertiary,
                        fontSize = gsp(14f),
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        fontWeight = if (emptyRowFocused) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
            // Every show (and gap) but the highlighted one is painted in one go (see GuideRowStrip);
            // the highlighted show stays a full block, so its title can scroll.
            val gapFill = guideSurface().copy(alpha = 0.55f)
            val idleFill = guideSurface()
            val strip = ArrayList<StripItem>()
            val noInfoText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_information)
            if (visible.isNotEmpty()) {
                // Gaps in a channel's listings (nothing listed for a while, then shows again).
                laid.gaps.forEach { (from, to) ->
                    val gx = xOf(from)
                    val gw = xOf(to) - gx
                    if (gw > 4.dp) strip += StripItem(
                        x = gx, width = gw,
                        // Something is on; the guide just doesn't say what.
                        title = if (gw > 90.dp) noInfoText else "",
                        subtitle = null,
                        fill = gapFill, edge = Color.White.copy(alpha = 0.09f),
                        text = NuvioTheme.colors.TextTertiary, italic = true
                    )
                }
            }
            var focusedShow: (@Composable () -> Unit)? = null
            visible.forEach { p ->
                val x = xOf(p.startMs)
                val w = (xOf(p.stopMs) - x).coerceAtLeast(2.dp)
                val schedule = p.channelNameSchedule
                val live = schedule == null && now >= p.startMs && now < p.stopMs
                val past = p.stopMs <= now
                val isFocused = focusColumn != null && focusedBlock?.program == p
                val marks = titleMarks(p.titleForGuide(englishEvent))
                // A listing with no real show ("No information", "Programming", …) shows the
                // translated placeholder; the stored title stays English so the
                // placeholder checks keep matching it.
                val shownTitle = if (LiveTvRepository.isPlaceholderTitle(marks.title)) noInfoText else marks.title
                val subtitle = when {
                    schedule != null -> channelNameScheduleLabel(schedule)
                    settings.showProgramTimes && w > 64.dp -> formatRange(p.startMs, p.stopMs, settings.use24HourClock)
                    else -> null
                }
                val episode = p.episode?.takeIf { settings.showEpisodeNumbers && it.length <= 12 }
                val reminder = schedule == null && p.startMs in reminderStarts
                val recording = schedule == null && ((recordingSpan != null && p.stopMs > recordingSpan.first && p.startMs < recordingSpan.second) ||
                    p.startMs in scheduledStarts)
                val catchup = schedule == null && past && channel.catchup != null
                if (isFocused) {
                    val colors = liveCellColors(
                        focused = true,
                        idle = idleFill,
                        idleText = if (past) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary
                    )
                    focusedShow = {
                        ProgramBlock(
                            title = shownTitle,
                            // "Show times in the guide": start and end under the title.
                            subtitle = subtitle,
                            x = x, width = w,
                            colors = colors,
                            focused = true,
                            progress = if (live) p.progress(now) else null,
                            continuesLeft = p.startMs < windowStart,
                            liveTag = schedule == null && marks.live && !past,
                            newTag = schedule == null && marks.isNew,
                            episode = episode,
                            reminder = reminder,
                            recording = recording,
                            catchup = catchup
                        )
                    }
                } else {
                    strip += StripItem(
                        x = x, width = w,
                        title = (if (p.startMs < windowStart) "‹ " else "") + shownTitle,
                        subtitle = subtitle,
                        // One color for every show (the progress bar already marks what's on now).
                        fill = idleFill, edge = GuideGlassEdge,
                        text = if (past) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary,
                        progress = if (live) p.progress(now) else null,
                        liveTag = schedule == null && marks.live && !past,
                        newTag = schedule == null && marks.isNew,
                        episode = episode,
                        reminder = reminder,
                        catchup = catchup,
                        recording = recording
                    )
                }
            }
            if (strip.isNotEmpty()) GuideRowStrip(
                strip, programTextMeasurer, titleSize = gsp(14f), smallSize = gsp(12f),
                dotSize = gdp(9f), iconSize = gdp(13f)
            )
            focusedShow?.invoke()
            // Highlight for an empty slot under the cursor.
            if (focusColumn != null && focusedBlock != null && focusedBlock.program == null && !emptyRowFocused) {
                val x = xOf(focusedBlock.startMs)
                val w = (xOf(focusedBlock.stopMs) - x).coerceAtLeast(2.dp)
                ProgramBlock(
                    title = noInfoText, subtitle = null, x = x, width = w,
                    colors = liveCellColors(focused = true, idle = guideSurface()),
                    focused = true, progress = null, continuesLeft = false
                )
            }
        }
    }
}

/** A row's shows inside the time window, and the gaps between them (nothing listed). */
private class RowLayout(val visible: List<EpgProgram>, val gaps: List<Pair<Long, Long>>)

private fun layOutRow(programs: List<EpgProgram>, windowStart: Long, windowEnd: Long): RowLayout {
    val visible = programs.filter { it.stopMs > windowStart && it.startMs < windowEnd }
    if (visible.isEmpty()) return RowLayout(visible, emptyList())
    val gaps = ArrayList<Pair<Long, Long>>()
    var cursor = windowStart
    for (p in visible.sortedBy { it.startMs }) {
        if (p.startMs - cursor > 60_000L) gaps += cursor to p.startMs
        cursor = maxOf(cursor, p.stopMs)
    }
    if (windowEnd - cursor > 60_000L) gaps += cursor to windowEnd
    return RowLayout(visible, gaps)
}

/**
 * The shows part of a guide row. The guide measures its width once and hands it to every row;
 * measuring inside each row (BoxWithConstraints) costs an extra layout pass per row, which made
 * scrolling the guide heavier on slower boxes. Measured here only until the guide's width is known.
 */
@Composable
private fun ProgramArea(width: Dp?, modifier: Modifier, content: @Composable androidx.compose.foundation.layout.BoxScope.(Dp) -> Unit) {
    if (width != null && width > 0.dp) Box(modifier) { content(width) }
    else BoxWithConstraints(modifier) { content(maxWidth) }
}

@Composable
private fun ProgramBlock(
    title: String,
    subtitle: String?,
    x: Dp,
    width: Dp,
    colors: LiveCellColors,
    focused: Boolean,
    progress: Float?,
    continuesLeft: Boolean,
    /** On live (sports, events): a red LIVE tag before the title. */
    liveTag: Boolean = false,
    /** A new episode: a NEW tag after the title. */
    newTag: Boolean = false,
    /** Short episode number ("S2 E14"), shown after the title when there's room. */
    episode: String? = null,
    /** You've set a reminder for it: a bell. */
    reminder: Boolean = false,
    /** Already shown, and the channel has catch-up: a replay symbol. */
    catchup: Boolean = false,
    /** Being recorded: a red dot before the title. */
    recording: Boolean = false
) {
    val shape = RoundedCornerShape(liveCorner())
    Box(
        modifier = Modifier
            .offset(x = x)
            .width(width)
            .fillMaxHeight()
            .padding(horizontal = 3.dp)
            // A soft glass edge on every tile (not focused ones only), to match the bar and header.
            .glassTile(colors.background, if (colors.border == Color.Transparent) GuideGlassEdge else colors.border, shape, clipChildren = progress != null)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (recording && width > 40.dp) {
                    Box(Modifier.size(gdp(9f)).clip(RoundedCornerShape(50)).background(LIVE_RED))
                    Spacer(Modifier.width(6.dp))
                }
                if (liveTag && width > 90.dp) {
                    LiveTag(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.home_hero_live), LIVE_RED, Color.White)
                    Spacer(Modifier.width(6.dp))
                }
                // The focused program scrolls when its title doesn't fit, like TiviMate.
                LiveText(
                    (if (continuesLeft) "‹ " else "") + title,
                    modifier = Modifier.weight(1f, fill = false),
                    color = colors.text,
                    size = gsp(14f),
                    marquee = focused
                )
                // Extras only where there's room, so short shows keep their title.
                if (width > 150.dp) {
                    episode?.let {
                        Spacer(Modifier.width(6.dp))
                        LiveText(it, color = colors.text.copy(alpha = 0.6f), size = gsp(12f))
                    }
                    if (newTag) {
                        Spacer(Modifier.width(6.dp))
                        LiveTag(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_panel_new), NuvioTheme.colors.Secondary, NuvioTheme.colors.OnSecondary)
                    }
                }
                if (reminder && width > 60.dp) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.Notifications, contentDescription = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_reminder_set), tint = colors.text, modifier = Modifier.size(gdp(13f)))
                }
                if (catchup && width > 60.dp) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.History, contentDescription = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_catch_up), tint = colors.text.copy(alpha = 0.8f), modifier = Modifier.size(gdp(13f)))
                }
            }
            subtitle?.let {
                LiveText(
                    it,
                    modifier = Modifier.fillMaxWidth(),
                    // Dimmer than the title, so the times sit back; a little brighter on the
                    // highlighted show so they stay readable on a solid highlight.
                    color = colors.text.copy(alpha = if (focused) 0.6f else 0.42f),
                    size = gsp(12f),
                    marquee = focused
                )
            }
        }
        progress?.let {
            // Inside the outline (which is 2 dp wide), not over it; the bottom corners follow the tile's.
            val inner = (liveCorner() - 2.dp).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 2.dp, end = 2.dp, bottom = 2.dp)
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(bottomStart = inner, bottomEnd = inner))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(it)
                        .fillMaxHeight()
                        .background(NuvioTheme.colors.Secondary.copy(alpha = 0.9f))
                )
            }
        }
    }
}

@Composable
private fun EmptyGuideMessage(title: String, body: String?, action: String?) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        LiveText(title, size = 22.sp, weight = FontWeight.SemiBold)
        body?.let {
            Spacer(Modifier.height(8.dp))
            LiveText(it, color = NuvioTheme.colors.TextSecondary, maxLines = 3)
        }
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            LiveText(action, color = NuvioTheme.colors.Secondary, weight = FontWeight.SemiBold)
        }
    }
}

// ==================================================================== group panel

@Composable
private fun GroupColumn(
    width: Dp,
    groups: List<ChannelGroup>,
    selectedId: String,
    showCounts: Boolean,
    listState: androidx.compose.foundation.lazy.LazyListState,
    focusRequester: FocusRequester,
    onFocusGroup: (ChannelGroup) -> Unit,
    onSelect: (ChannelGroup) -> Unit,
    onGroupMenu: (ChannelGroup) -> Unit,
    onRight: () -> Unit,
    /** Lets the info bar's buttons send Down to the Search button. */
    searchFocusRequester: FocusRequester? = null,
    playlistNames: Map<String, String> = emptyMap(),
    collapsed: Set<String> = emptySet(),
    onToggleCollapse: (String) -> Unit = {},
    /** Playlists whose heading has a menu when OK is held. */
    menuPlaylists: Set<String> = emptySet(),
    onPlaylistMenu: (String) -> Unit = {},
    reorderingId: String? = null,
    /** Reorder groups is open (with or without a group in hand). */
    reorderMode: Boolean = reorderingId != null,
    /** With no group in hand: the group to keep highlighted (after a move to the top or bottom). */
    reorderFocusId: String? = null,
    onReorderOk: (String) -> Unit = {},
    onReorderTick: (String) -> Unit = {},
    /** Left (true) / Right (false): to the top / bottom; the highlighted group's id. */
    onReorderEnds: (Boolean, String?) -> Unit = { _, _ -> },
    onReorderMove: (Int) -> Unit = {},
    onReorderDone: () -> Unit = {},
    /** Non-null while managing group visibility: the groups set to hidden. */
    hiddenPending: Set<String>? = null,
    /** With several playlists, show each playlist's groups under its own heading (setting). */
    showPlaylistHeadings: Boolean = false,
    onToggleGroupVisible: (String) -> Unit = {},
    onHideAllGroups: () -> Unit = {},
    onShowAllGroups: () -> Unit = {},
    onVisibilityDone: () -> Unit = {},
    savingVisibility: Boolean = false,
    /** Managing visibility: the group the highlight is on. */
    onVisibilityFocus: (String) -> Unit = {},
    /** Put the highlight on this group, scrolled into view first (the number makes each ask new). */
    jumpTo: Pair<String, Int>? = null,
    /** Done with [jumpTo] (so opening the list later doesn't jump again). */
    onJumped: () -> Unit = {},
    /** Height of a group tile: the same as a channel tile, so the two lists line up. */
    tileHeight: Dp = 32.dp
) {
    var focusedGroupId by remember { mutableStateOf<String?>(null) }
    // The row (group id, or "header:<playlist>") that has focus, and whether Search has it.
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var searchFocused by remember { mutableStateOf(false) }
    val stepping = remember { BooleanArray(1) }
    val stepScope = rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // The rows of the list below, in order (what Up / Down step through).
    val listed = groups.filter { it.id != ChannelGroup.SEARCH }
    // Favorite groups sit at the top, outside their playlist's heading.
    val sources = listed.mapNotNull { it.section }.distinct()
    val sectioned = showPlaylistHeadings && !reorderMode && hiddenPending == null && listed.mapNotNull { it.sourceId }.distinct().size > 1
    val rowKeys: List<String> = if (!sectioned) listed.map { it.id } else buildList {
        listed.filter { it.section == null }.forEach { add(it.id) }
        sources.forEach { src ->
            add("header:$src")
            if (src !in collapsed) listed.filter { it.section == src }.forEach { add(it.id) }
        }
    }
    val hasSearch = searchFocusRequester != null && groups.any { it.id == ChannelGroup.SEARCH }
    // One focus requester per row, so the row number below can put the highlight on any row.
    val rowRequesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester = rowRequesters.getOrPut(key) { FocusRequester() }
    val currentRowKeys = androidx.compose.runtime.rememberUpdatedState(rowKeys)
    LaunchedEffect(jumpTo) {
        val id = jumpTo?.first ?: return@LaunchedEffect
        delay(80) // a menu or question closing hands the focus back first
        val at = currentRowKeys.value.indexOf(id)
        if (at < 0) runCatching { focusRequester.requestFocus() }
        else {
            val layout = listState.layoutInfo
            val fullyVisible = layout.visibleItemsInfo.any {
                it.key == id && it.offset >= layout.viewportStartOffset && it.offset + it.size <= layout.viewportEndOffset
            }
            if (!fullyVisible) listState.scrollToItem((at - 3).coerceAtLeast(0))
            if (!requesterFor(id).requestFocusAfterFrames()) focusRequester.requestFocusAfterFrames()
        }
        // Last: clearing it ends this effect.
        onJumped()
    }
    /**
     * Up / Down through the groups, exactly the way the channel list does it (`moveRow`): the
     * list keeps its own row number, one press moves it one row, the list is moved by whole rows
     * only when that row isn't wholly on screen (`ensureRowVisible`), and the highlight is then
     * put on that row. At the end of the list it simply stops. Up from the first group goes to
     * Search; a held Up stops on Search and goes no further until pressed again.
     */
    fun stepGroup(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val down = e.key == Key.DirectionDown
        if (searchFocused) return if (down) false else e.nativeKeyEvent.repeatCount > 0
        val at = focusedKey?.let { rowKeys.indexOf(it) } ?: -1
        if (at < 0) return false
        val to = at + if (down) 1 else -1
        if (to < 0) return false // the first group: Up goes on to Search
        if (to > rowKeys.lastIndex) return true // the end of the list
        if (stepping[0]) return true
        val dir = if (down) androidx.compose.ui.focus.FocusDirection.Down else androidx.compose.ui.focus.FocusDirection.Up
        fun focusRow() {
            if (!requesterFor(rowKeys[to]).tryRequestFocus()) focusManager.moveFocus(dir)
        }
        val info = listState.layoutInfo
        val full = info.visibleItemsInfo.filter { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
        val first = full.firstOrNull()?.index
        val last = full.lastOrNull()?.index
        // The row number moves at once, so a quick second press carries on from here.
        focusedKey = rowKeys[to]
        if (first != null && last != null && to in first..last) {
            focusRow() // wholly on screen already: just the highlight moves, nothing scrolls
            return true
        }
        stepping[0] = true
        stepScope.launch {
            try {
                if (first == null || last == null || to < first) listState.scrollToItem(to)
                else listState.scrollToItem((to - (last - first)).coerceAtLeast(0))
                androidx.compose.runtime.withFrameNanos { }
                focusRow()
            } finally {
                stepping[0] = false
            }
        }
        return true
    }
    // OK held down in Reorder groups (a tick, not a pick): its release is swallowed.
    var okHeld by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(width)
            .padding(end = 8.dp, bottom = 12.dp)
            .onPreviewKeyEvent { e ->
                if (hiddenPending != null) {
                    if (savingVisibility) return@onPreviewKeyEvent true
                    // Manage visibility: OK toggles, Left hides all, Right shows all, Back saves.
                    val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    return@onPreviewKeyEvent when {
                        isOk && e.type == KeyEventType.KeyUp -> { focusedGroupId?.let(onToggleGroupVisible); true }
                        isOk -> true
                        e.key == Key.Back -> {
                            if (e.type == KeyEventType.KeyUp) onVisibilityDone()
                            true
                        }
                        e.type != KeyEventType.KeyDown -> e.key == Key.DirectionLeft || e.key == Key.DirectionRight
                        e.key == Key.DirectionLeft -> { onHideAllGroups(); true }
                        e.key == Key.DirectionRight -> { onShowAllGroups(); true }
                        e.key == Key.DirectionUp || e.key == Key.DirectionDown -> stepGroup(e)
                        else -> false
                    }
                }
                if (reorderMode) {
                    // Reorder groups. A group in hand: Up/Down move it. Otherwise Up/Down choose.
                    // Left / Right: to the top / bottom. OK: pick up / put down. Hold OK: tick
                    // several to move together. Back: save.
                    val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    if (isOk) {
                        if (e.type == KeyEventType.KeyDown) {
                            if (e.nativeKeyEvent.repeatCount == 1) { okHeld = true; focusedGroupId?.let(onReorderTick) }
                        } else if (e.type == KeyEventType.KeyUp) {
                            if (!okHeld) (reorderingId ?: focusedGroupId)?.let(onReorderOk)
                            okHeld = false
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (e.type == KeyEventType.KeyDown) when (e.key) {
                        Key.DirectionUp -> if (reorderingId != null) { onReorderMove(-1); return@onPreviewKeyEvent true } else return@onPreviewKeyEvent stepGroup(e)
                        Key.DirectionDown -> if (reorderingId != null) { onReorderMove(1); return@onPreviewKeyEvent true } else return@onPreviewKeyEvent stepGroup(e)
                        Key.DirectionLeft -> { onReorderEnds(true, focusedGroupId); return@onPreviewKeyEvent true }
                        Key.DirectionRight -> { onReorderEnds(false, focusedGroupId); return@onPreviewKeyEvent true }
                        Key.Back -> { onReorderDone(); return@onPreviewKeyEvent true }
                        else -> Unit
                    }
                    return@onPreviewKeyEvent e.key == Key.Back || e.key == Key.DirectionLeft || e.key == Key.DirectionRight ||
                        (reorderingId != null && (e.key == Key.DirectionUp || e.key == Key.DirectionDown))
                }
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) {
                    onRight(); true
                } else if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionUp || e.key == Key.DirectionDown)) {
                    stepGroup(e)
                } else false
            }
            // Left from a group further down: back up to Search at the top (one more Left opens
            // Nuvio's menu, as before).
            .leftJumpsToTop(
                atTop = { searchFocused || (!hasSearch && focusedKey == rowKeys.firstOrNull()) },
                toTop = {
                    stepScope.launch {
                        runCatching { listState.scrollToItem(0) }
                        androidx.compose.runtime.withFrameNanos { }
                        val toSearch = hasSearch && searchFocusRequester?.tryRequestFocus() == true
                        if (!toSearch) rowKeys.firstOrNull()?.let { k ->
                            focusedKey = k
                            runCatching { requesterFor(k).requestFocus() }
                        }
                    }
                }
            )
    ) {
        // Search sits above the groups (it opens Nuvio's search), in the row beside the timeline.
        groups.firstOrNull { it.id == ChannelGroup.SEARCH }?.let { searchGroup ->
            GroupSearchButton(
                modifier = Modifier.padding(bottom = 4.dp).then(if (searchFocusRequester != null) Modifier.focusRequester(searchFocusRequester) else Modifier),
                onFocusChange = { searchFocused = it },
                onClick = { onSelect(searchGroup) }
            )
        }
        // With more than one playlist, each playlist's groups sit under its own heading,
        // which folds away when selected. (Not while reordering: that's one plain list.)
        // The app's own scrolling for a highlighted item (it slides the list so the highlight
        // sits part-way down the screen) is switched off here: it moved the group list by part
        // of a row on every press, half-hiding tiles and putting them out of line with the
        // channels. The list is moved only by `stepGroup` / the code above, in whole rows,
        // exactly like the channel list.
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoBringIntoView
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Each channel row has 2dp above its tile: the same here, so the lines run straight across.
            verticalArrangement = Arrangement.spacedBy(4.dp),
            // Room for one more row at the end, so the list can always line up with the channels.
            contentPadding = PaddingValues(top = 2.dp, bottom = 2.dp + tileHeight + 4.dp)
        ) {
            fun groupItem(g: ChannelGroup) {
                item(key = g.id) {
                    val selected = g.id == selectedId
                    val moving = g.id == reorderingId
                    val requester = when {
                        reorderingId != null -> moving
                        reorderMode -> g.id == (reorderFocusId ?: selectedId)
                        hiddenPending != null ->
                            g.id == (if (groups.any { it.id == selectedId }) selectedId else groups.firstOrNull()?.id)
                        else -> selected
                    }
                    GroupItem(
                        tileHeight = tileHeight,
                        group = g,
                        selected = selected || moving,
                        showCount = showCounts,
                        moving = moving,
                        visible = hiddenPending?.let { g.id !in it },
                        modifier = Modifier.focusRequester(requesterFor(g.id))
                            .then(if (requester) Modifier.focusRequester(focusRequester) else Modifier),
                        onFocused = {
                            focusedGroupId = g.id
                            focusedKey = g.id
                            if (hiddenPending != null) onVisibilityFocus(g.id)
                            if (!reorderMode && hiddenPending == null) onFocusGroup(g)
                        },
                        onClick = { if (hiddenPending != null) onToggleGroupVisible(g.id) else onSelect(g) },
                        // Recently Watched has its own long-press menu (clear the list).
                        onLongClick = if (g.special && g.id != ChannelGroup.RECENT) null else ({ onGroupMenu(g) })
                    )
                }
            }
            if (!sectioned) {
                listed.forEach { groupItem(it) }
            } else {
                listed.filter { it.section == null }.forEach { groupItem(it) }
                sources.forEach { src ->
                    val inSource = listed.filter { it.section == src }
                    val isCollapsed = src in collapsed
                    item(key = "header:$src") {
                        PlaylistHeader(
                            name = playlistNames[src] ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_playlist),
                            groupCount = inSource.size,
                            collapsed = isCollapsed,
                            // Folded, but its group is the one showing: keep a way back to it.
                            containsSelected = inSource.any { it.id == selectedId },
                            onFocused = { focusedKey = "header:$src" },
                            focusRequester = requesterFor("header:$src"),
                            onClick = { onToggleCollapse(src) },
                            onLongClick = if (src in menuPlaylists) ({ onPlaylistMenu(src) }) else null
                        )
                    }
                    if (!isCollapsed) inSource.forEach { groupItem(it) }
                }
            }
        }
        }
    }
}

/** Never scrolls a list to show the highlighted item; the list's own code does that, in whole rows. */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private object NoBringIntoView : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * Where a group sits in the group list, counted the way [GroupColumn] lays it out: with
 * playlist headings (and more than one playlist), each heading is a row of its own and a folded
 * playlist's groups aren't listed.
 */
private fun groupListIndex(groups: List<ChannelGroup>, id: String, headings: Boolean, collapsed: Set<String>): Int {
    val listed = groups.filter { it.id != ChannelGroup.SEARCH }
    val sources = listed.mapNotNull { it.section }.distinct()
    if (!headings || listed.mapNotNull { it.sourceId }.distinct().size <= 1) return listed.indexOfFirst { it.id == id }
    var i = 0
    for (g in listed) if (g.section == null) { if (g.id == id) return i; i++ }
    for (src in sources) {
        i++ // the playlist's heading
        if (src in collapsed) continue
        for (g in listed) if (g.section == src) { if (g.id == id) return i; i++ }
    }
    return -1
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PlaylistHeader(
    name: String,
    groupCount: Int,
    collapsed: Boolean,
    containsSelected: Boolean,
    onFocused: () -> Unit = {},
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val colors = liveCellColors(focused = focused, idle = Color.Transparent, idleText = NuvioTheme.colors.Secondary)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .height(32.dp)
            .clip(shape)
            .background(colors.background)
            .border(2.dp, colors.border, shape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiveText(if (collapsed) "▸" else "▾", color = colors.text, size = gsp(13f), modifier = Modifier.width(16.dp))
        LiveText(
            name.uppercase(),
            color = colors.text,
            size = gsp(12f),
            weight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            marquee = focused
        )
        LiveText(
            if (collapsed && containsSelected) "•" else "$groupCount",
            color = if (focused) colors.text else NuvioTheme.colors.TextTertiary,
            size = gsp(11f)
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GroupSearchButton(modifier: Modifier, onFocusChange: (Boolean) -> Unit = {}, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(liveCorner())
    val colors = liveCellColors(focused = focused, idle = guideSurface(), idleText = NuvioTheme.colors.TextPrimary)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(gdp(30f))
            .clip(shape)
            .background(colors.background)
            .border(if (focused) 2.dp else 1.dp, if (focused) colors.border else NuvioTheme.colors.Border, shape)
            .onFocusChanged { focused = it.isFocused; onFocusChange(it.isFocused) }
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = colors.text, modifier = Modifier.size(gdp(16f)))
        Spacer(Modifier.width(8.dp))
        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nav_search), color = colors.text, size = gsp(13f), weight = FontWeight.Medium)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GroupItem(
    tileHeight: Dp = 32.dp,
    group: ChannelGroup,
    selected: Boolean,
    showCount: Boolean,
    moving: Boolean = false,
    visible: Boolean? = null,
    modifier: Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
) {
    var focused by remember { mutableStateOf(false) }
    val modern = ModernLook.on
    // Modern Interface: a pill; the group on screen is a plain grey (no outline), the focused one
    // uses the theme's focus look.
    val shape = if (modern) RoundedCornerShape(50) else RoundedCornerShape(liveCorner())
    // Tiles like the channel rows; the group on screen is tinted, with a thin accent outline.
    val colors = if (modern) com.nuvio.tv.livetv.modern.modernRowColors(focused, selected) else liveCellColors(
        focused = focused,
        idle = if (selected) NuvioTheme.colors.FocusBackground else guideSurface(),
        idleText = if (selected) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary
    )
    val flagCode = com.nuvio.tv.livetv.modern.modernGroupFlag(group.title, group.special)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(tileHeight)
            .clip(shape)
            .background(colors.background)
            .then(
                if (modern) {
                    if (focused) Modifier.border(2.dp, colors.border, shape) else Modifier
                } else Modifier.border(
                    if (focused) 2.dp else 1.dp,
                    when {
                        focused -> colors.border
                        selected -> NuvioTheme.colors.Secondary.copy(alpha = 0.8f)
                        else -> GuideGlassEdge
                    },
                    shape
                )
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(end = if (modern) 12.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.width(if (modern) 10.dp else 12.dp))
        if (flagCode != null) {
            com.nuvio.tv.livetv.modern.ModernFlag(flagCode, gdp(18f))
            Spacer(Modifier.width(8.dp))
        }
        LiveText(
            group.title,
            modifier = Modifier.weight(1f),
            color = colors.text,
            size = gsp(if (modern) 13f else 14f),
            weight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            marquee = focused
        )
        if (visible != null) {
            Icon(
                imageVector = if (visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                contentDescription = androidx.compose.ui.res.stringResource(if (visible) com.nuvio.tv.R.string.iptv_guide_shown else com.nuvio.tv.R.string.iptv_guide_hidden),
                tint = when {
                    focused -> colors.text.copy(alpha = if (visible) 1f else 0.6f)
                    visible -> NuvioTheme.colors.Secondary
                    else -> NuvioTheme.colors.TextTertiary
                },
                modifier = Modifier.size(gdp(16f))
            )
        } else if (group.locked) {
            Icon(Icons.Default.Lock, contentDescription = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_locked), tint = focusedSecondaryTextColor(focused), modifier = Modifier.size(gdp(14f)))
        } else if (moving) {
            LiveText("⇅", color = colors.text, size = gsp(16f), weight = FontWeight.Bold)
        } else {
            // A favorite group's star, beside its count.
            if (group.favorite) {
                Icon(
                    Icons.Default.Star, contentDescription = null,
                    tint = if (focused) colors.text else NuvioTheme.colors.Secondary,
                    modifier = Modifier.size(gdp(14f))
                )
            }
            if (showCount && group.id != ChannelGroup.SEARCH) {
                if (group.favorite) Spacer(Modifier.width(6.dp))
                LiveText(group.count.toString(), color = focusedSecondaryTextColor(focused), size = gsp(12f))
            }
        }
    }
}

// ==================================================================== dialogs

@Composable
private fun ChannelContextMenu(
    target: MenuTarget,
    /** Copies grouped into this station (Group duplicate channels); 2+ offers Choose stream. */
    streamCount: Int = 0,
    onChooseStream: () -> Unit = {},
    channelName: String,
    englishEvent: Boolean,
    isFavorite: Boolean,
    inFavoritesGroup: Boolean,
    inRecentGroup: Boolean = false,
    onRemoveRecent: () -> Unit = {},
    now: Long,
    onDismiss: () -> Unit,
    onWatch: () -> Unit,
    onCatchup: (EpgProgram) -> Unit,
    onToggleFavorite: () -> Unit,
    onMoveFavorite: (Int) -> Unit,
    customGroupId: String?,
    onMoveInGroup: (String, Int) -> Unit,
    onRemoveFromGroup: (String) -> Unit,
    onRename: () -> Unit,
    onChangeEpg: () -> Unit,
    onChangeLogo: () -> Unit,
    onRenumber: () -> Unit,
    onHide: () -> Unit,
    canReorder: Boolean,
    onReorder: () -> Unit,
    onCopy: () -> Unit,
    /** Copy several channels of this group to another group at once. */
    onCopyMany: () -> Unit,
    isCopyHere: Boolean,
    onRemoveCopy: () -> Unit,
    onManageVisibility: () -> Unit,
    /** Pick favorites in this group (several at once). */
    onPickFavorites: () -> Unit,
    onHideGroup: () -> Unit,
    onProgramInfo: () -> Unit,
    /** Back from Program info: open with Program info highlighted. */
    focusProgramInfo: Boolean = false,
    streamProgram: EpgProgram?,
    onFindInNuvio: (EpgProgram) -> Unit,
    /** Fix match for the show (wrong poster or title); null when it isn't offered (sports). */
    onFixMatch: ((EpgProgram) -> Unit)? = null,
    reminderSet: Boolean = false,
    onRemind: (EpgProgram) -> Unit = {},
    /** "Record" / "Cancel recording" / "Stop recording" / "Save to Recordings", or null. */
    @androidx.annotation.StringRes recordLabel: Int? = null,
    onRecord: (EpgProgram) -> Unit = {},
    /** "Record series" / "Stop recording series", or null. */
    @androidx.annotation.StringRes seriesLabel: Int? = null,
    onSeries: (EpgProgram) -> Unit = {},
    /** "Record new episodes only" (offered next to "Record series"). */
    onSeriesNew: (EpgProgram) -> Unit = {},
    /** The show on now can be restarted (catch-up channel). */
    canRestart: Boolean = false,
    restartLabel: String? = null,
    onRestart: () -> Unit = {},
    /** Record a time you pick (channels with no listings: PPV events…). */
    onScheduleRecording: () -> Unit = {},
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    onGuideDisplay: () -> Unit,
    onSettings: () -> Unit
) {
    val first = remember { FocusRequester() }
    val infoItem = remember { FocusRequester() }
    val menuContext = androidx.compose.ui.platform.LocalContext.current
    val ch = target.channel
    val program = target.block?.program
    val generated = program?.channelNameSchedule != null
    val canCatchup = program != null && program.stopMs <= now && CatchupUrlBuilder.isAvailable(ch, program, now)
    // The Calendar's bell: follow this show, or put this movie's airing on the Calendar.
    val bell = if (generated) null else com.nuvio.tv.livetv.calendar.rememberLiveBell(program ?: streamProgram, ch)
    LiveDialog(onDismiss = onDismiss, width = 460.dp) {
        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_channel_title, ch.number, channelName), size = 20.sp, weight = FontWeight.Bold)
        LiveText(ch.group, color = NuvioTheme.colors.TextSecondary, size = 13.sp)
        Spacer(Modifier.height(14.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item { MenuHeader(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_watch), first = true) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_watch_full_screen), Modifier.focusRequester(first), onWatch) }
            if (streamCount > 1) item {
                MenuItem(
                    androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_choose_stream) + " · " +
                        androidx.compose.ui.res.pluralStringResource(com.nuvio.tv.R.plurals.iptv_grouped_stream_count, streamCount, streamCount),
                    onClick = onChooseStream
                )
            }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_gear_add_to_multiview), onClick = { com.nuvio.tv.livetv.multiview.MultiviewQueue.addAndAnnounce(menuContext, ch.key); onDismiss() }) }
            // On now, with catch-up or a recording running: start it over (right under Watch).
            if (!generated && canRestart && (program == null || (now >= program.startMs && now < program.stopMs))) item {
                MenuItem(restartLabel ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_watch_from_beginning), onClick = onRestart)
            }
            if (canCatchup) item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_play_from_archive_title, titleMarks(program!!.titleForGuide(englishEvent)).title), onClick = { onCatchup(program!!) }) }
            if (program != null || streamProgram != null) {
                item { MenuHeader(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_this_show)) }
                if (program != null) item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_program_info), Modifier.focusRequester(infoItem), onClick = onProgramInfo) }
                if (bell != null) item { MenuItem(bell.label, onClick = { bell.toggle(); onDismiss() }) }
                if (streamProgram != null) {
                    item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_find_stream_title, titleMarks(streamProgram.titleForGuide(englishEvent)).title), onClick = { onFindInNuvio(streamProgram) }) }
                    // Wrong poster, or Find & stream opens a different title with the same name: pick the right one.
                    if (onFixMatch != null) item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_od_fix_match), onClick = { onFixMatch(streamProgram) }) }
                }
                // Upcoming show: Remind me (or Cancel reminder), right in the long-press menu.
                if (!generated && program != null && program.startMs > now) item {
                    MenuItem(androidx.compose.ui.res.stringResource(if (reminderSet) com.nuvio.tv.R.string.iptv_guide_cancel_reminder else com.nuvio.tv.R.string.iptv_guide_remind_me), onClick = { onRemind(program) })
                }
            }
            item { MenuHeader(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_record)) }
            if (program != null && recordLabel != null) item { MenuItem(androidx.compose.ui.res.stringResource(recordLabel), onClick = { onRecord(program) }) }
            if (program != null && seriesLabel != null) item { MenuItem(androidx.compose.ui.res.stringResource(seriesLabel), onClick = { onSeries(program) }) }
            if (program != null && seriesLabel == com.nuvio.tv.R.string.livetv_backups_record_series) item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_record_new_episodes), onClick = { onSeriesNew(program) }) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_schedule_recording), onClick = onScheduleRecording) }
            item { MenuHeader(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_favorites_groups)) }
            if (inRecentGroup) item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_remove_from_recent), onClick = onRemoveRecent) }
            item { MenuItem(androidx.compose.ui.res.stringResource(if (isFavorite) com.nuvio.tv.R.string.livetv_backups_remove_favorite else com.nuvio.tv.R.string.livetv_backups_add_favorite), onClick = onToggleFavorite) }
            if (!inFavoritesGroup) item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_pick_favorites_in_group), onClick = onPickFavorites) }
            if (isFavorite && inFavoritesGroup) {
                item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_move_up_favorites), onClick = { onMoveFavorite(-1) }) }
                item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_move_down_favorites), onClick = { onMoveFavorite(1) }) }
            }
            if (customGroupId != null) {
                item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_move_up_group), onClick = { onMoveInGroup(customGroupId, -1) }) }
                item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_move_down_group), onClick = { onMoveInGroup(customGroupId, 1) }) }
                item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_remove_from_group), onClick = { onRemoveFromGroup(customGroupId) }) }
            }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_copy_to_group), onClick = onCopy) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_copy_several_to_group), onClick = onCopyMany) }
            if (isCopyHere) item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_remove_copy), onClick = onRemoveCopy) }
            item { MenuHeader(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_edit_channel)) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_rename_channel_menu), onClick = onRename) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_change_number), onClick = onRenumber) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_assign_epg_menu), onClick = onChangeEpg) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_change_logo_menu), onClick = onChangeLogo) }
            item { MenuHeader(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hide_arrange)) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_hide_channel), onClick = onHide) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hide_group_title, ch.group), onClick = onHideGroup) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_manage_visibility_menu), onClick = onManageVisibility) }
            if (canReorder) item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_reorder_channels_menu), onClick = onReorder) }
            item { MenuHeader(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_guide)) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_update_playlists_epg), onClick = onRefresh) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_guide_display), onClick = onGuideDisplay) }
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_live_tv_settings), onClick = onSettings) }
        }
    }
    LaunchedEffect(Unit) {
        delay(60)
        val onInfo = focusProgramInfo && program != null
        runCatching { (if (onInfo) infoItem else first).requestFocus() }.onFailure { runCatching { first.requestFocus() } }
    }
}

private data class EpgRow(
    val source: com.nuvio.tv.livetv.model.EpgSourceChannels,
    val entry: com.nuvio.tv.livetv.model.EpgChannelEntry
)

/**
 * "Assign EPG" panel. Styled like Nuvio's own side menu (floating rounded panel, pill-shaped
 * items, accent for the current choice) and laid out like TiviMate's: every loaded guide's
 * channels in one alphabetical list with the source underneath, opened at the current pick or
 * where this channel's name would be. Buttons: Search, Filter by guide, Find, Automatic.
 */
@Composable
private fun EpgSidePanel(
    channel: LiveChannel,
    sources: List<com.nuvio.tv.livetv.model.EpgSourceChannels>,
    current: com.nuvio.tv.livetv.model.EpgAssignment?,
    automatic: com.nuvio.tv.livetv.model.EpgAssignment?,
    loading: Boolean,
    statusMessage: String?,
    unassignedOnly: Boolean,
    onToggleUnassigned: () -> Unit,
    onFullScan: () -> Unit,
    style: LiveMenuStyle,
    hazeState: dev.chrisbanes.haze.HazeState,
    modifier: Modifier,
    onPick: (com.nuvio.tv.livetv.model.EpgSourceChannels, com.nuvio.tv.livetv.model.EpgChannelEntry) -> Unit,
    onUnassign: () -> Unit,
    /** Left from the list: back to the guide's channels (the panel stays open). */
    onLeft: () -> Unit = {},
    /** Goes up when the guide asks the panel to take the highlight (Right from the channels). */
    focusTick: Int = 0
) {
    var query by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }
    val seed = remember(channel.key) { epgSearchSeed(channel.name) }

    // The list is put together away from the screen: with big guides (tens of thousands of
    // channels) filtering and sorting it here made Assign EPG slow to open and to search. The
    // previous list stays up while a new search is worked out; null until the first one is ready.
    var rowsReady by remember { mutableStateOf<List<EpgRow>?>(null) }
    LaunchedEffect(sources, query, sourceFilter, unassignedOnly, current) {
        rowsReady = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val words = query.lowercase().split(Regex("""\s+""")).filter { it.isNotBlank() }
        sources.asSequence()
            .filter { sourceFilter == null || it.sourceId == sourceFilter }
            .flatMap { src ->
                src.channels.asSequence()
                    .filter { e ->
                        // Unassigned: guide channels not feeding any playlist channel yet
                        // (this channel's own pick stays visible).
                        !unassignedOnly || e.id !in src.usedIds ||
                            (current != null && current.sourceId == src.sourceId && current.xmltvId == e.id)
                    }
                    .map { EpgRow(src, it) }
            }
            .filter { r ->
                words.isEmpty() || (r.entry.names + r.entry.id).joinToString(" ").lowercase().let { h -> words.all { it in h } }
            }
            // Each name lowered once, not on every comparison.
            .map { it to it.entry.displayName.lowercase() }
            .sortedWith(compareBy<Pair<EpgRow, String>>({ it.second }, { it.first.source.label }))
            .map { it.first }
            .toList()
        }
    }
    val rows = rowsReady ?: emptyList()

    fun anchorIndex(): Int {
        if (rows.isEmpty()) return 0
        (current ?: automatic)?.let { a ->
            val i = rows.indexOfFirst { it.source.sourceId == a.sourceId && it.entry.id == a.xmltvId }
            if (i >= 0) return i
        }
        // The closest name (or id): the same name ignoring case, spaces, symbols, "BR:", "HD"
        // and ".br" first, then the longest shared start. Only then alphabetical.
        epgClosestRow(rows.map { it.entry }, channel.name, channel.tvgName)?.let { return it }
        val key = seed.lowercase()
        val i = rows.indexOfFirst { it.entry.displayName.lowercase() >= key }
        return if (i >= 0) i else rows.lastIndex
    }

    val listState = rememberLazyListState()
    var focusIndex by remember { mutableIntStateOf(-1) }
    val itemFocus = remember { FocusRequester() }
    val buttonsFocus = remember { FocusRequester() }
    val chipsFocus = remember { FocusRequester() }
    val panelScope = rememberCoroutineScope()
    // Where the highlight is: in this panel, or back on the guide's channels.
    var panelFocused by remember { mutableStateOf(false) }
    var initialFocusDone by remember { mutableStateOf(false) }

    /** Into the list: the remembered row if it's on screen, otherwise the first one showing. */
    fun focusList() {
        if (rows.isEmpty()) return
        panelScope.launch {
            val visible = listState.layoutInfo.visibleItemsInfo.map { it.index }
            if (focusIndex !in visible) {
                if (visible.isEmpty()) listState.scrollToItem(0)
                focusIndex = visible.firstOrNull() ?: 0
            }
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            runCatching { itemFocus.requestFocus() }
        }
    }
    LaunchedEffect(focusTick) {
        if (focusTick == 0) return@LaunchedEffect
        delay(40)
        runCatching { itemFocus.requestFocus() }.onFailure { runCatching { buttonsFocus.requestFocus() } }
    }
    var jumpToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(rowsReady, jumpToken) {
        // Not put together yet: wait (focus goes in once the list is there).
        if (rowsReady == null) return@LaunchedEffect
        // Worked out away from the screen: with a big guide, finding the closest name went through
        // every guide channel and froze the app until Android closed it.
        val idx = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { anchorIndex() }
        focusIndex = idx
        // Only takes the highlight when it opens, or while you're already in the panel: picking
        // a guide channel changes this list too, and that used to pull the highlight back in
        // here right after it had gone back to the guide.
        val takeFocus = panelFocused || !initialFocusDone
        initialFocusDone = true
        if (rows.isNotEmpty()) {
            listState.scrollToItem((idx - 4).coerceAtLeast(0))
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            if (takeFocus) runCatching { itemFocus.requestFocus() }
        } else if (takeFocus) {
            runCatching { buttonsFocus.requestFocus() }
        }
    }

    // Opens like Nuvio's menu: a quick fade and scale from its corner.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val progress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(260),
        label = "epgPanel"
    )

    // Panel surface, matching Nuvio's side menu for the chosen menu appearance.
    val amoled = NuvioTheme.colors.BackgroundElevated == Color.Black
    val classic = style == LiveMenuStyle.CLASSIC
    val panelShape = if (classic) androidx.compose.ui.graphics.RectangleShape
    else RoundedCornerShape(com.nuvio.tv.ui.theme.NuvioComponents.tokens.sidebar.panelRadius)
    // The theme's own surfaces (they carry its tint), like the rest of the guide.
    val panelBackground = when {
        classic -> NuvioTheme.colors.Background
        amoled -> Color.Black
        style == LiveMenuStyle.MODERN_BLUR -> NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.65f)
        else -> NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.97f)
    }
    val panelBlur = NuvioTheme.effects.blurPanel

    Column(
        modifier = modifier
            .onFocusChanged { panelFocused = it.hasFocus }
            .fillMaxHeight()
            .width(if (classic) 440.dp else 480.dp)
            .then(if (classic) Modifier else Modifier.padding(top = 24.dp, bottom = 16.dp, end = 20.dp))
            .graphicsLayer {
                alpha = progress
                val sc = 0.92f + 0.08f * progress
                scaleX = sc
                scaleY = sc
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)
            }
            .clip(panelShape)
            .then(
                if (style == LiveMenuStyle.MODERN_BLUR) {
                    Modifier.hazeEffect(state = hazeState) {
                        blurRadius = panelBlur
                        noiseFactor = 0.04f
                        inputScale = dev.chrisbanes.haze.HazeInputScale.Fixed(0.66f)
                    }
                } else Modifier
            )
            .background(panelBackground, panelShape)
            .then(
                if (!classic) {
                    Modifier.border(1.dp, NuvioTheme.colors.Border.copy(alpha = 0.9f), panelShape)
                } else Modifier
            )
            .padding(
                horizontal = if (classic) NuvioTheme.spacing.card.outer else 16.dp,
                vertical = 20.dp
            )
    ) {
        // Header
        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_assign_epg), modifier = Modifier.padding(start = 12.dp), size = 24.sp, weight = FontWeight.ExtraBold)
        val filterName = sources.firstOrNull { it.sourceId == sourceFilter }?.name
        // What the channel uses now: your pick, or the automatic match (handy when a channel shows
        // the wrong listings, e.g. a guide's "Programming" placeholder).
        val using = if (current?.isNone == true) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_epg_unassigned_none) else (current ?: automatic)?.let { a ->
            val src = sources.firstOrNull { it.sourceId == a.sourceId }
            val name = src?.channels?.firstOrNull { it.id == a.xmltvId }?.displayName
            val shown = if (name != null && name != a.xmltvId) "$name · ${a.xmltvId}" else a.xmltvId
            if (current != null) {
                if (src != null) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_epg_assigned_source, shown, src.label)
                else androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_epg_assigned, shown)
            } else {
                if (src != null) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_epg_automatic_source, shown, src.label)
                else androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_epg_automatic, shown)
            }
        } ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_epg_automatic_none)
        val sub = statusMessage ?: listOfNotNull(
            channel.name,
            using,
            if (unassignedOnly) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_unassigned_channels) else null,
            filterName,
            query.takeIf { it.isNotBlank() }?.let { "\"$it\"" }
        ).joinToString("  ·  ")
        LiveText(sub, modifier = Modifier.padding(start = 12.dp, top = 2.dp), color = NuvioTheme.colors.TextSecondary, size = 13.sp, marquee = true)
        Spacer(Modifier.height(14.dp))

        // Buttons, as pills like Nuvio's menu items
        val buttons = listOf<Triple<androidx.compose.ui.graphics.vector.ImageVector, String, () -> Unit>>(
            Triple(Icons.Default.Search, androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nav_search)) { searchOpen = true },
            // Toggles the guide's channel list and this list between everything and unassigned only.
            Triple(Icons.Default.FilterAlt, androidx.compose.ui.res.stringResource(if (unassignedOnly) com.nuvio.tv.R.string.iptv_settings_all_channels else com.nuvio.tv.R.string.iptv_guide_unassigned)) { onToggleUnassigned() },
            Triple(Icons.Default.Refresh, androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_full_scan)) { onFullScan() },
            Triple(Icons.Default.LinkOff, androidx.compose.ui.res.stringResource(if (current?.isNone == true) com.nuvio.tv.R.string.iptv_settings_automatic else com.nuvio.tv.R.string.iptv_guide_unassign)) { onUnassign() }
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            buttons.forEachIndexed { i, (icon, label, action) ->
                EpgPanelButton(
                    icon = icon,
                    label = label,
                    style = style,
                    modifier = Modifier
                        .weight(1f)
                        .then(if (i == 0) Modifier.focusRequester(buttonsFocus) else Modifier)
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                // Keep the highlight inside the panel.
                                e.key == Key.DirectionLeft && i == 0 -> true
                                e.key == Key.DirectionRight && i == buttons.lastIndex -> true
                                e.key == Key.DirectionUp -> true
                                // Down: to the guide choices, or straight to the list. (Left to
                                // itself, Down could land on the guide behind the panel.)
                                e.key == Key.DirectionDown -> {
                                    if (sources.size > 1) runCatching { chipsFocus.requestFocus() } else focusList()
                                    true
                                }
                                else -> false
                            }
                        },
                    onClick = action
                )
            }
        }
        // Which guide to pick from: one tap per guide (with how many channels each has).
        if (sources.size > 1) {
            Spacer(Modifier.height(8.dp))
            val chips = listOf<Pair<String?, String>>(null to androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_all_guides)) +
                sources.map { it.sourceId to "${it.name} (${it.channels.size})" }
            androidx.compose.foundation.lazy.LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(chips, key = { _, c -> c.first ?: "__all__" }) { i, (id, label) ->
                    EpgPanelButton(
                        icon = if (id == sourceFilter) Icons.Default.Check else Icons.Default.Tv,
                        label = label,
                        style = style,
                        modifier = Modifier
                            .widthIn(min = 104.dp)
                            .then(if (i == 0) Modifier.focusRequester(chipsFocus) else Modifier)
                            .onPreviewKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when {
                                    e.key == Key.DirectionLeft && i == 0 -> true
                                    e.key == Key.DirectionRight && i == chips.lastIndex -> true
                                    e.key == Key.DirectionUp -> { runCatching { buttonsFocus.requestFocus() }; true }
                                    e.key == Key.DirectionDown -> { focusList(); true }
                                    else -> false
                                }
                            },
                        onClick = { sourceFilter = id }
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(NuvioTheme.colors.Border.copy(alpha = 0.5f))
        )
        Spacer(Modifier.height(8.dp))

        if (rows.isEmpty()) {
            LiveText(
                androidx.compose.ui.res.stringResource(when {
                    loading && sources.isEmpty() -> com.nuvio.tv.R.string.iptv_guide_guides_loading
                    rowsReady == null && sources.isNotEmpty() -> com.nuvio.tv.R.string.iptv_guide_loading_guide_channels
                    sources.isEmpty() -> com.nuvio.tv.R.string.iptv_guide_no_guides_loaded
                    else -> com.nuvio.tv.R.string.iptv_guide_no_guide_channels_match
                }),
                modifier = Modifier.padding(12.dp),
                color = NuvioTheme.colors.TextSecondary,
                maxLines = 3
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        // Up from the top row: back to the guide choices / buttons (not the guide).
                        Key.DirectionUp -> if (focusIndex <= 0) {
                            runCatching { if (sources.size > 1) chipsFocus.requestFocus() else buttonsFocus.requestFocus() }
                            true
                        } else false
                        // Left: back to the guide's channels, to pick the next one.
                        Key.DirectionLeft -> { onLeft(); true }
                        // Right: up to the buttons (Search first).
                        Key.DirectionRight -> { runCatching { buttonsFocus.requestFocus() }; true }
                        else -> false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            // Some guides list the same channel id twice: index keeps the keys unique.
            itemsIndexed(rows, key = { i, r -> r.source.sourceId + "|" + r.entry.id + "|" + i }) { index, r ->
                val selected = current != null && current.sourceId == r.source.sourceId && current.xmltvId == r.entry.id
                // No pick of your own: the guide channel found automatically gets its own tag.
                val autoMatch = current == null && automatic != null &&
                    automatic.sourceId == r.source.sourceId && automatic.xmltvId == r.entry.id
                EpgPanelRow(
                    row = r,
                    selected = selected,
                    autoMatch = autoMatch,
                    style = style,
                    modifier = (if (index == focusIndex) Modifier.focusRequester(itemFocus) else Modifier)
                        .onFocusChanged { if (it.isFocused) focusIndex = index },
                    onClick = { onPick(r.source, r.entry) }
                )
            }
        }
    }

    if (searchOpen) {
        TextInputDialog(
            title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_search_guide_channels),
            initial = query.ifBlank { seed },
            hint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_channel_name_or_id),
            confirmLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nav_search),
            onDismiss = { searchOpen = false },
            onConfirm = { q -> query = q.trim(); searchOpen = false }
        )
    }
    if (filterOpen) {
        val allGuidesText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_all_guides)
        ActionMenuDialog(
            title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_show_channels_from),
            actions = buildList<Pair<String, () -> Unit>> {
                add((allGuidesText + if (sourceFilter == null) "  ✓" else "") to { sourceFilter = null; filterOpen = false })
                sources.forEach { src ->
                    add(("${src.name} · ${src.label} (${src.channels.size})" + if (sourceFilter == src.sourceId) "  ✓" else "") to {
                        sourceFilter = src.sourceId
                        filterOpen = false
                    })
                }
            },
            onDismiss = { filterOpen = false }
        )
    }
}

/** Item colors copied from Nuvio's side menu, for whichever menu appearance is selected. */
private data class MenuItemColors(val background: Color, val content: Color, val secondary: Color)

@Composable
private fun menuItemColors(style: LiveMenuStyle, focused: Boolean, selected: Boolean): MenuItemColors {
    val colors = NuvioTheme.colors
    val target = if (style == LiveMenuStyle.CLASSIC) {
        // Classic drawer: theme focus fill; the current choice filled with the accent.
        when {
            focused -> MenuItemColors(colors.FocusBackground, colors.TextPrimary, colors.TextSecondary)
            selected -> MenuItemColors(colors.Secondary, colors.OnSecondary, colors.OnSecondary.copy(alpha = 0.8f))
            else -> MenuItemColors(Color.Transparent, colors.TextSecondary, colors.TextTertiary)
        }
    } else {
        // Modern panel: soft white when focused, accent tint and accent text for the current choice.
        val accent = NuvioTheme.palette.secondary
        MenuItemColors(
            background = when {
                focused && selected -> accent.copy(alpha = 0.28f)
                focused -> Color.White.copy(alpha = 0.12f)
                selected -> accent.copy(alpha = 0.15f)
                else -> Color.Transparent
            },
            content = when {
                selected -> accent
                focused -> colors.TextPrimary
                else -> colors.text.onOverlay
            },
            secondary = colors.TextSecondary
        )
    }
    val bg by androidx.compose.animation.animateColorAsState(target.background, com.nuvio.tv.livetv.modern.modernFade(150), label = "menuItemBg")
    val fg by androidx.compose.animation.animateColorAsState(target.content, com.nuvio.tv.livetv.modern.modernFade(150), label = "menuItemFg")
    return MenuItemColors(bg, fg, target.secondary)
}

@Composable
private fun menuItemShape(style: LiveMenuStyle): androidx.compose.ui.graphics.Shape =
    if (style == LiveMenuStyle.CLASSIC) NuvioTheme.shapes.navItem
    else RoundedCornerShape(com.nuvio.tv.ui.theme.NuvioRadii.tokens.full)

/** Assign EPG tiles: the guide's own look (theme surface, focus fill and ring). */
@Composable
private fun epgTileColors(focused: Boolean, selected: Boolean): LiveCellColors = liveCellColors(
    focused = focused,
    idle = if (selected) NuvioTheme.colors.FocusBackground else guideSurface(),
    idleText = NuvioTheme.colors.TextPrimary
)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EpgPanelRow(row: EpgRow, selected: Boolean, autoMatch: Boolean = false, style: LiveMenuStyle, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val marked = selected || autoMatch
    val colors = epgTileColors(focused, marked)
    val shape = RoundedCornerShape(liveCorner())
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.background)
            .border(
                if (focused) 2.dp else 1.dp,
                when {
                    focused -> colors.border
                    marked -> NuvioTheme.colors.Secondary.copy(alpha = 0.8f)
                    else -> Color.Transparent
                },
                shape
            )
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The guide channel's logo first (or an empty space, so names line up).
        Box(Modifier.width(52.dp), contentAlignment = Alignment.Center) {
            if (!row.entry.icon.isNullOrBlank()) ChannelLogo(row.entry.icon, 26.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            LiveText(
                row.entry.displayName,
                color = colors.text,
                size = 15.sp,
                weight = if (marked) FontWeight.Bold else FontWeight.SemiBold,
                marquee = focused
            )
            // The guide's channel id (e.g. "cnbc.us") and where the guide comes from, like the phone.
            LiveText(
                if (row.entry.id.isNotBlank()) row.entry.id + "  ·  " + row.source.label else row.source.label,
                color = focusedSecondaryTextColor(focused),
                size = 12.sp,
                marquee = focused
            )
        }
        // The guide channel in use: your pick, or the automatic match.
        if (marked) {
            Spacer(Modifier.width(8.dp))
            LiveTag(
                androidx.compose.ui.res.stringResource(
                    if (selected) com.nuvio.tv.R.string.iptv_assign_epg_tag_in_use else com.nuvio.tv.R.string.iptv_assign_epg_tag_auto
                ),
                NuvioTheme.colors.Secondary,
                NuvioTheme.colors.OnSecondary
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EpgPanelButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    style: LiveMenuStyle,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = epgTileColors(focused, selected = false)
    val shape = RoundedCornerShape(liveCorner())
    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.background)
            .border(if (focused) 2.dp else 1.dp, if (focused) colors.border else NuvioTheme.colors.Border, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = colors.text, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        LiveText(label, color = colors.text, size = 12.sp)
    }
}

private const val EPG_PICKER_LIMIT = 300

// Made once: making a pattern is slow, and these run for every guide channel.
private val EPG_KEY_PREFIX = Regex("""^[a-z]{2,3}\s*[:|]\s*""")
private val EPG_KEY_BRACKETS = Regex("""\[.*?]|\(.*?\)""")
private val EPG_KEY_QUALITY = Regex("""\b(fhd|uhd|hd|sd|4k|8k|hevc|h265|h264|1080p|720p|backup|raw)\b""")
private val EPG_KEY_COUNTRY = Regex("""(\.(com|co|net|tv))?\.[a-z]{2}$""")

/** A name or guide id reduced for comparing: "BR: Globo SP FHD" and "GloboSP.br" -> "globosp". */
private fun epgKey(s: String): String = s.lowercase().trim()
    .replace(EPG_KEY_PREFIX, "")
    .replace(EPG_KEY_BRACKETS, " ")
    .replace(EPG_KEY_QUALITY, " ")
    .replace(EPG_KEY_COUNTRY, "")
    .filter { it.isLetterOrDigit() }

/** The guide picked under "Show channels from", while it's one of [guides]: the next channel's playlist may not use it. */
internal fun epgGuideFilter(picked: String?, guides: Collection<String>): String? = picked?.takeIf { it in guides }

/** The guide channel whose name or id is closest to the playlist channel's, or null if none is close. */
internal fun epgClosestRow(entries: List<com.nuvio.tv.livetv.model.EpgChannelEntry>, name: String, tvgName: String?): Int? {
    val keys = listOfNotNull(name, tvgName).map { epgKey(it) }.filter { it.isNotEmpty() }.distinct()
    if (keys.isEmpty()) return null
    var best = -1
    var bestScore = 0
    entries.forEachIndexed { i, e ->
        for (c in (e.names + e.id).map { epgKey(it) }) {
            if (c.isEmpty()) continue
            for (k in keys) {
                val score = if (c == k) 100_000 else {
                    val common = c.commonPrefixWith(k).length
                    if (common < minOf(3, k.length)) 0 else common * 100 - kotlin.math.abs(c.length - k.length)
                }
                if (score > bestScore) { bestScore = score; best = i }
            }
        }
    }
    return best.takeIf { it >= 0 }
}

internal fun epgSearchSeed(name: String): String = com.nuvio.tv.livetv.data.ChannelNameCleaner.clean(name)

/** Every word of the query must appear in one of the channel's names or its id. */
private fun filterEpgChannels(
    channels: List<com.nuvio.tv.livetv.model.EpgChannelEntry>,
    query: String
): List<com.nuvio.tv.livetv.model.EpgChannelEntry> {
    val words = query.lowercase().split(Regex("""\s+""")).filter { it.isNotBlank() }
    if (words.isEmpty()) return channels.take(EPG_PICKER_LIMIT)
    val scored = channels.mapNotNull { c ->
        val haystack = (c.names + c.id).joinToString(" ").lowercase()
        if (words.all { it in haystack }) {
            val exact = c.names.any { it.equals(query.trim(), ignoreCase = true) }
            c to if (exact) 0 else 1
        } else null
    }
    return scored.sortedBy { it.second }.map { it.first }.take(EPG_PICKER_LIMIT)
}

private data class TextPrompt(
    val title: String,
    val initial: String,
    val hint: String,
    val numeric: Boolean = false,
    val onConfirm: (String) -> Unit
)

@Composable
internal fun GroupPickerDialog(
    channel: LiveChannel?,
    groups: List<ChannelGroup>,
    onDismiss: () -> Unit,
    onPick: (ChannelGroup) -> Unit,
    onNewGroup: () -> Unit,
    title: String? = null
) {
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 460.dp) {
        LiveText(title ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_add_to_group_title, channel?.name.orEmpty()), size = 20.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item { MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_new_group_button), Modifier.focusRequester(first), onNewGroup) }
            items(groups, key = { it.id }) { g -> MenuItem(g.title, onClick = { onPick(g) }) }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

@Composable
private fun ActionMenuDialog(title: String, actions: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 420.dp) {
        LiveText(title, size = 20.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(actions) { i, (label, action) ->
                MenuItem(label, if (i == 0) Modifier.focusRequester(first) else Modifier, action)
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

/** The parts of the guide's info panel that can be switched off (⚙ → Guide display). Saved by these names. */
internal object GuideInfoPart {
    const val CHANNEL = "channel"
    const val TAGS = "tags"
    const val TITLE = "title"
    const val TIME = "time"
    const val LEFT = "left"
    const val CATEGORY = "category"
    const val PROGRESS = "progress"
    const val DESCRIPTION = "description"
}

/** A small heading that groups the items under it in a menu. */
@Composable
internal fun MenuHeader(title: String, first: Boolean = false) {
    LiveText(
        title.uppercase(),
        size = 11.sp,
        weight = FontWeight.Bold,
        color = NuvioTheme.colors.TextTertiary,
        modifier = Modifier.padding(start = 14.dp, top = if (first) 0.dp else 12.dp, bottom = 2.dp)
    )
}

@Composable
internal fun MenuItem(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    LiveFocusRow(modifier = modifier.fillMaxWidth(), onClick = onClick) { f ->
        LiveText(label, color = focusedTextColor(f), size = 16.sp)
    }
}

@Composable
private fun ProgramInfoDialog(
    target: MenuTarget,
    channelName: String,
    englishEvent: Boolean,
    now: Long,
    use24h: Boolean,
    showEpisode: Boolean = true,
    onDismiss: () -> Unit,
    onFind: (EpgProgram) -> Unit,
    onWatch: () -> Unit,
    onCatchup: (EpgProgram) -> Unit,
    reminderSet: Boolean = false,
    onRemind: (EpgProgram) -> Unit = {},
    @androidx.annotation.StringRes recordLabel: Int? = null,
    onRecord: (EpgProgram) -> Unit = {},
    canRestart: Boolean = false,
    onRestart: () -> Unit = {}
) {
    val first = remember { FocusRequester() }
    val block = target.block
    val schedule = block?.program?.channelNameSchedule
    val p = if (schedule == null) rememberShowDetails(target.channel.key, block?.program) else block?.program
    val infoBell = if (schedule == null) com.nuvio.tv.livetv.calendar.rememberLiveBell(p, target.channel) else null
    val scroll = androidx.compose.foundation.rememberScrollState()
    val scope = rememberCoroutineScope()
    val stepPx = with(androidx.compose.ui.platform.LocalDensity.current) { (16.sp * 1.3f).toPx() } * 3
    LiveDialog(onDismiss = onDismiss, width = 640.dp) {
      Column(Modifier.dpadScrollsText(scroll, scope, stepPx)) {
        LiveText(p?.infoTitleForGuide(englishEvent, androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_information)) ?: channelName, size = 24.sp, weight = FontWeight.Bold, maxLines = 2)
        Spacer(Modifier.height(6.dp))
        if (block != null) {
            val meta = listOfNotNull(
                androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_channel_title, target.channel.number, channelName),
                rememberGuideDayLabels().dayClock(block.startMs, now, use24h) + " – " + formatClock(block.stopMs, use24h),
                p?.episode?.takeIf { showEpisode }, p?.category, schedule?.let { channelNameScheduleLabel(it) }
            ).joinToString("  ·  ")
            LiveText(meta, color = NuvioTheme.colors.TextSecondary, size = 14.sp, maxLines = 2)
        }
        Spacer(Modifier.height(12.dp))
        // The whole description, read with Up/Down (Left/Right still move between the buttons).
        ReadableDescription(p?.descriptionText?.takeIf { it.isNotBlank() } ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_description), scroll, size = 16.sp, maxLines = 12)
        Spacer(Modifier.height(18.dp))
        // Scrolls sideways if the buttons don't all fit.
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())
        ) {
            val live = schedule == null && block != null && now >= block.startMs && now < block.stopMs
            val archive = p != null && p.stopMs <= now && CatchupUrlBuilder.isAvailable(target.channel, p, now)
            val upcoming = schedule == null && p != null && block != null && block.startMs > now
            // For a show that hasn't started, streaming it through Nuvio is the main action.
            if (upcoming) {
                LiveFocusRow(modifier = Modifier.focusRequester(first), onClick = { onFind(p!!) }) { f ->
                    LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_find_stream), color = focusedTextColor(f))
                }
            }
            when {
                live -> LiveFocusRow(modifier = Modifier.focusRequester(first), onClick = onWatch) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_watch), color = focusedTextColor(f)) }
                archive -> LiveFocusRow(modifier = Modifier.focusRequester(first), onClick = { onCatchup(p!!) }) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_play_from_archive), color = focusedTextColor(f)) }
                upcoming -> LiveFocusRow(onClick = onWatch) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_watch_channel_now), color = focusedTextColor(f)) }
                else -> LiveFocusRow(modifier = Modifier.focusRequester(first), onClick = onWatch) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_watch_channel_now), color = focusedTextColor(f)) }
            }
            if (schedule == null && p != null && !upcoming) {
                LiveFocusRow(onClick = { onFind(p) }) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_find_stream), color = focusedTextColor(f)) }
            }
            // On now, on a catch-up channel: start it over.
            if (schedule == null && p != null && now >= p.startMs && now < p.stopMs && canRestart) {
                LiveFocusRow(onClick = onRestart) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_watch_from_beginning), color = focusedTextColor(f)) }
            }
            // Reminders: a message a minute before it starts, wherever you are in Nuvio.
            if (p != null && upcoming) {
                LiveFocusRow(onClick = { onRemind(p) }) { f ->
                    LiveText(androidx.compose.ui.res.stringResource(if (reminderSet) com.nuvio.tv.R.string.iptv_guide_cancel_reminder else com.nuvio.tv.R.string.iptv_guide_remind_me), color = focusedTextColor(f))
                }
            }
            if (p != null && recordLabel != null) {
                LiveFocusRow(onClick = { onRecord(p) }) { f -> LiveText(androidx.compose.ui.res.stringResource(recordLabel), color = focusedTextColor(f)) }
            }
            // The Calendar's bell (follow this show / put this movie on the Calendar).
            infoBell?.let { b ->
                LiveFocusRow(onClick = b.toggle) { f ->
                    androidx.tv.material3.Icon(
                        if (b.on) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                        contentDescription = null, tint = focusedTextColor(f), modifier = Modifier.size(16.dp)
                    )
                    LiveText(androidx.compose.ui.res.stringResource(if (b.on) (if (b.isMovie) com.nuvio.tv.R.string.iptv_guide_on_calendar else com.nuvio.tv.R.string.iptv_guide_bell_on) else com.nuvio.tv.R.string.iptv_settings_bar_bell), color = focusedTextColor(f))
                }
            }
            LiveFocusRow(onClick = onDismiss) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_close), color = focusedTextColor(f)) }
        }
      }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

@Composable
internal fun SearchDialog(initial: String, onDismiss: () -> Unit, onSearch: (String) -> Unit, onShows: ((String) -> Unit)? = null) {
    if (onShows == null) {
        TextInputDialog(
            title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_search_channels),
            initial = initial,
            hint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_channel_name_or_number),
            confirmLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nav_search),
            onDismiss = onDismiss,
            onConfirm = onSearch
        )
        return
    }
    var text by remember { mutableStateOf(initial) }
    val fieldFocus = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss) {
        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nav_search), size = 20.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        LiveTextField(value = text, onValueChange = { text = it }, hint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_search_hint), focusRequester = fieldFocus, onDone = { onSearch(text) })
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveFocusRow(onClick = { onSearch(text) }) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_channels), color = focusedTextColor(f)) }
            LiveFocusRow(onClick = { if (text.trim().length >= 2) onShows(text.trim()) }) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_shows_in_guide), color = focusedTextColor(f)) }
            LiveFocusRow(onClick = onDismiss) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_cancel), color = focusedTextColor(f)) }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { fieldFocus.requestFocus() } }
}

/**
 * Every airing of the shows matching [query] in the guide (catch-up and past kept, now, and the
 * days ahead), soonest first. OK opens the show's Information (watch, replay, reminder, record).
 */
@Composable
private fun GuideShowResults(
    query: String,
    viewModel: LiveTvViewModel,
    channels: List<LiveChannel>,
    now: Long,
    use24h: Boolean,
    onPick: (LiveChannel, EpgProgram) -> Unit,
    onDismiss: () -> Unit
) {
    val dayLabels = rememberGuideDayLabels()
    var results by remember(query) { mutableStateOf<List<Pair<LiveChannel, EpgProgram>>?>(null) }
    LaunchedEffect(query, channels) {
        results = runCatching { viewModel.searchGuideAirings(query, channels, System.currentTimeMillis()) }.getOrDefault(emptyList())
    }
    val firstFocus = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 680.dp) {
        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_shows_matching, query), size = 20.sp, weight = FontWeight.Bold, maxLines = 2)
        Spacer(Modifier.height(10.dp))
        val list = results
        when {
            list == null -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_searching_guide), color = NuvioTheme.colors.TextSecondary)
            list.isEmpty() -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_nothing_by_name), color = NuvioTheme.colors.TextSecondary)
            else -> androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(list.size) { i ->
                    val (ch, p) = list[i]
                    val tag = when {
                        now >= p.startMs && now < p.stopMs -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_on_now)
                        p.stopMs <= now && CatchupUrlBuilder.isAvailable(ch, p, now) -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_replay)
                        else -> null
                    }
                    LiveFocusRow(
                        modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onClick = { onPick(ch, p) }
                    ) { f ->
                        Column(Modifier.weight(1f)) {
                            // The NEW mark comes off the title (it shows as a tag elsewhere),
                            // and a listing with no real show shows the translated placeholder.
                            val shownTitle = titleMarks(p.title).title.let {
                                if (LiveTvRepository.isPlaceholderTitle(it)) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_information) else it
                            }
                            LiveText(shownTitle, color = focusedTextColor(f), weight = FontWeight.SemiBold)
                            LiveText(
                                ch.name + " \u00B7 " + dayLabels.dayClock(p.startMs, now, use24h) + " \u2013 " + formatClock(p.stopMs, use24h),
                                color = focusedSecondaryTextColor(f), size = 13.sp
                            )
                        }
                        if (tag != null) LiveText(tag, color = focusedSecondaryTextColor(f), size = 12.sp, weight = FontWeight.Bold)
                    }
                }
            }
        }
        if (list != null && list.size >= 150) {
            Spacer(Modifier.height(6.dp))
            LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_showing_first_150), color = NuvioTheme.colors.TextTertiary, size = 12.sp)
        }
    }
    LaunchedEffect(results) { if (!results.isNullOrEmpty()) { delay(80); runCatching { firstFocus.requestFocus() } } }
}

@Composable
internal fun TextInputDialog(
    title: String,
    initial: String,
    hint: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    numeric: Boolean = false,
    /** A PIN being checked: the digits are hidden, and a wrong one is cleared for the next try. */
    secret: Boolean = false
) {
    var text by remember { mutableStateOf(initial) }
    val confirm = { val typed = text; if (secret) text = ""; onConfirm(typed) }
    val fieldFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss) {
        LiveText(title, size = 20.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        // The TV keyboard only opens for a box that takes the highlight once the pop-up's own window has
        // it, so wait for that (and go ahead anyway if it is never reported).
        val window = LocalWindowInfo.current
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            withTimeoutOrNull(1000) { snapshotFlow { window.isWindowFocused }.first { it } }
            delay(80)
            runCatching { fieldFocus.requestFocus() }
            keyboard?.show()
        }
        // Down is aimed at the confirm button: left to the text box it may stay put, and picked by
        // position it lands on Cancel, which sits nearer the middle.
        Box(Modifier.onPreviewKeyEvent { event ->
            val down = event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown
            if (down) runCatching { confirmFocus.requestFocus() }
            // OK on the box brings the keyboard back.
            val ok = event.key == Key.DirectionCenter
            if (ok && event.type == KeyEventType.KeyUp) keyboard?.show()
            down || ok
        }) {
            LiveTextField(value = text, onValueChange = { text = it }, hint = hint, focusRequester = fieldFocus, password = secret, numeric = numeric, onDone = { confirm() })
        }
        Spacer(Modifier.height(16.dp))
        // Cancel is reached from the confirm button only. A TV keyboard closing on Back can throw the
        // highlight from the box onto Cancel, and Down stays there.
        var onButtons by remember { mutableStateOf(false) }
        // Lags one frame behind, so Cancel stays reachable while the highlight is moving onto it.
        var wasOnButtons by remember { mutableStateOf(false) }
        LaunchedEffect(onButtons) { wasOnButtons = onButtons }
        Row(Modifier.onFocusChanged { onButtons = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveFocusRow(modifier = Modifier.focusRequester(confirmFocus), onClick = { confirm() }) { f -> LiveText(confirmLabel, color = focusedTextColor(f)) }
            LiveFocusRow(modifier = Modifier.focusProperties { canFocus = onButtons || wasOnButtons }, onClick = onDismiss) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_cancel), color = focusedTextColor(f)) }
        }
    }
}

@Composable
internal fun LiveTextField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    focusRequester: FocusRequester? = null,
    password: Boolean = false,
    numeric: Boolean = false,
    onDone: () -> Unit = {}
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(NuvioTheme.colors.Field)
            .border(2.dp, if (focused) NuvioTheme.colors.FocusRing else Color.Transparent, RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) LiveText(hint, color = NuvioTheme.colors.TextTertiary)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = NuvioTheme.colors.TextPrimary, fontSize = 16.sp),
            cursorBrush = SolidColor(NuvioTheme.colors.FocusRing),
            visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                imeAction = ImeAction.Done,
                keyboardType = if (numeric) androidx.compose.ui.text.input.KeyboardType.Number
                else androidx.compose.ui.text.input.KeyboardType.Text
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused }
        )
    }
}

/** While Left is held in the guide, one step back through earlier shows per this many ms. */
private const val HELD_STEP_MS = 160L

/** Asks the Live TV guide to go full screen (from the home row, reminders, search…). */
object LiveTvFullscreen {
    /** True while Live TV is full screen (the loading bubble stays out of the way). */
    val active = kotlinx.coroutines.flow.MutableStateFlow(false)
    val requests = kotlinx.coroutines.flow.MutableStateFlow(0)
    var pending by mutableStateOf(false)
    fun request() {
        pending = true
        requests.value++
    }
}

/** An OK arriving this soon after Up/Down is treated as part of that press and ignored. */
private const val OK_WITH_ARROW_MS = 250L

/** OK held this long counts as a long press (also without key repeats, e.g. HDMI-CEC remotes). */
internal const val LONG_PRESS_MS = 550L

/** How tall each channel row is: compact or normal, taller when show times are shown. */
private fun guideRowHeight(s: LiveTvSettings): Dp {
    val h = when (s.effectiveGuideSize) {
        "COMPACT" -> if (s.showProgramTimes) 44.dp else 32.dp
        "LARGE" -> if (s.showProgramTimes) 64.dp else 47.dp
        "XLARGE" -> if (s.showProgramTimes) 76.dp else 56.dp
        else -> if (s.showProgramTimes) 52.dp else 38.dp
    }
    if (s.detailedNames) return maxOf(h, 14.dp + 32.dp * guideScale(s))
    // Two-line channel names need room for two lines of the name.
    if (!s.twoLineChannelNames || !s.showChannelNames) return h
    val twoLineMin = when (s.effectiveGuideSize) {
        "COMPACT" -> 40.dp
        "LARGE" -> 50.dp
        "XLARGE" -> 58.dp
        else -> 44.dp
    }
    return maxOf(h, twoLineMin)
}

/** Guide Size: how much bigger (or smaller) the guide's text is than Standard. */
private fun guideScale(s: LiveTvSettings): Float = when (s.effectiveGuideSize) {
    "COMPACT" -> 0.93f
    "LARGE" -> 1.2f
    "XLARGE" -> 1.4f
    else -> 1f
}

/** The size scale for the guide parts below it (rows, groups); 1 = Standard. */
private val LocalGuideScale = androidx.compose.runtime.compositionLocalOf { 1f }

/** A text size in the guide, grown or shrunk with Guide Size. */
@Composable
@androidx.compose.runtime.ReadOnlyComposable
private fun gsp(v: Float): androidx.compose.ui.unit.TextUnit = (v * LocalGuideScale.current).sp

/** An icon or column size in the guide, grown with Guide Size (never smaller than Standard). */
@Composable
@androidx.compose.runtime.ReadOnlyComposable
private fun gdp(v: Float): Dp = (v * LocalGuideScale.current.coerceAtLeast(1f)).dp

/** How much time the guide shows across: Extra Large shows 1½ hours so short shows' text fits. */
private fun guideWindowMs(s: LiveTvSettings): Long =
    if (s.effectiveGuideSize == "XLARGE") 90L * 60L * 1000L else WINDOW_MS

/** Minutes the guide can be left alone with a channel playing before it goes full screen. */
private const val GUIDE_IDLE_FULL_SCREEN_MINUTES = 2

// ==================================================================== Change Logo

/**
 * "Change Logo" (channel menu): a side panel like Assign EPG with logos for the channel, closest
 * first: the same channel in your other playlists, your guides, then the tv-logos and iptv-org
 * libraries (only their lists are fetched, when this opens; the logos load as you scroll).
 * Search, a logo's address sent from your phone, or back to the channel's own.
 */
@Composable
private fun LogoSidePanel(
    channel: LiveChannel,
    viewModel: LiveTvViewModel,
    style: LiveMenuStyle,
    hazeState: dev.chrisbanes.haze.HazeState,
    modifier: Modifier,
    onDone: () -> Unit,
    /** Left: back to the guide's channels (the panel stays open and follows the highlight). */
    onLeft: () -> Unit = {},
    /** Goes up when the guide asks the panel to take the highlight (Right from the channels). */
    focusTick: Int = 0
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var query by remember(channel.key) { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var phoneOpen by remember { mutableStateOf(false) }
    var sourcesOpen by remember { mutableStateOf(false) }
    val logoSourcesOff = viewModel.settings.collectAsStateWithLifecycle().value.logoSourcesOff
    var choices by remember { mutableStateOf<List<com.nuvio.tv.livetv.data.LogoChoice>?>(null) }
    var libraryLoading by remember { mutableStateOf(false) }
    val picked = viewModel.hasPickedLogo(channel)
    // Your guides' logos come with their channel lists, read when the panel opens.
    val guideLists by viewModel.epgSources.collectAsStateWithLifecycle()
    LaunchedEffect(channel.key, query, logoSourcesOff, guideLists.isEmpty()) {
        // Your playlists and guides straight away; the libraries' lists may need fetching first.
        choices = null
        choices = viewModel.logoChoices(context, channel, query, withLibrary = false)
        libraryLoading = true
        choices = viewModel.logoChoices(context, channel, query, withLibrary = true)
        libraryLoading = false
    }
    LaunchedEffect(Unit) { viewModel.ensureEpgLists() }

    val listState = rememberLazyListState()
    val buttonsFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val panelScope = rememberCoroutineScope()
    var listHasFocus by remember { mutableStateOf(false) }
    // Each logo's own highlight handle, and which one has it. Up and Down in the list are moved
    // here, one row at a time: left to Android, holding Up raced ahead of the rows being drawn
    // and the highlight jumped out of the panel into the guide behind it.
    val rowFocus = remember { HashMap<Int, FocusRequester>() }
    fun rowRequester(i: Int): FocusRequester = if (i == 0) firstFocus else rowFocus.getOrPut(i) { FocusRequester() }
    var focusIndex by remember { mutableIntStateOf(0) }
    // Came into the list and haven't moved yet: when more logos arrive (the libraries come a
    // moment after your playlists'), the top one stays highlighted. Without this the highlight
    // was left on whichever row it had been on, often the one in use far down the list.
    var holdTop by remember { mutableStateOf(false) }
    /** Where each logo is in the list (headings take places too). */
    val lazyIndexOf = remember(choices) {
        val out = ArrayList<Int>()
        var at = 0
        var last = -1
        choices.orEmpty().forEach { c ->
            if (c.group != last) { last = c.group; at++ }
            out += at
            at++
        }
        out
    }
    fun moveInList(delta: Int) {
        val n = choices?.size ?: 0
        if (n == 0) return
        val target = focusIndex + delta
        if (target < 0) { runCatching { buttonsFocus.requestFocus() }; return }
        if (target >= n) return
        holdTop = false
        focusIndex = target
        panelScope.launch {
            val li = lazyIndexOf.getOrNull(target) ?: return@launch
            val visible = listState.layoutInfo.visibleItemsInfo
            val shown = visible.firstOrNull { it.index == li }
            val fully = shown != null && shown.offset >= listState.layoutInfo.viewportStartOffset &&
                shown.offset + shown.size <= listState.layoutInfo.viewportEndOffset
            if (!fully) {
                // Off screen (or half): bring it in, a row of room above it going up, below going down.
                val firstVisible = visible.firstOrNull()?.index ?: 0
                val lastVisible = visible.lastOrNull()?.index ?: 0
                val rows = (lastVisible - firstVisible).coerceAtLeast(1)
                listState.scrollToItem(if (delta < 0) (li - 1).coerceAtLeast(0) else (li - rows + 2).coerceAtLeast(0))
                androidx.compose.runtime.withFrameNanos { }
            }
            runCatching { rowRequester(target).requestFocus() }
        }
    }
    /**
     * Into the list of logos, on its first one: scrolled to the top first and given a moment to
     * be laid out (asking a row that wasn't laid out yet did nothing, and the highlight stayed
     * stuck on the buttons); then, if that still didn't take, the normal move down.
     */
    fun focusList() {
        if (choices.isNullOrEmpty()) return
        holdTop = true
        focusIndex = 0
        panelScope.launch {
            runCatching { listState.scrollToItem(0) }
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            runCatching { firstFocus.requestFocus() }
            androidx.compose.runtime.withFrameNanos { }
            if (!listHasFocus) focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
        }
    }
    var initialFocusDone by remember { mutableStateOf(false) }
    LaunchedEffect(choices != null) {
        if (choices == null || initialFocusDone) return@LaunchedEffect
        initialFocusDone = true
        delay(60)
        if (!choices.isNullOrEmpty()) focusList() else runCatching { buttonsFocus.requestFocus() }
    }
    // Another channel picked in the guide: its logos from the top.
    LaunchedEffect(channel.key) { focusIndex = 0; runCatching { listState.scrollToItem(0) } }
    LaunchedEffect(choices) {
        if (holdTop && listHasFocus && !choices.isNullOrEmpty()) focusList()
    }
    // Right from the guide's channels: into the panel (once its logos are there).
    LaunchedEffect(focusTick) {
        if (focusTick == 0) return@LaunchedEffect
        delay(40)
        androidx.compose.runtime.snapshotFlow { choices }.first { it != null }
        if (!choices.isNullOrEmpty()) focusList() else runCatching { buttonsFocus.requestFocus() }
    }

    val amoled = NuvioTheme.colors.BackgroundElevated == Color.Black
    val classic = style == LiveMenuStyle.CLASSIC
    val panelShape = if (classic) androidx.compose.ui.graphics.RectangleShape
    else RoundedCornerShape(com.nuvio.tv.ui.theme.NuvioComponents.tokens.sidebar.panelRadius)
    val panelBackground = when {
        classic -> NuvioTheme.colors.Background
        amoled -> Color.Black
        style == LiveMenuStyle.MODERN_BLUR -> NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.65f)
        else -> NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.97f)
    }
    val panelBlur = NuvioTheme.effects.blurPanel

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(if (classic) 460.dp else 500.dp)
            .then(if (classic) Modifier else Modifier.padding(top = 24.dp, bottom = 16.dp, end = 20.dp))
            .clip(panelShape)
            .then(
                if (style == LiveMenuStyle.MODERN_BLUR) {
                    Modifier.hazeEffect(state = hazeState) {
                        blurRadius = panelBlur
                        noiseFactor = 0.04f
                        inputScale = dev.chrisbanes.haze.HazeInputScale.Fixed(0.66f)
                    }
                } else Modifier
            )
            .background(panelBackground, panelShape)
            .then(if (!classic) Modifier.border(1.dp, NuvioTheme.colors.Border.copy(alpha = 0.9f), panelShape) else Modifier)
            .padding(horizontal = if (classic) NuvioTheme.spacing.card.outer else 16.dp, vertical = 20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
            Column(Modifier.weight(1f)) {
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_change_logo), size = 24.sp, weight = FontWeight.ExtraBold)
                val sub = listOfNotNull(
                    channel.name,
                    androidx.compose.ui.res.stringResource(if (picked) com.nuvio.tv.R.string.iptv_guide_using_your_pick else com.nuvio.tv.R.string.iptv_guide_using_own_logo),
                    query.takeIf { it.isNotBlank() }?.let { "\"$it\"" }
                ).joinToString("  ·  ")
                LiveText(sub, color = NuvioTheme.colors.TextSecondary, size = 13.sp, marquee = true)
            }
            // The logo it has now.
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(guideSurface()).padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) { ChannelLogo(channel.logo, backup = channel.logoBackup, size = 34.dp) }
        }
        Spacer(Modifier.height(14.dp))
        val buttons = listOf<Triple<androidx.compose.ui.graphics.vector.ImageVector, String, () -> Unit>>(
            Triple(Icons.Default.Search, androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nav_search)) { searchOpen = true },
            Triple(Icons.Default.PhoneAndroid, androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_from_phone)) { phoneOpen = true },
            Triple(Icons.Default.Refresh, androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_its_own)) { viewModel.setChannelLogo(channel, null) },
            Triple(Icons.Default.Tune, androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_sources)) { sourcesOpen = true }
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEachIndexed { i, (icon, label, action) ->
                EpgPanelButton(
                    icon = icon,
                    label = label,
                    style = style,
                    modifier = Modifier
                        .weight(1f)
                        .then(if (i == 0) Modifier.focusRequester(buttonsFocus) else Modifier)
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                e.key == Key.DirectionLeft && i == 0 -> true
                                e.key == Key.DirectionRight && i == buttons.lastIndex -> true
                                e.key == Key.DirectionUp -> true
                                e.key == Key.DirectionDown -> { focusList(); true }
                                else -> false
                            }
                        },
                    onClick = action
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(NuvioTheme.colors.Border.copy(alpha = 0.5f)))
        Spacer(Modifier.height(8.dp))

        val list = choices.orEmpty()
        if (choices == null) {
            LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_finding_logos), modifier = Modifier.padding(12.dp), color = NuvioTheme.colors.TextSecondary)
        } else if (list.isEmpty() && !libraryLoading) {
            LiveText(
                if (query.isBlank()) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_logos_found)
                else androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_logos_match, query),
                modifier = Modifier.padding(12.dp), color = NuvioTheme.colors.TextSecondary, maxLines = 3
            )
        }
        // Group headings, resolved here (the list's own scope below isn't composable).
        val fromPlaylistsText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_from_playlists)
        val fromGuidesText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_from_guides)
        val tmdbLogosText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_tmdb_logos)
        val logoLibrariesText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_logo_libraries)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onFocusChanged { listHasFocus = it.hasFocus }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        // Left: back to the guide's channels, to pick the next one (the panel follows).
                        Key.DirectionLeft -> { holdTop = false; onLeft(); true }
                        Key.DirectionRight -> true
                        Key.DirectionUp -> { moveInList(-1); true }
                        Key.DirectionDown -> { moveInList(1); true }
                        else -> false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            var lastGroup = -1
            list.forEachIndexed { index, choice ->
                if (choice.group != lastGroup) {
                    lastGroup = choice.group
                    val heading = when (choice.group) {
                        com.nuvio.tv.livetv.data.LogoChoice.PLAYLISTS -> fromPlaylistsText
                        com.nuvio.tv.livetv.data.LogoChoice.GUIDES -> fromGuidesText
                        com.nuvio.tv.livetv.data.LogoChoice.TMDB -> tmdbLogosText
                        else -> logoLibrariesText
                    }
                    item(key = "h$heading") {
                        LiveText(heading, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp),
                            color = NuvioTheme.colors.TextSecondary, size = 12.sp, weight = FontWeight.Bold)
                    }
                }
                item(key = "l" + choice.url) {
                    LogoChoiceRow(
                        choice = choice,
                        inUse = choice.url == channel.logo,
                        modifier = Modifier.focusRequester(rowRequester(index))
                            .onFocusChanged { if (it.isFocused) focusIndex = index },
                        onClick = { viewModel.setChannelLogo(channel, choice.url) }
                    )
                }
            }
            if (libraryLoading) item(key = "loading") {
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_looking_in_libraries), modifier = Modifier.padding(12.dp), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
            }
        }
    }

    if (searchOpen) {
        TextInputDialog(
            title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_search_logos),
            initial = query.ifBlank { epgSearchSeed(channel.name) },
            hint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_channel_name),
            confirmLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nav_search),
            onDismiss = { searchOpen = false },
            onConfirm = { q -> query = q.trim(); searchOpen = false }
        )
    }
    if (sourcesOpen) {
        LogoSourcesDialog(
            off = logoSourcesOff.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            onToggle = { key ->
                viewModel.updateSettings { s ->
                    val now = s.logoSourcesOff.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    s.copy(logoSourcesOff = (if (key in now) now - key else now + key).sorted().joinToString(","))
                }
            },
            onDismiss = { sourcesOpen = false }
        )
    }
    if (phoneOpen) {
        LogoFromPhoneDialog(
            channelName = channel.name,
            onDismiss = { phoneOpen = false },
            onUrl = { url -> viewModel.setChannelLogo(channel, url); phoneOpen = false }
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
/** Where Change Logo looks: each source on or off (saved, and synced like other settings). */
@Composable
internal fun LogoSourcesDialog(off: Set<String>, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    val sources = listOf(
        "tv-logos" to androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_tv_logos_library),
        "iptv-org" to androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_iptv_org_library),
        "tmdb" to androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_tmdb_logos),
        "playlists" to androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_your_playlists),
        "guides" to androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_your_guides)
    )
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 520.dp) {
        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_logo_sources), size = 20.sp, weight = FontWeight.Bold)
        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_logo_sources_hint), color = NuvioTheme.colors.TextSecondary, size = 13.sp, maxLines = 2)
        Spacer(Modifier.height(10.dp))
        sources.forEachIndexed { i, (key, label) ->
            val on = key !in off
            LiveFocusRow(
                modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                onClick = { onToggle(key) }
            ) { f ->
                LiveText(label, color = focusedTextColor(f), size = 16.sp, modifier = Modifier.weight(1f))
                LiveText(androidx.compose.ui.res.stringResource(if (on) com.nuvio.tv.R.string.tv_setup_on else com.nuvio.tv.R.string.tv_setup_off), color = if (on) NuvioTheme.colors.Secondary else focusedSecondaryTextColor(f), size = 15.sp, weight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(6.dp))
        MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_done), onClick = onDismiss)
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

@Composable
private fun LogoChoiceRow(choice: com.nuvio.tv.livetv.data.LogoChoice, inUse: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = epgTileColors(focused, inUse)
    val shape = RoundedCornerShape(liveCorner())
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.background)
            .border(
                if (focused) 2.dp else 1.dp,
                when {
                    focused -> colors.border
                    inUse -> NuvioTheme.colors.Secondary.copy(alpha = 0.8f)
                    else -> Color.Transparent
                },
                shape
            )
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The logo as the guide shows it: on the guide's own dark background (loads as you scroll).
        Box(
            Modifier.width(112.dp).height(60.dp).clip(RoundedCornerShape(8.dp)).background(guideSurface()),
            contentAlignment = Alignment.Center
        ) { ChannelLogo(choice.url, 40.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            LiveText(choice.name, color = colors.text, size = 15.sp, weight = FontWeight.SemiBold, marquee = focused)
            LiveText(choice.from, color = focusedSecondaryTextColor(focused), size = 12.sp)
        }
        if (inUse) {
            Spacer(Modifier.width(8.dp))
            LiveTag(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_assign_epg_tag_in_use), NuvioTheme.colors.Secondary, NuvioTheme.colors.OnSecondary)
        }
    }
}

/** A logo's address typed on a phone: a QR code opens a small page on the home network. */
@Composable
internal fun LogoFromPhoneDialog(channelName: String, onDismiss: () -> Unit, onUrl: (String) -> Unit) {
    var received by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var handle by remember { mutableStateOf<com.nuvio.tv.livetv.crash.PhoneInputServer.Handle?>(null) }
    var noNetwork by remember { mutableStateOf(false) }
    // For the phone page's text and the problem message (set from effects below).
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.DisposableEffect(Unit) {
        val h = com.nuvio.tv.livetv.crash.PhoneInputServer.start(
            title = context.getString(com.nuvio.tv.R.string.iptv_guide_logo_for, channelName),
            prompt = context.getString(com.nuvio.tv.R.string.iptv_guide_logo_phone_prompt),
            placeholder = "https://…/logo.png",
            sendLabel = context.getString(com.nuvio.tv.R.string.iptv_phone_send),
            sentMessage = context.getString(com.nuvio.tv.R.string.iptv_phone_sent),
            nothingMessage = context.getString(com.nuvio.tv.R.string.iptv_phone_nothing_to_send)
        ) { v -> received = v }
        handle = h
        noNetwork = h == null
        onDispose { h?.stop() }
    }
    LaunchedEffect(received) {
        val v = received ?: return@LaunchedEffect
        if (v.startsWith("http://", true) || v.startsWith("https://", true)) onUrl(v)
        else problem = context.getString(com.nuvio.tv.R.string.iptv_guide_logo_bad_url)
    }
    val qr = remember(handle?.url) {
        handle?.url?.let { runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(it, 360) }.getOrNull() }
    }
    LiveDialog(onDismiss = onDismiss, width = 620.dp) {
        LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_logo_from_phone), size = 20.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        if (noNetwork) {
            LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_logo_connect_wifi), color = NuvioTheme.colors.TextSecondary, size = 14.sp, maxLines = 3)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                qr?.let {
                    androidx.compose.foundation.Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.size(170.dp).background(Color.White).padding(6.dp)
                    )
                }
                Column(Modifier.weight(1f)) {
                    LiveText(
                        androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_logo_phone_steps),
                        color = NuvioTheme.colors.TextSecondary, size = 14.sp, maxLines = 6
                    )
                    handle?.url?.let { LiveText(it.removePrefix("http://"), size = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
                    problem?.let { LiveText(it, color = LIVE_RED, size = 13.sp, maxLines = 3, modifier = Modifier.padding(top = 8.dp)) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_close), onClick = onDismiss)
    }
}

/**
 * A part of the guide screen in a function of its own. The guide screen's body was one block of
 * code too big for Android to compile (over its size limit, so it always ran in the slow,
 * interpreted way), and all of it ran again at every key press. In parts, each part is compiled
 * and can run again on its own. [ColumnPart] and [RowPart] are the same inside a Column and a Row
 * (their content can still use weight and alignment).
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.BoxPart(
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) = content()

/** [BoxPart] inside a Column. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ColumnPart(
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) = content()

/** [BoxPart] inside a Row. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.RowPart(
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) = content()

/** Hide all / show all while managing visibility: asked first. */
private enum class BulkVisibility { HIDE_GROUPS, SHOW_GROUPS, HIDE_CHANNELS, SHOW_CHANNELS }

/**
 * Fix match for a guide listing: pick the right show or movie when the poster (or what Find &
 * stream opens) is a different title with the same name. The pick is kept per name, so every
 * airing of it on any channel, and its recordings, use it.
 */
@Composable
internal fun GuideFixMatch(viewModel: LiveTvViewModel, program: EpgProgram, channel: LiveChannel, onDone: () -> Unit) {
    val fix = viewModel.fixFor(program.title)
    val hint = com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(program, channel)
    val series = hint?.takeIf { it.strong }?.let { it.kind == com.nuvio.tv.livetv.data.LiveTvPosterResolver.Kind.SERIES }
    val query = if (series == true) com.nuvio.tv.livetv.data.LiveTvPosterResolver.searchTitleFor(program, channel) else program.title
    FixMatchDialog(
        title = program.title,
        initialQuery = fix?.meta?.name ?: LiveTvSearchBridge.cleanTitle(query).ifBlank { query },
        initialSeries = series,
        initialYear = if (series == true) null else program.year,
        scopeNote = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_fix_match_scope),
        hasFix = fix != null,
        current = com.nuvio.tv.livetv.data.TitleMatchFixes.currentOf(fix),
        search = { q, kind, year -> viewModel.searchMatches(q, kind, year) },
        onPick = { c -> viewModel.setMatch(program.title, c); onDone() },
        onReset = { viewModel.setMatch(program.title, null); onDone() },
        onDismiss = onDone
    )
}
