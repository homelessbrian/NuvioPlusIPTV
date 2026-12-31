@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.sports

import com.nuvio.tv.R
import com.nuvio.tv.remote.RemoteAction
import com.nuvio.tv.remote.RemoteScreen
import com.nuvio.tv.remote.host.RemoteActionHost

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.SettingsInputAntenna
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveSubtitleAppearance
import com.nuvio.tv.livetv.model.BackupOrder
import com.nuvio.tv.ui.screens.settings.BackupOrderDialog
import com.nuvio.tv.livetv.sports.probe.sportsGameChannelRows
import com.nuvio.tv.livetv.sports.probe.bestChannelKey
import com.nuvio.tv.livetv.sports.probe.checkSummary
import com.nuvio.tv.livetv.sports.probe.needsRecheck
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.ChannelLogo
import com.nuvio.tv.livetv.ui.LivePlayerSurface
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.guideBackdrop
import com.nuvio.tv.livetv.ui.drawGuideBackdrop
import com.nuvio.tv.livetv.ui.LiveTextField
import com.nuvio.tv.livetv.ui.ThemeGlow
import com.nuvio.tv.livetv.ui.drawThemeGlow
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Asks the Sports page to do something when it opens (from a reminder, another page…). */
object SportsLaunch {
    @Volatile private var openEvent: String? = null

    /** Where a game was opened from (a page's route and its name), for Back on the game page. */
    data class Origin(val route: String, val label: String)
    /** An [Origin] route meaning "Live TV, full screen" (a game opened from the player's Games list). */
    const val LIVE_FULLSCREEN = "livetv_fullscreen"
    @Volatile private var openFrom: Origin? = null
    /** Open a game. [from]: the page it was opened from; Back on the game goes back there. */
    fun openEvent(id: String, from: Origin? = null) { openEvent = id; openFrom = from }
    fun takeOpenEvent(): String? = openEvent.also { openEvent = null }
    /** The pending game to open, without clearing it: the Sports page only takes it once the game is loaded. */
    fun peekOpenEvent(): String? = openEvent
    fun takeOpenFrom(): Origin? = openFrom.also { openFrom = null }

    /** A replay from the start, for Live TV to start when it opens. */
    data class Catchup(val channelKey: String, val program: com.nuvio.tv.livetv.model.EpgProgram)

    /** A network channel can return to Sports without having an associated game. */
    private data class SportsReturn(val eventId: String?)
    /** Live TV was opened from the Sports page (Back goes back there), and on which game. */
    @Volatile private var returnTo: SportsReturn? = null
    @Volatile private var focusEvent: String? = null
    @Volatile private var returnSetAt = 0L
    fun openedFromSports(eventId: String? = null) { returnTo = SportsReturn(eventId); focusEvent = eventId; lastReplay = null; returnSetAt = System.currentTimeMillis() }
    /** Back goes to the game, even when this live channel has already moved on to another show. */
    fun openedLiveChannelFromEndedGame(eventId: String) {
        openedFromSports()
        focusEvent = eventId
        pickGame(null, null)
        catchup = null
    }
    fun takeReturnToSports(): Boolean = (returnTo != null).also { returnTo = null }
    val isWatchingFromSports: Boolean get() = returnTo != null
    val watchingEventId: String? get() = returnTo?.eventId
    fun clearReturn() { returnTo = null; focusEvent = null; lastReplay = null }
    /** Live TV closed some other way: Back there no longer goes to Sports. */
    fun dropReturn() {
        // Not while Live TV is still opening (its screens are swapped in once on the way).
        if (System.currentTimeMillis() - returnSetAt > 5_000) returnTo = null
    }
    fun takeFocusEvent(): String? = focusEvent.also { focusEvent = null }
    /** The replay or highlight last played from a game page: the highlight goes back on it. */
    @Volatile private var lastReplay: String? = null
    fun watchedReplay(channelKey: String) { lastReplay = channelKey }
    fun takeLastReplay(): String? = lastReplay.also { lastReplay = null }

    /**
     * The game picked to watch and its channel. One channel often carries several games (a league
     * channel, a network's whole afternoon), so only the picked game's card says PLAYING.
     */
    private var picked by mutableStateOf<Pair<String, String>?>(null)
    fun pickGame(eventId: String?, channelKey: String?) {
        picked = if (eventId != null && channelKey != null) channelKey to eventId else null
        SportsLive.picked.value = picked
    }
    /** The game picked on [channelKey], or null when that channel wasn't started from a game. */
    fun pickedGame(channelKey: String?): String? =
        picked?.takeIf { channelKey != null && it.first == channelKey }?.second

    @Volatile private var catchup: Catchup? = null
    fun catchup(c: Catchup) { catchup = c }
    fun takeCatchup(): Catchup? = catchup.also { catchup = null }
}

private val gameSelectKeys = setOf(
    android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
    android.view.KeyEvent.KEYCODE_NUMPAD_ENTER, android.view.KeyEvent.KEYCODE_BUTTON_A,
)

internal const val CHIP_MINE = "mine"
internal const val CHIP_LIVE = "live"
internal const val CHIP_ALL = "all"
/** A league from the top bar: "lg:" + its id. */
internal const val CHIP_LEAGUE = "lg:"
/** A sport you follow: My Teams' rows for that sport only ("sp:" + the sport's name). */
private const val CHIP_SPORT = "sp:"
/** Tables: your leagues' tables (see SportsTables). */
private const val CHIP_TABLES = "tables"
private const val CHIP_NETWORKS = "networks"

/** Width of the game list next to the video window. */
private val LIST_WIDTH = 470.dp

