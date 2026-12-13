@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.PlayArrow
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.GridView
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
import com.nuvio.tv.livetv.sports.SportsLeagueLogos
import com.nuvio.tv.livetv.sports.SportsLogoResolver
import com.nuvio.tv.livetv.sports.SportsLookPrefs
import com.nuvio.tv.livetv.sports.SportsPosters
import com.nuvio.tv.livetv.sports.SportsRows
import com.nuvio.tv.livetv.sports.SportsLogoImage
import com.nuvio.tv.livetv.sports.SportsMatchMarks
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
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
import java.util.Date
import java.util.Locale

// The spec's card, measured at 1920 px wide and laid out in design dp (the 1200 dp design width: x 0.625), so the screen
// scale (MuiScale) carries it to any TV or monitor with the same proportions: 397 x 219 px, radius 28, gap 36.
internal val CARD_W = 248.dp
internal val CARD_H = 137.dp
private val CARD_R = 17.5.dp
private val CARD_GAP = 22.5.dp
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
    /** True while the floating navigation pill sits in the top-left corner: the top bar starts after it. */
    reserveNavPill: Boolean = false,
    viewModel: SportsViewModel = hiltViewModel(),
) {
    val vm = viewModel
    val events by vm.events.collectAsStateWithLifecycle()
    val known by vm.known.collectAsStateWithLifecycle()
    val matches by vm.matches.collectAsStateWithLifecycle()
    val follows by vm.follows.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val use24h by vm.use24h.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val raw by vm.pageData.collectAsStateWithLifecycle()

    var day by rememberSaveable { mutableIntStateOf(0) }
    if (day < 0) day = 0
    var chipSaved by rememberSaveable { mutableStateOf<String?>(null) }
    var sportPick by rememberSaveable { mutableStateOf<String?>(null) }
    var leaguePick by rememberSaveable { mutableStateOf<String?>(null) }
    var view by rememberSaveable { mutableStateOf("home") }
    var tableLeague by rememberSaveable { mutableStateOf<String?>(null) }
    var drawer by remember { mutableStateOf<SportsEvent?>(null) }
    var followOpen by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Long OK on a sport in the top bar (or a league in My Sports) opens a small "move" menu.
    var sportOrder by remember { mutableStateOf(MuiOrder.load(ctx)) }
    var moveSport by remember { mutableStateOf<Sport?>(null) }
    var sportHidden by remember { mutableStateOf(MuiOrder.loadHidden(ctx)) }
    var manageOpen by remember { mutableStateOf(false) }
    var pillMenu by remember { mutableStateOf<String?>(null) }
    var ufcEvent by remember { mutableStateOf<SportsEvent?>(null) }
    var moveLeague by remember { mutableStateOf<League?>(null) }

    val chip = chipSaved ?: if (follows.isEmpty) CHIP_ALL else CHIP_MINE
    val query = SportsPageQuery(day, chip, sportPick, null, leaguePick)
    LaunchedEffect(query) { vm.setPageQuery(query) }
    val data = sportsPageFor(query, raw)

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
    BackHandler(enabled = origin != null && drawer == null) { origin?.let { onReturnTo(it.route) } }

    fun watch(ev: SportsEvent, m: ChannelMatch) {
        SportsLaunch.openedFromSports(ev.id)
        vm.watch(m)
        onOpenLive()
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
        if (!showTables && view == "tables") view = "home"
        if (!showUfc && view == "ufc") { view = "home"; ufcEvent = null }
        if (!showAll && chipSaved == CHIP_ALL && sportPick == null) { chipSaved = CHIP_MINE; leaguePick = null }
    }

    MuiTheme {
    MuiScrollSpec {
        MuiScale {
        // Design frame: the same start margin as Live TV, pills 27 from the top. Nothing is padded on the right
        // for the card rows: they run to the edge of the screen so you can see there is more to scroll to.
        Column(Modifier.fillMaxSize().muiKeySound().background(Mui.Bg).muiTopBarInset(reserveNavPill, 27.dp, 50.dp).padding(start = MuiMargin).muiHoldLeftStopsAtEdge()
            // While a drawer (or the follow list) is open nothing on the page behind can take focus, however focus got lost.
            .focusProperties { enter = { if (drawer != null || followOpen) FocusRequester.Cancel else FocusRequester.Default } }
            .focusGroup()) {
          // While a game's drawer is open the page behind it stays in place (and comes back as it was), seen
          // through a soft dark veil (see MuiMatchDrawer) so the drawer reads as the thing in front.
          Box(Modifier.fillMaxSize()) {
          Column(Modifier.fillMaxSize()) {
            // ---- top bar: it starts after the navigation pill's measured edge and runs to the right edge
            Row(Modifier.fillMaxWidth().height(50.dp).muiNavPillInset(reserveNavPill, MuiMargin), verticalAlignment = Alignment.CenterVertically) {
                val barState = androidx.compose.foundation.lazy.rememberLazyListState()
                // The pills fade out where they run past either edge, on the side that has more (no hard cut).
                val barBefore by remember(barState) { androidx.compose.runtime.derivedStateOf { barState.canScrollBackward } }
                val barAfter by remember(barState) { androidx.compose.runtime.derivedStateOf { barState.canScrollForward } }
                LazyRow(
                    Modifier.weight(1f).muiEdgeFade(start = if (barBefore) 40.dp else 0.dp, end = if (barAfter) 56.dp else 0.dp),
                    state = barState, horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(start = 8.dp, end = 48.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    item { MuiPill(stringResource(R.string.mui_my_sports), view == "home" && chip == CHIP_MINE, vector = Icons.Filled.Star, onClick = { chipSaved = CHIP_MINE; view = "home"; sportPick = null; leaguePick = null }) }
                    if (showAll) item { MuiPill(stringResource(R.string.mui_all_events), view == "home" && chip == CHIP_ALL && sportPick == null, vector = Icons.Filled.Schedule,
                        onLong = { pillMenu = ALL_PILL },
                        onClick = { chipSaved = CHIP_ALL; view = "home"; sportPick = null; leaguePick = null }) }
                    if (showTables) item { MuiPill(stringResource(R.string.mui_tables), view == "tables", vector = Icons.Filled.EmojiEvents,
                        onLong = { pillMenu = TABLES_PILL },
                        onClick = { view = "tables" }) }
                    items(sportsInBar, key = { it.name }) { sp ->
                        MuiPill(sp.label, view != "tables" && chip == CHIP_ALL && sportPick == sp.name, vector = sportVector(sp),
                            onLong = { moveSport = sp },
                            onClick = { chipSaved = CHIP_ALL; view = "home"; sportPick = sp.name; leaguePick = null })
                    }
                    // The UFC page (its own events, trailers and posters), as in the design.
                    if (showUfc) item { MuiPill("UFC", view == "ufc", vector = Icons.Filled.SportsMma,
                        onLong = { pillMenu = UFC_PILL },
                        onClick = { chipSaved = CHIP_ALL; view = "ufc"; ufcEvent = null; sportPick = null; leaguePick = null }) }
                    // Adds sports (and the Tables and All Events buttons) to the bar, or takes them out: plain OK.
                    item { MuiPill("Sports", false, vector = Icons.Filled.Add, onClick = { manageOpen = true }) }
                    item { MuiPill(stringResource(R.string.mui_follow), false, vector = Icons.Filled.Edit, onClick = { followOpen = true }) }
                    item { MuiPill(stringResource(R.string.mui_multiview), false, vector = Icons.Outlined.GridView, onClick = { onOpenMultiview(vm.prepareMultiview()) }) }
                }
            }
            Spacer(Modifier.height(24.dp))

            // The UFC league (from its circle or the fighting sport) opens the UFC page too: hero, trailers and posters.
            val effView = if (view == "home" && chip != CHIP_MINE && leaguePick == UFC_LEAGUE_ID) "ufc" else view
            when (effView) {
                "tables" -> MuiTables(vm, tableLeague, follows, onMenu = { moveLeague = it }) { tableLeague = it }
                "ufc" -> {
                    val ufcEvents = remember(events, known) { (known + events).distinctBy { it.id } }
                    val open = ufcEvent
                    if (open == null) MuiUfcPage(vm, ufcEvents, now, use24h, onOpen = { ufcEvent = it }, onWatch = { ev, m -> watch(ev, m) },
                        onPlayClip = { clip -> SportsLaunch.openedFromSports(clip.id); vm.playReplay(com.nuvio.tv.livetv.sports.SportsVideos.match(clip.asVideo())) { onOpenLive() } })
                    else MuiUfcEventPage(vm, open, use24h, onBack = { ufcEvent = null },
                        onWatch = { m -> watch(open, m) },
                        onWatchHighlight = { m -> SportsLaunch.openedFromSports(open.id); vm.playReplay(m) { onOpenLive() } })
                }
                "leagues" -> MuiLeagues(vm, settings, follows, sportPick, onMenu = { moveLeague = it },
                    onOpen = { l -> chipSaved = CHIP_ALL; sportPick = l.sport.name; leaguePick = l.id; view = "home" })
                else -> {
                    if (chip != CHIP_MINE) DayPills(vm.repo, day) { day = it }

                    val d = data
                    when {
                        d == null -> Note(if (loading) stringResource(R.string.mui_loading_scores) else (problem ?: stringResource(R.string.mui_loading)))
                        chip == CHIP_MINE -> MyRows(d, follows, matches, now, use24h, settings.hideScores, onOpen = { drawer = it }, onFollow = { followOpen = true },
                            onLeague = { l -> chipSaved = CHIP_ALL; sportPick = l.sport.name; leaguePick = l.id },
                            onMoveLeague = { moveLeague = it })
                        else -> Sections(d, matches, now, use24h, settings.hideScores, problem,
                            highlights = { l -> HighlightsRow(l) { clip -> SportsLaunch.openedFromSports(clip.id); vm.playReplay(com.nuvio.tv.livetv.sports.SportsVideos.match(clip.asVideo())) { onOpenLive() } } },
                            reminders = remember(follows) { follows.reminders.mapTo(HashSet()) { it.eventId } },
                            allEvents = events, dayRange = dayRange,
                            onOpen = { drawer = it },
                            onLeague = { leaguePick = it.id },
                            onSeeAll = { view = "leagues" },
                            onTable = { id -> tableLeague = id; view = "tables" },
                            pending = leagueLoading && !leagueWaitOver,
                            hasTable = leagueHasTable)
                    }
                }
            }
          }
          }
        }
        }
    }
    }

    moveSport?.let { sp ->
        val list = sportsInBar.map { it.name }
        val i = list.indexOf(sp.name)
        MuiReorderMenu(
            title = sp.label, subtitle = stringResource(R.string.mui_order_in_the_top_bar), backLabel = stringResource(R.string.mui_move_left), forwardLabel = stringResource(R.string.mui_move_right),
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
                MuiItem("Remove sport", hint = "Take it out of the top bar. Bring it back with the Sports button.", icon = Icons.Filled.VisibilityOff) {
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
        MuiMenu(
            title = "Top bar", subtitle = "OK puts a button in the bar or takes it out. Hold OK on a sport in the bar to move it.", onClose = { manageOpen = false },
            items = buildList {
                add(MuiItem(stringResource(R.string.mui_all_events), hint = if (showAll) "In the bar" else "Not in the bar", selected = showAll, icon = Icons.Filled.Schedule) { toggle(ALL_PILL) })
                add(MuiItem(stringResource(R.string.mui_tables), hint = if (showTables) "In the bar" else "Not in the bar", selected = showTables, icon = Icons.Filled.EmojiEvents) { toggle(TABLES_PILL) })
                add(MuiItem("UFC", hint = if (showUfc) "In the bar" else "Not in the bar", selected = showUfc, icon = Icons.Filled.SportsMma) { toggle(UFC_PILL) })
                sportsActive.forEach { sp ->
                    val inBar = sp.name !in sportHidden
                    add(MuiItem(sp.label, hint = if (inBar) "In the bar" else "Not in the bar", selected = inBar, icon = sportVector(sp)) { toggle(sp.name) })
                }
                add(MuiItem(stringResource(R.string.mui_done), icon = Icons.Filled.Check) { manageOpen = false })
            },
        )
    }
    pillMenu?.let { key ->
        val title = when (key) { TABLES_PILL -> stringResource(R.string.mui_tables); UFC_PILL -> "UFC"; else -> stringResource(R.string.mui_all_events) }
        MuiMenu(
            title = title, subtitle = "Take it out of the top bar. Bring it back with the Sports button.", onClose = { pillMenu = null },
            items = listOf(
                MuiItem("Remove from the top bar", icon = Icons.Filled.VisibilityOff) {
                    sportHidden = sportHidden + key
                    MuiOrder.saveHidden(ctx, sportHidden)
                    pillMenu = null
                },
                MuiItem(stringResource(R.string.mui_done), icon = Icons.Filled.Check) { pillMenu = null },
            ),
        )
    }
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
                if (lg.id in follows.pins) MuiItem("Unpin ${lg.short}", hint = "Takes it out of My Sports and Tables", icon = Icons.Filled.VisibilityOff) {
                    vm.repo.togglePin(lg.id); LiveTvNotice.show("${lg.short} unpinned"); moveLeague = null
                } else if (lg.id in follows.leagues) MuiItem("Stop following ${lg.short}", hint = "Takes it out of My Sports and Tables", icon = Icons.Filled.VisibilityOff) {
                    vm.repo.toggleLeague(lg.id); LiveTvNotice.show("${lg.short} removed"); moveLeague = null
                } else if (i < 0) MuiItem("Pin ${lg.short}", hint = "Shows it in My Sports and Tables", icon = Icons.Filled.Add) {
                    vm.repo.togglePin(lg.id); LiveTvNotice.show("${lg.short} pinned"); moveLeague = null
                } else MuiItem("${lg.short} comes from a team you follow", hint = "Unfollow the team to remove it", icon = Icons.Filled.Star) { },
            ),
        )
    }

    drawer?.let { ev ->
        MuiMatchDrawer(vm, ev, now, use24h, settings.hideScores,
            onClose = { drawer = null },
            onWatch = { m -> watch(ev, m) },
            onWatchHighlight = { m -> SportsLaunch.openedFromSports(ev.id); vm.playReplay(m) { onOpenLive() } })
    }
    if (followOpen) MuiFollow(vm, onClose = { followOpen = false })
}

