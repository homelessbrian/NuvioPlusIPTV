package com.nuvio.tv.livetv.calendar

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Sports
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.sports.SportsLook
import com.nuvio.tv.livetv.sports.bandColor
import com.nuvio.tv.livetv.ui.LIVE_RED
import com.nuvio.tv.livetv.ui.LiveFocusRow
import com.nuvio.tv.livetv.ui.LiveTag
import com.nuvio.tv.livetv.ui.ModernLook
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.focusedTextColor
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.livetv.ui.guideBackdrop
import com.nuvio.tv.livetv.ui.liveCellColors
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import com.nuvio.tv.ui.util.tryRequestFocus

private enum class CalTab { UPCOMING, RECENT, AIRING, FOLLOWING, HIDDEN }
private enum class CalKind { ALL, SHOWS, MOVIES, SPORTS, ON_TV }

private val CARD_W = 208.dp
/** Holding Up/Down in the List view moves one row this often (ms). */
private const val HELD_ROW_MS = 180L
private const val HERO_H = 212

/** Nuvio's card focus: the theme's focus ring, 2 dp, and a 1.02 scale (same as ContentCard). */
private const val FOCUS_SCALE = 1.02f
private val RING_W = 2.dp

/** The theme's focus ring around [shape], only while [focused]. */
@Composable
private fun Modifier.focusRing(focused: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier {
    val ring = NuvioTheme.focusRing.border(RING_W)
    return if (focused) this.border(ring, shape) else this
}

/** Called when the card Back returns to (the first one, or today) gets the focus. */
private val LocalAtHome = staticCompositionLocalOf<() -> Unit> { {} }

/** Marks the card Back returns to. */
@Composable
internal fun Modifier.homeMark(): Modifier {
    val mark = LocalAtHome.current
    return this.onFocusChanged { if (it.isFocused) mark() }
}

/**
 * The card the highlight is on, so coming back to the Calendar (from a game, a show page, the
 * player) puts it back on that card instead of the first one.
 */
private class CardFocus(val requester: (String) -> FocusRequester, val onFocused: (String) -> Unit)
private val LocalCardFocus = staticCompositionLocalOf<CardFocus?> { null }

/** Marks a card (or a day in the month) by [key], so the highlight can come back to it. */
@Composable
internal fun Modifier.cardFocus(key: String): Modifier {
    val cf = LocalCardFocus.current ?: return this
    return this.focusRequester(cf.requester(key)).onFocusChanged { if (it.isFocused) cf.onFocused(key) }
}

/**
 * Focus can't leave this row ([right]) or column ([down]) that way: at the end of a row, Right
 * (Left in a right-to-left language) stays put instead of jumping to a card in another row (or up to the buttons).
 */
@Composable
internal fun Modifier.keepFocusIn(right: Boolean = false, down: Boolean = false): Modifier {
    val towardEnd = if (LocalLayoutDirection.current == LayoutDirection.Rtl) FocusDirection.Left else FocusDirection.Right
    return this.focusProperties {
        onExit = {
            val d = requestedFocusDirection
            if ((right && d == towardEnd) || (down && d == FocusDirection.Down)) cancelFocusChange()
        }
    }.focusGroup()
}

/** A gradient from the start edge to the end edge: right to left in a right-to-left language. */
@Composable
internal fun startToEndGradient(vararg stops: Pair<Float, Color>): Brush =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) Brush.horizontalGradient(*stops, startX = Float.POSITIVE_INFINITY, endX = 0f)
    else Brush.horizontalGradient(*stops)

/** Calendar card keys for a day in the month view. */
private fun dayKey(day: LocalDate) = "day|$day"

/**
 * The Calendar: your shows' and movies' release dates as rows of big cards by day (or a week,
 * or a month), what's airing today, and the shows you follow. The highlighted entry fills the
 * top, like Nuvio's Home. Live TV comes first: OK on an episode in your guide opens its Live TV
 * options (watch, from the start, record it or every new episode, remind, channel).
 */
