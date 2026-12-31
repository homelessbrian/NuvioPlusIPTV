@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.calendar.keepFocusIn
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.inAppLanguage
import com.nuvio.tv.ui.util.dpadVerticalFastScroll
import com.nuvio.tv.ui.components.NuvioScrollDefaults
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Check
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.SettingsInputAntenna
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SportsBaseball
import androidx.compose.material.icons.filled.SportsBasketball
import androidx.compose.material.icons.filled.SportsCricket
import androidx.compose.material.icons.filled.SportsFootball
import androidx.compose.material.icons.filled.SportsGolf
import androidx.compose.material.icons.filled.SportsHockey
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material.icons.filled.SportsMotorsports
import androidx.compose.material.icons.filled.SportsRugby
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Star
import com.nuvio.tv.livetv.sports.EventArt
import com.nuvio.tv.livetv.sports.SportsFeeds
import com.nuvio.tv.livetv.sports.SportsImages
import java.lang.ref.WeakReference
import com.nuvio.tv.livetv.sports.SportsLeagueLogos
import com.nuvio.tv.livetv.sports.SportsLogoResolver
import com.nuvio.tv.livetv.sports.SportsPosters
import com.nuvio.tv.livetv.sports.SportsRows
import com.nuvio.tv.livetv.sports.SportsLogoImage
import com.nuvio.tv.livetv.sports.SportsMatchMarks
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.core.image.PlaybackDecodeGate
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.modern.ModernPrefs
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.sports.CHIP_ALL
import com.nuvio.tv.livetv.sports.CHIP_MINE
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.Side
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsLaunch
import com.nuvio.tv.livetv.sports.SportsPageQuery
import com.nuvio.tv.livetv.sports.SportsRepository
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.sports.Standings
import com.nuvio.tv.livetv.sports.TeamInfo
import com.nuvio.tv.livetv.sports.cornerStatus
import com.nuvio.tv.livetv.sports.sportsPageFor
import com.nuvio.tv.livetv.sports.startLabel
import com.nuvio.tv.livetv.sports.teamColor
import com.nuvio.tv.livetv.ui.formatClock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer as drawRecorded
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.IntSize

// The card in design dp (the 1200 dp design width), so the screen scale (MuiScale) carries it to any TV or monitor with the
// same proportions. Sized so five cards sit across and two rows of games fit under My Sports' top section (was 248 x 137).
internal val CARD_W = 200.dp
internal val CARD_H = 110.dp
internal val CARD_R = 15.dp
private val gameCardShape = RoundedCornerShape(CARD_R)
internal val CARD_GAP = 18.dp
/** League circle: 158 px at 1920 px wide. */
private val LEAGUE_D = 99.dp

/**
 * Modern Sports (Settings > Live TV > Look > Modern Interface), written from scratch for the design.
 * Views: My Sports / All Events / Live (games by day), Tables, All leagues; OK on a game opens its
 * drawer (channels that show it, replays and highlights, reminders, follow). It reads the same
 * scores, channel matching, tables, follows and videos as before (SportsViewModel / SportsRepository).
 */
