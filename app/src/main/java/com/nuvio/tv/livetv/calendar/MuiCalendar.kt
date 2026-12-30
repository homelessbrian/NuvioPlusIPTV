@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.livetv.mui.muiScreenBackground
import com.nuvio.tv.livetv.mui.muiStep
import com.nuvio.tv.livetv.mui.rememberMuiSteps
import com.nuvio.tv.livetv.mui.MuiGlowRoom
import com.nuvio.tv.livetv.mui.MuiRowScroll
import com.nuvio.tv.livetv.mui.rightEdgeFade
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material.icons.filled.CalendarViewMonth
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.MuiPill
import com.nuvio.tv.livetv.mui.muiGlowPadding
import com.nuvio.tv.livetv.mui.muiGlowRoom
import com.nuvio.tv.livetv.mui.MuiTopBarHeight
import com.nuvio.tv.livetv.mui.MuiTopRound
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.ui.formatClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import com.nuvio.tv.livetv.mui.MuiTopBarClockGap
import com.nuvio.tv.livetv.mui.MuiBarClock
import com.nuvio.tv.livetv.mui.muiPageFrame
import com.nuvio.tv.livetv.mui.MuiTopBarGap
import com.nuvio.tv.livetv.mui.muiTopBarRow

/*
 * The Calendar in the Modern look (the approved Calendar boards: Agenda, Week and Month). This file only
 * draws; CalendarScreen keeps every bit of state, every menu and every action and passes them in, so the
 * classic look is untouched. Week, Month and the Agenda (Upcoming and Recently aired) show picture cards with the
 * show's artwork; Airing today, Following and Hidden keep the plain rows (MuiCalList).
 */

/** One filter button next to the title (Shows, Movies, On my TV, Games, or Airing today's own). */
internal class MuiCalFilter(val label: String, val selected: Boolean, val icon: androidx.compose.ui.graphics.vector.ImageVector? = null, val onClick: () -> Unit)

/** One tab under the title. */
internal class MuiCalTabItem(val label: String, val selected: Boolean, val requester: FocusRequester?, val onClick: () -> Unit)

/** One line of a list: Agenda, Airing today, Following or Hidden. */
internal class MuiCalRow(
    val key: String,
    val time: String?,
    val poster: String?,
    val title: String,
    val subtitle: String?,
    val tag: String?,
    val badge: String? = null,
    val badgeRed: Boolean = false,
    /** Which title the poster is of (its id), and whether it's a "movie" or "series": for your add-ons' own poster. */
    val titleId: String? = null,
    val titleType: String = "series",
    val onOpen: () -> Unit,
    val onLong: () -> Unit,
)

internal class MuiCalSection(val label: String?, val rows: List<MuiCalRow>, val day: LocalDate? = null)

/** The Agenda / Week / Month buttons, Calendar settings, the filters and the clock; the tabs; then [body]. */
@Composable
internal fun MuiCalendarChrome(
    viewsShown: Boolean,
    view: String,
    onView: (String) -> Unit,
    filters: List<MuiCalFilter>,
    tabs: List<MuiCalTabItem>,
    clock: String,
    note: String?,
    onSettings: () -> Unit,
    viewFocus: FocusRequester,
    body: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().muiScreenBackground().muiPageFrame()) {
        Row(Modifier.muiTopBarRow(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap)) {
            if (viewsShown) {
                // The view you're on shows its name; the others are round icons until highlighted.
                listOf(
                    Triple("LIST", stringResource(R.string.calendar_view_agenda), Icons.Filled.ViewAgenda),
                    Triple("WEEK", stringResource(R.string.iptv_calendar_view_week), Icons.Filled.ViewWeek),
                    Triple("MONTH", stringResource(R.string.calendar_view_month), Icons.Filled.CalendarViewMonth),
                ).forEach { (v, text, icon) ->
                    MuiTopRound(
                        icon, text, selected = view == v, showName = view == v,
                        requester = if (view == v) viewFocus else null,
                        onClick = { onView(v) },
                    )
                }
            }
            // A filter that is on keeps its name; filters that are off are round icons.
            filters.forEach { f ->
                val icon = f.icon
                if (icon != null) MuiTopRound(icon, f.label, selected = f.selected, showName = f.selected, onClick = f.onClick)
                else MuiPill(f.label, selected = f.selected, height = MuiTopBarHeight, onClick = f.onClick)
            }
            Spacer(Modifier.weight(1f))
            // A plain round ⚙ beside the clock, like the other round buttons; its name shows while highlighted.
            MuiTopRound(Icons.Default.Settings, stringResource(R.string.mui_cal_settings), onClick = onSettings)
            MuiBarClock(clock, Modifier.padding(start = MuiTopBarClockGap - MuiTopBarGap))
        }
        Spacer(Modifier.height(10.dp))
        // The tabs are one full-width group: Up from the list always comes here (never past it to a filter above), and
        // lands on the tab you are on.
        val currentTab = tabs.firstOrNull { it.selected }?.requester
        Row(
            Modifier.fillMaxWidth().focusProperties { enter = { currentTab ?: FocusRequester.Default } }.focusGroup(),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tabs.forEach { t ->
                MuiPill(
                    text = t.label, selected = t.selected, height = 32.dp, requester = t.requester,
                    off = Mui.Raised, onClick = t.onClick,
                )
            }
            Spacer(Modifier.weight(1f))
            if (note != null) MuiText(note, size = 13, color = Mui.Dim)
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) { body() }
    }
}