@Composable
fun CalendarScreen(
    /** Opens a show's or movie's page (at the episode, when there is one). */
    onOpenDetail: (id: String, type: String, addonBaseUrl: String?, season: Int?, episode: Int?) -> Unit,
    /** Finds sources for an episode that's out. */
    onFindSources: (CalendarEntry) -> Unit,
    /** Live TV is tuned: open it full screen. */
    onOpenLive: () -> Unit,
    /** Opens a game on the Sports page. */
    onOpenGame: (eventId: String) -> Unit = {},
    /** Plays a finished recording (address, title, poster, recording id). */
    onPlayRecording: (url: String, title: String, poster: String?, recordingId: String) -> Unit = { _, _, _, _ -> },
    viewModel: CalendarViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val airing by viewModel.airing.collectAsStateWithLifecycle()
    val follows by viewModel.follows.collectAsStateWithLifecycle()
    val following by viewModel.following.collectAsStateWithLifecycle()
    val hidden by viewModel.hidden.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val use24h by viewModel.use24h.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Anything Live TV changes (recordings, plans, reminders, picks) redraws the badges and menus.
    viewModel.schedules.collectAsStateWithLifecycle().value
    viewModel.channelPicks.collectAsStateWithLifecycle().value
    viewModel.plans.collectAsStateWithLifecycle().value
    viewModel.reminders.collectAsStateWithLifecycle().value
    viewModel.recordings.collectAsStateWithLifecycle().value

    var tab by rememberSaveable { mutableStateOf(CalTab.UPCOMING) }
    var kind by rememberSaveable { mutableStateOf(CalKind.ALL) }
    var airFilter by rememberSaveable { mutableStateOf(AirFilter.ALL) }
    val view = settings.calendarView.takeIf { it == "WEEK" || it == "MONTH" } ?: "LIST"
    val grid = view != "LIST"
    // Kept when you leave (a game, a show page) so the same entry is up top when you come back.
    var heroKey by rememberSaveable { mutableStateOf<String?>(null) }
    // The card (or month day) the highlight was last on: coming back puts it there again.
    var lastCard by rememberSaveable { mutableStateOf<String?>(null) }
    val cardRequesters = remember { HashMap<String, FocusRequester>() }
    val focusedCard = remember { arrayOfNulls<String>(1) }
    val cardFocuses = remember {
        CardFocus(
            requester = { k -> cardRequesters.getOrPut(k) { FocusRequester() } },
            onFocused = { k -> lastCard = k; focusedCard[0] = k }
        )
    }
    // The header's buttons: Right at the end of the filters goes to List / Week / Month (or
    // Refresh), and Down from those comes back to the end of the filters.
    val viewFocus = remember { FocusRequester() }
    val refreshFocus = remember { FocusRequester() }
    val filterEnd = remember { FocusRequester() }
    // What the highlight was on when this screen opened (null: a fresh start).
    val restoreKey = remember { lastCard }
    var options by remember { mutableStateOf<CalendarEntry?>(null) }
    var liveCard by remember { mutableStateOf<CalendarEntry?>(null) }
    var followOptions by remember { mutableStateOf<CalendarFollowing?>(null) }
    var picker by remember { mutableStateOf<Pair<CalendarEntry, Boolean>?>(null) }
    var channelFor by remember { mutableStateOf<CalendarEntry?>(null) }
    val firstItem = remember { FocusRequester() }
    val tabFocus = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Back: deep in the cards, back to the first one (or today); from there, the side menu.
    var resetKey by remember { mutableStateOf(0) }
    var atHome by remember { mutableStateOf(true) }
    var inContent by remember { mutableStateOf(false) }
    // Anything on this page has the highlight (false: it was lost, e.g. its card went away).
    var screenFocused by remember { mutableStateOf(false) }
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current
    val sidebarOpen = com.nuvio.tv.LocalSidebarExpanded.current
    val sidebarOpenNow by androidx.compose.runtime.rememberUpdatedState(sidebarOpen)
    BackHandler(enabled = !sidebarOpen) {
        if (inContent && !atHome) { resetKey++; atHome = true } else openSidebar()
    }

    LaunchedEffect(tab) { if (tab == CalTab.AIRING) viewModel.loadAiring() }

    val today = LocalDate.now()
    val all = state.entries
    val zone = ZoneId.systemDefault()
    val filtered = if (kind == CalKind.ON_TV) {
        // Live status also reads scheduler and recorder state; keep it fresh on every redraw.
        all.filter { it.guide != null || viewModel.status(it).let { st -> st.waitRecord || st.waitRemind || st.series || st.recordedId != null } }
    } else {
        rememberCalendarKindEntries(all, when (kind) {
            CalKind.SHOWS -> CalendarKind.EPISODE
            CalKind.MOVIES -> CalendarKind.MOVIE
            CalKind.SPORTS -> CalendarKind.GAME
            else -> null
        })
    }
    val (upcoming, recent) = rememberCalendarPeriods(filtered, today, now, settings.calendarHideWatched, zone)
    val airingShown = rememberCalendarAiring(airing.entries, airFilter, follows, zone)
    val pool = when (tab) {
        CalTab.UPCOMING -> upcoming
        CalTab.RECENT -> recent
        CalTab.AIRING -> airingShown
        else -> emptyList()
    }
    // Following: each followed show up top as its episode on now, else its next one, else the
    // last one aired. With nothing at all, a plain card ("follow|…" key) with a line about it.
    fun followEntry(f: CalendarFollow): CalendarEntry {
        val ids = setOf(f.id, f.imdbId ?: f.id)
        val mine = all.filter { it.contentId in ids || it.key == f.id }
        mine.firstOrNull { whenOf(it) <= now && whenOf(it) + (it.runtimeMin ?: 30) * 60_000L > now }?.let { return it }
        mine.firstOrNull { whenOf(it) > now }?.let { return it }
        if (!f.isAiring) mine.lastOrNull { whenOf(it) <= now }?.let { return it }
        val note = when {
            f.isAiring -> context.getString(R.string.iptv_calendar_on_channel, f.channelName ?: "TV", dayWord(context, java.time.Instant.ofEpochMilli(f.startMs).atZone(ZoneId.systemDefault()).toLocalDate(), today), formatClock(f.startMs, use24h))
            f.type == "movie" -> context.getString(R.string.iptv_calendar_waiting_to_come_out)
            else -> context.getString(R.string.iptv_calendar_nothing_announced_yet)
        }
        return CalendarEntry(
            key = "follow|" + f.id, kind = if (f.type == "movie") CalendarKind.MOVIE else CalendarKind.EPISODE,
            contentId = f.imdbId ?: f.id, type = if (f.type == "movie") "movie" else "series", title = f.name,
            poster = f.poster, background = f.background, day = today, note = note
        )
    }
    fun isPlainFollow(e: CalendarEntry) = e.key.startsWith("follow|")
    val followRows = if (tab == CalTab.FOLLOWING) following.map { it.follow to followEntry(it.follow) } else emptyList()
    // The entry shown big at the top: the one highlighted, else the next thing coming.
    val hero = if (tab == CalTab.FOLLOWING) (followRows.firstOrNull { "follow|" + it.first.id == heroKey } ?: followRows.firstOrNull())?.second
        else pool.firstOrNull { it.key == heroKey } ?: pool.firstOrNull()

    fun channels(e: CalendarEntry) = viewModel.repo.channelsOf(e)
    fun isFollowed(e: CalendarEntry) = follows.any { it.id == e.contentId || it.imdbId == e.contentId || it.id == e.key }
    fun page(e: CalendarEntry) {
        if (e.kind == CalendarKind.GAME) { e.eventId?.let(onOpenGame); return }
        if (e.kind == CalendarKind.MOVIE && !e.contentId.startsWith("tt")) return
        if (!hasPage(e)) return
        val today2 = e.key.startsWith("today|")
        onOpenDetail(e.contentId, e.type, e.addonBaseUrl, if (today2) null else e.season, if (today2) null else e.episode)
    }
    /** OK: an episode or movie airing in your guide opens its Live TV options (unless set to open the page). */
    fun open(e: CalendarEntry) {
        if (e.kind == CalendarKind.GAME) { page(e); return }
        val inGuide = channels(e).any { it.stopMs > now || it.catchup }
        val tvFirst = settings.calendarOkAction != "PAGE"
        // A show with no page (TVmaze only knows it, like many news shows): its Live TV options either way.
        if (!hasPage(e) || (inGuide && (tvFirst || (e.kind == CalendarKind.MOVIE && !e.contentId.startsWith("tt"))))) liveCard = e else page(e)
    }
    /**
     * Watch live / record. Looks in the guide again first (a guide that finished loading since
     * counts). Then the channel saved for the show or its network; watching with only one
     * channel showing it goes straight there. Recording with nothing saved (or [forceList], hold
     * OK) opens the channel list, so you always see which channel it is.
     */
    fun act(e0: CalendarEntry, record: Boolean, forceList: Boolean = false) {
        scope.launch {
            val e = viewModel.fresh(e0)
            if (forceList) { picker = e to record; return@launch }
            val opts = channels(e)
            val t = System.currentTimeMillis()
            if (record) opts.firstOrNull { viewModel.repo.isRecording(it) }?.let { viewModel.record(e, it); return@launch }
            val usable = if (!record) opts.filter { t in it.startMs until it.stopMs } else opts.filter { it.stopMs > t }
            val saved = opts.firstOrNull { it.mine }?.channelKey ?: viewModel.repo.savedKey(e)
            val direct = usable.firstOrNull { it.channelKey == saved } ?: if (!record) usable.singleOrNull() else null
            if (direct == null) { picker = e to record; return@launch }
            if (record) viewModel.record(e, direct)
            else if (viewModel.watchLive(direct)) onOpenLive()
        }
    }
    /**
     * The highlighted card is about to go away (hidden, taken off, bell off): once it's gone, the
     * highlight goes to the card next to it (else the first card, else the tabs) instead of being
     * lost, which left the remote doing nothing until a press picked something at random.
     */
    fun focusAfterRemoving(neighbour: String?) {
        scope.launch {
            // Saving the change can take a moment: wait (up to a couple of seconds) for the card to
            // go. Only when nothing on the page has the highlight any more.
            repeat(12) {
                delay(150)
                if (sidebarOpenNow) return@launch
                if (screenFocused) return@repeat
                if (neighbour != null && cardFocuses.requester(neighbour).tryRequestFocus()) return@launch
                if (!firstItem.tryRequestFocus()) runCatching { tabFocus.requestFocus() }
                return@launch
            }
        }
    }
    /** The card next to [e] that stays when its whole show goes (the next one, else the one before). */
    fun neighbourOf(e: CalendarEntry): String? {
        val list = (if (grid || tab == CalTab.AIRING) (if (tab == CalTab.AIRING) airingShown else filtered) else pool).distinctBy { it.key }
        val i = list.indexOfFirst { it.key == e.key }
        if (i < 0) return null
        return (list.drop(i + 1) + list.take(i).reversed()).firstOrNull { it.contentId != e.contentId }?.key
    }
    fun playRecording(e: CalendarEntry, id: String) {
        val (url, title) = viewModel.recordingToPlay(id) ?: run { LiveTvNotice.show(context.getString(R.string.iptv_calendar_recording_gone)); return }
        onPlayRecording(url, title, e.poster, id)
    }
    fun handlers(e: CalendarEntry, close: () -> Unit): LiveMenuHandlers {
        val st = viewModel.status(e)
        val mine = viewModel.repo.showChannel(e.contentId)?.let { k -> viewModel.repo.channelsForPicker().firstOrNull { it.key == k }?.name }
        return LiveMenuHandlers(
            watch = { close(); act(e, record = false) },
            fromStart = {
                close()
                val replay = channels(e).firstOrNull { it.catchup && it.startMs <= now }
                if (replay != null && viewModel.watchFromStart(e, replay)) onOpenLive()
                else LiveTvNotice.show(context.getString(R.string.iptv_calendar_no_replay_from_start))
            },
            record = { close(); act(e, record = true) },
            series = { close(); viewModel.toggleSeries(e) },
            remind = { close(); viewModel.repo.bestHit(e)?.let { viewModel.toggleReminder(e, it) } },
            choose = { close(); act(e, record = channels(e).none { now in it.startMs until it.stopMs }, forceList = true) },
            waitRecord = { close(); viewModel.toggleWait(e, CalendarPlan.RECORD) },
            waitRemind = { close(); viewModel.toggleWait(e, CalendarPlan.REMIND) },
            playRecording = st.recordedId?.let { id -> { close(); playRecording(e, id) } },
            setChannel = { close(); channelFor = e },
            myChannel = mine
        )
    }
    fun liveList(e: CalendarEntry, close: () -> Unit): List<MenuAction> = liveActions(
        context, e, viewModel.status(e), channels(e), viewModel.repo.bestHit(e), now, use24h,
        viewModel.repo.canWaitForGuide(e), handlers(e, close)
    )

    // The Modern page paints its own background.
    Box(Modifier.fillMaxSize().then(if (ModernLook.on) Modifier else Modifier.guideBackdrop(settings.guideBackdrop)).onFocusChanged { screenFocused = it.hasFocus }) {
        if (ModernLook.on) {
            var gear by remember { mutableStateOf(false) }
            var dayDrawer by remember { mutableStateOf<Pair<LocalDate, List<CalendarEntry>>?>(null) }
            val statusOf: (CalendarEntry) -> CalendarLiveStatus = { viewModel.status(it) }
            val openIt: (CalendarEntry) -> Unit = ::open
            @Composable fun rowFor(e: CalendarEntry): MuiCalRow = muiRow(e, statusOf(e), use24h, onOpen = { openIt(e) }, onLong = { options = e })
            val mine = tab == CalTab.UPCOMING || tab == CalTab.RECENT
            // Same as Live TV's top-bar clock: the day and date, then the time.
            val clock = remember(now / 60_000L, use24h) {
                java.text.SimpleDateFormat(if (use24h) "EEE d MMM · HH:mm" else "EEE d MMM · h:mm a", java.util.Locale.getDefault()).format(java.util.Date(now))
            }
            val note = when {
                state.loading -> state.progress?.let { (a, b) -> stringResource(R.string.iptv_calendar_looking_up_progress, a, b) } ?: stringResource(R.string.iptv_calendar_looking_up)
                tab == CalTab.FOLLOWING -> stringResource(R.string.iptv_calendar_followed_count, following.size, following.count { it.bell })
                else -> null
            }
            fun toggleKind(k: CalKind) { kind = if (kind == k) CalKind.ALL else k }
            val filters = when (tab) {
                CalTab.UPCOMING, CalTab.RECENT -> buildList {
                    add(MuiCalFilter(stringResource(R.string.trakt_stat_shows), kind == CalKind.SHOWS, Icons.Filled.VideoLibrary) { toggleKind(CalKind.SHOWS) })
                    add(MuiCalFilter(stringResource(R.string.type_movies), kind == CalKind.MOVIES, Icons.Filled.Movie) { toggleKind(CalKind.MOVIES) })
                    add(MuiCalFilter(stringResource(R.string.mui_live_tv), kind == CalKind.ON_TV, Icons.Filled.LiveTv) { toggleKind(CalKind.ON_TV) })
                    if (kind == CalKind.SPORTS || all.any { it.kind == CalendarKind.GAME }) add(MuiCalFilter(stringResource(R.string.iptv_player_games), kind == CalKind.SPORTS, Icons.Filled.Sports) { toggleKind(CalKind.SPORTS) })
                }
                CalTab.AIRING -> listOf(
                    MuiCalFilter(stringResource(R.string.iptv_calendar_prime_time), airFilter == AirFilter.PRIME, Icons.Filled.NightsStay) { airFilter = if (airFilter == AirFilter.PRIME) AirFilter.ALL else AirFilter.PRIME },
                    MuiCalFilter(stringResource(R.string.collections_editor_emoji_category_streaming), airFilter == AirFilter.STREAMING, Icons.Filled.PlayCircle) { airFilter = if (airFilter == AirFilter.STREAMING) AirFilter.ALL else AirFilter.STREAMING },
                    MuiCalFilter(stringResource(R.string.iptv_calendar_following), airFilter == AirFilter.FOLLOWING, Icons.Filled.Star) { airFilter = if (airFilter == AirFilter.FOLLOWING) AirFilter.ALL else AirFilter.FOLLOWING },
                )
                else -> emptyList()
            }
            val tabItems = listOfNotNull(
                MuiCalTabItem(stringResource(R.string.calendar_upcoming), tab == CalTab.UPCOMING, if (tab == CalTab.UPCOMING) tabFocus else null) { tab = CalTab.UPCOMING; heroKey = null },
                MuiCalTabItem(stringResource(R.string.iptv_calendar_recently_aired), tab == CalTab.RECENT, if (tab == CalTab.RECENT) tabFocus else null) { tab = CalTab.RECENT; heroKey = null }
                    .takeIf { !grid },
                MuiCalTabItem(stringResource(R.string.iptv_calendar_airing_today), tab == CalTab.AIRING, if (tab == CalTab.AIRING) tabFocus else null) { tab = CalTab.AIRING; heroKey = null },
                MuiCalTabItem(stringResource(R.string.iptv_calendar_following), tab == CalTab.FOLLOWING, if (tab == CalTab.FOLLOWING) tabFocus else null) { tab = CalTab.FOLLOWING },
                MuiCalTabItem(stringResource(R.string.trakt_unaired_hidden), tab == CalTab.HIDDEN, if (tab == CalTab.HIDDEN) tabFocus else null) { tab = CalTab.HIDDEN }
                    .takeIf { hidden.isNotEmpty() || tab == CalTab.HIDDEN },
            )
            com.nuvio.tv.livetv.mui.MuiTheme { com.nuvio.tv.livetv.mui.MuiScale(1280f) {
                MuiCalendarChrome(
                    viewsShown = mine, view = view,
                    onView = { v -> viewModel.setView(v); heroKey = null; if (v != "LIST") tab = CalTab.UPCOMING },
                    filters = filters, tabs = tabItems, clock = clock, note = note,
                    onSettings = { gear = true }, viewFocus = viewFocus,
                ) {
                    Box(
                        Modifier.fillMaxSize().onFocusChanged { inContent = it.hasFocus }
                            .onPreviewKeyEvent { k ->
                                if (k.type == KeyEventType.KeyDown) {
                                    when (k.nativeKeyEvent.keyCode) {
                                        android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_UP,
                                        android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> atHome = false
                                    }
                                }
                                false
                            }
                    ) { CompositionLocalProvider(LocalAtHome provides { atHome = true }, LocalCardFocus provides cardFocuses) {
                        when (tab) {
                            CalTab.UPCOMING, CalTab.RECENT -> when {
                                view == "MONTH" -> MuiMonth(filtered, use24h, firstItem, resetKey, restoreKey, statusOf) { d, l -> dayDrawer = d to l }
                                view == "WEEK" -> MuiWeek(filtered, use24h, firstItem, resetKey, restoreKey, statusOf, ::open) { options = it }
                                pool.isEmpty() && state.problem != null && state.entries.isEmpty() -> MuiCalEmpty(
                                    stringResource(R.string.iptv_calendar_check_connection), stringResource(R.string.iptv_calendar_load_failed),
                                    stringResource(R.string.action_retry), firstItem
                                ) { viewModel.refresh() }
                                pool.isEmpty() -> {
                                    val text = when {
                                        state.loading && state.entries.isEmpty() -> stringResource(R.string.iptv_calendar_looking_up)
                                        state.showCount == 0 -> stringResource(R.string.iptv_calendar_empty_nothing_yet)
                                        kind == CalKind.ON_TV -> stringResource(R.string.iptv_calendar_empty_none_in_guide)
                                        tab == CalTab.UPCOMING -> stringResource(R.string.iptv_calendar_empty_nothing_coming)
                                        settings.calendarHideWatched -> stringResource(R.string.iptv_calendar_all_caught_up)
                                        else -> stringResource(R.string.iptv_calendar_empty_nothing_aired)
                                    }
                                    if ((state.loading && state.entries.isEmpty()) || tab == CalTab.RECENT) MuiCalEmpty(text)
                                    else MuiCalEmpty(text, null, stringResource(R.string.iptv_calendar_see_airing_today), firstItem) { tab = CalTab.AIRING; heroKey = null }
                                }
                                else -> MuiAgenda(pool, recent, tab == CalTab.RECENT, use24h, firstItem, resetKey, restoreKey, statusOf, ::open) { options = it }
                            }
                            CalTab.AIRING -> when {
                                airing.problem != null && airing.entries.isEmpty() -> MuiCalEmpty(
                                    airing.problem!!, stringResource(R.string.iptv_calendar_load_today_failed),
                                    stringResource(R.string.action_retry), firstItem
                                ) { viewModel.loadAiring(force = true) }
                                airing.entries.isEmpty() ->
                                    if (airing.loading) MuiCalEmpty(stringResource(R.string.iptv_calendar_getting_today))
                                    else MuiCalEmpty(stringResource(R.string.iptv_calendar_no_new_today), null, stringResource(R.string.cd_refresh), firstItem) { viewModel.loadAiring(force = true) }
                                airingShown.isEmpty() -> MuiCalEmpty(stringResource(R.string.iptv_calendar_nothing_with_filter))
                                else -> MuiCalList(
                                    listOf(MuiCalSection(null, airingShown.distinctBy { it.key }.map { rowFor(it) })),
                                    firstItem, resetKey, restoreKey
                                )
                            }
                            CalTab.FOLLOWING -> {
                                if (following.isEmpty()) MuiCalEmpty(
                                    stringResource(R.string.iptv_calendar_following_empty_note),
                                    if (state.loading) stringResource(R.string.iptv_calendar_looking_up) else stringResource(R.string.iptv_calendar_nothing_followed),
                                    stringResource(R.string.iptv_calendar_see_airing_today), firstItem
                                ) { tab = CalTab.AIRING; heroKey = null }
                                else MuiCalList(
                                    listOf(MuiCalSection(null, following.map { fw ->
                                        val f = fw.follow
                                        val fe = followEntry(f)
                                        val plain = isPlainFollow(fe)
                                        val base = if (plain) null else statusOf(fe)
                                        MuiCalRow(
                                            key = "follow|" + f.id, time = null, poster = f.poster, title = f.name,
                                            subtitle = if (plain) fe.note else entryLine(fe, use24h),
                                            tag = if (f.type == "movie") stringResource(R.string.type_movie).uppercase() else stringResource(R.string.iptv_fix_match_show).uppercase(),
                                            badge = when {
                                                base != null && (base.recording || base.series) -> stringResource(R.string.iptv_gear_recording)
                                                fw.bell -> stringResource(R.string.iptv_guide_reminder_set)
                                                else -> null
                                            },
                                            badgeRed = base != null && (base.recording || base.series),
                                            titleId = f.imdbId ?: f.id, titleType = if (f.type == "series") "series" else "movie",
                                            onOpen = {
                                                if (f.id.startsWith("tvmaze:")) followOptions = fw
                                                else if (!f.isAiring) onOpenDetail(f.id, f.type, f.addonBaseUrl, null, null)
                                                else f.imdbId?.let { onOpenDetail(it, "movie", null, null, null) }
                                            },
                                            onLong = { followOptions = fw },
                                        )
                                    })),
                                    firstItem, resetKey, restoreKey
                                )
                            }
                            CalTab.HIDDEN -> {
                                if (hidden.isEmpty()) MuiCalEmpty(stringResource(R.string.iptv_calendar_no_hidden_shows))
                                else MuiCalList(
                                    listOf(MuiCalSection(null, hidden.distinctBy { it.id }.map { h ->
                                        MuiCalRow(
                                            key = "hidden|" + h.id, time = null, poster = null, title = h.name.ifBlank { h.id },
                                            subtitle = stringResource(R.string.iptv_calendar_show_again_hint), tag = null,
                                            onOpen = { viewModel.unhide(h); focusAfterRemoving(null) }, onLong = {},
                                        )
                                    })),
                                    firstItem, resetKey, restoreKey
                                )
                            }
                        }
                    } }
                }
                if (gear) {
                    val closeGear = { gear = false }
                    com.nuvio.tv.livetv.mui.MuiMenu(
                        title = stringResource(R.string.mui_cal_settings),
                        items = listOf(
                            com.nuvio.tv.livetv.mui.MuiItem(stringResource(R.string.iptv_settings_picking_an_episode_in_your_guide), header = true),
                            com.nuvio.tv.livetv.mui.MuiItem(stringResource(R.string.iptv_settings_live_tv_options), selected = settings.calendarOkAction != "PAGE") { viewModel.setOkAction("LIVE") },
                            com.nuvio.tv.livetv.mui.MuiItem(stringResource(R.string.iptv_calendar_show_page), selected = settings.calendarOkAction == "PAGE") { viewModel.setOkAction("PAGE") },
                            com.nuvio.tv.livetv.mui.MuiItem(stringResource(R.string.iptv_calendar_unwatched_only), selected = settings.calendarHideWatched) { viewModel.setHideWatched(!settings.calendarHideWatched); heroKey = null },
                            com.nuvio.tv.livetv.mui.MuiItem(stringResource(R.string.iptv_calendar_news_talk_shows), selected = !settings.calendarSkipNewsTalk) { viewModel.setSkipNewsTalk(!settings.calendarSkipNewsTalk) },
                        ),
                        onClose = closeGear,
                    )
                }
                dayDrawer?.let { (d, list) ->
                    com.nuvio.tv.livetv.mui.MuiMenu(
                        title = dayWord(context, d, today),
                        subtitle = d.format(DateTimeFormatter.ofPattern("EEEE d MMMM")),
                        items = list.map { e ->
                            com.nuvio.tv.livetv.mui.MuiItem(e.title, hint = entryLine(e, use24h)) { dayDrawer = null; openIt(e) }
                        },
                        onClose = { dayDrawer = null },
                    )
                }
            } }
        } else {
        val showHero = when (tab) {
            CalTab.UPCOMING, CalTab.RECENT -> !grid
            CalTab.AIRING -> true
            CalTab.FOLLOWING -> following.isNotEmpty()
            else -> false
        }
        if (showHero) HeroBackdrop(hero, use24h)
        Column(Modifier.fillMaxSize()) {
            // ---------------------------------------------------------------- the big picture
            if (showHero) {
                val st = hero?.let { viewModel.status(it) } ?: CalendarLiveStatus()
                Hero(
                    e = hero,
                    st = st,
                    now = now,
                    use24h = use24h,
                    loading = (state.loading && state.entries.isEmpty()) || (tab == CalTab.AIRING && airing.loading && airing.entries.isEmpty())
                )
            } else {
                Spacer(Modifier.height(24.dp))
                Row(Modifier.padding(start = 64.dp, end = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    LiveText(
                        when (tab) { CalTab.FOLLOWING -> stringResource(R.string.iptv_calendar_following); CalTab.HIDDEN -> stringResource(R.string.iptv_calendar_hidden_shows); else -> stringResource(R.string.calendar_title) },
                        size = 28.sp, weight = FontWeight.ExtraBold
                    )
                    Spacer(Modifier.width(14.dp))
                    LiveText(
                        when {
                            tab == CalTab.FOLLOWING -> stringResource(R.string.iptv_calendar_followed_count, following.size, following.count { it.bell })
                            tab == CalTab.HIDDEN -> stringResource(R.string.iptv_calendar_left_off)
                            state.loading -> state.progress?.let { (a, b) -> stringResource(R.string.iptv_calendar_looking_up_progress, a, b) } ?: stringResource(R.string.iptv_calendar_looking_up)
                            else -> stringResource(R.string.iptv_calendar_times_in_zone)
                        },
                        size = 13.sp, color = NuvioTheme.colors.TextSecondary
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            // ---------------------------------------------------------------- where you are: tabs, view, refresh
            Row(
                Modifier.padding(start = 56.dp, end = 32.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                fun tabMod(on: Boolean) = if (on) Modifier.focusRequester(tabFocus) else Modifier
                if (grid) {
                    val mine = tab == CalTab.UPCOMING || tab == CalTab.RECENT
                    TabPill(stringResource(R.string.iptv_calendar_my_calendar), mine, tabMod(mine)) { tab = CalTab.UPCOMING }
                } else {
                    TabPill(stringResource(R.string.calendar_upcoming), tab == CalTab.UPCOMING, tabMod(tab == CalTab.UPCOMING)) { tab = CalTab.UPCOMING; heroKey = null }
                    TabPill(stringResource(R.string.iptv_calendar_recently_aired), tab == CalTab.RECENT, tabMod(tab == CalTab.RECENT)) { tab = CalTab.RECENT; heroKey = null }
                }
                TabPill(stringResource(R.string.iptv_calendar_airing_today), tab == CalTab.AIRING, tabMod(tab == CalTab.AIRING)) { tab = CalTab.AIRING; heroKey = null }
                TabPill(stringResource(R.string.iptv_calendar_following), tab == CalTab.FOLLOWING, tabMod(tab == CalTab.FOLLOWING)) { tab = CalTab.FOLLOWING }
                if (hidden.isNotEmpty() || tab == CalTab.HIDDEN) TabPill(stringResource(R.string.trakt_unaired_hidden), tab == CalTab.HIDDEN, tabMod(tab == CalTab.HIDDEN)) { tab = CalTab.HIDDEN }
                Spacer(Modifier.weight(1f))
                val hasFilters = tab == CalTab.UPCOMING || tab == CalTab.RECENT || tab == CalTab.AIRING
                // Down from the buttons on the right: the end of the filter row under them (not
                // straight into the cards, past the filters).
                val downToFilters = if (hasFilters) Modifier.focusProperties { down = filterEnd } else Modifier
                if (tab == CalTab.UPCOMING || tab == CalTab.RECENT) {
                    Segmented(
                        listOf("LIST" to stringResource(R.string.calendar_view_agenda), "WEEK" to stringResource(R.string.iptv_calendar_view_week), "MONTH" to stringResource(R.string.calendar_view_month)), view,
                        selectedModifier = Modifier.focusRequester(viewFocus),
                        modifier = downToFilters
                    ) { v ->
                        viewModel.setView(v); heroKey = null
                        if (v != "LIST") tab = CalTab.UPCOMING
                    }
                    Spacer(Modifier.width(6.dp))
                }
                // The last button on the row: Right stays here.
                IconPill(Modifier.focusRequester(refreshFocus).then(downToFilters).focusProperties { right = FocusRequester.Cancel }) {
                    if (tab == CalTab.AIRING) viewModel.loadAiring(force = true) else viewModel.refresh()
                }
            }
            // ---------------------------------------------------------------- what you see: filters (quieter)
            if (tab == CalTab.UPCOMING || tab == CalTab.RECENT || tab == CalTab.AIRING) {
                Row(
                    Modifier.padding(start = 64.dp, end = 32.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // The last button on this row: Right goes across to List / Week / Month (the
                    // buttons above on the right; Refresh on Airing today), never down into the
                    // cards. Down from those buttons comes back here.
                    val endMod = Modifier.focusRequester(filterEnd).focusProperties {
                        right = if (tab == CalTab.AIRING) refreshFocus else viewFocus
                    }
                    when (tab) {
                        CalTab.UPCOMING, CalTab.RECENT -> {
                            val switchShown = tab == CalTab.RECENT && !grid
                            Pill(stringResource(R.string.stream_filter_all), kind == CalKind.ALL, quiet = true) { kind = CalKind.ALL; heroKey = null }
                            Pill(stringResource(R.string.trakt_stat_shows), kind == CalKind.SHOWS, quiet = true) { kind = CalKind.SHOWS; heroKey = null }
                            Pill(stringResource(R.string.type_movies), kind == CalKind.MOVIES, quiet = true) { kind = CalKind.MOVIES; heroKey = null }
                            if (kind == CalKind.SPORTS || all.any { it.kind == CalendarKind.GAME }) Pill(stringResource(R.string.home_rows_type_sports), kind == CalKind.SPORTS, quiet = true) { kind = CalKind.SPORTS; heroKey = null }
                            Pill(stringResource(R.string.iptv_calendar_on_my_tv), kind == CalKind.ON_TV, if (switchShown) Modifier else endMod, quiet = true) { kind = CalKind.ON_TV; heroKey = null }
                            if (switchShown) {
                                Divider()
                                SwitchPill(stringResource(R.string.iptv_calendar_unwatched_only), settings.calendarHideWatched, endMod) { viewModel.setHideWatched(!settings.calendarHideWatched); heroKey = null }
                            }
                        }
                        CalTab.AIRING -> {
                            Pill(stringResource(R.string.stream_filter_all), airFilter == AirFilter.ALL, quiet = true) { airFilter = AirFilter.ALL; heroKey = null }
                            Pill(stringResource(R.string.iptv_calendar_prime_time), airFilter == AirFilter.PRIME, quiet = true) { airFilter = AirFilter.PRIME; heroKey = null }
                            Pill(stringResource(R.string.collections_editor_emoji_category_streaming), airFilter == AirFilter.STREAMING, quiet = true) { airFilter = AirFilter.STREAMING; heroKey = null }
                            Pill(stringResource(R.string.iptv_calendar_following), airFilter == AirFilter.FOLLOWING, quiet = true) { airFilter = AirFilter.FOLLOWING; heroKey = null }
                            Divider()
                            // A switch, not a filter: news and talk shows in the list, or left out.
                            SwitchPill(stringResource(R.string.iptv_calendar_news_talk_shows), !settings.calendarSkipNewsTalk, endMod) { viewModel.setSkipNewsTalk(!settings.calendarSkipNewsTalk) }
                        }
                        else -> Unit
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
            }
            // ---------------------------------------------------------------- what's on
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .onFocusChanged { inContent = it.hasFocus }
                    // Any move among the cards leaves "home" (landing back on it marks it again).
                    .onPreviewKeyEvent { k ->
                        if (k.type == KeyEventType.KeyDown) {
                            when (k.nativeKeyEvent.keyCode) {
                                android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_UP,
                                android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> atHome = false
                            }
                        }
                        false
                    }
            ) { CompositionLocalProvider(LocalAtHome provides { atHome = true }, LocalCardFocus provides cardFocuses) {
                val onFocus: (CalendarEntry) -> Unit = { heroKey = it.key }
                val status: (CalendarEntry) -> CalendarLiveStatus = { viewModel.status(it) }
                when (tab) {
                    CalTab.UPCOMING, CalTab.RECENT -> when {
                        view == "MONTH" -> MonthView(
                            entries = filtered, use24h = use24h, now = now, firstFocus = firstItem, reset = resetKey, restore = restoreKey,
                            status = status, onOpen = ::open, onOptions = { options = it }
                        )
                        view == "WEEK" -> WeekView(
                            entries = filtered, use24h = use24h, now = now, firstFocus = firstItem, reset = resetKey, restore = restoreKey,
                            status = status, onOpen = ::open, onOptions = { options = it }
                        )
                        pool.isEmpty() && state.problem != null && state.entries.isEmpty() -> EmptyNote(
                            text = stringResource(R.string.iptv_calendar_check_connection),
                            headline = stringResource(R.string.iptv_calendar_load_failed),
                            action = stringResource(R.string.action_retry), actionFocus = firstItem, onAction = { viewModel.refresh() }
                        )
                        pool.isEmpty() -> {
                            val text = when {
                                state.loading && state.entries.isEmpty() -> stringResource(R.string.iptv_calendar_looking_up)
                                state.showCount == 0 -> stringResource(R.string.iptv_calendar_empty_nothing_yet)
                                kind == CalKind.ON_TV -> stringResource(R.string.iptv_calendar_empty_none_in_guide)
                                tab == CalTab.UPCOMING -> stringResource(R.string.iptv_calendar_empty_nothing_coming)
                                settings.calendarHideWatched -> stringResource(R.string.iptv_calendar_all_caught_up)
                                else -> stringResource(R.string.iptv_calendar_empty_nothing_aired)
                            }
                            val loadingNow = state.loading && state.entries.isEmpty()
                            if (loadingNow || tab == CalTab.RECENT) EmptyNote(text)
                            else EmptyNote(text, action = stringResource(R.string.iptv_calendar_see_airing_today), actionFocus = firstItem, onAction = { tab = CalTab.AIRING; heroKey = null })
                        }
                        else -> DayRows(
                            entries = pool,
                            newestFirst = tab == CalTab.RECENT,
                            use24h = use24h, now = now, firstFocus = firstItem, reset = resetKey, restore = restoreKey,
                            status = status,
                            onFocus = onFocus, onOpen = ::open, onOptions = { options = it }
                        )
                    }
                    CalTab.AIRING -> when {
                        airing.problem != null && airing.entries.isEmpty() -> EmptyNote(
                            text = airing.problem!!, headline = stringResource(R.string.iptv_calendar_load_today_failed),
                            action = stringResource(R.string.action_retry), actionFocus = firstItem, onAction = { viewModel.loadAiring(force = true) }
                        )
                        airing.entries.isEmpty() ->
                            if (airing.loading) EmptyNote(stringResource(R.string.iptv_calendar_getting_today))
                            else EmptyNote(stringResource(R.string.iptv_calendar_no_new_today), action = stringResource(R.string.cd_refresh), actionFocus = firstItem, onAction = { viewModel.loadAiring(force = true) })
                        airingShown.isEmpty() -> EmptyNote(stringResource(R.string.iptv_calendar_nothing_with_filter))
                        else -> PosterGrid(
                            entries = airingShown, use24h = use24h, firstFocus = firstItem, reset = resetKey,
                            isFollowed = ::isFollowed, status = status,
                            onFocus = onFocus, onOpen = ::open, onOptions = { options = it }
                        )
                    }
                    CalTab.FOLLOWING -> {
                        if (following.isEmpty()) EmptyNote(
                            stringResource(R.string.iptv_calendar_following_empty_note),
                            headline = if (state.loading) stringResource(R.string.iptv_calendar_looking_up) else stringResource(R.string.iptv_calendar_nothing_followed),
                            action = stringResource(R.string.iptv_calendar_see_airing_today), actionFocus = firstItem, onAction = { tab = CalTab.AIRING; heroKey = null }
                        )
                        else FollowingGrid(
                            following = following, entries = all, now = now, use24h = use24h, firstFocus = firstItem, reset = resetKey,
                            seriesOn = { f -> viewModel.plans.value.any { it.kind == CalendarPlan.SERIES && (it.contentId == f.id || it.contentId == f.imdbId) } },
                            statusOf = { f -> followEntry(f).takeIf { !isPlainFollow(it) }?.let { e -> viewModel.status(e) } },
                            onFocus = { f -> heroKey = "follow|" + f.id },
                            onOpen = { fw ->
                                val f = fw.follow
                                // No page for a show TVmaze alone knows: its options instead.
                                if (f.id.startsWith("tvmaze:")) followOptions = fw
                                else if (!f.isAiring) onOpenDetail(f.id, f.type, f.addonBaseUrl, null, null)
                                else f.imdbId?.let { onOpenDetail(it, "movie", null, null, null) }
                            },
                            onOptions = { followOptions = it }
                        )
                    }
                    CalTab.HIDDEN -> {
                        if (hidden.isEmpty()) EmptyNote(stringResource(R.string.iptv_calendar_no_hidden_shows))
                        else LazyColumn(
                            Modifier.padding(start = 64.dp, end = 40.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 30.dp)
                        ) {
                            val list = hidden.distinctBy { it.id }
                            items(list, key = { it.id }) { h ->
                                LiveFocusRow(
                                    modifier = Modifier.fillMaxWidth().then(if (h == list.first()) Modifier.focusRequester(firstItem).homeMark() else Modifier),
                                    onClick = { viewModel.unhide(h); focusAfterRemoving(null) }
                                ) { focused ->
                                    LiveText(h.name.ifBlank { h.id }, size = 17.sp, weight = FontWeight.SemiBold, color = focusedTextColor(focused), modifier = Modifier.weight(1f))
                                    LiveText(stringResource(R.string.iptv_calendar_show_again_hint), size = 12.sp, color = focusedTextColor(focused).copy(alpha = 0.7f))
                                }
                            }
                        }
                    }
                }
            } }
        }
        }

        // Opening the Calendar: back on the card you were on (coming back from a game, a show page
        // or the player), else straight onto the first card, else the tabs.
        LaunchedEffect(Unit) {
            delay(300)
            val back = restoreKey
            if (back != null) {
                // Back isn't "at home" unless the card it lands on is the first one (it marks itself).
                atHome = false
                // The rows put that card on screen as they open; give them a moment if needed.
                repeat(6) {
                    runCatching { cardFocuses.requester(back).requestFocus() }
                    delay(80)
                    if (focusedCard[0] == back) return@LaunchedEffect
                }
                atHome = true
            }
            if (!firstItem.tryRequestFocus()) runCatching { tabFocus.requestFocus() }
        }

        // OK on an episode in your guide: its Live TV options.
        liveCard?.let { e ->
            val close = { liveCard = null }
            CalendarMenu(
                kicker = "LIVE TV",
                title = e.title,
                subtitle = entryLine(e, use24h),
                status = viewModel.status(e),
                actions = liveList(e, close) + listOfNotNull(MenuAction(
                    if (e.kind == CalendarKind.MOVIE) stringResource(R.string.iptv_calendar_open_movie_page) else stringResource(R.string.iptv_calendar_show_page),
                    if (e.kind == CalendarKind.EPISODE) stringResource(R.string.iptv_calendar_episodes_sources_note) else null
                ) { close(); page(e) }.takeIf { hasPage(e) }),
                onDismiss = close
            )
        }
        // Hold OK: everything for it.
        options?.let { e ->
            val close = { options = null }
            val fromAiringToday = e.key.startsWith("today|")
            val airingFollow = e.key.startsWith("air|")
            val followed = isFollowed(e)
            val extra = buildList {
                if (e.kind == CalendarKind.GAME) {
                    add(MenuAction(stringResource(R.string.iptv_calendar_open_in_sports)) { close(); page(e) })
                    return@buildList
                }
                if (e.kind == CalendarKind.EPISODE && e.videoId != null && whenOf(e) <= now) {
                    add(MenuAction(stringResource(R.string.iptv_calendar_find_sources)) { close(); onFindSources(e) })
                }
                if ((e.contentId.startsWith("tt") || e.kind == CalendarKind.EPISODE) && hasPage(e)) {
                    add(MenuAction(
                        when {
                            e.kind == CalendarKind.MOVIE -> stringResource(R.string.iptv_calendar_open_movie_page)
                            e.episode != null && !fromAiringToday -> stringResource(R.string.iptv_calendar_open_show_at_episode)
                            else -> stringResource(R.string.iptv_calendar_open_show_page)
                        }
                    ) { close(); page(e) })
                }
                if (e.kind == CalendarKind.EPISODE) {
                    add(MenuAction(if (followed) stringResource(R.string.iptv_calendar_bell_off) else stringResource(R.string.iptv_calendar_bell_on),
                        if (followed) null else stringResource(R.string.iptv_calendar_follow_note)) { close(); viewModel.toggleFollow(e) })
                }
                when {
                    airingFollow -> add(MenuAction(stringResource(R.string.iptv_calendar_take_off)) { val n = neighbourOf(e); close(); viewModel.toggleFollow(e); focusAfterRemoving(n) })
                    // Airing Today lists every show on today: nothing there is yours to take off.
                    fromAiringToday -> Unit
                    e.kind == CalendarKind.MOVIE && followed -> add(MenuAction(stringResource(R.string.iptv_calendar_bell_off)) { val n = neighbourOf(e); close(); viewModel.toggleFollow(e); focusAfterRemoving(n) })
                    else -> add(MenuAction(if (e.kind == CalendarKind.MOVIE) stringResource(R.string.iptv_calendar_hide_movie) else stringResource(R.string.iptv_calendar_hide_show),
                        stringResource(R.string.iptv_calendar_comes_back_from_hidden)) { val n = neighbourOf(e); close(); viewModel.hide(e); focusAfterRemoving(n) })
                }
            }
            CalendarMenu(
                kicker = null,
                title = e.title,
                subtitle = entryLine(e, use24h),
                status = viewModel.status(e),
                actions = liveList(e, close) + extra,
                onDismiss = close
            )
        }
        followOptions?.let { fw ->
            val f = fw.follow
            val close = { followOptions = null }
            val fe = followEntry(f).takeIf { !isPlainFollow(it) }
            CalendarMenu(
                kicker = null, title = f.name, subtitle = fe?.let { entryLine(it, use24h) }, status = fe?.let { viewModel.status(it) },
                actions = buildList {
                    if (fe != null) addAll(liveList(fe, close))
                    if ((!f.isAiring || f.imdbId != null) && !f.id.startsWith("tvmaze:")) add(MenuAction(if (f.type == "series") stringResource(R.string.iptv_calendar_open_show_page) else stringResource(R.string.iptv_calendar_open_movie_page)) {
                        close()
                        if (f.isAiring) onOpenDetail(f.imdbId!!, "movie", null, null, null) else onOpenDetail(f.id, f.type, f.addonBaseUrl, null, null)
                    })
                    val list = following
                    val i = list.indexOfFirst { it.follow.id == f.id }
                    val n = (list.getOrNull(i + 1) ?: list.getOrNull(i - 1))?.let { "follow|" + it.follow.id }
                    if (fw.bell) {
                        // Still followed for you (you're watching it, it's in your Library): it stays.
                        val left = fw.reasons - CalendarReason.BELL
                        val stays = !f.isAiring && left.isNotEmpty()
                        val because = when {
                            CalendarReason.WATCHING in left -> stringResource(R.string.iptv_calendar_reason_watching)
                            CalendarReason.LIBRARY in left -> stringResource(R.string.iptv_calendar_reason_library)
                            else -> stringResource(R.string.iptv_calendar_reason_lists)
                        }
                        add(MenuAction(if (f.isAiring) stringResource(R.string.iptv_calendar_take_off) else stringResource(R.string.iptv_calendar_bell_off),
                            if (stays) stringResource(R.string.iptv_calendar_stays_on_calendar, because) else null) {
                            close(); viewModel.toggleFollow(f); if (!stays) focusAfterRemoving(n)
                        })
                    } else {
                        add(MenuAction(stringResource(R.string.iptv_calendar_bell_on), stringResource(R.string.iptv_calendar_bell_home_note)) { close(); viewModel.toggleFollow(f) })
                        add(MenuAction(stringResource(R.string.iptv_calendar_take_off), stringResource(R.string.iptv_calendar_comes_back_from_hidden)) {
                            close(); viewModel.hide(f); focusAfterRemoving(n)
                        })
                    }
                },
                onDismiss = close
            )
        }
        picker?.let { (e, record) ->
            val saved = viewModel.repo.savedChoice(e)
            ChannelPicker(
                label = { viewModel.repo.channelLabel(it) },
                savedText = saved?.first,
                onForget = if (saved == null) null else ({
                    picker = null
                    viewModel.forgetSaved(saved.second)
                }),
                onSearchAll = { picker = null; channelFor = e },
                entry = e,
                record = record,
                options = channels(e).filter { it.stopMs > now || it.catchup },
                now = now,
                use24h = use24h,
                pickedKey = viewModel.repo.savedKey(e),
                isRecording = { viewModel.repo.isRecording(it) },
                onDismiss = { picker = null },
                onPick = { hit, always, holdRecord ->
                    picker = null
                    val had = viewModel.repo.savedKey(e)
                    if (always && had != hit.channelKey) viewModel.setAlways(e, hit)
                    else if (!always && had != null) viewModel.setAlways(e, null)
                    // OK on a channel that isn't showing it yet records it there.
                    if (holdRecord || record || now !in hit.startMs until hit.stopMs) viewModel.record(e, hit)
                    else if (viewModel.watchLive(hit)) onOpenLive()
                }
            )
        }
        channelFor?.let { e ->
            ShowChannelPicker(
                title = e.title,
                initial = e.network.orEmpty(),
                channels = viewModel.repo.channelsForPicker(),
                hasPick = viewModel.repo.showChannel(e.contentId) != null,
                onPick = { ch -> channelFor = null; viewModel.setShowChannel(e, ch) },
                onDismiss = { channelFor = null }
            )
        }
    }
}

/** "S2 · E5 · Tonight 10:00 PM · FX". */
@Composable
private fun entryLine(e: CalendarEntry, use24h: Boolean): String = listOfNotNull(
    e.episodeCode,
    e.league,
    dayWord(LocalContext.current, e.day, LocalDate.now()) + (e.airMs?.takeIf { !e.streaming }?.let { " " + formatClock(it, use24h) } ?: ""),
    e.guide?.channelName ?: e.network
).joinToString(" · ")

// -------------------------------------------------------------------- the big picture at the top

/**
 * The highlighted entry's wide picture, top right, fading into the page on the left and at the
 * bottom (the picture itself fades, so it blends into whatever background the page has, like
 * Nuvio's Home). Never a poster: those cut off heads when stretched wide.
 */
@Composable
private fun HeroBackdrop(e: CalendarEntry?, use24h: Boolean) {
    val art = when {
        e == null || e.kind == CalendarKind.GAME -> null
        e.spoiler -> e.background
        else -> e.background ?: e.episodeImage
    }
    // Start edge: clear to solid across the first 60%.
    val startFade = startToEndGradient(
        0f to Color.Transparent, 0.18f to Color.Black.copy(alpha = 0.25f),
        0.42f to Color.Black.copy(alpha = 0.75f), 0.62f to Color.Black
    )
    Box(Modifier.fillMaxWidth().height((HERO_H + 120).dp)) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.74f)
                .fillMaxHeight()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(startFade, blendMode = BlendMode.DstIn)
                    // Bottom: solid to clear over the last 45%.
                    drawRect(
                        Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black, 0.8f to Color.Black.copy(alpha = 0.45f), 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            if (e != null && e.kind == CalendarKind.GAME && e.teams.size == 2) {
                GameArt(e, use24h, big = true, modifier = Modifier.fillMaxSize())
            } else {
                Crossfade(targetState = art, animationSpec = tween(350), label = "calendarHero") { url ->
                    if (url != null) {
                        coil3.compose.AsyncImage(
                            model = url, contentDescription = null, contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(
    e: CalendarEntry?,
    st: CalendarLiveStatus,
    now: Long,
    use24h: Boolean,
    loading: Boolean
) {
    Column(
        Modifier.fillMaxWidth().height(HERO_H.dp).padding(start = 64.dp, top = 26.dp, end = 40.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (e == null) {
            LiveText(stringResource(R.string.calendar_title), size = 30.sp, weight = FontWeight.ExtraBold)
            LiveText(if (loading) stringResource(R.string.iptv_calendar_looking_up) else stringResource(R.string.iptv_calendar_nothing_to_show), size = 15.sp, color = NuvioTheme.colors.TextSecondary)
            return@Column
        }
        val today = LocalDate.now()
        val airMs = e.airMs
        val onNow = e.live || (airMs != null && now in airMs until airMs + (e.runtimeMin ?: 30) * 60_000L)
        // A followed show with nothing announced: its name and a line about it (no date, no tags).
        val plain = e.key.startsWith("follow|")
        if (!plain) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onNow) LiveTag(stringResource(R.string.iptv_calendar_on_now).uppercase(), LIVE_RED, Color.White)
            e.tags.take(2).forEach { TagChip(it) }
            LiveTag(soonText(e, now, today).uppercase(), Color.White.copy(alpha = 0.16f), Color.White)
            if (e.watched) LiveTag(stringResource(R.string.iptv_calendar_watched_badge), Color.White.copy(alpha = 0.16f), Color.White)
            LiveBadges(st)
        }
        LiveText(e.title.uppercase(), size = 28.sp, weight = FontWeight.ExtraBold, shadow = true, modifier = Modifier.width(560.dp))
        val line = if (plain) e.note.orEmpty() else when (e.kind) {
            CalendarKind.GAME -> listOfNotNull(e.league, e.note, e.score).joinToString(" · ")
            CalendarKind.MOVIE -> e.note ?: if (CalendarTag.AT_HOME in e.tags) stringResource(R.string.iptv_calendar_out_at_home) else ""
            else -> listOfNotNull(
                e.episodeCode,
                seasonDrop(e),
                if (e.spoiler) stringResource(R.string.iptv_calendar_title_hidden) else e.episodeTitle
            ).joinToString(" · ")
        }
        if (line.isNotBlank()) LiveText(line, size = 16.sp, weight = FontWeight.SemiBold, shadow = true, modifier = Modifier.width(560.dp))
        val whenText = dayWord(LocalContext.current, e.day, today) + when {
            airMs != null && !e.streaming -> " " + formatClock(airMs, use24h)
            e.streaming && e.kind == CalendarKind.EPISODE -> " · " + stringResource(R.string.iptv_calendar_streaming)
            else -> ""
        }
        if (!plain) LiveText(
            listOfNotNull(whenText, e.guide?.channelName ?: e.network, e.runtimeMin?.let { stringResource(R.string.iptv_calendar_minutes, it) }).joinToString(" · "),
            size = 13.sp, color = NuvioTheme.colors.TextSecondary, shadow = true
        )
        val about = e.description?.takeIf { !e.spoiler && it.isNotBlank() }
        if (about != null) LiveText(about, size = 13.sp, color = NuvioTheme.colors.TextSecondary, maxLines = 1, modifier = Modifier.width(560.dp))
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.height(4.dp))
    }
}

// -------------------------------------------------------------------- the agenda: rows of cards, by day

/** One day of the agenda: its date on the left, everything that day in one row. */
private data class DayRow(val day: LocalDate, val list: List<CalendarEntry>)

/**
 * The agenda (Nuvio's Calendar layout): a row per day, the date down the left side (today in
 * the theme's accent) and that day's episodes, movies and games across.
 */
@Composable
private fun DayRows(
    entries: List<CalendarEntry>,
    newestFirst: Boolean,
    use24h: Boolean,
    now: Long,
    firstFocus: FocusRequester,
    reset: Int,
    /** The card to come back to (its row is put on screen, scrolled to it). */
    restore: String? = null,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onFocus: (CalendarEntry) -> Unit,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit
) {
    val today = LocalDate.now()
    val listState = rememberLazyListState()
    val rowStates = remember { HashMap<String, LazyListState>() }
    // Back: to the top, and the first card.
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        listState.scrollToItem(0)
        rowStates.values.forEach { runCatching { it.scrollToItem(0) } }
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    val rows = remember(entries, newestFirst) {
        entries.distinctBy { it.key }.groupBy { it.day }.toList()
            .let { if (newestFirst) it.sortedByDescending { d -> d.first } else it.sortedBy { d -> d.first } }
            .map { (day, list) -> DayRow(day, list) }
    }
    // Coming back: the card's row on screen and scrolled across to it, so it can take the highlight.
    val restoreAt = remember {
        restore?.let { k ->
            rows.withIndex().firstNotNullOfOrNull { (ri, r) ->
                r.list.indexOfFirst { it.key == k }.takeIf { it >= 0 }?.let { ci -> Triple(ri, r.day.toString(), ci) }
            }
        }
    }
    LaunchedEffect(Unit) {
        val (ri, _, _) = restoreAt ?: return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == ri }) runCatching { listState.scrollToItem(ri) }
    }
    // Holding Up/Down: one row at a steady pace (the remote repeats far faster than the rows can
    // scroll and draw), and the big picture up top waits until the highlight rests.
    var held by remember { mutableStateOf(false) }
    var lastStep by remember { mutableStateOf(0L) }
    var resting by remember { mutableStateOf<CalendarEntry?>(null) }
    LaunchedEffect(resting, held) {
        val e = resting ?: return@LaunchedEffect
        if (!held) onFocus(e)
    }
    LazyColumn(
        state = listState, contentPadding = PaddingValues(bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.onPreviewKeyEvent { k ->
            val code = k.nativeKeyEvent.keyCode
            // A fresh press of any key means nothing is held (the release may have gone elsewhere).
            if (k.type == KeyEventType.KeyDown && k.nativeKeyEvent.repeatCount == 0) held = false
            if (code != android.view.KeyEvent.KEYCODE_DPAD_DOWN && code != android.view.KeyEvent.KEYCODE_DPAD_UP) return@onPreviewKeyEvent false
            when (k.type) {
                KeyEventType.KeyUp -> { held = false; false }
                KeyEventType.KeyDown -> {
                    val t = android.os.SystemClock.uptimeMillis()
                    if (k.nativeKeyEvent.repeatCount > 0) {
                        held = true
                        if (t - lastStep < HELD_ROW_MS) return@onPreviewKeyEvent true
                    }
                    lastStep = t
                    false
                }
                else -> false
            }
        }
    ) {
        itemsIndexed(rows, key = { _, r -> r.day.toString() }) { rowIndex, r ->
            val rowKey = r.day.toString()
            Row(verticalAlignment = Alignment.Top) {
                DateBadge(r.day, today, Modifier.padding(start = 44.dp, top = 22.dp).width(64.dp))
                LazyRow(
                    // Right at the end of a row stays there (no jumping to a card in the next row).
                    modifier = Modifier.weight(1f).keepFocusIn(right = true),
                    state = rowStates.getOrPut(rowKey) {
                        LazyListState(restoreAt?.takeIf { it.second == rowKey }?.let { (it.third - 1).coerceAtLeast(0) } ?: 0)
                    },
                    contentPadding = PaddingValues(start = 14.dp, end = 40.dp, top = 6.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    itemsIndexed(r.list, key = { _, e -> e.key }) { i, e ->
                        WideCard(
                            e = e, use24h = use24h, now = now, st = status(e),
                            modifier = (if (rowIndex == 0 && i == 0) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus(e.key),
                            onFocus = { resting = e }, onClick = { onOpen(e) }, onLongClick = { onOptions(e) }
                        )
                    }
                }
            }
        }
    }
}

/** The agenda's date down the left: weekday (or TODAY), the day, the month; today in the theme's accent. */
@Composable
private fun DateBadge(day: LocalDate, today: LocalDate, modifier: Modifier = Modifier) {
    val accent = NuvioTheme.focusRing.solidColor
    val isToday = day == today
    val locale = java.util.Locale.getDefault()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        LiveText(
            if (isToday) stringResource(R.string.calendar_today).uppercase(locale) else day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, locale).uppercase(locale),
            size = 11.sp, weight = FontWeight.SemiBold,
            color = if (isToday) accent else NuvioTheme.colors.TextSecondary
        )
        LiveText(
            day.dayOfMonth.toString(), size = 28.sp, weight = FontWeight.Bold,
            color = if (isToday) accent else NuvioTheme.colors.TextPrimary
        )
        LiveText(
            day.month.getDisplayName(java.time.format.TextStyle.SHORT, locale).uppercase(locale) +
                if (day.year != today.year) " " + day.year else "",
            size = 11.sp, weight = FontWeight.Medium, color = NuvioTheme.colors.TextSecondary
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WideCard(
    e: CalendarEntry,
    use24h: Boolean,
    now: Long,
    st: CalendarLiveStatus,
    modifier: Modifier = Modifier,
    width: Dp = CARD_W,
    /** One line under the card (the month's strip is short on room). */
    compactCaption: Boolean = false,
    /** Width divided by height of the picture (shows and movies). */
    aspect: Float = 16f / 9f,
    /** A game's card height when it differs from the picture's (the month's strip). */
    gameHeight: Dp? = null,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val airMs = e.airMs
    val onNow = e.live || (airMs != null && now in airMs until airMs + (e.runtimeMin ?: 30) * 60_000L)
    val game = e.kind == CalendarKind.GAME && e.teams.size == 2
    val height = if (game && gameHeight != null) gameHeight else width / aspect
    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier
                .graphicsLayer { val s = if (focused) FOCUS_SCALE else 1f; scaleX = s; scaleY = s }
                .size(width, height)
                .clip(shape)
                .background(NuvioTheme.colors.BackgroundCard)
                .focusRing(focused, shape)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
                .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick, onLongClick = onLongClick)
        ) {
            if (game) {
                GameHubCard(e, use24h, onNow, st, Modifier.fillMaxSize())
            } else {
                val art = when {
                    e.kind == CalendarKind.GAME -> null
                    e.spoiler -> e.background ?: e.poster
                    else -> e.episodeImage ?: e.background ?: e.poster
                }
                if (art != null) {
                    coil3.compose.AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else if (e.kind == CalendarKind.GAME && e.poster != null) {
                    coil3.compose.AsyncImage(model = e.poster, contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = Modifier.align(Alignment.Center).size(height * 0.5f))
                }
                // A dark edge at the bottom so the name reads on any picture.
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.88f))))
            }
            if (!game) {
                Row(Modifier.align(Alignment.TopStart).padding(7.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    LiveTag(cardTime(e, use24h), Color.Black.copy(alpha = 0.78f), Color.White)
                    LiveBadges(st, compact = true)
                }
                Box(Modifier.align(Alignment.TopEnd).padding(7.dp)) {
                    when {
                        onNow -> LiveTag(stringResource(R.string.home_hero_live), LIVE_RED, Color.White)
                        e.watched -> LiveTag("✓", Color.Black.copy(alpha = 0.78f), Color.White)
                        e.tags.isNotEmpty() -> TagChip(e.tags.first())
                        else -> Unit
                    }
                }
            }
            if (!game) {
                Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.Bottom) {
                    LiveText(
                        if (e.kind == CalendarKind.GAME) e.score?.let { "${e.title}  ·  $it" } ?: e.title else e.title.uppercase(),
                        size = 13.sp, weight = FontWeight.ExtraBold, color = Color.White, shadow = true,
                        modifier = Modifier.weight(1f), marquee = focused
                    )
                    (e.guide?.channelName ?: e.network)?.let {
                        Spacer(Modifier.width(6.dp))
                        LiveTag(it.take(14), Color.White.copy(alpha = 0.9f), Color(0xFF111111))
                    }
                }
            }
        }
        // A game's card already says who plays, the league, when and where: nothing under it.
        if (!game) LiveText(
            when (e.kind) {
                CalendarKind.GAME ->
                    // A race session or a tournament day ("Qualifying", "Day 2 of 4") says which, in place of the league.
                    if (compactCaption) listOfNotNull(e.teams.takeIf { it.size == 2 }?.joinToString(" vs ") { it.abbr ?: it.name }, e.note ?: e.league).joinToString(" · ")
                    else listOfNotNull(e.note ?: e.league, e.guide?.channelName ?: e.network).joinToString(" · ")
                CalendarKind.MOVIE -> e.note ?: stringResource(R.string.type_movie)
                else -> listOfNotNull(e.episodeCode, seasonDrop(e), if (e.spoiler) null else e.episodeTitle).joinToString(" · ")
            },
            size = 12.sp, weight = FontWeight.Medium,
            color = if (focused) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
            modifier = Modifier.padding(horizontal = 2.dp), marquee = focused
        )
    }
}

/** "8 episodes" for a season (or part of one) that comes out at once. */
@Composable
private fun seasonDrop(e: CalendarEntry): String? {
    val first = e.episode ?: return null
    val last = e.lastEpisode?.takeIf { it > first } ?: return null
    val count = last - first + 1
    return if (first == 1) stringResource(R.string.iptv_calendar_episodes_whole_season, count)
    else stringResource(R.string.iptv_calendar_episodes_count, count)
}

// -------------------------------------------------------------------- games

/**
 * A game: the card split into two plain halves, each in a dark version of its own team's colour
 * (the colours never blend), a stripe in the real colours along the bottom, both logos the same
 * size, and the score (or "vs") written plainly in the middle, with no box behind it. The winner of a finished game stays bright and the other team is dimmed.
 *
 * [standalone]: nothing else on the card says when it starts or that it is live (the month's day
 * cells and the big picture behind the hero), so the middle says so itself.
 */
@Composable
private fun GameArt(e: CalendarEntry, use24h: Boolean, big: Boolean, modifier: Modifier, standalone: Boolean = big) {
    val a = e.teams.getOrNull(0)
    val b = e.teams.getOrNull(1)
    val theme = NuvioTheme.colors
    val ink = Color(0xFF0B0C10)
    val plain = Color(0xFF3A4150)
    val ca = a?.color?.let { Color(it).copy(alpha = 1f) } ?: plain
    val cb = b?.color?.let { Color(it).copy(alpha = 1f) } ?: plain
    // A team colour dark enough to sit behind white text, in a big flat area.
    fun band(c: Color): Color {
        val l = c.luminance()
        return androidx.compose.ui.graphics.lerp(c, ink, if (l > 0.5f) 0.62f else if (l > 0.25f) 0.48f else 0.36f)
    }
    val sa = a?.score?.toIntOrNull()
    val sb = b?.score?.toIntOrNull()
    val hasScore = a?.score != null && b?.score != null
    val finished = hasScore && !e.live
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.background(ink)) {
        val compact = !big && maxHeight < 80.dp
        val logo = if (big) 120.dp else (maxHeight * 0.40f).coerceIn(24.dp, 52.dp)
        // Room kept clear on each logo's inner side for the box in the middle.
        val inner = if (big) 70.dp else if (compact) 12.dp else 22.dp
        val top = if (big || compact) 0.dp else 12.dp
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight().background(band(ca)), contentAlignment = Alignment.Center) {
                Box(Modifier.padding(end = inner, top = top)) {
                    TeamMark(a, logo, big, compact, dim = finished && sa != null && sb != null && sa < sb)
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight().background(band(cb)), contentAlignment = Alignment.Center) {
                Box(Modifier.padding(start = inner, top = top)) {
                    TeamMark(b, logo, big, compact, dim = finished && sa != null && sb != null && sb < sa)
                }
            }
        }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(if (big) 6.dp else 3.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().background(ca))
            Box(Modifier.weight(1f).fillMaxHeight().background(cb))
        }
        // The score (or "vs") sits straight on the two colours, no box behind it.
        Column(
            Modifier
                .align(Alignment.Center)
                .offset(y = if (big || compact) 0.dp else 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            when {
                hasScore -> {
                    val text = "${a?.score} – ${b?.score}"
                    val base = if (big) 40f else if (compact) 13f else 19f
                    // A long score (112 – 124) steps down instead of squeezing the logos.
                    val factor = if (text.length >= 9) 0.78f else if (text.length >= 7) 0.9f else 1f
                    LiveText(text, size = (base * factor).sp, weight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, shadow = true)
                }
                standalone -> LiveText(
                    e.airMs?.let { formatClock(it, use24h) } ?: stringResource(R.string.iptv_calendar_vs),
                    size = if (big) 34.sp else if (compact) 12.sp else 16.sp, weight = FontWeight.ExtraBold,
                    color = Color.White, maxLines = 1, shadow = true
                )
                else -> LiveText(stringResource(R.string.iptv_calendar_vs), size = if (compact) 11.sp else 14.sp, weight = FontWeight.Bold, color = Color.White.copy(alpha = 0.9f), shadow = true)
            }
            when {
                e.live && standalone -> LiveTag(stringResource(R.string.home_hero_live), LIVE_RED, Color.White)
                finished && !compact -> LiveText(stringResource(R.string.iptv_calendar_final), size = if (big) 14.sp else 10.sp, weight = FontWeight.Bold, color = Color.White.copy(alpha = 0.85f), shadow = true)
                else -> Unit
            }
        }
    }
}

/**
 * A game on the Calendar, drawn like the cards on the Sports hub: the league and a LIVE / TODAY /
 * FINAL badge on top, each team on its own colour band (with its score), and the time and channel
 * along the bottom. Fills whatever size it's given.
 */
@Composable
private fun GameHubCard(e: CalendarEntry, use24h: Boolean, live: Boolean, st: CalendarLiveStatus, modifier: Modifier = Modifier) {
    val a = e.teams.getOrNull(0)
    val b = e.teams.getOrNull(1)
    val hasScore = a?.score != null && b?.score != null
    val finished = hasScore && !live
    val sa = a?.score?.toDoubleOrNull()
    val sb = b?.score?.toDoubleOrNull()
    val tied = sa != null && sa == sb
    val shape = RoundedCornerShape(5.dp)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.background(SportsLook.Card)) {
        val bandH = ((maxHeight - 44.dp) / 2).coerceAtLeast(18.dp)
        val logo = (bandH * 0.74f).coerceIn(14.dp, 30.dp)
        val nameSize = if (bandH >= 30.dp) 13.sp else 11.sp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(22.dp).padding(start = 8.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveText(e.league ?: "", color = Color(0xFFB4B9C6), size = 9.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (st != CalendarLiveStatus()) { LiveBadges(st, compact = true); Spacer(Modifier.width(4.dp)) }
                when {
                    live -> LiveText(stringResource(R.string.iptv_calendar_live_badge), modifier = Modifier.clip(shape).background(SportsLook.Live).padding(horizontal = 5.dp, vertical = 1.dp), color = Color.White, size = 8.sp, weight = FontWeight.Black)
                    finished -> LiveText(stringResource(R.string.iptv_calendar_final), modifier = Modifier.clip(shape).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 5.dp, vertical = 1.dp), color = Color.White, size = 8.sp, weight = FontWeight.Black)
                    e.day == LocalDate.now() -> {
                        val ring = NuvioTheme.colors.Secondary
                        LiveText(stringResource(R.string.calendar_today).uppercase(), modifier = Modifier.clip(shape).background(ring.copy(alpha = 0.16f)).border(1.dp, ring.copy(alpha = 0.6f), shape).padding(horizontal = 5.dp, vertical = 1.dp), color = Color.White, size = 8.sp, weight = FontWeight.Black)
                    }
                    else -> Unit
                }
            }
            listOf(a, b).forEachIndexed { i, t ->
                val c = bandColor(t?.color?.let { Color(it).copy(alpha = 1f) } ?: Color(0xFF3A4150))
                val mine = (if (i == 0) sa else sb)
                val other = (if (i == 0) sb else sa)
                val dim = hasScore && !tied && mine != null && other != null && mine < other
                Row(
                    Modifier.fillMaxWidth().height(bandH)
                        .background(startToEndGradient(0f to c.copy(alpha = 0.92f), 0.7f to c.copy(alpha = 0.28f), 1f to c.copy(alpha = 0.05f)))
                        .padding(start = 8.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(logo), contentAlignment = Alignment.Center) {
                        if (t?.logo != null) {
                            com.nuvio.tv.livetv.sports.SportsLogoImage(t.logo, logo, t.name, Modifier.fillMaxSize())
                        } else {
                            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(50)).background(t?.color?.let { Color(it).copy(alpha = 1f) } ?: Color(0xFF3A4150)), contentAlignment = Alignment.Center) {
                                LiveText((t?.abbr ?: t?.name?.take(3)?.uppercase()).orEmpty(), size = 8.sp, weight = FontWeight.ExtraBold, color = Color.White)
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    LiveText(
                        t?.name ?: t?.abbr ?: "", modifier = Modifier.weight(1f),
                        color = if (dim) Color.White.copy(alpha = 0.75f) else Color.White, size = nameSize, weight = FontWeight.ExtraBold
                    )
                    if (hasScore) LiveText(t?.score.orEmpty(), color = if (dim) Color.White.copy(alpha = 0.5f) else Color.White, size = if (bandH >= 30.dp) 20.sp else 14.sp, weight = FontWeight.Black)
                }
            }
            Row(Modifier.fillMaxWidth().weight(1f).padding(start = 8.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveText(if (live) stringResource(R.string.iptv_calendar_on_now) else cardTime(e, use24h), color = Color.White, size = 9.sp, weight = FontWeight.Black, modifier = Modifier.weight(1f))
                (e.guide?.channelName ?: e.network)?.let {
                    LiveText(
                        it, modifier = Modifier.widthIn(max = 72.dp).clip(shape).background(Color.White.copy(alpha = 0.1f)).padding(horizontal = 5.dp, vertical = 1.dp),
                        color = Color.White, size = 8.sp, weight = FontWeight.Black
                    )
                }
            }
        }
    }
}

@Composable
private fun TeamMark(t: CalendarTeam?, size: Dp, big: Boolean, compact: Boolean, dim: Boolean) {
    val theme = NuvioTheme.colors
    Column(
        Modifier.graphicsLayer { alpha = if (dim) 0.55f else 1f },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            if (t?.logo != null) {
                com.nuvio.tv.livetv.sports.SportsLogoImage(t.logo, size, t.name, Modifier.fillMaxSize())
            } else {
                // No logo: the team's colour with its letters.
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(50)).background(t?.color?.let { Color(it).copy(alpha = 1f) } ?: theme.BackgroundElevated),
                    contentAlignment = Alignment.Center
                ) {
                    LiveText(
                        t?.abbr ?: t?.name?.take(3)?.uppercase() ?: "",
                        size = if (big) 30.sp else if (compact) 9.sp else 13.sp, weight = FontWeight.ExtraBold, color = Color.White
                    )
                }
            }
        }
        if (!compact) {
            LiveText(
                (if (big) t?.name else t?.abbr ?: t?.name) ?: "",
                size = if (big) 16.sp else 12.sp, weight = FontWeight.Bold, color = theme.TextPrimary, shadow = true
            )
        }
    }
}

// -------------------------------------------------------------------- the week

@Composable
private fun WeekView(
    entries: List<CalendarEntry>,
    use24h: Boolean,
    now: Long,
    firstFocus: FocusRequester,
    reset: Int,
    /** The card to come back to: its week is shown, its day's column scrolled to it. */
    restore: String? = null,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit
) {
    val today = LocalDate.now()
    // Weeks start on the day they do where you are (Sunday in the US), like Nuvio's month.
    val firstDow = remember { java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek }
    fun weekOf(day: LocalDate) = day.with(java.time.temporal.TemporalAdjusters.previousOrSame(firstDow))
    val thisWeek = weekOf(today)
    val restored = remember { restore?.let { k -> entries.firstOrNull { it.key == k } } }
    // The week you were looking at stays when you go to a game or a show and come back.
    var start by rememberSaveable { mutableStateOf(restored?.let { weekOf(it.day) } ?: thisWeek) }
    val byDay = rememberCalendarWeekDays(entries, start)
    val columnStates = remember {
        List(7) { d ->
            val at = restored?.takeIf { weekOf(it.day) == start && ChronoUnit.DAYS.between(start, it.day).toInt() == d }
                ?.let { r -> byDay[r.day].orEmpty().indexOfFirst { it.key == r.key } }
            LazyListState((at ?: 0).coerceAtLeast(0))
        }
    }
    val prevWeekFocus = remember { FocusRequester() }
    // Back: this week, today.
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        start = thisWeek
        columnStates.forEach { runCatching { it.scrollToItem(0) } }
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    var focusedEntry by remember { mutableStateOf(restored) }
    Column(Modifier.fillMaxSize().padding(start = 64.dp, end = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveText(
                start.format(DateTimeFormatter.ofPattern("MMM d")) + " – " + start.plusDays(6).format(DateTimeFormatter.ofPattern("MMM d")),
                size = 20.sp, weight = FontWeight.ExtraBold
            )
            Spacer(Modifier.width(10.dp))
            LiveText(
                when (start) { thisWeek -> stringResource(R.string.iptv_calendar_this_week); thisWeek.plusWeeks(1) -> stringResource(R.string.iptv_calendar_next_week); thisWeek.minusWeeks(1) -> stringResource(R.string.iptv_calendar_last_week); else -> "" },
                size = 13.sp, color = NuvioTheme.colors.TextSecondary
            )
            Spacer(Modifier.weight(1f))
            Pill(stringResource(R.string.iptv_calendar_week_prev_button), false, Modifier.focusRequester(prevWeekFocus)) { start = start.minusWeeks(1) }
            Spacer(Modifier.width(6.dp))
            if (start != thisWeek) {
                // This button goes away once you're on this week: the highlight moves to ‹ Week
                // first instead of being lost.
                Pill(stringResource(R.string.iptv_calendar_this_week), false) { runCatching { prevWeekFocus.requestFocus() }; start = thisWeek }
                Spacer(Modifier.width(6.dp))
            }
            Pill(stringResource(R.string.iptv_calendar_week_next_button), false) { start = start.plusWeeks(1) }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (d in 0 until 7) {
                val day = start.plusDays(d.toLong())
                val list = byDay[day].orEmpty()
                val isToday = day == today
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isToday) NuvioTheme.colors.Secondary.copy(alpha = 0.12f) else Color.Transparent)
                ) {
                    Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.Bottom) {
                        LiveText(
                            day.format(DateTimeFormatter.ofPattern("EEE")).uppercase(), size = 12.sp, weight = FontWeight.Bold,
                            color = if (isToday) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextSecondary
                        )
                        Spacer(Modifier.width(5.dp))
                        LiveText(
                            day.dayOfMonth.toString(), size = 16.sp, weight = FontWeight.ExtraBold,
                            color = if (day.isBefore(today)) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary
                        )
                    }
                    if (list.isEmpty()) {
                        LiveText("—", size = 13.sp, color = NuvioTheme.colors.TextSecondary.copy(alpha = 0.5f), modifier = Modifier.padding(horizontal = 8.dp))
                    } else {
                        LazyColumn(
                            // Down at the bottom of a day stays there (no sliding into the next day).
                            modifier = Modifier.keepFocusIn(down = true),
                            state = columnStates[d],
                            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 40.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(list, key = { _, e -> e.key }) { i, e ->
                                MiniCard(
                                    e = e, use24h = use24h, now = now, st = status(e),
                                    modifier = (if (i == 0 && (isToday || (start != thisWeek && d == 0))) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus(e.key),
                                    onFocus = { focusedEntry = e },
                                    onClick = { onOpen(e) }, onLongClick = { onOptions(e) }
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        DetailBar(focusedEntry, focusedEntry?.let(status), use24h, now, Modifier.padding(bottom = 10.dp))
    }
}

/**
 * The bar under the week: what the highlighted entry is, when and where, and what OK does.
 * (The columns stay short and readable; the details live here, not in tiny text on each card.)
 */
@Composable
private fun DetailBar(e: CalendarEntry?, st: CalendarLiveStatus?, use24h: Boolean, now: Long, modifier: Modifier = Modifier) {
    val theme = NuvioTheme.colors
    Row(
        modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(12.dp)).background(theme.BackgroundElevated).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (e == null) {
            LiveText(stringResource(R.string.iptv_calendar_detail_hint), size = 14.sp, color = theme.TextSecondary)
            return@Row
        }
        val airMs = e.airMs
        val onNow = e.live || (airMs != null && now in airMs until airMs + (e.runtimeMin ?: 30) * 60_000L)
        Box(Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(8.dp)).background(theme.BackgroundCard)) {
            if (e.kind == CalendarKind.GAME && e.teams.size == 2) {
                GameArt(e, use24h, big = false, standalone = false, modifier = Modifier.fillMaxSize())
            } else {
                val art = if (e.spoiler) e.background ?: e.poster else e.episodeImage ?: e.background ?: e.poster
                if (art != null) coil3.compose.AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveText(e.title, size = 16.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                if (onNow) LiveTag(stringResource(R.string.home_hero_live), LIVE_RED, Color.White)
                else e.tags.firstOrNull()?.let { TagChip(it) }
                if (st != null && st != CalendarLiveStatus()) LiveBadges(st, compact = true)
            }
            LiveText(
                listOfNotNull(entryLine(e, use24h), e.runtimeMin?.let { stringResource(R.string.iptv_calendar_minutes, it) }).joinToString(" · "),
                size = 13.sp, color = theme.TextSecondary
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            LiveText(
                when {
                    e.kind == CalendarKind.GAME -> stringResource(R.string.iptv_calendar_ok_open_sports)
                    e.guide != null -> stringResource(R.string.iptv_calendar_ok_live_options)
                    else -> stringResource(R.string.iptv_calendar_ok_show_page)
                },
                size = 12.sp, color = theme.TextSecondary
            )
            LiveText(stringResource(R.string.iptv_calendar_hold_ok_more), size = 12.sp, color = theme.TextSecondary)
        }
    }
}

/** A small card for the week's columns: the picture, then the name and episode. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MiniCard(
    e: CalendarEntry,
    use24h: Boolean,
    now: Long,
    st: CalendarLiveStatus,
    modifier: Modifier,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    val game = e.kind == CalendarKind.GAME && e.teams.size == 2
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            modifier
                .graphicsLayer { val s = if (focused) FOCUS_SCALE else 1f; scaleX = s; scaleY = s }
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(shape)
                .background(NuvioTheme.colors.BackgroundCard)
                .focusRing(focused, shape)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
                .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick, onLongClick = onLongClick)
        ) {
            if (game) {
                GameArt(e, use24h, big = false, modifier = Modifier.fillMaxSize())
            } else {
                val art = if (e.spoiler) e.background ?: e.poster else e.episodeImage ?: e.background ?: e.poster
                if (art != null) coil3.compose.AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Row(Modifier.align(Alignment.TopStart).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                LiveTag(cardTime(e, use24h), Color.Black.copy(alpha = 0.78f), Color.White)
                if (st.recording || st.series) LiveTag("●", LIVE_RED, Color.White)
            }
            val airMs = e.airMs
            if (e.live || (airMs != null && now in airMs until airMs + (e.runtimeMin ?: 30) * 60_000L)) {
                Box(Modifier.align(Alignment.TopEnd).padding(5.dp)) { LiveTag(stringResource(R.string.home_hero_live), LIVE_RED, Color.White) }
            }
        }
        LiveText(
            if (game) e.teams.joinToString(" vs ") { it.abbr ?: it.name } else e.title, size = 13.sp, weight = FontWeight.Bold,
            color = NuvioTheme.colors.TextPrimary, marquee = focused
        )
        LiveText(
            when (e.kind) {
                CalendarKind.GAME -> listOfNotNull(e.league, e.note).joinToString(" · ")
                CalendarKind.MOVIE -> e.note ?: stringResource(R.string.type_movie)
                else -> listOfNotNull(e.episodeCode, e.guide?.channelName ?: e.network).joinToString(" · ")
            },
            size = 11.sp, color = NuvioTheme.colors.TextSecondary
        )
    }
}

// -------------------------------------------------------------------- the month

/** Nuvio's month: day cells this wide apart, small posters this size stacked in them. */
private val CELL_GAP = 6.dp
private val ART_W = 16.dp
private val ART_H = 24.dp
private val ART_STEP = 11.dp
private val PANEL_W = 340.dp

/**
 * The month (Nuvio's Calendar layout): the month's days as a grid on the left, each with small
 * pictures of what's out that day (and dots for what's in your guide, recording or set to remind
 * you), and the highlighted day's list on the right. OK on a day goes to its list; Left from the
 * list goes back to the day.
 */
@Composable
private fun MonthView(
    entries: List<CalendarEntry>,
    use24h: Boolean,
    now: Long,
    firstFocus: FocusRequester,
    reset: Int,
    /** The card (or day) to come back to: its month and day are shown again. */
    restore: String? = null,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit
) {
    val today = LocalDate.now()
    val locale = remember { java.util.Locale.getDefault() }
    val firstDow = remember(locale) { java.time.temporal.WeekFields.of(locale).firstDayOfWeek }
    val restoredDay = remember {
        restore?.let { k ->
            entries.firstOrNull { it.key == k }?.day
                ?: k.takeIf { it.startsWith("day|") }?.let { runCatching { LocalDate.parse(it.removePrefix("day|")) }.getOrNull() }
        }
    }
    // The month and day you were on stay when you go to a game or a show and come back.
    var shown by rememberSaveable { mutableStateOf(restoredDay?.let { YearMonth.from(it) } ?: YearMonth.now()) }
    var selected by rememberSaveable { mutableStateOf(restoredDay ?: today) }
    val cellFocus = remember { HashMap<LocalDate, FocusRequester>() }
    fun cell(day: LocalDate) = cellFocus.getOrPut(day) { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    var pendingFocus by remember { mutableStateOf<LocalDate?>(null) }
    // Back: this month, today.
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        shown = YearMonth.now()
        selected = today
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    LaunchedEffect(pendingFocus, shown) {
        val d = pendingFocus ?: return@LaunchedEffect
        delay(60)
        runCatching { cell(d).requestFocus() }
        pendingFocus = null
    }
    val byDay = remember(entries) {
        // Shows and movies first in each day, then games.
        entries.distinctBy { it.key }.groupBy { it.day }.mapValues { (_, l) -> l.sortedBy { it.kind == CalendarKind.GAME } }
    }
    fun showMonth(m: YearMonth, focus: LocalDate?) {
        shown = m
        selected = focus ?: if (m == YearMonth.now()) today else m.atDay(1)
        pendingFocus = focus
    }
    val list = byDay[selected].orEmpty()
    val next = remember(byDay, selected) { byDay.keys.filter { it.isAfter(selected) }.minOrNull() }
    Row(
        Modifier.fillMaxSize().padding(start = 56.dp, end = 32.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            // ‹ December 2026 ›                                  Today
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Pill("‹", false) { showMonth(shown.minusMonths(1), null) }
                LiveText(
                    shown.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale)), size = 18.sp, weight = FontWeight.SemiBold,
                    align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(min = 180.dp).padding(horizontal = 8.dp)
                )
                Pill("›", false) { showMonth(shown.plusMonths(1), null) }
                Spacer(Modifier.weight(1f))
                Pill(stringResource(R.string.calendar_today), false) { showMonth(YearMonth.now(), today) }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                for (d in 0 until 7) {
                    LiveText(
                        firstDow.plus(d.toLong()).getDisplayName(java.time.format.TextStyle.SHORT, locale).uppercase(locale),
                        size = 10.sp, weight = FontWeight.SemiBold, color = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.weight(1f).padding(start = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            // Always six weeks, like Nuvio's (the grid doesn't jump in size between months).
            val firstDay = shown.atDay(1)
            val start = firstDay.minusDays(((firstDay.dayOfWeek.value - firstDow.value + 7) % 7).toLong())
            // Coming into the days from above (the filters or the month buttons) lands on the day
            // you were on (or today / the 1st), not whichever day sits under the button: that
            // could be a faded day from the month before, which would switch the month.
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .focusProperties {
                        onEnter = {
                            if (requestedFocusDirection != FocusDirection.Enter) {
                                val target = when {
                                    YearMonth.from(selected) == shown -> selected
                                    shown == YearMonth.now() -> today
                                    else -> shown.atDay(1)
                                }
                                runCatching { cell(target).requestFocus(FocusDirection.Enter) }
                            }
                        }
                    }
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(CELL_GAP)
            ) {
                for (w in 0 until 6) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                        for (d in 0 until 7) {
                            val day = start.plusDays((w * 7 + d).toLong())
                            val dayList = byDay[day].orEmpty()
                            DayCell(
                                day = day,
                                inMonth = day.month == shown.month,
                                today = day == today,
                                selected = day == selected,
                                entries = dayList,
                                statuses = { dayList.map(status) },
                                modifier = Modifier.weight(1f).fillMaxHeight()
                                    .focusRequester(cell(day))
                                    .then(if (day == today && shown == YearMonth.now()) Modifier.focusRequester(firstFocus).homeMark() else Modifier)
                                    .cardFocus(dayKey(day)),
                                onFocus = {
                                    selected = day
                                    // A day from the month before or after: that month comes up.
                                    if (day.month != shown.month) showMonth(YearMonth.from(day), day)
                                },
                                onClick = { if (dayList.isNotEmpty()) runCatching { panelFocus.requestFocus() } }
                            )
                        }
                    }
                }
            }
        }
        DayPanel(
            day = selected,
            today = today,
            entries = list,
            next = next,
            use24h = use24h,
            now = now,
            firstFocus = panelFocus,
            status = status,
            onBackToGrid = { runCatching { cell(selected).requestFocus() } },
            onJump = { d -> if (YearMonth.from(d) == shown) { selected = d; runCatching { cell(d).requestFocus() } } else showMonth(YearMonth.from(d), d) },
            onOpen = onOpen,
            onOptions = onOptions,
            modifier = Modifier.width(PANEL_W).fillMaxHeight()
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DayCell(
    day: LocalDate,
    inMonth: Boolean,
    today: Boolean,
    selected: Boolean,
    entries: List<CalendarEntry>,
    statuses: () -> List<CalendarLiveStatus>,
    modifier: Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val theme = NuvioTheme.colors
    val accent = NuvioTheme.focusRing.solidColor
    val shape = RoundedCornerShape(10.dp)
    val bg = when {
        focused -> theme.FocusBackground
        !inMonth -> Color.Transparent
        entries.isNotEmpty() -> theme.BackgroundCard
        else -> theme.BackgroundCard.copy(alpha = 0.45f)
    }
    val st = statuses()
    val inGuide = entries.any { it.guide != null }
    val recording = st.any { it.recording || it.series }
    val reminder = st.any { it.reminder || it.waitRecord || it.waitRemind }
    Box(
        modifier
            .graphicsLayer { val s = if (focused) 1.06f else 1f; scaleX = s; scaleY = s }
            .clip(shape)
            .background(bg)
            .border(
                when { focused -> 2.dp; selected -> 1.5.dp; else -> 0.dp },
                when { focused -> NuvioTheme.colors.FocusRing; selected -> accent.copy(alpha = 0.7f); else -> Color.Transparent },
                shape
            )
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(5.dp)
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (inMonth) 1f else 0.4f }) {
            // The day; today in a filled circle in the theme's accent.
            if (today) {
                Box(Modifier.size(22.dp).clip(RoundedCornerShape(50)).background(accent), contentAlignment = Alignment.Center) {
                    LiveText(day.dayOfMonth.toString(), size = 11.sp, weight = FontWeight.Bold, color = theme.Background)
                }
            } else {
                LiveText(
                    day.dayOfMonth.toString(), size = 12.sp,
                    weight = if (entries.isNotEmpty()) FontWeight.Bold else FontWeight.Medium,
                    color = if (entries.isNotEmpty()) theme.TextPrimary else theme.TextSecondary,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }
            // In your guide · recording · reminder.
            Row(Modifier.align(Alignment.TopEnd).padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (inGuide) Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(theme.Secondary))
                if (recording) Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(LIVE_RED))
                if (reminder) Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).border(1.5.dp, Color(0xFFFFD27A), RoundedCornerShape(50)))
            }
            if (entries.isNotEmpty()) ArtStack(entries, Modifier.align(Alignment.BottomStart))
        }
    }
}

/** Up to three small pictures of a day's releases stacked side by side (a game: its two colours), then "+2". */
@Composable
private fun ArtStack(entries: List<CalendarEntry>, modifier: Modifier = Modifier) {
    val shown = entries.take(3)
    val more = entries.size - shown.size
    val shape = RoundedCornerShape(3.dp)
    val outline = NuvioTheme.colors.Background
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Box(Modifier.width(ART_W + ART_STEP * (shown.size - 1)).height(ART_H)) {
            shown.forEachIndexed { i, e ->
                Box(
                    Modifier.offset(x = ART_STEP * i).size(ART_W, ART_H).clip(shape)
                        .background(NuvioTheme.colors.BackgroundElevated).border(1.dp, outline, shape)
                ) {
                    if (e.kind == CalendarKind.GAME && e.teams.size == 2) {
                        Column(Modifier.fillMaxSize()) {
                            e.teams.forEach { t ->
                                Box(Modifier.weight(1f).fillMaxWidth().background(t.color?.let { Color(it).copy(alpha = 1f) } ?: Color(0xFF3A4150)))
                            }
                        }
                    } else {
                        val art = if (e.spoiler) e.poster ?: e.background else e.poster ?: e.background ?: e.episodeImage
                        if (art != null) coil3.compose.AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        if (more > 0) LiveText("+$more", size = 10.sp, color = NuvioTheme.colors.TextSecondary, modifier = Modifier.padding(start = 3.dp))
    }
}

/**
 * The highlighted day's list, to the right of the month: the date, how many, and each release as a
 * row (picture, name, episode, and what it is to Live TV). Left goes back to the day in the grid.
 */
@Composable
private fun DayPanel(
    day: LocalDate,
    today: LocalDate,
    entries: List<CalendarEntry>,
    next: LocalDate?,
    use24h: Boolean,
    now: Long,
    firstFocus: FocusRequester,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onBackToGrid: () -> Unit,
    onJump: (LocalDate) -> Unit,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = NuvioTheme.colors
    val locale = java.util.Locale.getDefault()
    val listState = remember(day) { LazyListState() }
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(theme.BackgroundCard.copy(alpha = 0.6f))
            .padding(14.dp)
            .onPreviewKeyEvent { k ->
                if (k.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_DPAD_LEFT) return@onPreviewKeyEvent false
                if (k.type == KeyEventType.KeyUp) onBackToGrid()
                true
            }
    ) {
        LiveText(day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", locale)), size = 17.sp, weight = FontWeight.SemiBold)
        val count = when (entries.size) { 0 -> stringResource(R.string.iptv_calendar_nothing_on_day); 1 -> stringResource(R.string.iptv_calendar_one_on_calendar); else -> stringResource(R.string.iptv_calendar_count_on_calendar, entries.size) }
        LiveText(
            when (ChronoUnit.DAYS.between(today, day)) { 0L -> stringResource(R.string.calendar_today) + " · " + count; 1L -> stringResource(R.string.calendar_tomorrow) + " · " + count; -1L -> stringResource(R.string.calendar_yesterday) + " · " + count; else -> count },
            size = 12.sp, color = if (day == today) NuvioTheme.focusRing.solidColor else theme.TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        if (entries.isEmpty()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                LiveText(stringResource(R.string.calendar_day_empty), size = 14.sp, color = theme.TextSecondary)
                if (next != null) {
                    Spacer(Modifier.height(14.dp))
                    Pill(stringResource(R.string.calendar_next_airing, next.format(DateTimeFormatter.ofPattern(if (next.year == today.year) "EEE MMM d" else "EEE MMM d yyyy", locale))), false,
                        Modifier.focusRequester(firstFocus)) { onJump(next) }
                }
            }
        } else {
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
                itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
                    PanelRow(
                        e = e, use24h = use24h, now = now, st = status(e),
                        modifier = (if (i == 0) Modifier.focusRequester(firstFocus) else Modifier).cardFocus(e.key),
                        onClick = { onOpen(e) }, onLongClick = { onOptions(e) }
                    )
                }
            }
        }
    }
}

/** A row in the day's list: picture, name, the episode (or league, or release), then its tags and Live TV marks. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PanelRow(
    e: CalendarEntry,
    use24h: Boolean,
    now: Long,
    st: CalendarLiveStatus,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val theme = NuvioTheme.colors
    val shape = RoundedCornerShape(10.dp)
    val airMs = e.airMs
    val onNow = e.live || (airMs != null && now in airMs until airMs + (e.runtimeMin ?: 30) * 60_000L)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) theme.FocusBackground else Color.Transparent)
            .focusRing(focused, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.width(96.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(theme.BackgroundElevated)) {
            if (e.kind == CalendarKind.GAME && e.teams.size == 2) {
                GameArt(e, use24h, big = false, standalone = false, modifier = Modifier.fillMaxSize())
            } else {
                val art = if (e.spoiler) e.background ?: e.poster else e.episodeImage ?: e.background ?: e.poster
                if (art != null) coil3.compose.AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LiveText(
                if (e.kind == CalendarKind.GAME && e.teams.size == 2) e.teams.joinToString(" vs ") { it.name } else e.title,
                size = 13.sp, weight = FontWeight.SemiBold, marquee = focused
            )
            LiveText(
                when (e.kind) {
                    CalendarKind.GAME -> listOfNotNull(e.note ?: e.league, cardTime(e, use24h), e.score).joinToString(" · ")
                    CalendarKind.MOVIE -> listOfNotNull(cardTime(e, use24h), e.note).joinToString(" · ")
                    else -> listOfNotNull(
                        e.episodeCode, seasonDrop(e), if (e.spoiler) null else e.episodeTitle,
                        cardTime(e, use24h).takeIf { airMs != null || e.streaming }
                    ).joinToString(" · ")
                },
                size = 11.sp, color = theme.TextSecondary, marquee = focused
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onNow) LiveTag(stringResource(R.string.home_hero_live), LIVE_RED, Color.White)
                e.tags.firstOrNull { it != CalendarTag.ON_TV }?.let { TagChip(it) }
                (e.guide?.channelName)?.let { LiveTag(stringResource(R.string.iptv_calendar_on_my_tv_channel, it).uppercase().take(26), theme.Secondary.copy(alpha = 0.22f), theme.TextPrimary) }
                if (st != CalendarLiveStatus()) LiveBadges(st, compact = true)
            }
        }
    }
}

// -------------------------------------------------------------------- posters (Airing Today, Following)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PosterCard(
    poster: String?,
    title: String,
    caption: String,
    corner: String?,
    bell: Boolean,
    tag: CalendarTag?,
    st: CalendarLiveStatus?,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier
                .graphicsLayer { val s = if (focused) FOCUS_SCALE else 1f; scaleX = s; scaleY = s }
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(NuvioTheme.colors.BackgroundCard)
                .focusRing(focused, shape)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
                .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick, onLongClick = onLongClick)
        ) {
            if (poster != null) coil3.compose.AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else LiveText(title, size = 13.sp, weight = FontWeight.Bold, maxLines = 3, modifier = Modifier.align(Alignment.Center).padding(8.dp))
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                corner?.let { LiveTag(it, Color.Black.copy(alpha = 0.78f), Color.White) }
                Spacer(Modifier.weight(1f))
                if (bell) Box(Modifier.size(20.dp).clip(RoundedCornerShape(50)).background(NuvioTheme.colors.Secondary), contentAlignment = Alignment.Center) {
                    androidx.tv.material3.Icon(Icons.Default.Notifications, contentDescription = stringResource(R.string.iptv_calendar_bell_on_description), tint = NuvioTheme.colors.OnSecondary, modifier = Modifier.size(12.dp))
                }
            }
            Column(Modifier.align(Alignment.BottomStart).padding(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (st != null && st != CalendarLiveStatus()) LiveBadges(st, compact = true)
                tag?.let { TagChip(it) }
            }
        }
        LiveText(title, size = 12.sp, weight = FontWeight.Bold, color = NuvioTheme.colors.TextPrimary, marquee = focused)
        LiveText(caption, size = 11.sp, color = NuvioTheme.colors.TextSecondary)
    }
}

@Composable
private fun PosterGrid(
    entries: List<CalendarEntry>,
    use24h: Boolean,
    firstFocus: FocusRequester,
    reset: Int,
    isFollowed: (CalendarEntry) -> Boolean,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onFocus: (CalendarEntry) -> Unit,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit
) {
    val list = remember(entries) { entries.distinctBy { it.key } }
    val gridState = rememberLazyGridState()
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        gridState.scrollToItem(0); delay(80); runCatching { firstFocus.requestFocus() }
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(7),
        contentPadding = PaddingValues(start = 64.dp, end = 40.dp, top = 6.dp, bottom = 60.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        itemsIndexed(list, key = { _, e -> e.key }) { i, e ->
            PosterCard(
                poster = e.poster,
                title = e.title,
                caption = listOfNotNull(e.episodeCode, e.guide?.channelName ?: e.network).joinToString(" · "),
                corner = cardTime(e, use24h),
                bell = e.followed || isFollowed(e),
                tag = e.tags.firstOrNull { it != CalendarTag.NEW },
                st = status(e),
                modifier = (if (i == 0) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus(e.key),
                onFocus = { onFocus(e) },
                onClick = { onOpen(e) },
                onLongClick = { onOptions(e) }
            )
        }
    }
}

@Composable
private fun FollowingGrid(
    following: List<CalendarFollowing>,
    entries: List<CalendarEntry>,
    now: Long,
    use24h: Boolean,
    firstFocus: FocusRequester,
    reset: Int,
    seriesOn: (CalendarFollow) -> Boolean,
    /** The status of the show's episode up top (recording, reminder…); null when it has none. */
    statusOf: (CalendarFollow) -> CalendarLiveStatus?,
    onFocus: (CalendarFollow) -> Unit,
    onOpen: (CalendarFollowing) -> Unit,
    onOptions: (CalendarFollowing) -> Unit
) {
    val today = LocalDate.now()
    val gridState = rememberLazyGridState()
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        gridState.scrollToItem(0); delay(80); runCatching { firstFocus.requestFocus() }
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(7),
        contentPadding = PaddingValues(start = 64.dp, end = 40.dp, top = 6.dp, bottom = 60.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        itemsIndexed(following, key = { _, fw -> fw.follow.id }) { i, fw ->
            val f = fw.follow
            val next = entries.firstOrNull { (it.contentId == (f.imdbId ?: f.id) || it.contentId == f.id || it.key == f.id) && whenOf(it) > now }
            val caption = when {
                f.isAiring -> stringResource(R.string.iptv_calendar_on_channel, f.channelName ?: "TV", dayWord(LocalContext.current, java.time.Instant.ofEpochMilli(f.startMs).atZone(ZoneId.systemDefault()).toLocalDate(), today), formatClock(f.startMs, use24h))
                next != null -> stringResource(R.string.calendar_next_airing, dayWord(LocalContext.current, next.day, today)) + (next.episodeCode?.let { " · $it" } ?: "")
                f.type == "movie" -> stringResource(R.string.iptv_calendar_waiting_to_come_out)
                else -> stringResource(R.string.iptv_calendar_nothing_announced_yet)
            }
            PosterCard(
                // A bell, or why it's followed for you ("WATCHING", "LIBRARY", "YOUR LISTS").
                poster = f.poster, title = f.name, caption = caption, corner = fw.why, bell = fw.bell, tag = null,
                st = (statusOf(f) ?: CalendarLiveStatus()).let { if (seriesOn(f)) it.copy(series = true) else it }.takeIf { it != CalendarLiveStatus() },
                modifier = (if (i == 0) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus("follow|" + f.id),
                onFocus = { onFocus(f) }, onClick = { onOpen(fw) }, onLongClick = { onOptions(fw) }
            )
        }
    }
}

// -------------------------------------------------------------------- small parts

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Pill(text: String, selected: Boolean, modifier: Modifier = Modifier, quiet: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val theme = NuvioTheme.colors
    val colors = liveCellColors(focused, if (selected) theme.Secondary else theme.BackgroundElevated)
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) (if (quiet) theme.Secondary.copy(alpha = 0.26f) else theme.Secondary) else colors.background)
            .border(if (focused) 2.dp else 0.dp, colors.border, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = if (quiet) 11.dp else 13.dp, vertical = if (quiet) 4.dp else 6.dp)
    ) {
        LiveText(
            text, size = 12.sp, weight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected && !quiet) theme.OnSecondary else if (selected) theme.TextPrimary else colors.text
        )
    }
}