@Composable
internal fun MuiSportsScreen(
    onOpenLive: () -> Unit,
    onReturnTo: (String) -> Unit,
    /** Opens a game's channel in Multiview (same as the classic Sports page). */
    onOpenMultiview: (String?) -> Unit = {},
    /** A finished game's recording, full screen in Live TV's player (Back comes back here). */
    onPlayRecording: (String) -> Unit = {},
    /** Add-ons (from a finished game's Nuvio Live Sports suggestion). */
    onOpenAddons: () -> Unit = {},
    /** Settings › Sports (the round gear in the top bar). */
    onOpenSettings: () -> Unit = {},
    /** True while the floating navigation pill sits in the top-left corner: the top bar starts after it. */
    reserveNavPill: Boolean = false,
    viewModel: SportsViewModel = hiltViewModel(),
) {
    val vm = viewModel
    // Back from Live TV: the game it was watched from (its card gets the highlight) and, after a replay or highlight
    // played from that game's page, the replay (the page opens again with the highlight on it, as on the classic page).
    val returnEvent = remember { SportsLaunch.takeFocusEvent()?.also { ReturnCard.id = it } }
    val returnReplay = remember { SportsLaunch.takeLastReplay()?.takeIf { returnEvent != null } }
    val events by vm.events.collectAsStateWithLifecycle()
    val knownNow by vm.known.collectAsStateWithLifecycle()
    val matches by vm.matches.collectAsStateWithLifecycle()
    val follows by vm.follows.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val use24h by vm.use24h.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val raw by vm.pageData.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val known = if (raw == null && knownNow.isEmpty()) LastShown.known(profile) else knownNow

    // The past days (back to DAYS_BACK) can be picked too, as in the classic look.
    var day by rememberSaveable { mutableIntStateOf(0) }
    var gameOpener by remember { mutableStateOf<FocusRequester?>(null) }
    if (day < -SportsRepository.DAYS_BACK) day = 0
    var chipSaved by rememberSaveable { mutableStateOf<String?>(null) }
    var sportPick by rememberSaveable { mutableStateOf<String?>(null) }
    var leaguePick by rememberSaveable { mutableStateOf<String?>(null) }
    var view by rememberSaveable { mutableStateOf("home") }
    var tableLeague by rememberSaveable { mutableStateOf<String?>(null) }
    var drawer by remember { mutableStateOf<SportsEvent?>(null) }
    // OK on a team in a table: its card (where it stands, its form, now / next game, Follow, all its games).
    var tableTeam by remember { mutableStateOf<Triple<String, com.nuvio.tv.livetv.sports.StandingsRow, com.nuvio.tv.livetv.sports.Standings>?>(null) }
    var followOpen by remember { mutableStateOf(false) }
    var followTab by remember { mutableStateOf(MuiFollowTab.TEAMS) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Long OK on a sport in the top bar (or a league in My Sports) opens a small "move" menu.
    var sportOrder by remember { mutableStateOf(MuiOrder.load(ctx)) }
    var moveSport by remember { mutableStateOf<Sport?>(null) }
    var sportHidden by remember { mutableStateOf(MuiOrder.loadHidden(ctx)) }
    var manageOpen by remember { mutableStateOf(false) }
    var pillMenu by remember { mutableStateOf<String?>(null) }
    var ufcEvent by remember { mutableStateOf<SportsEvent?>(null) }
    // The UFC event last opened, and whether from the big picture at the top: Back puts the highlight on it again.
    var ufcOpened by remember { mutableStateOf<UfcOpened?>(null) }
    var ufcReturn by remember { mutableStateOf<UfcOpened?>(null) }
    var moveLeague by remember { mutableStateOf<League?>(null) }
    var networkMenu by remember { mutableStateOf<com.nuvio.tv.livetv.sports.NetworkTile?>(null) }
    var networkPick by remember { mutableStateOf<com.nuvio.tv.livetv.sports.LeagueNetwork?>(null) }
    // The card designs, shown once per profile: after Pick Your Teams on a first visit, otherwise when Sports opens.
    var styleOpen by remember { mutableStateOf(false) }
    val pickerScope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(Unit) {
        if (vm.isFirstVisit()) { followTab = MuiFollowTab.TEAMS; followOpen = true }
    }

    val chip = chipSaved ?: if (follows.isEmpty) CHIP_ALL else CHIP_MINE
    val query = SportsPageQuery(day, chip, sportPick, null, leaguePick)
    LaunchedEffect(query) { vm.setPageQuery(query) }
    // The view model keeps a few prepared pages; use this one, for this profile.
    val data = sportsPageFor(query, raw?.takeIf { it.profile == profile }?.let { it.pages[query] ?: it.current })
        ?: if (raw == null) LastShown.page(query, profile) else null
    androidx.compose.runtime.SideEffect { if (raw != null) LastShown.keep(known, data, profile) }

    val pageFocus = remember { FocusRequester() }
    val firstPill = remember { FocusRequester() }
    val rightToLeft = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    var pageFocused by remember { mutableStateOf(false) }
    val leftOn = rememberLeftOn { drawer?.id ?: if (pageFocused) ReturnCard.current.orEmpty() else null }
    remember(leftOn) { leftOn.card.also { if (it != null && returnEvent == null) ReturnCard.id = it } }
    LaunchedEffect(Unit) {
        // Not on the way back from a game or into one: it asks the next time then.
        if (returnEvent != null || SportsLaunch.peekOpenEvent() != null || vm.isFirstVisit() || !vm.asksCardStyle()) return@LaunchedEffect
        // Once the page has the highlight, so it can't take it from the pop-up.
        kotlinx.coroutines.withTimeoutOrNull(4_000L) { snapshotFlow { pageFocused }.first { it } }
        if (drawer == null && !followOpen) styleOpen = true
    }
    LaunchedEffect(leftOn) {
        if (leftOn.place == null || returnEvent != null) return@LaunchedEffect
        // The card takes the highlight back once its row is there. Whatever has it by then keeps it.
        if (leftOn.card != null) kotlinx.coroutines.withTimeoutOrNull(RETURN_WAIT_MS) {
            androidx.compose.runtime.snapshotFlow { pageFocused }.first { it }
        } else androidx.compose.runtime.withFrameNanos { }
        if (ReturnCard.id == leftOn.card) ReturnCard.id = null
        if (!pageFocused) runCatching { (if (rightToLeft) firstPill else pageFocus).requestFocus() }
    }

    DisposableEffect(Unit) {
        vm.repo.setViewing(true)
        onDispose { vm.repo.setViewing(false); vm.repo.focusLeague(null) }
    }
    // The logo answers and the bundled crest index, read once in the background (the first card used to read them on the
    // screen thread), so crests seen before are there on the first frame.
    LaunchedEffect(Unit) { runCatching { SportsLogoResolver.warm(ctx) } }
    // A league page: its league is asked for straight away (and kept fresh while open). Until its games have been read the
    // page says it is loading (never "No ... matches" before it knows), for 20 seconds at most.
    val readyLeagues = vm.repo.readyLeagues.collectAsStateWithLifecycle()
    LaunchedEffect(leaguePick) { vm.repo.focusLeague(leaguePick) }
    var leagueWaitOver by remember(leaguePick, sportPick) { mutableStateOf(false) }
    LaunchedEffect(leaguePick, sportPick) { delay(LEAGUE_WAIT_MS); leagueWaitOver = true }
    // Read through derivedStateOf: the screen recomposes when this page's answer flips, not each time any league is read.
    val pageLeague = data?.league; val pageSport = data?.allSport; val pageSportLeagues = data?.sportLeagues
    val leagueLoading by remember(pageLeague, pageSport, pageSportLeagues) {
        androidx.compose.runtime.derivedStateOf { data?.let { leaguePending(vm, it, readyLeagues.value) } == true }
    }
    // The Table button: shown only for a league known to have a table; an unknown league is checked once, after a moment.
    val tableFor = data?.league
    var leagueHasTable by remember(tableFor) { mutableStateOf(tableFor?.let { vm.repo.tableSupport(it) } == true) }
    LaunchedEffect(tableFor) {
        val id = tableFor ?: return@LaunchedEffect
        if (vm.repo.tableSupport(id) == null) delay(1_500)
        leagueHasTable = runCatching { vm.repo.checkTable(id) }.getOrDefault(false)
    }
    // A game opened from another page (the Calendar, a reminder): its drawer opens straight away.
    var origin by remember { mutableStateOf<SportsLaunch.Origin?>(null) }
    LaunchedEffect(known, events) {
        // Only take the open request once the game is actually loaded: taking it first
        // would lose it while the list is still empty and the drawer would never open.
        val id = SportsLaunch.peekOpenEvent() ?: return@LaunchedEffect
        val found = known.firstOrNull { it.id == id } ?: events.firstOrNull { it.id == id } ?: return@LaunchedEffect
        SportsLaunch.takeOpenEvent()
        origin = SportsLaunch.takeOpenFrom()
        drawer = found
    }
    // Back from a replay or highlight: its game page again (once the game is loaded), highlight on that replay.
    var replayReopened by remember { mutableStateOf(returnReplay == null) }
    LaunchedEffect(known, events) {
        if (replayReopened) return@LaunchedEffect
        val id = returnEvent ?: return@LaunchedEffect
        val found = known.firstOrNull { it.id == id } ?: events.firstOrNull { it.id == id } ?: return@LaunchedEffect
        replayReopened = true
        if (drawer == null) drawer = found
    }
    BackHandler(enabled = origin != null && drawer == null) { origin?.let { onReturnTo(it.route) } }

    fun watch(ev: SportsEvent, m: ChannelMatch) {
        SportsLaunch.openedFromSports(ev.id)
        vm.watch(m)
        onOpenLive()
    }

    // Hold Back: full screen on what plays in the video window, like the guide. Nothing playing: Back works as usual.
    val hostActivity = ctx as? com.nuvio.tv.MainActivity
    val window by vm.sportsWindow.collectAsStateWithLifecycle()
    var backStartedHere by remember { mutableStateOf(false) }
    fun backToFullscreen() {
        val current = window ?: return
        SportsLaunch.openedFromSports(current.eventId)
        com.nuvio.tv.livetv.ui.LiveTvFullscreen.request()
        onOpenLive()
    }

    /**
     * Game Autoplay (Settings › Sports › Watching), as on the classic Sports page: with it on, OK on a live game goes
     * straight to full screen on the channel it picks; when it can't pick one, the game page opens instead.
     */
    var autoplayGame by remember { mutableStateOf<SportsEvent?>(null) }
    val autoplayPickSource = stringResource(R.string.iptv_sports_autoplay_pick_source)
    fun openGame(ev: SportsEvent) {
        if (settings.gameAutoplay != com.nuvio.tv.livetv.sports.SportsAutoplayMode.OFF && ev.state == GameState.LIVE) autoplayGame = ev
        else drawer = ev
    }
    val autoplayLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(autoplayLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) autoplayGame = null
        }
        autoplayLifecycle.lifecycle.addObserver(observer)
        onDispose { autoplayLifecycle.lifecycle.removeObserver(observer) }
    }
    // Back on the Sports page opens the side menu (like the other menu pages), not Home. Pages and menus drawn over it
    // take Back themselves first; a game opened from another page (the Calendar) still goes back there.
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current
    val sidebarOpen = com.nuvio.tv.LocalSidebarExpanded.current
    val rowBack = rememberMuiRowBack()
    val openedAt = remember { android.os.SystemClock.uptimeMillis() }
    BackHandler(enabled = !sidebarOpen && origin == null && drawer == null && !followOpen && !manageOpen && tableTeam == null &&
        moveSport == null && moveLeague == null && pillMenu == null && networkMenu == null && networkPick == null && ufcEvent == null && autoplayGame == null) {
        // Android 16: letting go of the Back that left full screen for this page.
        if (MuiFullScreenExit.samePress(hostActivity?.longPressBackHeld?.value == true, android.os.SystemClock.uptimeMillis() - openedAt)) return@BackHandler
        // All Events game rows leave Back to the sidebar. My Sports rows still register their own starting card.
        if (!rowBack()) openSidebar()
    }

    // Back while the game's channel is still being looked for: stay here instead of being taken to it.
    BackHandler(enabled = autoplayGame != null) { autoplayGame = null }

    LaunchedEffect(autoplayGame) {
        val ev = autoplayGame ?: return@LaunchedEffect
        val candidates = matches[ev.id].orEmpty().ifEmpty {
            vm.repo.findChannelsNow(ev)
            kotlinx.coroutines.withTimeoutOrNull(6_000L) {
                vm.matches.first { !it[ev.id].isNullOrEmpty() }[ev.id].orEmpty()
            }.orEmpty()
        }
        val picked = vm.autoplaySource(ev, candidates, settings.gameAutoplay, settings.gameAutoplayChecks)
        val started = picked != null && vm.startAutoplay(ev, picked)
        autoplayGame = null
        if (started) onOpenLive() else {
            drawer = ev
            if (picked == null) com.nuvio.tv.livetv.record.LiveTvNotice.show(autoplayPickSource)
        }
    }

    /**
     * Hold OK on a game card (boards 35 and 34): its best channel plays in the Sports video window (with the window
     * off in Sports settings: full screen). A game none of your channels has opens its game page instead.
     */
    fun holdPlay(ev: SportsEvent) {
        val m = matches[ev.id].orEmpty().maxByOrNull { it.score }
        when {
            m == null || ev.state == GameState.POST -> drawer = ev
            !settings.videoWindow -> watch(ev, m)
            else -> {
                SportsLaunch.openedFromSports(ev.id)
                SportsLaunch.pickGame(ev.id, m.channel.key)
                vm.playHere(m)
            }
        }
    }

    // With Game Autoplay on, OK plays and holding OK is the way to the game's page (channels, table, info).
    // With it off, OK already opens the page, so holding OK keeps playing the game in the video window.
    val okPlays = settings.gameAutoplay != com.nuvio.tv.livetv.sports.SportsAutoplayMode.OFF
    fun holdGame(ev: SportsEvent, opener: FocusRequester) {
        if (okPlays && ev.state == GameState.LIVE) {
            gameOpener = opener
            drawer = ev
        } else holdPlay(ev)
    }

    val sportsActive = remember(settings, follows) {
        val active = vm.repo.activeLeagues(settings, follows).filter { !it.guideOnly }.map { it.sport }.toSet()
        SportsCatalog.sportsOrder(settings).filter { it in active }
    }
    // Your own order (set with a long OK) first, the region's order for the rest.
    val sportsInBar = remember(sportsActive, sportOrder, sportHidden) {
        sportsActive.filter { it.name !in sportHidden }.sortedBy { sp -> sportOrder.indexOf(sp.name).let { i -> if (i < 0) 999 else i } }
    }
    val dayRange = remember(day, now / 3_600_000L) { vm.repo.dayStart(day) to vm.repo.dayStart(day + 1) }
    val showTables = TABLES_PILL !in sportHidden
    val showAll = ALL_PILL !in sportHidden
    val showUfc = UFC_PILL !in sportHidden
    // A pill taken out of the bar while it is the page on screen: back to My Sports.
    LaunchedEffect(showTables, showAll, showUfc) {
        if (!showUfc && view == "ufc") { view = "home"; ufcEvent = null }
        if (!showAll && chipSaved == CHIP_ALL && sportPick == null) { chipSaved = CHIP_MINE; leaguePick = null }
    }

    // Read the app setting before the shorter horizontal animation is installed.
    val verticalAnimation = sportsVerticalAnimation(LocalBringIntoViewSpec.current, ModernPrefs.animationsOn && !settings.jumpBetweenCards)
    val backdropPage = remember { BackdropPage() }
    androidx.compose.runtime.CompositionLocalProvider(LocalCardsJump provides settings.jumpBetweenCards) {
    MuiTheme {
    MuiScrollSpec {
        MuiScale {
        // Design frame: the same start margin as Live TV, pills 27 from the top. Nothing is padded on the right
        // for the card rows: they run to the edge of the screen so you can see there is more to scroll to.
        Column(Modifier.fillMaxSize().muiKeySound().muiScreenBackground().onPlaced { backdropPage.place = it }.muiTopBarInset(reserveNavPill, 27.dp, 50.dp).padding(start = MuiMargin).muiHoldLeftStopsAtEdge()
            .onPreviewKeyEvent { e ->
                // Play / Pause (as on the classic page): pauses or resumes what plays in the video window.
                if (e.key == Key.MediaPlayPause || e.key == Key.MediaPlay || e.key == Key.MediaPause) {
                    if (!settings.videoWindow || window == null) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) vm.togglePreviewPause()
                    return@onPreviewKeyEvent true
                }
                if (e.key != Key.Back) return@onPreviewKeyEvent false
                val native = e.nativeKeyEvent
                val canGo = settings.videoWindow && window != null && drawer == null && !followOpen
                when {
                    e.type == KeyEventType.KeyDown && native.repeatCount == 0 && !native.isLongPress -> { backStartedHere = true; false }
                    // Remotes that repeat a held button: go while it is still held; letting go is not also a Back.
                    e.type == KeyEventType.KeyDown -> {
                        if (!backStartedHere || !canGo) return@onPreviewKeyEvent false
                        backStartedHere = false
                        hostActivity?.longPressBackHeld?.value = true
                        backToFullscreen()
                        true
                    }
                    // Remotes that do not repeat: half a second or more counts as a hold, judged on release.
                    e.type == KeyEventType.KeyUp -> {
                        val started = backStartedHere
                        backStartedHere = false
                        if (started && canGo && native.eventTime - native.downTime >= 500) { backToFullscreen(); true } else false
                    }
                    else -> false
                }
            }
            // While a drawer (or the follow list) is open nothing on the page behind can take focus, however focus got lost.
            .focusProperties {
                enter = { from ->
                    // When whatever had the highlight goes away (the side menu, a game's drawer), Android asks for the item
                    // nearest the top left, as if Down was pressed. In Arabic and Hebrew that is the settings button at the
                    // end of the bar, so there it goes to My Sports by name. A card asked for by name (Enter) still gets it.
                    val byName = from == FocusDirection.Enter
                    when {
                        drawer != null || followOpen -> FocusRequester.Cancel
                        rightToLeft && !byName -> firstPill
                        else -> FocusRequester.Default
                    }
                }
            }
            .focusRequester(pageFocus).onFocusChanged { pageFocused = it.hasFocus }
            .focusGroup()) {
          // While a game's drawer is open the page behind it stays in place (and comes back as it was), seen
          // through a soft dark veil (see MuiMatchDrawer) so the drawer reads as the thing in front.
          Box(Modifier.fillMaxSize()) {
          Column(Modifier.fillMaxSize()) {
            // ---- top bar: it starts after the navigation pill's measured edge and runs to the right edge
            Row(Modifier.fillMaxWidth().height(50.dp).muiNavPillInset(reserveNavPill, MuiMargin)
                .onPreviewKeyEvent { e ->
                    e.key == Key.DirectionUp && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount > 0
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val barState = androidx.compose.foundation.lazy.rememberLazyListState()
                // The pills fade out where they run past either edge, on the side that has more (no hard cut).
                val barBefore by remember(barState) { androidx.compose.runtime.derivedStateOf { barState.canScrollBackward } }
                val barAfter by remember(barState) { androidx.compose.runtime.derivedStateOf { barState.canScrollForward } }
                // My Sports, All Events and League Networks always show their names and stay put: only the sport
                // icons after them scroll, so these three are never pushed off the screen.
                // Hold OK on My Sports: which buttons the top bar shows.
                Row(Modifier.padding(start = 8.dp, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    MuiPill(stringResource(R.string.mui_my_sports), view == "home" && chip == CHIP_MINE, requester = firstPill, vector = Icons.Filled.Star, height = MuiTopBarHeight,
                        onLong = { manageOpen = true },
                        onClick = { chipSaved = CHIP_MINE; view = "home"; sportPick = null; leaguePick = null })
                    if (showAll) MuiPill(stringResource(R.string.mui_all_events), view == "home" && chip == CHIP_ALL && sportPick == null, vector = Icons.Filled.Schedule, height = MuiTopBarHeight,
                        onLong = { pillMenu = ALL_PILL },
                        onClick = { chipSaved = CHIP_ALL; view = "home"; sportPick = null; leaguePick = null })
                    // Each league's own channel (board 5): sits with My Sports and All Events, always showing its name.
                    MuiPill(stringResource(R.string.iptv_sports_league_networks), view == "networks", vector = Icons.Outlined.SettingsInputAntenna, height = MuiTopBarHeight,
                        onClick = { view = "networks"; sportPick = null; leaguePick = null })
                }
                LazyRow(
                    Modifier.weight(1f).muiEdgeFade(start = if (barBefore) muiFade(small = true) else 0.dp, end = if (barAfter) muiFade(small = true) else 0.dp),
                    state = barState, horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(start = 9.dp, end = 48.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    // The sports are round icons (the picked one shows its name, the others theirs while highlighted).
                    items(sportsInBar, key = { it.name }) { sp ->
                        MuiTopRound(sportVector(sp), stringResource(sp.labelRes), selected = (view == "home" && chip == CHIP_ALL && sportPick == sp.name), showName = (view == "home" && chip == CHIP_ALL && sportPick == sp.name),
                            onLong = { moveSport = sp },
                            onClick = { chipSaved = CHIP_ALL; view = "home"; sportPick = sp.name; leaguePick = null })
                    }
                    // The UFC page (its own events, trailers and posters), as in the design.
                    if (showUfc) item { MuiTopRound(Icons.Filled.SportsMma, "UFC", selected = (view == "ufc"), showName = (view == "ufc"),
                        onLong = { pillMenu = UFC_PILL },
                        onClick = { chipSaved = CHIP_ALL; view = "ufc"; ufcEvent = null; sportPick = null; leaguePick = null }) }
                }
                // Round buttons on the right (boards 5 and 19): each shows its name while highlighted.
                Row(horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap), verticalAlignment = Alignment.CenterVertically) {
                    MuiTopRound(Icons.Filled.EmojiEvents, stringResource(R.string.mui_tables), selected = view == "tables") { view = "tables" }
                    MuiTopRound(if (settings.hideScores) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        if (settings.hideScores) stringResource(R.string.sports_hub_show_scores) else stringResource(R.string.sports_hub_hide_scores),
                        selected = settings.hideScores) { vm.repo.updateSettings { it.copy(hideScores = !it.hideScores) } }
                    MuiTopRound(Icons.Outlined.GridView, stringResource(R.string.mui_multiview)) { onOpenMultiview(vm.prepareMultiview()) }
                    MuiTopRound(Icons.Filled.StarBorder, stringResource(R.string.mui_follow)) { followTab = MuiFollowTab.TEAMS; followOpen = true }
                    MuiTopRound(Icons.Filled.Settings, stringResource(R.string.msp_sports_settings)) { onOpenSettings() }
                    // As on the classic page: only when the scores haven't updated for a while does the bar say how old they
                    // are; while today's games are being matched to your channels, it says so.
                    val updatedAt by vm.updatedAt.collectAsStateWithLifecycle()
                    val matching by vm.matching.collectAsStateWithLifecycle()
                    val stale = !loading && updatedAt > 0L && now - updatedAt > 10 * 60_000L
                    val note = when {
                        stale -> stringResource(R.string.iptv_sports_scores_updated_ago, com.nuvio.tv.livetv.sports.SportsStale.ageText(ctx, now - updatedAt))
                        matching -> stringResource(R.string.iptv_sports_finding_channels)
                        else -> null
                    }
                    if (note != null) MuiText(note, size = 14, color = if (stale) Mui.Live else Mui.Dim, modifier = Modifier.padding(start = 8.dp))
                    MuiBarClock(formatClock(now, use24h), Modifier.padding(start = MuiTopBarClockGap - MuiTopBarGap, end = MuiMargin))
                }
            }
            Spacer(Modifier.height(24.dp))

            // The UFC league (from its circle or the fighting sport) opens the UFC page too: hero, trailers and posters.
            val effView = if (view == "home" && chip != CHIP_MINE && leaguePick == UFC_LEAGUE_ID) "ufc" else view
            when (effView) {
                "tables" -> MuiTables(vm, tableLeague, follows, onMenu = { moveLeague = it }, onTeam = { lid, row, table -> tableTeam = Triple(lid, row, table) }) { tableLeague = it }
                "networks" -> MuiLeagueNetworks(vm, settings, now, use24h, onWatchFull = { ch -> SportsLaunch.openedFromSports(null); vm.watchChannel(ch); onOpenLive() },
                    onMenu = { networkMenu = it }, onPick = { networkPick = it })
                "ufc" -> {
                    val ufcEvents = remember(events, known) { (known + events).distinctBy { it.id } }
                    val open = ufcEvent?.let { latestCopy(it, known, events) }
                    if (open == null) MuiUfcPage(vm, ufcEvents, now, use24h, back = ufcReturn, onReturned = { ufcReturn = null },
                        onOpen = { ev, hero -> ufcOpened = UfcOpened(ev.id, hero); ufcEvent = ev }, onWatch = { ev, m -> watch(ev, m) },
                        onPlayClip = { clip -> SportsLaunch.openedFromSports(clip.id); vm.playReplay(com.nuvio.tv.livetv.sports.SportsVideos.match(clip.asVideo()), eventId = null) { onOpenLive() } })
                    else MuiUfcEventPage(vm, open, use24h, onBack = { ufcReturn = ufcOpened; ufcEvent = null },
                        onWatch = { m -> watch(open, m) },
                        onWatchHighlight = { m -> SportsLaunch.openedFromSports(open.id); vm.playReplay(m, open.id) { onOpenLive() } })
                }
                "leagues" -> MuiLeagues(vm, settings, follows, sportPick, onMenu = { moveLeague = it },
                    onOpen = { l -> chipSaved = CHIP_ALL; sportPick = l.sport.name; leaguePick = l.id; view = "home" })
                else -> {
                    // The day row is only as wide as the games under it (it stops where the panel on the right starts), as it
                    // was before the past days came back; the day you are on sits in the middle of it.
                    if (chip != CHIP_MINE) DayPills(vm.repo, day, Modifier.padding(end = SIDE_PANEL_ROOM)) { day = it }

                    val d = data
                    val spreads = if (settings.showSpread) com.nuvio.tv.livetv.sports.SportsSpreads.lines.collectAsStateWithLifecycle().value else null
                    androidx.compose.runtime.CompositionLocalProvider(LocalReadSportsCards provides rememberSportsReader(), LocalPlainGameRows provides settings.plainGameRows, LocalBackdropPage provides backdropPage, LocalSpreads provides spreads) {
                    when {
                        d == null -> Note(if (loading) stringResource(R.string.mui_loading_scores) else (problem ?: stringResource(R.string.mui_loading)))
                        chip == CHIP_MINE -> MyRows(vm, d, follows, matches, now, use24h, settings.hideScores, verticalAnimation, onOpen = { event, opener ->
                                gameOpener = opener
                                openGame(event)
                            }, onFollow = { followTab = MuiFollowTab.TEAMS; followOpen = true },
                            // One video surface at a time: while a game page is open, its own window shows the video.
                            videoOn = settings.videoWindow && drawer == null, events = remember(known, events) { (known + events).distinctBy { it.id } },
                            onFullScreen = { com.nuvio.tv.livetv.ui.LiveTvFullscreen.request(); onOpenLive() },
                            onGamePage = { event, opener -> gameOpener = opener; drawer = event },
                            onHold = { ev, opener -> holdGame(ev, opener) },
                            onLeague = { l -> chipSaved = CHIP_ALL; sportPick = l.sport.name; leaguePick = l.id },
                            onMoveLeague = { moveLeague = it })
                        else -> Sections(d, matches, now, use24h, settings.hideScores, problem, verticalAnimation, okPlays = okPlays, videoWindow = settings.videoWindow,
                            highlights = { l -> HighlightsRow(l, settings.hideScores) { clip -> SportsLaunch.openedFromSports(clip.id); vm.playReplay(com.nuvio.tv.livetv.sports.SportsVideos.match(clip.asVideo()), eventId = null) { onOpenLive() } } },
                            reminders = remember(follows) { follows.reminders.mapTo(HashSet()) { it.eventId } },
                            allEvents = events, dayRange = dayRange,
                            onOpen = { event, opener ->
                                gameOpener = opener
                                openGame(event)
                            },
                            onLeague = { leaguePick = it.id },
                            onSeeAll = { view = "leagues" },
                            onTable = { id -> tableLeague = id; view = "tables" },
                            pending = leagueLoading && !leagueWaitOver,
                            hasTable = leagueHasTable,
                            panel = { hl, m -> MuiSportsSidePanel(vm, hl, remember(known, events) { (known + events).distinctBy { it.id } }, matches, follows, now, use24h, settings.hideScores, settings.videoWindow && drawer == null, m) },
                            onHold = { ev, opener -> holdGame(ev, opener) })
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

    LaunchedEffect(drawer) {
        if (drawer == null) {
            val opener = gameOpener ?: return@LaunchedEffect
            gameOpener = null
            androidx.compose.runtime.withFrameNanos { }
            runCatching { opener.requestFocus() }
        }
    }

    moveSport?.let { sp ->
        val list = sportsInBar.map { it.name }
        val i = list.indexOf(sp.name)
        MuiReorderMenu(
            title = stringResource(sp.labelRes), subtitle = stringResource(R.string.mui_order_in_the_top_bar), backLabel = stringResource(R.string.mui_move_left), forwardLabel = stringResource(R.string.mui_move_right),
            canBack = i > 0, canForward = i in 0 until list.lastIndex,
            onMove = { delta ->
                val to = i + delta
                if (i >= 0 && to in list.indices) {
                    val m = list.toMutableList()
                    java.util.Collections.swap(m, i, to)
                    // Sports past the five shown keep their place after these.
                    sportOrder = m + sportsActive.map { it.name }.filter { it !in m }
                    MuiOrder.save(ctx, sportOrder)
                }
            },
            onClose = { moveSport = null },
            extra = listOf(
                MuiItem(stringResource(R.string.mui_remove_sport), hint = stringResource(R.string.mui_remove_sport_hint), icon = Icons.Filled.VisibilityOff) {
                    sportHidden = sportHidden + sp.name
                    MuiOrder.saveHidden(ctx, sportHidden)
                    if (sportPick == sp.name) { sportPick = null; leaguePick = null }
                    moveSport = null
                },
            ),
        )
    }
    if (manageOpen) {
        fun toggle(key: String) {
            sportHidden = if (key in sportHidden) sportHidden - key else sportHidden + key
            MuiOrder.saveHidden(ctx, sportHidden)
            if (key in sportHidden && sportPick == key) { sportPick = null; leaguePick = null }
        }
        val inTheBar = stringResource(R.string.mui_in_the_bar)
        val notInTheBar = stringResource(R.string.mui_not_in_the_bar)
        MuiMenu(
            title = stringResource(R.string.mui_top_bar), subtitle = stringResource(R.string.mui_top_bar_hint), onClose = { manageOpen = false },
            items = buildList {
                add(MuiItem(stringResource(R.string.mui_all_events), hint = if (showAll) inTheBar else notInTheBar, selected = showAll, icon = Icons.Filled.Schedule) { toggle(ALL_PILL) })
                add(MuiItem("UFC", hint = if (showUfc) inTheBar else notInTheBar, selected = showUfc, icon = Icons.Filled.SportsMma) { toggle(UFC_PILL) })
                sportsActive.forEach { sp ->
                    val inBar = sp.name !in sportHidden
                    add(MuiItem(stringResource(sp.labelRes), hint = if (inBar) inTheBar else notInTheBar, selected = inBar, icon = sportVector(sp)) { toggle(sp.name) })
                }
                add(MuiItem(stringResource(R.string.mui_done), icon = Icons.Filled.Check) { manageOpen = false })
            },
        )
    }
    pillMenu?.let { key ->
        val title = when (key) { TABLES_PILL -> stringResource(R.string.mui_tables); UFC_PILL -> "UFC"; else -> stringResource(R.string.mui_all_events) }
        MuiMenu(
            title = title, subtitle = stringResource(R.string.mui_remove_sport_hint), onClose = { pillMenu = null },
            items = listOfNotNull(
                // All Events: the way into Edit League List (the classic page's bar above the games).
                if (key == ALL_PILL) MuiItem(stringResource(R.string.mfo_edit_league_list), icon = Icons.Filled.Check) {
                    pillMenu = null; followTab = MuiFollowTab.LEAGUES; followOpen = true
                } else null,
                MuiItem(stringResource(R.string.mui_remove_from_top_bar), icon = Icons.Filled.VisibilityOff) {
                    sportHidden = sportHidden + key
                    MuiOrder.saveHidden(ctx, sportHidden)
                    pillMenu = null
                },
                MuiItem(stringResource(R.string.mui_done), icon = Icons.Filled.Check) { pillMenu = null },
            ),
        )
    }
    networkMenu?.let { t ->
        MuiNetworkMenu(t, vm,
            onWatchFull = { ch -> SportsLaunch.openedFromSports(null); vm.watchChannel(ch); onOpenLive() },
            onPick = { networkMenu = null; networkPick = t.network },
            onClose = { networkMenu = null })
    }
    networkPick?.let { net -> MuiNetworkPicker(net, vm, onClose = { networkPick = null }) }
    moveLeague?.let { lg ->
        val ids = SportsRows.rowKeys(follows).filter { it.startsWith("l:") }.map { it.drop(2) }
        val i = ids.indexOf(lg.id)
        MuiReorderMenu(
            title = lg.name, subtitle = stringResource(R.string.mui_order_in_my_sports), backLabel = stringResource(R.string.mui_move_left), forwardLabel = stringResource(R.string.mui_move_right),
            canBack = i > 0, canForward = i in 0 until ids.lastIndex,
            onMove = { delta -> moveLeagueRow(vm, lg.id, delta) },
            onClose = { moveLeague = null },
            extra = listOf(
                // Pinning is explicit here (the same list as My Sports and Tables): say what it did.
                if (lg.id in follows.pins) MuiItem(stringResource(R.string.mui_unpin_league, lg.short), hint = stringResource(R.string.mui_league_off_hint), icon = Icons.Filled.VisibilityOff) {
                    vm.repo.togglePin(lg.id); LiveTvNotice.show(ctx.getString(R.string.mui_league_unpinned, lg.short)); moveLeague = null
                } else if (lg.id in follows.leagues) MuiItem(stringResource(R.string.mui_stop_following_league, lg.short), hint = stringResource(R.string.mui_league_off_hint), icon = Icons.Filled.VisibilityOff) {
                    vm.repo.toggleLeague(lg.id); LiveTvNotice.show(ctx.getString(R.string.mui_league_removed, lg.short)); moveLeague = null
                } else if (i < 0) MuiItem(stringResource(R.string.mui_pin_league, lg.short), hint = stringResource(R.string.mui_league_on_hint), icon = Icons.Filled.Add) {
                    vm.repo.togglePin(lg.id); LiveTvNotice.show(ctx.getString(R.string.mui_league_pinned, lg.short)); moveLeague = null
                } else MuiItem(stringResource(R.string.mui_league_from_team, lg.short), hint = stringResource(R.string.mui_unfollow_team_hint), icon = Icons.Filled.Star) { },
            ),
        )
    }

    tableTeam?.let { (lid, row, table) ->
        com.nuvio.tv.livetv.sports.TeamCard(
            team = vm.repo.teamFor(lid, row), row = row, table = table, viewModel = vm, follows = follows, settings = settings,
            now = now, use24h = use24h,
            // Its games open their game page here (OK on a channel there plays it).
            onOpen = { ev -> tableTeam = null; drawer = ev },
            onWatch = { ev -> tableTeam = null; drawer = ev },
            onDismiss = { tableTeam = null },
        )
    }
    drawer?.let { opened ->
        val ev = latestCopy(opened, known, events)
        MuiGamePage(vm, ev, now, use24h, settings.hideScores,
            onClose = { drawer = null },
            onWatch = { m -> watch(ev, m) },
            onOpenCatchup = { onOpenLive() },
            onWatchHighlight = { m -> SportsLaunch.openedFromSports(ev.id); SportsLaunch.watchedReplay(m.channel.key); vm.playReplay(m, ev.id) { onOpenLive() } },
            onPlayRecording = { id -> SportsLaunch.openedFromSports(ev.id); onPlayRecording(id) },
            onOpenAddons = onOpenAddons,
            backReplay = returnReplay?.takeIf { ev.id == returnEvent },
            onWatchChannel = { ch -> vm.watchChannel(ch); onOpenLive() },
            onFullScreen = { backToFullscreen() })
    }
    if (followOpen) MuiFollowPage(vm, followTab, reserveNavPill, onClose = {
        followOpen = false
        vm.repo.markSetUp()
        pickerScope.launch { if (vm.asksCardStyle()) styleOpen = true }
    })
    if (styleOpen) MuiStylePicker(
        hideScores = settings.hideScores,
        onHideScores = { hide -> vm.repo.updateSettings { it.copy(hideScores = hide) } },
        onPick = { style -> styleOpen = false; vm.repo.markCardStyleAsked(); vm.repo.updateSettings { it.copy(cardDesign = style.id) } },
        onClose = { styleOpen = false; vm.repo.markCardStyleAsked() },
    )
}

/** An open game page keeps the game it was opened with: this is that game as it is now, when the lists still have it. */
internal fun latestCopy(opened: SportsEvent, known: List<SportsEvent>, events: List<SportsEvent>): SportsEvent =
    known.firstOrNull { it.id == opened.id } ?: events.firstOrNull { it.id == opened.id } ?: opened

// ------------------------------------------------------------------ small pieces

/** A round button in the Sports top bar: just its icon, with its name beside it while highlighted. */
/** The order you gave the sports in the top bar (kept on this device). */
/** Keys in the hidden set for the two fixed pills (sports are kept by their enum name). */
/** The game panel on the right of All Events / sport / league pages, and the room it takes with the gap before it. */
private val SIDE_PANEL_W = 370.dp
private val SIDE_PANEL_ROOM = SIDE_PANEL_W + 20.dp

private const val TABLES_PILL = "@tables"
private const val ALL_PILL = "@all"
private const val UFC_PILL = "@ufc"

private object MuiOrder {
    private const val FILE = "mui_order"
    fun load(ctx: android.content.Context): List<String> =
        ctx.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).getString("sports", "").orEmpty().split(',').filter { it.isNotBlank() }
    fun save(ctx: android.content.Context, list: List<String>) {
        ctx.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putString("sports", list.joinToString(",")).apply()
    }
    /** Sports taken out of the top bar with "Remove sport". */
    fun loadHidden(ctx: android.content.Context): Set<String> =
        ctx.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).getString("hidden", "").orEmpty().split(',').filter { it.isNotBlank() }.toSet()
    fun saveHidden(ctx: android.content.Context, set: Set<String>) {
        ctx.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putString("hidden", set.joinToString(",")).apply()
    }
}

/** Moves a followed league one place left (-1) or right (+1) among the followed leagues of My Sports. */
private fun moveLeagueRow(vm: SportsViewModel, id: String, delta: Int) {
    vm.repo.updateFollows { f ->
        val keys = SportsRows.rowKeys(f).toMutableList()
        val i = keys.indexOf("l:$id")
        var j = i + delta
        while (j in keys.indices && !keys[j].startsWith("l:")) j += delta
        if (i < 0 || j !in keys.indices) f else {
            java.util.Collections.swap(keys, i, j)
            f.copy(order = keys)
        }
    }
}

/** On a flat Sports page, fading to its colour costs just the edge strips.
 * A tinted backdrop (or a different host) still needs an isolated alpha mask.
 * [right] is the end of the rows: in Arabic and Hebrew that is the left edge. */
@Composable
private fun Modifier.sportsFades(right: Boolean, bottom: Boolean, background: Color? = null): Modifier {
    val strip = muiFadePx()
    if (!right && !bottom) return this
    val layer = if (background != null) this else graphicsLayer {
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
    }
    val blend = if (background == null) BlendMode.DstIn else BlendMode.SrcOver
    return layer.drawWithCache {
        val h = if (bottom) strip.coerceAtMost(size.height) else 0f
        val w = if (right) strip.coerceAtMost(size.width) else 0f
        val colors = if (background == null) {
            listOf(Color.Black, Color.Transparent)
        } else {
            listOf(background.copy(alpha = 0f), background)
        }
        val below = if (h > 0f) Brush.verticalGradient(colors, startY = size.height - h, endY = size.height) else null
        val turned = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
        val end = when {
            w <= 0f -> null
            turned -> Brush.horizontalGradient(colors, startX = w, endX = 0f)
            else -> Brush.horizontalGradient(colors, startX = size.width - w, endX = size.width)
        }
        onDrawWithContent {
            drawContent()
            if (end != null) drawRect(
                end, topLeft = androidx.compose.ui.geometry.Offset(if (turned) 0f else size.width - w, 0f),
                size = androidx.compose.ui.geometry.Size(w, size.height), blendMode = blend,
            )
            if (below != null) drawRect(
                below, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h),
                size = androidx.compose.ui.geometry.Size(size.width, h), blendMode = blend,
            )
        }
    }
}

@Composable
private fun Modifier.gameListFade(right: Boolean, bottom: Boolean = false): Modifier {
    if (!right && !bottom) return this
    val tint = if (Mui.backdropOn) Mui.tint else null
    val page = LocalBackdropPage.current
    return when {
        tint == null -> sportsFades(right, bottom, background = if (Mui.backdropOn) Color.Black else Mui.Bg)
        page == null -> sportsFades(right, bottom)
        else -> fadeToBackdrop(tint, page, right, bottom)
    }
}

/**
 * The edges of a list on a tinted page: strips of the page's own background, painted once and laid over the list.
 * It looks the same as masking the list, which painted all of it into a picture and then onto the page every frame.
 */
@Composable
private fun Modifier.fadeToBackdrop(tint: Color, page: BackdropPage, right: Boolean, bottom: Boolean): Modifier {
    // Where the list starts on the page, and how big the page is.
    var spot by remember(page) { mutableStateOf<Pair<Offset, Size>?>(null) }
    val length = muiFadePx()
    return onGloballyPositioned { list ->
        page.place?.takeIf { it.isAttached }?.let {
            spot = it.localPositionOf(list, Offset.Zero) to Size(it.size.width.toFloat(), it.size.height.toFloat())
        }
    }.drawWithCache {
        val (at, whole) = spot ?: return@drawWithCache onDrawWithContent { drawContent() }
        val coat = BackdropCoat(tint, whole)
        val wide = size.width.roundToInt()
        val tall = size.height.roundToInt()
        val clearToFull = listOf(Color.Transparent, Color.Black)
        val w = if (right) length.coerceAtMost(size.width) else 0f
        val h = if (bottom) length.coerceAtMost(size.height) else 0f
        val strip = kotlin.math.ceil(w).toInt()
        val turned = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
        val fromX = if (turned) 0 else wide - strip
        val fromY = tall - kotlin.math.ceil(h).toInt()
        val end = if (w <= 0f) null else obtainGraphicsLayer().keep(this, IntSize(strip, tall)) {
            translate(-(at.x + fromX), -at.y) { coat.paint(this) }
            val fade = if (turned) Brush.horizontalGradient(clearToFull, startX = w, endX = 0f)
                else Brush.horizontalGradient(clearToFull, startX = this.size.width - w, endX = this.size.width)
            drawRect(fade, blendMode = BlendMode.DstIn)
        }
        val below = if (h <= 0f) null else obtainGraphicsLayer().keep(this, IntSize(wide, tall - fromY)) {
            translate(-at.x, -(at.y + fromY)) { coat.paint(this) }
            drawRect(Brush.verticalGradient(clearToFull, startY = this.size.height - h, endY = this.size.height), blendMode = BlendMode.DstIn)
        }
        onDrawWithContent {
            drawContent()
            if (end != null) translate(fromX.toFloat(), 0f) { drawRecorded(end) }
            if (below != null) translate(0f, fromY.toFloat()) { drawRecorded(below) }
        }
    }
}

@Composable
internal fun Modifier.rightEdgeFade(): Modifier = sportsFades(right = true, bottom = false)

@Composable
private fun Note(text: String) {
    MuiText(text, size = 16, color = Mui.Dim, modifier = Modifier.padding(top = 24.dp))
}

@Composable
private fun DayPills(repo: SportsRepository, day: Int, modifier: Modifier = Modifier, onDay: (Int) -> Unit) {
    val fmt = remember { SimpleDateFormat("EEE d", Locale.getDefault()) }
    // The past days are there too, as in the classic look (Left from Today). The day you are on stays in the middle of
    // the row: when the page opens, when you pick another day, and while you move along the row.
    val days = remember { (-SportsRepository.DAYS_BACK..SportsRepository.DAYS_AHEAD).toList() }
    val state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (day + SportsRepository.DAYS_BACK - 2).coerceAtLeast(0))
    val pickedReq = remember { FocusRequester() }
    LaunchedEffect(day) {
        val idx = days.indexOf(day).coerceAtLeast(0)
        androidx.compose.runtime.withFrameNanos { }
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == idx }
        if (item == null) {
            state.scrollToItem(idx)
            androidx.compose.runtime.withFrameNanos { }
        }
        val now = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx } ?: return@LaunchedEffect
        val view = state.layoutInfo.viewportEndOffset - state.layoutInfo.viewportStartOffset
        state.scrollBy((now.offset + now.size / 2f) - (state.layoutInfo.viewportStartOffset + view / 2f))
    }
    // The dates fade out where they run past either edge (instead of being cut off hard), on the side that has more.
    val moreBefore by remember(state) { androidx.compose.runtime.derivedStateOf { state.canScrollBackward } }
    val moreAfter by remember(state) { androidx.compose.runtime.derivedStateOf { state.canScrollForward } }
    MuiCenterScroll {
    LazyRow(
        state = state, horizontalArrangement = Arrangement.spacedBy(9.dp),
        contentPadding = PaddingValues(start = GLOW_ROOM, end = GLOW_ROOM, top = 6.dp, bottom = 6.dp),
        modifier = modifier.fillMaxWidth().glowRoom().padding(bottom = 10.dp)
            .muiEdgeFade(start = if (moreBefore) muiFade(small = true) else 0.dp, end = if (moreAfter) muiFade(small = true) else 0.dp)
            // Coming into the row lands on the day you are on.
            .focusProperties { enter = { pickedReq } }.focusGroup(),
    ) {
        items(days, key = { it }) { off ->
            val label = when (off) { 0 -> stringResource(R.string.mui_today); 1 -> stringResource(R.string.mui_tomorrow); -1 -> stringResource(R.string.mui_yesterday); else -> fmt.format(Date(repo.dayStart(off))) }
            MuiPill(label, off == day, modifier = Modifier.stopAtSportsRowEnd(off == days.last()), height = 40.dp, requester = if (off == day) pickedReq else null, onClick = { onDay(off) })
        }
    }
    }
}

internal fun sportVector(sp: Sport): ImageVector = when (sp) {
    Sport.FOOTBALL -> Icons.Filled.SportsSoccer
    Sport.AMERICAN_FOOTBALL -> Icons.Filled.SportsFootball
    Sport.BASKETBALL -> Icons.Filled.SportsBasketball
    Sport.HOCKEY -> Icons.Filled.SportsHockey
    Sport.BASEBALL -> Icons.Filled.SportsBaseball
    Sport.RUGBY, Sport.AUSSIE_RULES -> Icons.Filled.SportsRugby
    Sport.FIGHTING, Sport.WRESTLING -> Icons.Filled.SportsMma
    Sport.RACING -> Icons.Filled.SportsMotorsports
    Sport.GOLF -> Icons.Filled.SportsGolf
    Sport.TENNIS -> Icons.Filled.SportsTennis
    Sport.CRICKET -> Icons.Filled.SportsCricket
    else -> Icons.Filled.EmojiEvents
}

/** The round league badge: its official colour, flat from top to bottom, a white logo, the name under it. */
@Composable
private fun LeagueDisc(league: League?, size: Dp, icon: ImageVector? = null, label: String = "") {
    val base = officialLeagueColor(league)
    val logo = rememberLeagueLogo(league)
    Box(
        Modifier.size(size).clip(CircleShape).let {
            if (icon != null || league == null) it.background(Color(0xFF2D2D2D)) else it.leagueCircleGradient(league)
        },
        contentAlignment = Alignment.Center,
    ) {
        when {
            icon != null -> Icon(icon, null, tint = Mui.accent, modifier = Modifier.size(size * 0.4f))
            logo != null && league != null && SportsLeagueLogos.showsOriginal(league.id) ->
                ConfiguredLeagueLogo(logo, size, SportsLeagueLogos.makeWhite(league.id), fill = 0.62f)
            logo != null -> MuiLeagueMark(logo, size * 0.66f, fallbackText = league?.short, fullSize = size, circle = true)
            else -> {
                val text = league?.short?.take(5) ?: label.take(3)
                MuiText(text, size = if (text.length > 3) (size.value * 0.22f).toInt() else (size.value * 0.28f).toInt(),
                    weight = FontWeight.Black, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp))
            }
        }
    }
}

/**
 * A league logo as the bundled configuration says: its own artwork and colours, fitted and centred (never cut out of its
 * background), or, when the file says makeWhite, pure white on the coloured disc. The disc itself (a white disc for dark
 * artwork, or the two configured colours at 225 degrees) is drawn by leagueCircleGradient.
 */
@Composable
private fun ConfiguredLeagueLogo(url: String, boxSize: Dp, makeWhite: Boolean, fill: Float) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val inner = boxSize * fill
    val request = remember(url) { coil3.request.ImageRequest.Builder(ctx).data(SportsImages.secure(url)).size(256, 256).build() }
    Box(Modifier.size(boxSize), contentAlignment = Alignment.Center) {
        coil3.compose.AsyncImage(
            model = request, contentDescription = null, contentScale = ContentScale.Fit,
            colorFilter = if (makeWhite) androidx.compose.ui.graphics.ColorFilter.tint(Color.White, androidx.compose.ui.graphics.BlendMode.SrcIn) else null,
            modifier = Modifier.size(inner),
        )
    }
}

/** A league as the design's round badge: its colour, the logo (or its short name) and the name under it. */
@Composable
private fun LeagueBubble(league: League?, label: String, size: Dp, modifier: Modifier = Modifier, icon: ImageVector? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    MuiFocusBox(modifier, shape = RoundedCornerShape(22.dp), scale = 1f, ring = false, fill = Mui.Raised, onClick = onClick, onLong = onLong) { focused ->
      Box {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LeagueDisc(league, size, icon, label)
            // Two lines of room for every name, centred, so rows of badges keep the same spacing
            // whatever the name length (and whether or not one is selected).
            Box(Modifier.padding(top = 10.dp).width(size + 36.dp).height(44.dp), contentAlignment = Alignment.TopCenter) {
                MuiText(label, size = 16, weight = FontWeight.SemiBold, color = if (icon != null || focused) Mui.Text else Color(0xFFB3B3B3),
                    maxLines = 2, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
      }
    }
}

@Composable
private fun LeagueCircle(text: String, league: League?, selected: Boolean, modifier: Modifier, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    MuiFocusBox(modifier.size(56.dp), shape = CircleShape, scale = 1f, onClick = onClick, onLong = onLong) { focused ->
        Box(
            Modifier.fillMaxSize()
                .drawBehind { if (selected && !focused) drawCircle(Mui.accent, radius = size.minDimension / 2f + 2.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx())) },
            contentAlignment = Alignment.Center,
        ) {
            LeagueDisc(league, 52.dp, null, text)
        }
    }
}

/**
 * The logo to show for a team: the crest the feed carries right away (so a card is never empty while it waits), then
 * the best one the logo providers have (see [SportsLogoResolver]: TheSportsDB, then ESPN). When no provider has anything and the feed has none, the letters remain.
 */
/** A league's logo: the feed's right away, then the best the provider chain has (see [LeagueLogoResolver]). */
@Composable
internal fun rememberLeagueLogo(league: League?): String? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    SportsLeagueLogos.install(ctx.applicationContext)
    val feed = league?.let { SportsFeeds.leagueLogos[it.id] }
    if (league == null) return null
    // A bundled or unexpired league logo is already the answer the resolver would return.
    remember(league.id) { SportsLogoResolver.peekLeague(league.id) }?.let { return it }
    val resolved by androidx.compose.runtime.produceState<String?>(null, league.id, feed) {
        value = runCatching { com.nuvio.tv.livetv.sports.LeagueLogoResolver.resolve(ctx, league.id, league.name, feed) }.getOrNull()
    }
    return resolved ?: feed
}

@Composable
internal fun rememberTeamLogoUrl(team: TeamInfo): String? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // The first value is the answer already in memory (saved in sports_logo_answers.json and read in the background when
    // Sports opens). It used to start empty, so a card drawn again (scrolled back to) showed the feed's crest first and then
    // swapped to the resolved one: the crest loaded twice and its shadow started over. Same answer, now from the first frame.
    remember(team.key, team.name) { SportsLogoResolver.peek(team) }?.let { return it }
    val resolved by androidx.compose.runtime.produceState<String?>(null, team.key, team.name) {
        value = runCatching { SportsLogoResolver.resolve(ctx, team)?.url }.getOrNull()
    }
    return resolved ?: SportsLogoResolver.instant(ctx, team) ?: team.logo
}

@Composable
internal fun MuiTeamLogo(team: TeamInfo, size: Dp, halo: Boolean = false, haloAlpha: Float? = null) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        val url = rememberTeamLogoUrl(team)
        if (!url.isNullOrBlank()) {
            // Making a shadow is a second fetch of the same crest, so that still waits until the crest itself is on screen (the
            // real logos get the network and the decoder first). A shadow made before is used at once: from memory on the first
            // frame, else from its small file on disk.
            var crestShown by remember(url) { mutableStateOf(false) }
            // A shadow in the crest's own shape (cards only): its alpha, blurred, a little lower, tinted black. No disc, no glow.
            if (halo) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val stored = remember(url) { CrestMasks.peekShadow(url) }
                val mask = stored ?: androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, url) {
                    value = runCatching { CrestMasks.shadowStored(ctx, url) }.getOrNull()
                    if (value == null) {
                        androidx.compose.runtime.snapshotFlow { crestShown }.first { it }
                        value = runCatching { CrestMasks.shadow(ctx, url) }.getOrNull()
                    }
                }.value
                // Drawn together with the crest, as before (never under the placeholder).
                mask?.takeIf { crestShown }?.let {
                    androidx.compose.foundation.Image(
                        bitmap = it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                        alpha = (haloAlpha ?: 0.28f).coerceIn(0.25f, 0.30f),
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.Black, androidx.compose.ui.graphics.BlendMode.SrcIn),
                        modifier = Modifier.fillMaxSize().offset(y = 2.dp),
                    )
                }
            }
            // The crest as it is: full colour, centred, nothing drawn under it.
            SportsLogoImage(url, size, team.name, placeholder = if (halo) com.nuvio.tv.livetv.sports.LogoSkeleton else null, onSuccess = { crestShown = true }, exactSize = true)
        } else {
            Box(Modifier.fillMaxSize().clip(CircleShape).badgeGradient(teamColor(team)), contentAlignment = Alignment.Center) {
                MuiText(team.abbr.take(3), size = (size.value / 3.2f).toInt().coerceAtLeast(10), weight = FontWeight.Black)
            }
        }
    }
}

