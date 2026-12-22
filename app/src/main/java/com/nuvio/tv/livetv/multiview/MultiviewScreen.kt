package com.nuvio.tv.livetv.multiview

import com.nuvio.tv.remote.RemoteAction
import com.nuvio.tv.remote.RemoteScreen
import com.nuvio.tv.remote.host.RemoteActionHost

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import com.nuvio.tv.data.watchstats.WatchStatsSession
import com.nuvio.tv.livetv.player.watchStatsActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.SportsBadge
import com.nuvio.tv.livetv.sports.SportsLaunch
import com.nuvio.tv.livetv.sports.SportsLook
import com.nuvio.tv.livetv.sports.SportsWatchLaunch
import com.nuvio.tv.livetv.sports.SportsWatchViewModel
import com.nuvio.tv.livetv.sports.sportsFrame
import com.nuvio.tv.livetv.ui.ChannelLogo
import com.nuvio.tv.livetv.ui.guideBackdrop
import com.nuvio.tv.livetv.ui.KeepScreenAwake
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTextField
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The channel picker and Sports games share one session. Leaving it hands the selected stream to the
 * fullscreen player through [onSingle], or uses [onBack] when there is nothing to resume.
 * Selections live only for this screen visit. Navigation and saved state contain no stream links.
 */
