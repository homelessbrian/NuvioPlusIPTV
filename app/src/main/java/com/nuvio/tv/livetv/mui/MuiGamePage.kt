@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.ChannelNameTags
import com.nuvio.tv.livetv.sports.ChannelRegions
import com.nuvio.tv.livetv.sports.GameExtras
import com.nuvio.tv.livetv.sports.GameMoment
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.GuideKind
import com.nuvio.tv.livetv.sports.MatchIncidentKind
import com.nuvio.tv.livetv.sports.MatchReason
import com.nuvio.tv.livetv.sports.MomentKind
import com.nuvio.tv.livetv.sports.Side
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.GameSourceChoice
import com.nuvio.tv.livetv.sports.GameSourceFilter
import com.nuvio.tv.livetv.sports.SportsAddonSource
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsLaunch
import com.nuvio.tv.livetv.sports.SportsLive
import com.nuvio.tv.livetv.sports.SportsMatchMarks
import com.nuvio.tv.livetv.sports.SportsMatcher
import com.nuvio.tv.livetv.sports.SportsVideos
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.sports.SportsWindow
import com.nuvio.tv.livetv.sports.effectiveSourceFilter
import com.nuvio.tv.livetv.sports.filterBySource
import com.nuvio.tv.livetv.sports.hasMixedSources
import com.nuvio.tv.livetv.sports.Standings
import com.nuvio.tv.livetv.sports.StandingsRow
import com.nuvio.tv.livetv.sports.TeamInfo
import com.nuvio.tv.livetv.sports.VideoKind
import com.nuvio.tv.livetv.sports.FixChannelDialog
import com.nuvio.tv.livetv.sports.cornerStatus
import com.nuvio.tv.livetv.sports.displayStatus
import com.nuvio.tv.livetv.sports.guideColor
import com.nuvio.tv.livetv.sports.guideLine
import com.nuvio.tv.livetv.sports.isRecording
import com.nuvio.tv.livetv.sports.periodHeading
import com.nuvio.tv.livetv.sports.periodsAddUp
import com.nuvio.tv.livetv.sports.rememberGameExtras
import com.nuvio.tv.livetv.sports.rememberScoringPlays
import com.nuvio.tv.livetv.sports.replayName
import com.nuvio.tv.livetv.sports.startLabel
import com.nuvio.tv.livetv.sports.scoreText
import com.nuvio.tv.livetv.sports.teamColor
import com.nuvio.tv.livetv.sports.withExtraMoments
import com.nuvio.tv.livetv.sports.probe.SportsProbeResult
import com.nuvio.tv.livetv.sports.probe.SportsProbeStatus
import com.nuvio.tv.livetv.sports.probe.bestChannelKey
import com.nuvio.tv.livetv.sports.probe.checkSummary
import com.nuvio.tv.livetv.sports.probe.needsRecheck
import com.nuvio.tv.livetv.sports.probe.probeDetailText
import com.nuvio.tv.livetv.sports.probe.sportsGameChannelRows
import com.nuvio.tv.livetv.sports.probe.sportsRowQuality
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.livetv.ui.keptTogether
import com.nuvio.tv.ui.screens.settings.BackupOrderDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.nuvio.tv.ui.util.tryRequestFocus

/*
 * The Modern Interface's game page (boards 1, 2, 3 and 20): a sheet on the right with the game at
 * the top, its buttons, and tabs under it — Channels (Replays once it's over), Overview, Form,
 * Table and Info, plus Players and Win Chance when the game has them. Everything the classic game
 * page does is here: stream checks and Recheck, Channel Order, channel regions, reminders and
 * auto-switch, score alerts, pinned scores, recording, following, Fix channel, replays and
 * highlights, the Nuvio Live Sports suggestion. It reads the same data (SportsViewModel).
 */

private const val TAB_CHANNELS = "channels"
private const val TAB_REPLAYS = "replays"
private const val TAB_OVERVIEW = "overview"
private const val TAB_FORM = "form"
private const val TAB_TABLE = "table"
private const val TAB_INFO = "info"
private const val TAB_PLAYERS = "players"
private const val TAB_CHANCE = "chance"

/** The icon beside each tab's name on the game page. */
private fun gameTabIcon(key: String): ImageVector = when (key) {
    TAB_CHANNELS -> Icons.Filled.LiveTv
    TAB_REPLAYS -> Icons.Filled.History
    TAB_OVERVIEW -> Icons.Filled.Dashboard
    TAB_FORM -> Icons.Filled.Timeline
    TAB_TABLE -> Icons.Filled.Leaderboard
    TAB_INFO -> Icons.Filled.Info
    TAB_PLAYERS -> Icons.Filled.EmojiEvents
    TAB_CHANCE -> Icons.Filled.Percent
    else -> Icons.Filled.Info
}

/**
 * The game's buttons (Record, Score alerts, Pin score, Follow…): round icons that only show their name while the
 * remote is on them, like overlay mode's buttons, so the row stays small. On ones are filled with the theme colour.
 */
@Composable
@Suppress("UNUSED_PARAMETER")
private fun GameAction(
    text: String,
    selected: Boolean,
    off: Color = Mui.Raised,
    height: Dp = 46.dp,
    vector: ImageVector,
    tint: Color? = null,
    requester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    MuiActionRound(vector, text, requester = requester, tint = tint, size = height, selected = selected, onClick = onClick)
}

/** Board 1: the sheet takes 780 of 1280 px. */
private val SHEET_W = 730.dp

