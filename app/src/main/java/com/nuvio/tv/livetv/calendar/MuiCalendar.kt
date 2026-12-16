@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.livetv.mui.muiScreenBackground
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
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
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
 * classic look is untouched. Recently aired, Airing today, Following and Hidden (which the boards leave
 * out) keep a small row of tabs under the title and use the same rows as the Agenda.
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
        onOpen = onOpen,
        onLong = onLong,
    )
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
                if (row.poster != null) AsyncImage(model = row.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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

// -------------------------------------------------------------------- agenda

/** The Agenda: a strip of days, then everything by day. OK on a day jumps to it. */
@Composable
internal fun MuiAgenda(
    entries: List<CalendarEntry>,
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
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val today = LocalDate.now()
    val tonight = stringResource(R.string.mui_cal_tonight)
    val byDay = remember(entries) { entries.distinctBy { it.key }.groupBy { it.day } }
    val days = remember(byDay, newestFirst) { if (newestFirst) byDay.keys.sortedDescending() else byDay.keys.sorted() }
    val sections = days.map { day ->
        val list = byDay[day].orEmpty().sortedBy { whenOf(it) }
        MuiCalSection(
            label = (if (day == today && !newestFirst) tonight else dayWord(context, day, today)).uppercase(),
            rows = list.map { e -> muiRow(e, status(e), use24h, onOpen = { onOpen(e) }, onLong = { onOptions(e) }) },
            day = day,
        )
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = remember {
            var at = 0
            var found = -1
            sections.forEach { s ->
                at++
                s.rows.forEach { r -> if (found < 0 && r.key == restore) found = at; at++ }
            }
            (found - 2).coerceAtLeast(0)
        }
    )
    val stripDays = remember(newestFirst) { if (newestFirst) (1L..7L).map { today.minusDays(it) } else (0L..6L).map { today.plusDays(it) } }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val pickedDay = picked?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: stripDays.first()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            stripDays.forEach { day ->
                val on = day == pickedDay
                MuiFocusBox(Modifier, shape = RoundedCornerShape(12.dp), scale = 1f, ringGap = if (on) 2.dp else 0.dp, onClick = {
                    picked = day.toString()
                    // The first day with something on it, from this one on (back for Recently aired).
                    val target = days.firstOrNull { if (newestFirst) !it.isAfter(day) else !it.isBefore(day) }
                    if (target != null) {
                        var index = 0
                        for (s in sections) { if (s.day == target) break; index += 1 + s.rows.size }
                        scope.launch { runCatching { listState.animateScrollToItem(index) } }
                    }
                }) { focused ->
                    Column(
                        Modifier.size(width = 84.dp, height = 58.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (on) Mui.accent else if (focused) Mui.Focus else Mui.Card),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        val fg = if (on) Mui.onAccent else Mui.Text
                        MuiText(
                            if (day == today) stringResource(R.string.calendar_today) else day.format(DateTimeFormatter.ofPattern("EEE")),
                            size = 12, color = if (on) fg else Mui.Dim,
                        )
                        MuiText(day.dayOfMonth.toString(), size = 17, strong = true, color = fg)
                    }
                }
            }
        }
        MuiCalList(sections, firstFocus, reset, restore, listState = listState)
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
    val today = LocalDate.now()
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
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MuiNavButton(Icons.Default.ChevronLeft, Modifier.focusRequester(prevFocus)) { start = start.minusWeeks(1) }
            MuiText(range, size = 17, strong = true)
            MuiNavButton(Icons.Default.ChevronRight) { start = start.plusWeeks(1) }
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
                    Modifier.weight(1f).fillMaxHeight().clip(shape).background(Mui.Card)
                        .then(if (isToday) Modifier.border(1.dp, Mui.accent, shape) else Modifier)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MuiText(
                            if (isToday) stringResource(R.string.calendar_today).uppercase() else day.format(DateTimeFormatter.ofPattern("EEE", locale)).uppercase(),
                            size = 12, strong = true, color = if (isToday) Mui.accent else Mui.Dim,
                        )
                        MuiText(day.dayOfMonth.toString(), size = 18, strong = true)
                    }
                    if (list.isEmpty()) {
                        MuiText(stringResource(R.string.calendar_day_empty), size = 12, color = Mui.Dim)
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize().muiGlowRoom(6.dp).keepFocusIn(down = true),
                            state = columnStates[d],
                            contentPadding = muiGlowPadding(bottom = 30.dp, room = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(list, key = { _, e -> e.key }) { i, e ->
                                val st = status(e)
                                val home = i == 0 && (isToday || (start != thisWeek && d == 0))
                                MuiFocusBox(
                                    (if (home) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus(e.key).fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp), scale = 1f,
                                    onClick = { onOpen(e) }, onLong = { onOptions(e) },
                                ) { focused ->
                                    Column(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (focused) Mui.Focus else Mui.Raised).padding(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        MuiText(listOfNotNull(muiAirTime(e, use24h), muiTag(e)).joinToString(" · "), size = 11, color = Mui.Dim)
                                        MuiText(
                                            if (e.kind == CalendarKind.GAME && e.teams.size == 2) e.teams.joinToString(" vs ") { it.abbr ?: it.name } else e.title,
                                            size = 13, strong = true, maxLines = 2,
                                        )
                                        val badge = when {
                                            st.recording || st.series -> stringResource(R.string.iptv_gear_recording)
                                            st.reminder -> stringResource(R.string.iptv_guide_reminder_set)
                                            else -> null
                                        }
                                        val sub = badge ?: muiSubtitle(e)
                                        if (sub != null) MuiText(sub, size = 11, color = if (st.recording || st.series) Mui.Live else Mui.Dim)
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
    val today = LocalDate.now()
    val locale = remember { java.util.Locale.getDefault() }
    val firstDow = remember(locale) { java.time.temporal.WeekFields.of(locale).firstDayOfWeek }
    val restoredDay = remember {
        restore?.let { k ->
            entries.firstOrNull { it.key == k }?.day
                ?: k.takeIf { it.startsWith("day|") }?.let { runCatching { LocalDate.parse(it.removePrefix("day|")) }.getOrNull() }
        }
    }
    var shown by rememberSaveable { mutableStateOf(restoredDay?.let { YearMonth.from(it) } ?: YearMonth.now()) }
    val prevFocus = remember { FocusRequester() }
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        shown = YearMonth.now()
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    val byDay = remember(entries) {
        entries.distinctBy { it.key }.groupBy { it.day }.mapValues { (_, l) -> l.sortedWith(compareBy<CalendarEntry> { it.kind == CalendarKind.GAME }.thenBy { whenOf(it) }) }
    }
    val firstDay = shown.atDay(1)
    val start = firstDay.minusDays(((firstDay.dayOfWeek.value - firstDow.value + 7) % 7).toLong())
    val weeks = ((ChronoUnit.DAYS.between(start, firstDay) + shown.lengthOfMonth() + 6) / 7).toInt().coerceIn(4, 6)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MuiNavButton(Icons.Default.ChevronLeft, Modifier.focusRequester(prevFocus)) { shown = shown.minusMonths(1) }
            MuiText(shown.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale)), size = 17, strong = true)
            MuiNavButton(Icons.Default.ChevronRight) { shown = shown.plusMonths(1) }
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
        Column(Modifier.weight(1f).fillMaxWidth().keepFocusIn(down = true), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            onClick = { if (list.isNotEmpty()) onDay(day, list) },
                        ) { focused ->
                            Column(
                                Modifier.fillMaxSize().clip(shape)
                                    .background(if (focused) Mui.Focus else if (inMonth) Mui.Card else Mui.Card.copy(alpha = 0.5f))
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                MuiText(
                                    if (isToday) day.dayOfMonth.toString() + " · " + stringResource(R.string.calendar_today).uppercase() else day.dayOfMonth.toString(),
                                    size = 13, strong = true,
                                    color = if (isToday) Mui.accent else if (inMonth) Mui.Text else Mui.Dim,
                                )
                                list.take(3).forEach { e ->
                                    val st = status(e)
                                    val t = muiAirTime(e, use24h)?.substringBefore(' ')
                                    MuiText(
                                        (if (t != null) "$t " else "") + (if (e.kind == CalendarKind.GAME && e.teams.size == 2) e.teams.joinToString(" vs ") { it.abbr ?: it.name } else e.title),
                                        size = 11, color = if (st.recording || st.series) Mui.Live else Mui.Text.copy(alpha = 0.85f),
                                    )
                                }
                                if (list.size > 3) MuiText("+" + (list.size - 3), size = 11, color = Mui.Dim)
                            }
                        }
                    }
                }
            }
        }
    }
}