// ------------------------------------------------------------------ the games

/**
 * The design's game gradient (see the measured spec): `linear-gradient(135deg, A, mid, B)`: both colours vivid and
 * bright in their corners, a dark blend of the two in the middle, and nothing laid over it.
 */
internal fun Modifier.sportsGradient(c1: Color, c2: Color): Modifier = matchGradient(c1, c2)

private fun channelNameOf(matches: Map<String, List<ChannelMatch>>, ev: SportsEvent): String? =
    matches[ev.id]?.firstOrNull()?.channel?.name

/** How many more of your channels show the game besides the one named on its card. */
private fun moreChannelsOf(matches: Map<String, List<ChannelMatch>>, ev: SportsEvent): Int =
    ((matches[ev.id]?.size ?: 0) - 1).coerceAtLeast(0)

private val channelRegionWrapper = Regex("^[A-Z]{2,3}\\s*\\((.+)\\)\\s*$")
private val channelRegionPrefix = Regex("^(?:[A-Z]{2,3}|VIP)\\s*[:|]\\s*")
private val channelQualitySuffix = Regex("\\s+(?:SD|HD|FHD|UHD|4K|HEVC|H265|50FPS|60FPS)$", RegexOption.IGNORE_CASE)

/**
 * A playlist channel's name as a short tag under a card: "US (ESPN+ 066) | NHL" -> "ESPN+ 066", "CA: TSN 3" -> "TSN 3",
 * "VIP: PREMIER SPORT 2 SD" -> "PREMIER SPORT 2". Falls back to the full name if trimming would leave nothing.
 */