@Composable
internal fun MuiGamePage(
    vm: SportsViewModel,
    ev: SportsEvent,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    onClose: () -> Unit,
    onWatch: (ChannelMatch) -> Unit,
    /** The game's catch-up is handed over ([SportsViewModel.watchFromStart]): Live TV only has to open and start it. */
    onOpenCatchup: () -> Unit,
    onWatchHighlight: (ChannelMatch) -> Unit,
    /** A finished game's recording, played full screen. */
    onPlayRecording: (String) -> Unit,
    /** Add-ons (the Nuvio Live Sports suggestion). */
    onOpenAddons: () -> Unit,
    /** Back from watching this replay or highlight (its channel key): the highlight goes back on it. */
    backReplay: String? = null,
    /** A finished game still on air (overtime, coverage running on): a channel picked from "Watch live channel". */
    onWatchChannel: (com.nuvio.tv.livetv.model.LiveChannel) -> Unit = {},
    /** Full screen on what the video window already plays. */
    onFullScreen: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val matchesAll by vm.matches.collectAsStateWithLifecycle()
    val matching by vm.matching.collectAsStateWithLifecycle()
    val vod by vm.repo.vodMatches.collectAsStateWithLifecycle()
    val vids by vm.repo.videoMatches.collectAsStateWithLifecycle()
    val vodAddonsAll by vm.repo.vodAddons.collectAsStateWithLifecycle()
    val suggestNuvioSports by vm.repo.suggestNuvioSports.collectAsStateWithLifecycle()
    val follows by vm.follows.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val window by vm.sportsWindow.collectAsStateWithLifecycle()
    val playingKey = window?.key
    val onAir by vm.onAir.collectAsStateWithLifecycle()
    // Board 33: the video window beside the score (Sports settings › video window, as on the classic page). OK on a
    // channel plays it there; OK again on the channel playing goes full screen.
    val windowInUse = window != null
    val hasChannels by vm.hasChannels.collectAsStateWithLifecycle()
    val channelChecks by vm.channelChecks.collectAsStateWithLifecycle()
    val checksPaused by vm.probeBlockedByPlayback.collectAsStateWithLifecycle()
    val rechecking by vm.recheckingChannels.collectAsStateWithLifecycle()
    val channelSort by vm.repo.channelOrder.collectAsStateWithLifecycle()
    val liveSettings by vm.liveSettings.collectAsStateWithLifecycle(initialValue = null)
    val playlists by vm.playlists.collectAsStateWithLifecycle(initialValue = null)
    val recorded by vm.recorded.collectAsStateWithLifecycle()

    // Again when it finishes, so its replays and highlights are looked for.
    DisposableEffect(ev.id, ev.state == GameState.POST) {
        vm.repo.openGame(ev)
        onDispose { vm.repo.closeGame(ev.id) }
    }
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val two = sides.size == 2
    val finished = ev.state == GameState.POST
    val showScore = ev.hasScore && !hideScores
    val extras = rememberGameExtras(ev, vm)
    val plays = rememberScoringPlays(ev, hideScores, vm)
    val st by produceState<Standings?>(null, league?.id) {
        value = league?.takeIf { vm.repo.mayHaveTable(it) }?.let { runCatching { vm.repo.standings(it.id) }.getOrNull() }
    }

    // ---- the game's channels: the classic page's order, checks and regions
    val matches = matchesAll[ev.id].orEmpty()
    val ownChannels = remember(matches) { matches.filter { it.channel.sourceId != SportsAddonSource.SOURCE_ID } }
    // All / IPTV / Add-ons, when the game has both: applied before anything else is worked out from the list.
    var sourceFilter by remember(ev.id) { mutableStateOf(GameSourceChoice.open(ev.id, vm.profile.value)) }
    val showSourceFilter = remember(matches) { matches.hasMixedSources() }
    val activeSourceFilter = remember(matches, sourceFilter) { matches.effectiveSourceFilter(sourceFilter) }
    val sourceMatches = remember(matches, activeSourceFilter) { matches.filterBySource(activeSourceFilter) }
    fun pickSource(choice: GameSourceFilter) {
        GameSourceChoice.set(ev.id, choice, vm.profile.value)
        sourceFilter = choice
    }
    val regionChoice = settings.channelRegion
    var otherRegions by remember(ev.id, regionChoice) { mutableStateOf(false) }
    val regionCodes = remember(sourceMatches) { sourceMatches.map { SportsMatcher.channelRegionCode(it.channel) } }
    val inRegion = if (regionChoice.isBlank()) sourceMatches else sourceMatches.filterIndexed { i, m ->
        m.score >= 150 || m.channel.sourceId == SportsAddonSource.SOURCE_ID || playingKey == m.channel.key || ChannelRegions.includes(regionCodes[i], regionChoice)
    }
    val noneInRegion = regionChoice.isNotBlank() && sourceMatches.isNotEmpty() && inRegion.isEmpty()
    val shown = if (regionChoice.isBlank() || otherRegions || noneInRegion) sourceMatches else inRegion
    val elsewhere = remember(sourceMatches, inRegion) {
        if (inRegion === sourceMatches) 0 else {
            val keep = inRegion.mapTo(HashSet()) { it.channel.key }
            SportsMatcher.groupCopies(sourceMatches.filter { it.channel.key !in keep }).size
        }
    }
    val shownRows = remember(shown, playingKey, channelSort.enabled) {
        if (channelSort.enabled) shown.map { listOf(it) } else SportsMatcher.groupCopies(shown, playingKey)
    }
    var manuallyChecked by remember(ev.id) { mutableStateOf(false) }
    val showChecks = settings.autoCheckChannels || manuallyChecked
    val displayRows = remember(shownRows, showChecks, settings.bestChannelFirst, channelChecks, channelSort) {
        sportsGameChannelRows(shownRows, channelChecks, showChecks, settings.bestChannelFirst, channelSort)
    }
    val bestKey = remember(displayRows, channelChecks, showChecks) { bestChannelKey(displayRows.map { it[0] }, channelChecks, showChecks) }
    val probeChannels = remember(shownRows) { shownRows.flatten().map { it.channel }.distinctBy { it.key } }
    val latestProbe = androidx.compose.runtime.rememberUpdatedState(probeChannels)
    // The stream checks run while the page is open and on screen (as on the classic page).
    DisposableEffect(lifecycleOwner, ev.id, settings.autoCheckChannels, finished) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (!finished) vm.openChannelChecks(ev.id, latestProbe.value, settings.autoCheckChannels)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> vm.closeChannelChecks(ev.id)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); vm.closeChannelChecks(ev.id) }
    }
    LaunchedEffect(ev.id, probeChannels, settings.autoCheckChannels, finished) {
        if (!finished && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            vm.openChannelChecks(ev.id, probeChannels, settings.autoCheckChannels)
        }
    }
    val canRecheck = probeChannels.isNotEmpty() && !finished && !rechecking && probeChannels.any { channelChecks[it.key].needsRecheck() }
    // What each channel's guide says now, checked every minute.
    var guideNow by remember(ev.id) { mutableStateOf<Map<String, EpgProgram?>>(emptyMap()) }
    val guideKeys = remember(matches) { ownChannels.map { it.channel.key }.distinct() }
    LaunchedEffect(ev.id, guideKeys, now / 60_000L) {
        if (finished || guideKeys.isEmpty()) return@LaunchedEffect
        guideNow = runCatching { vm.repo.nowAndNext(guideKeys).mapValues { it.value.first } }.getOrDefault(guideNow)
    }

    // ---- a finished game: catch-up, replays and highlights, your recording
    val replays = remember(vod[ev.id], vids[ev.id], settings.showHighlights, settings.showCondensed) {
        SportsVideos.merge(vod[ev.id].orEmpty(), vids[ev.id].orEmpty(), settings.showHighlights, settings.showCondensed)
    }
    val catchups = remember(ownChannels, finished) { if (finished) ownChannels.filter { it.catchup }.take(3) else emptyList() }
    val recording = remember(recorded, ev.id, finished) { if (finished) vm.recordingFor(ev, recorded) else null }
    val replayCount = catchups.size + replays.size + (if (recording != null) 1 else 0)

    // ---- tabs
    val x = extras
    val overviewHas = remember(x, plays, ev, hideScores) { overviewHasContent(ev, x, plays, hideScores, sides) }
    val tableRows = remember(st, ev.id) { st?.let { tableFor(it, sides) } }
    val tabs = buildList {
        add((if (finished) TAB_REPLAYS else TAB_CHANNELS) to (if (finished) stringResource(R.string.msp_tab_replays) else stringResource(R.string.mpb_channels)))
        if (overviewHas) add(TAB_OVERVIEW to stringResource(R.string.iptv_sports_overview))
        if (!hideScores && x != null && (x.form.isNotEmpty() || x.meetings.isNotEmpty()) || (!hideScores && x?.form.isNullOrEmpty() && tableRows?.formOf?.isNotEmpty() == true))
            add(TAB_FORM to stringResource(R.string.iptv_sports_tab_form))
        if (!hideScores && (tableRows != null || x?.table?.isNotEmpty() == true)) add(TAB_TABLE to stringResource(R.string.iptv_sports_tab_table))
        add(TAB_INFO to stringResource(R.string.msp_tab_info))
        if (!hideScores && x != null && x.performers.isNotEmpty()) add(TAB_PLAYERS to stringResource(R.string.iptv_sports_tab_top_players))
        if (!hideScores && x != null && (x.winHistory.size >= 2 || x.hasOdds)) add(TAB_CHANCE to stringResource(R.string.iptv_sports_tab_win_chance))
    }
    var tab by remember(ev.id) { mutableStateOf(if (finished) TAB_REPLAYS else TAB_CHANNELS) }
    val tabKey = tab.takeIf { k -> tabs.any { it.first == k } } ?: tabs.first().first

    // ---- dialogs
    var recordOpen by remember { mutableStateOf(false) }
    var fixOpen by remember { mutableStateOf(false) }
    var liveOpen by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var orderOpen by remember { mutableStateOf(false) }
    var lineups by remember(ev.id) { mutableStateOf(false) }
    var fullTable by remember(ev.id) { mutableStateOf(false) }
    // OK on Full table takes that button away: the highlight goes to a row it brought in.
    var reveal by remember(ev.id) { mutableStateOf<TableReveal?>(null) }
    var revealing by remember(ev.id) { mutableStateOf(false) }
    val revealReq = remember { FocusRequester() }

    BackHandler(onBack = onClose)

    // Focus always lands inside the sheet (see the note on the old drawer): the first channel or replay,
    // else the first button, else the first tab; asked again whenever focus slips out.
    val childOpen by androidx.compose.runtime.rememberUpdatedState(
        sortMenu || recordOpen || fixOpen || liveOpen || orderOpen || revealing
    )
    val entry = remember { FocusRequester() }
    val firstTab = remember { FocusRequester() }
    val panelReq = remember { FocusRequester() }
    var panelFocused by remember { mutableStateOf(false) }
    val rowsFirst = (!finished && displayRows.isNotEmpty() && ev.state != GameState.PRE) || (finished && replayCount > 0)
    LaunchedEffect(ev.id, rowsFirst) {
        // Not while one of the page's own menus or dialogs is open (Sort · Recheck, Record, Fix, Channel Order), nor
        // while the full table opens: pulling the focus back then left the menu open with no highlight in it.
        androidx.compose.runtime.snapshotFlow { panelFocused || childOpen }.collectLatest { inside ->
            if (inside) return@collectLatest
            var tries = 0
            while (tries < 80) {
                delay(if (tries == 0) 40L else 50L)
                if (!entry.tryRequestFocus()) runCatching { firstTab.requestFocus() }
                if (tries >= 6) runCatching { panelReq.requestFocus() }
                tries++
            }
        }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(reveal) {
        val to = reveal ?: return@LaunchedEffect
        try {
            androidx.compose.runtime.withFrameNanos { }
            val list = listState.layoutInfo
            val row = list.visibleItemsInfo.firstOrNull { it.index == to.itemIndex }
            if (row == null || row.offset + row.size > list.viewportEndOffset) {
                listState.scrollToItem(to.itemIndex, -(list.viewportSize.height / 2))
            }
            muiTakeFocus(revealReq)
        } finally { revealing = false }
    }
    val previewReq = remember { FocusRequester() }
    val keepWindow = settings.videoWindow && hasChannels && !finished && windowInUse
    // Keep the list and remote focus on the selected channel while its preview plays.
    // As on the classic page: tuning the channel here as well started it live first.
    fun playFromStart(m: ChannelMatch) {
        if (vm.watchFromStart(ev, m)) { SportsLaunch.openedFromSports(ev.id); onOpenCatchup() }
        else LiveTvNotice.show(ctx.getString(R.string.iptv_sports_cant_replay_from_start, m.channel.name))
    }
    MuiScale {
    Box(Modifier.fillMaxSize().background(Mui.Veil).muiOwnsRemote(onClose)) {
        GamePageColumn(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(SHEET_W)
                .clip(RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp)).background(Mui.Card)
                .onFocusChanged { panelFocused = it.hasFocus }
                .focusRequester(panelReq)
                .gamePageFocus(childOpen),
            state = listState,
            showPreview = keepWindow,
            preview = {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth().height(186.dp)) {
                    MuiFocusBox(Modifier.width(330.dp).fillMaxHeight(), shape = RoundedCornerShape(18.dp), scale = 1f, requester = previewReq,
                        onClick = {
                            // The window can show another game's channel: full screen on that one, as the hint says.
                            val own = matches.firstOrNull { it.channel.key == playingKey }
                            if (own != null) onWatch(own) else onFullScreen()
                        }) { _ ->
                        MuiSportsVideo(vm, Modifier.fillMaxSize())
                        val channel = vm.windowChannel(playingKey) ?: matches.firstOrNull { it.channel.key == playingKey }?.channel
                        val name = channel?.name?.ifBlank { channel.sourceName }?.takeIf { it.isNotBlank() }
                        if (name != null) Row(
                            Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(50)).background(Color(0x9E000000))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Mui.Live))
                            Spacer(Modifier.width(6.dp))
                            MuiText(name, size = 12, strong = true, color = Color.White)
                        }
                        Box(
                            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xBF000000))))
                                .padding(start = 12.dp, end = 12.dp, top = 18.dp, bottom = 8.dp)
                        ) { MuiText(stringResource(R.string.msp_ok_again_full_screen), size = 12, color = Color(0xFFE3E7EE)) }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) { GameHeader(ev, league, sides, two, use24h, hideScores, x, st, now, compact = true) }
                }
            },
        ) {
            if (!keepWindow) item(key = "head") {
                GameHeader(ev, league, sides, two, use24h, hideScores, x, st, now)
            }
            item(key = "title") {
                Column {
                    MuiText(if (two) "${sides[0].team.name} ${if (sport.homeFirst) "vs" else "at"} ${sides[1].team.name}" else ev.title, size = 26, strong = true, maxLines = 2)
                    val places = if (two && !hideScores) tablePlaces(st, sides) else null
                    // Under the game's name, where a page opens: who is covering (the Info tab has the rest).
                    val spread = rememberSpread(ev, settings)?.words(ctx, ev.state == GameState.POST)
                    val detail = if (two) listOfNotNull(spread, x?.venue, places?.let { stringResource(R.string.msp_in_the_table, it.first, it.second) }).joinToString(" · ")
                        else listOfNotNull(league?.name, ev.subtitle, cornerStatus(ctx, ev, use24h, hideScores)).joinToString(" · ")
                    if (detail.isNotEmpty()) MuiText(detail, size = 17, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
                    if (!two && !ev.about.isNullOrBlank()) MuiText(ev.about, size = 16, color = Mui.Dim, maxLines = 4, modifier = Modifier.padding(top = 6.dp))
                }
            }
            // ---- its buttons
            item(key = "actions") {
                val reminded = follows.reminders.any { it.eventId == ev.id }
                val rec = isRecording(ev)
                val pins by SportsLive.pins.collectAsStateWithLifecycle()
                val alertsOn = follows.alertGames.any { it.eventId == ev.id }
                Column {
                    LazyRow(Modifier.muiGlowRoom().muiRememberFocus(), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = muiGlowPadding(top = 4.dp, bottom = 4.dp)) {
                        if (ev.state == GameState.PRE && ev.hasTime) {
                            item {
                                GameAction(if (reminded) stringResource(R.string.mui7_reminder_on) else stringResource(R.string.mui7_reminder_set), reminded, off = Mui.Raised, height = 46.dp,
                                    vector = if (reminded) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
                                    requester = if (!rowsFirst) entry else null,
                                    onClick = { vm.repo.toggleReminder(ev) })
                            }
                            if (reminded) item {
                                val auto = follows.reminders.firstOrNull { it.eventId == ev.id }?.autoSwitch ?: settings.autoSwitch
                                GameAction(if (auto) stringResource(R.string.msp_auto_switch_on) else stringResource(R.string.msp_auto_switch), auto, off = Mui.Raised, height = 46.dp,
                                    vector = Icons.Filled.FastForward, onClick = {
                                        vm.repo.setAutoSwitch(ev, !auto)
                                        LiveTvNotice.show(ctx.getString(if (auto) R.string.iptv_sports_will_ask_before_switching else R.string.iptv_sports_will_switch_before_start))
                                    })
                            }
                        }
                        if (ev.hasTime && !finished && ownChannels.isNotEmpty()) item {
                            GameAction(if (rec) stringResource(R.string.msp_recording_set) else stringResource(R.string.mui_record), rec, off = Mui.Raised, height = 46.dp,
                                vector = Icons.Filled.FiberManualRecord, tint = Mui.Live,
                                requester = if (!rowsFirst && ev.state != GameState.PRE) entry else null,
                                onClick = {
                                    if (rec) { vm.cancelRecording(ev); LiveTvNotice.show(ctx.getString(R.string.iptv_sports_recording_cancelled)) } else recordOpen = true
                                })
                        }
                        val fromStart = matches.firstOrNull { it.catchup }
                        if (fromStart != null && ev.state == GameState.LIVE) item {
                            GameAction(stringResource(R.string.mui_from_the_start), false, off = Mui.Raised, height = 46.dp, vector = Icons.Filled.Replay, onClick = {
                                playFromStart(fromStart)
                            })
                        }
                        if (!finished && two && !hideScores && !vm.repo.alertsFromFollows(ev, follows)) item {
                            GameAction(if (alertsOn) stringResource(R.string.msp_score_alerts_on) else stringResource(R.string.msp_score_alerts), alertsOn, off = Mui.Raised, height = 46.dp,
                                vector = Icons.Filled.Campaign, onClick = {
                                    vm.repo.toggleGameAlerts(ev)
                                    LiveTvNotice.show(ctx.getString(if (alertsOn) R.string.iptv_sports_score_alerts_off else R.string.iptv_sports_score_alerts_notice))
                                })
                        }
                        if (ev.state == GameState.LIVE && two && showScore && settings.pinnedScores) item {
                            val pinned = ev.id in pins
                            GameAction(if (pinned) stringResource(R.string.msp_pinned) else stringResource(R.string.mpb_pin), pinned, off = Mui.Raised, height = 46.dp,
                                vector = Icons.Filled.PushPin, onClick = {
                                    val on = SportsLive.togglePin(ev.id)
                                    LiveTvNotice.show(ctx.getString(if (on) R.string.iptv_sports_score_pinned_notice else R.string.iptv_sports_score_unpinned))
                                })
                        }
                        if (two) sides.forEach { sd ->
                            item(key = "follow:${sd.team.id}") {
                                val on = follows.followedTeam(sd.team) != null
                                GameAction(if (on) stringResource(R.string.msp_following_team, sd.team.name) else stringResource(R.string.msp_follow_team, sd.team.name), on,
                                    off = Mui.Raised, height = 46.dp, vector = if (on) Icons.Filled.Star else Icons.Filled.StarBorder,
                                    requester = if (!rowsFirst && finished && sd == sides[0]) entry else null,
                                    onClick = { vm.repo.toggleTeam(sd.team) })
                            }
                        }
                        // As on the classic page: a game the scores call finished may still be on (overtime, the broadcast running on).
                        if (finished) item {
                            GameAction(stringResource(R.string.iptv_sports_watch_live_channel), false, off = Mui.Raised, height = 46.dp, vector = Icons.Filled.LiveTv, onClick = { liveOpen = true })
                        }
                        if (!finished) item {
                            GameAction(stringResource(R.string.iptv_sports_fix_channel), false, off = Mui.Raised, height = 46.dp, vector = Icons.Filled.Build, onClick = { fixOpen = true })
                        }
                    }
                    if (reminded && ev.state == GameState.PRE) ReminderLine(ev, settings.remindMinutes, use24h)
                }
            }
            // ---- the tabs
            item(key = "tabs") {
                Column {
                    // Coming into the tab row from above or below lands on the tab you are on (not on whichever tab
                    // sits under the button you came from, which would open it); Left / Right still switch tabs.
                    LazyRow(
                        Modifier.muiGlowRoom().focusProperties { enter = { firstTab } }.focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = muiGlowPadding(top = 4.dp, bottom = 4.dp),
                    ) {
                        tabs.forEachIndexed { _, (key, label) ->
                            item(key = key) {
                                MuiPill(label, tabKey == key, height = 42.dp, off = Color.Transparent, vector = gameTabIcon(key),
                                    requester = if (key == tabKey) firstTab else null,
                                    onFocusChange = { if (it) tab = key },
                                    onClick = { tab = key })
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(1.dp).background(Mui.Line))
                }
            }
            // ---- what the tab shows
            when (tabKey) {
                TAB_CHANNELS -> channelsTab(
                    ev = ev, rows = displayRows, bestKey = bestKey, checks = channelChecks, showChecks = showChecks,
                    playingKey = window?.playingKeyForPage(ev.id, SportsLaunch.pickedGame(playingKey))?.takeIf { onAir },
                    guideNow = guideNow, now = now, use24h = use24h, matching = matching, sortedBest = settings.bestChannelFirst && !channelSort.enabled,
                    summary = { if (showChecks && displayRows.isNotEmpty()) {
                        if (manuallyChecked && checksPaused) stringResource(R.string.iptv_sports_recheck_paused) to Mui.Dim
                        else checkSummary((if (manuallyChecked) probeChannels.map { it.key } else displayRows.map { it.first().channel.key }).map { channelChecks[it] }, now)
                    } else null },
                    showSourceFilter = showSourceFilter, sourceFilter = activeSourceFilter, onSourceFilter = ::pickSource,
                    noneInRegion = noneInRegion, regionChoice = regionChoice, elsewhere = elsewhere, otherRegions = otherRegions,
                    onOtherRegions = { otherRegions = !otherRegions },
                    entry = if (rowsFirst) entry else null,
                    onSort = { sortMenu = true },
                    onWatch = { m ->
                        if (settings.videoWindow && hasChannels && !finished && playingKey != m.channel.key) {
                            SportsLaunch.openedFromSports(ev.id)
                            SportsLaunch.pickGame(ev.id, m.channel.key)
                            vm.playHere(m)
                        } else onWatch(m)
                    },
                )
                TAB_REPLAYS -> replaysTab(
                    ev = ev, catchups = catchups, replays = replays, recording = recording, use24h = use24h,
                    looking = vod[ev.id] == null || vids[ev.id] == null, vodAddons = vodAddonsAll[ev.id], suggestNuvio = suggestNuvioSports,
                    entry = if (rowsFirst) entry else null,
                    onCatchup = { m -> playFromStart(m) },
                    onReplay = onWatchHighlight,
                    onRecording = onPlayRecording,
                    onOpenAddons = onOpenAddons,
                    backKey = backReplay, hideScores = hideScores,
                )
                TAB_OVERVIEW -> overviewTab(ev, x, plays, sides, sport, hideScores, use24h, lineups) { lineups = !lineups }
                TAB_FORM -> formTab(x, sides, tableRows)
                TAB_TABLE -> tableTab(st, tableRows, x, fullTable, reveal, revealReq) { groups, group ->
                    val button = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == tableButtonKey(tableRows?.groups?.getOrNull(group)?.name) }
                    if (button != null) { revealing = true; reveal = fullTableReveal(button.index, groups, group) }
                    fullTable = true
                }
                TAB_INFO -> infoTab(ev, x, use24h, settings)
                TAB_PLAYERS -> if (x != null) playersTab(x, sides)
                TAB_CHANCE -> if (x != null) chanceTab(ev, x, sides)
            }
        }
    }
    }

    if (recordOpen && ownChannels.isNotEmpty()) {
        MuiRecordGameDialog(vm, ev, ownChannels.sortedByDescending { it.score }, league?.minutes ?: 180, onClose = { recordOpen = false }, onRecorded = { recordOpen = false })
    }
    if (fixOpen) FixChannelDialog(ev, matches, hideScores, vm) { fixOpen = false }
    if (liveOpen) com.nuvio.tv.livetv.sports.EndedGameChannelsDialog(ev, matches, vm, onDismiss = { liveOpen = false }) { channel ->
        liveOpen = false
        SportsLaunch.openedLiveChannelFromEndedGame(ev.id)
        onWatchChannel(channel)
    }
    if (sortMenu) {
        val sortOk = liveSettings != null && playlists != null
        MuiMenu(
            title = stringResource(R.string.msp_sort_title), subtitle = stringResource(R.string.msp_sort_hint), onClose = { sortMenu = false },
            items = buildList {
                if (sortOk) add(MuiItem(stringResource(R.string.msp_channel_order), hint = stringResource(R.string.msp_channel_order_hint), icon = Icons.Filled.SwapVert) { sortMenu = false; orderOpen = true })
                add(MuiItem(stringResource(R.string.iptv_sports_recheck), hint = if (canRecheck) stringResource(R.string.msp_recheck_hint) else stringResource(R.string.iptv_sports_recheck_unavailable), icon = Icons.Filled.Refresh) {
                    if (canRecheck && vm.recheckChannels(ev.id)) { manuallyChecked = true; sortMenu = false }
                    else LiveTvNotice.show(ctx.getString(R.string.iptv_sports_recheck_unavailable))
                })
                if (regionChoice.isNotBlank() && !noneInRegion && elsewhere > 0) {
                    val name = ChannelRegions.shortNameRes(regionChoice)?.let { stringResource(it) } ?: ChannelRegions.shortName(regionChoice)
                    add(MuiItem(if (otherRegions) stringResource(R.string.iptv_sports_only_region_channels, name) else stringResource(R.string.iptv_sports_more_other_regions, elsewhere).trim(), icon = Icons.Filled.Public) {
                        otherRegions = !otherRegions; sortMenu = false
                    })
                }
            },
        )
    }
    if (orderOpen && liveSettings != null && playlists != null) {
        val addonNames = remember(matches) { matches.map { it.channel }.filter(com.nuvio.tv.livetv.model.BackupOrder::isAddon).map { it.sourceName }.distinct() }
com.nuvio.tv.livetv.ui.ModernGuideTheme {
        BackupOrderDialog(
            settings = checkNotNull(liveSettings), playlists = playlists.orEmpty(),
            addonNames = { (vm.repo.liveStreamAddonNames() + addonNames).distinct() },
            groupNames = vm::groupNames,
            onUpdate = vm::updateLiveSettings, onDismiss = { orderOpen = false },
        )
        }
    }
}