@Composable
fun MultiviewScreen(
    onBack: () -> Unit,
    startOnSports: Boolean = false,
    onSingle: () -> Unit = onBack,
    reopenSportsStrip: Boolean = false,
    /** Opens a game's page in the Sports hub; Back there returns here (see [MultiviewReturn]). */
    onOpenGame: (String) -> Unit = {},
    viewModel: MultiviewViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val profileId by viewModel.activeProfileId.collectAsStateWithLifecycle()
    val openingProfile = remember { profileId }
    // Back from a game's page in the Sports hub: the layout, panes and panel as they were.
    val restore = remember { MultiviewReturn.take(startOnSports, openingProfile) }
    val profileExitRequested = remember { booleanArrayOf(false) }
    val latestOnBack by rememberUpdatedState(onBack)
    // Channels set aside with "Add to Multiview" (or the play bar's Multiview button).
    val queued = remember { MultiviewQueue.take() }
    val openingChannel = remember { MultiviewQueue.takePrimary(openingProfile) }
    val request = remember { if (startOnSports) SportsWatchLaunch.take() else null }
    val originalKey = remember {
        val playing = viewModel.playback.state.value
        val liveKey = playing.takeIf {
            it.catchupTitle == null && viewModel.playback.recordingPlayback.value == null
        }?.channelKey
        (restore?.originalKey ?: request?.channelKey ?: openingChannel ?: liveKey)?.let(ChannelPlacement::baseKeyOf)
    }
    val originalEvent = remember {
        restore?.originalEvent ?: request?.eventId ?: SportsLaunch.pickedGame(originalKey)
    }
    val initialChannels = remember {
        if (restore == null) MultiviewInitialChannels(originalKey, queued)
        else MultiviewInitialChannels(null, emptyList())
    }
    // The Sports games come from the Sports watch model, created only once the Sports tab is used
    // (so plain Live TV Multiview doesn't pay for it). A game's add-on stream set aside is only
    // known to Sports, so it is loaded right away then (still opening on the Channels tab).
    var sportsUsed by remember {
        mutableStateOf(startOnSports || restore?.sportsMode == true || restore?.events?.isNotEmpty() == true ||
            initialChannels.keys.any { it.startsWith(ADDON_KEY) })
    }
    val sports: SportsWatchViewModel? = if (sportsUsed) hiltViewModel<SportsWatchViewModel>() else null
    val sportsRef = remember { arrayOfNulls<SportsWatchViewModel>(1) }
    SideEffect { sportsRef[0] = sports }
    val sportsAllowed = sports?.allowedChannels?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val games = sports?.games?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val sportsRows = sports?.rows?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val sportsFilters = sports?.filters?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val sportsFilterKey = sports?.filterKey?.collectAsStateWithLifecycle()?.value
    // The first time Sports is used, its games take a while: "Loading games" until they arrive (or 30 s pass).
    val sportsBusy = sports?.busy?.collectAsStateWithLifecycle()?.value ?: false
    var sportsSawBusy by remember { mutableStateOf(false) }
    var sportsWaited by remember { mutableStateOf(false) }
    LaunchedEffect(sportsBusy) { if (sportsBusy) sportsSawBusy = true }
    LaunchedEffect(sportsUsed) {
        if (sportsUsed) {
            delay(30_000L)
            sportsWaited = true
        }
    }
    val loadingGames = sportsUsed && !sportsWaited && sportsRows.none { it.games.isNotEmpty() } && (sportsBusy || !sportsSawBusy)
    val keepListOpen by viewModel.keepListOpen.collectAsStateWithLifecycle()
    val hideScores = sports?.settings?.collectAsStateWithLifecycle()?.value?.hideScores ?: false
    // Kept current every composition: the session asks it when a pane's channel won't play.
    val backupRef = remember { arrayOfNulls<(Int, LiveChannel, Set<String>) -> LiveChannel?>(1) }
    val session = remember {
        val preferredLayout = request?.let { r -> MultiviewLayout.entries.first { it.paneCount == r.panes.coerceIn(1, 4) } }
            ?: restore?.layout
            ?: MultiviewLayoutMemory.load(context.applicationContext)
            ?: MultiviewLayout.TWO
        MultiviewPlaybackSession(
            context.applicationContext, viewModel.playback,
            initialLayout = initialChannels.layout(
                preferredLayout, minimumPanes = when {
                    request != null || restore != null -> preferredLayout.paneCount
                    queued.isNotEmpty() -> 2
                    originalKey != null -> maxOf(2, preferredLayout.paneCount)
                    else -> preferredLayout.paneCount
                },
            ),
            mayPlayChannel = { channel ->
                viewModel.activeProfileId.value == openingProfile &&
                    (viewModel.allowedChannels.value.any { it == channel } || sportsRef[0]?.mayPlay(channel) == true)
            },
            autoReconnect = { viewModel.autoReconnect.value },
            findBackup = { paneId, failed, tried -> backupRef[0]?.invoke(paneId, failed, tried) })
    }
    val state by session.state.collectAsStateWithLifecycle()
    val soundPaused = state.isForeground && state.panes.any { it.channelKey != null } && !state.hasAudioFocus
    val allowedChannels by viewModel.allowedChannels.collectAsStateWithLifecycle()
    // Playlist channels plus what Sports adds (its own sources), for validating and showing the panes.
    val validChannels = remember(allowedChannels, sportsAllowed) {
        if (sportsAllowed.isEmpty()) allowedChannels else (allowedChannels + sportsAllowed).distinctBy { it.key }
    }
    fun validNow(): List<LiveChannel> {
        val extra = sportsRef[0]?.allowedChannels?.value.orEmpty()
        val live = viewModel.allowedChannels.value
        return if (extra.isEmpty()) live else (live + extra).distinctBy { it.key }
    }
    val pickerGroups by viewModel.pickerGroups.collectAsStateWithLifecycle()
    var pickerGroup by remember { mutableStateOf(restore?.group) }
    var sportsMode by remember { mutableStateOf(startOnSports || restore?.sportsMode == true) }
    val paneEvents = remember {
        mutableStateMapOf<Int, String>().apply {
            restore?.events?.let { putAll(it) }
        }
    }
    // The panes' channels to put back (each when its channel is known), and the game the panel opens on.
    val restoreChannels = remember {
        restore?.channels?.withIndex()?.filter { it.value != null }?.associate { it.index to it.value!! }?.toMutableMap()
    }
    var returnGame by remember { mutableStateOf(restore?.gameId) }
    val exitFocus = remember { FocusRequester() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var editorOpen by remember { mutableStateOf(true) }
    var layoutOpen by remember { mutableStateOf(false) }
    var returnFocusToLayoutButton by remember { mutableStateOf(false) }
    var editedPane by remember {
        // Don't briefly offer to replace P1 while its allowed channel list loads.
        mutableIntStateOf(restore?.editedPane ?: initialChannels.keys.size.takeIf { it < state.layout.paneCount } ?: 0)
    }
    val paneFocus = remember { List(4) { FocusRequester() } }
    val editFocus = remember { FocusRequester() }
    val layoutButtonFocus = remember { FocusRequester() }
    val focusScope = rememberCoroutineScope()
    val panelBackground by viewModel.panelBackground.collectAsStateWithLifecycle()
    val backdrop by viewModel.backdrop.collectAsStateWithLifecycle()
    val use24h by viewModel.use24HourClock.collectAsStateWithLifecycle()
    // A minute clock for the panes' "on now" and progress (read from the stored guide, four channels at most).
    val clock by produceState(System.currentTimeMillis()) {
        while (true) { delay(30_000L); value = System.currentTimeMillis() }
    }
    val paneKeys = state.panes.mapNotNull { it.channelKey }
    val paneShows by produceState(emptyMap<String, EpgProgram>(), paneKeys, clock / 60_000L) {
        value = viewModel.nowOn(paneKeys)
    }

    fun leaveChangedProfile() {
        session.release()
        if (!profileExitRequested[0]) {
            profileExitRequested[0] = true
            latestOnBack()
        }
    }

    fun playGame(eventId: String, channelKey: String? = null): Boolean {
        val match = sports?.resolve(eventId, channelKey) ?: return false
        initialChannels.cancel(editedPane)
        paneEvents[editedPane] = eventId
        SportsLaunch.openedFromSports(eventId)
        session.assignChannel(editedPane, match.channel)
        session.focusPane(editedPane)
        return true
    }

    /** The game playing in this pane and its streams after the current one (the next to try first). */
    fun nextStreams(paneId: Int): Pair<String, List<ChannelMatch>>? {
        val channelKey = state.panes.getOrNull(paneId)?.channelKey
        val eventId = paneEvents[paneId]
            ?: games.firstOrNull { game -> game.channels.any { it.channel.key == channelKey } }?.event?.id
            ?: return null
        val game = games.firstOrNull { it.event.id == eventId } ?: return null
        val streams = game.channels.distinctBy { it.channel.key }
        val at = streams.indexOfFirst { it.channel.key == channelKey }
        return eventId to streams.drop(at + 1)
    }

    // A pane whose channel won't play: the game's next stream (a game pane), else a copy of the
    // channel from another playlist. Follows the "Backup channel" setting, like the single player.
    backupRef[0] = { paneId, failed, tried ->
        if (!viewModel.autoBackup.value) null
        else nextStreams(paneId)?.let { (eventId, candidates) ->
            candidates.asSequence().filter { it.channel.key !in tried }
                .mapNotNull { sports?.resolve(eventId, it.channel.key)?.channel }
                .firstOrNull { it.key !in tried }
        } ?: viewModel.backupFor(failed, tried)
    }

    /** OK on a pane whose stream failed: play the game's next stream there. */
    fun tryAnotherStream(paneId: Int): Boolean {
        val (eventId, candidates) = nextStreams(paneId) ?: return false
        editedPane = paneId
        return candidates.any { playGame(eventId, it.channel.key) }
    }

    fun exitMultiview() {
        if (profileExitRequested[0]) return
        if (viewModel.activeProfileId.value != openingProfile) {
            leaveChangedProfile()
            return
        }
        val selected = session.returnPane()
        val channelKey = selected?.let { session.state.value.panes[it].channelKey } ?: originalKey
        val eventId = (if (selected != null) paneEvents[selected] else originalEvent)
            ?: games.firstOrNull { game -> game.channels.any { it.channel.key == channelKey } }?.event?.id
        val sportsSource = channelKey != null &&
            viewModel.allowedChannels.value.none { it.key == channelKey } &&
            (startOnSports || eventId != null || channelKey.startsWith(ADDON_KEY))
        profileExitRequested[0] = true
        session.finish(selected)
        if (channelKey != null) {
            // Only the Sports Hub starts on Sports without a Live TV strip to reopen.
            // Switching tabs or choosing a different pane must not change the return page.
            SportsWatchLaunch.returnToSingle(
                openingProfile, channelKey, eventId, sportsSource, reopenSportsStrip,
                returnToSports = startOnSports && !reopenSportsStrip
            )
            onSingle()
        } else onBack()
    }

    KeepScreenAwake(on = true)
    // How often this screen is really redrawn (it should sit still while the panes play).
    com.nuvio.tv.livetv.ui.FrameMeter("Multiview")
    DisposableEffect(sports) {
        val lease = sports?.acquireViewing()
        onDispose { lease?.close() }
    }
    DisposableEffect(session, lifecycleOwner) {
        if (!profileExitRequested[0] && viewModel.activeProfileId.value == openingProfile) {
            session.offerLivePlayer(originalKey.takeIf { restore == null })
        }
        fun foreground() {
            if (profileExitRequested[0]) return
            // UI collectors can still contain the previous foreground snapshot at ON_RESUME.
            if (viewModel.activeProfileId.value != openingProfile) {
                leaveChangedProfile()
                return
            }
            session.validateAllowedChannels(validNow())
            session.onForeground()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> foreground()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> session.onBackground()
                else -> Unit
            }
        }
        // The observer receives ON_RESUME as soon as it joins an already resumed owner.
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            session.release()
        }
    }
    LaunchedEffect(profileId) {
        if (profileId != openingProfile) {
            leaveChangedProfile()
        }
    }
    LaunchedEffect(allowedChannels, sportsAllowed) {
        if (profileExitRequested[0] || viewModel.activeProfileId.value != openingProfile) return@LaunchedEffect
        // Includes parental and visibility filtering; refreshes changed source details by key.
        session.validateAllowedChannels(validChannels)
        if (restoreChannels != null && restoreChannels.isNotEmpty() && validChannels.isNotEmpty()) {
            restoreChannels.entries.toList().forEach { (pane, channelKey) ->
                validChannels.firstOrNull { it.key == channelKey }?.let {
                    session.assignChannel(pane, it)
                    restoreChannels.remove(pane)
                }
            }
            restore?.focusedPane?.let { session.focusPane(it.coerceIn(0, session.state.value.layout.paneCount - 1)) }
        }
        val assigned = initialChannels.assignReady { pane, key ->
            val channel = allowedChannels.firstOrNull { it.key == key }
                ?: sportsAllowed.firstOrNull { it.key == key }?.takeIf { sports?.mayPlay(it) == true }
                ?: return@assignReady false
            session.assignChannel(pane, channel)
            val accepted = session.state.value.panes.getOrNull(pane)?.channelKey == key
            if (accepted && pane == 0 && key == originalKey) originalEvent?.let { paneEvents[0] = it }
            accepted
        }
        if (editorOpen && editedPane in assigned) {
            val nextEmpty = session.state.value.panes.indexOfFirst { it.channelKey == null }
            if (nextEmpty >= 0) editedPane = nextEmpty else editorOpen = false
        }
    }
    LaunchedEffect(editorOpen, layoutOpen, state.layout) {
        if (!editorOpen && !layoutOpen) {
            val restoreLayoutFocus = returnFocusToLayoutButton
            returnFocusToLayoutButton = false
            if (!restoreLayoutFocus || !layoutButtonFocus.requestFocus()) {
                paneFocus[state.focusedPane].requestFocus()
            }
        }
    }
    // One pane grown to fill the screen. The others keep playing (silently) underneath, so going
    // back to all panes is instant. Never saved: it is a temporary zoom, not a layout.
    var zoomedPane by remember { mutableStateOf<Int?>(null) }
    val fullPane = zoomedPane?.takeIf { it < state.layout.paneCount }
    fun makePrimary(pane: Int) {
        val primaryEvent = paneEvents[0]
        val selectedEvent = paneEvents[pane]
        if (!session.makePrimary(pane)) return
        initialChannels.cancel(0)
        initialChannels.cancel(pane)
        if (primaryEvent == null) paneEvents.remove(pane) else paneEvents[pane] = primaryEvent
        if (selectedEvent == null) paneEvents.remove(0) else paneEvents[0] = selectedEvent
        editedPane = 0
        zoomedPane = null
        editorOpen = false
        focusScope.launch {
            withFrameNanos { }
            if (!profileExitRequested[0] && !editorOpen && !layoutOpen) paneFocus[0].requestFocus()
        }
    }
    val trackViewing by viewModel.watchStats.trackingEnabled.collectAsStateWithLifecycle()
    if (trackViewing) {
        val statsScope = rememberCoroutineScope()
        val viewing = remember { WatchStatsSession(viewModel.watchStats, statsScope) }
        val pane = state.panes.getOrNull(fullPane ?: state.focusedPane)
        val channelKey = pane?.channelKey
        val activity = remember(channelKey, validChannels, profileId) {
            validChannels.firstOrNull { it.key == channelKey && profileId == openingProfile }
                ?.watchStatsActivity(profileId)
        }
        DisposableEffect(viewing) { onDispose { viewing.close() } }
        SideEffect {
            viewing.update(activity, state.isForeground && pane != null && pane.isPlaying && !pane.isBuffering)
        }
    }
    fun paneHasVideo(id: Int) = state.panes.getOrNull(id)?.let { it.channelKey != null || it.error != null } == true
    fun applyLayout(layout: MultiviewLayout) {
        zoomedPane = null
        initialChannels.cancelFrom(layout.paneCount)
        session.setLayout(layout)
        MultiviewLayoutMemory.save(context.applicationContext, layout)
        editedPane = editedPane.coerceIn(0, layout.paneCount - 1)
    }
    // The top bar, the pane names and the pane edges all show and fade together: one timer, restarted
    // by the remote. Back hides them at once (overlaysDismissed) instead of waiting for the timer.
    var barTick by remember { mutableIntStateOf(0) }
    var barFocused by remember { mutableStateOf(false) }
    var overlaysShown by remember { mutableStateOf(true) }
    var overlaysDismissed by remember { mutableStateOf(false) }
    val overlaysStay = multiviewOverlaysStay(barFocused, pickerOpen = editorOpen || layoutOpen)
    LaunchedEffect(barTick, overlaysStay, overlaysDismissed) {
        if (overlaysDismissed && !overlaysStay) {
            overlaysShown = false
        } else {
            overlaysShown = true
            if (!overlaysStay) {
                delay(MULTIVIEW_OVERLAY_MS)
                overlaysShown = false
            }
        }
    }
    LaunchedEffect(state.focusedPane) { barTick++ }
    // An arrow that only brought the overlays back: its repeats and release are swallowed too.
    var wakeKey by remember { mutableStateOf<Key?>(null) }
    fun showFullScreen(pane: Int?) {
        zoomedPane = pane
        overlaysDismissed = false
        barTick++
        (pane ?: state.focusedPane).let { paneFocus[it.coerceIn(0, state.layout.paneCount - 1)].requestFocus() }
    }
    LaunchedEffect(editorOpen) { if (!editorOpen) returnGame = null }
    // A picker that closed on OK (a channel picked while OK is held): the rest of that press would reach
    // the pane underneath and count as "Hold OK: full screen". It is swallowed until OK is let go; a
    // pause in the key repeats means OK was already let go elsewhere, so a new press goes through.
    val okLeftover = remember { longArrayOf(-1L) }
    LaunchedEffect(editorOpen, layoutOpen) {
        if (!editorOpen && !layoutOpen) okLeftover[0] = android.os.SystemClock.uptimeMillis()
    }
    // The pane that has just become full screen can only take the highlight once the screen has updated.
    LaunchedEffect(fullPane) { if (!editorOpen && !layoutOpen) fullPane?.let { paneFocus[it].requestFocus() } }
    fun paneClick(paneId: Int) {
        // A failed game stream tries the game's next stream; otherwise OK opens the picker.
        // OK on the same video is also an explicit retry after audio-focus loss.
        val failed = state.panes.getOrNull(paneId)?.error != null
        if (!(failed && tryAnotherStream(paneId))) {
            session.focusPane(paneId)
            editedPane = paneId
            editorOpen = true
        }
    }
    RemoteActionHost(
        screen = RemoteScreen.MULTIVIEW,
        enabled = !editorOpen && !layoutOpen && !barFocused && state.isForeground && !profileExitRequested[0]
    ) { action ->
        when (action) {
            RemoteAction.CHANGE_PANE -> { paneClick(state.focusedPane); true }
            RemoteAction.EXPAND_PANE -> {
                if (fullPane != null || paneHasVideo(state.focusedPane)) {
                    showFullScreen(if (fullPane != null) null else state.focusedPane)
                } else com.nuvio.tv.livetv.record.LiveTvNotice.show(
                    context.getString(com.nuvio.tv.R.string.remote_action_unavailable))
                true
            }
            RemoteAction.NEXT_AUDIO_PANE -> {
                val playingPanes = state.panes.filter { it.channelKey != null }.map { it.id }
                if (playingPanes.isEmpty()) com.nuvio.tv.livetv.record.LiveTvNotice.show(
                    context.getString(com.nuvio.tv.R.string.remote_action_unavailable))
                else {
                    val at = playingPanes.indexOf(state.focusedPane)
                    val next = playingPanes[(at + 1).mod(playingPanes.size)]
                    session.focusPane(next)
                    if (fullPane != null) showFullScreen(next)
                    else runCatching { paneFocus[next].requestFocus() }
                }
                true
            }
            RemoteAction.OPTIONS -> {
                returnFocusToLayoutButton = false
                layoutOpen = true
                true
            }
            RemoteAction.NONE -> true
            else -> false
        }
    }
    val barAlpha by animateFloatAsState(if (overlaysShown) 1f else 0f, tween(450), label = "multiviewBar")
    BackHandler {
        when (multiviewBackAction(editorOpen, overlaysShown, fullScreen = fullPane != null)) {
            MultiviewBack.CLOSE_PICKER -> editorOpen = false
            MultiviewBack.ALL_PANES -> showFullScreen(null)
            MultiviewBack.HIDE_OVERLAYS -> {
                // Leave the bar first, so the highlight is never on a button that has faded away.
                if (barFocused) paneFocus[state.focusedPane].requestFocus()
                overlaysDismissed = true
            }
            MultiviewBack.LEAVE -> exitMultiview()
        }
    }

    Box(
        Modifier.fillMaxSize().guideBackdrop(backdrop).multiviewBackdrop(backdrop).onPreviewKeyEvent { event ->
            if (okLeftover[0] >= 0 && (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter)) {
                val native = event.nativeKeyEvent
                val newPress = event.type == KeyEventType.KeyDown && native.repeatCount == 0 &&
                    native.eventTime - okLeftover[0] > OK_LEFTOVER_GAP_MS
                if (newPress) okLeftover[0] = -1L
                else {
                    okLeftover[0] = if (event.type == KeyEventType.KeyUp) -1L else native.eventTime
                    return@onPreviewKeyEvent true
                }
            }
            val arrow = event.key == Key.DirectionLeft || event.key == Key.DirectionRight ||
                event.key == Key.DirectionUp || event.key == Key.DirectionDown
            // With the overlays hidden, the first arrow only brings them back: it must not also move
            // the highlight (and the sound) to another pane.
            // In full screen Left/Right flip to the next pane straight away: there is no highlight to lose.
            val flips = fullPane != null && (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)
            val wakeOnly = arrow && !flips && event.type == KeyEventType.KeyDown && !overlaysShown
            if (wakeOnly) wakeKey = event.key
            // Back is left out: it hides the overlays or leaves, and must not bring them back first.
            if (event.type == KeyEventType.KeyDown && event.key != Key.Back) {
                overlaysDismissed = false
                barTick++
            }
            if (event.key == wakeKey) {
                val swallow = wakeOnly || event.type == KeyEventType.KeyUp || event.nativeKeyEvent.repeatCount > 0
                if (event.type == KeyEventType.KeyUp) wakeKey = null
                if (swallow) return@onPreviewKeyEvent true
            }
            if (event.key == Key.Menu) {
                if (event.type == KeyEventType.KeyDown) {
                    editedPane = state.focusedPane
                    editorOpen = true
                }
                true
            } else false
        }
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(if (fullPane != null) 0.dp else 6.dp)) {
            val availableWidth = maxWidth
            val availableHeight = maxHeight
            val bounds = multiviewPaneBounds(state.layout)
            state.panes.forEach { pane ->
                // Keep the video view with its player when the pane changes position.
                key(pane.player ?: pane.id) {
                    val isFull = fullPane == pane.id
                    val rect = if (isFull) MultiviewPaneBounds(pane.id, 0f, 0f, 1f, 1f) else bounds.first { it.id == pane.id }
                    // Hold OK: full screen (and back). A short OK still does what it always did.
                    var okDown by remember { mutableStateOf(false) }
                    var okHeld by remember { mutableStateOf(false) }
                    val logo = remember(validChannels, pane.channelKey) {
                        pane.channelKey?.let { k -> validChannels.firstOrNull { it.key == k }?.logo }
                    }
                    val nextUp = if (pane.error != null) nextStreams(pane.id)?.second else null
                    MultiviewPane(
                        pane = pane,
                        overlaysShown = overlaysShown,
                        fullScreen = isFull,
                        // Two video windows cannot be stacked reliably, so the covered one is put away.
                        hideVideo = fullPane != null && !isFull,
                        hint = when {
                            isFull -> stringResource(R.string.iptv_multiview_hint_back_all_panes)
                            pane.channelKey != null || pane.error != null -> stringResource(R.string.iptv_multiview_hint_hold_ok_full_screen)
                            else -> null
                        },
                        audible = pane.id == state.focusedPane && state.hasAudioFocus,
                        logo = logo,
                        show = pane.channelKey?.let { paneShows[it] },
                        now = clock,
                        use24h = use24h,
                        errorHint = nextUp?.let {
                            when (it.size) {
                                0 -> stringResource(R.string.iptv_multiview_ok_pick_another_game)
                                1 -> stringResource(R.string.iptv_multiview_ok_try_another_stream_next, it.first().channel.name)
                                else -> stringResource(R.string.iptv_multiview_ok_try_another_stream_next_more, it.first().channel.name, it.size - 1)
                            }
                        },
                        emptyHint = if (sportsMode) stringResource(R.string.iptv_multiview_ok_pick_game) else stringResource(R.string.iptv_multiview_ok_pick_channel),
                        modifier = Modifier.offset(availableWidth * rect.left, availableHeight * rect.top)
                            .width(availableWidth * (rect.right - rect.left))
                            .height(availableHeight * (rect.bottom - rect.top)).padding(if (isFull) 0.dp else 4.dp)
                            .zIndex(if (isFull) 1f else 0f)
                            .focusRequester(paneFocus[pane.id])
                            .focusProperties { canFocus = !editorOpen && !layoutOpen && (fullPane == null || isFull) }
                            .onFocusChanged { if (it.isFocused && !editorOpen && !layoutOpen) session.focusPane(pane.id) }
                            .onPreviewKeyEvent { event ->
                                if (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter) {
                                    val native = event.nativeKeyEvent
                                    if (event.type == KeyEventType.KeyDown) {
                                        if (native.repeatCount == 0) { okDown = true; okHeld = false }
                                        else if (okDown && !okHeld && (isFull || paneHasVideo(pane.id))) {
                                            okHeld = true
                                            showFullScreen(if (isFull) null else pane.id)
                                        }
                                        return@onPreviewKeyEvent true
                                    }
                                    if (event.type == KeyEventType.KeyUp) {
                                        val click = okDown && !okHeld
                                        okDown = false
                                        okHeld = false
                                        if (click) paneClick(pane.id)
                                        return@onPreviewKeyEvent true
                                    }
                                }
                                if (isFull && event.key in setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)) {
                                    if (event.type == KeyEventType.KeyDown) when (event.key) {
                                        Key.DirectionUp -> editFocus.requestFocus()
                                        Key.DirectionDown -> { editedPane = pane.id; editorOpen = true }
                                        else -> {
                                            val next = multiviewNextFullPane(
                                                state.panes.filter { it.channelKey != null || it.error != null }.map { it.id },
                                                pane.id, forward = event.key == Key.DirectionRight)
                                            if (next != pane.id) showFullScreen(next)
                                        }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                val direction = when (event.key) {
                                    Key.DirectionLeft -> MultiviewDirection.LEFT
                                    Key.DirectionRight -> MultiviewDirection.RIGHT
                                    Key.DirectionUp -> MultiviewDirection.UP
                                    Key.DirectionDown -> MultiviewDirection.DOWN
                                    else -> null
                                }
                                if (direction == null) false else {
                                    if (event.type == KeyEventType.KeyDown) {
                                        val next = multiviewNextPane(state.layout, pane.id, direction)
                                        if (next == pane.id && direction == MultiviewDirection.UP) editFocus.requestFocus()
                                        else if (next == pane.id && direction == MultiviewDirection.DOWN) {
                                            editedPane = pane.id
                                            editorOpen = true
                                        } else paneFocus[next].requestFocus()
                                    }
                                    true
                                }
                            },
                        onClick = { paneClick(pane.id) }
                    )
                }
            }
        }
        // The control bar floating over the video: the play bar's glass, Sports' buttons.
        val barContent: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
            Column(Modifier.padding(end = 4.dp)) {
                if (com.nuvio.tv.livetv.ui.ModernLook.on) {
                    com.nuvio.tv.livetv.mui.MuiText(stringResource(R.string.sharing_sec_multiview).uppercase(), size = 13, strong = true,
                        color = com.nuvio.tv.livetv.mui.Mui.Dim)
                } else {
                    LiveText(if (startOnSports) stringResource(R.string.iptv_multiview_sports_kicker) else "LIVE TV", size = 9.sp, color = NuvioTheme.colors.TextSecondary)
                    LiveText(stringResource(R.string.sharing_sec_multiview), size = 13.sp, weight = FontWeight.ExtraBold)
                }
            }
            MultiviewLayoutButton(
                stringResource(multiviewLayoutTitle(state.layout)),
                state.layout,
                Modifier.focusRequester(layoutButtonFocus),
            ) {
                returnFocusToLayoutButton = true
                layoutOpen = true
            }
            MultiviewBarDivider()
            val canToggleFullScreen = fullPane != null || paneHasVideo(state.focusedPane)
            MultiviewChip(
                stringResource(R.string.iptv_multiview_streams),
                Modifier.focusRequester(editFocus)
                    .focusProperties { if (!canToggleFullScreen) right = exitFocus },
            ) {
                editedPane = state.focusedPane
                editorOpen = true
            }
            MultiviewChip(if (fullPane != null) stringResource(R.string.iptv_multiview_all_panes) else stringResource(R.string.iptv_multiview_full_screen),
                enabled = canToggleFullScreen) {
                showFullScreen(if (fullPane != null) null else state.focusedPane)
            }
            MultiviewChip(
                stringResource(R.string.iptv_multiview_exit),
                Modifier.focusRequester(exitFocus)
                    .focusProperties { if (!canToggleFullScreen) left = editFocus },
                onClick = ::exitMultiview,
            )
            MultiviewBarDivider()
            val soundText = if (soundPaused) stringResource(R.string.iptv_multiview_paused) else stringResource(R.string.iptv_multiview_sound_pane, state.focusedPane + 1)
            if (com.nuvio.tv.livetv.ui.ModernLook.on) {
                com.nuvio.tv.livetv.mui.MuiText(soundText, size = 13, color = com.nuvio.tv.livetv.mui.Mui.Dim, modifier = Modifier.padding(end = 6.dp))
            } else {
                LiveText(soundText, size = 11.sp, color = NuvioTheme.colors.TextSecondary, modifier = Modifier.padding(end = 6.dp))
            }
        }
        val barKeys = Modifier.onPreviewKeyEvent { event ->
            if (event.key == Key.DirectionDown) {
                if (event.type == KeyEventType.KeyDown) paneFocus[state.focusedPane].requestFocus()
                true
            } else false
        }
        if (com.nuvio.tv.livetv.ui.ModernLook.on) {
            // Modern Interface: the same bar at the design's width (its pills, 34 dp tall, match the board).
            com.nuvio.tv.livetv.mui.MuiPickerHost {
                Box(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.align(Alignment.TopCenter).padding(top = 16.dp)
                            .graphicsLayer { alpha = barAlpha }
                            .onFocusChanged { barFocused = it.hasFocus }
                            .multiviewPanel(panelBackground)
                            .padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
                            .then(barKeys),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                        content = barContent,
                    )
                }
            }
        } else Row(
            Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                .graphicsLayer { alpha = barAlpha }
                .onFocusChanged { barFocused = it.hasFocus }
                .multiviewPanel(panelBackground, RoundedCornerShape(14.dp))
                .padding(start = 14.dp, end = 8.dp, top = 5.dp, bottom = 5.dp)
                .then(barKeys),
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically,
            content = barContent,
        )
        if (soundPaused) {
            LiveText(stringResource(R.string.iptv_multiview_playback_paused), size = 12.sp,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                    .background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 12.dp, vertical = 4.dp))
        }
    }
    if (editorOpen) {
        val pane = editedPane.coerceIn(0, state.layout.paneCount - 1)
        MultiviewChannelPicker(
            state = state,
            paneId = pane,
            // The panel sits on the side away from the pane being filled.
            dockRight = multiviewPaneBounds(state.layout).firstOrNull { it.id == pane }
                ?.let { (it.left + it.right) / 2f <= 0.5f } ?: true,
            optionsSource = allowedChannels,
            groups = pickerGroups,
            channelsIn = viewModel::channelsIn,
            group = pickerGroup,
            onGroup = { pickerGroup = it },
            sportsMode = sportsMode,
            onSportsMode = { on ->
                if (on) sportsUsed = true
                sportsMode = on
            },
            rows = sportsRows,
            filters = sportsFilters,
            filterKey = sportsFilterKey,
            onFilter = { key -> sports?.pickFilter(key) },
            loadingGames = loadingGames,
            selectedEventId = paneEvents[pane]
                ?: games.firstOrNull { game -> game.channels.any { it.channel.key == state.panes.getOrNull(pane)?.channelKey } }?.event?.id,
            hideScores = hideScores,
            onGame = { game -> sports?.resolve(game.event.id) != null },
            onGameFocus = { game -> sports?.lookForStreams(game.event.id) },
            onPlayGame = { game -> playGame(game.event.id) },
            onStream = { game, channelKey -> playGame(game.event.id, channelKey) },
            onGameInfo = { game ->
                // The game's page in the Sports hub; Back there comes back to this panel, on this game.
                MultiviewReturn.save(
                    MultiviewReturn.Snapshot(
                        sports = startOnSports, profile = openingProfile, layout = state.layout,
                        channels = state.panes.map { it.channelKey }, events = paneEvents.toMap(),
                        focusedPane = state.focusedPane, editedPane = editedPane, sportsMode = sportsMode,
                        group = pickerGroup, gameId = game.event.id,
                        originalKey = originalKey, originalEvent = originalEvent
                    )
                )
                onOpenGame(game.event.id)
            },
            startGameId = returnGame,
            panelBackground = panelBackground,
            nowOn = viewModel::nowOn,
            onSelect = { option ->
                // "Keep list open": a new channel fills the pane and the panel stays; OK on the
                // channel already in the pane (or Back) closes it.
                val stay = keepListOpen && option.key != state.panes.getOrNull(editedPane)?.channelKey
                // Recheck against current permissions when OK is pressed, even during a search.
                if (viewModel.activeProfileId.value != openingProfile) { leaveChangedProfile(); editorOpen = false }
                else {
                    viewModel.allowedChannels.value.firstOrNull { it.key == option.key }
                        ?.let {
                            initialChannels.cancel(editedPane)
                            paneEvents.remove(editedPane)
                            session.assignChannel(editedPane, it)
                        }
                    if (!stay) editorOpen = false
                }
            },
            onClear = {
                initialChannels.cancel(editedPane)
                paneEvents.remove(editedPane)
                session.clearPane(editedPane)
            },
            onRetry = { session.retryPane(editedPane) },
            onMakePrimary = if (state.layout.hasLargePrimary && pane != 0 &&
                state.panes.getOrNull(pane)?.channelKey != null) {
                { makePrimary(pane) }
            } else null,
            onClose = { editorOpen = false },
            keepOpen = keepListOpen
        )
    }
    if (layoutOpen) {
        MultiviewLayoutPicker(
            current = state.layout,
            panelBackground = panelBackground,
            onPick = {
                returnFocusToLayoutButton = false
                applyLayout(it)
            },
            onClose = { layoutOpen = false }
        )
    }
}