internal fun shortChannelName(name: String): String {
    var n = name.substringBefore(" | ").trim()
    channelRegionWrapper.find(n)?.let { n = it.groupValues[1].trim() }
    n = n.replace(channelRegionPrefix, "")
    n = n.replace(channelQualitySuffix, "").trim()
    return n.ifBlank { name.trim() }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier, size: Int = 24) {
    Row(modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        MuiText(text, size = size, strong = true, modifier = Modifier.weight(1f, fill = false))
    }
}

@Composable
private fun LeagueHeader(league: League, onTable: ((String) -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 48.dp)) {
        LeagueDisc(league, 96.dp)
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f)) {
            MuiText(league.name, size = 38, strong = true)
            MuiText(androidx.compose.ui.res.stringResource(league.sport.labelRes), size = 20, color = Mui.Dim)
        }
        // Only for a league that has a table (see SportsRepository.tableSupport): no button that waits forever.
        if (onTable != null) MuiPill(stringResource(R.string.mui_table), false, vector = Icons.Filled.EmojiEvents, onClick = { onTable(league.id) })
    }
}

@Composable
private fun LeagueTile(l: League, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val base = officialLeagueColor(l)
    val logo = rememberLeagueLogo(l)
    MuiFocusBox(modifier.size(width = 182.dp, height = 74.dp), shape = RoundedCornerShape(18.dp), scale = 1f, glow = true, onClick = onClick) { _ ->
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))
                .leagueCircleGradient(l),
            contentAlignment = Alignment.Center,
        ) {
            if (logo != null && SportsLeagueLogos.showsOriginal(l.id)) ConfiguredLeagueLogo(logo, 74.dp, SportsLeagueLogos.makeWhite(l.id), fill = 0.78f)
            else if (logo != null) MuiLeagueMark(logo, 44.dp, fallbackText = l.short, fullSize = 60.dp)
            else MuiText(l.short, size = 22, weight = FontWeight.Bold, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
        }
    }
}

/** Room to the left of the rows for a card's focus glow: the lists are widened by this much and padded back. */
internal val GLOW_ROOM = 28.dp
private val ROW_END = PaddingValues(start = GLOW_ROOM, end = 48.dp, top = 8.dp, bottom = 8.dp)

/**
 * A row of game cards that scrolls like Home's rows (see MuiRowScroll), with room after the last card so every
 * game, the last one included, can sit in the first spot: near the end the empty space shows on the right
 * instead of the row stopping and pulling earlier games back into view.
 */
@Composable
private fun GameRowScroll(content: @Composable (PaddingValues) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The row is widened by GLOW_ROOM and padded back by it, so the room after the last card is the width less one card.
        val end = (maxWidth - CARD_W).coerceAtLeast(48.dp)
        val pad = PaddingValues(start = GLOW_ROOM, end = end, top = 8.dp, bottom = 8.dp)
        MuiRowScroll { content(pad) }
    }
}

/**
 * A card that slides past the first spot fades out, so the games already played sit off the left edge (the row is
 * widened by GLOW_ROOM for the glow, which used to leave a slice of the previous card showing there).
 */
private fun Modifier.fadeOffLeft(state: androidx.compose.foundation.lazy.LazyListState, index: Int): Modifier = graphicsLayer {
    val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    val span = (CARD_W + CARD_GAP).toPx()
    alpha = if (info == null || info.offset >= 0) 1f else (1f + info.offset / span).coerceIn(0f, 1f)
}

/** Fading arrows in the space left of a row, one to three, for the games off to the left (Left goes back to them). */
@Composable
private fun EarlierGamesArrows(cursor: GameStripCursor) {
    // Read here, so only the arrows recompose as the cursor leaves the start.
    val n by remember(cursor) { androidx.compose.runtime.derivedStateOf { cursor.index.coerceIn(0, 3) } }
    if (n <= 0) return
    Box(Modifier.offset(x = -GLOW_ROOM).padding(top = 8.dp).width(GLOW_ROOM).height(CARD_H)) {
        listOf(0.3f, 0.6f, 1f).takeLast(n).forEachIndexed { k, a ->
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = Mui.Text.copy(alpha = a),
                modifier = Modifier.align(Alignment.CenterStart).offset(x = (2 + 6 * k).dp).size(16.dp))
        }
    }
}

@Composable
private fun EarlierGamesArrows(state: androidx.compose.foundation.lazy.LazyListState) {
    val halfCard = with(androidx.compose.ui.platform.LocalDensity.current) { (CARD_W / 2).roundToPx() }
    val earlier by remember(state) {
        androidx.compose.runtime.derivedStateOf {
            state.layoutInfo.visibleItemsInfo.firstOrNull { it.offset > -halfCard }?.index ?: state.firstVisibleItemIndex
        }
    }
    val n = earlier.coerceAtMost(3)
    if (n <= 0) return
    Box(Modifier.offset(x = -GLOW_ROOM).padding(top = 8.dp).width(GLOW_ROOM).height(CARD_H)) {
        listOf(0.3f, 0.6f, 1f).takeLast(n).forEachIndexed { k, a ->
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = Mui.Text.copy(alpha = a),
                modifier = Modifier.align(Alignment.CenterStart).offset(x = (2 + 6 * k).dp).size(16.dp))
        }
    }
}

/** The one-canvas rows draw the match cards; plain rows, right-to-left and screen readers keep the card-by-card list. */
@Composable
private fun useGameStrip(): Boolean {
    return !LocalPlainGameRows.current && !LocalReadSportsCards.current &&
        androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Ltr
}

/** A row's cursor, moved to the game the person came back from. */
@Composable
private fun rememberGameStripCursor(key: String, events: List<SportsEvent>, start: Int): GameStripCursor {
    val cursor = androidx.compose.runtime.saveable.rememberSaveable(key, saver = GameStripCursor.Saver) {
        GameStripCursor(start, events.getOrNull(start)?.id)
    }
    ReturnCard.id?.let { target ->
        remember(target, events) {
            val i = events.indexOfFirst { it.id == target }
            if (i >= 0) {
                cursor.index = i
                cursor.id = target
            }
        }
    }
    return cursor
}

/** The row's last result beside its name ("PIT 24 – 17 CLE"; with scores hidden, only the teams). Not focusable. */
@Composable
private fun LastResultPill(ev: SportsEvent, hideScores: Boolean) {
    val a = ev.away ?: return
    val h = ev.home ?: return
    val text = if (hideScores || a.score == null || h.score == null) "${a.team.abbr} – ${h.team.abbr}"
        else "${a.team.abbr} ${a.score} – ${h.score} ${h.team.abbr}"
    Row(
        Modifier.padding(start = 14.dp).clip(RoundedCornerShape(50)).background(Mui.Raised).padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = Mui.Dim, modifier = Modifier.size(16.dp))
        MuiText(text, size = 15, color = Mui.Dim, modifier = Modifier.padding(start = 2.dp))
    }
}

/** Makes the list start [room] earlier (it is padded back by the same amount), so a glow is not cut at the margin. */
private fun Modifier.glowRoom(room: androidx.compose.ui.unit.Dp = GLOW_ROOM): Modifier = layout { measurable, constraints ->
    val r = room.roundToPx()
    val w = if (constraints.hasBoundedWidth) constraints.maxWidth + r else constraints.maxWidth
    val p = measurable.measure(constraints.copy(minWidth = if (constraints.minWidth > 0) w else 0, maxWidth = w))
    layout(constraints.maxWidth.coerceAtMost(w), p.height) { p.placeRelative(-r, 0) }
}