// Keep the active player outside the scrolling list. It owns its attachment for the whole
// preview, even when the viewer moves far down a tab or switches to another one.
@Composable
internal fun GamePageColumn(
    modifier: Modifier,
    state: LazyListState,
    showPreview: Boolean,
    preview: @Composable () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    Column(modifier) {
        if (showPreview) {
            Box(Modifier.fillMaxWidth().padding(start = 28.dp, top = 24.dp, end = 28.dp)) { preview() }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = state,
            contentPadding = PaddingValues(start = 28.dp, top = if (showPreview) 12.dp else 24.dp, end = 28.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

// ------------------------------------------------------------------ the top of the page

@Composable
private fun GameHeader(
    ev: SportsEvent, league: com.nuvio.tv.livetv.sports.League?, sides: List<Side>, two: Boolean, use24h: Boolean, hideScores: Boolean,
    x: GameExtras? = null, table: Standings? = null, now: Long = System.currentTimeMillis(),
    /** Beside the video window (board 33): as tall as the window, smaller crests. */
    compact: Boolean = false,
) {
    val ctx = LocalContext.current
    if (!two) { EventHero(rememberEventArt(ev, league)); return }
    val c1 = rememberTeamPaint(sides[0].team)
    val c2 = rememberTeamPaint(sides[1].team)
    val logo = rememberLeagueLogo(league)
    // Board 38: before kick-off, each side's place in the table, chance of winning and last five, with the start
    // time, how long until it and the last meeting in the middle.
    if (ev.state == GameState.PRE && !hideScores && !compact) {
        val pre = remember(ev.id, table, x) { com.nuvio.tv.livetv.sports.preGameTeams(ev, sides, table, x) }
        if (pre.values.any { !it.isEmpty } || x?.meetings?.isNotEmpty() == true) {
            Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(18.dp)).matchEnds(CardStyles.current, c1, c2, Mui.Card, 124.dp)) {
                Row(Modifier.fillMaxSize().padding(horizontal = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                    PreTeam(sides[0], pre[sides[0].team.id], Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (ev.hasTime) MuiText(com.nuvio.tv.livetv.ui.formatClock(ev.startMs, use24h), size = 26, weight = FontWeight.Black)
                        else MuiText(startLabel(ctx, ev, use24h), size = 20, weight = FontWeight.Black)
                        if (ev.hasTime) MuiText(com.nuvio.tv.livetv.sports.countdownLabel(ctx, ev.startMs, now), size = 14, weight = FontWeight.SemiBold, color = Color(0xFFE3E7EE))
                        Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                            MuiText(league?.name ?: "", size = 12, weight = FontWeight.SemiBold)
                        }
                        x?.meetings?.firstOrNull()?.let { m ->
                            var text = m.text
                            sides.forEach { sd -> if (sd.team.abbr.isNotBlank()) text = text.replace(sd.team.name, sd.team.abbr) }
                            val month = m.dateMs?.let { SimpleDateFormat("MMM", Locale.getDefault()).format(Date(it)) }
                            MuiText(stringResource(R.string.iptv_sports_last_met, text + (month?.let { " · $it" } ?: "")), size = 11, color = Color(0xFFCFD5DF))
                        }
                    }
                    PreTeam(sides[1], pre[sides[1].team.id], Modifier.weight(1f), end = true)
                }
            }
            return
        }
    }
    Box(Modifier.fillMaxWidth().height(if (compact) 186.dp else 130.dp).clip(RoundedCornerShape(22.dp)).matchEnds(CardStyles.current, c1, c2, Mui.Card, if (compact) 128.dp else 144.dp)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            MuiTeamLogo(sides[0].team, if (compact) 64.dp else 80.dp)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                when (ev.state) {
                    GameState.LIVE -> MuiLiveTag(text = listOf(stringResource(R.string.mpb_live).uppercase(Locale.getDefault()), displayStatus(ctx, ev, hideScores)).filter { !it.isNullOrBlank() }.joinToString(" · "))
                    GameState.PRE -> MuiText(startLabel(ctx, ev, use24h), size = 17, weight = FontWeight.SemiBold, color = Color(0xFFE6E8EC))
                    else -> MuiText(cornerStatus(ctx, ev, use24h, hideScores).uppercase(Locale.getDefault()), size = 15, strong = true, color = Color(0xFFE6E8EC))
                }
                if (ev.hasScore && !hideScores) {
                    Text(
                        // A cricket score has words in it ("161/7 (20 ov, target 192)").
                        text = "${keptTogether(sides[0].score.orEmpty())} – ${keptTogether(sides[1].score.orEmpty())}",
                        // A gap from the logos: beside the video window the score fills all the room between them.
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        color = Mui.Text,
                        fontWeight = FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = 46.sp, stepSize = 1.sp),
                    )
                } else {
                    MuiText("vs", size = 30, weight = FontWeight.Black)
                }
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC000000)).padding(horizontal = 14.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (logo != null) { com.nuvio.tv.livetv.sports.SportsLogoImage(logo, 22.dp, null); Spacer(Modifier.width(8.dp)) }
                    MuiText(league?.name ?: "", size = 16, weight = FontWeight.SemiBold)
                }
            }
            MuiTeamLogo(sides[1].team, if (compact) 64.dp else 80.dp)
        }
    }
}

