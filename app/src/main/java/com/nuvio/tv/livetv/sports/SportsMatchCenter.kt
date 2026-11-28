package com.nuvio.tv.livetv.sports

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

private enum class MatchCenterTab(@StringRes val label: Int) {
    OVERVIEW(R.string.sports_match_center_overview),
    TIMELINE(R.string.sports_match_center_timeline),
    STATS(R.string.sports_match_center_stats),
    LINEUPS(R.string.sports_match_center_lineups),
    TABLE(R.string.sports_match_center_table)
}

private data class FixtureScore(val id: String, val state: GameState, val home: String?, val away: String?)

@Composable
internal fun SportsMatchCenter(
    openingEvent: SportsEvent,
    settings: SportsSettings,
    use24h: Boolean,
    repo: SportsRepository,
    onDismiss: () -> Unit
) {
    val eventFlow = remember(repo, openingEvent.id) {
        repo.events.map { events -> events.firstOrNull { it.id == openingEvent.id } }.distinctUntilChanged()
    }
    val observedEvent by eventFlow.collectAsStateWithLifecycle(initialValue = null)
    val event = observedEvent ?: openingEvent
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(repo, event.leagueId, settings.hideScores) {
        val lease = if (settings.hideScores) null else repo.acquireMatchCenter(event.leagueId)
        onDispose { lease?.close() }
    }

    var selectedTab by remember(event.id, settings.hideScores) { mutableStateOf(MatchCenterTab.OVERVIEW) }
    val tabs = if (settings.hideScores) listOf(MatchCenterTab.OVERVIEW) else MatchCenterTab.entries
    val requests = remember { MatchCenterTab.entries.associateWith { FocusRequester() } }
    val closeFocus = remember { FocusRequester() }
    val contentFocus = remember { FocusRequester() }
    LaunchedEffect(event.id, settings.hideScores) { requests.getValue(MatchCenterTab.OVERVIEW).requestFocus() }

    var extras by remember(event.id, settings.hideScores, settings.scoreDelaySeconds) { mutableStateOf<GameExtras?>(null) }
    var extrasLoaded by remember(event.id, settings.hideScores, settings.scoreDelaySeconds) { mutableStateOf(false) }
    val readExtras = !settings.hideScores && selectedTab != MatchCenterTab.TABLE
    LaunchedEffect(repo, lifecycle, event.id, event.state, event.home?.score, event.away?.score, settings.scoreDelaySeconds, readExtras) {
        if (!readExtras) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            do {
                repo.matchCenterExtras(event)?.let { extras = it }
                extrasLoaded = true
                if (event.state != GameState.LIVE) break
                delay(30_000)
            } while (true)
        }
    }
    val panels = gameExtrasTabs(event, extras, settings)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelWidth = (maxWidth * 0.46f).coerceIn(280.dp, 460.dp).coerceAtMost(maxWidth - 24.dp)
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier.align(Alignment.CenterEnd).padding(vertical = 12.dp, horizontal = 12.dp)
                .width(panelWidth).fillMaxHeight().clip(shape)
                .background(NuvioTheme.colors.Background.copy(alpha = 0.97f))
                .border(1.dp, SportsLook.Divider, shape).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LiveText(stringResource(R.string.sports_match_center), size = 22.sp, weight = FontWeight.Black, modifier = Modifier.weight(1f))
                SportsAction(
                    stringResource(R.string.sports_match_center_close),
                    Modifier.focusRequester(closeFocus).focusProperties {
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        up = FocusRequester.Cancel
                        down = requests.getValue(selectedTab)
                    },
                    onClick = onDismiss
                )
            }
            ScoreboardStrip(event, settings.hideScores, System.currentTimeMillis(), use24h, height = 72.dp)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tabs.forEachIndexed { index, tab ->
                    GameTabButton(
                        stringResource(tab.label),
                        selected = selectedTab == tab,
                        modifier = Modifier.focusRequester(requests.getValue(tab)).focusProperties {
                            left = tabs.getOrNull(index - 1)?.let(requests::getValue) ?: FocusRequester.Cancel
                            right = tabs.getOrNull(index + 1)?.let(requests::getValue) ?: FocusRequester.Cancel
                            up = closeFocus
                            down = contentFocus
                        },
                        onSelect = { selectedTab = tab },
                        onClick = { contentFocus.requestFocus() }
                    )
                }
            }

            val table = if (selectedTab == MatchCenterTab.TABLE) rememberMatchCenterTable(repo, event, settings.scoreDelaySeconds) else null
            val listState = key(selectedTab) { rememberLazyListState() }
            var contentFocused by remember { mutableStateOf(false) }
            val contentShape = RoundedCornerShape(10.dp)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).clip(contentShape)
                    .border(1.dp, if (contentFocused) NuvioTheme.colors.Secondary else SportsLook.Divider, contentShape)
                    .focusRequester(contentFocus)
                    .focusProperties { left = FocusRequester.Cancel; right = FocusRequester.Cancel; down = FocusRequester.Cancel }
                    .onFocusChanged { contentFocused = it.isFocused }
                    .scrollWithDpad(listState, with(LocalDensity.current) { 70.dp.toPx() }) {
                        requests.getValue(selectedTab).requestFocus()
                    }
                    .focusable()
                    .padding(10.dp),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (selectedTab) {
                    MatchCenterTab.OVERVIEW -> item {
                        if (!settings.hideScores) {
                            event.situation?.let { LiveText(it, size = 13.sp, weight = FontWeight.Bold, maxLines = 2) }
                            panels.firstOrNull { it.second.key == "info" }?.second?.content?.invoke()
                        }
                        if (settings.hideScores || (event.situation == null && panels.none { it.second.key == "info" })) {
                            LiveText(event.title, size = 15.sp, weight = FontWeight.Bold, maxLines = 2)
                            SportsCatalog.league(event.leagueId)?.name?.let { LiveText(it, size = 12.sp, color = SportsLook.Dim) }
                        }
                    }
                    MatchCenterTab.TIMELINE -> if (extras?.incidents.isNullOrEmpty()) {
                        item { MatchCenterMessage(if (extrasLoaded) R.string.sports_match_center_timeline_empty else R.string.sports_match_center_loading) }
                    } else timelineItems(extras?.incidents.orEmpty())
                    MatchCenterTab.STATS, MatchCenterTab.LINEUPS -> item {
                        val panelKey = if (selectedTab == MatchCenterTab.STATS) "stats" else "lineups"
                        val panel = panels.firstOrNull { it.second.key == panelKey }?.second
                        if (panel != null) panel.content()
                        else MatchCenterMessage(
                            when {
                                !extrasLoaded -> R.string.sports_match_center_loading
                                selectedTab == MatchCenterTab.STATS -> R.string.sports_match_center_stats_empty
                                else -> R.string.sports_match_center_lineups_empty
                            }
                        )
                    }
                    MatchCenterTab.TABLE -> {
                        val standings = table?.value
                        if (standings != null && standings.table.groups.isNotEmpty()) standingsItems(standings, event)
                        else item {
                            MatchCenterMessage(if (table?.loaded == true) R.string.sports_match_center_table_empty else R.string.sports_match_center_table_loading)
                        }
                    }
                }
            }
        }
    }
}