@Composable
private fun Sections(
    d: com.nuvio.tv.livetv.sports.SportsPageData,
    matches: Map<String, List<ChannelMatch>>,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    problem: String?,
    verticalAnimation: AnimationSpec<Float>,
    reminders: Set<String>,
    allEvents: List<SportsEvent>,
    dayRange: Pair<Long, Long>,
    onOpen: (SportsEvent, FocusRequester) -> Unit,
    onLeague: (League) -> Unit,
    onSeeAll: () -> Unit,
    onTable: (String) -> Unit,
    /** The "Highlights & Recaps" row of a league (see HighlightsRow); drawn for a picked league or sport. */
    highlights: @Composable (League?) -> Unit = {},
    /** The picked league's (or sport's) games are still being read: say so, not "No ... matches". */
    pending: Boolean = false,
    /** The picked league has a table (the header offers it only then). */
    hasTable: Boolean = false,
    /** The panel on the right (boards 35–37), given the highlighted game. */
    panel: (@Composable (SportsEvent?, Modifier) -> Unit)? = null,
    /** Hold OK on a game card (see holdGame). */
    onHold: ((SportsEvent, FocusRequester) -> Unit)? = null,
    /** OK on a live game plays it (Game Autoplay), which changes what the hint line says. */
    okPlays: Boolean = true,
    /** Off: Hold OK goes full screen, and the hint says so. */
    videoWindow: Boolean = true,
) {
    val leagueObj = d.league?.let { SportsCatalog.league(it) }
    val spotId = remember { mutableStateOf<String?>(null) }
    val pickedSport = leagueObj?.sport ?: Sport.values().firstOrNull { it.name == d.allSport }
    val fighting = pickedSport == Sport.FIGHTING
    val s = d.sections
    // Fight cards: only the events that start on the picked day. (The feed also lists events that merely
    // run through the day, or come with a midnight placeholder time, which showed up as "12 AM" entries.)
    // A picked league (UFC...) or sport shows only its own events: never another sport's live games or a
    // tennis tournament that happens to run today. Nothing of its own = the "No ... matches" message below.
    fun own(list: List<SportsEvent>) = list.filter { ev ->
        (leagueObj == null || ev.leagueId == leagueObj.id) &&
            (d.allSport == null || SportsCatalog.league(ev.leagueId)?.sport?.name == d.allSport)
    }
    // A picked league with nothing on this day comes with its next match day's games (the classic page says so in a
    // notice). Here the day is the day: only what is on the picked date is listed, the rest is in "coming up" below.
    val onlyThisDay = fighting || d.nextDay != null
    fun keep(list: List<SportsEvent>) = own(list).let { l ->
        if (!onlyThisDay) l else l.filter { com.nuvio.tv.livetv.sports.SportsEventListings.dayMoment(it, now) in dayRange.first until dayRange.second }
    }
    val groups = listOf(
        stringResource(R.string.mui_live_matches) to keep(s.live),
        stringResource(R.string.mui_this_week) to keep(s.weekLong),
        // Soonest first, so the dates read in order.
        // Soonest first; a game whose start is long past and which never went live is an old one, not upcoming.
        stringResource(R.string.mui_upcoming_events) to keep(s.upcoming).filter { !it.hasTime || it.startMs >= now - 3 * 3_600_000L }.sortedBy { it.startMs },
        stringResource(R.string.mui_finished) to keep(s.finished),
    ).filter { it.second.isNotEmpty() }
    val circles = d.allSport == Sport.FOOTBALL.name
    val listState = rememberSportsColumnState()
    var listFocused by remember { mutableStateOf(false) }
    StayAtTop(listState, groups.firstOrNull()?.first) { listFocused }
    val headerCount = if (leagueObj != null || (circles && d.sportLeagues.isNotEmpty())) 1 else 0
    val plainRows = LocalPlainGameRows.current
    val artwork = rememberSportsArtwork(listState, groups to plainRows, headerCount) { index, positions ->
        if (plainRows) emptyList()
        else groups.getOrNull(index - headerCount)?.let { (title, events) ->
            positions.window(sectionRowKey(title, d.query), events, 0)
        }.orEmpty()
    }
    // Coming back from a video opened from a card: bring that card's row into view so it can take the highlight.
    LaunchedEffect(groups.isNotEmpty()) {
        val id = ReturnCard.id ?: return@LaunchedEffect
        val gi = groups.indexOfFirst { g -> g.second.any { it.id == id } }
        if (gi >= 0) listState.scrollToItem(gi + headerCount)
    }
    val dateFmt = remember { SimpleDateFormat("EEEE d MMMM", Locale.getDefault()) }
    val dates = rememberCardDates(now)
    // Board 35: the games on the left, the panel for the highlighted game on the right, and the hint line under both.
    Column(Modifier.fillMaxSize()) {
    Row(Modifier.weight(1f).fillMaxWidth()) {
    Box(Modifier.weight(1f).fillMaxHeight()) {
    CardShelfRoom(artwork.shelf, listState)
    SportsColumn(
        Modifier.fillMaxSize().onFocusChanged { listFocused = it.hasFocus }.glowRoom().gameListFade(right = panel != null, bottom = listState.canScrollForward),
        state = listState,
        verticalAnimation = verticalAnimation,
        gamesOnly = true,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        contentPadding = PaddingValues(start = GLOW_ROOM, bottom = 60.dp),
    ) {
        if (leagueObj != null) item(key = "league-head") {
            Box(if (hasTable) Modifier.landingGroup("league-head") else Modifier) {
                LeagueHeader(leagueObj, if (hasTable) onTable else null)
            }
        }
        if (leagueObj == null && circles && d.sportLeagues.isNotEmpty()) item(key = "league-circles") {
            MuiRowScroll {
            LazyRow(Modifier.landingGroup("league-circles").glowRoom().muiRememberFocus().keepFocusIn(right = true).muiBackRow(), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = ROW_END) {
                items(d.sportLeagues.take(7), key = { it.id }) { l -> LeagueBubble(l, l.name, LEAGUE_D, Modifier.width(136.dp)) { onLeague(l) } }
                item { LeagueBubble(null, stringResource(R.string.mui_see_all), LEAGUE_D, Modifier.width(136.dp).stopAtSportsRowEnd(true), icon = Icons.AutoMirrored.Filled.KeyboardArrowRight, onClick = onSeeAll) }
            }
            }
        }
        if (groups.isEmpty() && pending) {
            item(key = "league-loading") { Note(stringResource(R.string.mui_loading_scores)) }
        } else if (groups.isEmpty() && pickedSport != null) {
            // Nothing of this sport (or league) on this day: say so, for that day only. No card of another day is
            // listed under the message (a card for a later date under "No matches" reads as a contradiction).
            item(key = "no-fights") {
                Column(Modifier.padding(top = 8.dp)) {
                    MuiText(stringResource(R.string.mui_no_league_matches, leagueObj?.name ?: stringResource(pickedSport.labelRes)), size = 22, strong = true)
                    MuiText(dateFmt.format(Date(dayRange.first + 12 * 3_600_000L)), size = 16, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
                }
            }
        } else if (groups.isEmpty()) item(key = "none") {
            Note(problem ?: if (leagueObj != null) stringResource(R.string.mui_no_league_matches, leagueObj.name) else stringResource(R.string.mui_nothing_on_this_day))
        }
        groups.forEachIndexed { rowIndex, (title, list) ->
            val rowKey = sectionRowKey(title, d.query)
            item(key = rowKey, contentType = SportsGameRow) {
                Column(Modifier.graphicsLayer { }) {
                    SectionTitle(title)
                    Spacer(Modifier.height(10.dp))
                    val rowState = rememberLazyListState(
                        prefetchStrategy = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = SPORTS_NESTED_PREFETCH) },
                    )
                    val details = artwork.rowDetails(listState, rowKey, rowState)
                    ReturnCard.id?.let { target ->
                        LaunchedEffect(target) {
                            val i = list.indexOfFirst { it.id == target }
                            if (i >= 0 && ReturnCard.id == target) rowState.scrollToItem(i)
                        }
                    }
                    if (useGameStrip()) {
                        val cursor = rememberGameStripCursor(rowKey, list, 0)
                        val opener = remember { FocusRequester() }
                        RegisterLanding(rowKey, opener)
                        ReturnCard.id?.let { target -> if (list.any { it.id == target }) ReturnFocusTo(target, opener) }
                        MuiGameStrip(rowKey, list, cursor, opener, dates, use24h, hideScores, matches, reminders, null, artwork,
                            modifier = Modifier.glowRoom().trackSportsRow(rowKey).muiBackRow {
                                if (cursor.index == 0) false else { cursor.index = 0; cursor.id = list.firstOrNull()?.id; true }
                            }.onFocusChanged { ReturnCard.focus(rowKey, it.hasFocus) { cursor.id } },
                            hideEarlier = false, onFocused = { spotId.value = it.id }, onHold = onHold, onOpen = onOpen)
                    } else SportsEventRow(list, rowState, rowKey, startOnLeading = rowIndex == 0 && headerCount == 0, modifier = Modifier.muiBackRow()) { ev, opener, i ->
                        ReturnFocusTo(ev.id, opener)
                        MuiMatchCard(ev, dates, use24h, hideScores, channelNameOf(matches, ev), rowArtwork = artwork, moreChannels = moreChannelsOf(matches, ev),
                            showArt = visibleCardArtwork(rowState, i), rowDetails = details, modifier = Modifier.width(CARD_W).stopAtSportsRowEnd(i == list.lastIndex).onFocusChanged {
                                if (it.hasFocus) spotId.value = ev.id
                                ReturnCard.focus(ev.id, it.hasFocus) { ev.id }
                            }, reminded = ev.id in reminders,
                            requester = opener, onLong = onHold?.let { h -> { h(ev, opener) } }) { onOpen(ev, opener) }
                    }
                }
            }
        }
        // A sport or league page also carries its highlights and recaps: the picked league's, or the sport's busiest one.
        if (leagueObj != null || pickedSport != null) item(key = "highlights") {
            val rowLeague = leagueObj ?: allEvents.firstOrNull { e -> SportsCatalog.league(e.leagueId)?.sport == pickedSport }?.let { SportsCatalog.league(it.leagueId) }
            Box(Modifier.landingGroup("highlights")) { highlights(rowLeague) }
        }
        if (leagueObj == null && !circles && d.sportLeagues.isNotEmpty()) item(key = "leagues") {
            Column(Modifier.landingGroup("leagues")) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 48.dp)) {
                    SectionTitle(stringResource(R.string.mui_leagues), Modifier.weight(1f))
                    MuiPill(stringResource(R.string.mui_all_leagues), false, height = 40.dp, onClick = onSeeAll)
                }
                Spacer(Modifier.height(10.dp))
                MuiRowScroll {
                LazyRow(Modifier.glowRoom().muiRememberFocus().keepFocusIn(right = true).muiBackRow(), horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = ROW_END) {
                    itemsIndexed(d.sportLeagues, key = { _, l -> l.id }) { index, l ->
                        LeagueTile(l, Modifier.stopAtSportsRowEnd(index == d.sportLeagues.lastIndex)) { onLeague(l) }
                    }
                }
                }
            }
        }
    }
    }
    if (panel != null) {
        Spacer(Modifier.width(20.dp))
        SportsHighlight(spotId, listState) { id ->
            val highlighted = id?.let { groups.firstNotNullOfOrNull { group -> group.second.firstOrNull { it.id == id } } }
                ?: groups.firstOrNull()?.second?.firstOrNull()
            panel(highlighted, Modifier.width(SIDE_PANEL_W).fillMaxHeight().padding(end = 40.dp, top = 4.dp))
        }
    }
    }
    if (panel != null) SportsHighlight(spotId, listState) { id ->
        val game = id?.let { groups.firstNotNullOfOrNull { group -> group.second.firstOrNull { it.id == id } } }
            ?: groups.firstOrNull()?.second?.firstOrNull()
        val hint = when {
            game?.state == GameState.POST -> null
            else -> holdOkSectionsHint(game?.state == GameState.LIVE, okPlays, videoWindow)
        }
        MuiText(if (hint == null) " " else stringResource(hint), size = 13, color = Mui.Dim,
            modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
    }
    }
}

// Share one local day and date formatter across a page instead of creating
// calendars during focus search each time a row scrolls back into view.
@Composable
private fun rememberCardDates(now: Long): SportsCardDates {
    val zone = TimeZone.getDefault()
    val locale = Locale.getDefault()
    val localDay = (now + zone.getOffset(now)) / 86_400_000L
    return remember(localDay, zone.id, locale) { SportsCardDates(now, zone, locale) }
}

internal class SportsCardDates(now: Long, zone: TimeZone, locale: Locale) {
    private val today = Calendar.getInstance(zone, locale).run {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        val start = timeInMillis
        add(Calendar.DAY_OF_MONTH, 1)
        start until timeInMillis
    }
    private val format = SimpleDateFormat("EEE d MMM", locale).apply { timeZone = zone }

    fun label(start: Long, always: Boolean): String? =
        if (always || start !in today) format.format(Date(start)) else null
}

private fun isMidnight(ms: Long): Boolean {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    return c.get(java.util.Calendar.HOUR_OF_DAY) == 0 && c.get(java.util.Calendar.MINUTE) == 0
}

// Let LazyColumn use idle frame time to prepare the same five games as the logo read-ahead.
private const val SPORTS_NESTED_PREFETCH = 5

/** Wait for a landing only for expensive decoration. Never take details away mid-scroll. */
@Composable
private fun SportsArtworkPositions.rowDetails(column: LazyListState, rowKey: String, row: LazyListState): State<Boolean>? {
    DisposableEffect(this, rowKey, row) {
        onDispose { save(rowKey, row.firstVisibleItemIndex) }
    }
    if (remember(column) { column.layoutInfo.visibleItemsInfo.isEmpty() }) return null
    return produceState(false, column, rowKey) {
        // A held scroll briefly reports idle while it hands off to focus alignment.
        // Confirm the landing across frames, then decorate the top row first.
        fun slot() = if (column.isScrollInProgress) -1
            else column.layoutInfo.visibleItemsInfo.indexOfFirst { it.key == rowKey }
        do {
            val position = snapshotFlow { slot() }.first { it >= 0 }
            repeat(2 + position.coerceAtMost(2)) { withFrameNanos { } }
        } while (slot() < 0)
        value = true
    }
}

// The glow margin keeps the previous game composed for Left. Its focus target
// must stay, but the fully faded card and prefetched cards need no images.
@Composable
private fun visibleCardArtwork(row: LazyListState, index: Int): State<Boolean> =
    remember(row, index) {
        derivedStateOf {
            row.layoutInfo.let { layout ->
                layout.visibleItemsInfo.any {
                    it.index == index && it.offset + it.size > 0 && it.offset < layout.viewportEndOffset
                }
            }
        }
    }

private object SportsGameRow

// keepFocusIn adds a focus group. Remember the card inside the LazyRow, not
// the row as the only child of that outer group, when a game page closes.
@Composable
internal fun Modifier.sportsGameRowFocus(fallback: FocusRequester? = null): Modifier =
    keepFocusIn(right = true).muiRememberFocus(fallback)

/** Stop before Compose can pick a diagonal target outside the last card. */
@Composable
internal fun Modifier.stopAtSportsRowEnd(last: Boolean): Modifier {
    val towardEnd = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Key.DirectionLeft else Key.DirectionRight
    return if (!last) this else onPreviewKeyEvent { it.key == towardEnd }
}

/** Enough to put the next game's panel together a part at a time (see [MuiMySpotlight]). */
private const val PANEL_READY_MS = 120L

/** Settle once for the whole banner or panel, before looking up art, scorers or standings. */
@Composable
internal fun SportsHighlight(
    selection: State<String?>,
    column: LazyListState? = null,
    /** Given the next selection [PANEL_READY_MS] before [content] is, for a panel that is put together ahead. */
    coming: MutableState<String?>? = null,
    content: @Composable (String?) -> Unit,
) {
    var displayed by remember(selection) { mutableStateOf(selection.value) }
    LaunchedEffect(selection, column) {
        snapshotFlow { selection.value }.collectLatest { id ->
            if (id != displayed) {
                val wait = com.nuvio.tv.livetv.sports.ROW_PREVIEW_DELAY_MS
                if (coming == null) delay(wait) else {
                    delay(wait - PANEL_READY_MS)
                    coming.value = id
                    delay(PANEL_READY_MS)
                }
                // Held scrolling leaves focus on the first game until release.
                // Let the landing select its game before committing a preview.
                if (column != null && column.isScrollInProgress) {
                    snapshotFlow { !column.isScrollInProgress }.first { it }
                    withFrameNanos { }
                }
                if (selection.value == id) displayed = id
            }
        }
    }
    content(displayed)
}

/** A held key can outrun layout and send focus to the header with several rows
 * still above the viewport. Drop excess repeats instead of scheduling moves. */
internal class SportsVerticalRepeat {
    companion object {
        const val MAX_REPEAT_AGE_MS = 90L
        private const val MOVE_INTERVAL_MS = 170L
    }

    private var lastMove = 0L
    private var direction = 0

    fun consume(code: Int, repeat: Boolean, eventTime: Long, now: Long): Boolean {
        if (repeat && now - eventTime > MAX_REPEAT_AGE_MS) return true
        if (repeat && direction == code && eventTime - lastMove < MOVE_INTERVAL_MS) return true
        direction = code
        lastMove = eventTime
        return false
    }
}

// Like Modern Home, Down advances past a cropped row. Up may land on it
// while more than half of it is still visible.
internal fun sportsHoldTarget(
    direction: Int,
    atBottom: Boolean,
    topOffset: Int,
    topSize: Int,
    firstUnclipped: Int,
    lastVisible: Int,
): Int = when {
    direction > 0 && atBottom -> lastVisible
    direction < 0 && topOffset > -topSize / 2 -> 0
    firstUnclipped >= 0 -> firstUnclipped
    else -> 0
}

@Suppress("DEPRECATION")
private val sportsRowSpring = NuvioScrollDefaults.smoothScrollSpec.scrollAnimationSpec

@Suppress("DEPRECATION")
internal fun sportsVerticalAnimation(appScroll: BringIntoViewSpec, animated: Boolean = true): AnimationSpec<Float> =
    if (animated) appScroll.scrollAnimationSpec else snap()

// A drag skips whole game rows. Only the leading card in each composed row
// is a landing target. Earlier games can still be reached with Left.
internal class SportsLanding(private val scope: kotlinx.coroutines.CoroutineScope) {
    var focusedRow: String? = null
    val targets = mutableMapOf<Any, FocusRequester>()
    val dragging = mutableStateOf(false)

    fun land(state: LazyListState, direction: Int): String? {
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo.filter {
            it.offset + it.size > 0 && it.offset < info.viewportEndOffset && it.key in targets
        }
        if (visible.isEmpty()) return null
        val top = visible.first()
        val target = visible[sportsHoldTarget(
            direction, !state.canScrollForward, top.offset, top.size,
            visible.indexOfFirst { it.offset >= 0 }, visible.lastIndex,
        )]
        for (row in listOf(target) + visible.filterNot { it.index == target.index }) {
            val sameRow = focusedRow == row.key
            if (targets[row.key]?.requestFocus() != true) continue
            // A short hold can end on the very same card. No focus change
            // means no automatic bring-into-view to finish aligning the row.
            if (sameRow && row.offset != 0 && row.size <= info.viewportSize.height) {
                scope.launch {
                    withFrameNanos { }
                    if (!dragging.value && !state.isScrollInProgress && focusedRow == row.key) {
                        val current = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == row.key }
                        if (current != null) state.animateScrollBy(current.offset.toFloat(), sportsRowSpring)
                    }
                }
            }
            return row.key.toString()
        }
        return null
    }
}

internal val LocalSportsLanding = androidx.compose.runtime.staticCompositionLocalOf<SportsLanding?> { null }

@Composable
private fun RegisterLanding(key: String, target: FocusRequester) {
    val landing = LocalSportsLanding.current ?: return
    DisposableEffect(landing, key, target) {
        landing.targets[key] = target
        onDispose { if (landing.targets[key] === target) landing.targets.remove(key) }
    }
}

@Composable
private fun RegisterGame(key: String, state: LazyListState, index: Int, target: FocusRequester) {
    val leading by remember(state, index) { derivedStateOf { index == state.firstVisibleItemIndex } }
    if (leading) RegisterLanding(key, target)
}