/** What is on the page when there is nothing to list (still loading, nothing coming, a failed load). */
@Composable
internal fun MuiCalEmpty(text: String, headline: String? = null, action: String? = null, actionFocus: FocusRequester? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (headline != null) MuiText(headline, size = 20, strong = true)
        MuiText(text, size = 15, color = Mui.Dim, maxLines = 3, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(560.dp))
        if (action != null) {
            Spacer(Modifier.height(6.dp))
            MuiPill(action, selected = true, height = 38.dp, requester = actionFocus, onClick = onAction)
        }
    }
}

// -------------------------------------------------------------------- rows

/** "7:00 PM" for an episode or game with an air time on a channel, else null (a movie's release, a streaming show). */
internal fun muiAirTime(e: CalendarEntry, use24h: Boolean): String? =
    e.airMs?.takeIf { !e.streaming }?.let { formatClock(it, use24h) }

@Composable
internal fun muiTag(e: CalendarEntry): String = when {
    e.kind == CalendarKind.GAME -> stringResource(R.string.iptv_panel_game)
    e.guide != null -> stringResource(R.string.mui_live_tv)
    e.kind == CalendarKind.MOVIE -> stringResource(R.string.type_movie)
    else -> stringResource(R.string.iptv_fix_match_show)
}.uppercase()

@Composable
internal fun muiSubtitle(e: CalendarEntry): String? = when (e.kind) {
    CalendarKind.GAME -> listOfNotNull(e.league, e.guide?.channelName ?: e.network).joinToString(" · ")
    CalendarKind.MOVIE -> listOfNotNull(e.note, e.guide?.channelName ?: e.network).joinToString(" · ")
    else -> listOfNotNull(e.episodeCode, e.guide?.channelName ?: e.network).joinToString(" · ")
}.ifBlank { null }

@Composable
internal fun muiRow(e: CalendarEntry, st: CalendarLiveStatus, use24h: Boolean, onOpen: () -> Unit, onLong: () -> Unit): MuiCalRow {
    val badge = when {
        st.recording || st.series -> stringResource(R.string.iptv_gear_recording)
        st.reminder -> stringResource(R.string.iptv_guide_reminder_set)
        else -> null
    }
    return MuiCalRow(
        key = e.key,
        time = muiAirTime(e, use24h),
        poster = if (e.kind == CalendarKind.GAME || e.spoiler) null else e.poster,
        title = if (e.spoiler) e.title else if (e.kind == CalendarKind.GAME && e.teams.size == 2) e.teams.joinToString(" – ") { it.name } else e.title,
        subtitle = muiSubtitle(e),
        tag = muiTag(e),
        badge = badge,
        badgeRed = st.recording || st.series,
        titleId = e.contentId.takeIf { e.kind != CalendarKind.GAME },
        titleType = e.type,
        onOpen = onOpen,
        onLong = onLong,
    )
}

/**
 * A title's poster by the rest of the app's rule (your poster provider, else the highest add-on that has it), looked up
 * while the row is on screen; its own ([own]) until then, or when there's no other.
 */
@Composable
private fun calendarPoster(own: String?, id: String?, type: String): String? {
    if (own == null || id == null || !(id.startsWith("tt") || id.startsWith("tmdb:"))) return own
    val context = androidx.compose.ui.platform.LocalContext.current
    val resolver = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java).posterResolver()
    }
    val found by androidx.compose.runtime.produceState<Pair<String, String?>?>(null, own, id, type) {
        value = own to resolver.posterInOrder(own, id, null, type)
    }
    return found?.takeIf { it.first == own }?.second ?: own
}

@Composable
private fun MuiCalRowView(row: MuiCalRow, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    MuiFocusBox(modifier.fillMaxWidth(), shape = shape, scale = 1f, onClick = row.onOpen, onLong = row.onLong) { focused ->
        Row(
            Modifier.fillMaxWidth().height(72.dp).clip(shape).background(if (focused) Mui.Focus else Mui.Card).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (row.time != null) MuiText(row.time, size = 14, color = Mui.Text.copy(alpha = 0.85f), modifier = Modifier.width(72.dp))
            Box(Modifier.size(width = 40.dp, height = 56.dp).clip(RoundedCornerShape(6.dp)).background(Mui.Raised)) {
                val poster = calendarPoster(row.poster, row.titleId, row.titleType)
                if (poster != null) AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                MuiText(row.title, size = 16, strong = true)
                if (row.subtitle != null) MuiText(row.subtitle, size = 13, color = Mui.Dim)
            }
            if (row.tag != null) {
                Box(Modifier.clip(RoundedCornerShape(5.dp)).background(Mui.Raised).padding(horizontal = 7.dp, vertical = 3.dp)) {
                    MuiText(row.tag, size = 11, strong = true)
                }
            }
            if (row.badge != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (row.badgeRed) Box(Modifier.size(9.dp).clip(CircleShape).background(Mui.Live))
                    else Icon(Icons.Default.NotificationsActive, null, tint = Mui.Text.copy(alpha = 0.85f), modifier = Modifier.size(15.dp))
                    MuiText(row.badge, size = 13, color = Mui.Text.copy(alpha = 0.85f))
                }
            }
        }
    }
}