private data class MatchCenterTable(val value: MatchCenterStandings? = null, val loaded: Boolean = false)

@Composable
private fun rememberMatchCenterTable(repo: SportsRepository, event: SportsEvent, scoreDelaySeconds: Int): MatchCenterTable {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val leagueScores = remember(repo, event.leagueId) {
        repo.events.map { events ->
            val recent = System.currentTimeMillis() - 6 * 60 * 60_000L
            events.asSequence().filter {
                it.leagueId == event.leagueId && (it.state == GameState.LIVE ||
                    (it.state == GameState.POST && it.hasScore && (it.endMs ?: it.startMs) >= recent))
            }.map { FixtureScore(it.id, it.state, it.home?.score, it.away?.score) }.toList()
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }
    val scores by leagueScores.collectAsStateWithLifecycle(initialValue = emptyList())
    val latestEvent by rememberUpdatedState(event)
    val latestScores by rememberUpdatedState(scores)
    var table by remember(event.id, scoreDelaySeconds) { mutableStateOf(MatchCenterTable()) }
    LaunchedEffect(repo, lifecycle, event.id, scoreDelaySeconds) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val before = latestScores to latestEvent.state
                table = MatchCenterTable(repo.matchCenterStandings(latestEvent), loaded = true)
                // Let a first standings/history load finish, then refresh for any changed scores.
                // The timeout also gives a delayed snapshot time to become visible.
                withTimeoutOrNull(20_000) { snapshotFlow { latestScores to latestEvent.state }.first { it != before } }
            }
        }
    }
    return table
}