@Composable
private fun Modifier.trackSportsRow(key: String): Modifier {
    val landing = LocalSportsLanding.current ?: return this
    return onFocusChanged {
        if (it.hasFocus) landing.focusedRow = key
        else if (landing.focusedRow == key) landing.focusedRow = null
    }
}

@Composable
private fun Modifier.landingGroup(key: String): Modifier {
    val target = remember { FocusRequester() }
    RegisterLanding(key, target)
    return trackSportsRow(key).focusRequester(target).focusGroup()
}

/**
 * A list keeps its place by the row that's first on screen, so "Live matches" arriving after the other rows was added
 * above the screen. While the list rests at its top and nothing in it has the highlight, it stays at the top.
 */
@Composable
private fun StayAtTop(state: LazyListState, firstRow: String?, hasFocus: () -> Boolean) {
    val shown = remember(state) { arrayOfNulls<String>(1) }
    // Runs before the changed list is measured.
    SideEffect {
        if (shown[0] == firstRow) return@SideEffect
        shown[0] = firstRow
        Snapshot.withoutReadObservation {
            if (!hasFocus() && state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) state.requestScrollToItem(0)
        }
    }
}

/**
 * The rows above and below the screen stay ready, so moving up or down shows a finished row instead of building one. Two
 * screens each way: turning round, the list only starts on the rows further back after the press that needs them, and with
 * one screen every second press up built its row while it came into view. TVs short on memory keep one.
 */
@Composable
private fun rememberSportsColumnState(): LazyListState {
    val window = remember {
        val screens = if (com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) 1f else 2f
        androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(aheadFraction = screens, behindFraction = screens)
    }
    return rememberLazyListState(cacheWindow = window)
}

/** Home's focus-driven vertical scrolling, with the measured heading as the anchor.
 * Card positions vary with the title, result pill and font size. A second scroll
 * from onFocusChanged would race this one and leave the previous row peeking in.
 */
@Composable
internal fun SportsColumn(
    modifier: Modifier,
    state: LazyListState,
    contentPadding: PaddingValues,
    verticalAnimation: AnimationSpec<Float>,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    gamesOnly: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    val fallback = LocalBringIntoViewSpec.current
    val spec = remember(state, fallback, verticalAnimation, gamesOnly) {
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float> =
                verticalAnimation

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val center = offset + size / 2f
                val row = state.layoutInfo.visibleItemsInfo.firstOrNull {
                    center >= it.offset && center < it.offset + it.size
                }
                if (row == null || (gamesOnly && row.contentType !== SportsGameRow) || row.size > containerSize) {
                    return fallback.calculateScrollDistance(offset, size, containerSize)
                }
                if (row.offset < 0 && !state.canScrollBackward) return 0f
                if (row.offset > 0 && !state.canScrollForward) return 0f
                return row.offset.toFloat()
            }
        }
    }
    val scope = rememberCoroutineScope()
    val landing = remember(state, scope) { SportsLanding(scope) }
    val drag = verticalAnimation === sportsRowSpring
    CompositionLocalProvider(
        LocalBringIntoViewSpec provides spec,
        LocalSportsLanding provides if (drag) landing else null,
    ) {
        val repeats = remember(state) { SportsVerticalRepeat() }
        val paced = modifier.onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || (e.key != Key.DirectionUp && e.key != Key.DirectionDown)) {
                return@onPreviewKeyEvent false
            }
            val key = e.nativeKeyEvent
            val now = android.os.SystemClock.uptimeMillis()
            if (drag) key.repeatCount > 0 && now - key.eventTime > SportsVerticalRepeat.MAX_REPEAT_AGE_MS
            else repeats.consume(key.keyCode, key.repeatCount > 0, key.eventTime, now)
        }.then(if (drag) Modifier.dpadVerticalFastScroll(
            scrollableState = state,
            // Inherit Home's fast-scroll speed and stop as soon as the last row fits.
            shouldHaltForward = {
                val info = state.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()
                last != null && last.index == info.totalItemsCount - 1 &&
                    last.offset + last.size <= info.viewportEndOffset
            },
            throttleHorizontalRepeats = false,
            onFastScrollingChanged = { landing.dragging.value = it },
            resolveVerticalLanding = { landing.land(state, it) },
        ) else Modifier)
        LazyColumn(paced, state, contentPadding, verticalArrangement = verticalArrangement, content = content)
    }
}

/** Enter from Today or Full screen on the leading card until the row has a saved focus. */
@Composable
internal fun SportsEventRow(
    events: List<SportsEvent>,
    state: LazyListState,
    rowKey: String,
    startOnLeading: Boolean,
    modifier: Modifier = Modifier,
    card: @Composable (SportsEvent, FocusRequester, Int) -> Unit,
) {
    // Restore on the LazyRow itself, inside the side-key group. Restoring the
    // outer group would always choose its one child and lose the saved card.
    val first = if (startOnLeading) remember { FocusRequester() } else null
    GameRowScroll { pad ->
        LazyRow(
            modifier.glowRoom().trackSportsRow(rowKey).sportsGameRowFocus(first),
            state = state,
            horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
            contentPadding = pad,
        ) {
            itemsIndexed(events, key = { _, event -> event.id }) { index, event ->
                // If a live update removes the saved game, re-enter on the leading visible card.
                val leading by remember(state, index) {
                    androidx.compose.runtime.derivedStateOf { state.firstVisibleItemIndex == index }
                }
                val opener = if (leading && first != null) first else remember { FocusRequester() }
                if (leading) RegisterLanding(rowKey, opener)
                card(event, opener, index)
            }
        }
    }
}

