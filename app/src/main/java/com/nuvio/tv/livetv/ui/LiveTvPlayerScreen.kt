package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.R
import android.content.Context
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.nuvio.tv.livetv.record.CommercialBreak
import com.nuvio.tv.livetv.record.RecordingStatus
import com.nuvio.tv.livetv.record.RecordingAutoSkip
import com.nuvio.tv.livetv.record.RecordingCommercials
import com.nuvio.tv.livetv.record.recordingCommercialBreaks
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.PanelRowLists
import com.nuvio.tv.livetv.model.matchFrameRate
import com.nuvio.tv.livetv.player.LiveTrackOption
import com.nuvio.tv.livetv.player.LiveFrameRateStabilizer
import com.nuvio.tv.livetv.player.liveFrameRateForSession
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.remote.RemoteAction
import com.nuvio.tv.remote.RemoteScreen
import com.nuvio.tv.remote.host.RemoteActionHost
import com.nuvio.tv.remote.host.RemoteHostDefaults
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PlayerDialog { NONE, OPTIONS, AUDIO, SUBTITLES, SCREEN_SIZE, STREAM_INFO, SLEEP, BACKUPS, BACKUP_FLYOUT }
private enum class ChannelOverlay { NONE, RECENT_CHANNELS, BROWSER, SIMPLE_GUIDE }

/** Right twice within this long, in full screen: the backup channels flyout. */
/** Seconds before the next episode of a recording starts by itself. */
private const val UP_NEXT_SECONDS = 10

private const val DOUBLE_RIGHT_MS = 400L
private const val DOUBLE_OK_MS = 700L

/** The picture size saved in settings, as one of Nuvio's own player modes. */
internal fun aspectModeOf(name: String): com.nuvio.tv.ui.screens.player.AspectMode =
    com.nuvio.tv.ui.screens.player.AspectMode.entries.firstOrNull { it.name == name }
        ?: com.nuvio.tv.ui.screens.player.AspectMode.ORIGINAL