@Composable
private fun MatchCenterMessage(@StringRes text: Int) {
    LiveText(stringResource(text), color = SportsLook.Dim, size = 13.sp, maxLines = 3)
}

/** Recent match incidents first, with the provider's own clock and explicit event type. */
@Composable
internal fun MatchTimeline(incidents: List<MatchIncident>, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    LazyColumn(
        modifier = modifier.fillMaxSize().scrollWithDpad(listState, with(LocalDensity.current) { 70.dp.toPx() }).focusable(),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) { timelineItems(incidents) }
}

private fun LazyListScope.timelineItems(incidents: List<MatchIncident>) {
    items(incidents.asReversed(), key = { it.id }) { incident ->
        val (label, color) = when (incident.kind) {
            MatchIncidentKind.SCORE -> R.string.sports_match_center_incident_score to NuvioTheme.colors.Secondary
            MatchIncidentKind.SUBSTITUTION -> R.string.sports_match_center_incident_substitution to SportsLook.Dim
            MatchIncidentKind.YELLOW_CARD -> R.string.sports_match_center_incident_yellow_card to Color(0xFFFFD56A)
            MatchIncidentKind.RED_CARD -> R.string.sports_match_center_incident_red_card to Color(0xFFFF8F8F)
            MatchIncidentKind.CARD -> R.string.sports_match_center_incident_card to SportsLook.Dim
            MatchIncidentKind.INJURY -> R.string.sports_match_center_incident_injury to SportsLook.Dim
            MatchIncidentKind.TACTICAL_CHANGE -> R.string.sports_match_center_incident_tactical_change to SportsLook.Dim
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp)).background(SportsLook.Card).padding(horizontal = 9.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                if (incident.clock.isNotBlank()) LiveText(incident.clock, size = 12.sp, weight = FontWeight.Black)
                LiveText(stringResource(label), size = 11.sp, color = color, weight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                incident.teamAbbr?.let { LiveText(it, size = 11.sp, color = SportsLook.Dim, weight = FontWeight.Bold) }
            }
            if (incident.text.isNotBlank()) LiveText(incident.text, size = 12.sp, maxLines = 3)
        }
    }
}

private fun Modifier.scrollWithDpad(state: LazyListState, step: Float, onTop: (() -> Unit)? = null): Modifier =
    onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            Key.DirectionDown -> {
                if (state.canScrollForward) state.dispatchRawDelta(step)
                true
            }
            Key.DirectionUp -> when {
                state.canScrollBackward -> { state.dispatchRawDelta(-step); true }
                onTop != null -> { onTop(); true }
                else -> false
            }
            else -> false
        }
    }

private fun LazyListScope.standingsItems(standings: MatchCenterStandings, event: SportsEvent) {
    val teamIds = event.sides.mapTo(HashSet()) { it.team.id }
    val table = standings.table
    val groups = table.groups.filter { group -> group.rows.any { it.id in teamIds } }.ifEmpty { table.groups }
    item {
        val title = if (standings.projected) R.string.sports_match_center_table_projected else R.string.sports_match_center_table_official
        LiveText(stringResource(title), size = 14.sp, weight = FontWeight.ExtraBold, maxLines = 2)
        if (standings.projected) MatchCenterMessage(R.string.sports_match_center_table_projection_hint)
    }
    groups.forEach { group ->
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LiveText(group.name, Modifier.weight(1f), color = SportsLook.Dim, size = 10.sp, weight = FontWeight.ExtraBold, maxLines = 2)
                table.columns.forEach { LiveText(it.label, Modifier.width(28.dp), size = 10.sp, color = SportsLook.Dim, weight = FontWeight.Bold) }
            }
        }
        items(group.rows) { row ->
            val marked = row.id in teamIds
            val weight = if (marked) FontWeight.ExtraBold else FontWeight.Normal
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp))
                    .background(if (marked) NuvioTheme.colors.Secondary.copy(alpha = 0.17f) else Color.Transparent)
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiveText(row.pos.toString(), Modifier.width(21.dp), color = SportsLook.Dim, size = 11.sp, weight = weight)
                val name = row.shortName.ifBlank { row.name }
                LiveText(name, Modifier.weight(1f), size = 11.sp, weight = weight)
                table.columns.forEach { column -> LiveText(row.values[column.key] ?: "–", Modifier.width(28.dp), size = 11.sp, weight = weight) }
            }
        }
    }
}