@Composable
private fun MyRows(
    vm: SportsViewModel,
    d: com.nuvio.tv.livetv.sports.SportsPageData,
    follows: com.nuvio.tv.livetv.sports.SportsFollows,
    matches: Map<String, List<ChannelMatch>>,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    verticalAnimation: AnimationSpec<Float>,
    onOpen: (SportsEvent, FocusRequester) -> Unit,
    onFollow: () -> Unit,
    onLeague: (League) -> Unit,
    onMoveLeague: (League) -> Unit,
    /** Sports settings › video window: while something plays, the top of the page is the window and Now playing. */
    videoOn: Boolean = true,
    events: List<SportsEvent> = emptyList(),
    onFullScreen: () -> Unit = {},
    /** Now playing's "Game page": always the page, where OK on a card may start the game instead (Game Autoplay). */
    onGamePage: (SportsEvent, FocusRequester) -> Unit = onOpen,
    onHold: ((SportsEvent, FocusRequester) -> Unit)? = null,
) {
    // Today's games have the top row to themselves; the one under it starts with the next days.
    val upcomingTitle = stringResource(R.string.msp_upcoming)
    val page = remember(d.rows, upcomingTitle) { d.rows?.splitToday(upcomingTitle) }
    val dates = rememberCardDates(now)
    val window by vm.sportsWindow.collectAsStateWithLifecycle()
    // Followed leagues in the order of My Sports (move one with a long OK).
    // Worked out again when the leagues that come with the data arrive: they can load after the page opens.
    val extraVersion by vm.extraVersion.collectAsStateWithLifecycle()
    val followed = remember(follows, extraVersion) {
        SportsRows.rowKeys(follows).filter { it.startsWith("l:") }.mapNotNull { SportsCatalog.league(it.drop(2)) }
    }
    val reminders = remember(follows) { follows.reminders.mapTo(HashSet()) { it.eventId } }
    val listState = rememberSportsColumnState()
    val hasGames = page != null && (page.heroes.isNotEmpty() || page.rows.isNotEmpty())
    val plainRows = LocalPlainGameRows.current
    val artwork = rememberSportsArtwork(listState, page to plainRows, now / 60_000L) { index, positions ->
        val heroes = page?.heroes.orEmpty()
        if (plainRows) emptyList()
        else if (index == 0 && heroes.isNotEmpty()) positions.window("hero", heroes, 0)
        else page?.rows?.getOrNull(index - if (heroes.isEmpty()) 0 else 1)?.let { row ->
            positions.window(row.key, row.events, row.startAt(now))
        }.orEmpty()
    }
    LaunchedEffect(page) {
        val id = ReturnCard.id ?: return@LaunchedEffect
        if (page == null) return@LaunchedEffect
        val base = if (page.heroes.isNotEmpty()) 1 else 0
        if (page.heroes.any { it.id == id }) return@LaunchedEffect
        val ri = page.rows.indexOfFirst { r -> r.events.any { it.id == id } }
        if (ri >= 0) listState.scrollToItem(base + ri)
    }
    // Board 19: the game the highlight is on, big, with its table beside it. Starts on the first live or next game.
    val firstGame = remember(page) { page?.heroes?.firstOrNull() ?: page?.rows?.firstNotNullOfOrNull { r -> r.events.getOrNull(r.startAt(now)) } }
    val spotId = remember { mutableStateOf<String?>(null) }
    fun Modifier.spotOn(ev: SportsEvent): Modifier = this.onFocusChanged {
        if (it.hasFocus) spotId.value = ev.id
        ReturnCard.focus(ev.id, it.hasFocus) { ev.id }
    }
    // The game playing in the video window says so on its card.
    val current = window.takeIf { videoOn }
    val playingId = current?.eventId
    val onAir by vm.onAir.collectAsStateWithLifecycle()
    val taggedId = playingId.takeIf { onAir }
    val games = remember { FocusRequester() }
    Column(Modifier.fillMaxSize()) {
    if (current != null) {
        // Board 34: the video and what's playing, with Full screen, Game page and Stop.
        MuiMyNowPlaying(vm, events.firstOrNull { it.id == playingId }, matches, current.key, now, use24h, hideScores, onFullScreen = onFullScreen, onGamePage = onGamePage, onStop = {
                // Stop takes this panel and its buttons away: the highlight goes to the games first.
                runCatching { games.requestFocus() }
                vm.stopWindow()
            },
            modifier = Modifier.padding(end = 48.dp))
        Spacer(Modifier.height(12.dp))
    } else {
        val coming = remember { mutableStateOf<String?>(null) }
        fun game(id: String?) = id?.let { page?.heroes?.firstOrNull { it.id == id } ?: page?.byId?.get(id) }
        SportsHighlight(spotId, listState, coming) { id ->
            val spot = game(id) ?: firstGame
            if (spot != null) {
                MuiMySpotlight(vm, spot, game(coming.value) ?: spot, follows, matches, use24h, hideScores, Modifier.padding(end = 48.dp))
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // Budget 80dp of artwork, 56dp of spacing/badges, and the scaled heading
    // and caption. Use natural heights when two rows would squeeze the artwork.
    val minRowHeight = 80.dp + 56.dp + 46.dp * LocalDensity.current.fontScale
    val fitPair = maxHeight >= minRowHeight * 2
    fun LazyItemScope.rowPlacement(): Modifier {
        val height = if (fitPair) Modifier.fillParentMaxHeight(0.5f) else Modifier
        // A layer of its own: while the list slides, the row only moves and is not drawn again.
        return height.graphicsLayer { }.padding(bottom = 4.dp).focusGroup()
    }
    CardShelfRoom(artwork.shelf, listState)
    SportsColumn(
        Modifier.fillMaxSize().focusRequester(games).focusGroup().glowRoom().gameListFade(right = true),
        state = listState,
        verticalAnimation = verticalAnimation,
        contentPadding = PaddingValues(start = GLOW_ROOM),
    ) {
        if (page == null || (page.heroes.isEmpty() && page.rows.isEmpty())) {
            item(key = "empty") {
                Column(Modifier.padding(top = 10.dp)) {
                    MuiText(stringResource(R.string.mui_follow_teams_and_leagues_to_build_my_s), size = 20, weight = FontWeight.SemiBold)
                    MuiText(stringResource(R.string.mui_their_games_results_and_tables_show_up), size = 16, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
                }
            }
        }
        if (page != null && page.heroes.isNotEmpty()) {
            item(key = "hero") {
                Column(rowPlacement()) {
                    SectionTitle(stringResource(R.string.msp_your_teams_live_today), size = 20)
                    Spacer(Modifier.height(4.dp))
                    val heroState = rememberLazyListState()
                    val details = artwork.rowDetails(listState, "hero", heroState)
                    if (useGameStrip()) {
                        val cursor = rememberGameStripCursor("hero", page.heroes, 0)
                        val opener = remember { FocusRequester() }
                        RegisterLanding("hero", opener)
                        ReturnCard.id?.let { target -> if (page.heroes.any { it.id == target }) ReturnFocusTo(target, opener) }
                        MuiGameStrip("hero", page.heroes, cursor, opener, dates, use24h, hideScores, matches, reminders, taggedId, artwork,
                            modifier = Modifier.glowRoom().trackSportsRow("hero").muiBackRow {
                                if (cursor.index == 0) false else { cursor.index = 0; cursor.id = page.heroes.firstOrNull()?.id; true }
                            }.onFocusChanged { ReturnCard.focus("hero", it.hasFocus) { cursor.id } },
                            hideEarlier = false, onFocused = { spotId.value = it.id }, onHold = onHold, onOpen = onOpen)
                    } else SportsEventRow(page.heroes, heroState, "hero", startOnLeading = true, modifier = Modifier.muiBackRow()) { ev, opener, index ->
                        ReturnFocusTo(ev.id, opener)
                        MuiMatchCard(ev, dates, use24h, hideScores, channelNameOf(matches, ev), rowArtwork = artwork, moreChannels = moreChannelsOf(matches, ev), playing = ev.id == taggedId, fitPair = fitPair, showArt = visibleCardArtwork(heroState, index), rowDetails = details, modifier = Modifier.width(CARD_W).stopAtSportsRowEnd(ev.id == page.heroes.last().id).spotOn(ev), reminded = ev.id in reminders,
                            requester = opener, onLong = onHold?.let { h -> { h(ev, opener) } }) { onOpen(ev, opener) }
                    }
                }
            }
        }
        if (page != null) items(page.rows, key = { it.key }) { row ->
            // Two rows show under the top section; the highlighted row scrolls to the top with the next one below it.
            Column(rowPlacement()) {
                val start = remember(row.events, now / 60_000L) { row.startAt(now) }
                // The last result sits beside the row's name: the played games themselves stay off to the left.
                val lastResult = remember(row.events, start) {
                    row.lastResultBefore(start)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(row.title, size = 20)
                    if (lastResult != null) LastResultPill(lastResult, hideScores)
                }
                Spacer(Modifier.height(4.dp))
                // The row keeps its finished games: it opens on the game that is on or next, and Left scrolls back
                // into the ones already played. Coming into the row lands on the card you were last on (the first
                // time, that current / next game).
                // The start is worked out from the games' state now (a saved row's own start can point at a game that has
                // since finished). Played games sit off to the left; the on-now / next game is the first card.
                val rowState = androidx.compose.foundation.lazy.rememberLazyListState(
                    initialFirstVisibleItemIndex = start,
                    prefetchStrategy = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = SPORTS_NESTED_PREFETCH) },
                )
                val details = artwork.rowDetails(listState, row.key, rowState)
                val startReq = remember(row.key) { androidx.compose.ui.focus.FocusRequester() }
                var rowFocused by remember { mutableStateOf(false) }
                var browsed by remember(row.key) { mutableStateOf(false) }
                ReturnCard.id?.let { target ->
                    LaunchedEffect(target) {
                        val i = row.events.indexOfFirst { it.id == target }
                        if (i >= 0 && ReturnCard.id == target) {
                            browsed = true
                            rowState.scrollToItem(i)
                        }
                    }
                }
                // A game finishing (or the row's games updating) while you're not in the row moves it on to the current game,
                // until you've moved along the row yourself.
                LaunchedEffect(start) { if (!rowFocused && !browsed && rowState.firstVisibleItemIndex != start) rowState.scrollToItem(start) }
                if (useGameStrip()) {
                    val cursor = rememberGameStripCursor(row.key, row.events, start)
                    var placed by remember { mutableStateOf(start) }
                    // A game finishing moves the row on, until you've moved along it yourself.
                    LaunchedEffect(start) {
                        if (!rowFocused && !browsed && cursor.index == placed && start in row.events.indices) {
                            cursor.index = start
                            cursor.id = row.events[start].id
                        }
                        placed = start
                    }
                    RegisterLanding(row.key, startReq)
                    ReturnCard.id?.let { target -> if (row.events.any { it.id == target }) ReturnFocusTo(target, startReq) }
                    Box(Modifier.fillMaxWidth().then(if (fitPair) Modifier.weight(1f, fill = false) else Modifier)) {
                        MuiGameStrip(row.key, row.events, cursor, startReq, dates, use24h, hideScores, matches, reminders, taggedId, artwork,
                            modifier = Modifier.glowRoom().trackSportsRow(row.key).muiBackRow {
                                if (cursor.index == start || start !in row.events.indices) false
                                else { cursor.index = start; cursor.id = row.events[start].id; true }
                            }.onFocusChanged {
                                rowFocused = it.hasFocus
                                if (it.hasFocus) browsed = true
                                ReturnCard.focus(row.key, it.hasFocus) { cursor.id }
                            },
                            hideEarlier = true, onFocused = { spotId.value = it.id }, onHold = onHold, onOpen = onOpen)
                        EarlierGamesArrows(cursor)
                    }
                } else {
                Box(Modifier.fillMaxWidth()) {
                GameRowScroll { pad ->
                // Back (like Home): to the game on now / next, where the row opens, before the side menu.
                var focusedAt by remember(row.key) { mutableStateOf(-1) }
                val rowScope = rememberCoroutineScope()
                val backToStart = {
                    if (focusedAt < 0 || focusedAt == start || start !in row.events.indices) false
                    else {
                        rowScope.launch {
                            rowState.scrollToItem(start)
                            muiTakeFocus(startReq, firstDelayMs = 0L)
                        }
                        true
                    }
                }
                LazyRow(Modifier.glowRoom().trackSportsRow(row.key).sportsGameRowFocus(startReq).muiBackRow(backToStart).onFocusChanged { rowFocused = it.hasFocus; if (it.hasFocus) browsed = true }, state = rowState, horizontalArrangement = Arrangement.spacedBy(CARD_GAP), contentPadding = pad) {
                    itemsIndexed(row.events, key = { _, e -> e.id }) { i, ev ->
                        val opener = if (i == start) startReq else remember { FocusRequester() }
                        RegisterGame(row.key, rowState, i, opener)
                        ReturnFocusTo(ev.id, opener)
                        MuiMatchCard(ev, dates, use24h, hideScores, channelNameOf(matches, ev), rowArtwork = artwork, moreChannels = moreChannelsOf(matches, ev), playing = ev.id == taggedId, fitPair = fitPair,
                            showArt = visibleCardArtwork(rowState, i), rowDetails = details,
                            faded = remember(rowState, i) { derivedStateOf { i < rowState.firstVisibleItemIndex } },
                            modifier = Modifier.width(CARD_W).stopAtSportsRowEnd(i == row.events.lastIndex).spotOn(ev).fadeOffLeft(rowState, i).onFocusChanged { if (it.hasFocus) focusedAt = i }, reminded = ev.id in reminders,
                            requester = opener, onLong = onHold?.let { h -> { h(ev, opener) } }) { onOpen(ev, opener) }
                    }
                }
                }
                EarlierGamesArrows(rowState)
                }
                }
            }
        }
        // Your leagues (hold OK to move one) and Follow more, under the games.
        item(key = "followed") {
            MuiRowScroll {
            val placement = if (hasGames) Modifier.fillParentMaxHeight().landingGroup("followed") else Modifier
            LazyRow(placement.glowRoom().muiRememberFocus().keepFocusIn(right = true).muiBackRow(), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = ROW_END) {
                items(followed, key = { it.id }) { l -> LeagueBubble(l, l.name, LEAGUE_D, Modifier.width(136.dp), onLong = { onMoveLeague(l) }) { onLeague(l) } }
                item { LeagueBubble(null, stringResource(R.string.mui_follow_more), LEAGUE_D, Modifier.width(136.dp).stopAtSportsRowEnd(true), icon = Icons.Filled.Add, onClick = onFollow) }
            }
            }
        }
    }
    }
    }
}

/** A finished game with its score on the card says "Final" where the start time was. */
internal fun finishedCardLabel(ctx: android.content.Context, ev: SportsEvent, hideScores: Boolean): String? =
    if (ev.state != GameState.POST || hideScores || !ev.hasScore) null
    else com.nuvio.tv.livetv.sports.displayStatus(ctx, ev) ?: ctx.inAppLanguage().getString(R.string.iptv_sports_status_final)

/** Use the same order as the two crests, including home-first sports. */
internal fun finishedCardScore(state: GameState, sides: List<Side>, hideScores: Boolean): String? {
    if (hideScores || state != GameState.POST || sides.size != 2) return null
    val left = sides[0].score
    val right = sides[1].score
    if (left.isNullOrBlank() || right.isNullOrBlank()) return null
    return shortScore(left, right)
}

/** Both scores on one short line, without a cricket score's overs and target: the game's page has those. */
internal fun shortScore(left: String, right: String, between: String = " – "): String =
    "${withoutOvers(left)}$between${withoutOvers(right)}"

internal fun withoutOvers(score: String): String = score.replace(OVERS, "")

/** What a cricket score has after the runs, such as " (20 ov)": too long for a card, and the game's page has it. */
private val OVERS = Regex("""\s*\([^)]*\bov\b[^)]*\)""")

/**
 * A game as the design's card: both team colours blended across (taken from the crests), the white
 * league mark on top, both crests, a LIVE tag while it is on; the name and the time and channel sit
 * under the card. The card in focus gets an accent outline and a glow.
 */
@Composable
internal fun MuiMatchCard(
    ev: SportsEvent,
    dates: SportsCardDates,
    use24h: Boolean,
    hideScores: Boolean,
    channelName: String?,
    rowArtwork: SportsArtworkPositions,
    modifier: Modifier = Modifier,
    /** Other channels of yours showing the game ("+2" beside the channel tag). */
    moreChannels: Int = 0,
    /** This game plays in the Sports video window: the card says PLAYING (theme colour) where the time or LIVE goes. */
    playing: Boolean = false,
    reminded: Boolean = false,
    fitPair: Boolean = false,
    showArt: State<Boolean>? = null,
    rowDetails: State<Boolean>? = null,
    faded: State<Boolean>? = null,
    requester: FocusRequester? = null,
    onLong: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val two = sides.size == 2
    val official = officialLeagueColor(league)
    // Tennis players have no crests (the feed gives a flag at best): the card is drawn as the tournament's, with both names.
    val crests = two && sport != Sport.TENNIS
    val plainRows = LocalPlainGameRows.current
    val details = if (plainRows) NO_ART else if (rowDetails == null) showArt else remember(rowDetails, showArt) {
        derivedStateOf { rowDetails.value && showArt?.value != false }
    }
    val c1 = if (crests) rememberTeamPaint(sides[0].team, details) else official
    val c2 = if (crests) rememberTeamPaint(sides[1].team, details) else if (two) companion(official) else official
    val caption = if (two) "${sides[0].team.name} ${if (sport.homeFirst) "vs" else "at"} ${sides[1].team.name}" else ev.title
    // Games on another day than today say which day ("Sat 6 Dec · 8:00 PM"), so a card is never just a bare time
    // that could belong to any date. Fight cards at midnight have no real time: they show the date alone.
    // The start time sits on the card (top left, where LIVE goes while the game is on); under the card only the day
    // (games on another day) and a short channel tag with how many more of your channels show it.
    val midnightFight = ev.hasTime && sport == Sport.FIGHTING && isMidnight(ev.startMs)
    val badge = (if (plainRows) finishedCardScore(ev.state, sides, hideScores) else finishedCardLabel(LocalContext.current, ev, hideScores))
        ?: if (ev.state != GameState.LIVE && !midnightFight) startLabel(LocalContext.current, ev, use24h) else null
    val day = remember(ev.startMs, midnightFight, dates) { dates.label(ev.startMs, midnightFight) }
    val tag = remember(channelName) { channelName?.let { shortChannelName(it) } }
    val spread = rememberSpread(ev, hideScores)
    if (plainRows) {
        val plain = remember(ev, hideScores) {
            if (two) sides.map { side ->
                PlainSide(side.rankedName(), if (hideScores || !ev.hasScore) "" else side.score.orEmpty(), Color(side.team.color ?: league?.color ?: 0xFF51607AL))
            } else listOf(PlainSide(ev.title, "", null))
        }
        val status = when {
            playing -> stringResource(R.string.iptv_sports_playing_badge)
            ev.state == GameState.LIVE -> stringResource(R.string.mpb_live).uppercase(Locale.getDefault())
            else -> badge ?: ""
        }
        val more = if (tag != null && moreChannels > 0) "+$moreChannels" else null
        MuiPlainCard(
            header = listOfNotNull(if (reminded) "🔔" else null, league?.name).joinToString(" "),
            status = status, live = ev.state == GameState.LIVE && !playing, sides = plain,
            footer = listOfNotNull(day, spread?.short, tag, more).joinToString("  "),
            modifier = modifier, requester = requester, onLong = onLong, onClick = onClick,
        )
        return
    }
    // The design picked in Sports settings (MuiCardFace.kt draws all four).
    val style = CardStyles.current
    val look = CardLook.cfg(style)
    val faceContext = LocalContext.current
    val facts = remember(ev, hideScores, faceContext) { faceFacts(faceContext, ev, league, sides, hideScores) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        // Measure the caption and badges first. Only the artwork gives up space.
        val artwork = if (fitPair) Modifier.weight(1f, fill = false) else Modifier
        MuiFocusBox(artwork.fillMaxWidth().height(CARD_H), shape = gameCardShape, scale = 1f, glow = true, requester = requester, onLong = onLong, onClick = onClick) { focused ->
            // The glow margin retains a completely faded previous game. Keep its
            // real focus target, dimensions and text so Left still works immediately.
            if (!focused && faded?.value == true) return@MuiFocusBox
            BoxWithConstraints(
                Modifier.fillMaxSize().clip(gameCardShape).background(Mui.Raised)
            ) {
                // Read the artwork gate here so loading a crest leaves the focus target,
                // caption, channel badges and click handlers untouched.
                val imagesReady = showArt?.value != false
                val fullArt = details?.value != false

                val art = if (fullArt) rememberEventArt(ev, league) else if (imagesReady && !crests) SportsPosters.peek(ev) else null
                val cardImage = art?.cardImage
                var imageOk by remember(cardImage) { mutableStateOf(true) }
                val showImage = cardImage != null && imageOk
                if (!showImage) {
                    // While the row moves the crests come from the row's own cache; shadows and colour analysis can wait.
                    val shade = look.halo.toFloat()
                    val icon = if (two) null else androidx.compose.ui.graphics.vector.rememberVectorPainter(sportVector(sport))
                    val crest: @Composable (Int, Dp) -> Unit = { i, size ->
                        if (!crests) FaceCrest(sides[i], sport, size)
                        else if (fullArt) MuiTeamLogo(sides[i].team, size, halo = true, haloAlpha = shade)
                        else MovingCrest(rowArtwork.logos, sides[i].team, size)
                    }
                    MuiCardFace(style, facts, c1, c2, icon, Modifier.fillMaxSize(), if (crests && !imagesReady) null else crest)
                }
                // Every size and position below is a fraction of the card, so it looks the same at any size.
                val ch = maxHeight
                if (showImage && cardImage != null) {
                    val ctx = LocalContext.current
                    AsyncImage(
                        model = remember(cardImage) { artRequest(ctx, cardImage, 640, 360) },
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        // A tall poster is cropped from the top, where its title usually is.
                        alignment = if (cardImage == art?.poster) Alignment.TopCenter else Alignment.Center,
                        modifier = Modifier.fillMaxSize(),
                        onError = { imageOk = false },
                    )
                    // A soft shade at the top keeps the LIVE tag and the league mark readable on any picture.
                    Box(Modifier.fillMaxWidth().height(46.dp).align(Alignment.TopCenter).background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))))
                }
                CardTopLine(ch * 0.07f, if (reminded) ch * 0.14f else 0.dp, Modifier.align(Alignment.TopStart).fillMaxWidth(), tag = {
                    if (playing) MuiText(stringResource(R.string.iptv_sports_playing_badge), size = 12, weight = FontWeight.Black, color = Mui.onAccent, maxLines = 1,
                        modifier = Modifier.padding(ch * 0.07f).clip(RoundedCornerShape(50)).background(Mui.accent).padding(horizontal = 8.dp, vertical = 2.dp))
                    else if (ev.state == GameState.LIVE) MuiLiveTag(Modifier.padding(ch * 0.07f), text = liveWords(faceContext, stringResource(R.string.home_hero_live), ev, hideScores), pill = true)
                    else if (badge != null) MuiText(badge, size = 12, weight = FontWeight.Bold, color = Color.White, maxLines = 1,
                        modifier = Modifier.padding(ch * 0.07f).clip(RoundedCornerShape(50)).background(Color(0xAD000000)).padding(horizontal = 8.dp, vertical = 2.dp))
                }, mark = {
                    if (league != null && imagesReady) GameLeagueBadge(league, rowArtwork.badges, ch, fullArt)
                })
                if (reminded) Icon(Icons.Filled.NotificationsActive, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(ch * 0.07f).size(ch * 0.14f))
            }
        }
        MuiText(caption, size = 16, strong = true, modifier = Modifier.padding(top = 8.dp), maxLines = 1)
        Row(Modifier.padding(top = 4.dp).height(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (day != null) MuiText(day, size = 13, color = Mui.Dim, maxLines = 1)
            if (spread != null) MuiText(spread.short, size = 13, color = spread.color, maxLines = 1)
            if (tag != null) MuiText(tag, size = 12, weight = FontWeight.SemiBold, color = Mui.Text, maxLines = 1,
                modifier = Modifier.weight(1f, fill = false).clip(RoundedCornerShape(5.dp)).background(Mui.Raised).padding(horizontal = 6.dp, vertical = 1.dp))
            if (tag != null && moreChannels > 0) MuiText("+$moreChannels", size = 13, color = Mui.Dim, maxLines = 1)
        }
    }
}

/** Keeps the crest colours from being read for cards that never show them. */
private val NO_ART: State<Boolean> = mutableStateOf(false)

internal fun artRequest(ctx: android.content.Context, url: String, width: Int, height: Int) =
    coil3.request.ImageRequest.Builder(ctx).data(url).size(width = width, height = height).build()

/**
 * The TheSportsDB poster and fanart for an event that gets one (UFC, tennis, golf, racing, shows), or null.
 * Starts from what is already cached, so a card seen before draws its picture at once.
 */
@Composable
internal fun rememberEventArt(ev: SportsEvent, league: League?): EventArt? {
    if (!SportsPosters.wants(ev, league)) return null
    val ctx = LocalContext.current
    val art by produceState(SportsPosters.peek(ev), ev.leagueId, ev.id) {
        SportsPosters.artFor(ctx, ev, league)?.let { value = it }
    }
    return art
}

/** The drawer's picture for an event with no crests: the fanart across the top, the poster as an inset when both exist. */
@Composable
internal fun EventHero(art: EventArt?) {
    val back = art?.backdrop
    val poster = art?.poster
    var backOk by remember(back) { mutableStateOf(true) }
    var posterOk by remember(poster) { mutableStateOf(true) }
    val showBack = back != null && backOk
    val showPoster = poster != null && posterOk && poster != back
    if (!showBack && !showPoster) return
    val ctx = LocalContext.current
    Box(Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(22.dp)).background(Mui.Raised)) {
        if (showBack && back != null) {
            AsyncImage(
                model = remember(back) { artRequest(ctx, back, 1000, 400) },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { backOk = false },
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))))
        }
        if (showPoster && poster != null) {
            AsyncImage(
                model = remember(poster) { artRequest(ctx, poster, 300, 450) },
                contentDescription = null,
                contentScale = if (showBack) ContentScale.Crop else ContentScale.Fit,
                modifier = if (showBack) {
                    Modifier.align(Alignment.CenterStart).padding(12.dp).fillMaxHeight().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp))
                } else {
                    Modifier.align(Alignment.Center).fillMaxHeight().padding(8.dp)
                },
                onError = { posterOk = false },
            )
        }
    }
}

// ------------------------------------------------------------------ the game drawer

@Composable
private fun StatusChip(text: String, color: Color) {
    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.18f)).padding(horizontal = 9.dp, vertical = 2.dp)) {
        MuiText(text, size = 14, weight = FontWeight.Bold, color = color)
    }
}

/** Left (the key toward the side where the buttons wait) moves the focus to [target] instead of nowhere. */
private fun Modifier.jumpLeftTo(target: FocusRequester): Modifier = this.onPreviewKeyEvent { e ->
    if (e.key == Key.DirectionLeft) {
        if (e.type == KeyEventType.KeyDown) runCatching { target.requestFocus() }
        true
    } else false
}

/** One channel (or replay) that shows the game: logo tile, name, one line of detail, and a round play button. */
@Composable
internal fun ChannelPlayRow(m: ChannelMatch, tag: String?, tagColor: Color, requester: FocusRequester?, modifier: Modifier = Modifier, title: String = m.channel.name, onClick: () -> Unit) {
    MuiFocusBox(Modifier.fillMaxWidth().then(modifier), shape = RoundedCornerShape(20.dp), scale = 1f, ring = false, requester = requester, onClick = onClick, fill = Mui.Raised) { focused ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Mui.Raised.copy(alpha = 0.6f)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MuiLogo(m.channel.logo, 46.dp, name = title)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                MuiText(title, size = 19, weight = FontWeight.Bold)
                val detail = listOfNotNull(tag, m.quality).joinToString(" · ")
                if (detail.isNotEmpty()) MuiText(detail, size = 14, weight = FontWeight.SemiBold, color = if (tag != null) tagColor else Mui.Dim)
            }
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (focused) Mui.accent else Mui.Track),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.PlayArrow, null, tint = if (focused) Mui.onAccent else Mui.Text, modifier = Modifier.size(24.dp)) }
        }
    }
}

// ------------------------------------------------------------------ tables

/** The leagues along the top of Tables: yours, with the one [asked] for first when you don't follow it. */
internal fun tableChoices(asked: String?, mine: List<League>): List<League> {
    val league = asked?.let { SportsCatalog.league(it) }
    return if (league == null || mine.any { it.id == league.id }) mine else listOf(league) + mine
}