@Composable
private fun MultiviewBarDivider() {
    Box(Modifier.width(1.dp).height(18.dp).background(SportsLook.Divider))
}

/**
 * Multiview as it was when a game's page in the Sports hub was opened from its panel, kept for the
 * one visit back (channels by key only, nothing about streams). Taken once; ignored for another
 * profile or the other kind of Multiview.
 */
internal object MultiviewReturn {
    class Snapshot(
        val sports: Boolean,
        val profile: Int,
        val layout: MultiviewLayout,
        val channels: List<String?>,
        val events: Map<Int, String>,
        val focusedPane: Int,
        val editedPane: Int,
        val sportsMode: Boolean,
        val group: String?,
        val gameId: String,
        val originalKey: String?,
        val originalEvent: String?,
    )

    @Volatile private var saved: Snapshot? = null

    fun save(snapshot: Snapshot) { saved = snapshot }

    fun take(sports: Boolean, profile: Int): Snapshot? {
        val s = saved
        saved = null
        return s?.takeIf { it.sports == sports && it.profile == profile }
    }
}

/** Key repeats come about every 50 ms; a longer pause after a picker closed means OK was let go. */
private const val OK_LEFTOVER_GAP_MS = 300L

/** Keys of the streams from your sports add-ons (see SportsAddonSource). */
private const val ADDON_KEY = "addon:"