/** A tab: text with an accent underline when it's the one you're on. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabPill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val theme = NuvioTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (focused) theme.FocusBackground else Color.Transparent)
            .focusRing(focused, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max), horizontalAlignment = Alignment.CenterHorizontally) {
            LiveText(
                text, size = 15.sp, weight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected || focused) theme.TextPrimary else theme.TextSecondary
            )
            Spacer(Modifier.height(3.dp))
            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (selected) theme.Secondary else Color.Transparent))
        }
    }
}

/** An on/off setting in the filter bar: an outline and a switch, so it doesn't read as one more filter. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SwitchPill(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = liveCellColors(focused, Color.Transparent)
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .clip(shape)
            .background(colors.background)
            .border(if (focused) 2.dp else 1.dp, if (focused) colors.border else NuvioTheme.colors.Border, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(start = 7.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SwitchMark(on)
        Spacer(Modifier.width(7.dp))
        LiveText(text, size = 12.sp, weight = FontWeight.Medium, color = colors.text)
    }
}

/** List · Week · Month, side by side in one control. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Segmented(
    options: List<Pair<String, String>>,
    selected: String,
    /** Added to the button that's on (what Right from the end of the filters lands on). */
    selectedModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
    onPick: (String) -> Unit
) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(NuvioTheme.colors.BackgroundElevated).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { (id, label) ->
            var focused by remember { mutableStateOf(false) }
            val on = id == selected
            val theme = NuvioTheme.colors
            val colors = liveCellColors(focused, if (on) theme.Secondary else Color.Transparent)
            Box(
                (if (on) selectedModifier else Modifier)
                    .clip(RoundedCornerShape(50))
                    .background(if (on) theme.Secondary else colors.background)
                    .border(if (focused) 2.dp else 0.dp, colors.border, RoundedCornerShape(50))
                    .onFocusChanged { focused = it.isFocused }
                    .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { onPick(id) })
                    .padding(horizontal = 11.dp, vertical = 4.dp)
            ) {
                LiveText(
                    label, size = 12.sp, weight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = if (on) theme.OnSecondary else colors.text
                )
            }
        }
    }
}