/**
 * The Sports page. With the video window on (the default): the games on the left and a video
 * window on the right, where games play while you browse. With it off: the same cards, two to a
 * row across the whole width, and games open full screen.
 *
 *  - OK on a live game follows Game Autoplay. Other games open their details.
 *  - Hold OK opens live game details when autoplay is enabled.
 *  - On the game page, OK on a channel plays it in the window; OK on it again goes full screen.
 *
 * The window is the same video player as Live TV's preview and full screen, so the picture
 * carries on without restarting from the list to the game page, to full screen and back.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SportsScreen(
    /** Live TV is playing the picked channel: open it full screen. */
    onOpenLive: () -> Unit,
    /** Back on a game opened from another page (the Calendar): that page's route. */
    onReturnTo: (route: String) -> Unit = {},
    viewModel: SportsViewModel = hiltViewModel(),
    onOpenMultiview: (String?) -> Unit = {}
) {
    val events = viewModel.events.collectAsStateWithLifecycle()
    val known by viewModel.known.collectAsStateWithLifecycle()
    val matches by viewModel.matches.collectAsStateWithLifecycle()
    val follows by viewModel.follows.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val clock = viewModel.now.collectAsStateWithLifecycle()
    val now by remember(clock) {
        derivedStateOf(structuralEqualityPolicy()) { clock.value / 60_000L * 60_000L }
    }
    val use24h by viewModel.use24h.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val matching by viewModel.matching.collectAsStateWithLifecycle()
    val problem by viewModel.problem.collectAsStateWithLifecycle()
    val updatedAt by viewModel.updatedAt.collectAsStateWithLifecycle()
    // Scores refresh quietly. Only when they haven't been updated for a while (no connection, or
    // the scores service is down) does the corner say how old they are.
    val updatedAgo = stringResource(R.string.iptv_sports_scores_updated_ago, SportsStale.ageText(androidx.compose.ui.platform.LocalContext.current, now - updatedAt))
    val updateNote: String? =
        if (!loading && updatedAt > 0L && now - updatedAt > 10 * 60_000L) updatedAgo
        else null
    val hasChannels by viewModel.hasChannels.collectAsStateWithLifecycle()
    val playingKey by viewModel.playingKey.collectAsStateWithLifecycle()
    val backdrop by viewModel.backdrop.collectAsStateWithLifecycle()

    // Keep the selected page current while a game is open. Only the hub reads the value.
    val preparedPage = viewModel.pageData.collectAsStateWithLifecycle()
    var day by rememberSaveable { mutableIntStateOf(0) }
    var chip by rememberSaveable { mutableStateOf<String?>(null) }
    // All Events' sport row (Football…): kept here with the day and filter, so opening a game and coming back finds it still picked.
    var allSportPick by rememberSaveable { mutableStateOf<String?>(null) }
    // All Events' league row (under the sports): one league of the picked sport, or all of them.
    var leaguePick by rememberSaveable { mutableStateOf<String?>(null) }
    // The game card under the highlight on the page (its preview and table show beside the list
    // while nothing plays in the window). State, read only by that panel, so moving the highlight
    // doesn't redraw the list.
    val hubFocus = remember { mutableStateOf<String?>(null) }
    val gameCardFocus = remember { GameCardFocus() }
    var focusedGameId by remember { mutableStateOf<String?>(null) }
    val hasFocusedGame by remember {
        derivedStateOf(structuralEqualityPolicy()) { focusedGameId != null }
    }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    // The page the open game came from (the Calendar): Back goes back there, not to the hub.
    var fromRoute by rememberSaveable { mutableStateOf<String?>(null) }
    var fromLabel by rememberSaveable { mutableStateOf<String?>(null) }
    // Set when Back took you back there: next time Sports opens, it opens on the hub.
    var leftForOrigin by rememberSaveable { mutableStateOf(false) }
    var picker by rememberSaveable { mutableStateOf(false) }
    // A game asked for (Calendar, a reminder, a launcher card) opens straight away, before the
    // first frame (the hub used to flash first and grab the highlight).
    remember {
        val asked = SportsLaunch.takeOpenEvent()
        val from = SportsLaunch.takeOpenFrom()
        if (asked != null) {
            openId = asked; fromRoute = from?.route; fromLabel = from?.label; leftForOrigin = false
        } else if (leftForOrigin) {
            // Last time Back went from a game to where it was opened: this visit starts on the hub.
            openId = null; fromRoute = null; fromLabel = null; leftForOrigin = false
        }
        true
    }
    var fixFor by remember { mutableStateOf<SportsEvent?>(null) }
    var overtimeFor by remember { mutableStateOf<SportsEvent?>(null) }
    // A game opened from the row of games across the top of a game page (the highlight stays there).
    var openedFromStrip by remember { mutableStateOf(false) }
    val windowInUse by viewModel.windowInUse.collectAsStateWithLifecycle()
    // A league's whole table, opened from a game page (Back goes back to the game).
    var tableReq by remember { mutableStateOf<TableRequest?>(null) }
    // Back from a game (or Pick Your Teams): the highlight goes back to where you were.
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(id: String) = requesters.getOrPut(id) { FocusRequester() }
    var returnTo by remember { mutableStateOf<String?>(null) }
    // Kept while a game is open, so the list is where you left it when you come back.
    val listState = rememberLazyListState()
    // My Sports shows about two rows. Keep nearby rows ready when focus scrolls back to them.
    val rowsCacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 1f) }
    val rowsState = rememberLazyListState(cacheWindow = rowsCacheWindow)
    val rowStates = remember { HashMap<String, androidx.compose.foundation.lazy.LazyListState>() }
    // The card last highlighted (not page state: moving the highlight mustn't redraw the page).
    val rowFocus = remember { arrayOfNulls<String>(1) }
    var rowsReturning by remember { mutableStateOf(false) }
    // The top bar's first button (My Sports): where Back goes if the page's own button can't take it.
    val sportsFirstChip = remember { FocusRequester() }
    val hubFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // The button of the page you're on (Back takes the highlight up to it).
    val sportsPageChip = remember { FocusRequester() }
    var topBarFocused by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current

    // ---- the video window: the shared player, shown where the page puts its slot
    val videoOn = settings.videoWindow && hasChannels
    var playerRef by remember { mutableStateOf<androidx.media3.common.Player?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestVideoOnForLeave = androidx.compose.runtime.rememberUpdatedState(videoOn)
    DisposableEffect(videoOn, lifecycleOwner) {
        var attachedPlayer = if (videoOn) viewModel.attachPlayer() else null
        fun bind() {
            if (!videoOn) return
            if (attachedPlayer !== viewModel.player) {
                viewModel.detachPlayer()
                attachedPlayer = viewModel.attachPlayer()
            }
            playerRef = attachedPlayer
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> bind()
                Lifecycle.Event.ON_PAUSE -> playerRef = null
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) bind()
        // Preserve the existing lease across app backgrounding; only rebind a released player.
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (videoOn) viewModel.detachPlayer()
            playerRef = null
        }
    }
    // Leaving the page (Settings, another page): its window's channel starts again on return,
    // as Live TV's preview does. Disposed before the player above is let go.
    DisposableEffect(viewModel) {
        onDispose { if (latestVideoOnForLeave.value) viewModel.rememberWindowOnLeave() }
    }
    val previewReturn by viewModel.previewReturn.pending.collectAsStateWithLifecycle()
    // Reuse Sports' current source/parental rules, only when a preview needs to return.
    val returnSource = if (previewReturn != null) hiltViewModel<SportsWatchViewModel>() else null
    val latestReturnSource = androidx.compose.runtime.rememberUpdatedState(returnSource)
    val latestVideoOn = androidx.compose.runtime.rememberUpdatedState(videoOn)
    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // The request is prepared by the click after this block has run. Read it again only
            // on the page's next resume, never while Multiview is opening or on a game's page.
            val request = viewModel.previewReturn.pending.value ?: return@repeatOnLifecycle
            // A retained page's lifecycle can resume before its state collector recomposes it.
            val source = withTimeoutOrNull(5_000L) {
                snapshotFlow { latestReturnSource.value }.first { it != null }
            } ?: return@repeatOnLifecycle
            val channel = if (latestVideoOn.value && source.currentProfile.value == request.profileId) {
                withTimeoutOrNull(5_000L) {
                    source.allowedChannels.first { channels ->
                        channels.any { it.key == request.channelKey && source.mayPlay(it) }
                    }
                        .firstOrNull { it.key == request.channelKey }
                }
            } else null
            val stillWanted = viewModel.mayResumeAfterLeaving(request)
            if (viewModel.previewReturn.pending.value != request) return@repeatOnLifecycle
            val allowed = channel?.takeIf {
                stillWanted && !viewModel.hasPlaybackSelection && latestVideoOn.value && source.mayPlay(it)
            }
            if (viewModel.previewReturn.finish(request, source.currentProfile.value) && allowed != null) {
                viewModel.playChannelHere(allowed)
                SportsLaunch.pickGame(request.eventId, allowed.key)
                playerRef = viewModel.player
            }
        }
    }
    // A game playing in the window: keep the TV awake (no screen saver), as Live TV does.
    val playingNow by viewModel.playingNow.collectAsStateWithLifecycle()
    com.nuvio.tv.livetv.ui.KeepScreenAwake(videoOn && playingNow)
    var slot by remember { mutableStateOf<Rect?>(null) }
    var root by remember { mutableStateOf<Rect?>(null) }
    val videoSlot: @Composable (Modifier) -> Unit = { m -> VideoSlot(m) { slot = it } }

    DisposableEffect(Unit) {
        viewModel.repo.setViewing(true)
        onDispose { viewModel.repo.setViewing(false) }
    }
    LaunchedEffect(Unit) {
        // Back from watching a game: the highlight goes back on it.
        SportsLaunch.takeFocusEvent()?.let { if (openId == null) { returnTo = it; rowsReturning = true } }
        if (viewModel.isFirstVisit()) picker = true
    }

    // Hold OK can wait for the game's first channel in the background.
    var pendingPlay by remember { mutableStateOf<SportsEvent?>(null) }
    val autoplayPickSource = stringResource(R.string.iptv_sports_autoplay_pick_source)
    val noticeContext = androidx.compose.ui.platform.LocalContext.current
    val sportsTitle = stringResource(R.string.remote_screen_sports)
    data class WatchRequest(val event: SportsEvent, val mode: SportsAutoplayMode, val matches: List<ChannelMatch>)
    var watchRequest by remember { mutableStateOf<WatchRequest?>(null) }

    fun watchNow(event: SportsEvent, visibleMatches: List<ChannelMatch> = matches[event.id].orEmpty()) {
        pendingPlay = null
        watchRequest = WatchRequest(event, settings.gameAutoplay, visibleMatches)
    }

    fun showDetails(event: SportsEvent) {
        watchRequest = null
        pendingPlay = null
        openId = event.id
    }

    fun openGame(event: SportsEvent) {
        if (settings.gameAutoplay != SportsAutoplayMode.OFF && event.state == GameState.LIVE) watchNow(event)
        else showDetails(event)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) watchRequest = null
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(watchRequest) {
        val request = watchRequest ?: return@LaunchedEffect
        val candidates = request.matches.ifEmpty {
            viewModel.repo.findChannelsNow(request.event)
            withTimeoutOrNull(6_000L) {
                viewModel.matches.first { !it[request.event.id].isNullOrEmpty() }[request.event.id].orEmpty()
            }.orEmpty()
        }
        val selected = viewModel.autoplaySource(request.event, candidates, request.mode, settings.gameAutoplayChecks)
        val started = selected != null && viewModel.startAutoplay(request.event, selected)
        watchRequest = null
        if (started) onOpenLive() else {
            openId = request.event.id
            if (selected == null) LiveTvNotice.show(autoplayPickSource)
        }
    }

    /** Full screen in Live TV (from the start when the game is over). */
    fun watch(ev: SportsEvent, m: ChannelMatch?) {
        if (SportsWatchPolicy.needsEndedChannelPicker(ev, m)) {
            overtimeFor = ev
            return
        }
        if (m == null) {
            if (!hasChannels) LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_no_playlist_notice))
            else {
                LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_looking_for_channel, ev.title))
                pendingPlay = ev
                viewModel.repo.findChannelsNow(ev)
            }
            return
        }
        SportsLaunch.openedFromSports(ev.id)
        SportsLaunch.pickGame(ev.id, m.channel.key)
        if (ev.state == GameState.POST) viewModel.watchFromStart(ev, m) else viewModel.watch(m)
        onOpenLive()
    }
    fun fromStart(ev: SportsEvent, m: ChannelMatch) {
        SportsLaunch.openedFromSports(ev.id)
        if (viewModel.watchFromStart(ev, m)) onOpenLive()
        else LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_cant_replay_from_start, m.channel.name))
    }
    /** A channel picked on the game page: in the window (again: full screen), or full screen. */
    fun choose(ev: SportsEvent, m: ChannelMatch) {
        when {
            !videoOn -> watch(ev, m)
            ev.state == GameState.POST -> watch(ev, m)
            playingKey == m.channel.key -> watch(ev, m)
            else -> { SportsLaunch.pickGame(ev.id, m.channel.key); viewModel.playHere(m) }
        }
    }
    /** Hold OK on a game: its best channel, straight away. */
    fun quickWatch(ev: SportsEvent) {
        if (settings.gameAutoplay != SportsAutoplayMode.OFF && ev.state == GameState.LIVE) {
            watchNow(ev)
            return
        }
        val m = matches[ev.id]?.firstOrNull()
        if (m == null && ev.state == GameState.POST) {
            overtimeFor = ev
            return
        }
        when {
            m == null && !hasChannels -> LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_no_playlist_notice))
            m == null -> {
                // Don't just say so: start looking for it now, and play it when it's found.
                LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_looking_for_channel, ev.title))
                pendingPlay = ev
                viewModel.repo.findChannelsNow(ev)
            }
            videoOn && ev.state != GameState.POST -> { SportsLaunch.pickGame(ev.id, m.channel.key); viewModel.playHere(m) }
            else -> watch(ev, m)
        }
    }

    LaunchedEffect(pendingPlay, matches) {
        val ev = pendingPlay ?: return@LaunchedEffect
        val m = matches[ev.id]?.firstOrNull() ?: return@LaunchedEffect
        pendingPlay = null
        LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_found_channel, m.channel.name, ev.title))
        if (videoOn && ev.state != GameState.POST) { SportsLaunch.pickGame(ev.id, m.channel.key); viewModel.playHere(m) } else watch(ev, m)
    }
    // Gives up on a request that finds nothing (the search itself stops after about ten minutes).
    LaunchedEffect(pendingPlay) {
        if (pendingPlay == null) return@LaunchedEffect
        kotlinx.coroutines.delay(10 * 60_000L)
        pendingPlay = null
    }

    // Back up to the top bar (Left: its first button, My Sports, so one more Left opens Nuvio's
    // menu; Back: the button of the page you're on, so one more Back opens the menu).
    fun hubToTop(toPage: Boolean = false) {
        scope.launch {
            // Only lists that have been on screen: scrolling one that never was (All Events while
            // you're on My Sports) waits for it to be drawn, so Back did nothing.
            if (listState.layoutInfo.totalItemsCount > 0) runCatching { listState.scrollToItem(0) }
            if (rowsState.layoutInfo.totalItemsCount > 0) runCatching { rowsState.scrollToItem(0) }
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            val done = (toPage && sportsPageChip.tryRequestFocus()) ||
                sportsFirstChip.tryRequestFocus()
            if (!done) openSidebar()
        }
    }
    // Hold Back: full screen on what's playing in the window (like Live TV's guide). Nothing
    // playing: Back works as usual.
    val hostActivity = androidx.compose.ui.platform.LocalContext.current as? com.nuvio.tv.MainActivity
    // The Watch button gains focus while OK is still down. Drain that gesture
    // across the page change, but always allow the next fresh press.
    var drainGameHold by remember { mutableStateOf(false) }
    var backStartedHere by remember { mutableStateOf(false) }
    fun backToFullscreen() {
        val key = playingKey ?: return
        SportsLaunch.openedFromSports(playingEventId(key, events.value, matches, System.currentTimeMillis()))
        onOpenLive()
    }
    val remoteContext = androidx.compose.ui.platform.LocalContext.current
    RemoteActionHost(
        screen = RemoteScreen.SPORTS,
        enabled = hasFocusedGame && !picker && fixFor == null && tableReq == null &&
            openId == null && !topBarFocused
    ) { action ->
        fun unavailable() = LiveTvNotice.show(remoteContext.getString(com.nuvio.tv.R.string.remote_action_unavailable))
        val focusedGame = focusedGameId?.let { id -> known.firstOrNull { it.id == id } }
        when (action) {
            RemoteAction.RETURN_FULLSCREEN -> {
                if (videoOn && playingKey != null && playingNow) backToFullscreen() else unavailable()
                true
            }
            RemoteAction.PLAY_PAUSE -> {
                if (videoOn && playingKey != null) viewModel.togglePreviewPause() else unavailable()
                true
            }
            RemoteAction.SHOW_INFO -> {
                if (focusedGame == null) unavailable()
                else { fromRoute = null; fromLabel = null; showDetails(focusedGame) }
                true
            }
            RemoteAction.ACTIVATE -> {
                if (focusedGame == null) unavailable() else quickWatch(focusedGame)
                true
            }
            RemoteAction.NONE -> true
            else -> false
        }
    }
    com.nuvio.tv.livetv.ui.FrameMeter("Sports")
    // A finished game's replays are looked for as soon as its card is highlighted.
    DisposableEffect(viewModel) {
        val warm: (SportsEvent) -> Unit = { hubFocus.value = it.id; viewModel.repo.warmGame(it) }
        val focus: (Any, SportsEvent, Boolean) -> Unit = { owner, event, focused ->
            val previous = focusedGameId
            val current = gameCardFocus.update(owner, event.id, focused)
            focusedGameId = current
            if (previous != null && previous != current) viewModel.repo.cancelPendingReplayPrefetch(previous)
        }
        GameFocus.onGame = warm
        GameFocus.onFocusChanged = focus
        onDispose {
            if (GameFocus.onGame === warm) {
                GameFocus.onGame = null
                viewModel.repo.cancelPendingReplayPrefetch()
            }
            if (GameFocus.onFocusChanged === focus) GameFocus.onFocusChanged = null
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .guideBackdrop(backdrop)
            .onGloballyPositioned { root = it.boundsInRoot() }
            .onPreviewKeyEvent { e ->
                if (drainGameHold && e.nativeKeyEvent.keyCode in gameSelectKeys) {
                    val fresh = e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 && !e.nativeKeyEvent.isLongPress
                    if (fresh || e.type == KeyEventType.KeyUp) drainGameHold = false
                    if (!fresh) return@onPreviewKeyEvent true
                }
                if (e.key != Key.Back) return@onPreviewKeyEvent false
                val native = e.nativeKeyEvent
                val canGo = videoOn && playingKey != null && playingNow
                when {
                    e.type == KeyEventType.KeyDown && native.repeatCount == 0 && !native.isLongPress -> { backStartedHere = true; false }
                    // Remotes that repeat a held button: go while it's still held.
                    e.type == KeyEventType.KeyDown -> {
                        if (!backStartedHere || !canGo) return@onPreviewKeyEvent false
                        backStartedHere = false
                        // The rest of this press is swallowed (letting go isn't also a Back).
                        hostActivity?.longPressBackHeld?.value = true
                        backToFullscreen()
                        true
                    }
                    // Remotes that don't repeat: held half a second or more, judged on release.
                    e.type == KeyEventType.KeyUp -> {
                        val started = backStartedHere
                        backStartedHere = false
                        if (started && canGo && native.eventTime - native.downTime >= 500) { backToFullscreen(); true } else false
                    }
                    else -> false
                }
            }
    ) {
        // The same soft glow in the theme colour as the top of the guide.
        ThemeGlow(backdrop, Modifier.fillMaxWidth().height(SPORTS_GLOW_HEIGHT))
        val opened = openId?.let { id -> known.firstOrNull { it.id == id } ?: viewModel.eventById(id) }
        if (openId != null && opened == null && known.isNotEmpty()) { openId = null; fromRoute = null; fromLabel = null }
        when {
            picker -> SportsPicker(viewModel = viewModel, onClose = { picker = false; returnTo = null; rowsReturning = false; viewModel.repo.markSetUp() })
            tableReq != null -> {
                BackHandler { tableReq = null }
                TablesPage(
                    viewModel = viewModel,
                    follows = follows,
                    settings = settings,
                    now = now,
                    use24h = use24h,
                    videoOn = videoOn,
                    videoSlot = videoSlot,
                    header = {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 2.dp)) {
                            LiveText(stringResource(R.string.iptv_sports_back_label, opened?.title ?: sportsTitle), color = SportsLook.Dim, size = 12.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(10.dp))
                            LiveText(stringResource(R.string.iptv_sports_tables), size = 22.sp, weight = FontWeight.Black)
                        }
                    },
                    request = tableReq,
                    focusTable = true,
                    onOpen = { ev -> tableReq = null; showDetails(ev) },
                    onQuickWatch = { ev -> if (ev.state == GameState.POST) quickWatch(ev) else watchNow(ev) }
                )
            }
            opened != null -> GamePage(
                ev = opened,
                matches = matches[opened.id].orEmpty(),
                follows = follows,
                settings = settings,
                now = clock.value,
                use24h = use24h,
                matching = matching,
                hasChannels = hasChannels,
                videoOn = videoOn,
                playingKey = playingKey,
                videoSlot = videoSlot,
                viewModel = viewModel,
                onChoose = { m -> choose(opened, m) },
                onWatch = ::watchNow,
                suspendChecks = watchRequest != null,
                onWatchLiveChannel = { overtimeFor = opened },
                onPlayReplay = { m -> viewModel.playReplay(m, opened.id) { SportsLaunch.openedFromSports(opened.id); SportsLaunch.watchedReplay(m.channel.key); onOpenLive() } },
                onFromStart = { m -> fromStart(opened, m) },
                onFix = { fixFor = opened },
                onTable = { tableReq = TableRequest(opened.leagueId, opened.sides.map { it.team.id }.toSet()) },
                onOpenGame = ::showDetails,
                onQuickWatch = { ev -> if (ev.state == GameState.POST) quickWatch(ev) else watchNow(ev) },
                backLabel = fromLabel ?: sportsTitle,
                others = remember(known, opened.id, opened.startMs) {
                    val day = java.util.Calendar.getInstance().apply {
                        timeInMillis = opened.startMs
                        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    val next = java.util.Calendar.getInstance().apply { timeInMillis = day; add(java.util.Calendar.DAY_OF_MONTH, 1) }.timeInMillis
                    stripGames(opened, known, day, next)
                },
                windowInUse = windowInUse,
                fromStrip = openedFromStrip,
                onStripFocused = { openedFromStrip = false },
                onOpenFromStrip = { g -> openedFromStrip = true; openGame(g) },
                onClose = {
                    val back = fromRoute
                    if (back != null) {
                        // Opened from the Calendar (or another page): back there, where you were.
                        // The game stays on screen while that page comes in; the hub is next time.
                        leftForOrigin = true
                        onReturnTo(back)
                    } else {
                        returnTo = opened.id; rowsReturning = true; openId = null
                    }
                }
            )
            // Left at the start of a row stays put (Back is the way up to the top), so paging back
            // through past games doesn't throw you up to the top bar or open the menu. From the top
            // bar, Left still opens Nuvio's menu.
            else -> Box(
                Modifier.fillMaxSize().onKeyEvent { e ->
                    if (e.key != Key.DirectionLeft || e.type != KeyEventType.KeyDown || topBarFocused) {
                        return@onKeyEvent false
                    }
                    hubFocusManager.moveFocus(FocusDirection.Left)
                    true
                }
            ) { SportsHub(
                preparedPage = preparedPage,
                firstChip = sportsFirstChip,
                pageChip = sportsPageChip,
                topBarFocused = topBarFocused,
                onBackToTop = { hubToTop(toPage = true) },
                onTopBarFocus = { topBarFocused = it },
                events = events,
                rowsState = rowsState,
                rowState = { key, start -> rowStates.getOrPut(key) { androidx.compose.foundation.lazy.LazyListState(start) } },
                lastRowFocus = rowFocus[0],
                onRowFocus = { rowFocus[0] = it },
                rowsReturning = rowsReturning,
                onRowsReturned = { rowsReturning = false },
                matches = matches,
                follows = follows,
                settings = settings,
                now = now,
                use24h = use24h,
                loading = loading,
                matching = matching,
                problem = problem,
                updateNote = updateNote,
                hasChannels = hasChannels,
                videoOn = videoOn,
                playingKey = playingKey,
                day = day,
                onDay = { day = it },
                chip = chip,
                onChip = { chip = it },
                allSportPick = allSportPick,
                onAllSportPick = { allSportPick = it; leaguePick = null },
                leaguePick = leaguePick,
                onLeaguePick = { leaguePick = it },
                hubFocus = hubFocus,
                listState = listState,
                requesterFor = ::requesterFor,
                returnTo = returnTo,
                onReturned = { returnTo = null; rowsReturning = false },
                videoSlot = videoSlot,
                viewModel = viewModel,
                // Opened here: Back comes back here.
                onOpen = { ev -> fromRoute = null; fromLabel = null; openGame(ev) },
                onQuickWatch = ::quickWatch,
                onGameHold = { ev ->
                    if (ev.state == GameState.LIVE && settings.gameAutoplay != SportsAutoplayMode.OFF) {
                        drainGameHold = true
                        fromRoute = null
                        fromLabel = null
                        showDetails(ev)
                    } else quickWatch(ev)
                },
                onPick = { picker = true },
                onOpenMultiview = { onOpenMultiview(viewModel.prepareMultiview()) },
                onWatchChannel = { ch -> SportsLaunch.openedFromSports(); viewModel.watchChannel(ch); onOpenLive() }
            ) }
        }
        // The picture, on top of the page where its slot is (one view for every page, so it
        // never restarts), then the rounded corners and the "nothing playing" note over it.
        if (videoOn) {
            val subtitleAppearance by remember(viewModel) {
                viewModel.liveSettings.map { it.subtitleAppearance }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = LiveSubtitleAppearance())
            VideoLayer(
                slot, root, playerRef, subtitleAppearance, playing = playingKey != null, backdrop = backdrop,
                channelChanging = com.nuvio.tv.livetv.ui.rememberChannelChanging(viewModel.windowPlayback),
                message = { SportsWindowMessage(viewModel) },
                onAttached = { viewModel.onSurfaceAttached() },
                onHidden = { viewModel.setPictureHidden(it) }
            )
        }
    }
    watchRequest?.let { request ->
        if (request.mode == SportsAutoplayMode.CHECK || request.matches.isEmpty()) {
            com.nuvio.tv.livetv.ui.LiveDialog(onDismiss = { watchRequest = null }, width = 440.dp) {
                LiveText(request.event.title, size = 18.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LiveText(
                    stringResource(if (request.mode == SportsAutoplayMode.CHECK) R.string.iptv_sports_autoplay_checking
                        else R.string.iptv_sports_autoplay_finding),
                    size = 12.sp, color = SportsLook.Dim,
                )
            }
        } else BackHandler { watchRequest = null }
    }
    overtimeFor?.let { ev ->
        EndedGameChannelsDialog(ev, matches[ev.id].orEmpty(), viewModel, onDismiss = { overtimeFor = null }) { channel ->
            overtimeFor = null
            SportsLaunch.openedLiveChannelFromEndedGame(ev.id)
            viewModel.watchChannel(channel)
            onOpenLive()
        }
    }
    fixFor?.let { ev -> FixChannelDialog(ev, matches[ev.id].orEmpty(), settings.hideScores, viewModel) { fixFor = null } }
}

/** How long the video window can have no spot on the page before its picture is let go. */
private const val HIDE_PICTURE_AFTER_MS = 600L

/** How far down the theme glow reaches (as in the guide). */
private val SPORTS_GLOW_HEIGHT = 220.dp

/** Where the video goes on a page: reports its place on screen, and clears it when it leaves. */
@Composable
private fun VideoSlot(modifier: Modifier, onBounds: (Rect?) -> Unit) {
    DisposableEffect(Unit) { onDispose { onBounds(null) } }
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
            .onGloballyPositioned { onBounds(it.boundsInRoot()) }
    )
}

@Composable
private fun VideoLayer(
    slot: Rect?, root: Rect?, player: androidx.media3.common.Player?, subtitleAppearance: LiveSubtitleAppearance,
    playing: Boolean, backdrop: String,
    channelChanging: Boolean, message: @Composable () -> Unit,
    onAttached: () -> Unit, onHidden: (Boolean) -> Unit
) {
    val density = LocalDensity.current
    val placed = slot != null && root != null && slot.width > 1f
    // A page with no spot for the video (Follow Teams & Leagues…): after a moment, no picture at
    // all rather than one squeezed into a single pixel (some boxes lost their whole picture
    // playing a YouTube highlight that way), and a replay or highlight waits paused. Moving
    // between pages leaves the slot empty only for an instant: the picture stays on through that.
    var hidden by remember { mutableStateOf(false) }
    val hiddenNow = androidx.compose.runtime.rememberUpdatedState(onHidden)
    LaunchedEffect(placed) {
        if (placed) {
            if (hidden) { hidden = false; hiddenNow.value(false) }
        } else {
            delay(HIDE_PICTURE_AFTER_MS)
            hidden = true
            hiddenNow.value(true)
        }
    }
    val place = if (placed) with(density) {
        Modifier
            .offset { IntOffset((slot!!.left - root!!.left).toInt(), (slot.top - root.top).toInt()) }
            .size(slot!!.width.toDp(), slot.height.toDp())
    } else Modifier.size(1.dp)
    if (!hidden || placed) LivePlayerSurface(
        player = player, subtitleAppearance = subtitleAppearance, useSurfaceView = true, modifier = place, onAttached = onAttached,
        channelChanging = channelChanging
    )
    if (!placed) return
    val bg = NuvioTheme.colors.Background
    val backdropResolved = com.nuvio.tv.livetv.ui.resolveBackdrop(backdrop)
    val accent = NuvioTheme.colors.Secondary
    val glowTop = NuvioTheme.colors.BackgroundElevated
    Box(
        place
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawBehind {
                // Rounded corners: exactly what's behind them (the page colour and the glow) over
                // the picture's square corners, then the rounded window cut back out.
                val dx = slot!!.left - root!!.left
                val dy = slot.top - root.top
                translate(-dx, -dy) {
                    drawGuideBackdrop(backdropResolved, root.width, root.height)
                    if (!com.nuvio.tv.livetv.ui.ModernLook.on) drawThemeGlow(accent, glowTop, root.width, SPORTS_GLOW_HEIGHT.toPx(), backdropResolved)
                }
                drawRoundRect(
                    color = Color.Black,
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                    blendMode = androidx.compose.ui.graphics.BlendMode.Clear
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (!playing) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                LiveText("▶", color = SportsLook.Dim, size = 26.sp)
                Spacer(Modifier.height(6.dp))
                LiveText(stringResource(R.string.iptv_sports_pick_game_here), color = Color.White, size = 14.sp, weight = FontWeight.Bold)
                LiveText(stringResource(R.string.iptv_sports_pick_game_hint), color = SportsLook.Dim, size = 11.sp)
            }
        } else message()
    }
}

// Lazy items can attach a frame after their page. Stop as soon as focus succeeds.
// The caller's LaunchedEffect cancels retries when the selection changes.
internal suspend fun requestSportsFocus(vararg targets: FocusRequester?): Boolean {
    if (targets.all { it == null }) return false
    repeat(4) {
        androidx.compose.runtime.withFrameNanos { }
        for (target in targets) {
            if (target == null) continue
            try {
                if (target.requestFocus(FocusDirection.Enter)) return true
            } catch (_: IllegalStateException) {
                // Requester not attached yet.
            }
        }
    }
    return false
}

// ------------------------------------------------------------------ the list