// ------------------------------------------------------------------ small pieces

/** The order you gave the sports in the top bar (kept on this device). */
/** Keys in the hidden set for the two fixed pills (sports are kept by their enum name). */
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

/** A thin fade at the bottom edge while the list can still scroll: rows run off the screen, not into a wall. */
@Composable
private fun BoxScope.MoreBelow(state: androidx.compose.foundation.lazy.LazyListState) {
    val more by remember(state) { androidx.compose.runtime.derivedStateOf { state.canScrollForward } }
    if (more) {
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(44.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Mui.Bg.copy(alpha = 0.92f)))),
        )
    }
}

@Composable
private fun Note(text: String) {
    MuiText(text, size = 16, color = Mui.Dim, modifier = Modifier.padding(top = 24.dp))
}

@Composable
private fun DayPills(repo: SportsRepository, day: Int, onDay: (Int) -> Unit) {
    val fmt = remember { SimpleDateFormat("EEE d", Locale.getDefault()) }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    // The dates fade out where they run past either edge (instead of being cut off hard), on the side that has more.
    val moreBefore by remember(state) { androidx.compose.runtime.derivedStateOf { state.canScrollBackward } }
    val moreAfter by remember(state) { androidx.compose.runtime.derivedStateOf { state.canScrollForward } }
    LazyRow(
        state = state, horizontalArrangement = Arrangement.spacedBy(9.dp),
        contentPadding = PaddingValues(start = GLOW_ROOM, end = 48.dp, top = 6.dp, bottom = 6.dp),
        modifier = Modifier.fillMaxWidth().glowRoom().padding(bottom = 10.dp)
            .muiEdgeFade(start = if (moreBefore) 40.dp else 0.dp, end = if (moreAfter) 56.dp else 0.dp),
    ) {
        // From today on: no way back into the days that are over.
        items((0..SportsRepository.DAYS_AHEAD).toList()) { off ->
            val label = when (off) { 0 -> stringResource(R.string.mui_today); 1 -> stringResource(R.string.mui_tomorrow); -1 -> stringResource(R.string.mui_yesterday); else -> fmt.format(Date(repo.dayStart(off))) }
            MuiPill(label, off == day, height = 40.dp, onClick = { onDay(off) })
        }
    }
}