@Composable
private fun MuiTables(
    vm: SportsViewModel,
    selected: String?,
    follows: com.nuvio.tv.livetv.sports.SportsFollows,
    onMenu: (League) -> Unit,
    /** OK on a team: its card. */
    onTeam: (String, com.nuvio.tv.livetv.sports.StandingsRow, com.nuvio.tv.livetv.sports.Standings) -> Unit = { _, _, _ -> },
    onSelect: (String) -> Unit,
) {
    val asked = remember { selected }
    val extraVersion by vm.extraVersion.collectAsStateWithLifecycle()
    val leagues = remember(follows, extraVersion) {
        tableChoices(asked, vm.repo.tableLeagues(follows).ifEmpty { vm.repo.activeLeagues().filter { vm.repo.mayHaveTable(it) }.take(30) })
    }
    val current = selected?.takeIf { id -> leagues.any { it.id == id } } ?: leagues.firstOrNull()?.id
    if (leagues.isEmpty()) { Note(stringResource(R.string.iptv_sports_tables_follow_hint)); return }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = 4.dp, end = 48.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        itemsIndexed(leagues, key = { _, l -> l.id }) { i, l ->
            LeagueCircle(l.short, l, current == l.id, Modifier.stopAtSportsRowEnd(i == leagues.lastIndex),
                onLong = { onMenu(l) }, onClick = { onSelect(l.id) })
        }
    }
    if (current == null) return
    val league = SportsCatalog.league(current)
    // Done (true) once the answer is in: a league with no table then says so, instead of "Loading" for ever.
    val st by produceState<Pair<Boolean, Standings?>>(false to null, current) {
        value = false to null
        com.nuvio.tv.RemoteMotion.awaitIdle()
        value = true to runCatching { vm.repo.standings(current) }.getOrNull()
    }
    MuiText(league?.name ?: "", size = 20, weight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
    val table = st.second
    if (table == null) { 
        val name = league?.name.orEmpty()
        Note(when {
            !st.first -> stringResource(R.string.iptv_sports_getting_league_table, name)
            // The answer never came: not the same as a league without a table.
            league != null && vm.repo.mayHaveTable(league) -> stringResource(R.string.iptv_sports_table_failed)
            else -> stringResource(R.string.mui_no_table_for, name)
        })
        return
    }
    val cols = table.columns.take(8)
    LazyColumn(Modifier.fillMaxSize().padding(end = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        table.groups.forEach { g ->
            if (table.groups.size > 1) item(key = "g:${g.name}") { MuiText(g.name, size = 15, color = Mui.Dim, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)) }
            item(key = "c:${g.name}") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                    Spacer(Modifier.width(120.dp)); Spacer(Modifier.weight(1f))
                    cols.forEach { MuiText(it.label, size = 12, color = Mui.Dim, modifier = Modifier.width(58.dp), weight = FontWeight.SemiBold) }
                }
            }
            items(g.rows, key = { "r:${g.name}:${it.id}" }) { r ->
                MuiFocusBox(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), scale = 1f, onClick = { onTeam(current, r, table) }) { focused ->
                    Row(
                        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp)).background(if (focused) Mui.Raised else Mui.Card)
                            .drawBehind { r.zone?.let { drawRect(Color(it.color), size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height)) } }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MuiText("${r.pos}", size = 15, weight = FontWeight.Bold, modifier = Modifier.width(36.dp))
                        Box(Modifier.size(28.dp)) {
                            // The table's own crest when it has one; every club without one (CAF Confederation Cup, Brasileirao,
                            // the Algerian league...) is looked up through the logo providers.
                            val rowTeam = remember(r.id, current) { TeamInfo(current, r.id, r.name, r.name, r.abbr, null, null, null, r.logo) }
                            val rowLogo = rememberTeamLogoUrl(rowTeam)
                            if (!rowLogo.isNullOrBlank()) AsyncImage(model = com.nuvio.tv.livetv.sports.SportsImages.secure(rowLogo), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.width(12.dp))
                        MuiText(r.name, size = 15, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        cols.forEach { c -> MuiText(r.values[c.key] ?: "", size = 14, modifier = Modifier.width(58.dp)) }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ all leagues

@Composable
private fun MuiLeagues(
    vm: SportsViewModel,
    settings: com.nuvio.tv.livetv.sports.SportsSettings,
    follows: com.nuvio.tv.livetv.sports.SportsFollows,
    sportName: String?,
    onMenu: (League) -> Unit,
    onOpen: (League) -> Unit,
) {
    val extraVersion by vm.extraVersion.collectAsStateWithLifecycle()
    val grouped = remember(settings, follows, extraVersion) {
        val order = SportsCatalog.sportsOrder(settings)
        // Every league that has data, the ones your region shows first (so AFCON, the Algerian league and the rest of
        // the world's competitions are all reachable here, not only the ones switched on for your region).
        val onNow = vm.repo.activeLeagues(settings, follows).mapTo(HashSet()) { it.id }
        // The leagues that come with the data (FIBA, EuroLeague, non-league football) are in it too.
        SportsCatalog.ordered(settings).filter { (it.espnPath != null || it.id.startsWith("tsdb/")) && !it.guideOnly }
            .sortedBy { if (it.id in onNow) 0 else 1 }
            .groupBy { it.sport }.toList()
            .sortedBy { order.indexOf(it.first).let { i -> if (i < 0) 99 else i } }
    }
    val shown = remember(grouped, sportName) { grouped.filter { sportName == null || it.first.name == sportName } }
    // The restructured list (top leagues, men's and women's apart, by country, a flag on every name): MuiLeagueList.kt.
    MuiLeagueList(shown, single = sportName != null, onMenu = onMenu, onOpen = onOpen)
}

/** A drop shadow in a logo's own shape, directly behind it (zero degrees, no offset), tinted black. */
@Composable
internal fun MatchCardLeagueMark(
    league: League,
    fallbackLogoUrl: String?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    LaunchedEffect(league.id) {
        SportsMatchMarks.preload(ctx, listOf(league.id))
    }
    val markFile by produceState(SportsMatchMarks.peekFile(ctx, league.id), league.id) {
        if (value == null) value = SportsMatchMarks.getOrBuild(ctx, league.id)
    }
    val f = markFile
    if (f != null) {
        Box(modifier.size(size), contentAlignment = Alignment.Center) {
            // The shadow is the mark itself, black and blurred, drawn at the same size in the same place,
            // so it can only sit directly behind the mark.
            val markBitmap by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, f.absolutePath) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { android.graphics.BitmapFactory.decodeFile(f.path) }.getOrNull() }
            }
            val bmp = markBitmap
            if (bmp != null) {
                androidx.compose.foundation.Image(
                    bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.Black, androidx.compose.ui.graphics.BlendMode.SrcIn),
                    alpha = 0.28f,
                    modifier = Modifier.fillMaxSize().blur(3.dp),
                )
                androidx.compose.foundation.Image(
                    bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    } else if (fallbackLogoUrl != null) {
        Box(modifier.size(size), contentAlignment = Alignment.Center) {
            // Same rule for the fallback logo: the shadow is its own symbol, black and blurred, at the same size.
            val sym by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(MuiMarks.peek(fallbackLogoUrl), fallbackLogoUrl) {
                if (value == null) value = MuiMarks.symbol(fallbackLogoUrl)
            }
            val s = sym
            if (s != null && !MuiMarks.isRejected(s) && !MuiMarks.isFilled(s)) {
                androidx.compose.foundation.Image(
                    bitmap = s.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.Black, androidx.compose.ui.graphics.BlendMode.SrcIn),
                    alpha = 0.28f,
                    modifier = Modifier.fillMaxSize().blur(3.dp),
                )
            }
            MuiLeagueMark(fallbackLogoUrl, size, Modifier, fallbackText = league.short, skeleton = true)
        }
    } else {
        MuiText(league.short, size = 13, weight = FontWeight.Black, modifier = modifier)
    }
}

/**
 * The page as it was last on screen. Its lists are let go of a few seconds after the app is left, and made again on the
 * way back; until they are, the page stays as it was instead of dropping to "Loading" and losing the highlight. Kept
 * outside the page, because Android may also close the whole screen while the TV is elsewhere (see [rememberLeftOn]).
 */
private object LastShown {
    private var known: List<SportsEvent> = emptyList()
    private var page: com.nuvio.tv.livetv.sports.SportsPageData? = null
    private var profile: Any? = null

    fun keep(known: List<SportsEvent>, page: com.nuvio.tv.livetv.sports.SportsPageData?, profile: Any?) {
        this.known = known
        this.page = page
        this.profile = profile
    }

    fun known(profile: Any?): List<SportsEvent> = if (this.profile == profile) known else emptyList()
    fun page(query: SportsPageQuery, profile: Any?): com.nuvio.tv.livetv.sports.SportsPageData? =
        page?.takeIf { it.query == query && this.profile == profile }
}

/**
 * The game whose card had the highlight when a video was opened from Sports, or when Android closed the screen; the card
 * gets it back when Sports returns.
 */
private object ReturnCard {
    @Volatile var id: String? = null

    private var place: Any? = null
    private var game: () -> String? = { null }

    /** The game whose card has the highlight now. */
    val current: String? get() = if (place != null) game() else null

    /** A card, or a row drawn as one, got or lost the highlight. */
    fun focus(place: Any, focused: Boolean, game: () -> String?) {
        if (focused) { this.place = place; this.game = game } else if (this.place == place) this.place = null
    }
}

/** What had the highlight when Android closed the screen: a game's card, or ("") something else on the page. */
private class LeftOn(val place: String?) {
    val card: String? get() = place?.ifEmpty { null }
}

/**
 * Android closes an app's screen while another app is in front when memory runs short (always, with the developer option
 * "Don't keep activities"). On the way back the page is built anew, scrolled as it was but with nothing highlighted, so
 * [highlighted] is saved with the screen. Going to another of the app's own pages saves nothing: they hand it over themselves.
 */
@Composable
private fun rememberLeftOn(highlighted: () -> String?): LeftOn {
    val screen = (androidx.compose.ui.platform.LocalContext.current as? com.nuvio.tv.MainActivity)?.lifecycle
    return rememberSaveable(saver = androidx.compose.runtime.saveable.Saver<LeftOn, String>(
        save = { if (screen?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) == false) highlighted() else null },
        restore = { LeftOn(it) },
    )) { LeftOn(null) }
}

/** How long a card may take to come back before the highlight goes to the top of the page instead. */
private const val RETURN_WAIT_MS = 6_000L

/** Put inside a game card's slot: if this is the card the person came back from, it takes the highlight again. */
@Composable
private fun ReturnFocusTo(id: String, opener: FocusRequester) {
    if (ReturnCard.id != id) return
    // Scrolling to the game makes its card the row's first, and the first card takes over the row's own requester.
    val target by androidx.compose.runtime.rememberUpdatedState(opener)
    LaunchedEffect(id) {
        delay(250)
        if (ReturnCard.id == id) { ReturnCard.id = null; runCatching { target.requestFocus() } }
    }
}

private const val LEAGUE_WAIT_MS = 20_000L

/** The page's picked league (or, with only a sport picked, all of that sport's leagues) has no games read yet. */
private fun leaguePending(vm: SportsViewModel, d: com.nuvio.tv.livetv.sports.SportsPageData, ready: Set<String>): Boolean {
    d.league?.let { return !vm.repo.leagueSettled(it, ready) }
    if (d.allSport == null || d.sportLeagues.isEmpty()) return false
    return d.sportLeagues.none { vm.repo.leagueSettled(it.id, ready) }
}

/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
// UI-thread handoff between one row of read-ahead and visible crests. Coil
// still owns the pixels. Never retain a team's bitmap after its eviction.
internal class SportsCrestWindow<T : Any> {
    private class CrestRef<T : Any>(val px: Int, image: T) : WeakReference<T>(image)
    private val images = object : LinkedHashMap<String, CrestRef<T>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CrestRef<T>>) = size > 32
    }

    fun get(url: String, px: Int): T? = images[url]?.takeIf { it.px >= px }?.get()
    fun put(url: String, px: Int, image: T) { images[url] = CrestRef(px, image) }
}

/**
 * A row of All Events, per day, sport and league: what a row remembers (the card it was on, how far it was scrolled)
 * belongs to the games it showed. With the title alone, another day's Upcoming opened on the card of the day before.
 */
internal fun sectionRowKey(title: String, page: com.nuvio.tv.livetv.sports.SportsPageQuery): String =
    listOf("h", page.day, page.chip, page.allSportPick, page.leaguePick, title).joinToString(":")

internal class SportsArtworkPositions {
    val logos = SportsCrestWindow<android.graphics.Bitmap>()
    val badges = LeagueBadgeWindow<coil3.Image>()
    val shelf = CardShelf()
    private val positions = mutableMapOf<String, Int>()

    fun save(key: String, start: Int) { positions[key] = start }

    fun window(key: String, events: List<SportsEvent>, start: Int): List<SportsEvent> {
        val count = minOf(5, events.size)
        val first = (positions[key] ?: start).coerceIn(0, events.size - count)
        return events.subList(first, first + count)
    }
}

internal fun nextSportsArtworkRow(first: Int, last: Int, backward: Boolean, total: Int): Int? {
    if (first < 0 || last < first) return null
    return (if (backward) first - 1 else last + 1).takeIf { it in 0 until total }
}

/** Follow the viewport even when a held D-pad leaves focus behind until release. */
@Composable
private fun rememberSportsArtwork(
    column: LazyListState,
    data: Any?,
    revision: Any,
    row: (Int, SportsArtworkPositions) -> List<SportsEvent>,
): SportsArtworkPositions {
    val positions = remember(column) { SportsArtworkPositions() }
    val ctx = LocalContext.current.applicationContext
    val style = CardStyles.current
    val px = with(LocalDensity.current) { (CARD_H * CardLook.cfg(style).crest.toFloat()).roundToPx() }
    val markPx = with(LocalDensity.current) { (CARD_H * LEAGUE_MARK_FRACTION).roundToPx().coerceAtLeast(1) }
    LaunchedEffect(column, data, revision, px, markPx) {
        snapshotFlow {
            val layout = column.layoutInfo
            val items = layout.visibleItemsInfo
            nextSportsArtworkRow(items.firstOrNull()?.index ?: -1, items.lastOrNull()?.index ?: -1,
                column.lastScrolledBackward, layout.totalItemsCount)
        }.collectLatest { index ->
            // A null target cancels an older request at the edge or when the list empties.
            if (index == null || PlaybackDecodeGate.playing) return@collectLatest
            val events = row(index, positions)
            if (events.isNotEmpty()) BackgroundWork.prefetchArtworkWhenIdle {
                // A slow league badge must never hold up either team's crest.
                kotlinx.coroutines.coroutineScope {
                    launch {
                        val seen = HashSet<String>()
                        for (event in events) {
                            if (PlaybackDecodeGate.playing) break
                            if (!seen.add(event.leagueId)) continue
                            val url = knownLeagueBadge(event.leagueId) ?: continue
                            positions.badges.slot(url, markPx).loadBadge(ctx, url, markPx)
                        }
                    }
                    readAheadCards(ctx, events, px, positions.logos)
                }
            }
        }
    }
    return positions
}

internal fun crestRequest(ctx: android.content.Context, url: String, px: Int) =
    SportsImages.request(ctx, SportsImages.sized(url, px) ?: SportsImages.secure(url), px)

/** Reuse the card's exact request. Draw a moving badge without laying out an image, mask and shadow. */
@Composable
private fun movingCrest(window: SportsCrestWindow<android.graphics.Bitmap>, team: TeamInfo, px: Int): State<androidx.compose.ui.graphics.ImageBitmap?> {
    val ctx = LocalContext.current.applicationContext
    val url = remember(team) { SportsLogoResolver.peek(team) ?: team.logo }
    return androidx.compose.runtime.key(window, url, px) {
        val cached = remember { url?.let { window.get(it, px) }?.takeUnless { it.isRecycled } }
        if (cached != null) {
            remember { mutableStateOf(cached.asImageBitmap()) }
        } else produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, url, px) {
            if (url.isNullOrBlank() || px <= 0) return@produceState
            val loader = coil3.SingletonImageLoader.get(ctx)
            val request = crestRequest(ctx, url, px)
            val result = loader.execute(request)
            val image = if (result is coil3.request.ErrorResult && request.data != SportsImages.secure(url)) {
                loader.execute(SportsImages.request(ctx, SportsImages.secure(url), px)).image
            } else result.image
            val bitmap = (image as? coil3.BitmapImage)?.bitmap ?: return@produceState
            window.put(url, px, bitmap)
            value = bitmap.asImageBitmap()
        }
    }
}

@Composable
private fun MovingCrest(window: SportsCrestWindow<android.graphics.Bitmap>, team: TeamInfo, crest: Dp) {
    val px = with(LocalDensity.current) { crest.roundToPx() }
    val image = movingCrest(window, team, px)
    Spacer(Modifier.size(crest).drawBehind {
        val bitmap = image.value ?: return@drawBehind
        val scale = px.toFloat() / maxOf(bitmap.width, bitmap.height)
        val w = (bitmap.width * scale).roundToInt()
        val h = (bitmap.height * scale).roundToInt()
        drawImage(bitmap,
            dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - w) / 2f).roundToInt(), ((size.height - h) / 2f).roundToInt()),
            dstSize = androidx.compose.ui.unit.IntSize(w, h))
    })
}

/** One speculative load at a time. Visible cards own provider lookups and fallback. */
private suspend fun readAheadCards(ctx: android.content.Context, events: List<SportsEvent>, crestPx: Int, window: SportsCrestWindow<android.graphics.Bitmap>) {
    if (crestPx <= 0 || PlaybackDecodeGate.playing) return
    val loader = coil3.SingletonImageLoader.get(ctx)
    val seen = HashSet<String>()
    for (event in events) {
        val sport = SportsCatalog.league(event.leagueId)?.sport ?: Sport.OTHER
        if (sport == Sport.TENNIS) continue
        val sides = event.ordered(sport)
        if (sides.size != 2) continue
        for (side in sides) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (PlaybackDecodeGate.playing) return
            val url = SportsLogoResolver.peek(side.team) ?: side.team.logo
            if (url.isNullOrBlank() || !seen.add(url)) continue
            if (window.get(url, crestPx)?.isRecycled == false) continue
            val image = loader.execute(crestRequest(ctx, url, crestPx)).image
            if (image is coil3.BitmapImage) window.put(url, crestPx, image.bitmap)
        }
    }
}