/** One side of the pre-kick-off band: its crest, then TABLE and WIN side by side and FORM (last five) under them. */
@Composable
private fun PreTeam(side: Side, t: com.nuvio.tv.livetv.sports.PreGameTeam?, modifier: Modifier, end: Boolean = false) {
    val ctx = LocalContext.current
    val ordinal = remember(ctx) { Standings.ordinalFormat(ctx) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (end) Arrangement.End else Arrangement.Start) {
        if (!end) { MuiTeamLogo(side.team, 72.dp); Spacer(Modifier.width(14.dp)) }
        if (t != null && !t.isEmpty) Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                t.place?.let { Column { PreLabel(stringResource(R.string.iptv_sports_table_fallback)); MuiText(Standings.ordinal(it, ordinal), size = 17, weight = FontWeight.Black) } }
                t.win?.let { Column { PreLabel(stringResource(R.string.iptv_sports_win_label)); MuiText("${Math.round(it)}%", size = 17, weight = FontWeight.Black) } }
            }
            t.form?.takeIf { it.isNotEmpty() }?.let { f ->
                Column {
                    PreLabel(stringResource(R.string.iptv_sports_stat_form))
                    Spacer(Modifier.height(3.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        f.forEach { r ->
                            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(
                                when (r) { 'W' -> Color(0xFF2E9E5B); 'L' -> Color(0xFFC0392B); else -> Color(0xFF5A5F6E) }
                            ))
                        }
                    }
                }
            }
        }
        if (end) { Spacer(Modifier.width(14.dp)); MuiTeamLogo(side.team, 72.dp) }
    }
}

@Composable
private fun PreLabel(text: String) = MuiText(text.uppercase(Locale.getDefault()), size = 10, weight = FontWeight.Bold, color = Color.White.copy(alpha = 0.6f))

@Composable
private fun ReminderLine(ev: SportsEvent, remindMinutes: Int, use24h: Boolean) {
    val lead = remindMinutes.coerceAtLeast(0)
    val at = ev.startMs - lead * 60_000L
    val sameDay = remember(at) {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = at }
        val n = java.util.Calendar.getInstance()
        c.get(java.util.Calendar.YEAR) == n.get(java.util.Calendar.YEAR) && c.get(java.util.Calendar.DAY_OF_YEAR) == n.get(java.util.Calendar.DAY_OF_YEAR)
    }
    val clock = formatClock(at, use24h)
    val whenText = if (sameDay) stringResource(R.string.mui8_today_at, clock)
        else stringResource(R.string.mui8_day_at, remember(at) { SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(at)) }, clock)
    MuiText(
        if (lead > 0) stringResource(R.string.mui8_remind_when, whenText, lead) else stringResource(R.string.mui8_remind_at_start, whenText),
        size = 15, color = Mui.Dim, modifier = Modifier.padding(top = 8.dp, start = 6.dp),
    )
}

/** "2nd" and "4th": each team's place in the league table, in the language on screen. */
private fun tablePlaces(st: Standings?, sides: List<Side>): Pair<String, String>? {
    val rows = st?.groups?.flatMap { it.rows } ?: return null
    val places = sides.map { sd -> rows.firstOrNull { sameTeam(it, sd.team) }?.pos ?: return null }
    // ICU's ordinal format ("2nd", "2.", "2e"...) in the language on screen; plain number if unavailable.
    val fmt: android.icu.text.MessageFormat? = if (android.os.Build.VERSION.SDK_INT >= 24) {
        runCatching { android.icu.text.MessageFormat("{0,ordinal}", Locale.getDefault()) }.getOrNull()
    } else null
    fun ord(n: Int): String = fmt?.let { f -> runCatching { f.format(arrayOf<Any>(n)) }.getOrNull() } ?: n.toString()
    return ord(places[0]) to ord(places[1])
}

private fun sameTeam(r: StandingsRow, t: TeamInfo): Boolean =
    r.id == t.id || r.name.equals(t.name, true) || r.shortName.equals(t.name, true) || (t.abbr.isNotBlank() && r.abbr.equals(t.abbr, true))

// ------------------------------------------------------------------ small shared pieces

@Composable
private fun SectionHead(text: String, modifier: Modifier = Modifier) {
    MuiText(text.uppercase(Locale.getDefault()), size = 13, strong = true, color = Color(0xFF8F98A8), modifier = modifier)
}

/** A block of reading (Overview, Form, Info…): focusable so Up and Down move through a long page. */
@Composable
private fun ReadBlock(content: @Composable () -> Unit) {
    MuiFocusBox(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), scale = 1f, ring = false, fill = Mui.Raised) { _ ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) { content() }
    }
}

@Composable
private fun Tag(text: String) {
    MuiText(text, size = 11, strong = true, color = Mui.Text,
        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Mui.Track).padding(horizontal = 7.dp, vertical = 3.dp))
}

/** 4K / FHD / HD / SD and 50fps: solid when the stream was measured, dashed when only guessed from the name. */
@Composable
private fun QualityTag(text: String, measured: Boolean) {
    val shape = RoundedCornerShape(5.dp)
    val (fill, ink) = when (text) {
        "4K" -> Mui.accent to Mui.onAccent
        "FHD" -> Color(0xFFE6E9F0) to Color(0xFF141821)
        "HD" -> Color.White.copy(alpha = 0.24f) to Color.White
        else -> null to Color(0xFFC9CCD6)
    }
    val base = Modifier.clip(shape)
    val look = when {
        measured && fill != null -> base.background(fill)
        measured -> base.border(1.dp, Color.White.copy(alpha = 0.35f), shape)
        else -> base.drawBehind {
            val w = 1.dp.toPx()
            drawRoundRect(
                color = fill ?: Color.White.copy(alpha = 0.45f), topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w),
                cornerRadius = CornerRadius(5.dp.toPx()),
                style = Stroke(width = w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))),
            )
        }
    }
    MuiText(text, size = 12, strong = true, color = if (measured && fill != null) ink else (fill ?: ink),
        modifier = look.padding(horizontal = 6.dp, vertical = 2.dp))
}

/** One channel, replay or recording: a picture or logo tile, two lines, tags on the right. */
@Composable
private fun PlayRow(
    title: String,
    sub: String?,
    subColor: Color = Mui.Dim,
    logo: String? = null,
    logoName: String? = null,
    playTile: Boolean = false,
    dim: Boolean = false,
    requester: FocusRequester? = null,
    progress: Float? = null,
    badges: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    MuiFocusBox(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), scale = 1f, requester = requester, fill = Mui.Focus, onClick = onClick) { focused ->
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (focused) Color.Transparent else Mui.Raised.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (playTile) {
                    Box(Modifier.size(width = 72.dp, height = 40.dp).clip(RoundedCornerShape(8.dp)).background(Mui.Track), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.PlayArrow, null, tint = Mui.Text, modifier = Modifier.size(20.dp))
                    }
                } else MuiLogo(logo, 42.dp, name = logoName ?: title)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    MuiText(title, size = 18, strong = true, color = if (dim && !focused) Mui.Dim else Mui.Text)
                    if (!sub.isNullOrBlank()) MuiText(sub, size = 14, color = subColor, modifier = Modifier.padding(top = 2.dp))
                }
                Spacer(Modifier.width(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) { badges() }
            }
            if (progress != null) Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp).fillMaxWidth(progress).height(2.dp).background(Mui.accent))
        }
    }
}

// ------------------------------------------------------------------ Channels (board 1)

// A pre-game tune can have a channel without a live event yet. Only credit the game the
// viewer picked on that channel, never every game listed on the same network.
internal fun SportsWindow.playingKeyForPage(pageId: String, pickedGameId: String?): String? =
    key.takeIf { (eventId ?: pickedGameId) == pageId }