@Composable
private fun SportsHub(
    preparedPage: androidx.compose.runtime.State<SportsPageSet?>,
    events: androidx.compose.runtime.State<List<SportsEvent>>,
    rowsState: androidx.compose.foundation.lazy.LazyListState,
    rowState: (String, Int) -> androidx.compose.foundation.lazy.LazyListState,
    lastRowFocus: String?,
    onRowFocus: (String) -> Unit,
    rowsReturning: Boolean,
    onRowsReturned: () -> Unit,
    /** The top bar's first button (Left from the page's left edge comes up to it). */
    firstChip: FocusRequester,
    /** The top bar's button for the page you're on (Back comes up to it). */
    pageChip: FocusRequester,
    /** The top bar has the highlight. */
    topBarFocused: Boolean,
    /** Back on any Sports page: the highlight goes up to that page's button first. */
    onBackToTop: () -> Unit,
    onTopBarFocus: (Boolean) -> Unit,
    matches: Map<String, List<ChannelMatch>>,
    follows: SportsFollows,
    settings: SportsSettings,
    now: Long,
    use24h: Boolean,
    loading: Boolean,
    matching: Boolean,
    problem: String?,
    updateNote: String?,
    hasChannels: Boolean,
    videoOn: Boolean,
    playingKey: String?,
    day: Int,
    onDay: (Int) -> Unit,
    chip: String?,
    onChip: (String) -> Unit,
    allSportPick: String?,
    onAllSportPick: (String?) -> Unit,
    leaguePick: String?,
    onLeaguePick: (String?) -> Unit,
    hubFocus: androidx.compose.runtime.State<String?>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    requesterFor: (String) -> FocusRequester,
    returnTo: String?,
    onReturned: () -> Unit,
    videoSlot: @Composable (Modifier) -> Unit,
    viewModel: SportsViewModel,
    onOpen: (SportsEvent) -> Unit,
    onQuickWatch: (SportsEvent) -> Unit,
    onGameHold: (SportsEvent) -> Unit,
    onPick: () -> Unit,
    onOpenMultiview: () -> Unit,
    onWatchChannel: (LiveChannel) -> Unit
) {
    val onAir by viewModel.onAir.collectAsStateWithLifecycle()
    // Back opens the side menu first, like the guide and On Demand (it used to go straight to
    // Home). With the menu open, Back is left to the app. A game page, Pick Your Teams and the
    // pop-ups handle Back themselves first.
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current
    val sidebarOpen = com.nuvio.tv.LocalSidebarExpanded.current
    val context = androidx.compose.ui.platform.LocalContext.current

    // ---- what this day holds
    // A league from the top bar: that league's whole week (yesterday to a week ahead), by date.
    val pinnedChip = chip?.takeIf { it.startsWith(CHIP_LEAGUE) }
    val followedSports = remember(follows, settings) { SportsRows.followedSports(follows, SportsCatalog.sportsOrder(settings)) }
    val sportChip = chip?.takeIf { it.startsWith(CHIP_SPORT) }
    // Picking a filter puts the highlight on the page: All Events' first game (the first one on
    // now), My Sports' big card.
    var contentJump by remember { mutableIntStateOf(0) }
    val pickChip: (String) -> Unit = { c -> onChip(c); contentJump++ }
    val dayTabReqs = remember { HashMap<Int, FocusRequester>() }
    // The day tabs' row: kept so the day you're on is on screen whenever the row isn't in use
    // (Up from the buttons below goes to it; a day scrolled off the row can't be reached).
    val tabsState = rememberLazyListState(initialFirstVisibleItemIndex = SportsRepository.DAYS_BACK - 1)
    val tabsScope = androidx.compose.runtime.rememberCoroutineScope()
    fun showPickedDay() {
        val i = (day + SportsRepository.DAYS_BACK - 1).coerceAtLeast(0)
        tabsScope.launch { runCatching { if (com.nuvio.tv.livetv.ui.ModernLook.on) tabsState.scrollToItem(i) else tabsState.animateScrollToItem(i) } }
    }
    LaunchedEffect(day) { showPickedDay() }
    fun dayTabReq(offset: Int) = dayTabReqs.getOrPut(offset) { FocusRequester() }
    // Day tabs that are on the row right now (a requester must be attached before focus goes to it).
    val composedDays = remember { HashSet<Int>() }
    val effectiveChip = when {
        // League buttons and Live were folded into My Teams' rows and All Events: saved ones go home.
        pinnedChip != null || chip == CHIP_LIVE -> if (follows.isEmpty) CHIP_ALL else CHIP_MINE
        sportChip != null && followedSports.none { CHIP_SPORT + it.name == sportChip } -> if (follows.isEmpty) CHIP_ALL else CHIP_MINE
        // Old saved filters (a sport's name on its own, from before): My Teams.
        chip != null && Sport.entries.any { it.name == chip } -> if (follows.isEmpty) CHIP_ALL else CHIP_MINE
        else -> chip ?: if (follows.isEmpty) CHIP_ALL else CHIP_MINE
    }
    // Which leagues are kept fresh follows what the page shows: every league, or just yours.
    LaunchedEffect(effectiveChip) { viewModel.repo.setViewScope(effectiveChip != CHIP_MINE) }
    val rowsSport: Sport? = effectiveChip.takeIf { it.startsWith(CHIP_SPORT) }?.let { c -> followedSports.firstOrNull { CHIP_SPORT + it.name == c } }
    val rowsPage = effectiveChip == CHIP_MINE || rowsSport != null
    // On every Sports page, the first Back takes the highlight up to the top (the page's own
    // button in the top bar); the next opens the menu.
    val topBarState = rememberLazyListState()
    val topBarScope = androidx.compose.runtime.rememberCoroutineScope()
    BackHandler(enabled = !sidebarOpen) {
        if (topBarFocused) { openSidebar(); return@BackHandler }
        topBarScope.launch {
            // The page's button scrolled off the bar's end (a sport far along): bring it back first.
            val key: Any = effectiveChip
            val index = when (effectiveChip) {
                CHIP_MINE -> 0
                CHIP_ALL -> 1
                CHIP_TABLES -> 2
                CHIP_NETWORKS -> 3
                else -> followedSports.indexOfFirst { CHIP_SPORT + it.name == effectiveChip }.takeIf { it >= 0 && followedSports.size > 1 }?.plus(5)
            }
            if (index != null && topBarState.layoutInfo.visibleItemsInfo.none { it.key == key }) {
                runCatching { topBarState.scrollToItem(index) }
            }
            onBackToTop()
        }
    }
    val leagueView = effectiveChip.takeIf { it.startsWith(CHIP_LEAGUE) }?.removePrefix(CHIP_LEAGUE)
    // Days before yesterday: their games are fetched when you open one.
    LaunchedEffect(day) { if (day < -1) viewModel.repo.wantPast() }
    // All Events only: narrow the day to one sport (the sport row under the days; kept by the screen above).
    // The day's games, sections and My Teams' rows: built by the view model in the background
    // (they used to be worked out here while the screen drew, every 15 seconds and every score).
    val pageQuery = SportsPageQuery(day, effectiveChip, allSportPick, rowsSport, leaguePick)
    androidx.compose.runtime.SideEffect { viewModel.setPageQuery(pageQuery) }
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val latestPage by remember(preparedPage, profile, pageQuery) {
        derivedStateOf(structuralEqualityPolicy()) {
            preparedPage.value?.takeIf { it.profile == profile }?.let { it.pages[pageQuery] ?: it.current }
        }
    }
    val pageData = sportsPageFor(pageQuery, latestPage)
    val pageReady = pageData != null
    // A league page: its league is asked for straight away, and until its games have been read the page shows that it is
    // loading, not that there are no games (20 seconds at most).
    val readyLeagues by viewModel.repo.readyLeagues.collectAsStateWithLifecycle()
    LaunchedEffect(leaguePick) { viewModel.repo.focusLeague(leaguePick) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { viewModel.repo.focusLeague(null) } }
    var leagueWaitOver by remember(leaguePick) { mutableStateOf(false) }
    LaunchedEffect(leaguePick) { kotlinx.coroutines.delay(20_000); leagueWaitOver = true }
    val leaguePending = !leagueWaitOver && pageData?.league?.let { !viewModel.repo.leagueSettled(it, readyLeagues) } == true
    val dayEvents = pageData?.dayEvents.orEmpty()
    // Keep the sport buttons attached while picking one of them; only the games wait. Their
    // choices don't depend on allSportPick, and a different day's choices must not carry over.
    val sportChoices = latestPage?.takeIf { it.query.copy(allSportPick = allSportPick, leaguePick = leaguePick) == pageQuery }
    // The league row's buttons: kept attached while picking one of them (only the games wait).
    val leagueChoices = latestPage?.takeIf { it.query.copy(leaguePick = leaguePick) == pageQuery }?.sportLeagues.orEmpty()
    val allSports = sportChoices?.allSports.orEmpty()
    val allSport = allSportPick?.takeIf { p -> allSports.any { it.name == p } }
    val sections = pageData?.sections ?: remember {
        DaySections(emptyList(), emptyList(), emptyList(), emptyList(), 0)
    }
    val columns = if (videoOn) 1 else 2

    // All Events: a bar above the games says how many leagues show (and how many you've hidden);
    // OK on it opens the list to turn leagues on and off.
    var leaguesOpen by remember { mutableStateOf(false) }
    var leaguesClosed by remember { mutableIntStateOf(0) }
    val leaguesBarReq = remember { FocusRequester() }
    val leaguesLine = remember(settings, follows) {
        val mine = viewModel.repo.followedLeagueIds(follows)
        val region = SportsCatalog.regionOf(settings)
        val on = viewModel.repo.activeLeagues(settings, follows).size
        val off = SportsCatalog.all.count { region in it.regions && !SportsCatalog.shown(it, settings) && it.id !in mine }
        (if (on == 1) context.getString(R.string.iptv_sports_showing_one_league) else context.getString(R.string.iptv_sports_showing_leagues, on)) + (if (off > 0) context.getString(R.string.iptv_sports_leagues_hidden, off) else "")
    }
    LaunchedEffect(leaguesClosed) {
        if (leaguesClosed == 0) return@LaunchedEffect
        requestSportsFocus(leaguesBarReq)
    }

    val windowInUse by viewModel.windowInUse.collectAsStateWithLifecycle()
    val firstContent = remember { FocusRequester() }
    var focusedOnce by remember { mutableStateOf(false) }
    val hasContent = sections.live.isNotEmpty() || sections.upcoming.isNotEmpty() || sections.finished.isNotEmpty() || sections.weekLong.isNotEmpty()
    var handledContentJump by remember { mutableIntStateOf(0) }
    LaunchedEffect(contentJump, hasContent, day, effectiveChip, pageReady, rowsPage) {
        if (rowsPage) {
            handledContentJump = contentJump
            return@LaunchedEffect
        }
        val jump = contentJump != handledContentJump
        if (!pageReady || (focusedOnce && !jump)) return@LaunchedEffect
        val back = if (jump) null else returnTo?.let { requesterFor(it) }
        val destination = if (hasContent) firstContent else firstChip
        if (requestSportsFocus(back, destination) || requestSportsFocus(firstChip)) {
            handledContentJump = contentJump
            focusedOnce = true
            if (!jump) onReturned()
        }
    }
    val status: String? = problem
    val statusLine: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
        // Top corner: a spinner while your channels are being searched for games; gone when done.
        if (matching) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(end = 32.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                com.nuvio.tv.livetv.ui.LoadingSpinner()
                Spacer(Modifier.width(8.dp))
                LiveText(stringResource(R.string.iptv_sports_finding_channels_today), color = SportsLook.Dim, size = 11.sp, weight = FontWeight.Bold)
            }
        }
        // Not while channels are being searched for (that line is in the same corner).
        if (!matching && updateNote != null) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(end = 32.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiveText(updateNote, color = SportsLook.Dim, size = 11.sp, weight = FontWeight.Bold)
            }
        }
        status?.let {
            LiveText(it, color = NuvioTheme.colors.Error, size = 10.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 8.dp))
        }
    }
    // The days (or the league's name): under the top bar on All Events and league pages.
    val dayBar: @Composable (Modifier) -> Unit = { dm ->
        val lv = leagueView?.let { SportsCatalog.league(it) }
        if (lv != null) {
            LiveText(stringResource(R.string.iptv_sports_league_next_days, lv.name), color = SportsLook.Dim, size = 12.sp, weight = FontWeight.Bold, modifier = dm.padding(start = 4.dp, top = SportsSpace.RowPad, bottom = SportsSpace.RowPad))
        } else {
            // A week back to a week ahead; opens on Yesterday and Today, and scrolls.
            val dayFmt = remember { SimpleDateFormat("EEE d", Locale.getDefault()) }
            LazyRow(
                dm
                    .onFocusChanged { if (!it.hasFocus) showPickedDay() }
                    .keepFocusWhileHeld(vertical = false)
                    // Coming in from above or below lands on the day you're on, not whichever tab
                    // happens to sit closest (that was two days ahead of Today).
                    .focusProperties { enter = { if (day in composedDays) dayTabReq(day) else FocusRequester.Default } }
                    .focusGroup(),
                state = tabsState,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(end = 12.dp, top = SportsSpace.RowPad, bottom = SportsSpace.RowPad)
            ) {
                items((-SportsRepository.DAYS_BACK..SportsRepository.DAYS_AHEAD).toList(), key = { it }) { offset ->
                    val label = when (offset) {
                        -1 -> stringResource(R.string.calendar_yesterday)
                        0 -> stringResource(R.string.calendar_today)
                        1 -> stringResource(R.string.calendar_tomorrow)
                        else -> dayFmt.format(Date(viewModel.repo.dayStart(offset) + 12 * 3_600_000L))
                    }
                    DisposableEffect(offset) { composedDays += offset; onDispose { composedDays -= offset } }
                    DayTab(label, selected = day == offset, modifier = Modifier.focusRequester(dayTabReq(offset)), onClick = { onDay(offset); focusedOnce = true })
                }
            }
        }
    }
    val sportBar: @Composable () -> Unit = {
        if (effectiveChip == CHIP_ALL && leagueView == null && allSports.isNotEmpty()) {
            Spacer(Modifier.height(SportsSpace.RowGap))
            LazyRow(
                Modifier.fillMaxWidth().keepFocusWhileHeld(vertical = false),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = SportsSpace.RowPad)
            ) {
                item(key = "sport_all") { FilterIcon("▦", stringResource(R.string.stream_filter_all), allSport == null, withLabel = true) { onAllSportPick(null); contentJump++ } }
                items(allSports, key = { "sport_" + it.name }) { sp ->
                    FilterIcon(sp.icon, stringResource(sp.labelRes), allSport == sp.name, withLabel = true) { onAllSportPick(sp.name); contentJump++ }
                }
            }
        }
        // A sport picked: its leagues (the ones with games this day first). OK on one: only its
        // games; on a day it has none, its next match day.
        if (effectiveChip == CHIP_ALL && leagueView == null && allSport != null && leagueChoices.size > 1) {
            val picked = leaguePick?.takeIf { p -> leagueChoices.any { it.id == p } }
            Spacer(Modifier.height(SportsSpace.RowGap))
            LazyRow(
                Modifier.fillMaxWidth().keepFocusWhileHeld(vertical = false),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = SportsSpace.RowPad)
            ) {
                item(key = "league_all") { LeagueChip(null, stringResource(R.string.stream_filter_all), picked == null) { onLeaguePick(null); contentJump++ } }
                items(leagueChoices, key = { "league_" + it.id }) { l ->
                    LeagueChip(l, l.name, picked == l.id) { onLeaguePick(l.id); contentJump++ }
                }
            }
        }
    }
    // Narrower pills on standard 960dp TV layouts, so the pages and your sports fit beside the
    // round buttons and the clock.
    val compactHeader = LocalConfiguration.current.screenWidthDp < 1080
    val labelPadding = if (compactHeader) 7.dp else 12.dp
    val filters: @Composable (Modifier) -> Unit = { m ->
        // Switching pages swaps one top bar for another while it has the highlight, and the old
        // one never hears it lost it: without this, Back thought the highlight was still up here
        // and went straight to the menu.
        DisposableEffect(Unit) { onDispose { onTopBarFocus(false) } }
        // The button of the page you're on (Back brings the highlight up to it).
        fun on(c: String): Modifier = if (effectiveChip == c) Modifier.focusRequester(pageChip) else Modifier
        val gap = if (compactHeader) 5.dp else 7.dp
        // Pages (with their names) and your sports on the left; the round buttons on the right,
        // each showing its name only while it has the highlight.
        Row(m.keepFocusWhileHeld(vertical = false).onFocusChanged { onTopBarFocus(it.hasFocus) }, verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), state = topBarState, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically, contentPadding = PaddingValues(horizontal = 4.dp, vertical = SportsSpace.RowPad)) {
                item(key = CHIP_MINE) { FilterIcon("", stringResource(R.string.iptv_sports_my_sports), effectiveChip == CHIP_MINE, Modifier.focusRequester(firstChip).then(on(CHIP_MINE)), withLabel = true, labelPadding = labelPadding, vector = Icons.Outlined.StarOutline) { pickChip(CHIP_MINE) } }
                // Everything on, day by day (live games first), with how many are on now.
                item(key = CHIP_ALL) {
                    FilterIcon(
                        "", stringResource(R.string.iptv_sports_all_events), effectiveChip == CHIP_ALL, on(CHIP_ALL), withLabel = true, labelPadding = labelPadding,
                        vector = Icons.Outlined.Event, badge = sections.liveCount
                    ) { pickChip(CHIP_ALL) }
                }
                // Your leagues' tables.
                item(key = CHIP_TABLES) { FilterIcon("", stringResource(R.string.iptv_sports_tables), effectiveChip == CHIP_TABLES, on(CHIP_TABLES), withLabel = true, labelPadding = labelPadding, vector = Icons.Outlined.EmojiEvents) { pickChip(CHIP_TABLES) } }
                // Each league's own channel (NFL Network, NBA TV…).
                item(key = CHIP_NETWORKS) { FilterIcon("", stringResource(R.string.iptv_sports_league_networks), effectiveChip == CHIP_NETWORKS, on(CHIP_NETWORKS), withLabel = true, labelPadding = labelPadding, vector = Icons.Outlined.SettingsInputAntenna) { pickChip(CHIP_NETWORKS) } }
                // Sports you follow: My Teams for that sport only.
                if (followedSports.size > 1) {
                    item(key = "sep1") { ChipGap() }
                    items(followedSports, key = { CHIP_SPORT + it.name }) { s -> FilterIcon(s.icon, stringResource(s.labelRes), effectiveChip == CHIP_SPORT + s.name, on(CHIP_SPORT + s.name)) { pickChip(CHIP_SPORT + s.name) } }
                }
            }
            Spacer(Modifier.width(gap))
            Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                SportsScoresToggle(settings.hideScores, labelPadding = labelPadding) {
                    viewModel.repo.updateSettings { it.copy(hideScores = !it.hideScores) }
                }
                FilterIcon("", stringResource(R.string.sharing_sec_multiview), false, labelPadding = labelPadding, vector = Icons.Outlined.GridView, labelOnFocus = true, onClick = onOpenMultiview)
                if (rowsPage) {
                    FilterIcon("", stringResource(R.string.iptv_sports_follow_teams_leagues), false, labelPadding = labelPadding, vector = Icons.Outlined.Edit, labelOnFocus = true, onClick = onPick)
                }
            }
        }
    }
    // A league picked on the league row with nothing this day: say so, and show its next match day.
    val pickedLeague = pageData?.league?.let { SportsCatalog.league(it) }
    val leagueNotice: Pair<String, String>? = pageData?.nextDay?.let { next ->
        val name = pickedLeague?.name ?: return@let null
        val whenText = when (day) {
            0 -> context.getString(R.string.iptv_sports_no_games_today, name)
            1 -> context.getString(R.string.iptv_sports_no_games_tomorrow, name)
            -1 -> context.getString(R.string.iptv_sports_no_games_yesterday, name)
            else -> context.getString(R.string.iptv_sports_no_games_on, name, SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(viewModel.repo.dayStart(day) + 12 * 3_600_000L)))
        }
        val nextWord = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date(viewModel.repo.dayStart(next) + 12 * 3_600_000L))
        whenText to context.getString(R.string.iptv_sports_showing_next_match_day, nextWord)
    }
    val leagueEmpty: String? = pickedLeague?.let { context.getString(R.string.iptv_sports_no_games_this_week, it.name) }
    // With Game Autoplay on, OK on a live game plays it and hold OK opens its info.
    val autoplay = settings.gameAutoplay != SportsAutoplayMode.OFF
    val list: @Composable (Modifier) -> Unit = { m ->
        GameList(
            modifier = m,
            sections = sections,
            columns = columns,
            day = day,
            matches = matches,
            follows = follows,
            settings = settings,
            now = now,
            use24h = use24h,
            loading = !pageReady || ((loading || leaguePending) && events.value.isEmpty()),
            hasChannels = hasChannels,
            playingKey = playingKey.takeIf { onAir },
            listState = listState,
            firstContent = firstContent,
            requesterFor = requesterFor,
            emptyChip = effectiveChip,
            byDate = leagueView != null || pageData?.nextDay != null,
            notice = leagueNotice,
            emptyText = leagueEmpty,
            anyToday = dayEvents.isNotEmpty(),
            onShowAll = { onChip(CHIP_ALL) },
            onPick = onPick,
            onOpen = onOpen,
            onQuickWatch = onGameHold,
            leaguesLine = if (effectiveChip == CHIP_ALL && leagueView == null) leaguesLine else null,
            leaguesBarReq = leaguesBarReq,
            onChooseLeagues = { leaguesOpen = true }
        )
    }

    // ---- Tables: your leagues' tables
    if (effectiveChip == CHIP_TABLES) {
        TablesPage(
            viewModel = viewModel,
            follows = follows,
            settings = settings,
            now = now,
            use24h = use24h,
            videoOn = videoOn,
            videoSlot = videoSlot,
            header = { SportsHubHeader(now, use24h, filters) },
            request = null,
            focusTable = false,
            onOpen = onOpen,
            onQuickWatch = onQuickWatch
        )
        return
    }

    // ---- League Networks: each league's own channel
    if (effectiveChip == CHIP_NETWORKS) {
        LeagueNetworksPage(
            viewModel = viewModel,
            settings = settings,
            now = now,
            use24h = use24h,
            videoOn = videoOn,
            videoSlot = videoSlot,
            playingKey = playingKey,
            header = { SportsHubHeader(now, use24h, filters) },
            onWatchFull = onWatchChannel
        )
        return
    }

    // ---- My Teams: rows (the next big game, Live & Upcoming, a row per team and league)
    if (rowsPage) {
        // Always there on My Teams (the view model builds the rows with the rest of the page).
        val page = pageData?.rows ?: MyTeamsPage(emptyList(), emptyList())
        val places = if (!settings.hideScores && follows.teams.isNotEmpty()) {
            val tables by viewModel.repo.standings.collectAsStateWithLifecycle()
            LaunchedEffect(follows.teams) { viewModel.repo.loadTeamTables() }
            remember(tables, follows.teams) {
                follows.teams.mapNotNull { t -> tables[t.leagueId]?.placeText(t.teamId, context)?.let { t.key to it } }.toMap()
            }
        } else emptyMap()
        Box(Modifier.fillMaxSize()) {
            MyTeamsRows(
                page = page,
                loading = !pageReady,
                places = places,
                sport = rowsSport,
                follows = follows,
                settings = settings,
                matches = matches,
                now = now,
                use24h = use24h,
                playingKey = playingKey.takeIf { onAir },
                videoOn = videoOn,
                videoSlot = videoSlot,
                windowInUse = windowInUse,
                viewModel = viewModel,
                header = { SportsHubHeader(now, use24h, filters) },
                columnState = rowsState,
                rowState = rowState,
                requesterFor = requesterFor,
                lastFocus = lastRowFocus,
                onFocusKey = onRowFocus,
                autoFocus = !focusedOnce || rowsReturning,
                returning = rowsReturning,
                onReturned = { focusedOnce = true; onRowsReturned(); onReturned() },
                jumpToHero = contentJump,
                onOpen = onOpen,
                onQuickWatch = onGameHold,
                onPick = onPick
            )
            LiveText(
                when {
                    autoplay -> stringResource(R.string.iptv_sports_hint_autoplay_rows)
                    videoOn -> stringResource(R.string.iptv_sports_hint_rows_window)
                    else -> stringResource(R.string.iptv_sports_hint_rows)
                },
                color = NuvioTheme.colors.TextTertiary, size = 10.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 60.dp, bottom = 8.dp)
            )
            statusLine()
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
    if (videoOn) {
        // The same top bar as every Sports page, then the list with the video window beside it.
        // Stops above the hint line at the bottom, so no game sits behind it.
        Column(Modifier.fillMaxSize().padding(start = 56.dp, end = 28.dp, top = 20.dp, bottom = SportsSpace.Bottom)) {
            SportsHubHeader(now, use24h, filters)
            Spacer(Modifier.height(SportsSpace.RowGap))
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.width(LIST_WIDTH).fillMaxHeight()) {
                    dayBar(Modifier.fillMaxWidth())
                    sportBar()
                    Spacer(Modifier.height(SportsSpace.RowGap))
                    list(Modifier.weight(1f))
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f).fillMaxHeight().padding(top = SportsSpace.RowPad)) {
                    if (windowInUse) {
                        videoSlot(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        Spacer(Modifier.height(10.dp))
                        NowPlayingPanel(events.value, matches, settings, now, use24h, playingKey, viewModel)
                    } else {
                        // Nothing in the window: the highlighted game and its league's table.
                        HubIdlePanel(
                            focusedId = hubFocus,
                            listState = listState,
                            shown = remember(sections) { sections.live + sections.upcoming + sections.weekLong + sections.finished },
                            matches = matches,
                            settings = settings,
                            hasChannels = hasChannels,
                            now = now,
                            use24h = use24h,
                            viewModel = viewModel,
                            modifier = Modifier.fillMaxWidth().weight(1f)
                        )
                    }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(start = 56.dp, end = 36.dp, top = 20.dp, bottom = SportsSpace.Bottom)) {
            SportsHubHeader(now, use24h, filters)
            Spacer(Modifier.height(SportsSpace.RowGap))
            dayBar(Modifier.fillMaxWidth())
            sportBar()
            Spacer(Modifier.height(SportsSpace.RowGap))
            list(Modifier.weight(1f))
        }
    }
    LiveText(
        when {
            autoplay -> stringResource(R.string.iptv_sports_hint_autoplay)
            videoOn -> stringResource(R.string.iptv_sports_hint_window)
            else -> stringResource(R.string.iptv_sports_hint)
        },
        color = NuvioTheme.colors.TextTertiary, size = 10.sp,
        modifier = Modifier.align(Alignment.BottomStart).padding(start = 60.dp, bottom = 8.dp)
    )
    statusLine()
    if (leaguesOpen) {
        LeaguesPicker(
            settings = settings,
            followed = remember(follows) { viewModel.repo.followedLeagueIds(follows) },
            onToggle = { l -> viewModel.repo.updateSettings { SportsCatalog.toggleShown(l, it) } },
            onSetAll = { list, on -> viewModel.repo.updateSettings { SportsCatalog.setShown(list, on, viewModel.repo.followedLeagueIds(follows), it) } },
            onDismiss = { leaguesOpen = false; leaguesClosed++ }
        )
    }
    }
}