/** The rows grouped under small headings. The first row takes [firstFocus]; [restore] puts the list back where it was. */
@Composable
internal fun MuiCalList(
    sections: List<MuiCalSection>,
    firstFocus: FocusRequester,
    reset: Int,
    restore: String?,
    listState: LazyListState = rememberLazyListState(
        initialFirstVisibleItemIndex = remember {
            var at = 0
            var found = -1
            sections.forEach { s ->
                if (s.label != null) at++
                s.rows.forEach { r -> if (found < 0 && r.key == restore) found = at; at++ }
            }
            (found - 2).coerceAtLeast(0)
        }
    ),
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        runCatching { listState.scrollToItem(0) }
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    var firstSeen = false
    LazyColumn(
        modifier.fillMaxSize().muiGlowRoom(),
        state = listState,
        contentPadding = muiGlowPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        sections.forEach { s ->
            if (s.label != null) {
                item(key = "head|" + s.label + "|" + s.day) {
                    MuiText(s.label, size = 12, strong = true, color = Mui.Dim, modifier = Modifier.padding(top = 6.dp, start = 2.dp))
                }
            }
            s.rows.forEach { r ->
                val first = !firstSeen
                firstSeen = true
                item(key = r.key) {
                    MuiCalRowView(
                        r,
                        (if (first) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus(r.key),
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------------- artwork

/** The show's title logo (Cinemeta's, by IMDb id), or null. A logo that fails to load just isn't drawn. */
internal fun muiTitleLogo(e: CalendarEntry): String? =
    if (e.kind == CalendarKind.GAME) null
    else e.contentId.substringBefore(':').takeIf { it.startsWith("tt") }?.let { "https://images.metahub.space/logo/medium/$it/img" }

/** A card's landscape picture: the episode's still, else the show's backdrop, else its poster. Spoilers never show the still. */
internal fun muiCardArt(e: CalendarEntry): String? = when {
    e.kind == CalendarKind.GAME -> null
    e.spoiler -> e.background ?: e.poster
    else -> e.episodeImage ?: e.background ?: e.poster
}

/** One height for the banner on the Week and the Agenda, so it never changes size between them. */
private val MUI_CAL_BANNER_H = 214.dp

/** The big picture behind a banner: the show's backdrop first. */
internal fun muiBackdrop(e: CalendarEntry): String? = when {
    e.kind == CalendarKind.GAME -> null
    else -> e.background ?: (if (e.spoiler) null else e.episodeImage) ?: e.poster
}

/** On now: a live game, or one of your channels showing it right now. */
internal fun muiOnNow(e: CalendarEntry, now: Long): Boolean {
    val g = e.guide
    return e.live || (g != null && g.startMs <= now && now < g.stopMs)
}

/** "Today", "Tomorrow", "Yesterday", else "Sat 19". */
internal fun muiDayShort(context: android.content.Context, day: LocalDate, today: LocalDate): String =
    if (kotlin.math.abs(ChronoUnit.DAYS.between(today, day)) <= 1L) dayWord(context, day, today)
    else day.format(DateTimeFormatter.ofPattern("EEE d"))

/** The line under a card's title: episode number and name, the league and score, a movie's other release; plus the channel when it has no logo. */
internal fun muiCardLine(e: CalendarEntry): String? {
    val base = when (e.kind) {
        CalendarKind.GAME -> listOfNotNull(e.score, e.league)
        CalendarKind.MOVIE -> listOfNotNull(e.note)
        else -> listOfNotNull(e.episodeCode, e.episodeTitle?.takeIf { !e.spoiler && it.isNotBlank() })
    }
    val channel = if (e.guide?.channelLogo != null) null else e.guide?.channelName ?: e.network
    return (base + listOfNotNull(channel)).joinToString(" · ").ifBlank { null }
}

internal fun muiCardTitle(e: CalendarEntry): String =
    if (!e.spoiler && e.kind == CalendarKind.GAME && e.teams.size == 2) e.teams.joinToString(" vs ") { it.abbr ?: it.name } else e.title

/** The picture of an entry: its still or backdrop with the title logo on top ([logoWidth] 0: no logo); games show both teams. */
@Composable
internal fun MuiCalArt(e: CalendarEntry, modifier: Modifier, logoWidth: androidx.compose.ui.unit.Dp, image: String? = muiCardArt(e)) {
    Box(modifier.background(Mui.Raised), contentAlignment = Alignment.Center) {
        if (e.kind == CalendarKind.GAME) {
            MuiCalGameArt(e, tiny = logoWidth <= 0.dp)
        } else {
            if (image != null) AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            val logo = muiTitleLogo(e)
            if (logo != null && logoWidth > 0.dp) {
                var failed by remember(logo) { mutableStateOf(false) }
                if (!failed) {
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f), androidx.compose.ui.graphics.Color.Transparent))))
                    AsyncImage(
                        model = logo, contentDescription = null, contentScale = ContentScale.Fit,
                        onError = { failed = true },
                        modifier = Modifier.width(logoWidth).height(logoWidth * 0.42f),
                    )
                }
            }
        }
    }
}

/** A game in the design picked in Sports settings, as on the Sports pages. [tiny]: too small for the names and the score. */
@Composable
private fun MuiCalGameArt(e: CalendarEntry, tiny: Boolean) {
    val style = com.nuvio.tv.livetv.mui.CardStyles.current
    if (e.teams.size != 2) {
        // A race, a tournament, a fight card: the event's own card.
        val context = androidx.compose.ui.platform.LocalContext.current
        val event = remember(e.eventId) {
            runCatching {
                e.eventId?.let { dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java).sportsRepository().eventById(it) }
            }.getOrNull()
        }
        val league = event?.let { com.nuvio.tv.livetv.sports.SportsCatalog.league(it.leagueId) }
        if (event != null && event.sides.size != 2 && !tiny) {
            val color = com.nuvio.tv.livetv.mui.officialLeagueColor(league)
            val icon = androidx.compose.ui.graphics.vector.rememberVectorPainter(com.nuvio.tv.livetv.mui.sportVector(league?.sport ?: com.nuvio.tv.livetv.sports.Sport.OTHER))
            // Never the running order here: the Calendar doesn't show it anywhere else.
            val facts = remember(event, context) { com.nuvio.tv.livetv.mui.faceFacts(context, event, league, event.sides, hideScores = true) }
            com.nuvio.tv.livetv.mui.MuiCardFace(style, facts, color, color, icon, Modifier.fillMaxSize(), crest = null)
        } else if (e.poster != null) AsyncImage(model = e.poster, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(0.62f))
        return
    }
    fun color(i: Int) = e.teams[i].color?.let { androidx.compose.ui.graphics.Color(it) } ?: androidx.compose.ui.graphics.Color(0xFF3A4150)
    val crest: @Composable (Int, androidx.compose.ui.unit.Dp) -> Unit = { i, size ->
        val t = e.teams[i]
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            if (t.logo != null) AsyncImage(model = t.logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            else MuiText(t.abbr ?: t.name.take(3), size = if (tiny) 7 else 13, strong = true)
        }
    }
    if (tiny) { com.nuvio.tv.livetv.mui.MuiTinyFace(style, color(0), color(1), Modifier.fillMaxSize(), crest); return }
    val facts = remember(e.teams) {
        val a = e.teams[0].score
        val b = e.teams[1].score
        com.nuvio.tv.livetv.mui.FaceFacts(
            e.teams.map { com.nuvio.tv.livetv.mui.FaceName(it.name, it.abbr ?: it.name.take(3).uppercase()) },
            if (a != null && b != null) a to b else null
        )
    }
    com.nuvio.tv.livetv.mui.MuiCardFace(style, facts, color(0), color(1), null, Modifier.fillMaxSize(), crest)
}

/** A small dark label on a picture (the time, the day). [on]: in the accent colour. */
@Composable
private fun MuiArtPill(text: String, modifier: Modifier = Modifier, on: Boolean = false, live: Boolean = false) {
    Box(
        modifier.clip(RoundedCornerShape(6.dp))
            .background(if (live) Mui.Live else if (on) Mui.accent else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.78f))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) { MuiText(text, size = 11, strong = true, color = if (on && !live) Mui.onAccent else Mui.Text) }
}