@Composable
fun LiveTvPlayerScreen(
    onBack: () -> Unit,
    onFindInNuvio: () -> Unit = {},
    /** Find & stream: the show's movie or series page in Nuvio (one clear match). */
    onOpenNuvioTitle: (NuvioTitle) -> Unit = { onFindInNuvio() },
    /** Overlay mode off: Left goes back to the guide with the group list open. */
    onBackToGroups: () -> Unit = onBack,
    /** The Channel Row's TV Guide tile: always the guide, even when Back would go to Sports. */
    onOpenGuide: () -> Unit = onBack,
    /** Stop playback (a remote button): leave like Back, but nothing keeps playing in the guide's preview. */
    onStop: () -> Unit = onBack,
    /**
     * Shown inside the guide (the guide draws the video, the same view as its preview, so the
     * picture never has to move to another view). This screen then only draws the controls.
     */
    embedded: Boolean = false,
    /** The gear panel's "Settings" link (All Live TV settings). */
    onOpenSettings: () -> Unit = {},
    viewModel: LiveTvViewModel = hiltViewModel(),
    onOpenSportsMultiview: (Int) -> Unit = {},
    /** The play bar's Multiview button: the normal Multiview, starting with this channel. */
    onOpenMultiview: (String?) -> Unit = {},
    /** The Games list in the Channel Row: OK on the game you're watching opens its Sports game page. */
    onOpenSportsGame: (String) -> Unit = {}
) {
    // Full screen from the guide's search: the keyboard doesn't stay over the video.
    HideKeyboardOn(onOpen = true)
    val sports: com.nuvio.tv.livetv.sports.SportsWatchViewModel = hiltViewModel()
    val sportsSettings by sports.settings.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    val audioSync by com.nuvio.tv.livetv.player.ChannelAudioSync.values.collectAsStateWithLifecycle()
    val user by viewModel.userState.collectAsStateWithLifecycle()
    val pictureShapes by viewModel.pictureShapes.collectAsStateWithLifecycle()
    val pictureShape = viewModel.pictureShapeOf(playback.channelKey)
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val programs by viewModel.programs.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    if (!embedded) PauseLiveTvInBackground(viewModel.playback)
    // A replay or highlight from Sports that played to its end: back where it was opened.
    LaunchedEffect(Unit) { viewModel.playback.videoFinished.collect { onBack() } }
    // Seek thumbnails for recordings and sports addon replays (off unless turned on in Settings).
    com.nuvio.tv.livetv.thumbs.LiveTvSeekThumbsHook(viewModel)

    DisposableEffect(Unit) {
        viewModel.playback.attach()
        onDispose { viewModel.playback.detach() }
    }
    KeepScreenAwake(true)

    val rootFocus = remember { FocusRequester() }
    val listFocus = remember { FocusRequester() }
    var bannerVisible by remember { mutableStateOf(true) }
    var bannerToken by remember { mutableIntStateOf(0) }
    var channelOverlay by remember { mutableStateOf(ChannelOverlay.NONE) }
    val overlayOpen = channelOverlay != ChannelOverlay.NONE
    val listVisible = channelOverlay == ChannelOverlay.BROWSER || channelOverlay == ChannelOverlay.SIMPLE_GUIDE
    val simpleOverlay = channelOverlay == ChannelOverlay.RECENT_CHANNELS || channelOverlay == ChannelOverlay.SIMPLE_GUIDE
    var sportsGamesOpen by remember { mutableStateOf(false) }
    // The game panel over the video (live table, events, stats) and the tab it opens on.
    var gamePanelOpen by remember { mutableStateOf(false) }
    var selectedSportsSelection by remember {
        mutableStateOf(viewModel.playbackState.value.channelKey?.let { channelKey ->
            com.nuvio.tv.livetv.sports.SportsLaunch.watchingEventId?.let { eventId ->
                com.nuvio.tv.livetv.sports.SportsWatchLaunch.SingleSelection(channelKey, eventId)
            }
        })
    }
    var dialog by remember { mutableStateOf(PlayerDialog.NONE) }
    // The backup copy whose long-press menu is open, the copy the bar's list reopens on, and a
    // tick that rebuilds the backups list after that menu (a rename, a new number).
    var backupMenuFor by remember { mutableStateOf<LiveChannel?>(null) }
    // The Modern Backups list's Edit order pill: Channel Order, over the list.
    var backupOrderOpen by remember { mutableStateOf(false) }
    // The Modern bar's Backups button opens the same compact list as overlay mode (board 56).
    var backupsFromBar by remember { mutableStateOf(false) }
    var backupMenuLastKey by remember { mutableStateOf<String?>(null) }
    var backupsTick by remember { mutableIntStateOf(0) }
    // Where the backup button sits, so the backup list can open as a flyout right above it.
    var backupsAnchor by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // Which page the ⚙ panel opens on ("" = the main one; "audio", "subs", "sleep", "size", "info").
    var gearStart by remember { mutableStateOf("") }
    // Arabic and Hebrew mirror the screen: Left and Right swap with it (see [forLayout]).
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val context = androidx.compose.ui.platform.LocalContext.current
    var numberBuffer by remember { mutableStateOf("") }
    var longPressFired by remember { mutableStateOf(false) }
    var okHoldJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }

    // Follows the channel list as it loads (it was read once before, so a list that was still
    // loading left full screen stuck on "Nothing playing"). Falls back to the player's own
    // channel, so full screen always knows what it's showing.
    val displayList by viewModel.displayChannels.collectAsStateWithLifecycle()
    // A highlight or trailer (not a channel), and the qualities YouTube published it in (Modern bar's Quality).
    val isVideoPlaying = playback.channelKey?.startsWith("video:") == true
    val videoQualities = remember(playback.channelKey, playback.videoHeight) {
        if (isVideoPlaying) runCatching { viewModel.playback.videoQualityOptions() }.getOrDefault(emptyList()) else emptyList()
    }
    val current: LiveChannel? = remember(ui.channels, displayList, playback.channelKey) {
        // The current group's list first: its numbers match the guide's (1, 2, 3… per group).
        playback.channelKey?.let { k ->
            ui.channels.firstOrNull { it.key == k } ?: displayList.firstOrNull { it.key == k }
                ?: viewModel.channelByKey(k)
        }
            ?: viewModel.playback.playingChannel?.takeIf { it.key == playback.channelKey }
    }

    fun showBanner() { if (!sportsGamesOpen) bannerVisible = true; bannerToken++ }

    // The bottom panel's controls (Down while it's showing): which one is highlighted.
    var controlFocus by remember { mutableStateOf<PanelControl?>(null) }
    // When OK last put the highlight on Play / Pause: with that button switched off, a quick second OK does nothing.
    var okOpenedBarAt by remember { mutableStateOf(0L) }
    /** The highlighted tile in the full panel's Channel Row (0 TV Guide, 1… channels, then Clear), or null. */
    var recentFocus by remember { mutableStateOf<Int?>(null) }
    // The Channel Row's list buttons are highlighted (Up from its channels).
    var rowPills by remember { mutableStateOf(false) }
    // The Channel Row's list showing (null: the one it opens on).
    var rowListId by remember { mutableStateOf<String?>(null) }
    // TV Guide tile: opened when OK is let go, so the key's release doesn't land on the guide
    // (where it opened the channel full screen again, and the guide only flashed up).
    var guideOnOkUp by remember { mutableStateOf(false) }
    // Holding Right (live): back to the channel you were watching before.
    var rightDownAt by remember { mutableStateOf(0L) }
    var rightHoldDone by remember { mutableStateOf(false) }
    // Right twice in a row: the backup channels flyout (when the last Right press was a moment ago).
    var lastRightTapAt by remember { mutableStateOf(0L) }
    // The full panel (OK): timeline, buttons and options. Changing channels shows the compact one.
    var panelFull by remember { mutableStateOf(false) }
    // Opened with the bar hidden (a long press in full screen): the full bar comes up with the
    // panel, so changes in "Play bar layout" can be seen, and goes away again after.
    var gearShowedBar by remember { mutableStateOf(false) }
    fun openGear(start: String = "") {
        gearShowedBar = !(bannerVisible || panelFull || playback.userPaused)
        if (gearShowedBar) { showBanner(); panelFull = true }
        gearStart = start
        dialog = PlayerDialog.OPTIONS
    }
    // Modern bar seeking (mockup 4c): Left / Right move a marker this far from what's playing; OK jumps
    // there, Back stays put. (Catch-up keeps its own target, scrubTargetMs.)
    var modernSeekDelta by remember { mutableStateOf(0L) }
    // When the seek preview card stays up until (elapsed time): set on every seek, so the card
    // shows even when the first ◀ ▶ press is what brought the bar up.
    var seekPreviewUntilMs by remember { mutableStateOf(0L) }
    fun noteSeek() { seekPreviewUntilMs = android.os.SystemClock.elapsedRealtime() + 2_000L }
    fun seekShiftBy(deltaMs: Long) { noteSeek(); viewModel.playback.shiftSeekBy(deltaMs) }
    fun closeFull() {
        modernSeekDelta = 0L
        panelFull = false; controlFocus = null; recentFocus = null; rowPills = false
        // "Opens on the first list": start from the top again next time.
        if (settings.panelRowOpens == "first") rowListId = null
    }
    LaunchedEffect(dialog) {
        if (dialog == PlayerDialog.NONE && gearShowedBar) { gearShowedBar = false; closeFull(); bannerVisible = false }
    }

    // Watching a game (one we're sure this channel shows, live): a Games list joins the Channel
    // Row's lists, last, with that league's games on now. It's only there while the game is.
    val liveGameHere = com.nuvio.tv.livetv.sports.rememberLiveGameOn(current?.key)
        ?.takeIf { playback.catchupTitle == null && sportsSettings.showInSidebar }
    val gamesTabTitle = liveGameHere?.let { g -> com.nuvio.tv.livetv.sports.SportsCatalog.league(g.leagueId)?.name ?: stringResource(R.string.iptv_player_games) }

    // ---- the Channel Row under the full bar: its lists (switched on and still there), the one
    // showing, and that list's channels (only worked out while the full bar is up).
    val recentlyWatchedTabLabel = stringResource(R.string.iptv_quick_channels_recent)
    val favoritesTabLabel = stringResource(R.string.iptv_quick_channels_favorites)
    val rowTabs: List<PanelRowTab> = remember(settings.panelRowLists, settings.panelRow, ui.groups, gamesTabTitle, recentlyWatchedTabLabel, favoritesTabLabel) {
        PanelRowLists.parse(settings).filter { it.on }.mapNotNull { l ->
            when (l.id) {
                PanelRowLists.RECENT -> PanelRowTab(l.id, recentlyWatchedTabLabel, PanelRowTab.Kind.RECENT)
                PanelRowLists.FAVORITES -> PanelRowTab(l.id, favoritesTabLabel, PanelRowTab.Kind.FAVORITES)
                else -> ui.groups.firstOrNull { it.id == l.id && !it.special && !it.locked }
                    ?.let { PanelRowTab(it.id, it.title, PanelRowTab.Kind.GROUP) }
            }
        } + listOfNotNull(gamesTabTitle?.let { PanelRowTab(GAMES_ROW, it, PanelRowTab.Kind.GAMES) })
    }
    // A recording from Recordings plays here as its own show: no channel switching, no Quick Channels.
    val catchupSession by viewModel.catchup.collectAsStateWithLifecycle()
    val playingRecording = catchupSession?.recordingId != null
    fun recentChannelsAvailable() = current != null && !playingRecording && playback.catchupTitle == null &&
        !viewModel.playback.shiftIsBehind()
    val rowOn = !playingRecording && settings.panelRow != "OFF" && BarPart.RECENT !in BarPart.parse(settings.barHidden) && rowTabs.isNotEmpty()
    val rowId: String? = rowListId?.takeIf { id -> rowTabs.any { it.id == id } }
        ?: settings.panelRowLast.takeIf { last -> settings.panelRowOpens != "first" && rowTabs.any { it.id == last } }
        ?: rowTabs.firstOrNull()?.id
    val rowShowing = rowOn && (panelFull || playback.userPaused)
    val rowChannels: List<LiveChannel> = remember(rowShowing, rowId, playback.channelKey, user, displayList) {
        if (rowShowing && rowId != null && rowId != GAMES_ROW) viewModel.rowListChannels(rowId, playback.channelKey) else emptyList()
    }
    // The Games list: the game you're watching first, then the league's other games on now (the
    // sport's, when the league has no other). Kept up to date only while the full bar is up.
    val rowIsGames = rowId == GAMES_ROW
    var gamesNow: List<com.nuvio.tv.livetv.sports.SportsWatchGame> = emptyList()
    if (rowShowing && liveGameHere != null) {
        DisposableEffect(sports) {
            val lease = sports.acquireViewing()
            onDispose { lease.close() }
        }
        gamesNow = sports.games.collectAsStateWithLifecycle().value
    }
    val rowGames: List<PanelGame> = remember(gamesNow, liveGameHere) {
        val here = liveGameHere ?: return@remember emptyList()
        val sport = com.nuvio.tv.livetv.sports.SportsCatalog.league(here.leagueId)?.sport
        val league = gamesNow.filter { it.event.leagueId == here.leagueId && it.event.id != here.id }
        val others = league.ifEmpty {
            gamesNow.filter { it.event.id != here.id && sport != null && com.nuvio.tv.livetv.sports.SportsCatalog.league(it.event.leagueId)?.sport == sport }
        }.map { it.event }
            .sortedWith(compareBy<com.nuvio.tv.livetv.sports.SportsEvent> { if (it.state == com.nuvio.tv.livetv.sports.GameState.LIVE) 0 else 1 }.thenBy { it.startMs })
        val fresh = gamesNow.firstOrNull { it.event.id == here.id }?.event ?: here
        (listOf(PanelGame(fresh, watching = true)) + others.take(20).map { PanelGame(it, watching = false) })
    }
    // Another game picked in the Games list: its channels to choose from.
    var gamePick by remember { mutableStateOf<com.nuvio.tv.livetv.sports.SportsWatchGame?>(null) }
    // A game highlighted in the Games list: its add-on streams are looked for (after a moment, so
    // moving along the row asks for nothing), so they're there when it's picked.
    LaunchedEffect(rowIsGames, rowShowing, recentFocus) {
        if (!rowIsGames || !rowShowing) return@LaunchedEffect
        val g = recentFocus?.let { rowGames.getOrNull(it - 1) } ?: return@LaunchedEffect
        if (g.watching) return@LaunchedEffect
        delay(600L)
        sports.lookForStreams(g.event.id)
    }
    // Remember the list used last, so the row opens there next time (once you've settled on one).
    LaunchedEffect(rowListId) {
        val id = rowListId ?: return@LaunchedEffect
        delay(1_500)
        if (id != settings.panelRowLast) viewModel.updateSettings { it.copy(panelRowLast = id) }
    }
    /** Where the highlight lands in the row: on the channel playing if it's listed, else the first channel (else TV Guide). */
    fun rowStart(): Int {
        if (rowIsGames) return if (rowGames.isNotEmpty()) 1 else 0
        val i = rowChannels.indexOfFirst { it.key == playback.channelKey }
        return when { i >= 0 -> i + 1; rowChannels.isNotEmpty() -> 1; else -> 0 }
    }

    // Channel surfing (Settings → Live TV → Watching): the channel being looked at on the info
    // bar while the one playing carries on, or null when not browsing.
    var browseKey by remember { mutableStateOf<String?>(null) }
    // Tie background listings to this player, not the lifetime of the app. Any new
    // channel, buffering, browsing, leaving the app or Back cancels even an in-flight read.
    val guideVersion by viewModel.guideGeneration.collectAsStateWithLifecycle()
    if (com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier && !playingRecording) {
        LaunchedEffect(playback.channelKey, browseKey, guideVersion, now, settings.epgOffsetMinutes) {
            viewModel.loadChannelWindow(listOfNotNull(playback.channelKey, browseKey))
        }
        if (rowShowing && rowChannels.isNotEmpty()) {
            ChannelGuideWindow(viewModel, rowChannels, (recentFocus ?: 1) - 1, now, settings.epgOffsetMinutes)
        }
    }
    val idleChannel = playback.channelKey?.takeIf {
        playback.isPlaying && !playback.isBuffering && !playback.userPaused && playback.error == null &&
            playback.catchupTitle == null && !playingRecording && !panelFull && !overlayOpen &&
            !sportsGamesOpen && !gamePanelOpen && dialog == PlayerDialog.NONE && browseKey == null
    }
    val playerLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    if (idleChannel != null && android.os.Build.VERSION.SDK_INT != android.os.Build.VERSION_CODES.O) {
        LaunchedEffect(playerLifecycle, idleChannel, guideVersion, ui.selectedGroupId,
            ui.channels.size, ui.allVisibleChannels.size, settings.epgFutureDays, settings.epgOffsetMinutes) {
            playerLifecycle.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                viewModel.warmGuideWhileWatching(idleChannel)
            }
        }
    }
    var lastBrowseStepAt by remember { mutableStateOf(0L) }
    // OK picked a channel: its release mustn't also open the full panel.
    var swallowOkUp by remember { mutableStateOf(false) }
    LaunchedEffect(bannerVisible) { if (!bannerVisible) browseKey = null }
    LaunchedEffect(playback.channelKey) { browseKey = null }
    /** One step while browsing; held, at a steady pace (4 a second, then 8 after 2 seconds). */
    fun browseStep(direction: Int, e: androidx.compose.ui.input.key.KeyEvent) {
        val n = e.nativeKeyEvent
        if (n.repeatCount > 0) {
            val held = n.eventTime - n.downTime
            val gap = if (held < 2_000) 250L else 125L
            if (n.eventTime - lastBrowseStepAt < gap) return
        }
        lastBrowseStepAt = n.eventTime
        viewModel.zap(browseKey ?: playback.channelKey, direction)?.let { browseKey = it.key }
        showBanner()
    }
    val shiftStartedAt by viewModel.playback.shiftStartedAt.collectAsStateWithLifecycle()
    // A sports addon game that can be paused and skipped through by itself (a replay, or live with a rewind window).
    val ownTimeline by viewModel.playback.ownTimeline.collectAsStateWithLifecycle()
    var captionsOn by remember { mutableStateOf(false) }
    LaunchedEffect(playback.channelKey, bannerVisible) { captionsOn = viewModel.playback.captionsOn() }

    // Picture quality (for the guide's badges) and frame rate (for Match frame rate).
    var videoFps by remember { mutableStateOf(-1f) }
    // For the info bar: this channel's frame rate (not the last channel's while it starts).
    var shownFps by remember { mutableStateOf(-1f) }
    LaunchedEffect(playback.channelKey, playback.catchupTitle, settings.matchFrameRate) {
        val frameRateStabilizer = LiveFrameRateStabilizer()
        val startedAt = android.os.SystemClock.elapsedRealtime()
        var hasMeasuredFrames = false
        shownFps = -1f
        // A new channel is matched afresh (the last channel's rate never stands in for it).
        videoFps = -1f
        while (true) {
            val p = viewModel.playback.player
            val f = p?.videoFormat
            val active = p != null && playback.channelKey != null
            val measured = if (active) viewModel.playback.measuredFps else -1f
            if (measured > 0f) hasMeasuredFrames = true
            if (f != null) {
                if (playback.catchupTitle == null) playback.channelKey?.let { viewModel.recordQuality(it, f.height) }
            }
            // Timestamp callbacks can be usable before videoFormat/its frameRate is available.
            val fps = liveFrameRateForSession(active, measured, f?.frameRate ?: -1f)
            if (fps > 0f) shownFps = fps
            // Keep waiting for measurements after the diagnostic below; a late measured rate
            // must still trigger mode selection on metadata-less live streams.
            val now = android.os.SystemClock.elapsedRealtime()
            val matchingFps = liveFrameRateForSession(active, measured,
                if (!hasMeasuredFrames && now - startedAt >= 6_000L) f?.frameRate ?: -1f else -1f)
            videoFps = frameRateStabilizer.update(matchingFps, now)
            delay(3_000)
        }
    }
    MatchFrameRate(
        enabled = settings.matchFrameRate && playback.channelKey != null, fps = videoFps, restore = settings.frameRateMode == "START_STOP",
        channelKey = playback.channelKey,
        diagnostics = { viewModel.playback.frameRateDiagnostics() },
        // The switch is made with the picture paused, as Nuvio's own player and TiviMate do: some
        // TVs ignored a switch asked for while a channel was playing.
        pause = { viewModel.playback.player?.let { pl -> pl.playWhenReady.also { pl.playWhenReady = false } } ?: false },
        resume = { wasPlaying -> if (wasPlaying) viewModel.playback.player?.playWhenReady = true }
    )

    // Sleep timer: the controller stops playback (on any screen); full screen then closes.
    val sleepAt by viewModel.sleepAtMs.collectAsStateWithLifecycle()
    val sleepFired by viewModel.playback.sleepFired.collectAsStateWithLifecycle()
    val sleepFiredAtStart = remember { viewModel.playback.sleepFired.value }
    LaunchedEffect(sleepFired) {
        if (sleepFired != sleepFiredAtStart) onBack()
    }

    // Catch-up seeking: Left/Right move a target time; the seek happens once you stop pressing.
    var scrubTargetMs by remember { mutableStateOf<Long?>(null) }
    var scrubToken by remember { mutableIntStateOf(0) }
    val recordingId = catchupSession?.recordingId
    val finishedRecording = if ((settings.showCommercialSkip || settings.autoSkipCommercials) && recordingId != null) {
        recordings.firstOrNull { it.id == recordingId && it.status == RecordingStatus.DONE }
    } else null
    var positionMs by remember(catchupSession) { mutableStateOf(0L) }
    var commercialBreaks by remember(recordingId, finishedRecording?.dir) { mutableStateOf(emptyList<CommercialBreak>()) }
    LaunchedEffect(recordingId, finishedRecording?.dir, finishedRecording?.detectedCommercials) {
        val recording = finishedRecording ?: return@LaunchedEffect
        commercialBreaks = withContext(Dispatchers.IO) {
            recordingCommercialBreaks(context, recording, viewModel.recorder.playlistFile(recording))
        }
    }
    val activeBreak = RecordingCommercials.active(commercialBreaks, positionMs)
    val commercial = activeBreak.takeIf { settings.showCommercialSkip }
    val autoSkipper = remember(recordingId) { RecordingAutoSkip() }
    LaunchedEffect(activeBreak, settings.autoSkipCommercials, playback.isPlaying, scrubTargetMs) {
        if (activeBreak == null || !settings.autoSkipCommercials || !playback.isPlaying || scrubTargetMs != null ||
            recordingId == null || !viewModel.playback.awaitRecordingPosition(recordingId)) return@LaunchedEffect
        val current = viewModel.catchupPositionMs() ?: return@LaunchedEffect
        val actual = RecordingCommercials.active(commercialBreaks, current)
        if (actual != null && actual == activeBreak && autoSkipper.claim(actual)) viewModel.seekCatchupTo(actual.endMs)
    }
    fun skipCommercial() {
        if (recordingId == null || viewModel.playback.savedRecordingId != recordingId) return
        val position = viewModel.catchupPositionMs() ?: return
        val shown = commercial ?: return
        if (RecordingCommercials.active(commercialBreaks, position) != shown) return
        scrubTargetMs = null
        scrubToken++
        autoSkipper.claim(shown)
        viewModel.seekCatchupTo(shown.endMs)
    }
    // How far you can seek without waiting (saved on the box, or loaded ahead): the bar's lighter part.
    var readyUntilMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(playback.catchupTitle, catchupSession) {
        while (playback.catchupTitle != null && catchupSession != null) {
            viewModel.followCatchup()
            viewModel.catchupPositionMs()?.let { positionMs = it }
            readyUntilMs = viewModel.catchupReadyUntilMs()
            delay(500)
        }
    }
    // A recording that played to its end: the next episode in its folder after a countdown
    // (OK plays it now, Back goes back), or straight back when there's none.
    val recordingEnd by viewModel.recordingEnded.collectAsStateWithLifecycle()
    val upNext = recordingEnd?.next
    var upNextSec by remember { mutableIntStateOf(UP_NEXT_SECONDS) }
    LaunchedEffect(recordingEnd) {
        val end = recordingEnd ?: return@LaunchedEffect
        if (end.next == null) { onBack(); return@LaunchedEffect }
        dialog = PlayerDialog.NONE
        closeFull(); bannerVisible = false
        runCatching { rootFocus.requestFocus() }
        upNextSec = UP_NEXT_SECONDS
        while (upNextSec > 0) { delay(1_000); upNextSec-- }
        if (!viewModel.playNextRecording()) onBack()
    }
    // The Skip commercials pop-up (like YouTube's Skip ad): bottom right for the whole break, already
    // highlighted so OK skips. Not while auto-skip is about to jump the break by itself, and tucked
    // away while the play bar is up (Back closes the bar and it's highlighted again). Shown in the
    // guide's full screen too: that's where recordings play.
    val skipPopup = commercial?.takeIf {
        upNext == null && !(settings.autoSkipCommercials && !autoSkipper.claimed(it))
    }
    // When it pops up it takes the highlight: an open bar closes, unless you're seeking on it.
    LaunchedEffect(skipPopup) {
        if (skipPopup == null || controlFocus == PanelControl.TIMELINE || scrubTargetMs != null) return@LaunchedEffect
        if (controlFocus != null || panelFull) { closeFull(); bannerVisible = false }
    }
    /** How far the Modern bar's seek marker may move from what's playing: back to the buffer's start, up to live. */
    fun modernSeekBounds(): LongRange? {
        if (ownTimeline) {
            val o = viewModel.playback.ownTimelineNow() ?: return null
            return -o.positionMs..(o.durationMs - o.positionMs - if (o.live) 0L else 3_000L).coerceAtLeast(0L)
        }
        val pos = viewModel.playback.shiftPositionWallMs() ?: return null
        val earliest = viewModel.playback.shiftEarliestWallMs() ?: return null
        return (earliest - pos).coerceAtMost(0L)..(System.currentTimeMillis() - pos).coerceAtLeast(0L)
    }
    LaunchedEffect(scrubToken) {
        // Modern bar on the seek line: the jump waits for OK (Back keeps what's playing).
        if (ModernLook.on && controlFocus == PanelControl.TIMELINE) return@LaunchedEffect
        val target = scrubTargetMs ?: return@LaunchedEffect
        delay(700)
        viewModel.seekCatchupTo(target)
        positionMs = target
        scrubTargetMs = null
    }
    // Each press 10 seconds (as in the Nuvio player and Rewind Anytime); held, faster.
    // The on-screen ⟲30 / ⟳30 buttons pass their own 30 seconds.
    fun scrub(forward: Boolean, repeat: Int, stepMs: Long? = null) {
        val s = catchupSession ?: return
        val step = stepMs ?: when {
            repeat > 20 -> 120_000L
            repeat > 8 -> 60_000L
            repeat > 2 -> 30_000L
            else -> 10_000L
        }
        val length = s.program.stopMs - s.program.startMs
        val from = scrubTargetMs ?: positionMs
        scrubTargetMs = (from + if (forward) step else -step).coerceIn(0L, length)
        scrubToken++
        noteSeek()
        showBanner()
    }

    LaunchedEffect(bannerToken, settings.infoBannerSeconds) {
        delay(settings.infoBannerSeconds.coerceAtLeast(2) * 1000L)
        bannerVisible = false
    }
    LaunchedEffect(playback.channelKey) {
        // Clear the game on an outside channel change, not when its match list changes.
        // Read the controller's latest key: a Sports tune can precede this UI snapshot.
        val channelKey = viewModel.playbackState.value.channelKey
        if (channelKey != null && selectedSportsSelection?.channelKey != channelKey) {
            selectedSportsSelection = null
        }
        showBanner()
    }
    LaunchedEffect(toast) { toast?.let { t -> delay(if (t.length > 40) 4_000 else 2_000); toast = null } }
    LaunchedEffect(Unit) {
        delay(100)
        if (!sportsGamesOpen && !gamePanelOpen && channelOverlay == ChannelOverlay.NONE) runCatching { rootFocus.requestFocus() }
    }
    LaunchedEffect(numberBuffer) {
        if (numberBuffer.isEmpty()) return@LaunchedEffect
        delay(1_300)
        val n = numberBuffer.toIntOrNull()
        numberBuffer = ""
        n?.let { viewModel.channelByNumber(it) }?.let { viewModel.preview(it) } ?: run { if (n != null) toast = context.getString(R.string.iptv_player_no_channel, n) }
    }
    LaunchedEffect(channelOverlay, sportsGamesOpen, gamePanelOpen) {
        if (channelOverlay == ChannelOverlay.NONE && !sportsGamesOpen && !gamePanelOpen) {
            // Overlay mode took the focus with it when it closed: take it back, trying a few
            // times (once isn't always enough), or the remote does nothing until you press OK.
            for (wait in longArrayOf(60, 150, 300, 600, 1000)) {
                delay(wait)
                if (dialog != PlayerDialog.NONE || sportsGamesOpen || channelOverlay != ChannelOverlay.NONE) break
                runCatching { rootFocus.requestFocus() }
            }
        }
    }

    // The "Leave paused TV?" question took the remote: the player needs it back once it's answered.
    val leavePaused by viewModel.leavePaused.collectAsStateWithLifecycle()
    var leaveAsked by remember { mutableStateOf(false) }
    LaunchedEffect(leavePaused != null) {
        if (leavePaused != null) { leaveAsked = true; swallowOkUp = false; return@LaunchedEffect }
        if (!leaveAsked) return@LaunchedEffect
        leaveAsked = false
        for (wait in longArrayOf(60, 150, 300)) {
            delay(wait)
            if (dialog != PlayerDialog.NONE || sportsGamesOpen || channelOverlay != ChannelOverlay.NONE) break
            runCatching { rootFocus.requestFocus() }
        }
    }

    fun zap(direction: Int) {
        viewModel.zap(playback.channelKey, direction)?.let { viewModel.preview(it) }
    }

    fun openRecentChannels() {
        closeFull()
        bannerVisible = false
        browseKey = null
        numberBuffer = ""
        channelOverlay = ChannelOverlay.RECENT_CHANNELS
    }

    // What's on now, and the poster Nuvio's catalogs would show for it (looked up ahead of time,
    // so it's ready when the info bar opens).
    val nowProgram = rememberShowDetails(current?.key, current?.let { ch -> programs[ch.key]?.firstOrNull { now >= it.startMs && now < it.stopMs } })
    val watchingTitle = playback.catchupTitle ?: nowProgram?.title
    // The Calendar's bell for what's on (play bar and the full-screen menu).
    val liveBell = com.nuvio.tv.livetv.calendar.rememberLiveBell(nowProgram.takeIf { playback.catchupTitle == null }, current)
    val playInBar = BarPart.PLAY !in BarPart.parse(settings.barHidden)
    val bellInBar = liveBell != null && BarPart.BELL !in BarPart.parse(settings.barHidden)
    // Sports: the live game on this channel, if it can be pinned to the corner.
    val pinGame = com.nuvio.tv.livetv.sports.rememberPinnableGame(current?.key).takeIf { playback.catchupTitle == null }
    val sportsEligible = current != null && playback.catchupTitle == null && !playingRecording && sportsSettings.showInSidebar
    fun openSportsGames() {
        okHoldJob?.cancel()
        longPressFired = false
        closeFull()
        bannerVisible = false
        browseKey = null
        channelOverlay = ChannelOverlay.NONE
        dialog = PlayerDialog.NONE
        sportsGamesOpen = true
    }
    // The play bar's Multiview button works for any live channel (not only ones with a game).
    val multiviewEligible = current != null && playback.catchupTitle == null && !playingRecording
    fun openMultiview() {
        okHoldJob?.cancel()
        longPressFired = false
        closeFull()
        bannerVisible = false
        browseKey = null
        channelOverlay = ChannelOverlay.NONE
        dialog = PlayerDialog.NONE
        onOpenMultiview(current?.key)
    }
    fun playSportsGame(eventId: String, channelKey: String? = null): Boolean {
        val match = sports.resolve(eventId, channelKey) ?: return false
        if (viewModel.askToLeavePaused(match.channel.key) { playSportsGame(eventId, channelKey) }) return true
        com.nuvio.tv.livetv.sports.SportsLaunch.openedFromSports(eventId)
        com.nuvio.tv.livetv.sports.SportsLaunch.pickGame(eventId, match.channel.key)
        viewModel.preview(match.channel)
        selectedSportsSelection = com.nuvio.tv.livetv.sports.SportsWatchLaunch.SingleSelection(
            match.channel.key, eventId)
        return true
    }
    val reopenSports by com.nuvio.tv.livetv.sports.SportsWatchLaunch.openSingleStrip.collectAsStateWithLifecycle()
    LaunchedEffect(reopenSports, sportsEligible, playback.channelKey) {
        if (reopenSports && sportsEligible) {
            val handoff = com.nuvio.tv.livetv.sports.SportsWatchLaunch.peekSingleSelection()
            if (handoff != null && handoff.channelKey != playback.channelKey) return@LaunchedEffect
            com.nuvio.tv.livetv.sports.SportsWatchLaunch.takeSingleSelection()?.let {
                selectedSportsSelection = it
            }
            openSportsGames()
            com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleStripOpened()
        }
    }
    LaunchedEffect(sportsEligible) { if (!sportsEligible) sportsGamesOpen = false }
    // The play bar's Game button: the game panel over the video, while a live game is on (not
    // with Hide Scores, which would give the game away).
    val gameButton = liveGameHere != null && !sportsSettings.hideScores
    LaunchedEffect(gameButton) { if (!gameButton) gamePanelOpen = false }
    fun openGamePanel() {
        closeFull()
        bannerVisible = false
        browseKey = null
        channelOverlay = ChannelOverlay.NONE
        dialog = PlayerDialog.NONE
        gamePanelOpen = true
    }

    // Keep a Sports pick quiet while its channel card is loading, including after a backup switch.
    val liveKey = playback.channelKey?.takeIf {
        playback.catchupTitle == null && !playingRecording && !isVideoPlaying && sportsSettings.showInSidebar
    }
    // The live card can disappear just before the final score arrives. Keep its identity
    // for this tune only, until a new game is identified or the viewer changes channel.
    var lastGameId by remember(liveKey, selectedSportsSelection) { mutableStateOf<String?>(null) }
    val watchedEventId = com.nuvio.tv.livetv.sports.SportsPlaybackPolicy.watchedEventId(
        liveKey, liveGameHere?.id, selectedSportsSelection, lastGameId
    )
    if (watchedEventId != lastGameId) SideEffect { lastGameId = watchedEventId }
    DisposableEffect(liveKey, watchedEventId, sportsSettings.goalPopups) {
        val watch = liveKey?.let {
            com.nuvio.tv.livetv.sports.SportsLive.watchGame(watchedEventId, sportsSettings.goalPopups)
        }
        onDispose { watch?.close() }
    }

    val pinList = com.nuvio.tv.livetv.sports.SportsLive.pins.collectAsState().value
    // "Keep list open when changing channel": a backups list stays on the channel it was opened
    // for while you switch between its copies, so the list doesn't reshuffle under the cursor.
    var backupListBase by remember { mutableStateOf<LiveChannel?>(null) }
    LaunchedEffect(dialog) {
        if (dialog != PlayerDialog.BACKUPS && dialog != PlayerDialog.BACKUP_FLYOUT) backupListBase = null
        if (dialog != PlayerDialog.BACKUP_FLYOUT) backupsFromBar = false
    }
    val backupBase = backupListBase ?: current
    // Other copies of this channel for the bar's backup button (live only; hidden channels included).
    val backups = remember(backupBase?.key, panelFull, playback.catchupTitle, backupsTick) {
        backupBase?.takeIf { playback.catchupTitle == null }?.let { viewModel.backupsFor(it) }.orEmpty()
    }
    // A live game on this channel: the other channels showing it, under this channel's own
    // copies in both backup lists (worked out again each time a list opens).
    val sportsRepo = remember {
        runCatching {
            dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext, com.nuvio.tv.livetv.sports.SportsEntryPoint::class.java).sportsRepository()
        }.getOrNull()
    }
    // A game's add-on streams play only when that add-on is still on (and the channel rules allow it).
    fun offerAsBackup(ch: LiveChannel): Boolean =
        if (ch.sourceId == com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID) sports.mayPlay(ch) else viewModel.canOfferAsBackup(ch)
    // Add-on streams arrive a moment after the game is found: the lists follow them.
    val sportsMatches = sportsRepo?.matches?.collectAsStateWithLifecycle()?.value
    val gameBackups = remember(backupBase?.key, backupListBase != null, panelFull, playback.catchupTitle, backupsTick, dialog, backups, sportsMatches) {
        val ch = backupBase?.takeIf { playback.catchupTitle == null }
        if (ch == null || sportsRepo == null) null
        else runCatching { sportsRepo.gameChannelsFor(ch.key, exclude = backups.mapTo(HashSet()) { it.key }) }.getOrNull()
            ?.let { g ->
                // Switched away with the list kept open: the channel it was opened on stays at the
                // top of the game's channels (when it isn't already a copy above), to switch back to.
                val back = if (backupListBase != null && backups.none { it.key == ch.key }) listOf(ch) else emptyList()
                g.copy(channels = back + g.channels.filter(::offerAsBackup))
            }?.takeIf { it.channels.isNotEmpty() }
    }
    // Both backup menus used to tune the player without moving the game's selection.
    // Anchor to the currently tuned station, even when the list stays on its original base.
    fun playBackup(ch: LiveChannel) {
        if (viewModel.askToLeavePaused(ch.key) { playBackup(ch) }) return
        val launch = com.nuvio.tv.livetv.sports.SportsLaunch
        val currentKey = viewModel.playbackState.value.channelKey
        val eventId = launch.pickedGame(currentKey)
            ?: selectedSportsSelection?.takeIf { it.channelKey == currentKey }?.eventId
            ?: gameBackups?.takeIf { group -> group.channels.any { it.key == ch.key } }?.event?.id
        if (eventId != null && playback.catchupTitle == null) {
            launch.pickGame(eventId, ch.key)
            selectedSportsSelection = com.nuvio.tv.livetv.sports.SportsWatchLaunch.SingleSelection(ch.key, eventId)
            sportsRepo?.rememberBackup(eventId, ch.key)
        }
        viewModel.previewBackup(ch)
    }
    /** OK on another channel in a backups list: switch and keep the list open (the setting is on). */
    fun keepBackupsOpen(ch: LiveChannel): Boolean {
        if (!settings.overlayKeepOpen || ch.key == playback.channelKey) return false
        if (backupListBase == null) backupListBase = current
        playBackup(ch)
        return true
    }
    // Watching a live game: its streams from your sports add-ons are looked for (again every few
    // minutes while it's on), for the backup lists, the Games list and Multiview.
    LaunchedEffect(current?.key, playback.catchupTitle, sportsRepo) {
        val key = current?.key ?: return@LaunchedEffect
        if (playback.catchupTitle != null || sportsRepo == null) return@LaunchedEffect
        while (true) {
            runCatching { sportsRepo.lookForStreamsOn(key) }
            delay(60_000L)
        }
    }
    val anyBackups = backups.isNotEmpty() || gameBackups != null
    // Playlist names in the app's order: the Backups lists' headings and their order.
    val playlistNamesForBackups by viewModel.playlistNames.collectAsStateWithLifecycle()
    val poster by androidx.compose.runtime.produceState<String?>(initialValue = null, watchingTitle, current?.key, catchupSession?.recordingId, viewModel.matchFixes.collectAsState().value) {
        value = null
        // A recording: the poster Recordings showed (or found the same way), never a 24/7 or
        // no-guide channel's.
        catchupSession?.takeIf { it.recordingId != null }?.let { s ->
            value = runCatching { viewModel.recordingPosterFor(s) }.getOrNull()
            return@produceState
        }
        // In archive playback the guide entry isn't the live one, so no movie/series hint.
        val hintProgram = if (playback.catchupTitle == null) nowProgram else null
        value = watchingTitle?.let { viewModel.posterFor(it, hintProgram, current) }
            // A 24/7 channel with no guide: the show's poster, by the channel's name.
            ?: current?.takeIf { playback.catchupTitle == null }?.let { viewModel.channelPoster(it, hintProgram) }
            ?: hintProgram?.takeIf { !LiveTvRepository.isPlaceholderTitle(it.title) && !com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(current, it) }?.icon
    }
    // A game (live or in catch-up): its card stands in the poster's place. A recording already brings its own.
    val replayed = catchupSession?.takeIf { it.recordingId == null }?.program
    val posterGame = if (!settings.showPosters || catchupSession?.recordingId != null || (replayed == null && playback.catchupTitle != null)) null
    else com.nuvio.tv.livetv.home.rememberGameOn(current?.key, replayed ?: nowProgram) { p ->
        current?.let { viewModel.details(it.key, p) } ?: p
    }

    RemoteActionHost(
        screen = if (playingRecording) RemoteScreen.MOVIE else RemoteScreen.LIVE_TV,
        enabled = current != null && playback.error == null && upNext == null &&
            !sportsGamesOpen && !gamePanelOpen && !overlayOpen && dialog == PlayerDialog.NONE &&
            !panelFull && controlFocus == null,
        canHandleAction = {
            RemoteHostDefaults.canHandleLiveAction(it, browsing = browseKey != null, recentChannelsAvailable = recentChannelsAvailable())
        },
        canRemapButton = { RemoteHostDefaults.canRemapLiveButton(it, browsing = browseKey != null) },
        onNativeCancel = {
            okHoldJob?.cancel()
            okHoldJob = null
            longPressFired = false
            rightDownAt = 0L
            rightHoldDone = false
        },
        defaults = {
            if (playingRecording) RemoteHostDefaults.recording()
            else {
                val shifting = shiftStartedAt != null || ownTimeline
                val behind = shifting && viewModel.playback.shiftCanSeek() && viewModel.playback.shiftIsBehind()
                RemoteHostDefaults.live(settings, replaying = playback.catchupTitle != null,
                    leftSeeks = shifting && viewModel.playback.shiftCanSeek() && (bannerVisible || behind),
                    rightSeeks = behind, recentChannelsAvailable = recentChannelsAvailable())
            }
        }
    ) { action ->
        fun unavailable() {
            toast = context.getString(com.nuvio.tv.R.string.remote_action_unavailable)
        }
        fun changeChannel(next: Boolean, browse: Boolean) {
            if (playingRecording) { unavailable(); return }
            // Semantic next/previous is independent of the physical Up/Down reversal preference.
            val direction = (if (next) 1 else -1) * if (viewModel.settings.value.reverseZap) -1 else 1
            val channel = viewModel.zap(if (browse) browseKey ?: playback.channelKey else playback.channelKey, direction)
            if (channel == null) unavailable()
            else {
                if (browse) browseKey = channel.key else viewModel.preview(channel)
                showBanner()
            }
        }
        when (action) {
            RemoteAction.OPEN_GUIDE -> { closeFull(); bannerVisible = false; onOpenGuide(); true }
            RemoteAction.CHANNEL_BROWSER -> { closeFull(); channelOverlay = ChannelOverlay.BROWSER; true }
            RemoteAction.OPEN_RECENT_CHANNELS -> {
                if (recentChannelsAvailable()) openRecentChannels() else unavailable()
                true
            }
            RemoteAction.SHOW_INFO -> { showBanner(); true }
            RemoteAction.SHOW_CONTROLS -> { panelFull = true; controlFocus = PanelControl.PLAY; showBanner(); true }
            RemoteAction.NEXT_CHANNEL -> { changeChannel(next = true, browse = false); true }
            RemoteAction.PREVIOUS_CHANNEL -> { changeChannel(next = false, browse = false); true }
            RemoteAction.BROWSE_NEXT_CHANNEL -> { changeChannel(next = true, browse = true); true }
            RemoteAction.BROWSE_PREVIOUS_CHANNEL -> { changeChannel(next = false, browse = true); true }
            RemoteAction.LAST_CHANNEL -> {
                val previous = viewModel.previousChannel()?.takeIf { it.key != playback.channelKey }
                if (previous == null) toast = context.getString(com.nuvio.tv.R.string.remote_no_previous_channel)
                else { viewModel.preview(previous); showBanner() }
                true
            }
            RemoteAction.PLAY_PAUSE -> { viewModel.playback.togglePause(); true }
            RemoteAction.PLAY -> { viewModel.playback.setPaused(false); true }
            RemoteAction.PAUSE -> { viewModel.playback.setPaused(true); true }
            RemoteAction.NEXT_CHAPTER, RemoteAction.PREVIOUS_CHAPTER -> { unavailable(); true }
            RemoteAction.OPTIONS -> { openGear(); true }
            RemoteAction.AUDIO -> { openGear("audio"); true }
            RemoteAction.SUBTITLES -> { openGear("subs"); true }
            RemoteAction.MULTIVIEW -> { if (multiviewEligible) openMultiview() else unavailable(); true }
            RemoteAction.GAME_PANEL -> { if (gameButton) openGamePanel() else unavailable(); true }
            RemoteAction.SEEK_BACK, RemoteAction.SEEK_FORWARD -> {
                val forward = action == RemoteAction.SEEK_FORWARD
                when {
                    catchupSession != null -> scrub(forward = forward, repeat = 0)
                    viewModel.playback.shiftCanSeek() -> {
                        seekShiftBy(if (forward) 10_000L else -10_000L)
                        showBanner()
                    }
                    else -> unavailable()
                }
                true
            }
            RemoteAction.RETURN -> { closeFull(); bannerVisible = false; onBack(); true }
            RemoteAction.STOP_PLAYBACK -> { closeFull(); bannerVisible = false; onStop(); true }
            RemoteAction.TOGGLE_FAVORITE -> {
                // An add-on stream has no channel options (record, favorites, rename…).
                val ch = current?.takeIf { !playingRecording && it.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID }
                if (ch == null) unavailable()
                else {
                    val was = ch.key in viewModel.userState.value.favorites
                    viewModel.toggleFavorite(ch)
                    toast = context.getString(
                        if (was) com.nuvio.tv.R.string.remote_favorite_removed else com.nuvio.tv.R.string.remote_favorite_added, ch.name)
                }
                true
            }
            RemoteAction.NONE -> true
            else -> false
        }
    }

    BackHandler(enabled = listVisible) { channelOverlay = ChannelOverlay.NONE }

    CompositionLocalProvider {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (embedded) Color.Transparent else Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { e ->
                // Own the entire press, even while focus is moving between the player
                // and the Game panel. Repeats must never reach full-screen Back.
                if (gamePanelOpen && (e.key == Key.Back || e.key == Key.Escape)) {
                    if (e.type == KeyEventType.KeyUp && !e.nativeKeyEvent.isCanceled) gamePanelOpen = false
                    return@onPreviewKeyEvent true
                }
                if (sportsGamesOpen || gamePanelOpen || overlayOpen || dialog != PlayerDialog.NONE) return@onPreviewKeyEvent false
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                // ---- "Up next" at the end of a recording: OK plays it now, Back goes back.
                if (upNext != null) {
                    if (e.type == KeyEventType.KeyUp) {
                        if (isOk) { if (!viewModel.playNextRecording()) onBack() }
                        else if (e.key == Key.Back) onBack()
                    }
                    return@onPreviewKeyEvent true
                }
                // ---- the Skip commercials pop-up, highlighted whenever the bar is down: OK skips the break.
                if (skipPopup != null && controlFocus == null && browseKey == null && !bannerVisible && isOk) {
                    if (e.type == KeyEventType.KeyUp && !e.nativeKeyEvent.isCanceled) skipCommercial()
                    return@onPreviewKeyEvent true
                }
                // ---- channel surfing: OK watches the channel on the bar, Back stays put
                if (swallowOkUp && isOk) {
                    if (e.type == KeyEventType.KeyUp) swallowOkUp = false
                    return@onPreviewKeyEvent true
                }
                val bk = browseKey
                if (bk != null && controlFocus == null && e.type == KeyEventType.KeyDown) {
                    if (isOk && e.nativeKeyEvent.repeatCount == 0) {
                        browseKey = null
                        swallowOkUp = true
                        viewModel.channelByKey(bk)?.takeIf { it.key != playback.channelKey }?.let { viewModel.preview(it) }
                        showBanner()
                        return@onPreviewKeyEvent true
                    }
                    if (e.key == Key.Back) {
                        (context as? com.nuvio.tv.MainActivity)?.longPressBackHeld?.value = true
                        browseKey = null
                        bannerVisible = false
                        return@onPreviewKeyEvent true
                    }
                }
                val archive = playback.catchupTitle != null
                val shifting = shiftStartedAt != null || ownTimeline
                // ---- the remote's Fast Forward and Rewind: in catch-up and recordings 10 seconds
                // a press (held, faster), in Rewind Anytime 30 seconds, wherever the highlight is.
                val mediaCode = e.nativeKeyEvent.keyCode
                // ---- the remote's Stop button: stops playback, wherever the highlight is.
                if (mediaCode == AndroidKeyEvent.KEYCODE_MEDIA_STOP) {
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                        closeFull(); bannerVisible = false; onStop()
                    }
                    return@onPreviewKeyEvent true
                }
                // ---- the remote's Play/Pause button: wherever the highlight is (the Channel Row and its
                // list buttons take every other key), once per press however long it's held.
                if (e.key == Key.MediaPlayPause || e.key == Key.MediaPlay || e.key == Key.MediaPause) {
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) viewModel.playback.togglePause()
                    return@onPreviewKeyEvent true
                }
                if (mediaCode == AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD || mediaCode == AndroidKeyEvent.KEYCODE_MEDIA_REWIND ||
                    mediaCode == AndroidKeyEvent.KEYCODE_MEDIA_SKIP_FORWARD || mediaCode == AndroidKeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD
                ) {
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                    val forward = mediaCode == AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD || mediaCode == AndroidKeyEvent.KEYCODE_MEDIA_SKIP_FORWARD
                    when {
                        // Each press 10 seconds; held, faster (as with ◀ / ▶).
                        archive -> scrub(forward = forward, repeat = e.nativeKeyEvent.repeatCount)
                        shifting && viewModel.playback.shiftCanSeek() -> {
                            seekShiftBy(if (forward) 30_000L else -30_000L); showBanner()
                        }
                        else -> Unit
                    }
                    return@onPreviewKeyEvent true
                }
                // ---- the Channel Row's list buttons (Up from its channels): ◀ ▶ switch list
                if (rowPills && controlFocus != null) {
                    if (e.type == KeyEventType.KeyUp) return@onPreviewKeyEvent isOk || e.key == Key.Back
                    showBanner()
                    val i = rowTabs.indexOfFirst { it.id == rowId }.coerceAtLeast(0)
                    when {
                        e.key.forLayout(rtl) == Key.DirectionLeft || e.key.forLayout(rtl) == Key.DirectionRight -> {
                            val j = (i + if (e.key.forLayout(rtl) == Key.DirectionRight) 1 else -1).coerceIn(0, rowTabs.lastIndex.coerceAtLeast(0))
                            rowTabs.getOrNull(j)?.let { rowListId = it.id }
                        }
                        e.key == Key.DirectionDown || isOk -> {
                            if (e.nativeKeyEvent.repeatCount == 0) { rowPills = false; recentFocus = rowStart() }
                        }
                        // Up or Back: back to the bar's buttons (the row tucks away again).
                        e.key == Key.DirectionUp || e.key == Key.Back -> rowPills = false
                        else -> Unit
                    }
                    return@onPreviewKeyEvent true
                }
                // ---- the Channel Row's channels (Down from the panel's buttons)
                val rf = recentFocus
                if (rf != null && controlFocus != null) {
                    if (e.type == KeyEventType.KeyUp) {
                        if (isOk && guideOnOkUp) {
                            guideOnOkUp = false
                            closeFull()
                            onOpenGuide()
                            return@onPreviewKeyEvent true
                        }
                        return@onPreviewKeyEvent isOk || e.key == Key.Back
                    }
                    showBanner()
                    // Clear is only in Recently watched (favorites and groups are changed in the guide).
                    val hasClear = rowId == PanelRowLists.RECENT
                    val lastTile = if (rowIsGames) rowGames.size else rowChannels.size + if (hasClear) 1 else 0
                    when {
                        e.key.forLayout(rtl) == Key.DirectionLeft -> recentFocus = (rf - 1).coerceAtLeast(0)
                        e.key.forLayout(rtl) == Key.DirectionRight -> recentFocus = (rf + 1).coerceAtMost(lastTile)
                        // Up: to the list buttons when there's more than one list, else back to the bar.
                        e.key == Key.DirectionUp -> {
                            recentFocus = null
                            if (rowTabs.size > 1) rowPills = true
                        }
                        // Down: the next list (back to the first after the last), on the channel
                        // playing if it's there, else its first channel.
                        e.key == Key.DirectionDown -> if (rowTabs.size > 1 && e.nativeKeyEvent.repeatCount == 0) {
                            val i = rowTabs.indexOfFirst { it.id == rowId }.coerceAtLeast(0)
                            val next = rowTabs[(i + 1) % rowTabs.size]
                            if (next.id == GAMES_ROW) {
                                rowListId = next.id
                                recentFocus = if (rowGames.isNotEmpty()) 1 else 0
                            } else {
                                val chs = viewModel.rowListChannels(next.id, playback.channelKey)
                                val at = chs.indexOfFirst { it.key == playback.channelKey }
                                rowListId = next.id
                                recentFocus = when { at >= 0 -> at + 1; chs.isNotEmpty() -> 1; else -> 0 }
                            }
                        }
                        // Back: the row tucks away; the bar stays (Back again closes it).
                        e.key == Key.Back -> recentFocus = null
                        isOk && e.nativeKeyEvent.repeatCount == 0 -> when {
                            // TV Guide: back to the guide.
                            rf == 0 -> guideOnOkUp = true
                            // Games: the one you're watching opens its game page; another, its channels.
                            rowIsGames -> rowGames.getOrNull(rf - 1)?.let { g ->
                                if (g.watching) {
                                    // The game panel over the video (its full page is a button in it).
                                    if (gameButton) openGamePanel()
                                    else { closeFull(); bannerVisible = false; onOpenSportsGame(g.event.id) }
                                } else {
                                    val pick = gamesNow.firstOrNull { it.event.id == g.event.id }
                                    if (pick == null) toast = context.getString(R.string.iptv_player_none_show_game, g.event.title)
                                    else {
                                        // Its add-on streams join the list as they're found.
                                        sports.lookForStreams(pick.event.id)
                                        gamePick = pick
                                    }
                                }
                                Unit
                            }
                            hasClear && rf >= lastTile -> {
                                viewModel.clearRecent()
                                recentFocus = 0
                                toast = context.getString(R.string.iptv_guide_recent_cleared)
                            }
                            else -> rowChannels.getOrNull(rf - 1)?.let { ch ->
                                // The release of this OK mustn't open the bar again.
                                swallowOkUp = true
                                closeFull()
                                // Already watching it: just close the bar.
                                if (ch.key != playback.channelKey) {
                                    // Picked from Favorites or a group: the guide comes back to that
                                    // list, not the channel's own playlist group. From Recently
                                    // Watched: the group it was opened from before.
                                    viewModel.preview(ch, watchedIn = if (rowId == PanelRowLists.RECENT) user.recentGroups[ch.key] else rowId)
                                    showBanner()
                                } else bannerVisible = false
                            }
                        }
                        else -> Unit
                    }
                    return@onPreviewKeyEvent true
                }
                // ---- the panel's controls (entered with Down while the panel shows)
                val cf = controlFocus
                if (cf != null) {
                    val mode = if (archive) PanelMode.CATCHUP
                        else if (shiftStartedAt != null || (ownTimeline && viewModel.playback.shiftIsBehind())) PanelMode.SHIFT
                        else PanelMode.LIVE
                    val paused = playback.userPaused
                    val list = panelControls(mode, paused, canSkip = archive || viewModel.playback.shiftCanSeek(), bell = bellInBar, pin = pinGame != null, backups = anyBackups, sports = multiviewEligible, game = gameButton, recording = playingRecording, video = isVideoPlaying, quality = videoQualities.isNotEmpty(), play = playInBar)
                    if (e.type == KeyEventType.KeyUp) return@onPreviewKeyEvent isOk || e.key == Key.Back
                    showBanner()
                    val buttons = list.filter { it != PanelControl.TIMELINE }
                    val onTimeline = cf == PanelControl.TIMELINE && PanelControl.TIMELINE in list
                    val i = buttons.indexOf(cf).coerceAtLeast(0)
                    when {
                        // The timeline, grabbed: ◀ / ▶ move through the recording or show (faster
                        // the longer you hold), OK plays/pauses, Down back to the buttons.
                        onTimeline && (e.key.forLayout(rtl) == Key.DirectionLeft || e.key.forLayout(rtl) == Key.DirectionRight) -> {
                            val forward = e.key.forLayout(rtl) == Key.DirectionRight
                            if (archive) scrub(forward = forward, repeat = e.nativeKeyEvent.repeatCount)
                            else {
                                val r = e.nativeKeyEvent.repeatCount
                                val longReplay = viewModel.playback.ownTimelineNow()?.let { !it.live && it.durationMs >= 30 * 60_000L } == true
                                // A long replay (a whole game) gets bigger steps the longer you hold.
                                val step = when {
                                    longReplay && r > 60 -> 600_000L
                                    longReplay && r > 40 -> 300_000L
                                    r > 20 -> 120_000L
                                    r > 8 -> 60_000L
                                    r > 2 -> 30_000L
                                    else -> 10_000L
                                }
                                if (ModernLook.on) {
                                    // Move the marker only; OK jumps there.
                                    val next = modernSeekDelta + if (forward) step else -step
                                    modernSeekDelta = modernSeekBounds()?.let { next.coerceIn(it.first, it.last) } ?: next
                                    noteSeek()
                                } else seekShiftBy(if (forward) step else -step)
                            }
                            return@onPreviewKeyEvent true
                        }
                        // Modern bar: Back (or Down) leaves the seek line without moving: what's playing stays.
                        ModernLook.on && onTimeline && (e.key == Key.Back || e.key == Key.DirectionDown) -> {
                            modernSeekDelta = 0L
                            if (archive) scrubTargetMs = null
                            controlFocus = PanelControl.PLAY
                            return@onPreviewKeyEvent true
                        }
                        onTimeline && e.key == Key.DirectionDown -> { controlFocus = PanelControl.PLAY; return@onPreviewKeyEvent true }
                        onTimeline && e.key == Key.DirectionUp -> return@onPreviewKeyEvent true
                        onTimeline && isOk -> {
                            if (e.nativeKeyEvent.repeatCount == 0) {
                                val target = scrubTargetMs
                                when {
                                    // Modern bar: OK jumps to the marker; with nothing moved, pause / play.
                                    ModernLook.on && archive && target != null -> {
                                        noteSeek()
                                        viewModel.seekCatchupTo(target); positionMs = target; scrubTargetMs = null
                                    }
                                    ModernLook.on && !archive && modernSeekDelta != 0L -> {
                                        seekShiftBy(modernSeekDelta); modernSeekDelta = 0L
                                    }
                                    else -> viewModel.playback.togglePause()
                                }
                            }
                            return@onPreviewKeyEvent true
                        }
                        e.key.forLayout(rtl) == Key.DirectionLeft -> { controlFocus = buttons[(i - 1).coerceAtLeast(0)]; return@onPreviewKeyEvent true }
                        e.key.forLayout(rtl) == Key.DirectionRight -> { controlFocus = buttons[(i + 1).coerceAtMost(buttons.lastIndex)]; return@onPreviewKeyEvent true }
                        e.key == Key.DirectionUp -> {
                            // Up from the buttons: grab the timeline (when it can be moved).
                            if (PanelControl.TIMELINE in list) controlFocus = PanelControl.TIMELINE
                            return@onPreviewKeyEvent true
                        }
                        e.key == Key.Back -> {
                            (context as? com.nuvio.tv.MainActivity)?.longPressBackHeld?.value = true
                            closeFull(); bannerVisible = false; return@onPreviewKeyEvent true
                        }
                        e.key == Key.DirectionDown -> {
                            // Down from the buttons: the Channel Row opens (on the channel playing, else the first).
                            if (rowOn && panelFull && rowId != null) {
                                rowListId = rowId
                                recentFocus = rowStart()
                            }
                            return@onPreviewKeyEvent true
                        }
                        isOk -> {
                            if (e.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent true
                            if (PanelControl.PLAY !in buttons && android.os.SystemClock.uptimeMillis() - okOpenedBarAt < DOUBLE_OK_MS) return@onPreviewKeyEvent true
                            when (buttons.getOrNull(i)) {
                                PanelControl.BACK -> if (archive) scrub(forward = false, repeat = 0, stepMs = 30_000L) else seekShiftBy(-30_000)
                                PanelControl.FORWARD -> if (archive) scrub(forward = true, repeat = 0, stepMs = 30_000L) else seekShiftBy(30_000)
                                PanelControl.PLAY -> viewModel.playback.togglePause()
                                PanelControl.LIVE -> {
                                    if (playingRecording) onBack()
                                    else if (archive) current?.let { viewModel.backToLive(it) } else viewModel.playback.goLive()
                                    controlFocus = PanelControl.PLAY
                                    okOpenedBarAt = android.os.SystemClock.uptimeMillis()
                                }
                                PanelControl.CC -> {
                                    captionsOn = viewModel.playback.toggleCaptions()
                                    toast = context.getString(when {
                                        captionsOn -> R.string.iptv_player_captions_on
                                        viewModel.playback.subtitleTracks().isEmpty() -> R.string.iptv_player_no_captions
                                        else -> R.string.iptv_player_captions_off
                                    })
                                }
                                PanelControl.AUDIO -> openGear("audio")
                                PanelControl.SIZE -> openGear("size")
                                PanelControl.SLEEP -> openGear("sleep")
                                PanelControl.BELL -> liveBell?.toggle?.invoke()
                                PanelControl.GAME -> openGamePanel()
                                PanelControl.PIN -> pinGame?.let { g ->
                                    val pinned = com.nuvio.tv.livetv.sports.SportsLive.togglePin(g.id)
                                    com.nuvio.tv.livetv.record.LiveTvNotice.show(context.getString(if (pinned) R.string.iptv_player_score_pinned else R.string.iptv_sports_score_unpinned))
                                }
                                PanelControl.BACKUPS -> if (ModernLook.on) { backupsFromBar = true; dialog = PlayerDialog.BACKUP_FLYOUT } else dialog = PlayerDialog.BACKUPS
                                PanelControl.SPORTS -> openMultiview()
                                PanelControl.MORE -> openGear()
                                PanelControl.QUALITY -> openGear("quality")
                                PanelControl.CHANNELS -> { closeFull(); channelOverlay = ChannelOverlay.BROWSER }
                                PanelControl.GUIDE -> onOpenGuide()
                                PanelControl.FAVORITE -> current?.let { viewModel.toggleFavorite(it) }
                                PanelControl.RECORD -> current?.let { ch -> viewModel.toggleRecording(ch) { toast = it } }
                                PanelControl.TIMELINE, null -> Unit
                            }
                            return@onPreviewKeyEvent true
                        }
                        else -> Unit
                    }
                }
                if (isOk) {
                    if (e.type == KeyEventType.KeyDown) {
                        if (e.nativeKeyEvent.repeatCount == 0) {
                            // A new press: forget a long press whose release went to a dialog.
                            longPressFired = false
                            // Long press by time held too (remotes that never repeat, like CEC).
                            okHoldJob?.cancel()
                            okHoldJob = scope.launch {
                                delay(LONG_PRESS_MS)
                                if (!longPressFired) { longPressFired = true; openGear() }
                            }
                        } else if (!longPressFired) {
                            okHoldJob?.cancel()
                            longPressFired = true
                            openGear()
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (e.type == KeyEventType.KeyUp) {
                        okHoldJob?.cancel()
                        val heldMs = e.nativeKeyEvent.eventTime - e.nativeKeyEvent.downTime
                        if (longPressFired || e.nativeKeyEvent.isCanceled) {
                            longPressFired = false
                        } else if (heldMs >= LONG_PRESS_MS) {
                            openGear()
                        } else when {
                            playback.error != null && (playback.reconnectAttempt > 8 || playingRecording) -> viewModel.playback.retry()
                            RemoteHostDefaults.liveOkAction(settings, recentChannelsAvailable()) == RemoteAction.OPEN_RECENT_CHANNELS ->
                                openRecentChannels()
                            // OK: the full panel (timeline, buttons, options), on Play/Pause.
                            current != null -> { panelFull = true; controlFocus = PanelControl.PLAY; okOpenedBarAt = android.os.SystemClock.uptimeMillis(); showBanner() }
                            else -> showBanner()
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = e.nativeKeyEvent.keyCode
                when {
                    // A recording: Up brings up the bar on the seek bar (Up to seek); no channel changes.
                    // (A highlight or trailer on the Modern bar too: it has no channels to change to.)
                    (playingRecording || (ModernLook.on && isVideoPlaying)) && (e.key == Key.DirectionUp || e.key == Key.DirectionDown || e.key == Key.ChannelUp || e.key == Key.ChannelDown) -> {
                        if (e.key == Key.DirectionUp || e.key == Key.DirectionDown) {
                            panelFull = true
                            controlFocus = if (e.key == Key.DirectionUp) PanelControl.TIMELINE else PanelControl.PLAY
                            showBanner()
                        }
                        true
                    }
                    playingRecording && (code == AndroidKeyEvent.KEYCODE_LAST_CHANNEL || code in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9) -> true
                    e.key == Key.DirectionUp || e.key == Key.ChannelUp -> {
                        if (settings.channelSurf && current != null) browseStep(1, e) else zap(1); true
                    }
                    e.key == Key.DirectionDown || e.key == Key.ChannelDown -> {
                        if (settings.channelSurf && current != null) browseStep(-1, e) else zap(-1); true
                    }
                    e.key.forLayout(rtl) == Key.DirectionLeft -> {
                        when {
                            archive -> scrub(forward = false, repeat = e.nativeKeyEvent.repeatCount)
                            // Skips back in the buffer (with Rewind Anytime: once the panel is up
                            // or you're already behind live; otherwise Left keeps its usual job).
                            shifting && viewModel.playback.shiftCanSeek() && (bannerVisible || viewModel.playback.shiftIsBehind()) -> {
                                seekShiftBy(-10_000L * (1 + minOf(e.nativeKeyEvent.repeatCount, 11))); showBanner()
                            }
                            // Modern Interface: Left brings up the bar, then Left / Right move through its options.
                            ModernLook.on && !settings.overlayMode && current != null -> {
                                if (e.nativeKeyEvent.repeatCount == 0) { panelFull = true; controlFocus = PanelControl.PLAY; showBanner() }
                            }
                            settings.overlayMode -> channelOverlay = ChannelOverlay.BROWSER
                            else -> { viewModel.requestGroupsOnReturn(); onBackToGroups() }
                        }
                        true
                    }
                    e.key.forLayout(rtl) == Key.DirectionRight -> {
                        when {
                            archive -> scrub(forward = true, repeat = e.nativeKeyEvent.repeatCount)
                            shifting && viewModel.playback.shiftCanSeek() && viewModel.playback.shiftIsBehind() -> {
                                seekShiftBy(10_000L * (1 + minOf(e.nativeKeyEvent.repeatCount, 11))); showBanner()
                            }
                            // Modern Interface: Right brings up the bar too (its Backups button has the backups).
                            ModernLook.on && !settings.overlayMode && current != null -> {
                                if (e.nativeKeyEvent.repeatCount == 0) { panelFull = true; controlFocus = PanelControl.PLAY; showBanner() }
                            }
                            e.nativeKeyEvent.repeatCount == 0 -> {
                                val tapAt = System.currentTimeMillis()
                                rightDownAt = tapAt
                                rightHoldDone = false
                                if (tapAt - lastRightTapAt <= DOUBLE_RIGHT_MS) {
                                    // Right twice: this channel's backups from the right edge.
                                    lastRightTapAt = 0L
                                    rightHoldDone = true
                                    // Asked again now: a game may have started since the list was last worked out.
                                    val freshGame = current?.takeIf { playback.catchupTitle == null }?.let { ch ->
                                        runCatching { sportsRepo?.gameChannelsFor(ch.key, exclude = backups.mapTo(HashSet()) { it.key }) }.getOrNull()
                                            ?.channels?.filter(::offerAsBackup)?.takeIf { it.isNotEmpty() }
                                    }
                                    if (backups.isNotEmpty() || freshGame != null) {
                                        closeFull()
                                        bannerVisible = false
                                        dialog = PlayerDialog.BACKUP_FLYOUT
                                    } else toast = context.getString(R.string.iptv_player_no_backups)
                                } else {
                                    lastRightTapAt = tapAt
                                    showBanner()
                                }
                            }
                            // Held for over half a second: the previous channel (once per press).
                            !rightHoldDone && System.currentTimeMillis() - rightDownAt >= 600 -> {
                                rightHoldDone = true
                                val prev = viewModel.previousChannel()?.takeIf { it.key != playback.channelKey }
                                if (prev != null) {
                                    browseKey = null
                                    viewModel.preview(prev)
                                    showBanner()
                                } else toast = context.getString(R.string.iptv_player_no_previous_channel)
                            }
                            else -> Unit
                        }
                        true
                    }
                    e.key == Key.Info -> { showBanner(); true }
                    e.key == Key.Menu -> { openGear(); true }
                    code == AndroidKeyEvent.KEYCODE_LAST_CHANNEL -> {
                        if (e.nativeKeyEvent.repeatCount == 0) viewModel.previousChannel()?.let { viewModel.preview(it) }
                        true
                    }
                    code in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> {
                        if (numberBuffer.length < 5) numberBuffer += (code - AndroidKeyEvent.KEYCODE_0).toString()
                        true
                    }
                    e.key == Key.Back -> {
                        // Swallow the rest of this Back press (held repeats and letting go), so
                        // holding Back here can't reach the guide and bounce back to full screen.
                        (context as? com.nuvio.tv.MainActivity)?.longPressBackHeld?.value = true
                        // The info bar is up: Back just closes it (a second Back leaves). Before,
                        // Back always left full screen, so the bar could only be waited out.
                        if (bannerVisible && e.nativeKeyEvent.repeatCount == 0) bannerVisible = false
                        else onBack()
                        true
                    }
                    else -> false
                }
            }
            .focusable()
    ) {
        if (!embedded) LivePlayerSurface(
            player = viewModel.playback.player,
            subtitleAppearance = settings.subtitleAppearance,
            channelChanging = rememberChannelChanging(viewModel.playback),
            modifier = Modifier.fillMaxSize(),
            useSurfaceView = true,
            onAttached = { viewModel.playback.onSurfaceAttached() },
            aspectMode = aspectModeOf(settings.aspectMode),
            pictureShape = pictureShape
        )

        // Status in the middle of the screen. "Loading…" only for channels that are actually
        // slow to start (not the moment every channel change takes).
        val slowLoading = rememberDelayedTrue(playback.isBuffering, 1_200)
        val recStarting by viewModel.playback.recordingStarting.collectAsStateWithLifecycle()
        val centerMessage = when {
            current == null -> stringResource(R.string.iptv_player_nothing_playing)
            playback.error != null -> null // shown with its reason below
            recStarting -> stringResource(R.string.iptv_player_starting_recording)
            else -> if (slowLoading) stringResource(R.string.iptv_backup_order_loading) else null
        }
        // A problem: what's happening, and why underneath (wrapped, so it isn't cut off).
        playback.error?.let { reason ->
            PlayerStatusMessage(
                title = if (playingRecording) stringResource(R.string.iptv_player_cant_play_recording)
                    else if (playback.reconnectAttempt > 8) stringResource(R.string.iptv_player_stream_unavailable)
                    else stringResource(R.string.iptv_player_reconnecting_attempt, playback.reconnectAttempt),
                detail = reason,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        centerMessage?.let {
            LiveText(
                it,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                size = 18.sp
            )
        }

        // The bottom panel: poster, the show, its timeline (live, catch-up or a pause-and-rewind
        // recording), playback buttons and quick options. Stays up while paused.
        // Only when you paused it (not while changing channel, loading or reconnecting).
        val pausedNow = playback.userPaused && current != null && playback.error == null
        // The full panel closes by itself after a while without a button press (not while paused,
        // and not while the gear panel or another dialog is open over it).
        // Follows "Info Bar Stays For".
        LaunchedEffect(bannerToken, panelFull, pausedNow, dialog, settings.infoBannerSeconds) {
            if (panelFull && !pausedNow && dialog == PlayerDialog.NONE) {
                delay(settings.infoBannerSeconds.coerceAtLeast(2) * 1000L)
                // A place marked on the seek line but never confirmed with OK goes with the bar.
                if (controlFocus == PanelControl.TIMELINE) scrubTargetMs = null
                closeFull(); bannerVisible = false
            }
        }
        // The always-on corner clock, out of the way while the panel, channel list or a menu is
        // up (the panel shows the time itself).
        // Pinned scoreboards share the corner rules: out of the way while those are up.
        val pinsCovered = panelFull || overlayOpen || sportsGamesOpen || dialog != PlayerDialog.NONE
        DisposableEffect(pinsCovered) {
            com.nuvio.tv.livetv.sports.SportsLive.pinsHidden.value = pinsCovered
            onDispose { com.nuvio.tv.livetv.sports.SportsLive.pinsHidden.value = false }
        }
        OnScreenClock(
            settings = settings,
            visible = current != null && !(bannerVisible || panelFull || pausedNow) && !overlayOpen && !sportsGamesOpen &&
                dialog == PlayerDialog.NONE
        )
        // ---- channel surfing: the bar for the channel being looked at
        val browseChannel = browseKey?.let { viewModel.channelByKey(it) }
        // Details (poster, description) once you stop on a channel, not for every step.
        var settledBrowseKey by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(browseKey) {
            settledBrowseKey = null
            if (browseKey != null) { delay(450); settledBrowseKey = browseKey }
        }
        val browseProgram = browseChannel?.let { c -> programs[c.key]?.firstOrNull { now >= it.startMs && now < it.stopMs } }
        val browseSettled = browseChannel != null && settledBrowseKey == browseChannel.key
        val browseDetails = rememberShowDetails(
            if (browseSettled) browseChannel?.key else null,
            if (browseSettled) browseProgram else null
        )
        val browsePoster by androidx.compose.runtime.produceState<String?>(initialValue = null, settledBrowseKey, browseProgram?.title, viewModel.matchFixes.collectAsState().value) {
            value = null
            val c = browseChannel?.takeIf { settledBrowseKey == it.key } ?: return@produceState
            value = browseProgram?.title?.let { viewModel.posterFor(it, browseProgram, c) }
                ?: viewModel.channelPoster(c, browseProgram)
                ?: browseProgram?.takeIf { !LiveTvRepository.isPlaceholderTitle(it.title) && !com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(c, it) }?.icon
        }
        val browseGame = if (browseSettled && settings.showPosters) com.nuvio.tv.livetv.home.rememberGameOn(browseChannel?.key, browseProgram) { p ->
            browseChannel?.let { viewModel.details(it.key, p) } ?: p
        } else null
        if (browseChannel != null && bannerVisible) {
            // What's actually playing, top right.
            current?.let { playingCh ->
                LiveText(
                    if (settings.showChannelNumbers) stringResource(R.string.iptv_player_now_watching_numbered, playingCh.number, playingCh.name)
                    else stringResource(R.string.iptv_player_now_watching, playingCh.name),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 24.dp, end = 32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    size = 13.sp
                )
            }
        }
        AnimatedVisibility(
            visible = browseChannel != null && bannerVisible && !panelFull,
            enter = com.nuvio.tv.livetv.modern.modernBarEnter(fadeIn()),
            exit = com.nuvio.tv.livetv.modern.modernBarExit(fadeOut()),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            browseChannel?.let { b ->
                val use24h = settings.use24HourClock
                var tick by remember { mutableStateOf(System.currentTimeMillis()) }
                // Live only (minutes left, a time bar over an hour or so): every 5 seconds is plenty,
                // and redraws the panel a fifth as often on slower boxes.
                LaunchedEffect(Unit) { while (true) { delay(5_000L - System.currentTimeMillis() % 5_000L); tick = System.currentTimeMillis() } }
                val shown = if (browseSettled) browseDetails ?: browseProgram else browseProgram
                val next = viewModel.nextProgram(b.key, browseProgram?.stopMs ?: tick)
                val browseParts = remember(shown?.description, shown?.year) { splitDescriptionYear(shown?.description, shown?.year) }
                LiveTvPlayerPanel(
                    background = settings.panelBackground,
                    channel = b,
                    mode = PanelMode.LIVE,
                    full = false,
                    title = browseProgram?.title?.let { titleMarks(it).title } ?: b.name,
                    // The year goes next to the category, off the end of the description.
                    meta = metaWithYear(
                        listOf(shown?.episode?.takeIf { settings.showEpisodeNumbers }, shown?.category),
                        if (browseSettled) browseParts.year else shown?.year
                    ),
                    description = if (browseSettled) browseParts.text else null,
                    poster = browsePoster,
                    game = browseGame,
                    showPosters = settings.showPosters,
                    timeline = browseProgram?.let { p ->
                        PanelTimeline(
                            startMs = p.startMs,
                            endMs = p.stopMs,
                            positionMs = tick.coerceIn(p.startMs, p.stopMs),
                            leftLabel = formatClock(p.startMs, use24h),
                            rightLabel = formatClock(p.stopMs, use24h),
                            status = minutesLeftLabel(context, p.stopMs, tick)
                        )
                    },
                    paused = false,
                    controls = emptyList(),
                    focused = null,
                    captionsOn = false,
                    audioLabel = "",
                    sizeLabel = "",
                    sleepLabel = null,
                    clock = if (settings.clockMode == "never") "" else formatClock(tick, use24h),
                    resolution = null,
                    showNumber = true,
                    nextTitle = next?.title?.let { titleMarks(it).title },
                    nextTime = next?.let { formatRange(it.startMs, it.stopMs, use24h) },
                    catchupAvailable = b.catchup != null,
                    browsing = true,
                    hidden = BarPart.hiddenOf(settings.barHidden)
                )
            }
        }
        // Sports: the game card in the top right corner while the full panel is up (OK).
        AnimatedVisibility(
            visible = panelFull && current != null && playback.catchupTitle == null && !overlayOpen,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            com.nuvio.tv.livetv.sports.SportsCornerCard(
                channelKey = current?.key,
                use24h = settings.use24HourClock,
                modifier = Modifier.padding(top = 28.dp, end = 36.dp)
            )
        }
        // Modern Interface: "Paused" in the top-left corner while live TV is paused (mockup 24).
        if (ModernLook.on && pausedNow && !simpleOverlay && playback.catchupTitle == null) {
            ModernPausedChip(Modifier.align(Alignment.TopStart).padding(start = 32.dp, top = 24.dp))
        }
        AnimatedVisibility(
            visible = !simpleOverlay && (bannerVisible || panelFull || pausedNow) && current != null && (browseKey == null || panelFull),
            enter = com.nuvio.tv.livetv.modern.modernBarEnter(slideInVertically { it } + fadeIn()),
            exit = com.nuvio.tv.livetv.modern.modernBarExit(slideOutVertically { it } + fadeOut()),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            current?.let { ch ->
                val use24h = settings.use24HourClock
                val archive = playback.catchupTitle != null
                val cs = catchupSession
                val mode = when {
                    archive -> PanelMode.CATCHUP
                    shiftStartedAt != null -> PanelMode.SHIFT
                    // A sports addon game: its own timeline once paused, behind live, or a replay.
                    ownTimeline && viewModel.playback.shiftIsBehind() -> PanelMode.SHIFT
                    else -> PanelMode.LIVE
                }
                // 24/7 channels with no episode info: what the channel plays, from your addons.
                val about = if (!archive) rememberChannelAbout(ch, nowProgram) else null
                val showProgram = if (archive) cs?.program else nowProgram
                // Ticks while visible, so the timeline moves.
                var tick by remember { mutableStateOf(System.currentTimeMillis()) }
                // Seconds show in catch-up and paused live ("12:04 / 58:00"); live only needs minutes,
                // so it ticks every 5 seconds there (a fifth of the redraws on slower boxes).
                LaunchedEffect(mode) {
                    tick = System.currentTimeMillis()
                    while (true) {
                        val step = if (mode == PanelMode.LIVE) 5_000L else 1_000L
                        delay(step - System.currentTimeMillis() % step)
                        tick = System.currentTimeMillis()
                    }
                }
                val timeline: PanelTimeline? = when (mode) {
                    PanelMode.CATCHUP -> cs?.let { session ->
                        val pos = scrubTargetMs ?: positionMs
                        val len = session.program.stopMs - session.program.startMs
                        val watchingAt = session.program.startMs + pos
                        // How far behind live you are: skip ahead (adverts) and watch it shrink.
                        val behind = (tick - watchingAt).coerceAtLeast(0L)
                        // A show still on air (watch from the beginning): the part that has aired
                        // so far in its own colour, with the live point marked.
                        val savedRecording = session.recordingId != null && recordings.none { it.id == session.recordingId && it.isRecording }
                        val stillOn = !savedRecording && tick < session.program.stopMs
                        val aired = if (stillOn) tick else session.program.stopMs
                        PanelTimeline(
                            startMs = session.program.startMs,
                            endMs = session.program.stopMs,
                            positionMs = watchingAt,
                            liveMs = if (stillOn) tick else null,
                            // The lighter part: how far you can seek without waiting (what's saved
                            // with Faster Catch-Up Skipping, or loaded ahead); else what has aired.
                            recordedUntilMs = readyUntilMs?.let { (session.program.startMs + it).coerceAtMost(aired) } ?: aired,
                            leftLabel = if (savedRecording) formatDuration(0) else formatClock(session.program.startMs, use24h),
                            rightLabel = if (savedRecording) formatDuration(len) else formatClock(session.program.stopMs, use24h),
                            status = formatDuration(pos) + " / " + formatDuration(len) +
                                (if (!savedRecording && behind < 12 * 3_600_000L) "  ·  " + stringResource(R.string.iptv_player_behind_live, formatDuration(behind)) else ""),
                            statusLive = stillOn,
                            breaks = if (session.recordingId != null && session.recordingId == recordingId)
                                commercialBreaks.map { (session.program.startMs + it.startMs) to (session.program.startMs + it.endMs) }
                            else emptyList()
                        )
                    }
                    PanelMode.SHIFT -> if (ownTimeline) viewModel.playback.ownTimelineNow()?.let { o ->
                        if (o.live) {
                            // Its own rewind window, up to live.
                            val start = tick - o.durationMs
                            val pos = start + o.positionMs
                            val behind = (tick - pos).coerceAtLeast(0L)
                            PanelTimeline(
                                startMs = start,
                                endMs = tick,
                                positionMs = pos,
                                liveMs = tick,
                                recordedUntilMs = tick,
                                leftLabel = stringResource(R.string.iptv_player_from_time, formatClock(start, use24h)),
                                rightLabel = stringResource(R.string.iptv_player_live_time, formatClock(tick, use24h)),
                                status = stringResource(R.string.iptv_player_behind_live, formatDuration(behind)),
                                statusLive = true
                            )
                        } else PanelTimeline(
                            // A replay: from its start to its end.
                            startMs = 0L,
                            endMs = o.durationMs,
                            positionMs = o.positionMs,
                            recordedUntilMs = o.durationMs,
                            leftLabel = formatDuration(0L),
                            rightLabel = formatDuration(o.durationMs),
                            status = formatDuration(o.positionMs) + " / " + formatDuration(o.durationMs)
                        )
                    } else {
                        // The buffer's earliest point (older parts drop off past its length).
                        val start = viewModel.playback.shiftEarliestWallMs() ?: shiftStartedAt ?: tick
                        val pos = viewModel.playback.shiftPositionWallMs() ?: start
                        val behind = (tick - pos).coerceAtLeast(0L)
                        // The whole show, like live and catch-up: the bar covers the full program,
                        // not just how much has made it into the pause buffer, so reaching "live"
                        // doesn't look like reaching the end of the show when there's time left.
                        val showStart = (nowProgram?.startMs ?: start).coerceAtMost(start)
                        val showEnd = (nowProgram?.stopMs ?: (start + 60_000)).coerceAtLeast(tick)
                        PanelTimeline(
                            startMs = showStart,
                            endMs = showEnd,
                            positionMs = pos,
                            liveMs = tick,
                            recordedUntilMs = tick,
                            leftLabel = stringResource(R.string.iptv_player_from_time, formatClock(showStart, use24h)),
                            rightLabel = stringResource(R.string.iptv_player_live_time, formatClock(tick, use24h)),
                            status = stringResource(R.string.iptv_player_behind_live, formatDuration(behind)),
                            statusLive = true
                        )
                    }
                    PanelMode.LIVE -> nowProgram?.let { p ->
                        PanelTimeline(
                            startMs = p.startMs,
                            endMs = p.stopMs,
                            positionMs = tick.coerceIn(p.startMs, p.stopMs),
                            leftLabel = formatClock(p.startMs, use24h),
                            rightLabel = formatClock(p.stopMs, use24h),
                            status = minutesLeftLabel(context, p.stopMs, tick)
                        )
                    }
                }
                val paused = playback.userPaused
                // What's on after the current show (live only).
                val nextUp = if (mode == PanelMode.LIVE) {
                    viewModel.nextProgram(ch.key, nowProgram?.stopMs ?: tick)
                } else null
                val rawDesc = about?.description?.takeIf { it.isNotBlank() } ?: showProgram?.description
                val descParts = remember(rawDesc, showProgram?.year, about != null) {
                    // A 24/7 channel's show already has its years in the line (from aboutLine).
                    splitDescriptionYear(rawDesc, showProgram?.year).let { if (about != null) it.copy(year = null) else it }
                }
                val barControls = panelControls(mode, paused, canSkip = archive || viewModel.playback.shiftCanSeek(), bell = bellInBar, pin = pinGame != null, backups = anyBackups, sports = multiviewEligible, game = gameButton, recording = playingRecording, video = isVideoPlaying, quality = videoQualities.isNotEmpty(), play = playInBar)
                LiveTvPlayerPanel(
                    onBackupsBounds = { backupsAnchor = it },
                    onMultiview = { openMultiview() },
                    favoriteOn = ch.key in user.favorites,
                    recordingOn = recordings.any { it.channelKey == ch.key && it.isRecording },
                    playingRecording = playingRecording,
                    seekPreviewUntilMs = seekPreviewUntilMs,
                    // The Modern bar's seek card: what was on at the spot you're seeking to.
                    programAt = { ms ->
                        if (archive) cs?.program?.title?.let { titleMarks(it).title }
                        else programs[ch.key]?.firstOrNull { ms >= it.startMs && ms < it.stopMs }?.title?.let { titleMarks(it).title }
                    },
                    background = settings.panelBackground,
                    channel = ch,
                    mode = mode,
                    full = panelFull || pausedNow,
                    title = watchingTitle ?: ch.name,
                    // The year goes next to the category, off the end of the description.
                    meta = metaWithYear(
                        listOf(
                            showProgram?.episode?.takeIf { settings.showEpisodeNumbers },
                            showProgram?.category,
                            about?.let { aboutLine(it) }
                        ),
                        descParts.year
                    ),
                    description = descParts.text,
                    poster = poster,
                    game = posterGame,
                    gameAired = replayed != null,
                    showPosters = settings.showPosters,
                    // Modern bar: the marker shows where OK would jump to.
                    timeline = timeline?.let { t ->
                        if (ModernLook.on && !archive && modernSeekDelta != 0L)
                            t.copy(positionMs = (t.positionMs + modernSeekDelta).coerceIn(t.startMs, t.liveMs ?: t.endMs))
                        else t
                    },
                    paused = paused,
                    controls = barControls,
                    focused = shownFocus(controlFocus, barControls),
                    captionsOn = captionsOn,
                    audioLabel = remember(playback.channelKey, bannerVisible) { viewModel.playback.audioLabel() },
                    // The same words as the Screen size list (Fit, Crop, Cinema Zoom…).
                    sizeLabel = context.getString(aspectModeOf(settings.aspectMode).labelResId),
                    sleepLabel = sleepAt?.let { at -> stringResource(R.string.iptv_player_sleep_minutes, ((at - tick).coerceAtLeast(0) / 60_000 + 1).toInt()) },
                    clock = if (settings.clockMode == "never") "" else formatClock(tick, use24h),
                    // "1080p · 50 FPS": the frame rate rounded (23.976 -> 24, 59.94 -> 60).
                    resolution = if (playback.videoHeight > 0) {
                        "${playback.videoHeight}p" +
                            (if (settings.showFrameRate && shownFps > 0f) " · ${kotlin.math.round(shownFps).toInt()} FPS" else "")
                    } else null,
                    audioBadge = remember(playback.channelKey, bannerVisible, playback.videoHeight, panelFull) { viewModel.playback.audioBadge() },
                    showNumber = settings.showChannelNumbers,
                    nextTitle = nextUp?.title?.let { titleMarks(it).title },
                    nextTime = nextUp?.let { formatRange(it.startMs, it.stopMs, use24h) },
                    catchupAvailable = ch.catchup != null,
                    recentClear = rowId == PanelRowLists.RECENT,
                    rowLists = if (rowOn) rowTabs else emptyList(),
                    rowSelected = rowId,
                    rowPillsFocused = rowPills,
                    playingKey = playback.channelKey,
                    recent = if (rowOn && (panelFull || pausedNow)) {
                        remember(rowChannels, programs, tick / 60_000) {
                            rowChannels.map { r ->
                                val p = programs[r.key]?.firstOrNull { tick >= it.startMs && tick < it.stopMs }
                                PanelRecent(
                                    channel = r,
                                    title = p?.title?.let { titleMarks(it).title },
                                    progress = p?.progress(tick)
                                )
                            }
                        }
                    } else null,
                    recentFocus = recentFocus,
                    games = if (rowIsGames) rowGames else null,
                    hideScores = sportsSettings.hideScores,
                    use24h = settings.use24HourClock,
                    hidden = BarPart.hiddenOf(settings.barHidden),
                    bellOn = liveBell?.on == true,
                    pinOn = pinGame != null && pinGame.id in pinList
                )
            }
        }

        // Right twice: backup channels from the right edge, in overlay mode's look.
        if (dialog == PlayerDialog.BACKUP_FLYOUT && anyBackups) {
            LiveTvBackupFlyout(
                viewModel = viewModel,
                channels = backups,
                gameTitle = gameBackups?.title.orEmpty(),
                gameChannels = gameBackups?.channels.orEmpty(),
                gameGuide = { ch, onNow -> gameBackups?.guideFor(context, ch, onNow, System.currentTimeMillis(), settings.use24HourClock) },
                playingKey = playback.channelKey,
                modifier = Modifier.align(Alignment.CenterEnd),
                // An add-on stream has no channel options (record, favorites, rename…).
                onLongPress = { ch -> if (ch.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID) backupMenuFor = ch },
                menuOpen = backupMenuFor != null || backupOrderOpen,
                onEditOrder = { backupOrderOpen = true },
                onPick = { ch ->
                    if (keepBackupsOpen(ch)) return@LiveTvBackupFlyout
                    val fromBar = backupsFromBar
                    dialog = PlayerDialog.NONE
                    if (ch.key != playback.channelKey) {
                        if (fromBar) closeFull()
                        playBackup(ch)
                        showBanner()
                    }
                    scope.launch { delay(60); runCatching { rootFocus.requestFocus() } }
                },
                onClose = { dialog = PlayerDialog.NONE; scope.launch { delay(60); runCatching { rootFocus.requestFocus() } } }
            )
        }

        if (channelOverlay == ChannelOverlay.RECENT_CHANNELS) {
            val channels = remember(user, settings, displayList, playback.channelKey) {
                viewModel.recentForPanel(playback.channelKey)
            }
            ChannelGuideWindow(viewModel, channels, 0, now, settings.epgOffsetMinutes)
            val programmeTitles = remember(channels, programs, now) {
                buildMap {
                    channels.forEach { channel ->
                        programs[channel.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }
                            ?.title?.takeUnless { LiveTvRepository.isPlaceholderTitle(it) }
                            ?.let { put(channel.key, titleMarks(it).title) }
                    }
                }
            }
            SimpleLiveTvPanel(
                channels = channels,
                currentProgrammeTitles = programmeTitles,
                onOpenGuide = { channelOverlay = ChannelOverlay.SIMPLE_GUIDE },
                onChannel = { channel ->
                    channelOverlay = ChannelOverlay.NONE
                    viewModel.preview(channel)
                },
                onClose = { channelOverlay = ChannelOverlay.NONE }
            )
        }

        // Channels, groups and each channel's schedule over the existing video surface.
        if (listVisible) {
            LiveTvOverlayMode(
                viewModel = viewModel,
                simpleControls = channelOverlay == ChannelOverlay.SIMPLE_GUIDE,
                onClose = { channelOverlay = ChannelOverlay.NONE },
                onFindInNuvio = { p, c ->
                    channelOverlay = ChannelOverlay.NONE
                    viewModel.findInNuvio(p, c, onTitle = onOpenNuvioTitle) { title ->
                        LiveTvSearchBridge.request(title)
                        onFindInNuvio()
                    }
                }
            )
        }

        if (numberBuffer.isNotEmpty()) {
            LiveText(
                numberBuffer,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(28.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 22.dp, vertical = 10.dp),
                size = 40.sp,
                weight = FontWeight.Bold
            )
        }
        skipPopup?.let {
            SkipCommercialsPopup(
                visible = !bannerVisible,
                highlighted = controlFocus == null && browseKey == null,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 56.dp),
                onClick = ::skipCommercial
            )
        }
        upNext?.let { n ->
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 48.dp, bottom = 48.dp)
                    .widthIn(max = 420.dp)
                    .glass(glassColor(settings.panelBackground), RoundedCornerShape(16.dp))
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LiveText(stringResource(R.string.iptv_player_up_next_in, upNextSec), size = 13.sp, weight = FontWeight.Medium, color = Color.White.copy(alpha = 0.7f))
                LiveText(titleMarks(n.title).title, size = 20.sp, weight = FontWeight.Bold, color = Color.White)
                LiveText(n.episode, size = 15.sp, color = Color.White.copy(alpha = 0.85f))
                Spacer(Modifier.height(6.dp))
                LiveText(stringResource(R.string.iptv_player_up_next_hint), size = 12.sp, color = Color.White.copy(alpha = 0.6f))
            }
        }
        toast?.let {
            LiveText(
                it,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 28.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            )
        }
        gamePick?.let { picked ->
            // Kept up to date while it's open (add-on streams can arrive after it opens).
            val pick = sports.games.collectAsStateWithLifecycle().value.firstOrNull { it.event.id == picked.event.id } ?: picked
            com.nuvio.tv.livetv.sports.GameChannelsDialog(
                game = pick,
                now = now,
                use24h = settings.use24HourClock,
                settings = settings,
                playlistNames = playlistNamesForBackups,
                onNow = { key -> programs[key]?.firstOrNull { now >= it.startMs && now < it.stopMs } },
                visibleChannels = { channels, index ->
                    ChannelGuideWindow(viewModel, channels, index, now, settings.epgOffsetMinutes)
                },
                onWatch = { m ->
                    gamePick = null
                    closeFull()
                    if (!playSportsGame(pick.event.id, m.channel.key)) toast = context.getString(R.string.iptv_player_cant_play_now, m.channel.name)
                    else showBanner()
                },
                onMultiview = { m ->
                    gamePick = null
                    if (!sports.mayPlay(m.channel)) toast = context.getString(R.string.iptv_player_cant_play_now, m.channel.name)
                    else {
                        // This channel and that one, side by side.
                        current?.key?.let { com.nuvio.tv.livetv.multiview.MultiviewQueue.add(it) }
                        com.nuvio.tv.livetv.multiview.MultiviewQueue.add(m.channel.key)
                        openMultiview()
                    }
                },
                onDismiss = { gamePick = null }
            )
        }
        // This channel is being recorded: a small REC mark in the corner.
        if (sportsGamesOpen) {
            val games by sports.games.collectAsStateWithLifecycle()
            val rows by sports.rows.collectAsStateWithLifecycle()
            DisposableEffect(sports) {
                val lease = sports.acquireViewing()
                onDispose { lease.close() }
            }
            com.nuvio.tv.livetv.sports.SportsGameStrip(
                games = games,
                rows = rows,
                selectedEventId = selectedSportsSelection?.takeIf { it.channelKey == playback.channelKey }?.eventId
                    ?: games.firstOrNull { game ->
                    game.channels.any { it.channel.key == playback.channelKey }
                }?.event?.id,
                paneChannelKeys = listOf(playback.channelKey),
                focusedPane = 0,
                paneCount = 1,
                hideScores = sportsSettings.hideScores,
                onGame = { game -> sports.resolve(game.event.id) != null },
                onPlayGame = { game -> playSportsGame(game.event.id) },
                onStream = { game, channelKey -> playSportsGame(game.event.id, channelKey) },
                onGameFocus = { game -> sports.lookForStreams(game.event.id) },
                onAdd = {
                    val channelKey = viewModel.playbackState.value.channelKey
                    val eventId = selectedSportsSelection?.takeIf { it.channelKey == channelKey }?.eventId
                        ?: games.firstOrNull { game -> game.channels.any { it.channel.key == channelKey } }?.event?.id
                    com.nuvio.tv.livetv.sports.SportsWatchLaunch.prepareEvent(channelKey, eventId)
                    onOpenSportsMultiview(2)
                },
                onRemove = {},
                onPane = {},
                onClose = { sportsGamesOpen = false },
                modifier = Modifier.align(Alignment.BottomCenter),
                panelBackground = settings.panelBackground,
            )
        }
        // The game panel over the video (play bar's Game button or the Games list).
        val panelGame = liveGameHere
        if (gamePanelOpen && panelGame != null) {
            DisposableEffect(sports) {
                val lease = sports.acquireViewing()
                onDispose { lease.close() }
            }
            com.nuvio.tv.livetv.sports.LiveGamePanel(
                game = panelGame,
                vm = sports,
                background = glassColor(settings.panelBackground),
                onOpenGamePage = { gamePanelOpen = false; onOpenSportsGame(panelGame.id) },
                onClose = { gamePanelOpen = false },
                modifier = Modifier.align(Alignment.CenterEnd),
                channelName = current?.name.orEmpty()
            )
        }
        // REC mark: shows when you land on a channel that's recording, then fades away.
        val recordingThisChannel = playback.channelKey != null &&
            recordings.any { it.channelKey == playback.channelKey && it.isRecording }
        var recMarkVisible by remember(playback.channelKey) { mutableStateOf(true) }
        LaunchedEffect(playback.channelKey, recordingThisChannel) {
            if (recordingThisChannel) {
                recMarkVisible = true
                delay(5000)
                recMarkVisible = false
            }
        }
        AnimatedVisibility(
            visible = recordingThisChannel && recMarkVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            LiveText(
                "● REC",
                modifier = Modifier
                    .padding(top = 24.dp, end = 28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                color = LIVE_RED,
                size = 14.sp,
                weight = FontWeight.Bold
            )
        }
    }

    // Menus over the video are as dark as the play bar (Settings › Play Bar Background).
    androidx.compose.runtime.CompositionLocalProvider(LocalLiveDialogGlass provides settings.panelBackground) {
    when (dialog) {
        PlayerDialog.OPTIONS -> current?.let { ch ->
            val archive = playback.catchupTitle != null
            val canRestart = !archive && viewModel.canWatchFromStart(ch)
            val shifting = shiftStartedAt != null || (ownTimeline && viewModel.playback.ownTimelineNow()?.live == true && viewModel.playback.shiftIsBehind())
            val timeAction = when {
                playingRecording -> stringResource(R.string.iptv_player_stop_watching)
                archive -> stringResource(R.string.iptv_player_back_to_live)
                canRestart -> stringResource(viewModel.restartLabel(ch))
                shifting -> stringResource(R.string.iptv_player_go_live)
                else -> null
            }
            GearPanel(
                startPage = gearStart,
                channelName = if (isVideoPlaying) "" else ch.name,
                qualityOptions = if (videoQualities.isEmpty()) emptyList() else
                    listOf(context.getString(com.nuvio.tv.R.string.mpb_auto) to (playback.videoHeight == videoQualities.first().height)) +
                        videoQualities.map { "${it.height}p" to (playback.videoHeight == it.height) },
                onPickQuality = { i ->
                    (if (i == 0) videoQualities.firstOrNull() else videoQualities.getOrNull(i - 1))?.let { viewModel.playback.switchVideoQuality(it) }
                    dialog = PlayerDialog.NONE
                },
                audioOptions = viewModel.playback.audioTracks(),
                subtitleOptions = viewModel.playback.subtitleTracks(),
                moreSubtitleOptions = viewModel.playback.moreCaptionTracks(),
                subtitleNote = viewModel.playback.captionsNote(),
                onPickAudio = { o -> viewModel.playback.pickAudio(o); dialog = PlayerDialog.NONE },
                audioSyncMs = audioSync[ch.key] ?: 0,
                onAudioSync = { ms -> com.nuvio.tv.livetv.player.ChannelAudioSync.set(ch.key, ms) },
                onPickSubtitle = { o ->
                    viewModel.playback.pickSubtitle(o)
                    captionsOn = viewModel.playback.captionsOn()
                    dialog = PlayerDialog.NONE
                },
                onPickSleep = { minutes ->
                    viewModel.setSleepTimer(minutes)
                    toast = if (minutes == null) context.getString(R.string.iptv_player_sleep_timer_off) else context.getString(R.string.iptv_player_sleep_timer_set, minutes)
                    dialog = PlayerDialog.NONE
                    scope.launch { delay(60); runCatching { rootFocus.requestFocus() } }
                },
                streamInfo = {
                    streamInfoRows(context, viewModel.playback.player, ch, viewModel.pictureShapeOf(ch.key), viewModel.playback.captionsInfo())
                },
                bottom = 168.dp,
                background = settings.panelBackground,
                isFavorite = ch.key in user.favorites,
                recording = recordings.any { it.channelKey == ch.key && it.isRecording },
                audioLabel = viewModel.playback.audioLabel(),
                captionsOn = captionsOn,
                sizeLabel = context.getString(aspectModeOf(settings.aspectMode).labelResId),
                sizeOptions = com.nuvio.tv.ui.screens.player.AspectMode.entries.map {
                    context.getString(it.labelResId) to (it == aspectModeOf(settings.aspectMode))
                },
                onPickSize = { i ->
                    // Remembered for every channel, until you change it again.
                    val mode = com.nuvio.tv.ui.screens.player.AspectMode.entries[i]
                    viewModel.updateSettings { it.copy(aspectMode = mode.name) }
                },
                sleepLabel = sleepAt?.let { stringResource(R.string.home_hero_min_left, ((it - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)) } ?: stringResource(R.string.playback_afr_off),
                timeAction = timeAction,
                hidden = BarPart.hiddenOf(settings.barHidden),
                quickSettings = settings,
                quickGroups = { viewModel.rowGroupOptions() },
                onQuickUpdate = { t -> viewModel.updateSettings(t) },
                backupPlaylists = playlistNamesForBackups,
                backupAddons = { sports.liveStreamAddonNames() },
                onBackground = {
                    viewModel.updateSettings {
                        it.copy(panelBackground = when (it.panelBackground) { "standard" -> "darker"; "darker" -> "solid"; else -> "standard" })
                    }
                },
                onToggle = { part ->
                    viewModel.updateSettings { s ->
                        s.copy(barHidden = BarPart.toggled(s.barHidden, part))
                    }
                },
                onReset = { viewModel.updateSettings { it.copy(barHidden = "") } },
                onRecord = if (archive) null else {
                    {
                        viewModel.toggleRecording(ch) { toast = it }
                    }
                },
                onStartRecording = { stopAt -> viewModel.startRecording(ch, stopAt) { toast = it } },
                showEndStopMs = if (archive) null else viewModel.showEndStopMs(ch),
                onFavorite = { viewModel.toggleFavorite(ch) },
                onTimeAction = {
                    dialog = PlayerDialog.NONE
                    when {
                        playingRecording -> onBack()
                        archive -> viewModel.backToLive(ch)
                        canRestart -> { viewModel.watchFromStart(ch); showBanner() }
                        shifting -> viewModel.playback.goLive()
                    }
                },
                onPrevious = {
                    dialog = PlayerDialog.NONE
                    viewModel.previousChannel()?.let { viewModel.preview(it) }
                },
                bellOnBar = bellInBar,
                bell = liveBell?.let { b -> Triple(stringResource(R.string.mpb_remind), if (b.isMovie) (if (b.on) stringResource(R.string.iptv_player_bell_on_it) else stringResource(R.string.cd_add)) else b.value, b.toggle) },
                onSearch = viewModel.currentProgram(ch.key)
                    ?.let { p ->
                        {
                            dialog = PlayerDialog.NONE
                            viewModel.findInNuvio(p, ch, onTitle = onOpenNuvioTitle) { title ->
                                LiveTvSearchBridge.request(title)
                                onFindInNuvio()
                            }
                        }
                    },
                onReload = { dialog = PlayerDialog.NONE; viewModel.playback.retry() },
                onMultiview = if (archive) null else {
                    { dialog = PlayerDialog.NONE; com.nuvio.tv.livetv.multiview.MultiviewQueue.addAndAnnounce(context, ch.key) }
                },
                onHide = {
                    viewModel.hideChannel(ch)
                    dialog = PlayerDialog.NONE
                    // Hiding the channel already asked first.
                    viewModel.zap(playback.channelKey, 1)?.let { viewModel.preview(it, ask = false) }
                },
                onSettings = { dialog = PlayerDialog.NONE; onOpenSettings() },
                onDismiss = { dialog = PlayerDialog.NONE; scope.launch { delay(60); runCatching { rootFocus.requestFocus() } } }
            )
        } ?: run { dialog = PlayerDialog.NONE }
        PlayerDialog.AUDIO -> TrackDialog(
            title = stringResource(R.string.audio_dialog_title),
            options = viewModel.playback.audioTracks(),
            allowOff = false,
            onPick = { option -> option?.let { viewModel.playback.pickAudio(it) }; dialog = PlayerDialog.NONE },
            onDismiss = { dialog = PlayerDialog.NONE }
        )
        PlayerDialog.SUBTITLES -> TrackDialog(
            title = stringResource(R.string.subtitle_dialog_title),
            options = viewModel.playback.subtitleTracks(),
            allowOff = true,
            more = viewModel.playback.moreCaptionTracks(),
            note = viewModel.playback.captionsNote(),
            onPick = {
                viewModel.playback.pickSubtitle(it)
                captionsOn = viewModel.playback.captionsOn()
                dialog = PlayerDialog.NONE
            },
            onDismiss = { dialog = PlayerDialog.NONE }
        )
        PlayerDialog.STREAM_INFO -> viewModel.channelByKey(playback.channelKey)?.let { current ->
            StreamInfoDialog(
                player = viewModel.playback.player,
                channel = current,
                shape = viewModel.pictureShapeOf(current.key),
                captions = viewModel.playback.captionsInfo(),
                onDismiss = { dialog = PlayerDialog.NONE; scope.launch { delay(60); runCatching { rootFocus.requestFocus() } } }
            )
        }
        PlayerDialog.SLEEP -> SleepTimerDialog(
            onPick = { minutes ->
                viewModel.setSleepTimer(minutes)
                toast = if (minutes == null) context.getString(R.string.iptv_player_sleep_timer_off) else context.getString(R.string.iptv_player_sleep_timer_set, minutes)
                dialog = PlayerDialog.NONE
                scope.launch { delay(60); runCatching { rootFocus.requestFocus() } }
            },
            onDismiss = { dialog = PlayerDialog.NONE }
        )
        // Hidden while a copy's long-press menu is up; it comes back on that copy afterwards.
        PlayerDialog.BACKUPS -> if (!anyBackups) dialog = PlayerDialog.NONE else if (backupMenuFor == null) BackupChannelsDialog(
            viewModel = viewModel,
            anchor = backupsAnchor,
            channels = backups,
            gameTitle = gameBackups?.title.orEmpty(),
            gameChannels = gameBackups?.channels.orEmpty(),
            gameGuide = { ch -> gameBackups?.guideFor(context, ch,
                programs[ch.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }, now, settings.use24HourClock) },
            playingKey = playback.channelKey,
            startKey = backupMenuLastKey,
            onLongPress = { ch -> if (ch.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID) { backupMenuFor = ch; backupMenuLastKey = ch.key } },
            settings = settings,
            playlistNames = playlistNamesForBackups,
            nowTitle = { key -> programs[key]?.firstOrNull { now >= it.startMs && now < it.stopMs }?.title },
            onPick = { ch ->
                if (keepBackupsOpen(ch)) return@BackupChannelsDialog
                dialog = PlayerDialog.NONE
                backupMenuLastKey = null
                if (ch.key != playback.channelKey) {
                    closeFull()
                    playBackup(ch)
                    showBanner()
                }
                scope.launch { delay(60); runCatching { rootFocus.requestFocus() } }
            },
            onDismiss = { dialog = PlayerDialog.NONE; backupMenuLastKey = null; scope.launch { delay(60); runCatching { rootFocus.requestFocus() } } }
        )
        PlayerDialog.SCREEN_SIZE -> ScreenSizeDialog(
            selected = aspectModeOf(settings.aspectMode),
            label = { context.getString(it.labelResId) },
            onPick = { mode ->
                // Remembered for every channel, until you change it again.
                viewModel.updateSettings { it.copy(aspectMode = mode.name) }
                toast = context.getString(R.string.iptv_player_screen_size_set, context.getString(mode.labelResId))
                dialog = PlayerDialog.NONE
                scope.launch { delay(60); runCatching { rootFocus.requestFocus() } }
            },
            onDismiss = { dialog = PlayerDialog.NONE }
        )
        PlayerDialog.BACKUP_FLYOUT -> if (!anyBackups) dialog = PlayerDialog.NONE
        PlayerDialog.NONE -> Unit
    }
    if (backupOrderOpen) BackupOrderFromPlayer(onDismiss = { backupOrderOpen = false; backupsTick++ })
    // Holding OK on a copy in either backups list: its options (record, favorites, rename…).
    backupMenuFor?.let { ch ->
        val closeAll = {
            backupMenuFor = null
            backupMenuLastKey = null
            dialog = PlayerDialog.NONE
            scope.launch { delay(60); runCatching { rootFocus.requestFocus() } }
            Unit
        }
        BackupChannelMenu(
            channel = ch,
            viewModel = viewModel,
            playing = ch.key == playback.channelKey,
            onSwitch = {
                val fromBar = dialog == PlayerDialog.BACKUPS || backupsFromBar
                closeAll()
                if (ch.key != playback.channelKey) {
                    if (fromBar) closeFull()
                    // As OK on the same row does: still this station's backup, not a channel change.
                    playBackup(ch)
                    showBanner()
                }
            },
            onRestarted = { closeAll(); showBanner() },
            // Back to the list it came from (names or numbers may have changed).
            onDismiss = { backupMenuFor = null; backupsTick++ }
        )
    }
    }
    }
}

/** Channel Order over the player (the Modern Backups list's Edit order pill). */
@Composable
private fun BackupOrderFromPlayer(onDismiss: () -> Unit) {
    val vm: LiveTvSettingsViewModel = hiltViewModel()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    com.nuvio.tv.ui.screens.settings.BackupOrderDialog(
        settings = settings, playlists = playlists,
        addonNames = { vm.liveStreamAddonNames() },
        groupNames = vm::groupNames,
        onUpdate = vm::update,
        onDismiss = onDismiss
    )
}

@Composable
private fun TrackDialog(
    title: String,
    options: List<LiveTrackOption>,
    allowOff: Boolean,
    /** Extra caption tracks, behind "More caption tracks" (hidden when there are none). */
    more: List<LiveTrackOption> = emptyList(),
    /** Shown above the list when it has nothing to pick ("No captions on this channel"). */
    note: String? = null,
    onPick: (LiveTrackOption?) -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    // Opened already when one of the extra tracks is the one on.
    var showMore by remember { mutableStateOf(more.any { it.selected }) }
    LiveDialog(onDismiss = onDismiss, width = 480.dp) {
        LiveText(title, size = 20.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        if (options.isEmpty() && !allowOff) {
            LiveText(stringResource(R.string.iptv_gear_no_tracks), color = NuvioTheme.colors.TextSecondary)
        }
        note?.let {
            LiveText(it, color = NuvioTheme.colors.TextSecondary)
            Spacer(Modifier.height(8.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (allowOff) {
                item {
                    LiveFocusRow(modifier = Modifier.fillMaxWidth().focusRequester(first), onClick = { onPick(null) }) { f ->
                        LiveText(stringResource(R.string.playback_afr_off), color = focusedTextColor(f))
                    }
                }
            }
            items(options) { o ->
                val isFirst = !allowOff && o == options.first()
                LiveFocusRow(
                    modifier = Modifier.fillMaxWidth().then(if (isFirst) Modifier.focusRequester(first) else Modifier),
                    selected = o.selected,
                    onClick = { onPick(o) }
                ) { f ->
                    LiveText((if (o.selected) "✓  " else "") + o.label, color = if (o.selected && !f) NuvioTheme.colors.OnSecondary else focusedTextColor(f))
                }
            }
            if (more.isNotEmpty()) {
                item {
                    LiveFocusRow(modifier = Modifier.fillMaxWidth(), onClick = { showMore = !showMore }) { f ->
                        LiveText(
                            (if (showMore) "▾  " else "▸  ") + stringResource(R.string.iptv_gear_more_caption_tracks),
                            color = focusedTextColor(f).copy(alpha = 0.85f)
                        )
                    }
                }
                if (showMore) {
                    items(more) { o ->
                        LiveFocusRow(
                            modifier = Modifier.fillMaxWidth().padding(start = 18.dp),
                            selected = o.selected,
                            onClick = { onPick(o) }
                        ) { f ->
                            LiveText((if (o.selected) "✓  " else "") + o.label, color = if (o.selected && !f) NuvioTheme.colors.OnSecondary else focusedTextColor(f))
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

/**
 * The bar's backup button: this channel's other copies (same name, any quality, any playlist,
 * hidden ones too). The one playing is marked; OK on another switches to it; holding OK opens
 * that copy's options ([onLongPress]). [focusKey] is the copy highlighted on opening, if set.
 */
@Composable
private fun BackupChannelsDialog(
    viewModel: LiveTvViewModel,
    channels: List<LiveChannel>,
    playingKey: String?,
    gameTitle: String = "",
    gameChannels: List<LiveChannel> = emptyList(),
    /** What a game channel's guide says about the game, for its line. */
    gameGuide: (LiveChannel) -> com.nuvio.tv.livetv.sports.GuideLine? = { null },
    nowTitle: (String) -> String?,
    onPick: (LiveChannel) -> Unit,
    onDismiss: () -> Unit,
    anchor: androidx.compose.ui.geometry.Rect? = null,
    onLongPress: (LiveChannel) -> Unit = {},
    startKey: String? = null,
    showGroup: Boolean = true,
    settings: com.nuvio.tv.livetv.model.LiveTvSettings,
    playlistNames: Map<String, String>
) {
    val first = remember { FocusRequester() }
    val colors = NuvioTheme.colors
    // A game's other channels and this channel's copies together, under the headings chosen in
    // Channel Order (playlist / add-on, quality or none).
    val checks = if (settings.groupDuplicateChannels) stationChecks(viewModel, playingKey, channels, showResults = true) else emptyMap()
    val copies = channels
    val countries = remember(copies) { viewModel.copyCountries(copies) }
    val sections = rememberBackupSections(copies, gameChannels, settings, playlistNames, countries)
    val all = remember(sections) { sections.flatMap { it.channels } }
    val guideList = androidx.compose.foundation.lazy.rememberLazyListState()
    val guideBlock by remember(guideList) { androidx.compose.runtime.derivedStateOf { guideList.firstVisibleItemIndex / 8 } }
    val time by viewModel.now.collectAsStateWithLifecycle()
    ChannelGuideWindow(viewModel, all, guideBlock * 8, time, settings.epgOffsetMinutes)
    val headed = sections.any { it.title.isNotBlank() }
    val gameKeys = remember(gameChannels) { gameChannels.mapTo(HashSet()) { it.key } }
    val sameKeys = remember(copies, gameChannels, playingKey) { sameChannelKeys(copies, gameChannels, playingKey) }
    val firstOfSection = remember(sections) {
        var i = 0
        sections.associate { sec -> (i to sec).also { i += sec.channels.size } }
    }
    val focusKey = startKey?.takeIf { k -> all.any { it.key == k } }
        ?: all.firstOrNull { it.key != playingKey }?.key ?: all.first().key
    // A small flyout above the button (a centered panel if the button's spot isn't known yet).
    LiveDialog(onDismiss = onDismiss, width = 260.dp, anchor = anchor, minWidth = 240.dp, corner = 12.dp, pad = 10.dp) {
        LiveText(stringResource(R.string.iptv_player_backups), size = 13.sp, weight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
        if (gameTitle.isNotBlank() && gameChannels.isNotEmpty()) LiveText(
            androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_also_showing, gameTitle),
            size = 10.sp, color = colors.TextSecondary, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(6.dp))
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 190.dp),
            state = guideList,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(all.size, key = { all[it].key }) { i ->
                Column(Modifier.fillMaxWidth()) {
                    if (headed) firstOfSection[i]?.let { sec -> BackupsHeading(sec.title, sec.addon, sec.channels.size) }
                    val ch = all[i]
                    val guide = if (ch.key in gameKeys) gameGuide(ch) else null
                    val playing = ch.key == playingKey
                    LiveFocusRow(
                        modifier = Modifier.fillMaxWidth().then(if (ch.key == focusKey) Modifier.focusRequester(first) else Modifier),
                        selected = playing,
                        onClick = { onPick(ch) },
                        onLongClick = { onLongPress(ch) },
                        horizontalPadding = 10.dp,
                        verticalPadding = 6.dp
                    ) { f ->
                        Column(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LiveText(ch.name, size = 12.sp, color = focusedTextColor(f), weight = FontWeight.Bold, maxLines = 1, keepEnd = true, modifier = Modifier.weight(1f))
                                backupQuality(ch.name)?.let { q ->
                                    Spacer(Modifier.width(6.dp))
                                    LiveText(q, size = 9.sp, weight = FontWeight.Bold, color = focusedTextColor(f))
                                }
                                if (playing) {
                                    Spacer(Modifier.width(6.dp))
                                    LiveText(stringResource(R.string.livetv_backups_watching), size = 9.sp, color = focusedTextColor(f))
                                }
                                if (ch.key in sameKeys) {
                                    Spacer(Modifier.width(6.dp))
                                    LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_same_channel), size = 9.sp, color = focusedTextColor(f))
                                }
                            }
                            // A game channel: what its guide says about the game, coloured.
                            checks[ch.key]?.let { com.nuvio.tv.livetv.sports.probe.SportsProbeStatusLine(it, System.currentTimeMillis()) }
                            if (guide != null) {
                                val gc = if (f) focusedTextColor(f) else com.nuvio.tv.livetv.sports.guideColor(guide.kind, colors.Secondary)
                                LiveText("● " + guide.text, size = 9.sp, color = gc, weight = FontWeight.Bold, maxLines = 1)
                            }
                            // Only the highlighted copy shows where it comes from and what's on.
                            if (f) {
                                val line = listOf(ch.sourceName, ch.group.takeIf { showGroup }.orEmpty(), nowTitle(ch.key)?.let { stringResource(R.string.livetv_backups_now, it) }.orEmpty())
                                    .filter { it.isNotBlank() }.joinToString(" · ")
                                if (line.isNotBlank()) LiveText(line, size = 9.sp, color = focusedTextColor(f), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

/** A heading in the bar's backups list: a playlist, an add-on ([addon]) or a quality, and how many. */
@Composable
private fun BackupsHeading(text: String, addon: Boolean, count: Int) {
    val dim = NuvioTheme.colors.TextSecondary
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            LiveText(text.uppercase(), size = 10.sp, weight = FontWeight.SemiBold, color = dim, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
            if (addon) {
                Spacer(Modifier.width(5.dp))
                LiveText(
                    androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_addon_tag), size = 8.sp, weight = FontWeight.Bold, color = dim,
                    modifier = Modifier.border(1.dp, dim.copy(alpha = 0.4f), androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).padding(horizontal = 4.dp)
                )
            }
        }
        LiveText("$count", size = 10.sp, color = dim)
    }
}

/** Picture size, with the same choices as Nuvio's movie player (Fit, Crop, Stretch, Cinema Zoom, …). */
@Composable
private fun ScreenSizeDialog(
    selected: com.nuvio.tv.ui.screens.player.AspectMode,
    label: (com.nuvio.tv.ui.screens.player.AspectMode) -> String,
    onPick: (com.nuvio.tv.ui.screens.player.AspectMode) -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 420.dp) {
        LiveText(stringResource(R.string.iptv_gear_screen_size), size = 20.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            com.nuvio.tv.ui.screens.player.AspectMode.entries.forEach { mode ->
                val isSelected = mode == selected
                LiveFocusRow(
                    modifier = Modifier.fillMaxWidth().then(if (isSelected) Modifier.focusRequester(first) else Modifier),
                    selected = isSelected,
                    onClick = { onPick(mode) }
                ) { f ->
                    LiveText((if (isSelected) "✓  " else "") + label(mode), color = focusedTextColor(f))
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Resolution, frame rate, codecs and bitrate of what's playing. */
@Composable
private fun StreamInfoDialog(
    player: androidx.media3.common.Player?,
    channel: LiveChannel,
    shape: com.nuvio.tv.livetv.player.PictureShape = com.nuvio.tv.livetv.player.PictureShape.AUTO,
    captions: String? = null,
    onDismiss: () -> Unit
) {
    val rows = streamInfoRows(androidx.compose.ui.platform.LocalContext.current, player, channel, shape, captions)
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 520.dp) {
        LiveText(stringResource(R.string.cd_stream_info), size = 20.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        rows.forEach { (k, value) ->
            Row(modifier = Modifier.padding(vertical = 3.dp)) {
                LiveText(k, color = NuvioTheme.colors.TextSecondary, size = 14.sp, modifier = Modifier.width(130.dp))
                LiveText(value, size = 14.sp, maxLines = 2, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        MenuItem(stringResource(R.string.action_close), Modifier.focusRequester(first), onDismiss)
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

private fun streamInfoRows(
    context: Context,
    player: androidx.media3.common.Player?,
    channel: LiveChannel,
    shape: com.nuvio.tv.livetv.player.PictureShape,
    captions: String?
): List<Pair<String, String>> {
    val exo = player as? androidx.media3.exoplayer.ExoPlayer
    val v = exo?.videoFormat
    val a = exo?.audioFormat
    return buildList {
        add(context.getString(R.string.iptv_manual_recording_channel) to "${channel.number}  ${channel.name}")
        v?.let { f ->
            if (f.width > 0) add(context.getString(R.string.stream_info_resolution) to "${f.width} × ${f.height}" + qualityName(f.height)?.let { "  ($it)" }.orEmpty())
            val size = exo?.videoSize ?: androidx.media3.common.VideoSize.UNKNOWN
            val par = if (size.width > 0) size.pixelWidthHeightRatio else f.pixelWidthHeightRatio
            val w = if (size.width > 0) size.width else f.width
            val h = if (size.height > 0) size.height else f.height
            com.nuvio.tv.livetv.player.LivePictureShape.aspect(w, h, par, shape)?.let { aspect ->
                val pic = com.nuvio.tv.livetv.player.LivePictureShape
                val note = when {
                    pic.ignoresFlag(w, par, shape) -> context.getString(R.string.iptv_player_shape_ignored, pic.ratioText(w * par / h))
                    pic.hasFlag(par) -> context.getString(R.string.iptv_player_shape_stream)
                    else -> ""
                }
                add(context.getString(R.string.iptv_player_shape) to "${pic.ratioText(aspect)}$note")
            }
            if (f.frameRate > 0f) add(context.getString(R.string.iptv_player_frame_rate) to "%.2f fps".format(f.frameRate).replace(".00", ""))
            add(context.getString(R.string.video_section) to listOfNotNull(f.sampleMimeType?.substringAfter('/'), f.codecs).joinToString(" · ").ifBlank { context.getString(R.string.type_unknown) })
            val br = if (f.bitrate > 0) f.bitrate else f.averageBitrate
            if (br > 0) add(context.getString(R.string.iptv_player_video_bitrate) to "%.1f Mbps".format(br / 1_000_000f))
        } ?: add(context.getString(R.string.video_section) to context.getString(R.string.iptv_player_not_known_yet))
        a?.let { f ->
            add(
                context.getString(R.string.audio_section) to listOfNotNull(
                    f.sampleMimeType?.substringAfter('/'),
                    f.channelCount.takeIf { it > 0 }?.let { c -> when (c) { 1 -> context.getString(R.string.iptv_player_mono); 2 -> context.getString(R.string.iptv_player_stereo); 6 -> "5.1"; 8 -> "7.1"; else -> context.getString(R.string.iptv_player_channel_count, c) } },
                    f.sampleRate.takeIf { it > 0 }?.let { r -> "${r / 1000} kHz" },
                    f.language
                ).joinToString(" · ")
            )
        }
        captions?.let { add(context.getString(R.string.iptv_player_captions) to it) }
        exo?.let { p -> add(context.getString(R.string.iptv_player_buffered) to "${p.totalBufferedDuration / 1000} s") }
        add(context.getString(R.string.stream_info_source) to (runCatching { android.net.Uri.parse(channel.url).host }.getOrNull() ?: "—"))
    }
}

private fun qualityName(height: Int): String? = when {
    height >= 1800 -> "4K"
    height >= 1000 -> "Full HD"
    height >= 700 -> "HD"
    height > 0 -> "SD"
    else -> null
}

@Composable
private fun SleepTimerDialog(onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 380.dp) {
        LiveText(stringResource(R.string.iptv_gear_sleep_timer), size = 20.sp, weight = FontWeight.Bold)
        LiveText(stringResource(R.string.iptv_gear_sleep_hint), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MenuItem(stringResource(R.string.playback_afr_off), Modifier.focusRequester(first)) { onPick(null) }
            listOf(15, 30, 45, 60, 90, 120).forEach { m ->
                MenuItem(if (m < 60) stringResource(R.string.iptv_gear_sleep_minutes, m) else if (m == 60) stringResource(R.string.iptv_gear_sleep_one_hour) else stringResource(R.string.iptv_gear_sleep_hours, (m / 60.0).toString().replace(".0", ""))) { onPick(m) }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

/**
 * Match frame rate: while the player is on screen, asks the TV for a display mode whose refresh
 * rate fits the video (24 → 24 Hz, 25 → 50 Hz, 30 → 60 Hz…). [restore] ("On start/stop"): puts
 * the original mode back when the player closes; otherwise ("On start") the TV stays switched.
 */
@Composable
private fun MatchFrameRate(
    enabled: Boolean,
    fps: Float,
    restore: Boolean,
    channelKey: String? = null,
    diagnostics: () -> String = { "" },
    pause: () -> Boolean = { false },
    resume: (Boolean) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = remember(context) {
        var c: android.content.Context? = context
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        c as? android.app.Activity
    } ?: return
    val originalMode = remember { activity.window.attributes.preferredDisplayModeId }
    val restoreNow = androidx.compose.runtime.rememberUpdatedState(restore)
    DisposableEffect(Unit) {
        onDispose {
            if (!restoreNow.value) return@onDispose
            val attrs = activity.window.attributes
            if (attrs.preferredDisplayModeId != originalMode) {
                attrs.preferredDisplayModeId = originalMode
                activity.window.attributes = attrs
            }
        }
    }
    // Say why nothing happened, so the Start-Up Report shows which part is missing.
    val fpsNow = androidx.compose.runtime.rememberUpdatedState(fps)
    val diagnosticsNow = androidx.compose.runtime.rememberUpdatedState(diagnostics)
    LaunchedEffect(enabled, channelKey) {
        if (!enabled) return@LaunchedEffect
        delay(20_000)
        if (fpsNow.value <= 0f) com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Match frame rate: still waiting for usable frame timing; will retry while playing (" + diagnosticsNow.value() + ")"
        )
    }
    // The per-channel stabilizer has already normalized and confirmed the rate.
    val target = fps
    LaunchedEffect(enabled, target, channelKey) {
        if (!enabled || target <= 0f) return@LaunchedEffect
        val fps = target
        // The window's own display (what the switch applies to).
        @Suppress("DEPRECATION")
        val display = activity.window?.decorView?.display ?: activity.windowManager.defaultDisplay ?: return@LaunchedEffect
        val current = display.mode
        val candidates = display.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }
        // The refresh rates that show every frame for the same time: a whole multiple of the
        // frame rate (25 fps: 25, 50, 75 Hz; 29.97 fps: 59.94 Hz). Close enough counts, but an
        // exact match wins (59.94 over 60 Hz for 29.97 fps, which otherwise skips a frame every
        // 16 seconds). Of those, the highest up to 60 Hz: sports at 25 fps are usually
        // interlaced and move 50 times a second, so 25 Hz stuttered where 50 Hz is smooth.
        fun error(refresh: Float): Float = (1..4).minOf { k -> kotlin.math.abs(refresh - fps * k) }
        val fitting = candidates.filter { error(it.refreshRate) <= 0.6f }
        val best = fitting.sortedWith(
            compareBy<android.view.Display.Mode>(
                { if (error(it.refreshRate) < 0.02f) 0 else 1 },
                { if (it.refreshRate <= 61f) 0 else 1 },
                { -it.refreshRate }
            )
        ).firstOrNull()
        if (best == null) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Match frame rate: video %.3f fps, but at %dx%d this box only offers ".format(fps, current.physicalWidth, current.physicalHeight) +
                    candidates.map { it.refreshRate }.distinct().sorted().joinToString(", ") { "%.2f Hz".format(it) } +
                    " (other resolutions: " + display.supportedModes.size + " modes in all)"
            )
            return@LaunchedEffect
        }
        if (best.modeId == current.modeId) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Match frame rate: video %.3f fps, display already at %.3f Hz".format(fps, current.refreshRate))
            return@LaunchedEffect
        }
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Match frame rate: video %.3f fps, display %.3f Hz → %.3f Hz".format(fps, current.refreshRate, best.refreshRate)
        )
        // Paused while the TV switches, then on again once it has (or after a few seconds).
        val wasPlaying = pause()
        fun ask() {
            val attrs = activity.window.attributes
            attrs.preferredDisplayModeId = best.modeId
            activity.window.attributes = attrs
        }
        fun now(): android.view.Display.Mode? = activity.window?.decorView?.display?.mode
        try {
            ask()
            var switched = false
            var stable = 0
            for (i in 0 until 40) {
                delay(100)
                if (now()?.let { it.modeId == best.modeId || kotlin.math.abs(it.refreshRate - best.refreshRate) < 0.05f } == true) {
                    if (++stable >= 3) { switched = true; break }
                } else stable = 0
            }
            if (!switched) {
                // Asked once more: some boxes miss a request made while the picture is busy.
                ask()
                for (i in 0 until 30) {
                    delay(100)
                    if (now()?.modeId == best.modeId) { switched = true; break }
                }
            }
            if (!switched) {
                val after = now()
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                    "Match frame rate: asked for %.3f Hz but the display stayed at %.3f Hz (the box didn't switch: check its own display settings, e.g. Match content frame rate)".format(best.refreshRate, after?.refreshRate ?: 0f)
                )
            }
        } finally {
            resume(wasPlaying)
        }
    }
}

/** The Channel Row's Games list (only while the channel is showing a game). */
private const val GAMES_ROW = "sports:games"