@Composable
internal fun SportsScoresToggle(
    hideScores: Boolean,
    modifier: Modifier = Modifier,
    labelPadding: Dp = 12.dp,
    onToggle: () -> Unit
) {
    FilterIcon(
        icon = "",
        label = stringResource(if (hideScores) R.string.sports_hub_show_scores else R.string.sports_hub_hide_scores),
        selected = hideScores,
        modifier = modifier,
        labelPadding = labelPadding,
        vector = if (hideScores) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
        labelOnFocus = true,
        onClick = onToggle
    )
}

/** The top bar of every Sports page: the pages and buttons ([filters]), then the time. */
@Composable
internal fun SportsHubHeader(
    now: Long,
    use24h: Boolean,
    filters: @Composable (Modifier) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        filters(Modifier.weight(1f))
        Box(
            modifier = Modifier.padding(start = 12.dp).widthIn(min = if (use24h) 46.dp else 64.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            LiveText(formatClock(now, use24h), size = 15.sp, weight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun GameList(
    modifier: Modifier,
    sections: DaySections,
    columns: Int,
    day: Int,
    matches: Map<String, List<ChannelMatch>>,
    follows: SportsFollows,
    settings: SportsSettings,
    now: Long,
    use24h: Boolean,
    loading: Boolean,
    hasChannels: Boolean,
    playingKey: String?,
    listState: androidx.compose.foundation.lazy.LazyListState,
    firstContent: FocusRequester,
    requesterFor: (String) -> FocusRequester,
    emptyChip: String,
    byDate: Boolean,
    anyToday: Boolean,
    /** A picked league with nothing this day: the note above its next match day's games. */
    notice: Pair<String, String>? = null,
    /** What the empty page says instead of the usual (a picked league with nothing coming up). */
    emptyText: String? = null,
    onShowAll: () -> Unit,
    onPick: () -> Unit,
    onOpen: (SportsEvent) -> Unit,
    onQuickWatch: (SportsEvent) -> Unit,
    /** All Events only: the "Edit League List" bar above the games (null: no bar). */
    leaguesLine: String? = null,
    leaguesBarReq: FocusRequester? = null,
    onChooseLeagues: () -> Unit = {}
) {
    val playingId = playingKey?.let { key ->
        val games = remember(sections) { sections.live + sections.upcoming + sections.weekLong + sections.finished }
        playingEventId(key, games, matches, now)
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val comingUpLabel = stringResource(R.string.iptv_sports_coming_up)
    val scheduleLabel = stringResource(R.string.iptv_sports_schedule)
    val didntStartLabel = stringResource(R.string.iptv_sports_didnt_start)
    val upcomingGroups = remember(sections, byDate, day, now / 60_000L, comingUpLabel) {
        if (byDate) sections.upcoming.groupBy { dayWord(context, it.startMs, now) }.toList()
        else listOf((if (day == 0) comingUpLabel else if (day > 0) scheduleLabel else didntStartLabel) to sections.upcoming)
    }
    fun playing(ev: SportsEvent) = ev.id == playingId
    LazyColumn(
        state = listState,
        // Nothing to the right of the list (the video window isn't a button): Right stays put
        // instead of jumping up to the day tabs.
        modifier = modifier.keepFocusWhileHeld(neverRight = true),
        // Room for the highlight's glow and bigger size at the edges.
        contentPadding = PaddingValues(start = 8.dp, end = 10.dp, top = SportsSpace.RowPad, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(SportsSpace.Card)
    ) {
        if (leaguesLine != null) item(key = "leagues_bar") {
            LeaguesBar(leaguesLine, if (leaguesBarReq != null) Modifier.focusRequester(leaguesBarReq) else Modifier, onClick = onChooseLeagues)
        }
        if (!hasChannels) item(key = "nochannels") {
            LiveText(
                stringResource(R.string.iptv_sports_no_playlist_list),
                color = SportsLook.Dim, size = 12.sp, modifier = Modifier.padding(vertical = 4.dp)
            )
        }
        if (notice != null && !loading) item(key = "next_day_note") { NextMatchDayNote(notice.first, notice.second) }
        if (loading) {
            item(key = "ph_label") { SectionHeader(stringResource(R.string.iptv_sports_live_now), live = true, bottom = 0.dp) }
            items(3, key = { "ph_$it" }) { PlaceholderCard() }
            return@LazyColumn
        }
        var firstUsed = false
        fun firstMod(): Modifier = if (!firstUsed) { firstUsed = true; Modifier.focusRequester(firstContent) } else Modifier
        fun cardRows(prefix: String, list: List<SportsEvent>) {
            val first = firstMod()
            items((list.size + columns - 1) / columns, key = { prefix + list[it * columns].id }) { ri ->
                val start = ri * columns
                val row = list.subList(start, minOf(start + columns, list.size))
                val rowFirst = if (ri == 0) first else Modifier
                Row(horizontalArrangement = Arrangement.spacedBy(SportsSpace.Card)) {
                    row.forEachIndexed { i, ev ->
                        GameCard(
                            ev = ev,
                            follows = follows,
                            now = now,
                            use24h = use24h,
                            hideScores = settings.hideScores,
                            playing = playing(ev),
                            modifier = Modifier.weight(1f).then(if (i == 0) rowFirst else Modifier).focusRequester(requesterFor(ev.id)),
                            onClick = { onOpen(ev) },
                            onLongClick = { onQuickWatch(ev) }
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (sections.live.isNotEmpty()) {
            item(key = "live_label") { SectionHeader(stringResource(R.string.iptv_sports_live_now), live = true, count = sections.live.size, bottom = 0.dp) }
            cardRows("live_", sections.live)
        }
        if (sections.upcoming.isNotEmpty()) {
            // A league's week: a heading per day ("SATURDAY 24 OCT"); a day: one heading.
            upcomingGroups.forEach { (label, groupList) ->
                item(key = "up_label_$label") { SectionHeader(label.uppercase(), count = groupList.size, bottom = 0.dp) }
                val first = firstMod()
                items((groupList.size + columns - 1) / columns, key = { "up_" + groupList[it * columns].id }) { ri ->
                    val start = ri * columns
                    val row = groupList.subList(start, minOf(start + columns, groupList.size))
                    val rowFirst = if (ri == 0) first else Modifier
                    Row(horizontalArrangement = Arrangement.spacedBy(SportsSpace.Card)) {
                        row.forEachIndexed { i, ev ->
                            val ms = matches[ev.id].orEmpty()
                            UpcomingRow(
                                ev = ev,
                                channel = ms.firstOrNull()?.channel?.name ?: ev.broadcasts.firstOrNull(),
                                follows = follows,
                                reminded = follows.reminders.any { it.eventId == ev.id },
                                use24h = use24h,
                                playing = playing(ev),
                                modifier = Modifier.weight(1f).then(if (i == 0) rowFirst else Modifier).focusRequester(requesterFor(ev.id)),
                                onClick = { onOpen(ev) },
                                onLongClick = { onQuickWatch(ev) }
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (sections.weekLong.isNotEmpty()) {
            item(key = "week_label") { SectionHeader(stringResource(R.string.iptv_sports_this_week), count = sections.weekLong.size, bottom = 0.dp) }
            cardRows("week_", sections.weekLong)
        }
        if (sections.finished.isNotEmpty()) {
            item(key = "done_label") { SectionHeader(if (day < 0 || byDate) stringResource(R.string.iptv_sports_results) else stringResource(R.string.iptv_sports_finished), count = sections.finished.size, bottom = 0.dp) }
            cardRows("done_", sections.finished)
        }
        val hasContent = sections.live.isNotEmpty() || sections.upcoming.isNotEmpty() || sections.finished.isNotEmpty() || sections.weekLong.isNotEmpty()
        if (!hasContent) item(key = "empty") {
            EmptyDay(chip = emptyChip, loading = false, anyToday = anyToday, followsEmpty = follows.isEmpty, onShowAll = onShowAll, onPick = onPick, text = emptyText)
        }
    }
}

/** All Events: how many leagues show, and the way into the list that turns them on and off. */
@Composable
private fun LeaguesBar(line: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .clip(SportsLook.SmallShape)
            .background(if (focused) NuvioTheme.colors.FocusBackground.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.05f))
            .border(if (focused) NuvioTheme.focusRing.border(2.dp) else androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)), SportsLook.SmallShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .height(SportsSpace.Control)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiveText(line, color = SportsLook.Dim, size = 12.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        LiveText(stringResource(R.string.iptv_sports_edit_league_list_arrow), color = Color.White, size = 13.sp, weight = FontWeight.Bold)
    }
}

/**
 * The leagues on All Events, grouped by sport (each group closed to begin with) with a search box
 * on top. OK on a sport opens or closes it; OK on a league turns it on or off. Searching opens
 * every sport that has a match. The order never changes while the list is open, so a league
 * doesn't jump away from the highlight when you press OK.
 */
@Composable
private fun LeaguesPicker(
    settings: SportsSettings,
    followed: Set<String>,
    onToggle: (League) -> Unit,
    onSetAll: (List<League>, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf(emptySet<Sport>()) }
    val groups = remember {
        val all = SportsCatalog.ordered(settings)
        Sport.entries.mapNotNull { s -> all.filter { it.sport == s }.takeIf { it.isNotEmpty() }?.let { s to it } }
    }
    val q = query.trim().lowercase()
    val searching = q.isNotEmpty()
    val shown = if (!searching) groups else groups.mapNotNull { (s, list) ->
        val hits = if (stringResource(s.labelRes).lowercase().contains(q)) list else list.filter { it.name.lowercase().contains(q) || it.short.lowercase().contains(q) }
        if (hits.isEmpty()) null else s to hits
    }
    SportsDialog(onDismiss = onDismiss, width = 620.dp) {
        LiveText(stringResource(R.string.iptv_sports_edit_league_list), size = 18.sp, weight = FontWeight.Bold)
        LiveText(stringResource(R.string.iptv_sports_edit_leagues_hint), color = SportsLook.Dim, size = 12.sp, maxLines = 3)
        Spacer(Modifier.height(8.dp))
        LiveTextField(
            value = query, onValueChange = { query = it }, hint = stringResource(R.string.iptv_sports_search_leagues), focusRequester = field,
            onDone = { keyboard?.hide(); runCatching { first.requestFocus() } }
        )
        Spacer(Modifier.height(8.dp))
        // Everything at once (or, with a search typed, just the leagues it found).
        val scope = shown.flatMap { it.second }
        val switchable = scope.count { it.id !in followed }
        val kept = scope.size - switchable
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SportsAction(if (searching) stringResource(R.string.iptv_sports_turn_these_on) else stringResource(R.string.iptv_sports_turn_all_on), onClick = { onSetAll(scope, true) })
            SportsAction(if (searching) stringResource(R.string.iptv_sports_turn_these_off) else stringResource(R.string.iptv_sports_turn_all_off), onClick = { onSetAll(scope, false) })
            if (kept > 0) LiveText(stringResource(R.string.iptv_sports_followed_stay_on, kept), color = SportsLook.Dim, size = 11.sp)
        }
        Spacer(Modifier.height(8.dp))
        if (searching && shown.isEmpty()) LiveText(stringResource(R.string.iptv_sports_no_leagues_match), color = SportsLook.Dim, size = 12.sp)
        LazyColumn(Modifier.heightIn(max = 300.dp).keepFocusWhileHeld(horizontal = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            shown.forEachIndexed { gi, (sport, list) ->
                val isOpen = searching || sport in open
                item(key = "g_${sport.name}") {
                    val total = groups.first { it.first == sport }.second
                    val on = total.count { it.id in followed || SportsCatalog.shown(it, settings) }
                    // Any league here that can be turned on and isn't: the button turns them on; otherwise it turns them off.
                    val someOff = list.any { it.id !in followed && !SportsCatalog.shown(it, settings) }
                    SportsMenuRow(
                        label = (if (isOpen) "▾   " else "▸   ") + "${sport.icon}  ${stringResource(sport.labelRes)}",
                        detail = if (searching) stringResource(R.string.iptv_sports_leagues_found, list.size) else stringResource(R.string.iptv_sports_leagues_on_of, on, total.size),
                        modifier = if (gi == 0) Modifier.focusRequester(first) else Modifier,
                        action = if (someOff) stringResource(R.string.iptv_sports_turn_all_on) else stringResource(R.string.iptv_sports_turn_all_off),
                        onAction = { onSetAll(list, someOff) },
                        onClick = { if (!searching) open = if (sport in open) open - sport else open + sport }
                    )
                }
                if (isOpen) {
                    items(list, key = { it.id }) { l ->
                        val mine = l.id in followed
                        val on = mine || SportsCatalog.shown(l, settings)
                        SportsMenuRow(
                            label = (if (on) "✓   " else "      ") + l.name,
                            detail = when {
                                mine -> stringResource(R.string.iptv_sports_following)
                                l.guideOnly -> stringResource(R.string.iptv_sports_from_your_guide)
                                else -> null
                            },
                            modifier = Modifier.padding(start = 22.dp),
                            onClick = { if (!mine) onToggle(l) }
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

/**
 * Under the video window: the game that's playing (both teams on their bands with the score and
 * clock), its latest scoring, and the channel it's on. A hint when nothing's playing.
 */
@Composable
private fun NowPlayingPanel(
    events: List<SportsEvent>,
    matches: Map<String, List<ChannelMatch>>,
    settings: SportsSettings,
    now: Long,
    use24h: Boolean,
    playingKey: String?,
    viewModel: SportsViewModel
) {
    val playingId = playingEventId(playingKey, events, matches, now)
    val ev = remember(playingId, events) { events.firstOrNull { it.id == playingId } }
    val match = ev?.let { e -> matches[e.id]?.firstOrNull { it.channel.key == playingKey } }
    if (ev == null) {
        Box(Modifier.fillMaxWidth().sportsFrame(false, accent = NuvioTheme.colors.Secondary).padding(14.dp)) {
            LiveText(
                if (playingKey == null) stringResource(R.string.iptv_sports_hold_ok_hint)
                else stringResource(R.string.iptv_sports_playing_other_channel),
                color = SportsLook.Dim, size = 12.sp, maxLines = 3
            )
        }
        return
    }
    ScoreboardStrip(ev, settings.hideScores, now, use24h, height = 88.dp)
    Spacer(Modifier.height(8.dp))
    val plays = rememberScoringPlays(ev, settings.hideScores, viewModel)
    val sport = SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).sportsFrame(false, accent = NuvioTheme.colors.Secondary).padding(horizontal = 11.dp, vertical = 9.dp)) {
            LiveText(stringResource(R.string.iptv_sports_latest_scoring), color = SportsLook.Dim, size = 9.sp, weight = FontWeight.Black)
            Spacer(Modifier.height(4.dp))
            if (plays.isEmpty()) LiveText(if (settings.hideScores) stringResource(R.string.iptv_sports_scores_hidden) else stringResource(R.string.iptv_sports_no_scoring_yet), color = SportsLook.Dim, size = 10.sp)
            plays.takeLast(2).reversed().forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OneLine(listOfNotNull(p.clock, p.teamAbbr, p.text).joinToString(" · "), Color.White, 10.sp, modifier = Modifier.weight(1f))
                    if (p.awayScore != null && p.homeScore != null) {
                        LiveText(if (sport.homeFirst) " ${p.homeScore}–${p.awayScore}" else " ${p.awayScore}–${p.homeScore}", size = 10.sp, weight = FontWeight.Black)
                    }
                }
            }
        }
        Column(Modifier.width(132.dp).sportsFrame(false, accent = NuvioTheme.colors.Secondary).padding(horizontal = 11.dp, vertical = 9.dp)) {
            LiveText(stringResource(R.string.iptv_sports_watching_on), color = SportsLook.Dim, size = 9.sp, weight = FontWeight.Black)
            Spacer(Modifier.height(4.dp))
            OneLine(match?.channel?.name.orEmpty(), Color.White, 11.sp, FontWeight.ExtraBold)
            match?.quality?.let { LiveText(it, color = NuvioTheme.colors.Secondary, size = 9.sp, weight = FontWeight.Black) }
            matches[ev.id]?.firstOrNull { it.channel.key != playingKey }?.let {
                OneLine(stringResource(R.string.iptv_sports_also_on, it.channel.name), SportsLook.Dim, 9.sp)
            }
        }
    }
}

/** A game's two bands with the status column: the info under the video, the top of the game page. */
@Composable
internal fun ScoreboardStrip(
    ev: SportsEvent,
    hideScores: Boolean,
    now: Long,
    use24h: Boolean,
    height: androidx.compose.ui.unit.Dp,
    big: Boolean = false,
    /** The teams can be highlighted: OK on one opens its card. */
    onTeam: ((Side) -> Unit)? = null,
    /** Before the game (the game page): each team's place, form and chances, and the time column. */
    preGame: Map<String, PreGameTeam>? = null,
    extras: GameExtras? = null,
    /** Where Down from the lower team goes (the game page's "Channels from" button), or null. */
    downTo: FocusRequester? = null,
    /** The channel of yours the game is on (shown under the start time before it begins), or null. */
    channel: String? = null
) {
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val pre = big && ev.state == GameState.PRE && sides.size == 2
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val wide = maxWidth > 640.dp
    Row(Modifier.fillMaxWidth().height(height).sportsFrame(false, accent = NuvioTheme.colors.Secondary)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (sides.size == 2) {
                val showScore = ev.hasScore && !hideScores
                val lead = if (showScore) sides.maxByOrNull { it.score?.toDoubleOrNull() ?: 0.0 } else null
                val tied = showScore && sides[0].score == sides[1].score
                sides.forEach { s ->
                    TeamBand(
                        eventId = ev.id,
                        side = s, showScore = showScore, dim = showScore && !tied && s != lead, followed = false,
                        modifier = Modifier.weight(1f)
                            .then(if (downTo != null && s == sides.last()) Modifier.focusProperties { down = downTo } else Modifier)
                            .then(if (onTeam != null) Modifier.teamSelectable { onTeam(s) } else Modifier),
                        logo = if (big) 44.dp else 30.dp, name = if (big) 19.sp else 13.sp, score = if (big) 34.sp else 22.sp,
                        extra = listOfNotNull(s.record, if (s.home) stringResource(R.string.iptv_sports_home) else stringResource(R.string.iptv_sports_away)).joinToString(" · "),
                        offenseSport = sport.takeIf { ev.state == GameState.LIVE && !hideScores },
                        trailing = preGame?.get(s.team.id)?.takeIf { pre }?.let { t -> @Composable { PreGameTeamStats(t, wide) } }
                    )
                }
            } else {
                EventBand(ev, league, sport, Modifier.fillMaxSize(), big = big)
            }
        }
        if (pre) PreGameTimeColumn(ev, sides, extras, now, use24h, Modifier.width(if (wide) 210.dp else 150.dp), channel = channel)
        else StatusColumn(ev, playing = false, now = now, use24h = use24h, hideScores = hideScores, modifier = Modifier.width(if (big) 150.dp else 124.dp))
    }
    }
}

@Composable
private fun EmptyDay(chip: String, loading: Boolean, anyToday: Boolean, followsEmpty: Boolean, onShowAll: () -> Unit, onPick: () -> Unit, text: String? = null) {
    Column(Modifier.padding(top = 24.dp, start = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LiveText(
            when {
                text != null -> text
                loading && !anyToday -> stringResource(R.string.iptv_sports_getting_todays_games)
                chip == CHIP_MINE && followsEmpty -> stringResource(R.string.iptv_sports_not_following_teams)
                chip == CHIP_MINE -> stringResource(R.string.iptv_sports_nothing_from_teams)
                chip == CHIP_LIVE -> stringResource(R.string.iptv_sports_nothing_on_now)
                else -> stringResource(R.string.iptv_sports_nothing_on_day)
            },
            size = 17.sp, weight = FontWeight.Bold, maxLines = 2
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (chip != CHIP_ALL && anyToday) SportsAction(stringResource(R.string.iptv_sports_see_everything), onClick = onShowAll)
            if (chip == CHIP_MINE) SportsAction(stringResource(R.string.iptv_sports_follow_teams_leagues_action), onClick = onPick)
        }
    }
}

/** A rounded pill button, in the Sports look (Pick Your Teams uses it too). */
@Composable
internal fun SportsPill(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    @Suppress("UNUSED_PARAMETER") small: Boolean = false,
    onClick: () -> Unit
) = SportsAction(text, modifier, selected, onClick = onClick)

// ------------------------------------------------------------------ the game page

@Composable
private fun GamePage(
    ev: SportsEvent,
    matches: List<ChannelMatch>,
    follows: SportsFollows,
    settings: SportsSettings,
    now: Long,
    use24h: Boolean,
    matching: Boolean,
    hasChannels: Boolean,
    videoOn: Boolean,
    playingKey: String?,
    videoSlot: @Composable (Modifier) -> Unit,
    viewModel: SportsViewModel,
    onChoose: (ChannelMatch) -> Unit,
    onWatch: (SportsEvent, List<ChannelMatch>) -> Unit,
    suspendChecks: Boolean,
    onWatchLiveChannel: () -> Unit,
    /** A replay or highlights video from a sports addon (finished games). */
    onPlayReplay: (ChannelMatch) -> Unit,
    onFromStart: (ChannelMatch) -> Unit,
    onFix: () -> Unit,
    /** OK on the Table panel: the league's whole table. */
    onTable: () -> Unit,
    /** A game picked on a team's card. */
    onOpenGame: (SportsEvent) -> Unit,
    onQuickWatch: (SportsEvent) -> Unit,
    /** Where Back goes, shown at the top ("‹  Calendar"); null: the Sports page. */
    backLabel: String? = null,
    onClose: () -> Unit,
    /** The day's other games, for the row across the top (the open one too). */
    others: List<SportsEvent> = emptyList(),
    /** Anything in the video window: the picture takes the score's place. */
    windowInUse: Boolean = false,
    /** Opened from the row across the top of the last game page: the highlight goes back on that row. */
    fromStrip: Boolean = false,
    onStripFocused: () -> Unit = {},
    onOpenFromStrip: (SportsEvent) -> Unit = {}
) {
    val onAir by viewModel.onAir.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val sportsFallback = stringResource(R.string.remote_screen_sports)
    val backText = backLabel ?: sportsFallback
    val noticeContext = androidx.compose.ui.platform.LocalContext.current
    val playScope = androidx.compose.runtime.rememberCoroutineScope()
    val latestEventId = androidx.compose.runtime.rememberUpdatedState(ev.id)
    val gameIsClosing = remember(ev.id) { mutableStateOf(false) }
    var pendingPlay by remember(ev.id) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun leaveGame(action: () -> Unit) {
        gameIsClosing.value = true
        pendingPlay?.cancel()
        viewModel.closeChannelChecks(ev.id)
        action()
    }
    BackHandler { leaveGame(onClose) }
    // The channel picked while a check lets go of the provider: its row says STARTING.
    var startingKey by remember(ev.id) { mutableStateOf<String?>(null) }
    fun playAfterChecks(startKey: String? = null, action: () -> Unit) {
        pendingPlay?.cancel()
        startingKey = startKey
        pendingPlay = playScope.launch {
            try {
                viewModel.stopChannelChecksForPlayback()
                coroutineContext.ensureActive()
                if (!gameIsClosing.value && latestEventId.value == ev.id &&
                    lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) action()
            } finally {
                if (startingKey == startKey) startingKey = null
            }
        }
    }
    // A team's card: Up to the teams at the top, OK on one.
    var cardTeam by remember(ev.id) { mutableStateOf<TeamInfo?>(null) }
    cardTeam?.let { t ->
        TeamCard(
            team = t, row = null, table = null, viewModel = viewModel, follows = follows, settings = settings,
            now = now, use24h = use24h,
            onOpen = { g -> cardTeam = null; if (g.id != ev.id) leaveGame { onOpenGame(g) } },
            onWatch = { g -> cardTeam = null; playAfterChecks { onQuickWatch(g) } },
            onDismiss = { cardTeam = null }
        )
    }
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val showScore = ev.hasScore && !settings.hideScores
    val first = remember(ev.id) { FocusRequester() }
    // Recording works from your own playlists' channels, not from an addon's streams.
    val ownChannels = remember(matches) { matches.filter { it.channel.sourceId != SportsAddonSource.SOURCE_ID } }
    var askRecord by remember(ev.id) { mutableStateOf(false) }
    if (askRecord) {
        val pad by viewModel.recordPadding.collectAsStateWithLifecycle()
        RecordDialog(
            ev = ev, matches = ownChannels, padding = pad, use24h = use24h, hideScores = settings.hideScores,
            onRecord = { m, minutes ->
                askRecord = false
                playAfterChecks { LiveTvNotice.show(viewModel.record(ev, m, minutes)) }
            },
            onDismiss = { askRecord = false }
        )
    }
    val firstAction = remember(ev.id) { FocusRequester() }
    // Your sports addons (HighFly, StremVerse…): streams for this game, or replays once it's over.
    DisposableEffect(ev.id) {
        viewModel.repo.openGame(ev)
        onDispose { gameIsClosing.value = true; pendingPlay?.cancel(); viewModel.repo.closeGame(ev.id) }
    }
    val vodLooked = viewModel.repo.vodMatches.collectAsStateWithLifecycle().value[ev.id]
    // Official highlights and condensed games (ESPN, NHL, MLB, YouTube) go in the same list.
    val official = viewModel.repo.videoMatches.collectAsStateWithLifecycle().value[ev.id]
    val replays = remember(vodLooked, official, settings.showHighlights, settings.showCondensed) {
        SportsVideos.merge(vodLooked.orEmpty(), official.orEmpty(), settings.showHighlights, settings.showCondensed)
    }
    val vodAddons = viewModel.repo.vodAddons.collectAsStateWithLifecycle().value[ev.id]
    val suggestNuvioSports by viewModel.repo.suggestNuvioSports.collectAsStateWithLifecycle()
    val nuvioSportsTipText = stringResource(R.string.iptv_sports_nuvio_sports_tip, SportsAddonSource.NUVIO_SPORTS_NAME, SportsAddonSource.NUVIO_SPORTS_SITE)
    val nuvioSportsTip = if (suggestNuvioSports) nuvioSportsTipText else ""
    // A finished game: once replays turn up, put the highlight on the first one (once per visit).
    val firstReplay = remember(ev.id) { FocusRequester() }
    // Back from watching one of them (or it finished): the highlight goes back on that one.
    val backReplayKey = remember(ev.id) { SportsLaunch.takeLastReplay() }
    val backReplay = remember(ev.id) { FocusRequester() }
    val replayList = rememberLazyListState()
    var replayFocused by remember(ev.id) { mutableStateOf(false) }
    LaunchedEffect(ev.id, replays.isNotEmpty()) {
        if (ev.state == GameState.POST && replays.isNotEmpty() && !replayFocused) {
            delay(150)
            val back = replays.indexOfFirst { it.channel.key == backReplayKey }
            if (back > 0) {
                runCatching { replayList.scrollToItem(back) }
                delay(50)
                if (backReplay.tryRequestFocus()) { replayFocused = true; return@LaunchedEffect }
            }
            if (firstReplay.tryRequestFocus()) replayFocused = true
        }
    }
    val plays = rememberScoringPlays(ev, settings.hideScores, viewModel)

    // More about the game, in the space under it all (see SportsGameExtras), and before it
    // starts, each team's place, form and chances beside its name.
    val extras = rememberGameExtras(ev, viewModel)
    val preGame = if (ev.state == GameState.PRE && sides.size == 2 && !settings.hideScores) {
        val tables by viewModel.repo.standings.collectAsStateWithLifecycle()
        LaunchedEffect(ev.leagueId) {
            if (league != null && viewModel.repo.mayHaveTable(league)) runCatching { viewModel.repo.standings(ev.leagueId) }
        }
        preGameTeams(ev, sides, tables[ev.leagueId], extras)
    } else null

    // "Channels from": the chosen region's channels only, the rest a click away. Worked out from
    // this game's own dozen matches (no new guide search), so it's instant.
    val regionChoice = settings.channelRegion
    val regionCodes = remember(matches) { matches.map { SportsMatcher.channelRegionCode(it.channel) } }
    var pickRegion by remember(ev.id) { mutableStateOf(false) }
    var otherRegions by remember(ev.id, regionChoice) { mutableStateOf(false) }
    val inRegion = if (regionChoice.isBlank()) matches else matches.filterIndexed { i, m ->
        m.score >= 150 || m.channel.sourceId == SportsAddonSource.SOURCE_ID || (videoOn && playingKey == m.channel.key) || ChannelRegions.includes(regionCodes[i], regionChoice)
    }
    // None of them from that region: show them all (with a line saying so) rather than nothing.
    val noneInRegion = regionChoice.isNotBlank() && matches.isNotEmpty() && inRegion.isEmpty()
    val shown = if (regionChoice.isBlank() || otherRegions || noneInRegion) matches else inRegion
    val liveSettings by viewModel.liveSettings.collectAsStateWithLifecycle(initialValue = null)
    val playlists by viewModel.playlists.collectAsStateWithLifecycle(initialValue = null)
    val addonNames = remember(matches) {
        matches.map { it.channel }.filter(BackupOrder::isAddon).map { it.sourceName }.distinct()
    }
    // Your channel order (Channel Order): once set, every feed is its own row in that order.
    val channelSort by viewModel.repo.channelOrder.collectAsStateWithLifecycle()
    val separateFeeds = channelSort.enabled
    val shownRows = remember(shown, playingKey, separateFeeds) {
        if (separateFeeds) shown.map { listOf(it) } else SportsMatcher.groupCopies(shown, playingKey)
    }
    val channelChecks by viewModel.channelChecks.collectAsStateWithLifecycle()
    val checksPaused by viewModel.probeBlockedByPlayback.collectAsStateWithLifecycle()
    val rechecking by viewModel.recheckingChannels.collectAsStateWithLifecycle()
    var manuallyChecked by remember(ev.id) { mutableStateOf(false) }
    val showChecks = settings.autoCheckChannels || manuallyChecked
    // Each actual provider/copy is playable. Verified working sources lead, unavailable ones trail.
    val displayRows = remember(shownRows, showChecks, settings.bestChannelFirst, channelChecks, channelSort) {
        sportsGameChannelRows(shownRows, channelChecks, showChecks, settings.bestChannelFirst, channelSort)
    }
    // BEST: the working channel with the biggest, smoothest picture, when the list's channels differ.
    val bestKey = remember(displayRows, channelChecks, showChecks) {
        bestChannelKey(displayRows.map { it[0] }, channelChecks, showChecks)
    }
    val probeChannels = remember(shownRows) { shownRows.flatten().map { it.channel }.distinctBy { it.key } }
    val latestProbeChannels = androidx.compose.runtime.rememberUpdatedState(probeChannels)
    val channelListState = remember(ev.id) { LazyListState() }
    val watchFocus = remember(ev.id) { FocusRequester() }
    val showWatch = (ev.state == GameState.PRE || ev.state == GameState.LIVE) && (matches.isNotEmpty() || hasChannels)
    val latestPlayingRow = androidx.compose.runtime.rememberUpdatedState(
        if (playingKey == null) -1 else displayRows.indexOfFirst { g -> g.any { it.channel.key == playingKey } }
    )
    // Back from watching one of these channels: the highlight goes back on it, wherever the
    // checks have moved it in the list (not on the top row).
    val playingRow = remember(ev.id) { FocusRequester() }
    LaunchedEffect(ev.id, settings.autoCheckChannels) {
        if (fromStrip) return@LaunchedEffect
        if (matches.isNotEmpty() && ev.state != GameState.POST) {
            val playing = latestPlayingRow.value
            if (playing >= 0) {
                runCatching { channelListState.scrollToItem(playing) }
                if (requestSportsFocus(playingRow)) return@LaunchedEffect
            }
            requestSportsFocus(if (showWatch) watchFocus else first)
        } else requestSportsFocus(if (showWatch) watchFocus else firstAction)
    }
    DisposableEffect(lifecycleOwner, ev.id, settings.autoCheckChannels, ev.state, suspendChecks) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (!suspendChecks && !gameIsClosing.value && ev.state != GameState.POST) {
                    viewModel.openChannelChecks(ev.id, latestProbeChannels.value, settings.autoCheckChannels)
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    pendingPlay?.cancel()
                    viewModel.closeChannelChecks(ev.id)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.closeChannelChecks(ev.id)
        }
    }
    // Candidate changes update the same lease; they must not undo a playback handoff's stop.
    LaunchedEffect(lifecycleOwner, ev.id, probeChannels, settings.autoCheckChannels, ev.state, suspendChecks) {
        if (!suspendChecks && !gameIsClosing.value && ev.state != GameState.POST &&
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.openChannelChecks(ev.id, probeChannels, settings.autoCheckChannels)
        }
    }
    LaunchedEffect(lifecycleOwner, ev.id, displayRows, showChecks, ev.state, channelListState, suspendChecks) {
        if (suspendChecks || !showChecks || ev.state == GameState.POST) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                channelListState.layoutInfo.visibleItemsInfo.flatMap { item ->
                    displayRows.getOrNull(item.index).orEmpty().map { it.channel.key }
                }
            }.distinctUntilChanged().collect { viewModel.prioritizeChannelChecks(it) }
        }
    }
    val elsewhere = remember(matches, inRegion) {
        if (inRegion === matches) 0 else {
            val keep = inRegion.mapTo(HashSet()) { it.channel.key }
            SportsMatcher.groupCopies(matches.filter { it.channel.key !in keep }).size
        }
    }
    // Only worth a button when this game's channels come from more than one place (or a region is set).
    val regionButton = matches.isNotEmpty() && (regionChoice.isNotBlank() || regionCodes.toSet().size > 1)
    // Up from the first channel and Down from the lower team go to it (it sits off to the right,
    // so the TV would otherwise jump past it).
    val regionFocus = remember(ev.id) { FocusRequester() }
    val sortFocus = remember(ev.id) { FocusRequester() }
    val recheckFocus = remember(ev.id) { FocusRequester() }
    val recheckButton = probeChannels.isNotEmpty() && (ev.state == GameState.PRE || ev.state == GameState.LIVE)
    val canRecheck = recheckButton && !rechecking && probeChannels.any { channelChecks[it.key].needsRecheck() }
    val recheckUnavailable = stringResource(R.string.iptv_sports_recheck_unavailable)
    var sortSources by remember(ev.id) { mutableStateOf(false) }
    var restoreSortFocus by remember(ev.id) { mutableStateOf(false) }
    val sortButton = liveSettings != null && playlists != null
    fun dismissSort() {
        sortSources = false
        restoreSortFocus = true
    }
    LaunchedEffect(sortSources, restoreSortFocus, sortButton) {
        if (!sortSources && restoreSortFocus && sortButton && ev.state != GameState.POST) {
            androidx.compose.runtime.withFrameNanos { }
            sortFocus.requestFocus()
            restoreSortFocus = false
        }
    }
    if (sortSources && sortButton && ev.state != GameState.POST) {
        // The same Channel Order screen as Live TV settings and Sports settings.
        BackupOrderDialog(
            settings = checkNotNull(liveSettings), playlists = playlists.orEmpty(),
            addonNames = { (viewModel.repo.liveStreamAddonNames() + addonNames).distinct() },
            groupNames = viewModel::groupNames,
            onUpdate = viewModel::updateLiveSettings, onDismiss = ::dismissSort,
        )
    }
    // What each channel's guide says now (the "Watch on" list's coloured lines), checked every minute.
    var guideNow by remember(ev.id) { mutableStateOf<Map<String, com.nuvio.tv.livetv.model.EpgProgram?>>(emptyMap()) }
    val guideKeys = remember(matches) { matches.filter { it.channel.sourceId != SportsAddonSource.SOURCE_ID }.map { it.channel.key }.distinct() }
    LaunchedEffect(ev.id, guideKeys, now / 60_000L) {
        if (ev.state == GameState.POST || guideKeys.isEmpty()) return@LaunchedEffect
        guideNow = runCatching { viewModel.repo.nowAndNext(guideKeys).mapValues { it.value.first } }.getOrDefault(guideNow)
    }
    // The day's other games (the row across the top): OK on one opens it; the highlight stays on the row.
    val stripReq = remember { FocusRequester() }
    val top: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            LiveText(stringResource(R.string.iptv_sports_back_label, backText), color = SportsLook.Dim, size = 12.sp, weight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            LiveText(listOfNotNull(league?.name, displaySubtitle(noticeContext, ev)?.takeIf { sides.size == 2 }).joinToString(" · "), color = SportsLook.Dim, size = 12.sp)
        }
    }
    val scoreboard: @Composable () -> Unit = {
        ScoreboardStrip(ev, settings.hideScores, now, use24h, height = if (sides.size == 2) 124.dp else 100.dp, big = true, onTeam = { cardTeam = it.team },
            channel = shownRows.firstOrNull()?.firstOrNull()?.channel?.name,
            preGame = preGame, extras = extras.takeIf { !settings.hideScores })
    }
    if (pickRegion) {
        RegionDialog(
            codes = regionCodes,
            current = regionChoice,
            onPick = { code -> pickRegion = false; viewModel.repo.updateSettings { it.copy(channelRegion = code) } },
            onDismiss = { pickRegion = false }
        )
    }
    // Finished games: replays from your sports addons and the leagues' own highlights, so this
    // list goes first and says where they come from when there are none.
    val replaysBlock: @Composable () -> Unit = {
        SectionHeader(stringResource(R.string.iptv_sports_replays_highlights))
        when {
            replays.isNotEmpty() -> LazyColumn(
                Modifier.heightIn(max = 170.dp).keepFocusWhileHeld(horizontal = false),
                state = replayList,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
            ) {
                itemsIndexed(replays, key = { _, m -> m.channel.key }) { i, m ->
                    ChannelLine(m.channel, m.how.text(), name = replayName(m, settings.hideScores), teams = sides.takeIf { it.size == 2 }?.map { bandColor(teamColor(it.team)) }, modifier = when {
                        i == 0 -> Modifier.focusRequester(firstReplay)
                        m.channel.key == backReplayKey -> Modifier.focusRequester(backReplay)
                        else -> Modifier
                    },
                        onClick = { playAfterChecks { onPlayReplay(m) } })
                }
            }
            vodLooked == null || official == null -> LiveText(stringResource(R.string.iptv_sports_looking_for_replays), color = SportsLook.Dim, size = 12.sp,
                modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
            vodAddons != null && vodAddons.isEmpty() -> LiveText(
                stringResource(R.string.iptv_sports_replays_from_addons) + nuvioSportsTip,
                color = SportsLook.Dim, size = 12.sp, maxLines = 4, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp)
            )
            else -> LiveText(
                (vodAddons?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.iptv_sports_no_replay_in_addons, it.joinToString(", ")) }
                    ?: stringResource(R.string.iptv_sports_no_replay_yet)) +
                    stringResource(R.string.iptv_sports_replays_added_later) + nuvioSportsTip,
                color = SportsLook.Dim, size = 12.sp, maxLines = 4, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
    }
    // "Watch on": the right-hand column. Once it's over, only the replays and highlights (your
    // channels have moved on; "From start" still plays it from a channel that keeps catch-up).
    // Before and during the game, your channels, each with what its guide says.
    val watchOn: @Composable (Modifier) -> Unit = { mod ->
        Column(mod) {
            if (ev.state == GameState.POST) { replaysBlock(); return@Column }
            Row(Modifier.padding(top = SportsSpace.SectionTop, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                // The heading always shows in full; the buttons take the room that's left (on a
                // narrow window they slide along as you move through them, instead of squeezing
                // the heading down to "YOUR CHAN…").
                LiveText(stringResource(R.string.iptv_sports_your_channels), color = Color(0xFFC9CCD6), size = 11.sp, weight = FontWeight.Black, maxLines = 1)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Row(
                        Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showWatch) SportsAction(
                            stringResource(R.string.iptv_sports_watch_now),
                            modifier = Modifier.padding(end = 6.dp).focusRequester(watchFocus).focusProperties {
                                if (displayRows.isNotEmpty()) down = first
                            },
                        ) { onWatch(ev, displayRows.flatten()) }
                        if (sortButton) SportsAction(
                            androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_sports_sort_sources),
                            modifier = Modifier.padding(end = 6.dp).focusRequester(sortFocus).focusProperties {
                                if (displayRows.isNotEmpty()) down = first
                            },
                        ) { sortSources = true }
                        if (recheckButton) SportsAction(
                            stringResource(R.string.iptv_sports_recheck),
                            modifier = Modifier.padding(end = 6.dp).focusRequester(recheckFocus).focusProperties { down = first },
                            enabled = canRecheck,
                        ) {
                            if (viewModel.recheckChannels(ev.id)) {
                                manuallyChecked = true
                                val next = if (sortButton) sortFocus else first
                                runCatching { next.requestFocus() }
                            } else LiveTvNotice.show(recheckUnavailable)
                        }
                        if (regionButton) RegionButton(
                            regionChoice,
                            Modifier.padding(end = 6.dp).focusRequester(regionFocus).focusProperties { down = first }
                        ) { pickRegion = true }
                    }
                }
            }
            // "● 7 of 8 working · checked 2m ago": the stream check's result for the whole list, so the
            // rows only speak up when one has a problem.
            if (showChecks && displayRows.isNotEmpty()) {
                val summary = if (manuallyChecked && checksPaused) {
                    stringResource(R.string.iptv_sports_recheck_paused) to SportsLook.Dim
                } else {
                    val keys = if (manuallyChecked) probeChannels.map { it.key } else displayRows.map { it.first().channel.key }
                    checkSummary(keys.map { channelChecks[it] }, now)
                }
                summary?.let { (text, color) ->
                    Row(Modifier.padding(start = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(color))
                        Spacer(Modifier.width(6.dp))
                        LiveText(text, color = SportsLook.Dim, size = 10.sp, weight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
            if (noneInRegion) LiveText(
                stringResource(R.string.iptv_sports_none_in_region, ChannelRegions.shortNameRes(regionChoice)?.let { stringResource(it) } ?: ChannelRegions.shortName(regionChoice)),
                color = SportsLook.Dim, size = 11.sp, maxLines = 2, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp)
            )
            when {
                matches.isNotEmpty() -> LazyColumn(
                    // The whole column (the rest scroll). Target the group: row 0 can be recycled after
                    // scrolling or returning from playback.
                    Modifier.weight(1f, fill = false).focusRequester(first).keepFocusWhileHeld(horizontal = false),
                    state = channelListState,
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    itemsIndexed(displayRows, key = { _, g -> g.first().channel.key }) { i, g ->
                        val m = g[0]
                        val probe = channelChecks[m.channel.key]
                        SportsChannelRow(
                            m = m,
                            finished = ev.state == GameState.POST,
                            playing = videoOn && onAir && playingKey == m.channel.key && (SportsLaunch.pickedGame(playingKey) ?: ev.id) == ev.id,
                            now = now,
                            eventStartMs = ev.startMs,
                            use24h = use24h,
                            copies = g.drop(1),
                            probe = probe,
                            showProbe = showChecks || probe?.failedOver == true,
                            probePosition = i.takeIf { showChecks },
                            best = m.channel.key == bestKey,
                            guide = if (ev.state == GameState.POST || m.channel.sourceId == SportsAddonSource.SOURCE_ID) null
                                else guideLine(noticeContext, ev, m, guideNow[m.channel.key], now, use24h),
                            modifier = (if (i == 0 && (regionButton || sortButton || canRecheck))
                                Modifier.focusProperties {
                                    up = when {
                                        sortButton -> sortFocus
                                        canRecheck -> recheckFocus
                                        else -> regionFocus
                                    }
                                } else Modifier)
                                .then(if (playingKey != null && g.any { it.channel.key == playingKey }) Modifier.focusRequester(playingRow) else Modifier),
                            starting = startingKey == m.channel.key,
                            onClick = { playAfterChecks(m.channel.key) { onChoose(m) } }
                        )
                    }
                    if (regionChoice.isNotBlank() && !noneInRegion && elsewhere > 0) item(key = "other-regions") {
                        SportsAction(
                            if (otherRegions) stringResource(R.string.iptv_sports_only_region_channels, ChannelRegions.shortNameRes(regionChoice)?.let { stringResource(it) } ?: ChannelRegions.shortName(regionChoice))
                            else stringResource(R.string.iptv_sports_more_other_regions, elsewhere),
                            onClick = { otherRegions = !otherRegions }
                        )
                    }
                }
                matching -> LiveText(stringResource(R.string.iptv_sports_looking_through_channels), color = SportsLook.Dim, size = 12.sp)
                !hasChannels -> LiveText(stringResource(R.string.iptv_sports_no_playlist_add_one), color = SportsLook.Dim, size = 12.sp)
                // Too far off to have been looked for yet: say when it will be.
                ev.startMs - System.currentTimeMillis() > SportsMatcher.AHEAD_MS -> LiveText(
                    stringResource(
                        R.string.iptv_sports_channels_checked_from,
                        java.text.SimpleDateFormat(if (use24h) "EEE HH:mm" else "EEE h:mm a", java.util.Locale.getDefault())
                            .format(java.util.Date(ev.startMs - SportsMatcher.AHEAD_MS))
                    ),
                    color = SportsLook.Dim, size = 12.sp, maxLines = 3
                )
                else -> LiveText(
                    (if (ev.state == GameState.LIVE) stringResource(R.string.iptv_sports_not_found_yet)
                    else stringResource(R.string.iptv_sports_not_in_guides)) +
                        stringResource(R.string.iptv_sports_know_where_on),
                    color = SportsLook.Dim, size = 12.sp, maxLines = 3
                )
            }
        }
    }
    // Remind me, record, follow the teams, fix the channel: one line under the game.
    val actions: @Composable () -> Unit = {
        LazyRow(
            Modifier.fillMaxWidth().keepFocusWhileHeld(vertical = false),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
        ) {
            var firstSet = false
            fun f(): Modifier = if (!firstSet) { firstSet = true; Modifier.focusRequester(firstAction) } else Modifier
            if (ev.state == GameState.POST) {
                val m = f()
                item { SportsAction(stringResource(R.string.iptv_sports_watch_live_channel), modifier = m, onClick = onWatchLiveChannel) }
            }
            val replay = matches.firstOrNull { it.catchup }
            if (replay != null && (ev.state == GameState.LIVE || ev.state == GameState.POST)) {
                val m = f()
                item { SportsAction(stringResource(R.string.iptv_sports_from_start), modifier = m, onClick = { playAfterChecks { onFromStart(replay) } }) }
            }
            if (ev.state == GameState.PRE && ev.hasTime) {
                val m = f()
                item {
                    val on = follows.reminders.any { it.eventId == ev.id }
                    SportsAction(if (on) stringResource(R.string.iptv_sports_reminder_set) else stringResource(R.string.iptv_sports_remind_me), modifier = m, selected = on, onClick = {
                        viewModel.repo.toggleReminder(ev)
                        LiveTvNotice.show(noticeContext.getString(if (on) R.string.iptv_sports_reminder_cancelled else R.string.iptv_sports_will_remind))
                    })
                }
                // With a reminder: switch to the game by itself just before it starts.
                if (follows.reminders.any { it.eventId == ev.id }) {
                    item {
                        val auto = follows.reminders.firstOrNull { it.eventId == ev.id }?.autoSwitch ?: settings.autoSwitch
                        SportsAction(if (auto) stringResource(R.string.iptv_sports_auto_switch_on) else stringResource(R.string.iptv_sports_auto_switch), selected = auto, onClick = {
                            viewModel.repo.setAutoSwitch(ev, !auto)
                            LiveTvNotice.show(noticeContext.getString(if (auto) R.string.iptv_sports_will_ask_before_switching else R.string.iptv_sports_will_switch_before_start))
                        })
                    }
                }
            }
            // Score alerts for just this game (its scores and the final result), when its teams aren't followed.
            if ((ev.state == GameState.PRE || ev.state == GameState.LIVE) && sides.size == 2 && !settings.hideScores &&
                !viewModel.repo.alertsFromFollows(ev, follows)
            ) {
                val m = f()
                item {
                    val on = follows.alertGames.any { it.eventId == ev.id }
                    SportsAction(if (on) stringResource(R.string.iptv_sports_score_alerts_on) else stringResource(R.string.iptv_sports_score_alerts), modifier = m, selected = on, onClick = {
                        viewModel.repo.toggleGameAlerts(ev)
                        LiveTvNotice.show(noticeContext.getString(if (on) R.string.iptv_sports_score_alerts_off else R.string.iptv_sports_score_alerts_notice))
                    })
                }
            }
            // Record: pick the channel and how long.
            if (ev.hasTime && (ev.state == GameState.PRE || ev.state == GameState.LIVE) && ownChannels.isNotEmpty()) {
                val m = f()
                item {
                    val rec = isRecording(ev)
                    SportsAction(if (rec) stringResource(R.string.iptv_sports_recording_set) else stringResource(R.string.iptv_gear_record), modifier = m, selected = rec, dot = Color(0xFFE53935), onClick = {
                        if (rec) { viewModel.cancelRecording(ev); LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_recording_cancelled)) } else askRecord = true
                    })
                }
            }
            // Pin the live score to the corner (up to three games; shows while something plays).
            if (ev.state == GameState.LIVE && sides.size == 2 && showScore && settings.pinnedScores) {
                val m = f()
                item {
                    val pinned = SportsLive.pins.collectAsStateWithLifecycle().value.contains(ev.id)
                    SportsAction(if (pinned) stringResource(R.string.iptv_sports_pinned) else stringResource(R.string.iptv_sports_pin_score), modifier = m, selected = pinned, onClick = {
                        val now = SportsLive.togglePin(ev.id)
                        LiveTvNotice.show(noticeContext.getString(if (now) R.string.iptv_sports_score_pinned_notice else R.string.iptv_sports_score_unpinned))
                    })
                }
            }
            sides.forEach { side ->
                val m = f()
                item {
                    val following = follows.followsTeam(ev.leagueId, side.team.id)
                    SportsAction(
                        if (following) stringResource(R.string.iptv_sports_followed_team, side.team.name) else stringResource(R.string.iptv_sports_follow_team, side.team.name),
                        modifier = m, selected = following,
                        tint = bandColor(teamColor(side.team)),
                        onClick = { viewModel.repo.toggleTeam(side.team) }
                    )
                }
            }
            val m = f()
            item { SportsAction(stringResource(R.string.iptv_sports_fix_channel), modifier = m, onClick = onFix) }
        }
    }
    val details: @Composable (Boolean) -> Unit = { detailsFocused ->
        Column(Modifier.fillMaxWidth()) {
            if (sides.size == 2 && showScore && sides.any { it.periods.isNotEmpty() } && (sport != Sport.RUGBY || periodsAddUp(sides))) {
                Column(Modifier.fillMaxWidth().sportsFrame(false, accent = NuvioTheme.colors.Secondary).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    LiveText(stringResource(periodHeading(sport)), color = SportsLook.Dim, size = 9.sp, weight = FontWeight.Black)
                    Spacer(Modifier.height(4.dp))
                    PeriodTable(sides)
                }
                Spacer(Modifier.height(8.dp))
            }
            Column(Modifier.fillMaxWidth().sportsFrame(detailsFocused, accent = NuvioTheme.colors.Secondary).padding(horizontal = 12.dp, vertical = 9.dp)) {
                when {
                    settings.hideScores && ev.state != GameState.PRE -> LiveText(
                        stringResource(R.string.sports_hub_show_scores_hint), color = SportsLook.Dim, size = 12.sp, maxLines = 2
                    )
                    ev.standings.isNotEmpty() -> {
                        // A race's finishing order (running order while it's on), a golf leaderboard.
                        LiveText(
                            when {
                                sport == Sport.TENNIS -> stringResource(R.string.iptv_sports_matches)
                                sport == Sport.FIGHTING -> if (ev.state == GameState.PRE) stringResource(R.string.iptv_sports_fight_card) else stringResource(R.string.iptv_sports_results)
                                sport == Sport.GOLF -> if (ev.state == GameState.LIVE) stringResource(R.string.iptv_sports_leaderboard) else stringResource(R.string.iptv_sports_final_leaderboard)
                                ev.state == GameState.LIVE -> stringResource(R.string.iptv_sports_running_order)
                                else -> stringResource(R.string.iptv_sports_results)
                            },
                            color = SportsLook.Dim, size = 9.sp, weight = FontWeight.Black
                        )
                        Spacer(Modifier.height(2.dp))
                        // All of it (a whole fight card or leaderboard): the box scrolls.
                        val posWidth = standingPosWidth(ev.standings)
                        ev.standings.forEach { st -> StandingRow(st, posWidth) }
                    }
                    plays.isNotEmpty() -> {
                        LiveText(stringResource(R.string.iptv_sports_latest_scoring), color = SportsLook.Dim, size = 9.sp, weight = FontWeight.Black)
                        Spacer(Modifier.height(2.dp))
                        plays.takeLast(4).reversed().forEach { p -> PlayRow(p, sport, sides) }
                    }
                    ev.state == GameState.PRE -> {
                        LiveText(
                            SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date(ev.startMs)) + " · " + startLabel(noticeContext, ev, use24h),
                            size = 14.sp, weight = FontWeight.Bold
                        )
                        if (ev.broadcasts.isNotEmpty()) LiveText(stringResource(R.string.iptv_sports_on_tv, ev.broadcasts.joinToString(", ")), color = SportsLook.Dim, size = 12.sp)
                    }
                    ev.state == GameState.LIVE && !ev.hasScore -> LiveText(
                        stringResource(R.string.iptv_sports_no_live_score),
                        color = SportsLook.Dim, size = 12.sp, maxLines = 2
                    )
                    else -> LiveText(displayNote(noticeContext, ev) ?: displaySubtitle(noticeContext, ev) ?: league?.name.orEmpty(), color = SportsLook.Dim, size = 12.sp, maxLines = 3)
                }
                // What the show or event is (wrestling: from TheSportsDB).
                ev.about?.let {
                    Spacer(Modifier.height(6.dp))
                    LiveText(it, color = Color.White.copy(alpha = 0.85f), size = 12.sp, maxLines = 5)
                }
            }
        }
    }

    // The tabs under the game: Overview (the score by period, the scoring, a race's order…), then
    // every panel the game has (stats, line-ups, the table, head to head…). Moving onto a tab shows it.
    val tabs = gameExtrasTabs(ev, extras, settings, viewModel)
    var tab by remember(ev.id) { mutableStateOf("overview") }
    val tabKey = tab.takeIf { k -> k == "overview" || tabs.any { it.second.key == k } } ?: "overview"
    val showVideo = videoOn && windowInUse
    // Overview's box: when there's more than fits (a fight card, a leaderboard), OK on Overview
    // (or Down from the tabs) puts the highlight in it, and Up/Down scroll it.
    val detailsReq = remember(ev.id) { FocusRequester() }
    val detailsScroll = remember(ev.id) { androidx.compose.foundation.ScrollState(0) }
    val tabRow: @Composable () -> Unit = tabRow@{
        // Overview on its own (no stats, line-ups…): nothing to switch between, so no tab.
        if (tabs.isEmpty()) return@tabRow
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                Modifier.weight(1f).keepFocusWhileHeld(vertical = false),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = SportsSpace.RowPad)
            ) {
                item(key = "overview") {
                    GameTabButton(stringResource(R.string.iptv_sports_overview), tabKey == "overview", onSelect = { tab = "overview" }, onClick = {
                        if (detailsScroll.maxValue > 0) runCatching { detailsReq.requestFocus() }
                    })
                }
                items(tabs, key = { it.second.key }) { (label, panel) ->
                    GameTabButton(
                        label, tabKey == panel.key,
                        onSelect = { tab = panel.key },
                        onClick = { if (panel.key == "table") leaveGame(onTable) }
                    )
                }
            }
        }
    }
    val tabContent: @Composable (Modifier) -> Unit = { m ->
        val panel = tabs.firstOrNull { it.second.key == tabKey }?.second
        if (panel == null) ScrollingDetails(m, detailsScroll, detailsReq) { f -> details(f) }
        else Row(m) { ExtrasBox(panel) }
    }
    // Back on this page after OK on a game in the top row: the highlight stays on that row.
    LaunchedEffect(ev.id, fromStrip) {
        if (!fromStrip) return@LaunchedEffect
        requestSportsFocus(stripReq)
        onStripFocused()
    }
    // Something playing: the two teams' colours wash across the top of the page and fade into it.
    Box(Modifier.fillMaxSize()) {
    if (showVideo && sides.size == 2) TeamColourWash(sides, Modifier.fillMaxWidth().height(TEAM_WASH_HEIGHT))
    Column(Modifier.fillMaxSize().padding(start = 56.dp, end = 28.dp, top = 14.dp)) {
        if (others.size > 1) {
            GamesStrip(others, ev.id, settings.hideScores, use24h, openReq = stripReq,
                onOpen = { game -> leaveGame { onOpenFromStrip(game) } })
            Spacer(Modifier.height(6.dp))
        }
        top()
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val watchWidth = minOf(WATCH_WIDTH, maxWidth * 0.42f)
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (showVideo) {
                        GamePreviewHeader(ev, sides, settings.hideScores, now, use24h, sport, videoSlot)
                    } else scoreboard()
                    Spacer(Modifier.height(8.dp))
                    actions()
                    Spacer(Modifier.height(4.dp))
                    tabRow()
                    Spacer(Modifier.height(6.dp))
                    tabContent(Modifier.weight(1f).fillMaxWidth().padding(start = 6.dp, bottom = 14.dp))
                }
                Spacer(Modifier.width(18.dp))
                watchOn(Modifier.width(watchWidth).fillMaxHeight().padding(bottom = 14.dp))
            }
        }
    }
    }
}

/** The video's height on a wide game page (16:9), leaving room for the tabs under it. */
private val GAME_VIDEO_HEIGHT = 216.dp
private const val GAME_VIDEO_ASPECT_RATIO = 16f / 9f
private val GAME_SCORE_MIN_WIDTH = 144.dp
private val GAME_VIDEO_MIN_WIDTH = 160.dp
private val GAME_SCORE_GAP = 12.dp

/** The game page's "Watch on" column. */
private val WATCH_WIDTH = 360.dp

/** How far down the page the teams' colours reach while something plays. */
private val TEAM_WASH_HEIGHT = 300.dp

@Composable
internal fun GamePreviewHeader(
    ev: SportsEvent,
    sides: List<Side>,
    hideScores: Boolean,
    now: Long,
    use24h: Boolean,
    sport: Sport,
    videoSlot: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val availableVideoWidth = maxWidth - GAME_SCORE_MIN_WIDTH - GAME_SCORE_GAP
        if (availableVideoWidth >= GAME_VIDEO_MIN_WIDTH) {
            val videoWidth = minOf(GAME_VIDEO_HEIGHT * GAME_VIDEO_ASPECT_RATIO, availableVideoWidth)
            Row(Modifier.fillMaxWidth()) {
                videoSlot(Modifier.width(videoWidth).aspectRatio(GAME_VIDEO_ASPECT_RATIO))
                Spacer(Modifier.width(GAME_SCORE_GAP))
                GameScoreColumn(
                    ev, sides, hideScores, now, use24h, sport,
                    Modifier.weight(1f).heightIn(min = videoWidth / GAME_VIDEO_ASPECT_RATIO)
                )
            }
        } else {
            val videoWidth = minOf(maxWidth, GAME_VIDEO_MIN_WIDTH)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GameScoreColumn(ev, sides, hideScores, now, use24h, sport, Modifier.fillMaxWidth(), compact = true)
                videoSlot(Modifier.width(videoWidth).aspectRatio(GAME_VIDEO_ASPECT_RATIO))
            }
        }
    }
}

/** The two teams' colours across the top of a game page, one each side, fading out downwards. */
@Composable
private fun TeamColourWash(sides: List<Side>, modifier: Modifier) {
    val a = bandColor(teamColor(sides[0].team))
    val b = bandColor(teamColor(sides[1].team))
    Box(
        modifier
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Black, 0.45f to Color.Black.copy(alpha = 0.7f), 1f to Color.Transparent),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                )
            }
            .background(
                androidx.compose.ui.graphics.Brush.horizontalGradient(
                    0f to a.copy(alpha = 0.78f), 0.38f to a.copy(alpha = 0.30f),
                    0.62f to b.copy(alpha = 0.30f), 1f to b.copy(alpha = 0.78f)
                )
            )
    )
}