private fun sportVector(sp: Sport): ImageVector = when (sp) {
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
private fun LeagueCircle(text: String, league: League?, selected: Boolean, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    MuiFocusBox(Modifier.size(56.dp), shape = CircleShape, scale = 1f, onClick = onClick, onLong = onLong) { focused ->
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
 * the best one the logo providers have (see [SportsLogoResolver]: TheSportsDB, football-logos, SportsDataverse, ESPN,
 * the one picked in Sports settings first). When no provider has anything and the feed has none, the letters remain.
 */
/** A league's logo: the feed's right away, then the best the provider chain has (see [LeagueLogoResolver]). */
@Composable
internal fun rememberLeagueLogo(league: League?): String? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    SportsLeagueLogos.install(ctx.applicationContext)
    val feed = league?.let { SportsFeeds.leagueLogos[it.id] }
    val gen = SportsLogoResolver.generation
    // Starts from the answer already in memory (if any), so a logo seen before doesn't swap from the feed's a moment later.
    val known = remember(league?.id, gen) { league?.let { SportsLogoResolver.peekLeague(it.id) } }
    val resolved by androidx.compose.runtime.produceState(known, league?.id, feed, gen) {
        value = if (league == null) null else runCatching { com.nuvio.tv.livetv.sports.LeagueLogoResolver.resolve(ctx, league.id, league.name, feed) }.getOrNull()
    }
    return resolved ?: feed
}

@Composable
internal fun rememberTeamLogoUrl(team: TeamInfo): String? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val gen = SportsLogoResolver.generation
    val choice = SportsLookPrefs.logoProvider
    // The first value is the answer already in memory (saved in sports_logo_answers.json and read in the background when
    // Sports opens). It used to start empty, so a card drawn again (scrolled back to) showed the feed's crest first and then
    // swapped to the resolved one: the crest loaded twice and its shadow started over. Same answer, now from the first frame.
    val known = remember(team.key, team.name, gen, choice) { SportsLogoResolver.peek(team) }
    val resolved by androidx.compose.runtime.produceState(known, team.key, team.name, gen, choice) {
        value = runCatching { SportsLogoResolver.resolve(ctx, team)?.url }.getOrNull()
    }
    return resolved ?: SportsLogoResolver.instant(ctx, team) ?: team.logo
}

@Composable
internal fun MuiTeamLogo(team: TeamInfo, size: Dp, halo: Boolean = false, haloAlpha: Float? = null) {
    val c = teamColor(team)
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
                val mask by androidx.compose.runtime.produceState(stored, url) {
                    if (value == null) value = runCatching { CrestMasks.shadowStored(ctx, url) }.getOrNull()
                    if (value == null) {
                        androidx.compose.runtime.snapshotFlow { crestShown }.first { it }
                        value = runCatching { CrestMasks.shadow(ctx, url) }.getOrNull()
                    }
                }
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
            Box(Modifier.fillMaxSize().clip(CircleShape).badgeGradient(c), contentAlignment = Alignment.Center) {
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

/** A row's title; its sport(s) shown as vector glyphs in the accent colour (never emoji). */
@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier, sports: List<Sport> = emptyList()) {
    // A plain bold heading: no pill, no icons (the design's section titles). [sports] is kept for the callers, unused.
    Row(modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        MuiText(text, size = 24, strong = true, modifier = Modifier.weight(1f, fill = false))
    }
}

private fun sportsOf(events: List<SportsEvent>): List<Sport> =
    events.mapNotNull { SportsCatalog.league(it.leagueId)?.sport }.distinct()

@Composable
private fun LeagueHeader(league: League, onTable: ((String) -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 48.dp)) {
        LeagueDisc(league, 96.dp)
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f)) {
            MuiText(league.name, size = 38, strong = true)
            MuiText(league.sport.label, size = 20, color = Mui.Dim)
        }
        // Only for a league that has a table (see SportsRepository.tableSupport): no button that waits forever.
        if (onTable != null) MuiPill(stringResource(R.string.mui_table), false, vector = Icons.Filled.EmojiEvents, onClick = { onTable(league.id) })
    }
}

