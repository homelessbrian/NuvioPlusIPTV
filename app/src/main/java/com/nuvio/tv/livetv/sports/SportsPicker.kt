package com.nuvio.tv.livetv.sports

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTextField
import com.nuvio.tv.livetv.ui.TextInputDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import java.util.Locale
import com.nuvio.tv.ui.util.tryRequestFocus

/**
 * Pick Your Teams: sport on the left, its leagues across the top, the teams below. OK follows
 * or unfollows; everything you follow sits in the bar at the top (OK there takes it off).
 * Sports that come from your guide (darts, snooker…) are followed whole, and any name can be
 * followed too ("Luke Littler"): shows that mention it come up under My Teams.
 */
@Composable
fun SportsPicker(viewModel: SportsViewModel, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val follows by viewModel.follows.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val listingSourceLeagues by viewModel.listingSourceLeagues.collectAsStateWithLifecycle()
    val colors = NuvioTheme.colors
    fun hasListingChoice(l: League): Boolean = SportsEventListings.hasSourceChoice(l) ||
        (l.guideOnly && l.id in listingSourceLeagues) || l.id in follows.listingSources
    val sports = remember(settings) { SportsCatalog.sportsOrder(settings) }
    var sport by rememberSaveable { mutableStateOf(sports.firstOrNull()?.name ?: Sport.FOOTBALL.name) }
    val leagues = remember(sport, settings) {
        SportsCatalog.ordered(settings).filter { it.sport.name == sport }
            .sortedByDescending { SportsCatalog.shown(it, settings) }
    }
    var leagueId by rememberSaveable(sport) { mutableStateOf(leagues.firstOrNull()?.id) }
    val league = leagues.firstOrNull { it.id == leagueId } ?: leagues.firstOrNull()
    var query by rememberSaveable { mutableStateOf("") }
    var askWord by remember { mutableStateOf(false) }
    var showExclusions by rememberSaveable { mutableStateOf(false) }
    // Leagues and competitions whose name (or short name, or how guides name them) matches.
    val leagueResults = remember(query) {
        val q = SportsCatalog.norm(query).trim()
        if (q.length < 2) emptyList()
        else SportsCatalog.ordered(settings).filter { l ->
            (listOf(l.name, l.short) + l.guideWords).any { SportsCatalog.norm(it).contains(q) }
        }.sortedWith(compareByDescending<League> { SportsCatalog.norm(it.name).trim().startsWith(q) }
            .thenByDescending { SportsCatalog.shown(it, settings) })
    }
    var arrange by remember { mutableStateOf(false) }
    val firstSport = remember { FocusRequester() }
    // Up from the sports list or the leagues: the Following bar (it was skipped, the highlight
    // went to "‹ Sports" instead).
    val followFirst = remember { FocusRequester() }
    // Up from search results: the first league found, the Following bar, or the search box.
    val searchReq = remember { FocusRequester() }
    val resultFirst = remember { FocusRequester() }
    val hasFollows = !follows.isEmpty
    val leagueRowState = androidx.compose.foundation.lazy.rememberLazyListState()
    val leagueReqs = remember { HashMap<String, FocusRequester>() }
    fun leagueReq(id: String) = leagueReqs.getOrPut(id) { FocusRequester() }
    // A league picked from search: opened once its sport's leagues are showing.
    var openLeague by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sport, openLeague) {
        val id = openLeague ?: return@LaunchedEffect
        val i = leagues.indexOfFirst { it.id == id }
        if (i < 0) return@LaunchedEffect
        leagueId = id
        openLeague = null
        delay(90)
        runCatching { leagueRowState.scrollToItem(i) }
        delay(60)
        runCatching { leagueReq(id).requestFocus() }
    }
    // OK on a sport: the highlight goes over to its first league.
    var toLeagues by remember { mutableStateOf(0) }
    LaunchedEffect(toLeagues) {
        if (toLeagues == 0) return@LaunchedEffect
        delay(90)
        runCatching { leagueRowState.scrollToItem(0) }
        leagues.firstOrNull()?.let { runCatching { leagueReq(it.id).requestFocus() } }
    }

    val teams by produceState<List<TeamInfo>?>(null, league?.id) {
        value = null
        value = league?.let { if (it.espnPath != null || it.id.startsWith("tsdb/")) viewModel.teams(it) else emptyList() }.orEmpty()
    }
    // Search: every team in every league (loaded as needed, then saved for a week).
    val searchResults by produceState<List<TeamInfo>?>(null, query) {
        val q = SportsCatalog.norm(query).trim()
        if (q.length < 2) { value = null; return@produceState }
        delay(350)
        // Your region's leagues first, then every other league (MLS from the UK, the Premier
        // League from the US…): a team can be found wherever it plays.
        fun teamLeague(l: League) = l.espnPath != null && l.kind == LeagueKind.TEAMS && !l.national
        val searchIn = (viewModel.repo.activeLeagues().filter(::teamLeague) +
            SportsCatalog.ordered(settings).filter(::teamLeague) +
            SportsCatalog.leagues.filter { it.national }.distinctBy { it.nationalGroup } + SportsCatalog.extra).distinctBy { it.id }
        // Filtering and duplicate removal stay on a worker after teams() returns from I/O.
        teamPickerSearchResults(searchIn, q, viewModel::teams).collect { value = it }
    }
    LaunchedEffect(Unit) { delay(150); runCatching { firstSport.requestFocus() } }

    Box(Modifier.fillMaxSize().background(colors.Background)) {
        Column(Modifier.fillMaxSize().padding(start = 56.dp, end = 44.dp, top = 26.dp)) {
            // A way back that's on screen (Back works too): "‹ Sports" on the left, Done on the right.
            Row(verticalAlignment = Alignment.CenterVertically) {
                SportsAction(stringResource(R.string.iptv_sports_back_label, stringResource(R.string.remote_screen_sports)), onClick = onClose)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    LiveText(stringResource(R.string.iptv_sports_follow_teams_leagues), size = 26.sp, weight = FontWeight.Black)
                    LiveText(
                        stringResource(R.string.iptv_sports_picker_subtitle),
                        color = colors.TextSecondary, size = 13.sp
                    )
                }
                Box(Modifier.width(280.dp)) {
                    LiveTextField(value = query, onValueChange = { query = it }, hint = stringResource(R.string.iptv_sports_search_teams_leagues), focusRequester = searchReq)
                }
                Spacer(Modifier.width(12.dp))
                SportsAction(stringResource(R.string.iptv_sports_arrange), onClick = { arrange = true })
                Spacer(Modifier.width(8.dp))
                SportsAction(stringResource(R.string.iptv_sports_done), selected = true, onClick = onClose)
            }
            Spacer(Modifier.height(12.dp))
            FollowingBar(follows, viewModel, firstReq = followFirst, fallback = searchReq)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxSize()) {
                // ---- sports
                LazyColumn(Modifier.width(196.dp).fillMaxHeight().keepFocusWhileHeld(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(sports, key = { it.name }) { s ->
                        val count = follows.teams.count { SportsCatalog.league(it.leagueId)?.sport == s } +
                            follows.pins.count { SportsCatalog.league(it)?.sport == s }
                        SportRow(
                            sport = s,
                            selected = s.name == sport && query.isBlank(),
                            count = count,
                            modifier = if (s == sports.first()) Modifier.focusRequester(firstSport)
                                .focusUp(if (hasFollows) followFirst else null) else Modifier,
                            onFocused = { if (query.isBlank()) sport = s.name },
                            onClick = { query = ""; sport = s.name; toLeagues++ }
                        )
                    }
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    val results = searchResults
                    if (query.trim().length >= 2) {
                        if (leagueResults.isNotEmpty()) {
                            LiveText(
                                if (leagueResults.size == 1) stringResource(R.string.iptv_sports_league_match_one, leagueResults.size, query.trim())
                                else stringResource(R.string.iptv_sports_league_match_other, leagueResults.size, query.trim()),
                                color = colors.TextSecondary, size = 12.sp, weight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            val resultRow = androidx.compose.foundation.lazy.rememberLazyListState()
                            LazyRow(state = resultRow, modifier = Modifier.keepFocusWhileHeld(vertical = false), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(end = 24.dp)) {
                                items(leagueResults.size, key = { "r" + leagueResults[it].id }) { i ->
                                    val l = leagueResults[i]
                                    LeagueCard(
                                        modifier = (if (i == 0) Modifier.focusRequester(resultFirst) else Modifier)
                                            .focusUp(if (hasFollows) followFirst else searchReq),
                                        league = l,
                                        hasListingChoice = hasListingChoice(l),
                                        selected = false,
                                        followed = l.id in follows.pins,
                                        teamsFollowed = follows.teams.count { it.leagueId == l.id },
                                        inRegion = SportsCatalog.shown(l, settings),
                                        onFocused = {},
                                        // Opens the league (to follow it, or pick its teams).
                                        onClick = { openLeague = l.id; query = ""; sport = l.sport.name }
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        LiveText(
                            if (results == null) stringResource(R.string.iptv_sports_searching_teams) else stringResource(R.string.iptv_sports_teams_match, results.size, query.trim()),
                            color = colors.TextSecondary, size = 12.sp, weight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        if (results != null && results.isEmpty() && leagueResults.isEmpty()) {
                            // Not a dead end: follow the words, and any show in your guide that
                            // mentions them turns up on My Sports.
                            val q = query.trim()
                            val already = follows.words.any { it.equals(q, ignoreCase = true) }
                            LiveText(
                                stringResource(R.string.iptv_sports_name_not_listed, q),
                                color = colors.TextSecondary, size = 13.sp, maxLines = 3
                            )
                            Spacer(Modifier.height(12.dp))
                            SportsPill(if (already) stringResource(R.string.iptv_sports_following_name, q) else stringResource(R.string.iptv_sports_follow_name, q), selected = already) {
                                if (!already) viewModel.repo.addWord(q)
                            }
                            return@Column
                        }
                        TeamGrid(
                            results.orEmpty(), follows, viewModel, showLeague = true, modifier = Modifier.weight(1f),
                            upTarget = if (leagueResults.isNotEmpty()) resultFirst else if (hasFollows) followFirst else searchReq
                        )
                        return@Column
                    }
                    // ---- leagues
                    LazyRow(state = leagueRowState, modifier = Modifier.keepFocusWhileHeld(vertical = false), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(end = 24.dp)) {
                        items(leagues.size, key = { leagues[it].id }) { i ->
                            val l = leagues[i]
                            LeagueCard(
                                modifier = Modifier
                                    .focusRequester(leagueReq(l.id))
                                    .focusUp(if (hasFollows) followFirst else null)
                                    .steadyRowKeys(leagueRowState, i, leagues.size) { j -> leagueReq(leagues[j].id) },
                                league = l,
                                hasListingChoice = hasListingChoice(l),
                                selected = l.id == league?.id,
                                followed = l.id in follows.pins,
                                teamsFollowed = follows.teams.count { it.leagueId == l.id },
                                inRegion = SportsCatalog.shown(l, settings),
                                onFocused = { leagueId = l.id },
                                onClick = { leagueId = l.id }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (league != null) {
                        val followed = league.id in follows.pins
                        val sourceAvailable = hasListingChoice(league)
                        var sourceChoiceSeen by remember(league.id) { mutableStateOf(sourceAvailable) }
                        LaunchedEffect(sourceAvailable) { if (sourceAvailable) sourceChoiceSeen = true }
                        // Resetting a saved choice must not remove the button that has focus.
                        val listingChoice = sourceAvailable || sourceChoiceSeen
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // The whole sport at once: every league in the row above
                            // (then step into one and unfollow it, say the CFL, to take it back off).
                            val inSport = leagues
                            if (inSport.size > 1) {
                                val labelRes = Sport.entries.firstOrNull { it.name == sport }?.labelRes ?: R.string.iptv_sports_this_sport
                                val name = stringResource(labelRes)
                                val k = inSport.count { it.id in follows.pins }
                                SportsPill(
                                    when {
                                        k == inSport.size -> stringResource(R.string.iptv_sports_following_all_leagues, inSport.size, name)
                                        k == 0 -> stringResource(R.string.iptv_sports_follow_all_leagues, inSport.size, name)
                                        else -> stringResource(R.string.iptv_sports_following_some_leagues, k, inSport.size, name)
                                    },
                                    selected = k == inSport.size,
                                    onClick = { viewModel.repo.setPins(inSport.map { it.id }, k != inSport.size) }
                                )
                            }
                            // Following a league: its row on My Sports. A league with teams is
                            // there to browse; an event sport's events (UFC, F1…) count as yours.
                            SportsPill(
                                if (followed) stringResource(R.string.iptv_sports_following_league, league.name) else stringResource(R.string.iptv_sports_follow_league, league.name),
                                selected = followed,
                                onClick = { viewModel.repo.togglePin(league.id) }
                            )
                            if (league.guideOnly || league.kind == LeagueKind.EVENT) {
                                SportsPill(stringResource(R.string.iptv_sports_follow_a_name), onClick = { askWord = true })
                            }
                            SportsPill(stringResource(R.string.iptv_sports_exclude_titles), onClick = { showExclusions = true })
                        }
                        Spacer(Modifier.height(10.dp))
                        if (listingChoice) {
                            SportsListingSourceChoices(follows.listingSource(league.id)) { source ->
                                viewModel.repo.updateFollows { it.withListingSource(league.id, source) }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        when {
                            listingChoice && league.guideOnly -> Unit
                            league.guideOnly -> LiveText(
                                stringResource(R.string.iptv_sports_guide_league_hint, league.name, league.guideWords.first()),
                                color = colors.TextSecondary, size = 13.sp, maxLines = 4
                            )
                            league.kind == LeagueKind.EVENT -> LiveText(
                                stringResource(R.string.iptv_sports_event_league_hint, league.name),
                                color = colors.TextSecondary, size = 13.sp, maxLines = 4
                            )
                            teams == null -> LiveText(stringResource(R.string.iptv_sports_getting_teams), color = colors.TextSecondary, size = 13.sp)
                            league.national && teams.orEmpty().isNotEmpty() -> Column(Modifier.weight(1f)) {
                                LiveText(
                                    if (league.women) stringResource(R.string.iptv_sports_countries_hint_women)
                                    else if (league.sport == Sport.RUGBY) stringResource(R.string.iptv_sports_countries_hint_rugby)
                                    else stringResource(R.string.iptv_sports_countries_hint),
                                    color = colors.TextSecondary, size = 12.sp, maxLines = 2
                                )
                                Spacer(Modifier.height(8.dp))
                                TeamGrid(teams.orEmpty(), follows, viewModel, showLeague = false, modifier = Modifier.weight(1f))
                            }
                            league.id.startsWith("tsdb/") && teams.orEmpty().isNotEmpty() -> Column(Modifier.weight(1f)) {
                                LiveText(
                                    stringResource(R.string.iptv_sports_tsdb_hint),
                                    color = colors.TextSecondary, size = 12.sp, maxLines = 2
                                )
                                Spacer(Modifier.height(8.dp))
                                TeamGrid(teams.orEmpty(), follows, viewModel, showLeague = false, modifier = Modifier.weight(1f))
                            }
                            teams.orEmpty().isEmpty() -> LiveText(stringResource(R.string.iptv_sports_teams_failed), color = colors.TextSecondary, size = 13.sp)
                            else -> TeamGrid(teams.orEmpty(), follows, viewModel, showLeague = false, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
    if (arrange) ArrangeDialog(follows, viewModel) { arrange = false }
    if (showExclusions) ExcludedGuideTitlesDialog(follows.excludedGuideTitles,
        onSave = { previous, title -> viewModel.repo.updateFollows { it.withExcludedGuideTitle(previous, title) } },
        onRemove = { title -> viewModel.repo.updateFollows { it.withoutExcludedGuideTitle(title) } },
        onDismiss = { showExclusions = false })
    if (askWord) {
        TextInputDialog(
            title = stringResource(R.string.iptv_sports_follow_a_name_title),
            initial = "",
            hint = stringResource(R.string.iptv_sports_follow_a_name_hint),
            confirmLabel = stringResource(R.string.iptv_sports_follow),
            onDismiss = { askWord = false },
            onConfirm = { w ->
                askWord = false
                viewModel.repo.addWord(w)
            }
        )
    }
}

@Composable
internal fun ExcludedGuideTitlesDialog(
    titles: List<String>,
    onSave: (String?, String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val title = selected
    when {
        editing -> TextInputDialog(
            title = if (title == null) stringResource(R.string.iptv_sports_exclude_a_title) else stringResource(R.string.iptv_sports_edit_excluded_title),
            initial = title.orEmpty(),
            hint = stringResource(R.string.iptv_sports_exclude_title_hint),
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = { editing = false },
            onConfirm = { value ->
                onSave(title, value)
                selected = null
                editing = false
            }
        )
        title != null -> SportsDialog(onDismiss = { selected = null }) {
            LiveText(title, size = 18.sp, weight = FontWeight.Bold, maxLines = 2)
            SportsMenuRow(stringResource(R.string.home_rows_edit), Modifier.focusRequester(first)) { editing = true }
            SportsMenuRow(stringResource(R.string.iptv_network_remove)) { onRemove(title); selected = null }
            LaunchedEffect(Unit) { first.requestFocus() }
        }
        else -> SportsDialog(onDismiss = onDismiss) {
            LiveText(stringResource(R.string.iptv_sports_excluded_guide_titles), size = 18.sp, weight = FontWeight.Bold)
            LiveText(stringResource(R.string.iptv_sports_excluded_guide_titles_hint),
                color = SportsLook.Dim, size = 13.sp, maxLines = 2)
            Spacer(Modifier.height(8.dp))
            SportsMenuRow(stringResource(R.string.iptv_sports_add_a_title), Modifier.focusRequester(first)) { editing = true }
            LazyColumn(Modifier.heightIn(max = 300.dp)) {
                items(titles) { word -> SportsMenuRow(word) { selected = word } }
            }
            LaunchedEffect(Unit) { first.requestFocus() }
        }
    }
}

/** The league's card sources; it remains one followed league with one row on My Sports. */
@Composable
internal fun SportsListingSourceChoices(
    source: SportsListingSource,
    modifier: Modifier = Modifier,
    onSelect: (SportsListingSource) -> Unit
) {
    Column(modifier) {
        LiveText(stringResource(R.string.iptv_sports_event_listings), color = NuvioTheme.colors.TextSecondary, size = 12.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                SportsListingSource.SCHEDULE to stringResource(R.string.iptv_sports_scheduled_events),
                SportsListingSource.GUIDE to stringResource(R.string.iptv_sports_tv_guide_listings),
                SportsListingSource.BOTH to stringResource(R.string.iptv_sports_both)
            ).forEach { (choice, label) ->
                SportsPill(label, modifier = Modifier.semantics {
                    role = Role.RadioButton
                    selected = source == choice
                }, selected = source == choice) { onSelect(choice) }
            }
        }
        Spacer(Modifier.height(8.dp))
        LiveText(
            stringResource(R.string.iptv_sports_event_listings_hint),
            color = NuvioTheme.colors.TextSecondary, size = 13.sp, maxLines = 4
        )
    }
}

/** Something you follow, in the Following bar. */
private class FollowEntry(val key: String, val label: String, val badge: (@Composable () -> Unit)?, val remove: () -> Unit)

@Composable
private fun FollowingBar(follows: SportsFollows, viewModel: SportsViewModel, firstReq: FocusRequester, fallback: FocusRequester) {
    val colors = NuvioTheme.colors
    val entries = buildList {
        follows.teams.forEach { t ->
            add(FollowEntry("t" + t.key, t.name, { TeamLogo(TeamInfo(t.leagueId, t.teamId, t.name, t.name, t.abbr, null, t.color, null, t.logo), 22.dp) }) {
                viewModel.repo.updateFollows { f -> f.copy(teams = f.teams.filterNot { it.key == t.key }) }
            })
        }
        follows.pins.forEach { id ->
            val l = SportsCatalog.league(id)
            add(FollowEntry("l$id", l?.name ?: id, { LeagueMark(l, 18.dp) }) { viewModel.repo.togglePin(id) })
        }
        follows.words.forEach { w -> add(FollowEntry("w$w", "\"$w\"", null) { viewModel.repo.removeWord(w) }) }
    }
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(k: String) = reqs.getOrPut(k) { FocusRequester() }
    // Taking one off: the highlight moves to the one next to it (the last one: the one before).
    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
    var refocus by remember { mutableStateOf<Pair<String, Int>?>(null) }
    // Up from the results comes in on the first pill on screen: one scrolled away isn't there to take the highlight.
    val entry by remember(rowState) { androidx.compose.runtime.derivedStateOf { rowState.firstVisibleItemIndex } }
    LaunchedEffect(entries.map { it.key }, refocus) {
        val (removed, at) = refocus ?: return@LaunchedEffect
        if (entries.any { it.key == removed }) return@LaunchedEffect
        val index = at.coerceAtMost(entries.lastIndex)
        if (index >= 0) {
            rowState.scrollToItem(index)
            val target = req(entries[index].key)
            repeat(4) {
                androidx.compose.runtime.withFrameNanos { }
                if (target.tryRequestFocus()) {
                    refocus = null
                    return@LaunchedEffect
                }
            }
        }
        fallback.tryRequestFocus()
        refocus = null
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .sportsFrame(focused = false, accent = NuvioTheme.colors.Secondary)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiveText(stringResource(R.string.iptv_sports_following_count, entries.size), color = colors.TextTertiary, size = 10.sp, weight = FontWeight.ExtraBold)
            Spacer(Modifier.width(10.dp))
            if (entries.isEmpty()) {
                LiveText(stringResource(R.string.iptv_sports_following_empty), color = colors.TextSecondary, size = 12.sp)
            } else {
                LazyRow(Modifier.weight(1f).keepFocusWhileHeld(vertical = false), state = rowState, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(entries.size, key = { entries[it].key }) { i ->
                        val e = entries[i]
                        FollowPill(
                            label = e.label,
                            badge = e.badge,
                            modifier = Modifier.focusRequester(req(e.key)).then(if (i == entry) Modifier.focusRequester(firstReq) else Modifier),
                            onClick = { refocus = e.key to i; e.remove() }
                        )
                    }
                }
            }
        }
        if (entries.isNotEmpty()) {
            LiveText(stringResource(R.string.iptv_sports_following_hint), color = colors.TextTertiary, size = 10.sp, modifier = Modifier.padding(start = 12.dp, top = 3.dp))
        }
    }
}

@Composable
private fun FollowPill(label: String, badge: (@Composable () -> Unit)?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(SportsLook.CardRaised)
            .border(if (focused) NuvioTheme.focusRing.border(2.dp) else androidx.compose.foundation.BorderStroke(1.dp, SportsLook.Border), RoundedCornerShape(50))
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(start = if (badge != null) 4.dp else 10.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        badge?.let { it(); Spacer(Modifier.width(6.dp)) }
        LiveText(if (focused) "$label  ✕" else label, color = Color.White, size = 12.sp, weight = FontWeight.Bold)
    }
}

@Composable
private fun SportRow(sport: Sport, selected: Boolean, count: Int, modifier: Modifier, onFocused: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val accent = NuvioTheme.colors.Secondary
    Row(
        modifier
            // Holding ◀ through the leagues stops here instead of carrying on into the side menu.
            .onPreviewKeyEvent { e ->
                e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                    e.key == androidx.compose.ui.input.key.Key.DirectionLeft && e.nativeKeyEvent.repeatCount > 0
            }
            .fillMaxWidth()
            .height(40.dp)
            .clip(SportsLook.SmallShape)
            // Picked: filled with the theme colour. Only the remote's highlight is an outline.
            .background(if (selected) accent else Color.Transparent)
            .border(
                if (focused) NuvioTheme.focusRing.border(1.5.dp)
                else androidx.compose.foundation.BorderStroke(1.5.dp, Color.Transparent),
                SportsLook.SmallShape
            )
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(SportsLook.Card)
                .border(if (focused) NuvioTheme.focusRing.border(1.5.dp) else androidx.compose.foundation.BorderStroke(1.dp, SportsLook.Border), CircleShape),
            contentAlignment = Alignment.Center
        ) { LiveText(sport.icon, size = 14.sp) }
        Spacer(Modifier.width(10.dp))
        LiveText(stringResource(sport.labelRes), color = if (selected) NuvioTheme.colors.OnSecondary else Color.White, size = 13.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (count > 0) SportsBadge("$count", if (selected) NuvioTheme.colors.OnSecondary else accent, if (selected) accent else NuvioTheme.colors.OnSecondary)
    }
}

@Composable
private fun LeagueCard(
    modifier: Modifier = Modifier,
    league: League,
    hasListingChoice: Boolean,
    selected: Boolean,
    followed: Boolean,
    teamsFollowed: Int,
    inRegion: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val accent = NuvioTheme.colors.Secondary
    Row(
        Modifier
            .padding(4.dp)
            .then(modifier)
            .height(54.dp)
            .sportsFrame(focused, accent = accent, radius = 12.dp, chosen = selected)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LeagueMark(league, 30.dp)
        Spacer(Modifier.width(10.dp))
        Column {
            LiveText(league.name + if (followed) " ★" else "", color = Color.White, size = 13.sp, weight = FontWeight.ExtraBold)
            LiveText(
                listOfNotNull(
                    if (teamsFollowed > 0) stringResource(R.string.iptv_sports_teams_followed_count, teamsFollowed) else null,
                    if (hasListingChoice) stringResource(R.string.iptv_sports_schedule_plus_guide) else if (league.guideOnly) stringResource(R.string.iptv_sports_from_your_guide) else null,
                    // "inRegion" is really "shown on the Hub by default" (your region, or your
                    // own choice from the Leagues dialog) — the old wording implied a broadcast
                    // restriction that was never real, and games and scores are fetched for
                    // every league regardless of this.
                    if (!inRegion) stringResource(R.string.iptv_sports_not_on_hub) else null
                ).joinToString(" · ").ifBlank { if (league.kind == LeagueKind.EVENT) stringResource(R.string.iptv_sports_events) else stringResource(R.string.iptv_sports_teams) },
                color = SportsLook.Dim, size = 10.sp
            )
        }
    }
}

@Composable
private fun TeamGrid(
    teams: List<TeamInfo>, follows: SportsFollows, viewModel: SportsViewModel, showLeague: Boolean, modifier: Modifier = Modifier,
    /** Up from the top row of teams (search results): where the highlight goes. */
    upTarget: FocusRequester? = null
) {
    // Grouped A–Z by city / school, so long lists (134 college teams) are easy to get through.
    val groups = remember(teams) {
        teams.groupBy { (it.location ?: it.fullName).trim().firstOrNull()?.uppercaseChar()?.takeIf { c -> c.isLetter() } ?: '#' }
            .toSortedMap()
    }
    // The teams in the first row (four across): Up from them leaves the list.
    val topRow = remember(groups) { groups.values.firstOrNull()?.take(4)?.map { it.key }?.toSet().orEmpty() }
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = modifier.keepFocusWhileHeld(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 40.dp, end = 8.dp, top = 4.dp)
    ) {
        groups.forEach { (letter, list) ->
            if (teams.size > 24) item(key = "h$letter", span = { GridItemSpan(maxLineSpan) }) {
                LiveText(letter.toString(), color = NuvioTheme.colors.TextTertiary, size = 11.sp, weight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp))
            }
            items(list, key = { it.key }) { t ->
                TeamTile(t, follows.followsTeam(t.leagueId, t.id), showLeague, Modifier.focusUp(if (t.key in topRow) upTarget else null)) {
                    viewModel.repo.toggleTeam(t)
                }
            }
        }
    }
}

/** A team in Pick Your Teams: on its band in its colour, like the game cards; ★ when followed. */
@Composable
private fun TeamTile(team: TeamInfo, followed: Boolean, showLeague: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val c = bandColor(teamColor(team))
    Box(
        modifier
            .fillMaxWidth()
            .height(62.dp)
            .sportsFrame(focused, accent = NuvioTheme.colors.Secondary, radius = 12.dp, chosen = followed)
            .background(Brush.horizontalGradient(0f to c.copy(alpha = 0.92f), 0.75f to c.copy(alpha = 0.25f), 1f to c.copy(alpha = 0.05f)))
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) {
        Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            TeamLogo(team, 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                LiveText(team.name, color = Color.White, size = 13.sp, weight = FontWeight.ExtraBold)
                LiveText(
                    listOfNotNull(
                        if (showLeague) SportsCatalog.league(team.leagueId)?.short else null,
                        team.location?.takeIf { !team.name.lowercase(Locale.ROOT).contains(it.lowercase(Locale.ROOT)) },
                        team.record
                    ).joinToString(" · "),
                    color = Color.White.copy(alpha = 0.6f), size = 10.sp
                )
            }
            if (followed) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(Color(0xFFF5C400)), contentAlignment = Alignment.Center) {
                    LiveText("★", color = Color.Black, size = 10.sp, weight = FontWeight.Black)
                }
            }
        }
        if (focused) {
            LiveText(
                if (followed) stringResource(R.string.iptv_sports_following_ok_unfollow) else stringResource(R.string.iptv_sports_ok_to_follow),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.White).padding(vertical = 1.dp),
                color = SportsLook.Ink, size = 8.sp, weight = FontWeight.Black,
                align = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

/** Where ↑ goes from here (null: the usual place). */
private fun Modifier.focusUp(target: FocusRequester?): Modifier =
    if (target == null) this else focusProperties { up = target }

/**
 * Arrange My Sports: My Sports' rows top to bottom (teams, countries, leagues, names), each with
 * ▲ and ▼. The highlight stays on the button you pressed, so pressing again keeps moving the row.
 */
@Composable
internal fun ArrangeDialog(follows: SportsFollows, viewModel: SportsViewModel, onDismiss: () -> Unit) {
    val keys = remember(follows) { SportsRows.rowKeys(follows) }
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(k: String) = reqs.getOrPut(k) { FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // After a move: the same button on the row that moved.
    var refocus by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(keys, refocus) {
        val target = refocus ?: return@LaunchedEffect
        val i = keys.indexOf(target.substringAfter('#'))
        if (i >= 0) {
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == i }) runCatching { listState.scrollToItem(i) }
            delay(40)
            runCatching { req(target).requestFocus() }
        }
        refocus = null
    }
    LaunchedEffect(Unit) { delay(90); keys.firstOrNull()?.let { runCatching { req("down#$it").requestFocus() } } }
    SportsDialog(onDismiss = onDismiss, width = 620.dp) {
        LiveText(stringResource(R.string.iptv_sports_arrange_my_sports), size = 18.sp, weight = FontWeight.Bold)
        LiveText(
            stringResource(R.string.iptv_sports_arrange_hint),
            color = SportsLook.Dim, size = 12.sp, maxLines = 2
        )
        Spacer(Modifier.height(10.dp))
        if (keys.isEmpty()) {
            LiveText(stringResource(R.string.iptv_sports_arrange_empty), color = SportsLook.Dim, size = 13.sp)
        }
        LazyColumn(state = listState, modifier = Modifier.heightIn(max = 340.dp).keepFocusWhileHeld(horizontal = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(keys.size, key = { keys[it] }) { i ->
                val k = keys[i]
                Row(
                    Modifier.fillMaxWidth().clip(SportsLook.SmallShape).background(SportsLook.CardRaised)
                        .border(1.dp, SportsLook.Border, SportsLook.SmallShape)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiveText("${i + 1}", color = SportsLook.Dim, size = 12.sp, weight = FontWeight.Black, modifier = Modifier.width(26.dp))
                    ArrangeMark(k, follows)
                    Spacer(Modifier.width(10.dp))
                    LiveText(arrangeName(k, follows), size = 14.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    SportsAction(
                        "▲", modifier = Modifier.focusRequester(req("up#$k")),
                        onClick = { if (i > 0) { refocus = "up#$k"; viewModel.repo.moveRow(k, -1) } }
                    )
                    Spacer(Modifier.width(6.dp))
                    SportsAction(
                        "▼", modifier = Modifier.focusRequester(req("down#$k")),
                        onClick = { if (i < keys.size - 1) { refocus = "down#$k"; viewModel.repo.moveRow(k, 1) } }
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        SportsMenuRow(stringResource(R.string.iptv_settings_done)) { onDismiss() }
    }
}

/** The badge in front of a row's name in Arrange My Sports. */
@Composable
private fun ArrangeMark(key: String, follows: SportsFollows) {
    when {
        key.startsWith("t:") -> follows.teams.firstOrNull { "t:${it.key}" == key }?.let { t ->
            TeamLogo(TeamInfo(t.leagueId, t.teamId, t.name, t.name, t.abbr, null, t.color, null, t.logo), 24.dp)
        }
        key.startsWith("l:") -> LeagueMark(SportsCatalog.league(key.removePrefix("l:")), 22.dp)
        else -> LiveText("★", color = Color(0xFFF5C400), size = 14.sp)
    }
}

private fun arrangeName(key: String, follows: SportsFollows): String = when {
    key.startsWith("t:") -> follows.teams.firstOrNull { "t:${it.key}" == key }?.name ?: key
    key.startsWith("l:") -> SportsCatalog.league(key.removePrefix("l:"))?.name ?: key.removePrefix("l:")
    else -> "\u201C" + key.removePrefix("w:") + "\u201D"
}