/**
 * Beside the video on a game page: the two teams big (logo, name, record, score; the beaten side
 * dimmed), the state (LIVE clock, FINAL), and the score by period. Too narrow for that: the
 * small version (abbreviations and scores).
 */
@Composable
private fun GameScoreColumn(
    ev: SportsEvent,
    sides: List<Side>,
    hideScores: Boolean,
    now: Long,
    use24h: Boolean,
    sport: Sport,
    modifier: Modifier,
    compact: Boolean = false,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val showScore = ev.hasScore && !hideScores && ev.state != GameState.PRE
    val live = ev.state == GameState.LIVE
    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        val wide = !compact && maxWidth >= 240.dp && sides.size == 2
        if (!wide) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (sides.size == 2) {
                    sides.forEach { s ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                TeamLogo(s.team, 22.dp)
                                Spacer(Modifier.width(6.dp))
                                Column(Modifier.weight(1f)) {
                                    LiveText(s.rankedName(s.team.abbr.ifBlank { s.team.name }), color = Color.White, size = 13.sp, weight = FontWeight.ExtraBold)
                                    if (sport == Sport.AMERICAN_FOOTBALL && !hideScores) s.record?.let { LiveText(it, size = 9.sp, color = SportsLook.Dim) }
                                }
                                if (s.onOffense && live && !hideScores) OffensiveMarker(sport, s, 13.sp)
                            }
                            if (showScore) {
                                LiveText(s.score.orEmpty(), modifier = Modifier.padding(start = 4.dp),
                                    color = Color.White, size = 18.sp, weight = FontWeight.Black)
                            }
                        }
                    }
                } else {
                    LiveText(ev.title, color = Color.White, size = 13.sp, weight = FontWeight.ExtraBold, maxLines = 3)
                }
                LiveText(
                    (if (live) "● " else "") + cornerStatus(context, ev, use24h, hideScores),
                    color = if (live) SportsLook.Live else SportsLook.Dim, size = 11.sp, weight = FontWeight.Black, maxLines = 2
                )
                if (live) GameProgress(progressOf(ev, now))
            }
            return@BoxWithConstraints
        }
        val lead = if (showScore) sides.maxByOrNull { it.score?.toDoubleOrNull() ?: 0.0 } else null
        val tied = showScore && sides[0].score == sides[1].score
        val periods = showScore && sides.any { it.periods.isNotEmpty() } && (sport != Sport.RUGBY || periodsAddUp(sides))
        Column(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp), verticalArrangement = Arrangement.Center) {
            sides.forEach { s ->
                val dim = showScore && !tied && s != lead && ev.state == GameState.POST
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp).graphicsLayer { alpha = if (dim) 0.62f else 1f },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TeamLogo(s.team, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        LiveText(s.rankedName(), color = Color.White, size = 19.sp, weight = FontWeight.Black, maxLines = 1)
                        LiveText(
                            listOfNotNull(s.team.fullName.takeIf { it.isNotBlank() && it != s.team.name }, s.record?.takeIf { !hideScores }).joinToString(" · "),
                            color = Color.White.copy(alpha = 0.72f), size = 11.sp, maxLines = 1
                        )
                    }
                    if (s.onOffense && live && !hideScores) OffensiveMarker(sport, s, 19.sp)
                    if (showScore) LiveText(s.score.orEmpty(), color = Color.White, size = 40.sp, weight = FontWeight.Black)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveText(
                    (if (live) "● " else "") + cornerStatus(context, ev, use24h, hideScores).uppercase(),
                    color = Color.White, size = 10.sp, weight = FontWeight.Black, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(5.dp))
                        .background(if (live) SportsLook.Live else Color.Black.copy(alpha = 0.42f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
                if (periods) {
                    Spacer(Modifier.width(10.dp))
                    OneLine(periodLine(sides, sport), Color.White.copy(alpha = 0.8f), 11.sp, FontWeight.SemiBold, Modifier.weight(1f))
                }
            }
            if (live) {
                Spacer(Modifier.height(6.dp))
                GameProgress(progressOf(ev, now))
            }
        }
    }
}