@Composable
private fun LeagueTile(l: League, onClick: () -> Unit) {
    val base = officialLeagueColor(l)
    val logo = rememberLeagueLogo(l)
    MuiFocusBox(Modifier.size(width = 182.dp, height = 74.dp), shape = RoundedCornerShape(18.dp), scale = 1f, glow = true, onClick = onClick) { _ ->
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
private val GLOW_ROOM = 28.dp
private val ROW_END = PaddingValues(start = GLOW_ROOM, end = 48.dp, top = 8.dp, bottom = 8.dp)

/** Makes the list start [room] further left (it is padded back by the same amount), so a glow is not cut at the margin. */
private fun Modifier.glowRoom(room: androidx.compose.ui.unit.Dp = GLOW_ROOM): Modifier = layout { measurable, constraints ->
    val r = room.roundToPx()
    val w = if (constraints.hasBoundedWidth) constraints.maxWidth + r else constraints.maxWidth
    val p = measurable.measure(constraints.copy(minWidth = if (constraints.minWidth > 0) w else 0, maxWidth = w))
    layout(constraints.maxWidth.coerceAtMost(w), p.height) { p.place(-r, 0) }
}

@Composable
private fun Sections(
    d: com.nuvio.tv.livetv.sports.SportsPageData,
    matches: Map<String, List<ChannelMatch>>,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    problem: String?,
    reminders: Set<String>,
    allEvents: List<SportsEvent>,
    dayRange: Pair<Long, Long>,
    onOpen: (SportsEvent) -> Unit,
    onLeague: (League) -> Unit,
    onSeeAll: () -> Unit,
    onTable: (String) -> Unit,
    /** The "Highlights & Recaps" row of a league (see HighlightsRow); drawn for a picked league or sport. */
    highlights: @Composable (League?) -> Unit = {},
    /** The picked league's (or sport's) games are still being read: say so, not "No ... matches". */
    pending: Boolean = false,
    /** The picked league has a table (the header offers it only then). */
    hasTable: Boolean = false,
) {
    val leagueObj = d.league?.let { SportsCatalog.league(it) }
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
        if (!onlyThisDay) l else l.filter { it.startMs >= dayRange.first && it.startMs < dayRange.second }
    }
    val groups = listOf(
        stringResource(R.string.mui_live_matches) to keep(s.live),
        stringResource(R.string.mui_this_week) to keep(s.weekLong),
        // Soonest first, so the dates read in order.
        // Soonest first; a game whose start is long past and which never went live is an old one, not upcoming.
        stringResource(R.string.mui_upcoming_events) to keep(s.upcoming).filter { !it.hasTime || it.startMs >= now - 3 * 3_600_000L }.sortedBy { it.startMs },
        stringResource(R.string.mui_finished) to keep(s.finished),
    ).filter { it.second.isNotEmpty() }
    // Read-ahead (bounded): the first cards of each row get their crests, shadows and ghosts from the files already on the
    // device into memory, so the cards you scroll to are ready instead of loading in (see readAheadCards).
    val readCtx = androidx.compose.ui.platform.LocalContext.current
    val readDensity = androidx.compose.ui.platform.LocalDensity.current
    val readAhead = remember(groups) { groups.flatMap { (_, l) -> l.take(READ_AHEAD_PER_ROW) }.distinctBy { it.id }.take(READ_AHEAD_CARDS) }
    LaunchedEffect(readAhead.map { it.id }) {
        val style = CardStyles.current
        val crestPx = with(readDensity) { (CARD_H * CardLook.cfg(style).crest.toFloat()).roundToPx() }
        readAheadCards(readCtx, readAhead, crestPx, CardStyles.hasGhost(style))
    }
    val circles = d.allSport == Sport.FOOTBALL.name
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val dateFmt = remember { SimpleDateFormat("EEEE d MMMM", Locale.getDefault()) }
    val cardDate = remember { SimpleDateFormat("EEE d MMM", Locale.getDefault()) }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().glowRoom(), state = listState, verticalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(start = GLOW_ROOM, bottom = 60.dp)) {
        if (leagueObj != null) item(key = "league-head") { LeagueHeader(leagueObj, if (hasTable) onTable else null) }
        if (leagueObj == null && circles && d.sportLeagues.isNotEmpty()) item(key = "league-circles") {
            LazyRow(Modifier.glowRoom(), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = ROW_END) {
                items(d.sportLeagues.take(7), key = { it.id }) { l -> LeagueBubble(l, l.name, LEAGUE_D, Modifier.width(136.dp)) { onLeague(l) } }
                item { LeagueBubble(null, stringResource(R.string.mui_see_all), LEAGUE_D, Modifier.width(136.dp), icon = Icons.Filled.ChevronRight, onClick = onSeeAll) }
            }
        }
        if (groups.isEmpty() && pending) {
            item(key = "league-loading") { Note(stringResource(R.string.mui_loading_scores)) }
        } else if (groups.isEmpty() && pickedSport != null) {
            // Nothing of this sport (or league) on this day: say so, for that day only. No card of another day is
            // listed under the message (a card for a later date under "No matches" reads as a contradiction).
            item(key = "no-fights") {
                Column(Modifier.padding(top = 8.dp)) {
                    MuiText("No ${leagueObj?.name ?: pickedSport.label} matches", size = 22, strong = true)
                    MuiText(dateFmt.format(Date(dayRange.first + 12 * 3_600_000L)), size = 16, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
                }
            }
        } else if (groups.isEmpty()) item(key = "none") {
            Note(problem ?: if (leagueObj != null) "No ${leagueObj.name} matches" else stringResource(R.string.mui_nothing_on_this_day))
        }
        groups.forEach { (title, list) ->
            item(key = "h:$title") {
                Column {
                    SectionTitle(title, sports = if (d.allSport == null) sportsOf(list) else listOf(Sport.values().first { it.name == d.allSport }))
                    Spacer(Modifier.height(10.dp))
                    LazyRow(Modifier.glowRoom(), horizontalArrangement = Arrangement.spacedBy(CARD_GAP), contentPadding = ROW_END) {
                        items(list, key = { it.id }) { ev ->
                            MuiMatchCard(ev, now, use24h, hideScores, channelNameOf(matches, ev), Modifier.width(CARD_W), reminded = ev.id in reminders) { onOpen(ev) }
                        }
                    }
                }
            }
        }
        // A sport or league page also carries its highlights and recaps: the picked league's, or the sport's busiest one.
        if (leagueObj != null || pickedSport != null) item(key = "highlights") {
            val rowLeague = leagueObj ?: allEvents.firstOrNull { e -> SportsCatalog.league(e.leagueId)?.sport == pickedSport }?.let { SportsCatalog.league(it.leagueId) }
            highlights(rowLeague)
        }
        if (leagueObj == null && !circles && d.sportLeagues.isNotEmpty()) item(key = "leagues") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 48.dp)) {
                    SectionTitle(stringResource(R.string.mui_leagues), Modifier.weight(1f))
                    MuiPill(stringResource(R.string.mui_all_leagues), false, height = 40.dp, onClick = onSeeAll)
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(Modifier.glowRoom(), horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = ROW_END) {
                    items(d.sportLeagues, key = { it.id }) { l -> LeagueTile(l) { onLeague(l) } }
                }
            }
        }
    }
    MoreBelow(listState)
    }
}

private fun isMidnight(ms: Long): Boolean {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    return c.get(java.util.Calendar.HOUR_OF_DAY) == 0 && c.get(java.util.Calendar.MINUTE) == 0
}

@Composable
private fun MyRows(
    d: com.nuvio.tv.livetv.sports.SportsPageData,
    follows: com.nuvio.tv.livetv.sports.SportsFollows,
    matches: Map<String, List<ChannelMatch>>,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    onOpen: (SportsEvent) -> Unit,
    onFollow: () -> Unit,
    onLeague: (League) -> Unit,
    onMoveLeague: (League) -> Unit,
) {
    val page = d.rows
    // Followed leagues in the order of My Sports (move one with a long OK).
    val followed = remember(follows) {
        SportsRows.rowKeys(follows).filter { it.startsWith("l:") }.mapNotNull { SportsCatalog.league(it.drop(2)) }
    }
    val reminders = remember(follows) { follows.reminders.mapTo(HashSet()) { it.eventId } }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().glowRoom(), state = listState, verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = GLOW_ROOM, bottom = 60.dp)) {
        item(key = "followed") {
            LazyRow(Modifier.glowRoom(), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = ROW_END) {
                items(followed, key = { it.id }) { l -> LeagueBubble(l, l.name, LEAGUE_D, Modifier.width(136.dp), onLong = { onMoveLeague(l) }) { onLeague(l) } }
                item { LeagueBubble(null, stringResource(R.string.mui_follow_more), LEAGUE_D, Modifier.width(136.dp), icon = Icons.Filled.Add, onClick = onFollow) }
            }
        }
        if (page == null || (page.heroes.isEmpty() && page.rows.isEmpty())) {
            item(key = "empty") {
                Column(Modifier.padding(top = 10.dp)) {
                    MuiText(stringResource(R.string.mui_follow_teams_and_leagues_to_build_my_s), size = 20, weight = FontWeight.SemiBold)
                    MuiText(stringResource(R.string.mui_their_games_results_and_tables_show_up), size = 16, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
                }
            }
            return@LazyColumn
        }
        if (page.heroes.isNotEmpty()) {
            item(key = "hero") {
                Column {
                    SectionTitle(stringResource(R.string.mui_live_matches), sports = sportsOf(page.heroes))
                    Spacer(Modifier.height(10.dp))
                    LazyRow(Modifier.glowRoom(), horizontalArrangement = Arrangement.spacedBy(CARD_GAP), contentPadding = ROW_END) {
                        items(page.heroes, key = { it.id }) { ev ->
                            MuiMatchCard(ev, now, use24h, hideScores, channelNameOf(matches, ev), Modifier.width(CARD_W), reminded = ev.id in reminders) { onOpen(ev) }
                        }
                    }
                }
            }
        }
        items(page.rows, key = { it.key }) { row ->
            Column {
                SectionTitle(row.title, sports = sportsOf(row.events).let { if (row.kind == com.nuvio.tv.livetv.sports.SportsRow.Kind.UPCOMING) it else it.take(1) })
                Spacer(Modifier.height(10.dp))
                // The row starts at the game that is on or next: the games before it (the timeline's past) are not
                // in the row, so there is no scrolling back into old matches.
                val ahead = remember(row.events, row.startIndex) { row.events.drop(row.startIndex.coerceIn(0, row.events.size)).ifEmpty { row.events.takeLast(1) } }
                LazyRow(Modifier.glowRoom(), horizontalArrangement = Arrangement.spacedBy(CARD_GAP), contentPadding = ROW_END) {
                    items(ahead, key = { it.id }) { ev ->
                        MuiMatchCard(ev, now, use24h, hideScores, channelNameOf(matches, ev), Modifier.width(CARD_W), reminded = ev.id in reminders) { onOpen(ev) }
                    }
                }
            }
        }
    }
    MoreBelow(listState)
    }
}