@Composable
private fun PlayingChannelBadge() {
    MuiText(
        stringResource(R.string.iptv_sports_playing_badge), size = 12, strong = true, color = Mui.onAccent,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Mui.accent).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

// A child menu requests focus from outside the sheet. Keep D-pad navigation inside it.
internal fun Modifier.gamePageFocus(childOpen: Boolean): Modifier =
    focusProperties {
        onExit = {
            if (!childOpen || requestedFocusDirection != FocusDirection.Enter) cancelFocusChange()
        }
    }.focusGroup()

/**
 * The count at the start and Sort at the end. When the game has both kinds of source, All / IPTV / Add-ons sit in the
 * middle between them, or on a line below where a language's words leave no room.
 */
@Composable
internal fun GameChannelHeader(
    title: String,
    source: GameSourceFilter? = null,
    onSource: (GameSourceFilter) -> Unit = {},
    onSort: () -> Unit,
) {
    val pillFocus = remember { GameSourceFilter.entries.associateWith { FocusRequester() } }
    // The whole row is the vertical focus target: Sort alone sits too far right to be found from below. With the
    // source buttons there, Up and Down stop at the chosen one and Left / Right go on from it.
    Layout(
        modifier = Modifier.fillMaxWidth().focusProperties {
            onEnter = {
                val vertical = requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down
                if (vertical) source?.let { pillFocus.getValue(it).tryRequestFocus() }
            }
        }.focusGroup(),
        content = {
            SectionHead(title)
            MuiPill(stringResource(R.string.msp_sort_recheck), false, height = 38.dp, off = Mui.Raised, vector = Icons.Filled.SwapVert, onClick = onSort)
            if (source != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GameSourceFilter.entries.forEach { choice ->
                    MuiPill(
                        stringResource(choice.label), choice == source, requester = pillFocus.getValue(choice),
                        height = 38.dp, off = Mui.Raised, onClick = { onSource(choice) },
                    )
                }
            }
        },
    ) { parts, limits ->
        val loose = limits.copy(minWidth = 0, minHeight = 0)
        val gap = 12.dp.roundToPx()
        val sort = parts[1].measure(loose)
        val pills = parts.getOrNull(2)?.measure(loose)
        val wanted = parts[0].maxIntrinsicWidth(limits.maxHeight)
        val pillsX = pills?.let { sourcePillsX(limits.maxWidth, wanted, it.width, sort.width, gap) }
        val head = parts[0].measure(loose.copy(maxWidth = ((pillsX ?: (limits.maxWidth - sort.width)) - gap).coerceAtLeast(0)))
        val pillsHeight = pills?.height ?: 0
        val line = maxOf(head.height, sort.height, if (pillsX != null) pillsHeight else 0)
        val below = if (pills != null && pillsX == null) 8.dp.roundToPx() + pillsHeight else 0
        layout(limits.maxWidth, line + below) {
            head.placeRelative(0, (line - head.height) / 2)
            sort.placeRelative(limits.maxWidth - sort.width, (line - sort.height) / 2)
            pills?.placeRelative(pillsX ?: 0, if (pillsX != null) (line - pillsHeight) / 2 else line + below - pillsHeight)
        }
    }
}

/**
 * Where the source buttons start on the header's own line: the middle of the row, moved over when the count or Sort
 * reaches that far. Null when the three don't fit beside each other.
 */
internal fun sourcePillsX(row: Int, title: Int, pills: Int, sort: Int, gap: Int): Int? {
    val from = title + gap
    val to = row - sort - gap - pills
    return if (to < from) null else ((row - pills) / 2).coerceIn(from, to)
}

private fun LazyListScope.channelsTab(
    ev: SportsEvent,
    rows: List<List<ChannelMatch>>,
    bestKey: String?,
    checks: Map<String, SportsProbeResult>,
    showChecks: Boolean,
    playingKey: String?,
    guideNow: Map<String, EpgProgram?>,
    now: Long,
    use24h: Boolean,
    matching: Boolean,
    sortedBest: Boolean,
    summary: @Composable () -> Pair<String, Color>?,
    showSourceFilter: Boolean,
    sourceFilter: GameSourceFilter,
    onSourceFilter: (GameSourceFilter) -> Unit,
    noneInRegion: Boolean,
    regionChoice: String,
    elsewhere: Int,
    otherRegions: Boolean,
    onOtherRegions: () -> Unit,
    entry: FocusRequester?,
    onSort: () -> Unit,
    onWatch: (ChannelMatch) -> Unit,
) {
    item(key = "ch:head") {
        Column {
            val count = pluralStringResource(R.plurals.iptv_settings_channel_count, rows.size, rows.size)
            val order = if (sortedBest) stringResource(R.string.msp_best_first) else stringResource(R.string.msp_your_order)
            GameChannelHeader(if (rows.isEmpty()) stringResource(R.string.mpb_channels) else "$count · $order", if (showSourceFilter) sourceFilter else null, onSourceFilter, onSort)
            summary()?.let { (text, color) ->
                Row(Modifier.padding(top = 6.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(color))
                    Spacer(Modifier.width(7.dp))
                    MuiText(text, size = 14, color = Mui.Dim)
                }
            }
            if (noneInRegion) MuiText(
                stringResource(R.string.iptv_sports_none_in_region, ChannelRegions.shortNameRes(regionChoice)?.let { stringResource(it) } ?: ChannelRegions.shortName(regionChoice)),
                size = 14, color = Mui.Dim, maxLines = 2, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
    if (rows.isEmpty()) {
        item(key = "ch:none") {
            val text = when {
                matching -> stringResource(R.string.iptv_sports_looking_through_channels)
                ev.startMs - System.currentTimeMillis() > SportsMatcher.AHEAD_MS -> stringResource(
                    R.string.iptv_sports_channels_checked_from,
                    SimpleDateFormat(if (use24h) "EEE HH:mm" else "EEE h:mm a", Locale.getDefault()).format(Date(ev.startMs - SportsMatcher.AHEAD_MS)),
                )
                ev.state == GameState.LIVE -> stringResource(R.string.iptv_sports_not_found_yet) + stringResource(R.string.iptv_sports_know_where_on)
                else -> stringResource(R.string.iptv_sports_not_in_guides) + stringResource(R.string.iptv_sports_know_where_on)
            }
            if (ev.broadcasts.isNotEmpty()) {
                MuiText(stringResource(R.string.msp_on_tv) + " · " + ev.broadcasts.joinToString(" · "),
                    size = 16, maxLines = 2, modifier = Modifier.padding(bottom = 6.dp))
            }
            MuiText(text.trim(), size = 16, color = Mui.Dim, maxLines = 4)
        }
        return
    }
    // The rows are already ranked. Label consecutive runs without moving a weaker feed
    // above a better one just because they came from different playlists.
    val headed = rows.any { it.first().channel.sourceName != rows.first().first().channel.sourceName }
    rows.forEachIndexed { index, group ->
        val match = group.first()
        val key = match.channel.key
        val source = match.channel.sourceName
        if (headed && source.isNotBlank() && source != rows.getOrNull(index - 1)?.first()?.channel?.sourceName) {
            item(key = "ch:src:$key") { SectionHead(source, Modifier.padding(top = 4.dp)) }
        }
        item(key = "ch:$key") {
            ChannelRow(ev, match, group.drop(1), checks[key].takeIf { showChecks || it?.failedOver == true }, key == bestKey,
                playingKey == key, guideNow[key], now, use24h, entry.takeIf { index == 0 }) { onWatch(match) }
        }
    }
    if (regionChoice.isNotBlank() && !noneInRegion && elsewhere > 0) item(key = "ch:regions") {
        val name = ChannelRegions.shortNameRes(regionChoice)?.let { stringResource(it) } ?: ChannelRegions.shortName(regionChoice)
        MuiPill(if (otherRegions) stringResource(R.string.iptv_sports_only_region_channels, name) else stringResource(R.string.iptv_sports_more_other_regions, elsewhere).trim(),
            false, height = 40.dp, off = Mui.Raised, onClick = onOtherRegions)
    }
}

@Composable
private fun ChannelRow(
    ev: SportsEvent, m: ChannelMatch, copies: List<ChannelMatch>, probe: SportsProbeResult?, best: Boolean, playing: Boolean,
    onNow: EpgProgram?, now: Long, use24h: Boolean, requester: FocusRequester?, onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val (tags, name) = remember(m.channel.name) { ChannelNameTags.split(m.channel.name) }
    val down = probe?.status == SportsProbeStatus.UNAVAILABLE
    val problem = probe != null && probe.status in setOf(SportsProbeStatus.UNAVAILABLE, SportsProbeStatus.UNVERIFIED, SportsProbeStatus.PROTECTED)
    val guide = if (m.channel.sourceId == SportsAddonSource.SOURCE_ID) null else guideLine(ctx, ev, m, onNow, now, use24h)
    val (sub, subColor) = when {
        problem || probe?.waitingForAccount == true -> probeText(probe, now) to (if (down) Color(0xFFFF9B95) else Color(0xFFF0C36A))
        guide != null -> (if (guide.kind == GuideKind.NOW) guide.detail ?: guide.text else listOfNotNull(guide.text, guide.detail).joinToString(" · ")) to
            (if (guide.kind == GuideKind.NOW) Mui.Dim else guideColor(guide.kind, Mui.accent))
        else -> (m.program?.title?.takeIf { it != m.channel.name } ?: m.channel.group) to Mui.Dim
    }
    val quality = remember(m.channel.name, m.quality, probe) { sportsRowQuality(m, probe) }
    val more = copies.takeIf { it.isNotEmpty() }?.let { c ->
        val qs = c.mapNotNull { it.quality }.distinct().filter { it != m.quality }
        if (qs.size == c.size) "+ " + qs.joinToString(" ") else "+${c.size}"
    }
    // The name's tags ("NM", "8K") and the copies come first: a long title would push them off the end of the line.
    val subLine = listOfNotNull(tags.takeIf { it.isNotEmpty() }?.joinToString(" · "), more, sub.takeIf { it.isNotBlank() }).joinToString(" · ")
    val progress = m.program?.takeIf { !down && now in it.startMs until it.stopMs }?.let { p ->
        ((now - p.startMs).toFloat() / (p.stopMs - p.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
    }
    PlayRow(name, subLine, subColor, logo = m.channel.logo, logoName = name, dim = down, requester = requester, progress = progress, badges = {
        when {
            playing -> PlayingChannelBadge()
            !m.sure && ev.state == GameState.LIVE -> Tag(stringResource(R.string.iptv_sports_maybe_badge))
            else -> Unit
        }
        if (best && !down) MuiText(stringResource(R.string.iptv_sports_best_badge), size = 12, strong = true, color = Mui.accent)
        quality?.tier?.let { QualityTag(it, quality.sizeMeasured) }
        quality?.rateBadge?.let { QualityTag(it, quality.rateMeasured) }
    }, onClick = onClick)
}

@Composable
private fun probeText(r: SportsProbeResult?, now: Long): String {
    val status = when (r?.status) {
        SportsProbeStatus.QUEUED -> stringResource(R.string.iptv_sports_probe_waiting)
        SportsProbeStatus.CHECKING -> stringResource(R.string.iptv_sports_probe_checking)
        SportsProbeStatus.WORKING -> stringResource(R.string.iptv_sports_probe_working)
        SportsProbeStatus.UNAVAILABLE -> stringResource(R.string.iptv_sports_probe_unavailable)
        SportsProbeStatus.UNVERIFIED -> stringResource(R.string.iptv_sports_probe_unverified)
        SportsProbeStatus.PROTECTED -> stringResource(R.string.iptv_sports_probe_protected)
        SportsProbeStatus.DEFERRED -> stringResource(R.string.iptv_sports_probe_on_hold).takeUnless { r.waitingForAccount }
        null -> stringResource(R.string.iptv_sports_probe_not_checked)
    }
    val detail = r?.takeUnless { it.playbackVerified }?.detail?.takeIf(String::isNotBlank)?.let { probeDetailText(it) }
    val age = r?.checkedAtMs?.takeIf { it > 0 }?.let {
        val s = (now - it).coerceAtLeast(0) / 1_000
        when {
            s < 60 -> null
            s < 3_600 -> stringResource(R.string.iptv_sports_probe_age_minutes, s / 60)
            else -> stringResource(R.string.iptv_sports_probe_age_hours, s / 3_600)
        }
    }
    return listOfNotNull(status, detail, age).joinToString(" · ")
}

// ------------------------------------------------------------------ Replays (board 20)

private fun LazyListScope.replaysTab(
    ev: SportsEvent,
    catchups: List<ChannelMatch>,
    replays: List<ChannelMatch>,
    recording: com.nuvio.tv.livetv.record.LiveTvRecording?,
    use24h: Boolean,
    looking: Boolean,
    vodAddons: List<String>?,
    suggestNuvio: Boolean,
    entry: FocusRequester?,
    onCatchup: (ChannelMatch) -> Unit,
    onReplay: (ChannelMatch) -> Unit,
    onRecording: (String) -> Unit,
    onOpenAddons: () -> Unit,
    backKey: String? = null,
    hideScores: Boolean = false,
) {
    item(key = "rp:head") { SectionHead(stringResource(R.string.msp_watch_it_again)) }
    // Back from one of the replays: the page's first highlight goes on that one instead of the first row.
    val backHit = backKey != null && replays.any { it.channel.key == backKey }
    var first = !backHit
    fun req(): FocusRequester? = if (first) { first = false; entry } else null
    catchups.forEach { m ->
        val r = req()
        item(key = "rp:cu:${m.channel.key}") {
            val length = ((ev.endMs ?: (ev.startMs + (SportsCatalog.league(ev.leagueId)?.minutes ?: 120) * 60_000L)) - ev.startMs) / 60_000L
            PlayRow(stringResource(R.string.msp_full_replay), listOf(stringResource(R.string.msp_catchup_from, m.channel.name), clock(length.toInt() * 60)).joinToString(" · "),
                playTile = true, requester = r, badges = { Tag(stringResource(R.string.msp_tag_full)) }) { onCatchup(m) }
        }
    }
    replays.forEach { m ->
        val r = if (backHit && m.channel.key == backKey) entry else req()
        item(key = "rp:v:${m.channel.key}") {
            val v = m.how as? MatchReason.Video
            val (title, tag) = when (v?.kind) {
                VideoKind.FULL_GAME, VideoKind.REPLAY -> stringResource(R.string.msp_full_replay) to stringResource(R.string.msp_tag_full)
                VideoKind.CONDENSED, VideoKind.CONDENSED_GAME -> stringResource(R.string.msp_condensed) to stringResource(R.string.msp_tag_condensed)
                VideoKind.RECAP -> stringResource(R.string.msp_recap) to stringResource(R.string.msp_tag_recap)
                VideoKind.HIGHLIGHTS -> stringResource(R.string.msp_highlights) to stringResource(R.string.msp_tag_highlights)
                // A single play is named after what happened in it ("Kane's winner").
                VideoKind.PLAY -> replayName(m, hideScores) to stringResource(R.string.msp_tag_play)
                null -> m.channel.name to null
            }
            val sub = listOfNotNull(v?.from?.takeIf { it.isNotBlank() }, v?.clock).joinToString(" · ").ifBlank { m.channel.sourceName }
            PlayRow(title, sub, playTile = true, requester = r, badges = { tag?.let { Tag(it) } }) { onReplay(m) }
        }
    }
    recording?.let { rec ->
        val r = req()
        item(key = "rp:rec:${rec.id}") {
            val day = remember(rec.startedAtMs) { SimpleDateFormat("EEE", Locale.getDefault()).format(Date(rec.startedAtMs)) }
            PlayRow(stringResource(R.string.msp_your_recording), listOfNotNull(stringResource(R.string.msp_recorded_on, day), rec.durationSec.takeIf { it > 0 }?.let { clock(it.toInt()) }).joinToString(" · "),
                playTile = true, requester = r, badges = { Tag(stringResource(R.string.msp_tag_recorded)) }) { onRecording(rec.id) }
        }
    }
    val none = catchups.isEmpty() && replays.isEmpty() && recording == null
    if (none) item(key = "rp:none") {
        val text = when {
            looking -> stringResource(R.string.iptv_sports_looking_for_replays)
            vodAddons != null && vodAddons.isEmpty() -> stringResource(R.string.iptv_sports_replays_from_addons)
            else -> ((vodAddons?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.iptv_sports_no_replay_in_addons, it.joinToString(", ")) }
                ?: stringResource(R.string.iptv_sports_no_replay_yet)) + stringResource(R.string.iptv_sports_replays_added_later))
        }
        MuiText(text.trim(), size = 16, color = Mui.Dim, maxLines = 4)
    }
    // Only for people who don't have Nuvio Live Sports, and only when there's nothing else to watch.
    if (suggestNuvio && !looking && replays.isEmpty()) item(key = "rp:nuvio") {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Mui.Raised).padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MuiText(stringResource(R.string.msp_no_replays), size = 15, color = Color(0xFFD6DBE4), maxLines = 3)
            MuiPill(stringResource(R.string.msp_get_nuvio_sports), false, height = 40.dp, off = Mui.Card, requester = if (none) entry else null, onClick = onOpenAddons)
        }
    }
}

/** 7500 seconds -> "2:05". */
private fun clock(seconds: Int): String = "%d:%02d".format(seconds / 3600, (seconds % 3600) / 60)

// ------------------------------------------------------------------ Overview (board 2)

private fun overviewHasContent(ev: SportsEvent, x: GameExtras?, plays: List<com.nuvio.tv.livetv.sports.ScoringPlay>, hideScores: Boolean, sides: List<Side>): Boolean {
    if (!ev.about.isNullOrBlank() || ev.sessions.isNotEmpty()) return true
    if (hideScores) return false
    if (ev.standings.isNotEmpty() || plays.isNotEmpty()) return true
    if (sides.size == 2 && ev.hasScore && sides.any { it.periods.isNotEmpty() }) return true
    if (x == null) return false
    return x.moments.isNotEmpty() || x.incidents.isNotEmpty() || x.stats.isNotEmpty() || x.lineups.isNotEmpty()
}

private fun LazyListScope.overviewTab(
    ev: SportsEvent, x: GameExtras?, plays: List<com.nuvio.tv.livetv.sports.ScoringPlay>, sides: List<Side>, sport: Sport,
    hideScores: Boolean, use24h: Boolean, lineupsOpen: Boolean, onLineups: () -> Unit,
) {
    val two = sides.size == 2
    if (!hideScores && two && ev.hasScore && sides.any { it.periods.isNotEmpty() } && (sport != Sport.RUGBY || periodsAddUp(sides))) item(key = "ov:periods") {
        ReadBlock {
            SectionHead(stringResource(periodHeading(sport)))
            Spacer(Modifier.height(8.dp))
            val n = sides.maxOf { it.periods.size }
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                (1..n).forEach { MuiText(if (it > 9) "E$it" else "$it", size = 13, color = Mui.Dim, modifier = Modifier.width(36.dp)) }
                MuiText(stringResource(R.string.iptv_sports_period_total), size = 13, color = Mui.Dim, modifier = Modifier.width(40.dp))
            }
            sides.forEach { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(teamColor(s.team)))
                    Spacer(Modifier.width(8.dp))
                    MuiText(s.team.name, size = 16, modifier = Modifier.weight(1f))
                    (0 until n).forEach { i -> MuiText(s.periods.getOrNull(i) ?: "–", size = 16, modifier = Modifier.width(36.dp)) }
                    MuiText(s.score.orEmpty(), size = 17, strong = true, modifier = Modifier.width(40.dp))
                }
            }
        }
    }
    // What's happened: goals, cards and subs (football, rugby), every sport's reported events, or the scoring.
    val homeId = ev.home?.team?.id
    val moments = if (hideScores || x == null) emptyList() else withExtraMoments(x.moments, x.incidents, homeId)
    when {
        moments.isNotEmpty() -> item(key = "ov:moments") {
            ReadBlock {
                SectionHead(stringResource(R.string.msp_whats_happened))
                Spacer(Modifier.height(6.dp))
                val times = playTimeColumn(moments.map { it.clock })
                moments.asReversed().forEach { m -> MomentLine(m, times, if (m.home == null) null else (if (m.home) ev.home?.team else ev.away?.team)) }
            }
        }
        !hideScores && x != null && x.incidents.isNotEmpty() -> item(key = "ov:incidents") {
            ReadBlock {
                SectionHead(stringResource(R.string.msp_whats_happened))
                Spacer(Modifier.height(6.dp))
                val times = playTimeColumn(x.incidents.map { it.clock })
                x.incidents.asReversed().forEach { i ->
                    val team = sides.firstOrNull { it.team.id == i.teamId }?.team
                    val badge = when (i.kind) {
                        MatchIncidentKind.SCORE -> stringResource(R.string.iptv_sports_badge_score)
                        MatchIncidentKind.SUBSTITUTION -> stringResource(R.string.iptv_sports_badge_sub)
                        MatchIncidentKind.INJURY -> stringResource(R.string.iptv_sports_badge_inj)
                        MatchIncidentKind.TACTICAL_CHANGE -> stringResource(R.string.iptv_sports_badge_tac)
                        else -> null
                    }
                    EventLine(i.clock, times, badge, i.kind == MatchIncidentKind.SCORE, cardColor(i.kind), listOfNotNull(i.text, team?.name ?: i.teamAbbr).joinToString(" · "),
                        if (i.awayScore != null && i.homeScore != null) sport.scoreText(i.awayScore, i.homeScore) else null)
                }
            }
        }
        plays.isNotEmpty() -> item(key = "ov:plays") {
            ReadBlock {
                SectionHead(stringResource(R.string.msp_whats_happened))
                Spacer(Modifier.height(6.dp))
                val times = playTimeColumn(plays.map { it.clock })
                plays.asReversed().forEach { p ->
                    val text = when (p.textCode) {
                        "goal" -> stringResource(R.string.iptv_sports_moment_goal)
                        "score" -> stringResource(R.string.iptv_sports_play_score)
                        else -> p.text
                    } + (p.assist?.let { " " + stringResource(R.string.iptv_sports_moment_assist, it) } ?: "") +
                        (if (p.unassisted) " " + stringResource(R.string.iptv_sports_moment_unassisted) else "")
                    EventLine(p.clock, times, p.teamAbbr, false, null, text, if (p.awayScore != null && p.homeScore != null) sport.scoreText(p.awayScore, p.homeScore) else null)
                }
            }
        }
        !hideScores && ev.standings.isNotEmpty() -> item(key = "ov:standings") {
            ReadBlock {
                SectionHead(when {
                    sport == Sport.TENNIS -> stringResource(R.string.iptv_sports_matches)
                    sport == Sport.FIGHTING -> if (ev.state == GameState.PRE) stringResource(R.string.iptv_sports_fight_card) else stringResource(R.string.iptv_sports_results)
                    sport == Sport.GOLF -> if (ev.state == GameState.LIVE) stringResource(R.string.iptv_sports_leaderboard) else stringResource(R.string.iptv_sports_final_leaderboard)
                    ev.state == GameState.LIVE -> stringResource(R.string.iptv_sports_running_order)
                    else -> stringResource(R.string.iptv_sports_results)
                })
                Spacer(Modifier.height(6.dp))
                ev.standings.forEach { s ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        MuiText(s.pos, size = 15, color = Mui.Dim, modifier = Modifier.width(44.dp))
                        MuiText(s.name, size = 16, modifier = Modifier.weight(1f))
                        s.detail?.let { MuiText(it, size = 15, color = Mui.Dim) }
                    }
                }
            }
        }
    }
    if (!two && ev.sessions.isNotEmpty()) item(key = "ov:sessions") {
        ReadBlock {
            ev.sessions.take(8).forEach { se ->
                MuiText("${se.label} · ${formatClock(se.startMs, use24h)}", size = 16, color = if (se.race) Mui.Live else Mui.Dim, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
    if (!hideScores && x != null && x.lineups.isNotEmpty()) item(key = "ov:lineups") {
        Column {
            // Between full-width blocks: a full-width row of its own, so Up and Down don't pass over it.
            Box(Modifier.muiWideRow()) { MuiPill(stringResource(R.string.iptv_sports_tab_lineups), lineupsOpen, height = 40.dp, off = Mui.Raised, onClick = onLineups) }
            if (lineupsOpen) {
                Spacer(Modifier.height(10.dp))
                ReadBlock {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        x.lineups.forEach { l ->
                            Column(Modifier.weight(1f)) {
                                MuiText(listOfNotNull(l.team, l.formation).joinToString(" · "), size = 16, strong = true)
                                Spacer(Modifier.height(4.dp))
                                l.players.take(11).forEach { MuiText(it, size = 15, color = Color(0xFFC9CCD6)) }
                            }
                        }
                    }
                }
            }
        }
    }
    if (!hideScores && x != null && x.stats.isNotEmpty()) item(key = "ov:stats") {
        ReadBlock {
            SectionHead(stringResource(R.string.msp_stats))
            Spacer(Modifier.height(6.dp))
            val homeFirst = sides.firstOrNull()?.home == true
            val (lc, rc) = sideColors(ev, sides)
            x.stats.forEach { s ->
                val (lv, rv) = if (homeFirst) s.home to s.away else s.away to s.home
                val (ln, rn) = if (homeFirst) s.homeValue to s.awayValue else s.awayValue to s.homeValue
                Column(Modifier.padding(vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        MuiText(lv, size = 17, strong = true)
                        MuiText(s.label, size = 15, color = Mui.Dim, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                        MuiText(rv, size = 17, strong = true)
                    }
                    val total = (ln ?: 0.0) + (rn ?: 0.0)
                    Row(Modifier.fillMaxWidth().padding(top = 3.dp).height(5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        val lw = if (total > 0) ((ln ?: 0.0) / total).toFloat().coerceIn(0.03f, 0.97f) else 0.5f
                        Box(Modifier.weight(lw).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(lc))
                        Box(Modifier.weight(1f - lw).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(rc))
                    }
                }
            }
        }
    }
}

@Composable
private fun MomentLine(m: GameMoment, times: Dp, team: TeamInfo?) {
    if (m.kind == MomentKind.BREAK) {
        val text = when (m.breakCode) {
            "halftime" -> stringResource(R.string.iptv_sports_break_halftime)
            "second_half" -> stringResource(R.string.iptv_sports_break_second_half)
            "extra_time" -> stringResource(R.string.iptv_sports_break_extra_time)
            "penalties" -> stringResource(R.string.iptv_sports_break_penalties)
            "full_time" -> stringResource(R.string.iptv_sports_break_full_time)
            else -> m.title
        }
        MuiText(text.uppercase(Locale.getDefault()), size = 12, color = Mui.Dim, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
        return
    }
    val badge = when (m.kind) {
        MomentKind.GOAL -> stringResource(R.string.msp_goal).uppercase(Locale.getDefault())
        MomentKind.SUB -> stringResource(R.string.iptv_sports_badge_sub)
        MomentKind.INJURY -> stringResource(R.string.iptv_sports_badge_inj)
        MomentKind.TACTIC -> stringResource(R.string.iptv_sports_badge_tac)
        else -> null
    }
    val card = when (m.kind) { MomentKind.YELLOW -> Color(0xFFF2C230); MomentKind.RED -> Color(0xFFE5483C); else -> null }
    val title = when (m.titleCode) {
        "goal" -> stringResource(R.string.iptv_sports_moment_goal)
        "substitution" -> stringResource(R.string.iptv_sports_moment_substitution)
        else -> m.title
    }
    val detail = listOfNotNull(
        if (m.ownGoal) stringResource(R.string.iptv_sports_moment_own_goal) else null,
        m.assist?.let { stringResource(R.string.iptv_sports_moment_assist, it) },
        m.offPlayer?.let { stringResource(R.string.iptv_sports_moment_off, it) },
        m.detail,
    )
    EventLine(m.clock, times, badge, m.kind == MomentKind.GOAL, card, (listOf(title) + detail + listOfNotNull(team?.name)).joinToString(" · "), null)
}

private fun cardColor(k: MatchIncidentKind): Color? = when (k) {
    MatchIncidentKind.YELLOW_CARD -> Color(0xFFF2C230)
    MatchIncidentKind.RED_CARD -> Color(0xFFE5483C)
    MatchIncidentKind.CARD -> Color(0xFF9AA3B2)
    else -> null
}

private const val PLAY_TIME_SIZE = 15

/** The width of the time column in a list of what happened: every time whole ("2nd · 10:02"), and the texts after it in line. */
@Composable
private fun playTimeColumn(times: List<String>): Dp {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 0)
    val style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = PLAY_TIME_SIZE.sp)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    return remember(times, style, density, direction) {
        val widest = times.distinct().maxOfOrNull { measurer.measure(it, style, maxLines = 1, layoutDirection = direction, density = density).size.width } ?: 0
        playTimeColumnWidth(with(density) { widest.toDp() })
    }
}

/** 62 dp is enough for "67'"; longer times get their own width and a gap. Past 150 dp a time ends in "…" rather than squeeze the text. */
internal fun playTimeColumnWidth(widest: Dp): Dp = (widest + 14.dp).coerceIn(62.dp, 150.dp)

/** "63'  GOAL  Saka · Arsenal": the minute, a badge (or a card), what happened, and the score then. */
@Composable
private fun EventLine(clock: String, times: Dp, badge: String?, goal: Boolean, card: Color?, text: String, score: String?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        MuiText(clock, size = PLAY_TIME_SIZE, color = Color(0xFFC9CCD6), modifier = Modifier.width(times))
        Box(Modifier.width(64.dp), contentAlignment = Alignment.CenterStart) {
            when {
                card != null -> Box(Modifier.padding(start = 4.dp).size(width = 13.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(card))
                badge != null -> MuiText(badge, size = 11, strong = true, color = if (goal) Mui.onAccent else Mui.Text,
                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(if (goal) Mui.accent else Mui.Track).padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
        MuiText(text, size = 16, strong = goal, maxLines = 2, modifier = Modifier.weight(1f))
        score?.let { MuiPlayScore(it, size = 16, modifier = Modifier.padding(start = 8.dp)) }
    }
}

/** The two sides' colours, in the order the page shows them. */
@Composable
private fun sideColors(ev: SportsEvent, sides: List<Side>): Pair<Color, Color> {
    val a = sides.getOrNull(0)?.team?.let { rememberTeamPaint(it) } ?: Mui.accent
    val b = sides.getOrNull(1)?.team?.let { rememberTeamPaint(it) } ?: Mui.Track
    return a to (if (a == b) Mui.Track else b)
}

// ------------------------------------------------------------------ Form and Table (board 3)

/** The league table around this game: the group(s) holding its teams, and each team's form from it. */
private class TableCut(val groups: List<com.nuvio.tv.livetv.sports.StandingsGroup>, val mine: Set<String>, val formOf: Map<String, String>)

private fun tableFor(st: Standings, sides: List<Side>): TableCut? {
    if (sides.size != 2) return null
    val groups = st.groups.filter { g -> g.rows.any { r -> sides.any { sameTeam(r, it.team) } } }
    if (groups.isEmpty()) return null
    val mine = groups.flatMap { it.rows }.filter { r -> sides.any { sameTeam(r, it.team) } }.mapTo(HashSet()) { it.id }
    val formOf = sides.mapNotNull { sd -> groups.flatMap { it.rows }.firstOrNull { sameTeam(it, sd.team) }?.form?.takeIf { it.isNotBlank() }?.let { sd.team.name to it.takeLast(5) } }.toMap()
    return TableCut(groups, mine, formOf)
}

private fun LazyListScope.formTab(x: GameExtras?, sides: List<Side>, cut: TableCut?) {
    val rows: List<Pair<String, List<String>>> = x?.form?.takeIf { it.isNotEmpty() }?.map { it.team to it.results }
        ?: cut?.formOf?.map { (team, f) -> team to f.map { it.toString() } }.orEmpty()
    if (rows.isNotEmpty()) item(key = "fm:form") {
        ReadBlock {
            SectionHead(stringResource(R.string.iptv_sports_heading_form_last_five))
            Spacer(Modifier.height(8.dp))
            rows.forEach { (team, results) ->
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    MuiText(team, size = 17, strong = true, modifier = Modifier.width(170.dp))
                    results.takeLast(5).forEach { r ->
                        Box(
                            Modifier.padding(end = 6.dp).size(30.dp).clip(RoundedCornerShape(7.dp)).background(
                                when (r.uppercase(Locale.ROOT)) { "W" -> Color(0xFF2E9E5B); "L" -> Color(0xFFC0392B); else -> Color(0xFF5A5F6E) }
                            ),
                            contentAlignment = Alignment.Center,
                        ) { MuiText(r, size = 14, strong = true) }
                    }
                }
            }
        }
    }
    val meetings = x?.meetings.orEmpty()
    if (meetings.isNotEmpty()) item(key = "fm:meet") {
        ReadBlock {
            MuiText(stringResource(R.string.msp_last_meeting, meetings.first().text), size = 17, strong = true)
            if (meetings.size > 1) {
                Spacer(Modifier.height(10.dp))
                SectionHead(stringResource(R.string.iptv_sports_heading_last_meetings))
                Spacer(Modifier.height(4.dp))
                val fmt = remember { SimpleDateFormat("MMM yyyy", Locale.getDefault()) }
                meetings.drop(1).forEach { m ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        MuiText(m.dateMs?.let { fmt.format(Date(it)) } ?: "", size = 15, color = Mui.Dim, modifier = Modifier.width(110.dp))
                        MuiText(m.text, size = 15, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** The rows of a table the game page shows: around this game's teams ([mine], their places), all of them once [full]. */
internal fun shownTableRows(size: Int, mine: List<Int>, full: Boolean): IntRange {
    if (full || mine.isEmpty()) return 0 until size
    val from = (mine.min() - 2).coerceAtLeast(0)
    return from until maxOf(mine.max() + 3, from + 7).coerceAtMost(size)
}

/** Where the highlight goes when the full table opens: a row of a group, and which item of the page that row is. */
internal data class TableReveal(val group: Int, val row: Int, val itemIndex: Int)

/**
 * OK on the Full table button under [group], which is item [buttonIndex] of the page: the first row that was hidden
 * below it, or the last row when only the top was cut. [groups] are each group's size and the rows it showed.
 */
internal fun fullTableReveal(buttonIndex: Int, groups: List<Pair<Int, IntRange>>, group: Int): TableReveal {
    val (size, shown) = groups[group]
    // The groups above open as well: their hidden rows come in, their buttons go.
    val pushed = groups.take(group).sumOf { (n, rows) -> (n - rows.count()).let { hidden -> if (hidden > 0) hidden - 1 else 0 } }
    val row = (shown.last + 1).coerceAtMost(size - 1)
    return TableReveal(group, row, buttonIndex - shown.count() + pushed + row)
}

private fun tableButtonKey(group: String?) = "tb:more:$group"

private fun LazyListScope.tableTab(
    st: Standings?, cut: TableCut?, x: GameExtras?, full: Boolean,
    reveal: TableReveal?, revealReq: FocusRequester,
    onFull: (groups: List<Pair<Int, IntRange>>, group: Int) -> Unit,
) {
    if (st != null && cut != null) {
        val cols = st.columns.take(6)
        val shownRows = cut.groups.map { g -> g.rows.size to shownTableRows(g.rows.size, g.rows.indices.filter { g.rows[it].id in cut.mine }, full) }
        cut.groups.forEachIndexed { gi, g ->
            if (cut.groups.size > 1 || st.groups.size > 1) item(key = "tb:g:${g.name}") { SectionHead(g.name, Modifier.padding(top = 4.dp)) }
            item(key = "tb:h:${g.name}") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                    MuiText("#", size = 13, color = Mui.Dim, modifier = Modifier.width(36.dp))
                    MuiText(stringResource(R.string.iptv_sports_table_team), size = 13, color = Mui.Dim, modifier = Modifier.weight(1f))
                    cols.forEach { MuiText(it.label, size = 13, color = Mui.Dim, modifier = Modifier.width(50.dp)) }
                }
            }
            // Around this game's teams, Down for the whole table.
            val shown = shownRows[gi].second
            shown.forEach { ri ->
                val r = g.rows[ri]
                item(key = "tb:r:${g.name}:${r.id}") {
                    val mine = r.id in cut.mine
                    MuiFocusBox(Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), scale = 1f, ring = false, fill = Mui.Focus,
                        requester = if (reveal?.group == gi && reveal.row == ri) revealReq else null) { focused ->
                        Row(
                            Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (focused) Color.Transparent else if (mine) Mui.accent.copy(alpha = 0.16f) else Color.Transparent)
                                .drawBehind { r.zone?.let { drawRect(Color(it.color), size = Size(4.dp.toPx(), size.height)) } }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MuiText("${r.pos}", size = 15, color = if (mine) Mui.Text else Mui.Dim, modifier = Modifier.width(36.dp))
                            MuiText(r.name, size = 16, strong = mine, modifier = Modifier.weight(1f))
                            cols.forEach { c -> MuiText(r.values[c.key] ?: "", size = 15, strong = mine && c == cols.last(), modifier = Modifier.width(50.dp)) }
                        }
                    }
                }
            }
            if (!full && shown.count() < g.rows.size) item(key = tableButtonKey(g.name)) {
                Box(Modifier.muiWideRow()) { MuiPill(stringResource(R.string.msp_full_table), false, height = 40.dp, off = Mui.Raised, onClick = { onFull(shownRows, gi) }) }
            }
        }
        item(key = "tb:hint") { MuiText(if (full) stringResource(R.string.msp_table_shaded) else stringResource(R.string.msp_table_hint), size = 14, color = Mui.Dim) }
        return
    }
    // The game feed's own short table (no league table read yet).
    val t = x?.table.orEmpty()
    if (t.isEmpty()) return
    item(key = "tb:mini") {
        ReadBlock {
            val heads = when (x?.tableHeadCode) {
                "soccer" -> listOf(stringResource(R.string.iptv_sports_table_p), stringResource(R.string.iptv_sports_table_gd), stringResource(R.string.iptv_sports_table_pts))
                "us" -> listOf(stringResource(R.string.iptv_sports_table_w), stringResource(R.string.iptv_sports_table_l), stringResource(R.string.iptv_sports_table_pct))
                else -> x?.tableHead.orEmpty()
            }
            x?.tableTitle?.let { SectionHead(it); Spacer(Modifier.height(6.dp)) }
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(36.dp)); Spacer(Modifier.weight(1f))
                heads.forEach { MuiText(it, size = 13, color = Mui.Dim, modifier = Modifier.width(50.dp)) }
            }
            t.forEach { r ->
                r.group?.let { SectionHead(it, Modifier.padding(top = 8.dp, bottom = 2.dp)) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (r.mine) Mui.accent.copy(alpha = 0.16f) else Color.Transparent).padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MuiText(r.pos, size = 15, color = Mui.Dim, modifier = Modifier.width(36.dp))
                    MuiText(r.team, size = 16, strong = r.mine, modifier = Modifier.weight(1f))
                    listOf(r.a, r.b, r.c).forEach { MuiText(it, size = 15, strong = r.mine, modifier = Modifier.width(50.dp)) }
                }
            }
            Spacer(Modifier.height(6.dp))
            MuiText(stringResource(R.string.msp_table_shaded), size = 14, color = Mui.Dim)
        }
    }
}

// ------------------------------------------------------------------ Info (board 3)

private fun LazyListScope.infoTab(ev: SportsEvent, x: GameExtras?, use24h: Boolean, settings: com.nuvio.tv.livetv.sports.SportsSettings) {
    item(key = "in:all") {
        val ctx = LocalContext.current
        val sport = SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER
        val us = SportsCatalog.regionOf(settings) == "US"
        val rows = buildList {
            if (ev.hasTime) add((if (sport == Sport.FOOTBALL) stringResource(R.string.msp_kickoff) else stringResource(R.string.msp_starts)) to
                (SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(ev.startMs)) + " · " + formatClock(ev.startMs, use24h)))
            if (x != null) {
                listOfNotNull(x.venue, x.city).joinToString(", ").ifBlank { null }?.let { add(stringResource(R.string.msp_stadium) to it) }
                x.referee?.let { add(stringResource(R.string.msp_referee) to it) }
                x.attendance?.let { add(stringResource(R.string.msp_attendance) to String.format(Locale.getDefault(), "%,d", it)) }
                x.tempF?.let { f -> add(stringResource(R.string.msp_weather) to listOfNotNull(x.conditions, if (us) "$f°F" else "${Math.round((f - 32) / 1.8)}°C").joinToString(" · ")) }
            }
            if (settings.showSpread) com.nuvio.tv.livetv.sports.SportsSpreads.lines.collectAsStateWithLifecycle().value[ev.id]?.let { addAll(spreadRows(ctx, ev, it, settings.hideScores)) }
            if (ev.broadcasts.isNotEmpty()) add(stringResource(R.string.msp_on_tv) to ev.broadcasts.joinToString(" · "))
            ev.subtitle?.takeIf { it.isNotBlank() }?.let { add(stringResource(R.string.msp_round) to it) }
        }
        ReadBlock {
            rows.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    MuiText(k, size = 16, color = Mui.Dim, modifier = Modifier.width(150.dp))
                    MuiText(v, size = 16, maxLines = 2, modifier = Modifier.weight(1f))
                }
            }
            if (rows.isEmpty()) MuiText(cornerStatus(ctx, ev, use24h, settings.hideScores), size = 16, color = Mui.Dim)
        }
    }
}

// ------------------------------------------------------------------ Players and Win Chance

private fun LazyListScope.playersTab(x: GameExtras, sides: List<Side>) {
    item(key = "pl:all") {
        val colors = sides.associate { it.team.id to rememberTeamPaint(it.team) }
        ReadBlock {
            x.performers.groupBy { it.category }.forEach { (cat, list) ->
                SectionHead(cat, Modifier.padding(top = 4.dp, bottom = 2.dp))
                list.forEach { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(colors[p.teamId] ?: Mui.Track))
                        Spacer(Modifier.width(10.dp))
                        MuiText(p.name, size = 16, strong = true, modifier = Modifier.widthIn(max = 260.dp))
                        Spacer(Modifier.width(10.dp))
                        MuiText(p.line, size = 15, color = Mui.Dim, modifier = Modifier.weight(1f))
                    }
                }
            }
            if (x.standouts.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                x.standouts.forEach { s ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(colors[s.teamId] ?: Mui.Track))
                        Spacer(Modifier.width(10.dp))
                        MuiText(s.name, size = 15, modifier = Modifier.widthIn(max = 260.dp))
                        Spacer(Modifier.width(10.dp))
                        MuiText(s.line, size = 14, color = Mui.Dim, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun LazyListScope.chanceTab(ev: SportsEvent, x: GameExtras, sides: List<Side>) {
    item(key = "wc:all") {
        val home = sides.firstOrNull { it.home }
        val away = sides.firstOrNull { !it.home }
        val homeColor = home?.team?.let { rememberTeamPaint(it) } ?: Mui.accent
        val awayColor = away?.team?.let { rememberTeamPaint(it) } ?: Mui.Track
        ReadBlock {
            SectionHead(stringResource(R.string.iptv_sports_heading_win_probability))
            Spacer(Modifier.height(8.dp))
            val h = x.homeWin
            val a = x.awayWin
            if (h != null && a != null) {
                val ahead = if (h >= a) home else away
                MuiText("${ahead?.team?.name ?: ""} ${Math.round(maxOf(h, a))}%", size = 24, strong = true)
                Spacer(Modifier.height(8.dp))
                val parts = buildList {
                    add(Triple(h, homeColor, home?.team?.abbr ?: ""))
                    x.draw?.let { add(Triple(it, Mui.Track, stringResource(R.string.iptv_sports_draw_side))) }
                    add(Triple(a, if (awayColor == homeColor) Mui.Track else awayColor, away?.team?.abbr ?: ""))
                }.filter { it.first > 0.5 }
                Row(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(6.dp))) {
                    parts.forEach { (p, c, _) ->
                        Box(Modifier.weight(p.toFloat()).fillMaxHeight().background(c), contentAlignment = Alignment.Center) {
                            if (p >= 12) MuiText("${Math.round(p)}%", size = 12, strong = true)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    parts.forEach { (_, _, label) -> MuiText(label.uppercase(Locale.getDefault()), size = 12, color = Mui.Dim) }
                }
            }
            if (x.winHistory.size >= 2) {
                Spacer(Modifier.height(12.dp))
                val line = if (x.winHistory.last() >= 0.5f) homeColor else awayColor
                val mid = Color.White.copy(alpha = 0.15f)
                Canvas(Modifier.fillMaxWidth().height(80.dp)) {
                    val y = size.height / 2
                    drawLine(mid, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                    val path = Path()
                    x.winHistory.forEachIndexed { i, p ->
                        val px = size.width * i / (x.winHistory.size - 1)
                        val py = size.height * (1f - p.coerceIn(0f, 1f))
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    drawPath(path, line, style = Stroke(width = 4f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MuiText(stringResource(R.string.iptv_sports_win_start), size = 12, color = Mui.Dim)
                    MuiText(if (ev.state == GameState.LIVE) stringResource(R.string.iptv_sports_now_heading) else stringResource(R.string.iptv_sports_win_end), size = 12, color = Mui.Dim)
                }
            }
        }
    }
}