/** "Q1 14–3 · Q2 20–7 · Q3 8–11 · Q4 3–6": the score in each period, in the sport's team order. */
private fun periodLine(sides: List<Side>, sport: Sport): String {
    val n = sides.maxOf { it.periods.size }
    val prefix = when (sport) {
        Sport.AMERICAN_FOOTBALL -> "Q"
        Sport.BASKETBALL -> "Q"
        Sport.HOCKEY -> "P"
        Sport.FOOTBALL, Sport.RUGBY, Sport.HANDBALL -> "H"
        else -> ""
    }
    return (0 until n).joinToString(" · ") { i ->
        val label = if (prefix.isEmpty()) "${i + 1}" else if (prefix == "Q" && i >= 4) "OT" else if (prefix == "P" && i >= 3) "OT" else "$prefix${i + 1}"
        "$label ${sides[0].periods.getOrNull(i) ?: "–"}–${sides[1].periods.getOrNull(i) ?: "–"}"
    }
}

/**
 * Whether each side's scores by period add up to its score. ESPN's live rugby leaves them at 0
 * all game, which showed 0-0 halves beside a 32-12 score: for rugby such a table is left out.
 */
internal fun periodsAddUp(sides: List<Side>): Boolean = sides.all { s ->
    val total = s.score?.toDoubleOrNull() ?: return@all true
    val parts = s.periods.map { it.toDoubleOrNull() ?: return@all true }
    parts.isEmpty() || kotlin.math.abs(parts.sum() - total) < 0.01
}