/** The marks in a picture's top-right corner: LIVE, watched, recording, reminder. */
@Composable
private fun MuiArtMarks(e: CalendarEntry, st: CalendarLiveStatus, now: Long, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (muiOnNow(e, now)) MuiArtPill(stringResource(R.string.home_hero_live), live = true)
        if (st.recording || st.series) Box(Modifier.size(18.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(Mui.Live))
        } else if (st.reminder) Box(Modifier.size(18.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.NotificationsActive, null, tint = Mui.Text, modifier = Modifier.size(11.dp))
        }
        if (e.watched) Box(Modifier.size(18.dp).clip(CircleShape).background(Mui.accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Check, null, tint = Mui.onAccent, modifier = Modifier.size(12.dp))
        }
    }
}

/** The channel's logo on a dark chip (nothing when the channel has no logo: the line under the title names it). */
@Composable
private fun MuiChannelChip(e: CalendarEntry, modifier: Modifier, height: androidx.compose.ui.unit.Dp = 13.dp) {
    val logo = e.guide?.channelLogo ?: return
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.78f)).padding(horizontal = 6.dp, vertical = 3.dp)) {
        AsyncImage(model = logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.height(height).width(height * 3.4f))
    }
}

/** A picture card: the art with its pill and marks, the title and one line under it. */
@Composable
private fun MuiCalCard(
    e: CalendarEntry,
    st: CalendarLiveStatus,
    pill: String?,
    pillOn: Boolean,
    now: Long,
    modifier: Modifier,
    logoWidth: androidx.compose.ui.unit.Dp,
    titleSize: Int,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
    onLong: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    MuiFocusBox(
        modifier, shape = shape, scale = 1f, glow = true,
        onFocusChange = { if (it) onFocused() }, onClick = onOpen, onLong = onLong,
    ) { focused ->
        Column(
            Modifier.fillMaxWidth().clip(shape).background(if (focused) Mui.Focus else Mui.Card).padding(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(9.dp))) {
                MuiCalArt(e, Modifier.fillMaxSize(), logoWidth)
                if (pill != null) MuiArtPill(pill, Modifier.align(Alignment.TopStart).padding(6.dp), on = pillOn)
                MuiArtMarks(e, st, now, Modifier.align(Alignment.TopEnd).padding(6.dp))
                MuiChannelChip(e, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }
            Column(Modifier.padding(horizontal = 3.dp).padding(bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MuiText(muiCardTitle(e), size = titleSize, strong = true, marquee = focused)
                val line = if (st.recording || st.series) stringResource(R.string.iptv_gear_recording) else muiCardLine(e)
                if (line != null) MuiText(line, size = titleSize - 2, color = if (st.recording || st.series) Mui.Live else Mui.Dim, marquee = focused)
            }
        }
    }
}

/**
 * The banner at the top of the Week and the Agenda: the highlighted entry's backdrop, title logo, when and where, and
 * what it is about, with Details (OK on the card) and Options (holding OK on the card).
 */
@Composable
private fun MuiCalBanner(
    e: CalendarEntry,
    st: CalendarLiveStatus,
    label: String,
    use24h: Boolean,
    now: Long,
    modifier: Modifier,
    /** Lines of the description (0: none). */
    aboutLines: Int,
    onOpen: () -> Unit,
    onOptions: () -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val shape = RoundedCornerShape(18.dp)
    Box(modifier.fillMaxWidth().clip(shape).background(Mui.Card)) {
        val art = muiBackdrop(e)
        if (e.kind == CalendarKind.GAME) {
            MuiCalArt(e, Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.55f), 150.dp)
        } else if (art != null) {
            AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.72f))
        }
        Box(
            Modifier.fillMaxSize().background(
                startToEndGradient(
                    0f to Mui.Card, 0.36f to Mui.Card.copy(alpha = 0.9f), 0.62f to Mui.Card.copy(alpha = 0.35f), 1f to Mui.Card.copy(alpha = 0.05f)
                )
            )
        )
        Column(
            Modifier.fillMaxHeight().fillMaxWidth(0.58f).padding(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            MuiText(label, size = 12, strong = true, color = Mui.accent)
            val logo = muiTitleLogo(e)
            var failed by remember(logo) { mutableStateOf(false) }
            if (logo != null && !failed) {
                AsyncImage(
                    model = logo, contentDescription = e.title, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
                    onError = { failed = true },
                    modifier = Modifier.height(38.dp).width(220.dp),
                )
            } else {
                MuiText(muiCardTitle(e), size = 22, strong = true)
            }
            val name = when {
                e.spoiler -> null
                e.kind == CalendarKind.GAME -> e.teams.takeIf { it.size == 2 }?.joinToString(" vs ") { it.name } ?: e.score
                else -> e.episodeTitle
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (muiOnNow(e, now)) MuiArtPill(stringResource(R.string.home_hero_live), live = true)
                val time = muiAirTime(e, use24h)
                MuiText(listOfNotNull(dayWord(context, e.day, today), time).joinToString(" · "), size = 13, strong = true)
                val code = if (e.kind == CalendarKind.EPISODE) e.episodeCode else if (e.kind == CalendarKind.GAME) e.league else e.note
                if (code != null) MuiText("·  $code", size = 13, color = Mui.Text.copy(alpha = 0.8f))
                val logoCh = e.guide?.channelLogo
                if (logoCh != null) AsyncImage(model = logoCh, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.height(16.dp).width(48.dp))
                val chName = e.guide?.channelName ?: e.network
                if (chName != null) MuiText(chName, size = 13, color = Mui.Text.copy(alpha = 0.8f))
            }
            if (!name.isNullOrBlank()) MuiText(name, size = 15, strong = true)
            // The description takes only the room that's left, so the buttons below are never pushed off, and shows only
            // whole lines (a line half hidden behind the buttons looked broken). A longer one scrolls up slowly, as in the
            // classic look.
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                val lineH = with(androidx.compose.ui.platform.LocalDensity.current) { (12.sp * 1.3f).toDp() }
                val fit = (maxHeight / lineH).toInt().coerceAtMost(aboutLines)
                val about = e.description
                if (fit > 0 && !e.spoiler && !about.isNullOrBlank()) com.nuvio.tv.livetv.ui.ScrollingDescription(
                    about, size = 12.sp, color = Mui.Text.copy(alpha = 0.75f), maxLines = fit,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MuiPill(stringResource(R.string.tmdb_details_title), selected = false, height = 34.dp, off = Mui.Raised, onClick = onOpen)
                MuiPill(
                    if (st.recording || st.series) stringResource(R.string.iptv_gear_recording)
                    else if (st.reminder) stringResource(R.string.iptv_guide_reminder_set)
                    else stringResource(R.string.mpb_more),
                    selected = false, height = 34.dp, off = Mui.Raised, onClick = onOptions,
                )
            }
        }
    }
}