/**
 * A game as the design's card: both team colours blended across (taken from the crests), the white
 * league mark on top, both crests, a LIVE tag while it is on; the name and the time and channel sit
 * under the card. The card in focus gets an accent outline and a glow.
 */
@Composable
internal fun MuiMatchCard(
    ev: SportsEvent,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    channelName: String?,
    modifier: Modifier = Modifier,
    reminded: Boolean = false,
    dateLabel: String? = null,
    onClick: () -> Unit,
) {
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val two = sides.size == 2
    val official = officialLeagueColor(league)
    // Tennis players have no crests (the feed gives a flag at best): the card is drawn as the tournament's, with both names.
    val crests = two && sport != Sport.TENNIS
    val c1 = if (crests) rememberTeamPaint(sides[0].team) else official
    val c2 = if (crests) rememberTeamPaint(sides[1].team) else companion(official)
    val logo = rememberLeagueLogo(league)
    val caption = if (two) "${sides[0].team.name} ${if (sport.homeFirst) "vs" else "at"} ${sides[1].team.name}" else ev.title
    // Games on another day than today say which day ("Sat 6 Dec · 8:00 PM"), so a card is never just a bare time
    // that could belong to any date. Fight cards at midnight have no real time: they show the date alone.
    val dayFmt = remember { SimpleDateFormat("EEE d MMM", Locale.getDefault()) }
    val sameDay = remember(now / 3_600_000L, ev.startMs) {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = now; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
        ev.startMs >= c.timeInMillis && ev.startMs < c.timeInMillis + 24 * 3_600_000L
    }
    val time = dateLabel ?: when {
        ev.state == GameState.LIVE -> startLabel(ev, use24h)
        ev.hasTime && isMidnight(ev.startMs) && sport == Sport.FIGHTING -> dayFmt.format(Date(ev.startMs))
        !sameDay -> dayFmt.format(Date(ev.startMs)) + (if (ev.hasTime) " · " + startLabel(ev, use24h) else "")
        else -> startLabel(ev, use24h)
    }
    val sub = listOfNotNull(time, channelName).joinToString(" · ")
    // A real poster or fanart from TheSportsDB for events that have no crests to draw; until it is known (or when there is none) the drawn card stays.
    val art = rememberEventArt(ev, league)
    val cardImage = art?.cardImage
    var imageOk by remember(cardImage) { mutableStateOf(true) }
    val showImage = cardImage != null && imageOk
    // The design picked in Sports settings. Gradient (the default) is the original card; the others draw their own
    // background and place the crests by their own values (MuiCardMath.kt). Games without two crests keep the gradient.
    val style = CardStyles.current
    val look = CardLook.cfg(style)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        MuiFocusBox(Modifier.fillMaxWidth().height(CARD_H), shape = RoundedCornerShape(CARD_R), scale = 1f, glow = true, onClick = onClick) { focused ->
            BoxWithConstraints(
                Modifier.fillMaxSize().clip(RoundedCornerShape(CARD_R)).background(Mui.Raised)
                    .let { if (!crests) it.sportsGradient(c1, c2) else it }
            ) {
                if (crests && !showImage) MatchCardArt(style, c1, c2, sides[0].team, sides[1].team, Modifier.fillMaxSize())
                // Every size and position below is a fraction of the card, so it looks the same at any size.
                val cw = maxWidth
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
                    Box(Modifier.fillMaxWidth().height(58.dp).align(Alignment.TopCenter).background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))))
                } else if (focused && ModernPrefs.cardGradient && ModernPrefs.scaleOn) MeshGlow(c1, c2)
                if (ev.state == GameState.LIVE) MuiLiveTag(Modifier.align(Alignment.TopStart).padding(ch * 0.07f), pill = true)
                if (reminded) Icon(Icons.Filled.NotificationsActive, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(ch * 0.07f).size(ch * 0.14f))
                // The league mark: symbol-only match-card PNG, centred 17% down, 19% of the card's height.
                val markSize = ch * 0.19f
                val markMod = Modifier.align(Alignment.TopCenter).offset(y = ch * 0.17f - markSize / 2f)
                if (league != null && SportsMatchMarks.hasSpec(league.id)) {
                    MatchCardLeagueMark(league, logo, markSize, markMod)
                } else if (logo != null) {
                    MuiLeagueMark(logo, markSize, markMod, fallbackText = league?.short)
                } else if (league != null) {
                    MuiText(league.short, size = 13, weight = FontWeight.Black, modifier = Modifier.align(Alignment.TopCenter).offset(y = ch * 0.17f - 9.dp))
                }
                if (showImage) Unit
                else if (crests) {
                    // Both crests: centres at 25% and 75% of the width, 54% down, 52% of the height (over the darker half).
                    // The design's own placement: centres at 50% -/+ (crest spread x 50%) of the width (24% and 76%), 55.5% down.
                    val crest = ch * look.crest.toFloat()
                    val spread = look.cgap.toFloat() * 0.5f
                    val shade = look.halo.toFloat()
                    Box(Modifier.align(Alignment.TopStart).offset(x = cw * (0.5f - spread) - crest / 2f, y = ch * 0.555f - crest / 2f)) { MuiTeamLogo(sides[0].team, crest, halo = true, haloAlpha = shade) }
                    Box(Modifier.align(Alignment.TopStart).offset(x = cw * (0.5f + spread) - crest / 2f, y = ch * 0.555f - crest / 2f)) { MuiTeamLogo(sides[1].team, crest, halo = true, haloAlpha = shade) }
                } else {
                    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).padding(top = 34.dp), verticalArrangement = Arrangement.Center) {
                        if (two) {
                            MuiText(sides[0].team.name, size = 20, weight = FontWeight.Bold, maxLines = 1)
                            MuiText("vs", size = 14, color = Color(0xFFE6E8EC))
                            MuiText(sides[1].team.name, size = 20, weight = FontWeight.Bold, maxLines = 1)
                        } else {
                            MuiText(ev.title, size = 22, weight = FontWeight.Bold, maxLines = 2)
                            if (!ev.subtitle.isNullOrBlank()) MuiText(ev.subtitle, size = 15, color = Color(0xFFE6E8EC))
                        }
                    }
                }
            }
        }
        MuiText(caption, size = 19, strong = true, modifier = Modifier.padding(top = 10.dp), maxLines = 1)
        MuiText(sub, size = 15, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp), maxLines = 1)
    }
}