@androidx.annotation.StringRes
internal fun periodHeading(sport: Sport): Int = when (sport) {
    Sport.BASEBALL -> R.string.iptv_sports_by_inning
    Sport.HOCKEY -> R.string.iptv_sports_by_period
    Sport.FOOTBALL, Sport.RUGBY, Sport.HANDBALL -> R.string.iptv_sports_by_half
    Sport.AMERICAN_FOOTBALL -> R.string.iptv_sports_by_quarter
    else -> R.string.iptv_sports_by_period
}

@Composable
private fun PeriodTable(sides: List<Side>) {
    val n = sides.maxOf { it.periods.size }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            (1..n).forEach { LiveText(if (it > 9) "E$it" else "$it", color = SportsLook.Faint, size = 10.sp, weight = FontWeight.Bold, modifier = Modifier.width(30.dp)) }
            LiveText(stringResource(R.string.iptv_sports_period_total), color = SportsLook.Faint, size = 10.sp, weight = FontWeight.Bold, modifier = Modifier.width(30.dp))
        }
        sides.forEach { s ->
            Box(Modifier.fillMaxWidth().height(1.dp).background(SportsLook.Divider))
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(teamColor(s.team)))
                Spacer(Modifier.width(7.dp))
                LiveText(s.team.name, size = 12.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                (0 until n).forEach { i -> LiveText(s.periods.getOrNull(i) ?: "–", size = 12.sp, modifier = Modifier.width(30.dp)) }
                LiveText(s.score.orEmpty(), size = 13.sp, weight = FontWeight.Black, modifier = Modifier.width(30.dp))
            }
        }
    }
}