// -------------------------------------------------------------------- agenda

private class MuiCalRail(val label: String, val entries: List<CalendarEntry>)

/**
 * The Agenda: a banner for the highlighted show, then rows of picture cards. Upcoming: Coming up (the next 7 days),
 * Later, and Recently aired. Recently aired: This week and Earlier.
 */
@Composable
internal fun MuiAgenda(
    entries: List<CalendarEntry>,
    recent: List<CalendarEntry>,
    newestFirst: Boolean,
    use24h: Boolean,
    firstFocus: FocusRequester,
    reset: Int,
    restore: String?,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val now = System.currentTimeMillis()
    val comingUp = stringResource(R.string.mui_rec_coming_up)
    val later = stringResource(R.string.mpb_later)
    val recentlyAired = stringResource(R.string.iptv_calendar_recently_aired)
    val thisWeek = stringResource(R.string.iptv_calendar_this_week)
    val earlier = stringResource(R.string.mpb_earlier)
    val rails = remember(entries, recent, newestFirst) {
        if (newestFirst) {
            val all = entries.distinctBy { it.key }.sortedByDescending { whenOf(it) }
            listOf(
                MuiCalRail(thisWeek, all.filter { !it.day.isBefore(today.minusDays(6)) }),
                MuiCalRail(earlier, all.filter { it.day.isBefore(today.minusDays(6)) }),
            )
        } else {
            val all = entries.distinctBy { it.key }.sortedBy { whenOf(it) }
            listOf(
                MuiCalRail(comingUp, all.filter { !it.day.isAfter(today.plusDays(6)) }),
                MuiCalRail(later, all.filter { it.day.isAfter(today.plusDays(6)) }),
                MuiCalRail(recentlyAired, recent.distinctBy { it.key }.sortedByDescending { whenOf(it) }),
            )
        }.filter { it.entries.isNotEmpty() }
    }
    val restoredAt = remember {
        rails.withIndex().firstNotNullOfOrNull { (r, rail) -> rail.entries.indexOfFirst { it.key == restore }.takeIf { it >= 0 }?.let { r to it } }
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = restoredAt?.first ?: 0)
    val rowStates = remember(rails.size) { List(rails.size) { r -> LazyListState(restoredAt?.takeIf { it.first == r }?.second ?: 0) } }
    var shownKey by rememberSaveable { mutableStateOf(restore) }
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        runCatching { listState.scrollToItem(0) }
        rowStates.forEach { runCatching { it.scrollToItem(0) } }
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    val first = rails.firstOrNull()?.entries?.firstOrNull()
    val shown = rails.firstNotNullOfOrNull { r -> r.entries.firstOrNull { it.key == shownKey } } ?: first
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (shown != null) {
            val day = dayWord(context, shown.day, today).uppercase()
            MuiCalBanner(
                shown, status(shown),
                if (shown.key == first?.key && !newestFirst) stringResource(R.string.mpb_up_next).uppercase() + " · " + day else day,
                use24h, now, Modifier.height(MUI_CAL_BANNER_H), aboutLines = 2,
                onOpen = { onOpen(shown) }, onOptions = { onOptions(shown) },
            )
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().muiGlowRoom().rightEdgeFade(),
            state = listState,
            contentPadding = muiGlowPadding(bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            rails.forEachIndexed { r, rail ->
                item(key = "rail|" + rail.label) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MuiText(rail.label, size = 16, strong = true, modifier = Modifier.padding(start = 2.dp))
                        MuiRowScroll(MuiGlowRoom) {
                            LazyRow(
                                Modifier.fillMaxWidth().muiGlowRoom().keepFocusIn(right = true),
                                state = rowStates[r],
                                contentPadding = muiGlowPadding(end = 40.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(rail.entries, key = { _, e -> e.key }) { i, e ->
                                    val home = r == 0 && i == 0
                                    MuiCalCard(
                                        e, status(e),
                                        pill = listOfNotNull(muiDayShort(context, e.day, today), muiAirTime(e, use24h)).joinToString(" · ").uppercase(),
                                        pillOn = !newestFirst && r == 0 && i == 0,
                                        now = now,
                                        modifier = (if (home) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus(e.key).width(226.dp),
                                        logoWidth = 140.dp, titleSize = 14,
                                        onFocused = { shownKey = e.key },
                                        onOpen = { onOpen(e) }, onLong = { onOptions(e) },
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

// -------------------------------------------------------------------- week

@Composable
internal fun MuiWeek(
    entries: List<CalendarEntry>,
    use24h: Boolean,
    firstFocus: FocusRequester,
    reset: Int,
    restore: String?,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val now = System.currentTimeMillis()
    val locale = remember { java.util.Locale.getDefault() }
    val firstDow = remember { java.time.temporal.WeekFields.of(locale).firstDayOfWeek }
    fun weekOf(day: LocalDate) = day.with(java.time.temporal.TemporalAdjusters.previousOrSame(firstDow))
    val thisWeek = weekOf(today)
    val restored = remember { restore?.let { k -> entries.firstOrNull { it.key == k } } }
    var start by rememberSaveable { mutableStateOf(restored?.let { weekOf(it.day) } ?: thisWeek) }
    val byDay = rememberCalendarWeekDays(entries, start)
    val columnStates = remember {
        List(7) { d ->
            val at = restored?.takeIf { weekOf(it.day) == start && ChronoUnit.DAYS.between(start, it.day).toInt() == d }
                ?.let { r -> byDay[r.day].orEmpty().indexOfFirst { it.key == r.key } }
            LazyListState((at ?: 0).coerceAtLeast(0))
        }
    }
    val prevFocus = remember { FocusRequester() }
    var shownKey by rememberSaveable { mutableStateOf(restore) }
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        start = thisWeek
        columnStates.forEach { runCatching { it.scrollToItem(0) } }
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    val end = start.plusDays(6)
    val range = if (start.month == end.month) "${start.dayOfMonth} – ${end.dayOfMonth} ${end.format(DateTimeFormatter.ofPattern("MMMM", locale))}"
        else start.format(DateTimeFormatter.ofPattern("d MMM", locale)) + " – " + end.format(DateTimeFormatter.ofPattern("d MMM", locale))
    // The banner: the highlighted card, else the next thing this week (or the first), else the next thing at all.
    val weekList = (0 until 7).flatMap { byDay[start.plusDays(it.toLong())].orEmpty() }
    val nextUp = remember(entries, now / 60_000L) { entries.filter { whenOf(it) >= now - 3 * 3_600_000L }.minByOrNull { whenOf(it) } }
    val shown = entries.firstOrNull { it.key == shownKey }
        ?: weekList.firstOrNull { !it.day.isBefore(today) } ?: weekList.firstOrNull() ?: nextUp
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (shown != null) {
            MuiCalBanner(
                shown, status(shown), dayWord(context, shown.day, today).uppercase(), use24h, now, Modifier.height(MUI_CAL_BANNER_H), aboutLines = 2,
                onOpen = { onOpen(shown) }, onOptions = { onOptions(shown) },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MuiNavButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, Modifier.focusRequester(prevFocus)) { start = start.minusWeeks(1) }
            MuiText(range, size = 17, strong = true)
            MuiNavButton(Icons.AutoMirrored.Filled.KeyboardArrowRight) { start = start.plusWeeks(1) }
            if (start != thisWeek) {
                MuiPill(stringResource(R.string.iptv_calendar_this_week), selected = false, height = 32.dp, onClick = { runCatching { prevFocus.requestFocus() }; start = thisWeek })
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (d in 0 until 7) {
                val day = start.plusDays(d.toLong())
                val list = byDay[day].orEmpty()
                val isToday = day == today
                val shape = RoundedCornerShape(14.dp)
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(shape)
                        .background(if (isToday) Mui.accent.copy(alpha = 0.10f) else Mui.Card)
                        .then(if (isToday) Modifier.border(1.dp, Mui.accent, shape) else Modifier)
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MuiText(
                            if (isToday) stringResource(R.string.calendar_today).uppercase() else day.format(DateTimeFormatter.ofPattern("EEE", locale)).uppercase(),
                            size = 12, strong = true, color = if (isToday) Mui.accent else Mui.Dim,
                        )
                        MuiText(day.dayOfMonth.toString(), size = 18, strong = true, color = if (isToday) Mui.accent else Mui.Text)
                    }
                    if (list.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.dp, Mui.Line, RoundedCornerShape(10.dp)).padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            MuiText(stringResource(R.string.calendar_day_empty), size = 12, color = Mui.Dim, maxLines = 2)
                            // Today with nothing on: what's next.
                            if (isToday && nextUp != null && nextUp.day.isAfter(today)) {
                                MuiText(
                                    stringResource(R.string.mpb_up_next) + ": " + muiCardTitle(nextUp) + " · " + dayWord(context, nextUp.day, today),
                                    size = 12, color = Mui.Text.copy(alpha = 0.8f), maxLines = 4,
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize().muiGlowRoom(6.dp).keepFocusIn(down = true),
                            state = columnStates[d],
                            contentPadding = muiGlowPadding(bottom = 30.dp, room = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(list, key = { _, e -> e.key }) { i, e ->
                                val home = i == 0 && (isToday || (start != thisWeek && d == 0))
                                MuiCalCard(
                                    e, status(e),
                                    pill = muiAirTime(e, use24h), pillOn = false, now = now,
                                    modifier = (if (home) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus(e.key).fillMaxWidth(),
                                    logoWidth = 96.dp, titleSize = 13,
                                    onFocused = { shownKey = e.key },
                                    onOpen = { onOpen(e) }, onLong = { onOptions(e) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MuiNavButton(icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    MuiFocusBox(modifier, shape = CircleShape, scale = 1f, onClick = onClick) { focused ->
        Box(Modifier.size(34.dp).clip(CircleShape).background(if (focused) Mui.Focus else Mui.Raised), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Mui.Text, modifier = Modifier.size(18.dp))
        }
    }
}

// -------------------------------------------------------------------- month

@Composable
internal fun MuiMonth(
    entries: List<CalendarEntry>,
    use24h: Boolean,
    firstFocus: FocusRequester,
    reset: Int,
    restore: String?,
    status: (CalendarEntry) -> CalendarLiveStatus,
    /** OK on a day: its entries (the page shows them in a drawer). */
    onDay: (LocalDate, List<CalendarEntry>) -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val now = System.currentTimeMillis()
    val locale = remember { java.util.Locale.getDefault() }
    val firstDow = remember(locale) { java.time.temporal.WeekFields.of(locale).firstDayOfWeek }
    val restoredDay = remember {
        restore?.let { k ->
            entries.firstOrNull { it.key == k }?.day
                ?: k.takeIf { it.startsWith("day|") }?.let { runCatching { LocalDate.parse(it.removePrefix("day|")) }.getOrNull() }
        }
    }
    var shown by rememberSaveable { mutableStateOf(restoredDay?.let { YearMonth.from(it) } ?: YearMonth.now()) }
    var picked by rememberSaveable { mutableStateOf((restoredDay ?: today).toString()) }
    val pickedDay = runCatching { LocalDate.parse(picked) }.getOrNull() ?: today
    val prevFocus = remember { FocusRequester() }
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        shown = YearMonth.now()
        picked = today.toString()
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    val byDay = remember(entries) {
        entries.distinctBy { it.key }.groupBy { it.day }.mapValues { (_, l) -> l.sortedWith(compareBy<CalendarEntry> { it.kind == CalendarKind.GAME }.thenBy { whenOf(it) }) }
    }
    val firstDay = shown.atDay(1)
    val start = firstDay.minusDays(((firstDay.dayOfWeek.value - firstDow.value + 7) % 7).toLong())
    val weeks = ((ChronoUnit.DAYS.between(start, firstDay) + shown.lengthOfMonth() + 6) / 7).toInt().coerceIn(4, 6)
    val perCell = if (weeks >= 6) 2 else 3
    // Up from the last days of the week goes to the month's ‹ › buttons, not past them to the tabs.
    val steps = rememberMuiSteps()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.muiStep(steps, 0), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MuiNavButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, Modifier.focusRequester(prevFocus)) { shown = shown.minusMonths(1) }
                MuiText(shown.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale)), size = 17, strong = true)
                MuiNavButton(Icons.AutoMirrored.Filled.KeyboardArrowRight) { shown = shown.plusMonths(1) }
                if (shown != YearMonth.now()) {
                    MuiPill(stringResource(R.string.calendar_today), selected = false, height = 32.dp, onClick = { runCatching { prevFocus.requestFocus() }; shown = YearMonth.now() })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in 0 until 7) {
                    MuiText(
                        firstDow.plus(d.toLong()).getDisplayName(java.time.format.TextStyle.SHORT, locale).uppercase(locale),
                        size = 12, strong = true, color = Mui.Dim, modifier = Modifier.weight(1f).padding(start = 6.dp),
                    )
                }
            }
            Column(Modifier.muiStep(steps, 1, free = true).weight(1f).fillMaxWidth().keepFocusIn(down = true), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (w in 0 until weeks) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (d in 0 until 7) {
                            val day = start.plusDays((w * 7 + d).toLong())
                            val inMonth = YearMonth.from(day) == shown
                            val list = byDay[day].orEmpty()
                            val isToday = day == today
                            val shape = RoundedCornerShape(10.dp)
                            MuiFocusBox(
                                (if (isToday && inMonth) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus("day|$day").weight(1f).fillMaxHeight(),
                                shape = shape, scale = 1f,
                                onFocusChange = { if (it) picked = day.toString() },
                                onClick = { if (list.isNotEmpty()) onDay(day, list) },
                            ) { focused ->
                                Column(
                                    Modifier.fillMaxSize().clip(shape)
                                        .background(
                                            when {
                                                focused -> Mui.Focus
                                                isToday -> Mui.accent.copy(alpha = 0.10f)
                                                inMonth -> Mui.Card
                                                else -> Mui.Card.copy(alpha = 0.5f)
                                            }
                                        )
                                        .then(if (isToday) Modifier.border(1.dp, Mui.accent, shape) else Modifier)
                                        .padding(horizontal = 7.dp, vertical = 6.dp)
                                        // Days gone by fade back.
                                        .alpha(if (day.isBefore(today) && !focused) 0.55f else 1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    MuiText(
                                        if (isToday) day.dayOfMonth.toString() + " · " + stringResource(R.string.calendar_today).uppercase() else day.dayOfMonth.toString(),
                                        size = 13, strong = true,
                                        color = if (isToday) Mui.accent else if (inMonth) Mui.Text else Mui.Dim,
                                    )
                                    list.take(perCell).forEach { e ->
                                        val st = status(e)
                                        val t = muiAirTime(e, use24h)?.substringBefore(' ')
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            MuiCalArt(e, Modifier.size(width = 32.dp, height = 18.dp).clip(RoundedCornerShape(4.dp)), 0.dp)
                                            MuiText(
                                                (if (t != null) "$t " else "") + muiCardTitle(e),
                                                size = 11, color = if (st.recording || st.series) Mui.Live else Mui.Text.copy(alpha = 0.9f),
                                            )
                                        }
                                    }
                                    if (list.size > perCell) MuiText("+" + (list.size - perCell), size = 11, color = Mui.Dim)
                                }
                            }
                        }
                    }
                }
            }
        }
        MuiMonthDayPanel(pickedDay, byDay[pickedDay].orEmpty(), entries, today, now, use24h, status, context, locale)
    }
}

/** The right-hand panel of the Month: the highlighted day's shows (the first one big), then what's coming after it. */
@Composable
private fun MuiMonthDayPanel(
    day: LocalDate,
    list: List<CalendarEntry>,
    all: List<CalendarEntry>,
    today: LocalDate,
    now: Long,
    use24h: Boolean,
    status: (CalendarEntry) -> CalendarLiveStatus,
    context: android.content.Context,
    locale: java.util.Locale,
) {
    Column(
        Modifier.width(320.dp).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(Mui.Card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MuiText(
                if (day == today) stringResource(R.string.calendar_today).uppercase() else day.format(DateTimeFormatter.ofPattern("EEEE", locale)).uppercase(locale),
                size = 12, strong = true, color = if (day == today) Mui.accent else Mui.Dim,
            )
            MuiText(day.format(DateTimeFormatter.ofPattern("d MMMM", locale)), size = 20, strong = true)
        }
        val top = list.firstOrNull()
        if (top == null) {
            MuiText(stringResource(R.string.calendar_day_empty), size = 13, color = Mui.Dim)
        } else {
            val st = status(top)
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))) {
                MuiCalArt(top, Modifier.fillMaxSize(), 150.dp, image = muiBackdrop(top))
                MuiArtMarks(top, st, now, Modifier.align(Alignment.TopEnd).padding(8.dp))
                val t = muiAirTime(top, use24h)
                if (t != null) MuiArtPill(t, Modifier.align(Alignment.TopStart).padding(8.dp))
                MuiChannelChip(top, Modifier.align(Alignment.BottomEnd).padding(8.dp), 14.dp)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MuiText(muiCardTitle(top), size = 15, strong = true)
                val line = muiCardLine(top)
                if (line != null) MuiText(line, size = 12, color = Mui.Dim, maxLines = 2)
            }
            list.drop(1).take(3).forEach { e -> MuiPanelRow(e, muiAirTime(e, use24h), status(e)) }
        }
        // What's next after this day, so a quiet day still tells you something.
        val next = remember(all, day) { all.distinctBy { it.key }.filter { it.day.isAfter(day) }.sortedBy { whenOf(it) }.take(if (top == null) 4 else 2) }
        if (next.isNotEmpty()) {
            MuiText(stringResource(R.string.mui_rec_coming_up).uppercase(), size = 11, strong = true, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
            next.forEach { e -> MuiPanelRow(e, listOfNotNull(muiDayShort(context, e.day, today), muiAirTime(e, use24h)).joinToString(" · "), status(e)) }
        }
    }
}

@Composable
private fun MuiPanelRow(e: CalendarEntry, time: String?, st: CalendarLiveStatus) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Mui.Raised).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(width = 34.dp, height = 50.dp).clip(RoundedCornerShape(6.dp))) {
            MuiCalArt(e, Modifier.fillMaxSize(), 0.dp, image = calendarPoster(e.poster, e.contentId.takeIf { e.kind != CalendarKind.GAME }, e.type) ?: if (e.spoiler) e.background else muiCardArt(e))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MuiText(muiCardTitle(e), size = 13, strong = true)
            val line = listOfNotNull(time, if (st.recording || st.series) null else e.guide?.channelName ?: e.network).joinToString(" · ")
            if (line.isNotBlank()) MuiText(line, size = 11, color = if (st.recording || st.series) Mui.Live else Mui.Dim)
        }
    }
}