private fun artRequest(ctx: android.content.Context, url: String, width: Int, height: Int) =
    coil3.request.ImageRequest.Builder(ctx).data(url).size(width = width, height = height).build()

/**
 * The TheSportsDB poster and fanart for an event that gets one (UFC, tennis, golf, racing, shows), or null.
 * Starts from what is already cached, so a card seen before draws its picture at once.
 */
@Composable
internal fun rememberEventArt(ev: SportsEvent, league: League?): EventArt? {
    val ctx = LocalContext.current
    val art by produceState<EventArt?>(
        if (SportsPosters.wants(ev, league)) SportsPosters.peek(ev) else null,
        ev.leagueId, ev.id,
    ) {
        if (SportsPosters.wants(ev, league)) SportsPosters.artFor(ctx, ev, league)?.let { value = it }
    }
    return art
}

/** The drawer's picture for an event with no crests: the fanart across the top, the poster as an inset when both exist. */
@Composable
private fun EventHero(art: EventArt?) {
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

/** The optional animated glow behind the focused card: two soft colour spots drifting. Drawn only for the card in focus. */
@Composable
private fun MeshGlow(c1: Color, c2: Color) {
    val t = rememberInfiniteTransition(label = "mesh")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(5200, easing = LinearEasing), RepeatMode.Reverse), label = "meshP")
    Box(
        Modifier.fillMaxSize().drawBehind {
            val r = size.width * 0.55f
            val a = Offset(size.width * (0.15f + 0.3f * p), size.height * (0.25f + 0.2f * p))
            val b = Offset(size.width * (0.85f - 0.3f * p), size.height * (0.75f - 0.2f * p))
            drawCircle(Brush.radialGradient(listOf(c1.copy(alpha = 0.38f), Color.Transparent), center = a, radius = r), r, a)
            drawCircle(Brush.radialGradient(listOf(c2.copy(alpha = 0.38f), Color.Transparent), center = b, radius = r), r, b)
        }
    )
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
internal fun ChannelPlayRow(m: ChannelMatch, tag: String?, tagColor: Color, requester: FocusRequester?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    MuiFocusBox(Modifier.fillMaxWidth().then(modifier), shape = RoundedCornerShape(20.dp), scale = 1f, ring = false, requester = requester, onClick = onClick, fill = Mui.Raised) { focused ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Mui.Raised.copy(alpha = 0.6f)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MuiLogo(m.channel.logo, 46.dp, name = m.channel.name)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                MuiText(m.channel.name, size = 19, weight = FontWeight.Bold)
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

@Composable
private fun MuiMatchDrawer(
    vm: SportsViewModel,
    ev: SportsEvent,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    onClose: () -> Unit,
    onWatch: (ChannelMatch) -> Unit,
    onWatchHighlight: (ChannelMatch) -> Unit,
) {
    val matches by vm.matches.collectAsStateWithLifecycle()
    val vod by vm.repo.vodMatches.collectAsStateWithLifecycle()
    val vids by vm.repo.videoMatches.collectAsStateWithLifecycle()
    val follows by vm.follows.collectAsStateWithLifecycle()
    val sportsSettings by vm.settings.collectAsStateWithLifecycle()
    DisposableEffect(ev.id) {
        vm.repo.openGame(ev)
        onDispose { vm.repo.closeGame(ev.id) }
    }
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val two = sides.size == 2
    val live = matches[ev.id].orEmpty().sortedByDescending { it.score }
    val replays = (vod[ev.id].orEmpty() + vids[ev.id].orEmpty())
    val best = live.firstOrNull()
    val reminded = follows.reminders.any { it.eventId == ev.id }
    val art = rememberEventArt(ev, league)
    val st by produceState<Standings?>(null, league?.id) { value = league?.let { runCatching { vm.repo.standings(it.id) }.getOrNull() } }
    val tableLine = remember(st, ev.id) {
        val t = st
        if (t == null || !two) null else {
            val rows = t.groups.flatMap { it.rows }
            val key = t.columns.lastOrNull()?.key
            sides.mapNotNull { sd -> rows.firstOrNull { it.name == sd.team.name || it.shortName == sd.team.name }?.let { r -> "${r.pos} ${r.shortName.ifBlank { r.name }}" + (key?.let { k -> r.values[k]?.let { v -> " $v" } } ?: "") } }
                .takeIf { it.size == 2 }?.joinToString(" · ")
        }
    }

    BackHandler(onBack = onClose)
    // Focus always lands inside the drawer: on its first button (Remind me for an upcoming game, even when none of
    // your channels carry it), else on the first channel row, else on a Follow button. Tried again for a moment because
    // the list items are composed a frame or two after the drawer opens, and again when the channel rows arrive.
    val first = remember { FocusRequester() }
    val followReq = remember { FocusRequester() }
    val panelReq = remember { FocusRequester() }
    var panelFocused by remember { mutableStateOf(false) }
    val upcomingFirst = ev.state == GameState.PRE
    val hasRows = if (ev.state == GameState.POST) replays.isNotEmpty() else live.isNotEmpty()
    // Until focus really is inside the panel (watched through onFocusChanged, never guessed from a return value, because
    // requestFocus on a button that is not composed yet fails quietly), keep asking the first button that can take it:
    // Remind me (upcoming), the first channel row, then the first Follow button (a live game nobody broadcasts for you).
    // After a short while the panel itself takes focus, so the Sports menu behind can never be driven.
    // The watch never stops while the drawer is open: focus is lost again whenever the button that had it leaves the screen
    // (the channel list loads or re-sorts under the cursor, a row is replaced, a reminder toggles), and Compose then hands it
    // to the first thing on the page behind, the Sports menu. Each time that happens the loop below runs again.
    LaunchedEffect(ev.id, upcomingFirst, hasRows, two) {
        androidx.compose.runtime.snapshotFlow { panelFocused }.collectLatest { inside ->
            if (inside) return@collectLatest
            var tries = 0
            while (tries < 80) {
                delay(if (tries == 0) 40L else 50L)
                val target = if (upcomingFirst || hasRows) first else if (two) followReq else panelReq
                runCatching { target.requestFocus() }
                if (tries >= 6) runCatching { panelReq.requestFocus() }
                tries++
            }
        }
    }
    // The drawer simply appears: no slide to wait for.
    val slide = remember { Animatable(0f) }

    // "Follow <team>" buttons at the bottom: Left from the last channel row goes to them (followReq, above).
    var recordOpen by remember { mutableStateOf(false) }
    MuiScale {
    Box(Modifier.fillMaxSize().background(Mui.Veil).muiSideKeysInside()) {
        LazyColumn(
            Modifier.align(Alignment.CenterEnd).graphicsLayer { translationX = slide.value * size.width }
                .fillMaxHeight().width(610.dp)
                .clip(RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp)).background(Mui.Card)
                .onFocusChanged { panelFocused = it.hasFocus }
                .focusRequester(panelReq)
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup(),
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                if (two) {
                    val c1 = rememberTeamPaint(sides[0].team)
                    val c2 = rememberTeamPaint(sides[1].team)
                    val logo = rememberLeagueLogo(league)
                    Box(Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(22.dp)).sportsGradient(c1, c2)) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 30.dp), verticalAlignment = Alignment.CenterVertically) {
                            MuiTeamLogo(sides[0].team, 84.dp)
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                if (ev.state == GameState.LIVE) MuiLiveTag(text = listOf("LIVE", ev.status).filter { !it.isNullOrBlank() }.joinToString(" · "))
                                else if (ev.state == GameState.PRE) MuiText(startLabel(ev, use24h), size = 17, weight = FontWeight.SemiBold, color = Color(0xFFE6E8EC))
                                if (ev.hasScore && !hideScores) MuiText("${sides[0].score} – ${sides[1].score}", size = 46, weight = FontWeight.Black)
                                else MuiText("vs", size = 30, weight = FontWeight.Black)
                                Row(
                                    Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC000000)).padding(horizontal = 14.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (league != null && SportsMatchMarks.hasSpec(league.id)) {
                                        MatchCardLeagueMark(league, logo, 22.dp)
                                        Spacer(Modifier.width(8.dp))
                                    } else if (logo != null) {
                                        MuiLeagueMark(logo, 20.dp)
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    MuiText(league?.name ?: "", size = 17, weight = FontWeight.SemiBold)
                                }
                            }
                            MuiTeamLogo(sides[1].team, 84.dp)
                        }
                    }
                } else EventHero(art)
            }
            item {
                Column(Modifier.padding(top = 6.dp)) {
                    MuiText(if (two) "${sides[0].team.name} ${if (sport.homeFirst) "vs" else "at"} ${sides[1].team.name}" else ev.title, size = 26, strong = true, maxLines = 2)
                    // The league is already on the picture for a two-sided game; one line of detail, no repeats.
                    val detail = listOfNotNull(league?.name.takeIf { !two }, ev.subtitle, cornerStatus(ev, use24h, hideScores).takeIf { !two }).joinToString(" · ")
                    if (detail.isNotEmpty()) MuiText(detail, size = 17, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
                    if (!two) {
                        if (!ev.about.isNullOrBlank()) MuiText(ev.about, size = 16, color = Mui.Dim, maxLines = 4, modifier = Modifier.padding(top = 6.dp))
                        ev.sessions.take(6).forEach { se ->
                            MuiText("${se.label} · ${formatClock(se.startMs, use24h)}", size = 16, color = if (se.race) Mui.Live else Mui.Dim, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
            item {
              Column {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (ev.state == GameState.PRE) {
                        MuiPill(
                            if (reminded) stringResource(R.string.mui7_reminder_on) else stringResource(R.string.mui7_reminder_set), reminded, off = Mui.Raised, height = 46.dp,
                            vector = if (reminded) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
                            requester = first,
                            onClick = { vm.repo.toggleReminder(ev) },
                        )
                    }
                    if (best != null && ev.state != GameState.POST) {
                        MuiPill(stringResource(R.string.mui_record), false, off = Mui.Raised, height = 46.dp, vector = Icons.Filled.FiberManualRecord, onClick = { recordOpen = true })
                    }
                    if (best != null && best.catchup && ev.state == GameState.LIVE) {
                        MuiPill(stringResource(R.string.mui_from_the_start), false, off = Mui.Raised, height = 46.dp, onClick = {
                            if (vm.watchFromStart(ev, best)) { SportsLaunch.openedFromSports(ev.id); onWatch(best) }
                        })
                    }
                }
                // What "Reminder on" means, in one quiet line: exactly when it will remind you.
                if (reminded && ev.state == GameState.PRE) {
                    val lead = sportsSettings.remindMinutes.coerceAtLeast(0)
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
              }
            }
            if (ev.state != GameState.POST) {
                item { MuiText(stringResource(R.string.mui_watch_on_your_channels), size = 20, strong = true, modifier = Modifier.padding(top = 8.dp)) }
                if (live.isEmpty()) item { MuiText(stringResource(R.string.mui_none_of_your_channels_show_this_yet), size = 17, color = Mui.Dim) }
                itemsIndexed(live.take(12)) { i, m ->
                    val sure = ev.state == GameState.LIVE && (m.sure || m.score >= (best?.score ?: 0) - 10)
                    ChannelPlayRow(
                        m, if (ev.state == GameState.LIVE) (if (sure) "BROADCASTING" else "MAYBE") else null,
                        if (sure) Color(0xFF3DDC84) else Color(0xFFF5B041),
                        if (i == 0 && !upcomingFirst) first else null,
                        modifier = if (two && i == live.take(12).lastIndex) Modifier.jumpLeftTo(followReq) else Modifier,
                    ) { onWatch(m) }
                }
            } else {
                item { MuiText(stringResource(R.string.mui_replays_and_highlights), size = 22, strong = true, modifier = Modifier.padding(top = 8.dp)) }
                if (replays.isEmpty()) item { MuiText(stringResource(R.string.mui_looking_for_videos), size = 17, color = Mui.Dim) }
                itemsIndexed(replays.take(14)) { i, m ->
                    ChannelPlayRow(m, null, Mui.Dim, if (i == 0) first else null,
                        modifier = if (two && i == replays.take(14).lastIndex) Modifier.jumpLeftTo(followReq) else Modifier) { onWatchHighlight(m) }
                }
            }
            if (tableLine != null) item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                    MuiText(stringResource(R.string.mui_table), size = 16, color = Mui.Dim, modifier = Modifier.weight(1f))
                    MuiText(tableLine, size = 16, weight = FontWeight.Bold)
                }
            }
            if (two) item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                    sides.forEachIndexed { k, sd ->
                        val on = follows.followedTeam(sd.team) != null
                        MuiPill(if (on) "Following ${sd.team.name}" else "Follow ${sd.team.name}", on, requester = if (k == 0) followReq else null,
                            off = Mui.Raised, height = 42.dp, onClick = { vm.repo.toggleTeam(sd.team) })
                    }
                }
            }
        }
        if (recordOpen && live.isNotEmpty()) {
            MuiRecordGameDialog(vm, ev, live, league?.minutes ?: 180, onClose = { recordOpen = false }, onRecorded = onClose)
        }
    }
    }
}