/**
 * Overview's box. Highlightable only when it holds more than fits: then Up/Down scroll it,
 * Up at the top goes back to the tabs, Down at the end goes on as usual.
 */
@Composable
private fun ScrollingDetails(
    modifier: Modifier,
    state: androidx.compose.foundation.ScrollState,
    requester: FocusRequester,
    content: @Composable (Boolean) -> Unit
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    val step = with(LocalDensity.current) { 72.dp.toPx() }
    val canScroll = state.maxValue > 0
    Box(
        modifier
            .focusRequester(requester)
            .focusProperties { canFocus = canScroll }
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> if (state.canScrollForward) { scope.launch { state.animateScrollBy(step) }; true } else false
                    Key.DirectionUp -> if (state.canScrollBackward) { scope.launch { state.animateScrollBy(-step) }; true } else false
                    else -> false
                }
            }
            .focusable()
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(state)) { content(focused && canScroll) }
    }
}

/**
 * The first column's width: a place or round ("1", "QF") fits the narrow one; a fight card's
 * weight classes ("Middleweight") get room to be read instead of being cut to "Midd".
 */
private fun standingPosWidth(rows: List<Standing>): androidx.compose.ui.unit.Dp =
    if (rows.any { it.pos.length > 4 }) 96.dp else 28.dp

@Composable
private fun StandingRow(st: Standing, posWidth: androidx.compose.ui.unit.Dp = 28.dp) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(SportsLook.Divider))
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        LiveText(
            st.pos, size = 11.sp, weight = FontWeight.Black, maxLines = 1,
            color = if (st.pos == "1") Color(0xFFFFCE54) else Color.White,
            modifier = Modifier.width(posWidth).padding(end = if (posWidth > 28.dp) 8.dp else 0.dp)
        )
        OneLine(st.name, Color.White, 12.sp, FontWeight.Bold, modifier = Modifier.weight(1f))
        st.detail?.let { LiveText(it, color = SportsLook.Dim, size = 11.sp, weight = FontWeight.Bold) }
    }
}

@Composable
private fun PlayRow(p: ScoringPlay, sport: Sport, sides: List<Side> = emptyList()) {
    // The scoring team (by its abbreviation): its colour along the line, its logo, its number bold.
    val scorer = p.teamAbbr?.let { ab -> sides.firstOrNull { it.team.abbr.equals(ab, ignoreCase = true) } }
    val c = scorer?.let { bandColor(teamColor(it.team)) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).height(30.dp).clip(RoundedCornerShape(7.dp))
            .then(
                if (c != null) Modifier.background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to c.copy(alpha = 0.55f), 0.45f to c.copy(alpha = 0.12f), 0.8f to Color.Transparent))
                else Modifier
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(c ?: SportsLook.Divider))
        Spacer(Modifier.width(8.dp))
        LiveText(p.clock, color = Color.White.copy(alpha = 0.75f), size = 10.sp, weight = FontWeight.Bold, modifier = Modifier.width(62.dp))
        if (scorer != null) {
            TeamLogo(scorer.team, 18.dp)
            Spacer(Modifier.width(6.dp))
        } else p.teamAbbr?.let { LiveText("$it  ", size = 11.sp, weight = FontWeight.Black) }
        OneLine(p.text, Color.White, 11.sp, modifier = Modifier.weight(1f))
        if (p.awayScore != null && p.homeScore != null) {
            val first = if (sport.homeFirst) p.homeScore else p.awayScore
            val second = if (sport.homeFirst) p.awayScore else p.homeScore
            val firstScored = scorer != null && scorer.home == sport.homeFirst
            val secondScored = scorer != null && !firstScored
            Spacer(Modifier.width(8.dp))
            LiveText(first, color = if (secondScored) SportsLook.Dim else Color.White, size = 12.sp, weight = if (firstScored) FontWeight.Black else FontWeight.SemiBold)
            LiveText(" – ", color = SportsLook.Dim, size = 12.sp)
            LiveText(second, color = if (firstScored) SportsLook.Dim else Color.White, size = 12.sp, weight = if (secondScored) FontWeight.Black else FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
        }
    }
}

// ------------------------------------------------------------------ fixing the channel

@Composable
internal fun FixChannelDialog(ev: SportsEvent, matches: List<ChannelMatch>, hideScores: Boolean, viewModel: SportsViewModel, onDismiss: () -> Unit) {
    val noticeContext = androidx.compose.ui.platform.LocalContext.current
    var picking by remember(ev.id) { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<LiveChannel?>(null) }
    val pick = chosen
    if (pick != null) {
        val networks = ev.broadcasts
        val league = SportsCatalog.league(ev.leagueId)
        val teams = ev.ordered(league?.sport ?: Sport.OTHER).map { it.team }
        if (networks.isEmpty() && teams.isEmpty() && league?.kind != LeagueKind.EVENT) {
            LaunchedEffect(pick.key) {
                viewModel.repo.pickChannel(ev, pick.key)
                LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_saved_game_on_channel, ev.title, pick.name))
                onDismiss()
            }
            return
        }
        val first = remember { FocusRequester() }
        SportsDialog(onDismiss = onDismiss, width = 520.dp, header = { GameHeaderBands(ev, hideScores) }) {
            LiveText(stringResource(R.string.iptv_sports_use_channel_for_more, pick.name), size = 18.sp, weight = FontWeight.Bold, maxLines = 2)
            LiveText(
                (if (networks.isNotEmpty()) stringResource(R.string.iptv_sports_game_is_on, ev.title, networks.joinToString(", ")) else "") +
                    stringResource(R.string.iptv_sports_pick_network_or_team, pick.name),
                color = SportsLook.Dim, size = 12.sp, maxLines = 3
            )
            Spacer(Modifier.height(10.dp))
            var firstUsed = false
            fun firstMod(): Modifier = if (!firstUsed) { firstUsed = true; Modifier.focusRequester(first) } else Modifier
            networks.distinctBy { SportsMatcher.networkKey(it) }.take(6).forEach { n ->
                SportsMenuRow(stringResource(R.string.iptv_sports_yes_every_game, n), firstMod()) {
                    viewModel.repo.pickChannel(ev, pick.key, forNetwork = n)
                    LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_saved_games_use_channel, n, pick.name))
                    onDismiss()
                }
            }
            // A race series, a golf tour, a fight promotion: every event of it on this channel.
            if (league?.kind == LeagueKind.EVENT) {
                SportsMenuRow(stringResource(R.string.iptv_sports_yes_every_league_event, league.name), firstMod()) {
                    viewModel.repo.pickChannel(ev, pick.key, forLeague = true)
                    LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_saved_league_events, league.name, pick.name))
                    onDismiss()
                }
            }
            teams.forEach { t ->
                SportsMenuRow(stringResource(R.string.iptv_sports_yes_every_game, t.name), firstMod()) {
                    viewModel.repo.pickChannel(ev, pick.key, forTeam = t)
                    LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_saved_games_use_channel, t.name, pick.name))
                    onDismiss()
                }
            }
            SportsMenuRow(stringResource(R.string.iptv_sports_just_this_game), firstMod()) {
                viewModel.repo.pickChannel(ev, pick.key)
                LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_saved_game_on_channel, ev.title, pick.name))
                onDismiss()
            }
        }
        LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
        return
    }
    if (picking) {
        ChannelPickerDialog(
            title = stringResource(R.string.iptv_sports_pick_channel_for_game, ev.title),
            initial = "",
            viewModel = viewModel,
            onPick = { chosen = it },
            onDismiss = onDismiss
        )
        return
    }
    val first = remember { FocusRequester() }
    var searching by remember(ev.id) { mutableStateOf(false) }
    var searchMessage by remember(ev.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(ev.id, searching) {
        if (searching) {
            try {
                if (viewModel.repo.findChannelsForGame(ev) > 0) {
                    LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_channel_list_updated, ev.title))
                    onDismiss()
                } else {
                    searchMessage = noticeContext.getString(R.string.iptv_sports_no_channels_matched)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                searchMessage = noticeContext.getString(R.string.iptv_sports_channel_search_failed)
            } finally {
                searching = false
            }
        }
    }
    SportsDialog(onDismiss = onDismiss, width = 560.dp, header = { GameHeaderBands(ev, hideScores) }) {
        LiveText(stringResource(R.string.iptv_sports_fix_the_channel), size = 18.sp, weight = FontWeight.Bold)
        LiveText(searchMessage ?: stringResource(R.string.iptv_sports_fix_channel_hint), color = SportsLook.Dim, size = 12.sp, maxLines = 2)
        Spacer(Modifier.height(8.dp))
        SportsMenuRow(if (searching) stringResource(R.string.iptv_sports_finding_channels) else stringResource(R.string.iptv_sports_find_channels), Modifier.focusRequester(first)) {
            searchMessage = null
            searching = true
        }
        LazyColumn(Modifier.heightIn(max = 260.dp).keepFocusWhileHeld(horizontal = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(matches.filter { it.channel.sourceId != SportsAddonSource.SOURCE_ID }, key = { it.channel.key }) { m ->
                ChannelLine(
                    channel = m.channel,
                    detail = stringResource(R.string.iptv_sports_not_this_channel),
                    onClick = {
                        viewModel.repo.blockChannel(ev, m.channel.key)
                        LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_channel_wont_be_used, m.channel.name))
                    }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        SportsMenuRow(stringResource(R.string.iptv_sports_pick_right_channel)) { picking = true }
        SportsMenuRow(stringResource(R.string.iptv_settings_done)) { onDismiss() }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

/** A channel in a Sports pop-up: logo, name, and a note on the right; white when highlighted. */
@Composable
internal fun ChannelLine(
    channel: LiveChannel,
    detail: String,
    modifier: Modifier = Modifier,
    /** A game's replay or highlight: the two teams' colours, split, beside its name. */
    teams: List<Color>? = null,
    name: String = channel.name,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .clip(SportsLook.SmallShape)
            .background(if (focused) NuvioTheme.colors.FocusBackground.copy(alpha = 0.25f) else Color.Transparent)
            .border(if (focused) NuvioTheme.focusRing.border(2.dp) else androidx.compose.foundation.BorderStroke(0.dp, Color.Transparent), SportsLook.SmallShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (teams != null && teams.size == 2) {
            Row(Modifier.size(width = 34.dp, height = 22.dp).clip(RoundedCornerShape(5.dp))) {
                Box(Modifier.weight(1f).fillMaxHeight().background(teams[0]))
                Box(Modifier.weight(1f).fillMaxHeight().background(teams[1]))
            }
            Spacer(Modifier.width(10.dp))
        }
        // Highlights and replays have no logo: the team colours stand in, so no empty space for one.
        if (teams == null || !channel.logo.isNullOrBlank()) {
            ChannelLogo(channel.logo, backup = channel.logoBackup, size = 22.dp)
            Spacer(Modifier.width(10.dp))
        }
        // Long names scroll on the highlighted line so the whole thing can be read.
        LiveText(name, color = Color.White, size = 14.sp, weight = FontWeight.SemiBold, marquee = focused, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        LiveText(detail, color = SportsLook.Dim, size = 11.sp)
    }
}

/** The user can tune a broadcaster after the game clock ends, including a manual one-off selection. */
@Composable
internal fun EndedGameChannelsDialog(
    event: SportsEvent,
    matches: List<ChannelMatch>,
    viewModel: SportsViewModel,
    onDismiss: () -> Unit,
    onTune: (LiveChannel) -> Unit,
) {
    val noticeContext = androidx.compose.ui.platform.LocalContext.current
    val access = hiltViewModel<SportsWatchViewModel>()
    val allowed by access.allowedChannels.collectAsStateWithLifecycle()
    var addons by remember(event.id) { mutableStateOf<List<LiveChannel>?>(null) }
    LaunchedEffect(event.id, access) {
        sportsCatching { access.liveAddonsForEndedGame(event).collect { addons = it } }
            .onFailure { addons = emptyList() }
    }
    val sources by androidx.compose.runtime.produceState(
        SportsWatchPolicy.EndedChannels(emptyList(), emptyList()), allowed, matches, addons,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            SportsWatchPolicy.endedChannels(allowed, matches, addons.orEmpty())
        }
    }
    val hint = when {
        sources.suggested.isNotEmpty() -> stringResource(R.string.iptv_sports_tune_current_broadcast)
        addons == null -> stringResource(R.string.iptv_sports_looking_for_broadcasts)
        sources.searchable.isEmpty() -> stringResource(R.string.iptv_sports_no_live_channels)
        else -> stringResource(R.string.iptv_sports_no_matching_broadcast)
    }
    ChannelPickerDialog(
        title = stringResource(R.string.iptv_sports_watch_live_channel),
        initial = "",
        viewModel = viewModel,
        channels = sources.searchable,
        suggested = sources.suggested,
        hint = hint,
        onPick = { channel ->
            val playable = if (channel.sourceId == SportsAddonSource.SOURCE_ID) {
                channel in addons.orEmpty() && access.mayPlayEndedGameAddon(event, channel)
            } else access.mayPlay(channel)
            if (playable) onTune(channel) else LiveTvNotice.show(noticeContext.getString(R.string.iptv_sports_channel_unavailable))
        },
        onDismiss = onDismiss,
    )
}

/** Type part of a channel's name; OK on one picks it. */
@Composable
internal fun ChannelPickerDialog(
    title: String,
    initial: String,
    viewModel: SportsViewModel,
    onPick: (LiveChannel) -> Unit,
    onDismiss: () -> Unit,
    channels: List<LiveChannel>? = null,
    suggested: List<LiveChannel> = emptyList(),
    hint: String? = null,
) {
    var q by remember { mutableStateOf(initial) }
    val all = channels ?: remember(viewModel.repo) { viewModel.repo.channelsForPicker() }
    var result by remember(all) { mutableStateOf<ChannelPickerSearchResult<LiveChannel>?>(null) }
    LaunchedEffect(all) {
        channelPickerSearchResults(all, snapshotFlow { q }) { it.name }.collect { result = it }
    }
    val list = if (q.isBlank()) suggested else result?.forQuery(q).orEmpty()
    val searching = result?.query != q
    var focusResultsFor by remember { mutableStateOf<String?>(null) }
    val field = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    SportsDialog(onDismiss = onDismiss, width = 640.dp) {
        LiveText(title, size = 18.sp, weight = FontWeight.Bold, maxLines = 2)
        if (hint != null) LiveText(hint, color = SportsLook.Dim, size = 12.sp, maxLines = 3)
        Spacer(Modifier.height(10.dp))
        // ✓ on the keyboard: down to the channels found (no need to press Back first).
        LiveTextField(
            value = q, onValueChange = { q = it; focusResultsFor = null }, hint = stringResource(R.string.iptv_sports_type_channel_name), focusRequester = field,
            onDone = {
                keyboard?.hide()
                if (list.isNotEmpty()) runCatching { firstResult.requestFocus() }
                else if (searching) focusResultsFor = q
            }
        )
        Spacer(Modifier.height(8.dp))
        if (q.trim().length >= 2 && list.isEmpty() && !searching) {
            LiveText(stringResource(R.string.iptv_sports_no_channel_names_match), color = SportsLook.Dim, size = 12.sp)
        }
        LazyColumn(Modifier.heightIn(max = 330.dp).keepFocusWhileHeld(horizontal = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(list, key = { _, ch -> ch.key }) { i, ch ->
                ChannelLine(channel = ch, detail = listOf(ch.sourceName, ch.group).filter { it.isNotBlank() }.joinToString(" · "), modifier = if (i == 0) Modifier.focusRequester(firstResult) else Modifier, onClick = { onPick(ch) })
            }
        }
    }
    LaunchedEffect(q, result, focusResultsFor) {
        if (focusResultsFor == q && !searching) {
            focusResultsFor = null
            if (list.isNotEmpty()) runCatching { firstResult.requestFocus() }
        }
    }
    val hasSuggestions = androidx.compose.runtime.rememberUpdatedState(suggested.isNotEmpty())
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { if (q.isBlank() && hasSuggestions.value) firstResult.requestFocus() else field.requestFocus() }
    }
}

/** "1:00 PM" etc., also used by the picker and host. */
internal fun clock(ms: Long, use24h: Boolean): String = formatClock(ms, use24h)


/**
 * A game's scoring plays, kept up to date: asked again when the score changes, and every 30
 * seconds while it's on. (ESPN's play list can lag a little behind the score, so asking only
 * when the score changed could leave the newest goal out until the next one.)
 */
@Composable
internal fun rememberScoringPlays(
    ev: SportsEvent, hideScores: Boolean, viewModel: SportsViewModel,
    /** While this is false nothing is asked for. */
    onScreen: () -> Boolean = { true },
): List<ScoringPlay> {
    var plays by remember(ev.id) { mutableStateOf(if (hideScores) emptyList() else viewModel.knownPlays(ev)) }
    val latest = androidx.compose.runtime.rememberUpdatedState(ev)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(ev.id, ev.state, ev.away?.score, ev.home?.score, hideScores) {
        if (hideScores) return@LaunchedEffect
        while (true) {
            // Not while the app is in the background: scores aren't read there, so the game
            // would stay "live" and this would go on asking for as long as the app is kept.
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            if (!onScreen()) snapshotFlow(onScreen).first { it }
            val e = latest.value
            if (e.state != GameState.PRE) plays = viewModel.plays(e)
            if (e.state != GameState.LIVE) break
            delay(30_000)
        }
    }
    return if (hideScores) emptyList() else plays
}