@Composable
private fun Divider() {
    Box(Modifier.padding(horizontal = 4.dp).size(width = 1.dp, height = 18.dp).background(NuvioTheme.colors.Border))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IconPill(modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = liveCellColors(focused, NuvioTheme.colors.BackgroundElevated)
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .size(30.dp)
            .clip(shape)
            .background(colors.background)
            .border(if (focused) 2.dp else 0.dp, colors.border, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        androidx.tv.material3.Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.cd_refresh), tint = colors.text, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun TagChip(tag: CalendarTag) {
    val (bg, fg) = when (tag) {
        CalendarTag.NEW -> LIVE_RED to Color.White
        // Nuvio's own badge colours (Continue Watching and Nuvio's Calendar).
        CalendarTag.SERIES_PREMIERE -> com.nuvio.tv.ui.components.CwPremiereBadgeColor to Color.White
        CalendarTag.SEASON_PREMIERE -> com.nuvio.tv.ui.components.CwNewSeasonBadgeColor to Color.White
        CalendarTag.SEASON_FINALE, CalendarTag.SERIES_FINALE -> Color(0xFF8A4B12) to Color(0xFFFFE2C7)
        CalendarTag.AT_HOME -> Color(0xFF1C6B45) to Color(0xFFD6F5E4)
        CalendarTag.IN_THEATERS, CalendarTag.ON_DISC -> Color(0xFF3A3D48) to Color(0xFFE6E8EE)
        CalendarTag.ON_TV -> Color(0xFF2B4C8C) to Color(0xFFDCE6FF)
    }
    LiveTag(stringResource(tag.label).uppercase(), bg, fg)
}

/** Nothing to show, or it couldn't load: one line of what's going on and, when there is one, the thing to do. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmptyNote(text: String, headline: String? = null, action: String? = null, actionFocus: FocusRequester? = null, onAction: () -> Unit = {}) {
    val theme = NuvioTheme.colors
    Box(Modifier.fillMaxSize().padding(top = 24.dp, start = 64.dp, end = 40.dp), contentAlignment = Alignment.TopStart) {
        Column(
            Modifier.clip(RoundedCornerShape(12.dp)).background(theme.BackgroundElevated).padding(horizontal = 20.dp, vertical = 16.dp).width(620.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (headline != null) LiveText(headline, size = 18.sp, weight = FontWeight.SemiBold)
            LiveText(text, size = 15.sp, color = theme.TextSecondary, maxLines = 4)
            if (action != null) {
                Spacer(Modifier.height(6.dp))
                var focused by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(50)
                Box(
                    Modifier
                        .then(if (actionFocus != null) Modifier.focusRequester(actionFocus) else Modifier)
                        .clip(shape)
                        .background(theme.Secondary)
                        .focusRing(focused, shape)
                        .onFocusChanged { focused = it.isFocused }
                        .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onAction)
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                ) { LiveText(action, size = 13.sp, weight = FontWeight.SemiBold, color = theme.OnSecondary) }
            }
        }
    }
}

internal fun whenOf(e: CalendarEntry): Long =
    calendarWhenOf(e, ZoneId.systemDefault())

@Composable
private fun cardTime(e: CalendarEntry, use24h: Boolean): String {
    val airMs = e.airMs
    return when {
        e.kind == CalendarKind.MOVIE && CalendarTag.ON_TV in e.tags && airMs != null -> formatClock(airMs, use24h)
        e.kind == CalendarKind.MOVIE -> if (CalendarTag.IN_THEATERS in e.tags) stringResource(R.string.iptv_calendar_in_theaters) else if (CalendarTag.ON_DISC in e.tags) stringResource(R.string.iptv_calendar_on_disc) else stringResource(R.string.iptv_calendar_at_home)
        airMs != null && !e.streaming -> formatClock(airMs, use24h)
        e.streaming -> stringResource(R.string.collections_editor_emoji_category_streaming)
        else -> stringResource(R.string.iptv_calendar_all_day)
    }
}

/** "In 3 h", "Tomorrow", "In 5 days", "2 days ago". */
@Composable
private fun soonText(e: CalendarEntry, now: Long, today: LocalDate): String {
    val at = whenOf(e)
    val days = ChronoUnit.DAYS.between(today, e.day)
    return when {
        at <= now && days == 0L -> stringResource(R.string.calendar_today)
        at <= now -> if (days == -1L) stringResource(R.string.calendar_yesterday) else stringResource(R.string.iptv_calendar_days_ago, -days)
        days == 0L && e.airMs != null -> ((at - now) / 3_600_000L).let { h -> if (h < 1) stringResource(R.string.iptv_calendar_in_minutes, ((at - now) / 60_000L).coerceAtLeast(1)) else stringResource(R.string.iptv_calendar_in_hours, h) }
        days == 0L -> stringResource(R.string.calendar_today)
        days == 1L -> stringResource(R.string.calendar_tomorrow)
        else -> stringResource(R.string.iptv_calendar_in_days, days)
    }
}

internal fun dayWord(context: Context, day: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, day)) {
    0L -> context.getString(R.string.calendar_today)
    1L -> context.getString(R.string.calendar_tomorrow)
    -1L -> context.getString(R.string.calendar_yesterday)
    in 2L..6L -> day.format(DateTimeFormatter.ofPattern("EEEE"))
    else -> day.format(DateTimeFormatter.ofPattern("EEE MMM d"))
}

/** Whether it has a show or movie page to open (shows TVmaze alone knows, like many news shows, don't). */
private fun hasPage(e: CalendarEntry): Boolean = !e.contentId.startsWith("tvmaze:")