// ------------------------------------------------------------------ tables

@Composable
private fun MuiTables(
    vm: SportsViewModel,
    selected: String?,
    follows: com.nuvio.tv.livetv.sports.SportsFollows,
    onMenu: (League) -> Unit,
    onSelect: (String) -> Unit,
) {
    val leagues = remember(follows) {
        vm.repo.tableLeagues(follows).ifEmpty { vm.repo.activeLeagues().filter { vm.repo.mayHaveTable(it) }.take(30) }
    }
    val current = selected?.takeIf { id -> leagues.any { it.id == id } } ?: leagues.firstOrNull()?.id
    if (leagues.isEmpty()) { Note("No tables for your leagues yet. Follow a league or team first."); return }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = 4.dp, end = 48.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        items(leagues, key = { it.id }) { l -> LeagueCircle(l.short, l, current == l.id, onLong = { onMenu(l) }, onClick = { onSelect(l.id) }) }
    }
    if (current == null) return
    val league = SportsCatalog.league(current)
    // Done (true) once the answer is in: a league with no table then says so, instead of "Loading" for ever.
    val st by produceState<Pair<Boolean, Standings?>>(false to null, current) {
        value = false to null
        value = true to runCatching { vm.repo.standings(current) }.getOrNull()
    }
    MuiText(league?.name ?: "", size = 20, weight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
    val table = st.second
    if (table == null) { Note(if (st.first) "No table for ${league?.name ?: "this league"}." else "Loading the table…"); return }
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
                MuiFocusBox(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), scale = 1f) { focused ->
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
    val grouped = remember(settings, follows) {
        val order = SportsCatalog.sportsOrder(settings)
        // Every league that has data, the ones your region shows first (so AFCON, the Algerian league and the rest of
        // the world's competitions are all reachable here, not only the ones switched on for your region).
        val onNow = vm.repo.activeLeagues(settings, follows).mapTo(HashSet()) { it.id }
        SportsCatalog.ordered(settings).filter { it.espnPath != null && !it.guideOnly }
            .sortedBy { if (it.id in onNow) 0 else 1 }
            .groupBy { it.sport }.toList()
            .sortedBy { order.indexOf(it.first).let { i -> if (i < 0) 99 else i } }
    }
    val shown = remember(grouped, sportName) { grouped.filter { sportName == null || it.first.name == sportName } }
    // The restructured list (top leagues, men's and women's apart, by country, a flag on every name): MuiLeagueList.kt.
    MuiLeagueList(shown, single = sportName != null, onMenu = onMenu, onOpen = onOpen)
}

// ------------------------------------------------------------------ follow

@Composable
private fun MuiFollow(vm: SportsViewModel, onClose: () -> Unit) {
    val follows by vm.follows.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var league by remember { mutableStateOf<League?>(null) }
    // One country or continent open at a time in the follow list, so the list stays short. It stays open when you
    // go into a league's teams and come back.
    var openCountry by remember { mutableStateOf<String?>(null) }
    val l = league
    if (l == null) {
        val order = remember(settings) { SportsCatalog.sportsOrder(settings) }
        val groups = remember(settings, follows) {
            // Every league that has data, not only the ones shown for your region (AFCON, the Algerian league...):
            // following a team of one, or pinning it, switches it on.
            vm.repo.allEspnLeagues().groupBy { it.sport }.toList()
                .sortedBy { order.indexOf(it.first).let { i -> if (i < 0) 99 else i } }
        }
        fun leagueItem(lg: League) = run {
            val on = lg.id in follows.pins || follows.teams.any { it.leagueId == lg.id }
            MuiItem(lg.name, hint = if (lg.id in follows.pins) "Pinned" else null, selected = on, flag = leagueOrigin(lg).flag ?: "") { league = lg }
        }
        MuiMenu(
            title = stringResource(R.string.mui_follow), subtitle = stringResource(R.string.mui_pick_a_league_then_its_teams), onClose = onClose, wide = true,
            items = buildList {
                groups.forEach { (sport, leagues) ->
                    add(MuiItem(sport.label, header = true, icon = sportVector(sport)))
                    // Top leagues first (priority order), men's and women's apart, the rest one row per country.
                    val men = leagues.filter { !it.women }
                    val top = if (sport == Sport.FOOTBALL) MuiTopFootball.mapNotNull { id -> men.firstOrNull { it.id == id } } else emptyList()
                    top.forEach { add(leagueItem(it)) }
                    // Football: one row per country or continent, tap it to see its competitions. The top leagues above stay put.
                    fun byCountry(list: List<League>, prefix: String) {
                        list.groupBy { leagueOrigin(it).key }
                            .toList().sortedWith(compareBy({ MuiCountryRank(it.first) }, { leagueOrigin(it.second.first()).label }))
                            .forEach { (key, ls) ->
                                val o = leagueOrigin(ls.first())
                                if (sport == Sport.FOOTBALL && o.label.isNotEmpty()) {
                                    val rowKey = "$prefix:$key"
                                    val open = openCountry == rowKey
                                    add(MuiItem(o.label, hint = if (ls.size == 1) "1 competition" else "${ls.size} competitions", flag = o.flag ?: "") { openCountry = if (open) null else rowKey })
                                    if (open) ls.forEach { add(leagueItem(it)) }
                                } else {
                                    ls.forEach { add(leagueItem(it)) }
                                }
                            }
                    }
                    byCountry(men.filter { it !in top }, "m")
                    val women = leagues.filter { it.women }
                    if (women.isNotEmpty()) {
                        add(MuiItem("Women's competitions", header = true, icon = sportVector(sport)))
                        byCountry(women, "w")
                    }
                }
            },
        )
        return
    }
    val teams by produceState<List<TeamInfo>?>(null, l.id) { value = runCatching { vm.teams(l) }.getOrDefault(emptyList()) }
    MuiMenu(
        title = l.name, subtitle = stringResource(R.string.mui_tap_a_team_to_follow_it), onClose = { league = null }, wide = true,
        items = buildList {
            val pinned = l.id in follows.pins
            add(MuiItem(if (pinned) "Unpin ${l.short}" else "Pin ${l.short} (follow every game)", selected = pinned) { vm.repo.togglePin(l.id) })
            val list = teams
            if (list == null) add(MuiItem(stringResource(R.string.mui_loading_teams), header = true))
            list?.forEach { t ->
                val on = follows.followedTeam(t) != null
                add(MuiItem(t.name, logo = t.logo, selected = on) { vm.repo.toggleTeam(t) })
            }
        },
    )
}

/** A drop shadow in a logo's own shape, directly behind it (zero degrees, no offset), tinted black. */
@Composable
private fun MatchCardLeagueMark(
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

private const val LEAGUE_WAIT_MS = 20_000L

/** The page's picked league (or, with only a sport picked, all of that sport's leagues) has no games read yet. */
private fun leaguePending(vm: SportsViewModel, d: com.nuvio.tv.livetv.sports.SportsPageData, ready: Set<String>): Boolean {
    d.league?.let { return !vm.repo.leagueSettled(it, ready) }
    if (d.allSport == null || d.sportLeagues.isEmpty()) return false
    return d.sportLeagues.none { vm.repo.leagueSettled(it.id, ready) }
}

private const val READ_AHEAD_PER_ROW = 10
private const val READ_AHEAD_CARDS = 24

/**
 * Brings the given cards' crests (into the image memory cache), shadows and ghosts (into the mask caches) from the device's
 * own files, one at a time, after the cards on screen had their turn. Never the network: a crest or mask not on the device
 * yet is still fetched by its card when it is drawn, as before. Stops while a video plays. Cancelled when the list changes.
 */
private suspend fun readAheadCards(ctx: android.content.Context, events: List<SportsEvent>, crestPx: Int, ghosts: Boolean) {
    if (events.isEmpty() || crestPx <= 0) return
    delay(400)
    runCatching { SportsLogoResolver.warm(ctx) }
    val teams = events.flatMap { ev ->
        val sport = SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER
        val sides = ev.ordered(sport)
        if (sides.size == 2 && sport != Sport.TENNIS) sides.map { it.team } else emptyList()
    }.distinctBy { it.key }
    // The same address the card will use (see rememberTeamLogoUrl).
    val crests = teams.mapNotNull { t -> (SportsLogoResolver.peek(t) ?: SportsLogoResolver.instant(ctx, t) ?: t.logo)?.takeIf { it.isNotBlank() } }.distinct()
    CrestMasks.prewarm(ctx, if (ghosts) teams.mapNotNull { t -> t.logo?.takeIf { it.isNotBlank() }?.let { t to it } } else emptyList(), crests, limit = READ_AHEAD_CARDS * 2)
    val loader = coil3.SingletonImageLoader.get(ctx)
    for (u in crests) {
        if (com.nuvio.tv.core.image.PlaybackDecodeGate.playing) return
        val data = com.nuvio.tv.livetv.sports.SportsImages.sized(u, crestPx) ?: com.nuvio.tv.livetv.sports.SportsImages.secure(u)
        val req = com.nuvio.tv.livetv.sports.SportsImages.request(ctx, data, crestPx).newBuilder()
            .networkCachePolicy(coil3.request.CachePolicy.DISABLED)
            .build()
        runCatching { loader.execute(req) }
    }
}
