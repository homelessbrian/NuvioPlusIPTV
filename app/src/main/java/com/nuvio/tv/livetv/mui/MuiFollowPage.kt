@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.FollowedTeam
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.LeagueKind
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEventListings
import com.nuvio.tv.livetv.sports.SportsFollows
import com.nuvio.tv.livetv.sports.SportsListingSource
import com.nuvio.tv.livetv.sports.SportsSettings
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.sports.TeamInfo
import kotlinx.coroutines.delay

/*
 * Pick Your Teams and Edit League List (board 17): one full page with the two side by side as tabs.
 *   - Pick Your Teams: the sports on the left, the chosen sport's leagues across the top, the league's teams below.
 *     Every league in Edit League List is here too: those without teams (Boxing, MotoGP, darts...) are followed whole.
 *     OK on a team follows it (or stops). "Following" at the top of the left side lists everything you follow,
 *     plus teams suggested from the leagues you follow. Not a search screen: everything is reached by moving.
 *   - Edit League List: the same sports on the left, the sport's leagues as rows with a switch (on = shown in
 *     Sports). Hold OK on a league to move it up or down (its place in Sports), or to follow it.
 */

internal enum class MuiFollowTab { TEAMS, LEAGUES }

private const val FOLLOWING_KEY = "following"
private const val TEAM_COLUMNS = 4

@Composable
internal fun MuiFollowPage(vm: SportsViewModel, start: MuiFollowTab, reserveNavPill: Boolean, onClose: () -> Unit) {
    val follows by vm.follows.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(start) }
    BackHandler(onBack = onClose)

    // The sports on the left: the same ones, with the same leagues, on both tabs. Worked out again when the
    // leagues that come with the data arrive (on a new install that can be after the page opened).
    val extraVersion by vm.extraVersion.collectAsStateWithLifecycle()
    val order = remember(settings, extraVersion) { SportsCatalog.sportsOrder(settings) }
    val teamLeagues = remember(settings, follows, extraVersion) { teamLeaguesBySport(vm, settings, follows, order) }
    val listLeagues = remember(settings, extraVersion) {
        SportsCatalog.ordered(settings).groupBy { it.sport }.toList()
            .sortedBy { order.indexOf(it.first).let { i -> if (i < 0) 99 else i } }
    }
    val startSport = remember { if (start == MuiFollowTab.TEAMS && !follows.isEmpty) FOLLOWING_KEY else (teamLeagues.firstOrNull()?.first?.name ?: FOLLOWING_KEY) }
    var railKey by remember { mutableStateOf(startSport) }
    var sheet by remember { mutableStateOf<FollowSheet?>(null) }
    // The list has no "Following" entry: it starts on the first sport.
    val listKey = railKey.takeIf { k -> listLeagues.any { it.first.name == k } } ?: listLeagues.firstOrNull()?.first?.name
    val entry = remember { FocusRequester() }
    // Up and Down on the right side take its rows one at a time, up to the two tabs.
    val steps = rememberMuiSteps(stopAtEnd = true)
    LaunchedEffect(Unit) { delay(60); runCatching { entry.requestFocus() } }

    MuiScale {
        Column(
            // Level with the floating navigation pill, and starting after it, like the Sports top bar.
            Modifier.fillMaxSize().muiScreenBackground().muiSideKeysInside()
                .muiTopBarInset(reserveNavPill, 27.dp, 50.dp)
                .padding(start = MuiMargin, end = MuiMargin)
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup(),
        ) {
            // ---- the title, the two tabs and Close
            Row(Modifier.fillMaxWidth().muiNavPillInset(reserveNavPill, MuiMargin), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    MuiText(
                        if (tab == MuiFollowTab.TEAMS) stringResource(R.string.mfo_pick_your_teams) else stringResource(R.string.mfo_edit_league_list),
                        size = 28, strong = true,
                    )
                    MuiText(
                        if (tab == MuiFollowTab.TEAMS) stringResource(R.string.mfo_follow_hint) else stringResource(R.string.mfo_list_hint),
                        size = 16, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Row(Modifier.muiStep(steps, 0, free = true), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    MuiPill(stringResource(R.string.mfo_pick_your_teams), tab == MuiFollowTab.TEAMS, height = 44.dp, vector = Icons.Filled.StarBorder,
                        onClick = { tab = MuiFollowTab.TEAMS })
                    MuiPill(stringResource(R.string.mfo_edit_league_list), tab == MuiFollowTab.LEAGUES, height = 44.dp, vector = Icons.Filled.Check,
                        onClick = { tab = MuiFollowTab.LEAGUES })
                    MuiRoundButton(Icons.Filled.Close, stringResource(R.string.action_close), size = 44.dp, onClick = onClose)
                }
            }
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxSize()) {
                // ---- the sports
                val railState = rememberLazyListState()
                LazyColumn(
                    // Coming back from the right side lands on the sport that's shown, never on its neighbour.
                    Modifier.width(250.dp).fillMaxHeight().focusProperties { enter = { entry } }.focusGroup(),
                    state = railState,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp, start = 4.dp, end = 4.dp),
                ) {
                    if (tab == MuiFollowTab.TEAMS) {
                        item(key = "r:$FOLLOWING_KEY") {
                            val n = follows.teams.size + (follows.pins + follows.leagues).distinct().size + follows.words.size
                            RailItem(Icons.Filled.Star, stringResource(R.string.mfo_following), n.takeIf { it > 0 }?.toString(), railKey == FOLLOWING_KEY,
                                requester = if (railKey == FOLLOWING_KEY) entry else null) { railKey = FOLLOWING_KEY }
                        }
                        items(teamLeagues, key = { "r:${it.first.name}" }) { (sport, leagues) ->
                            val ids = leagues.mapTo(HashSet()) { it.id }
                            val n = follows.teams.count { it.leagueId in ids } + (follows.pins + follows.leagues).distinct().count { it in ids }
                            RailItem(sportVector(sport), stringResource(sport.labelRes), n.takeIf { it > 0 }?.toString(), railKey == sport.name,
                                requester = if (railKey == sport.name) entry else null) { railKey = sport.name }
                        }
                    } else {
                        items(listLeagues, key = { "l:${it.first.name}" }) { (sport, leagues) ->
                            val mine = vm.repo.followedLeagueIds(follows)
                            val on = leagues.count { SportsCatalog.isOn(it, settings, mine) }
                            RailItem(sportVector(sport), stringResource(sport.labelRes), "$on/${leagues.size}", listKey == sport.name,
                                requester = if (listKey == sport.name) entry else null) { railKey = sport.name }
                        }
                    }
                }
                Spacer(Modifier.width(26.dp))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when {
                        tab == MuiFollowTab.LEAGUES -> {
                            val pair = listLeagues.firstOrNull { it.first.name == listKey }
                            if (pair != null) LeagueListPane(vm, pair.first, pair.second, settings, follows, steps)
                        }
                        railKey == FOLLOWING_KEY -> FollowingPane(vm, follows, teamLeagues, entry, steps) { sheet = it }
                        else -> {
                            val pair = teamLeagues.firstOrNull { it.first.name == railKey }
                            if (pair != null) TeamsPane(vm, pair.first, pair.second, follows, steps) { sheet = it }
                        }
                    }
                    when (sheet) {
                        FollowSheet.NAME -> MuiTextPrompt(
                            title = stringResource(R.string.iptv_sports_follow_a_name_title), initial = "",
                            hint = stringResource(R.string.iptv_sports_follow_a_name_hint),
                            onDone = { name -> sheet = null; vm.repo.addWord(name) },
                            onClose = { sheet = null },
                        )
                        FollowSheet.TITLES -> ExcludedTitles(vm, follows) { sheet = null }
                        null -> Unit
                    }
                }
            }
        }
    }
}

/** Each sport's leagues, all of them: the ones on in Sports first, women's after men's; football's big ones first. */
private fun teamLeaguesBySport(vm: SportsViewModel, settings: SportsSettings, follows: SportsFollows, order: List<Sport>): List<Pair<Sport, List<League>>> {
    val onNow = vm.repo.activeLeagues(settings, follows).mapTo(HashSet()) { it.id }
    val ordered = SportsCatalog.ordered(settings)
    val rank = ordered.withIndex().associate { (i, l) -> l.id to i }
    val custom = settings.leagueOrder.toSet()
    return ordered.groupBy { it.sport }.toList()
        .sortedBy { order.indexOf(it.first).let { i -> if (i < 0) 99 else i } }
        .map { (sport, list) ->
            sport to list.sortedWith(compareBy(
                { l: League -> if (l.women) 1 else 0 },
                { l: League -> if (l.id in onNow || l.id in custom) 0 else 1 },
                { l: League -> if (sport == Sport.FOOTBALL && l.id !in custom) MuiTopFootball.indexOf(l.id).let { if (it < 0) 99 else it } else 0 },
                { l: League -> rank[l.id] ?: 9_999 },
            ))
        }
}

// ------------------------------------------------------------------ the left side

@Composable
private fun RailItem(icon: ImageVector, label: String, count: String?, selected: Boolean, requester: FocusRequester?, onPick: () -> Unit) {
    MuiFocusBox(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), scale = 1f, requester = requester,
        // Moving onto a sport shows it (the tabs of the game page work the same way).
        onFocusChange = { if (it) onPick() }, onClick = onPick,
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp))
                .background(if (focused) Mui.Focus else if (selected) Mui.Raised else Color.Transparent)
                .drawBehind { if (selected) drawRect(Mui.accent, Offset(0f, size.height * 0.22f), Size(4.dp.toPx(), size.height * 0.56f)) }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = if (selected) Mui.accent else Mui.Dim, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
            MuiText(label, size = 18, strong = selected, color = if (selected || focused) Mui.Text else Color(0xFFCFD5DF), modifier = Modifier.weight(1f))
            if (count != null) MuiText(count, size = 14, color = Mui.Dim)
        }
    }
}

// ------------------------------------------------------------------ Pick Your Teams

/** Whether [league] is followed whole, not just through one of its teams. */
private fun followsWhole(league: League, follows: SportsFollows): Boolean = league.id in follows.pins || league.id in follows.leagues

/** Follows the whole [league], or stops. */
private fun toggleWhole(vm: SportsViewModel, league: League, follows: SportsFollows) {
    // Followed with the old "every game" (league) switch: turned off there; otherwise the pin.
    if (league.id in follows.leagues) vm.repo.toggleLeague(league.id)
    if (league.id in follows.pins || league.id !in follows.leagues) vm.repo.togglePin(league.id)
}

@Composable
private fun TeamsPane(vm: SportsViewModel, sport: Sport, leagues: List<League>, follows: SportsFollows, steps: MuiSteps, onSheet: (FollowSheet) -> Unit) {
    var leagueId by remember(sport) { mutableStateOf(leagues.firstOrNull()?.id) }
    val league = leagues.firstOrNull { it.id == leagueId } ?: leagues.firstOrNull() ?: return
    val pillReq = remember(sport) { FocusRequester() }
    Column(Modifier.fillMaxSize()) {
        // ---- the leagues across the top (a league is shown as soon as it's highlighted)
        LazyRow(
            Modifier.muiStep(steps, 1).fillMaxWidth().muiEdgeFade(start = 0.dp, end = muiFade(small = true)).focusProperties { enter = { pillReq } }.focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(start = 4.dp, end = 60.dp, top = 6.dp, bottom = 6.dp),
        ) {
            items(leagues, key = { it.id }) { l ->
                val has = l.id in follows.pins || l.id in follows.leagues || follows.teams.any { it.leagueId == l.id }
                LeaguePill(l, l.id == league.id, has, if (l.id == league.id) pillReq else null) { leagueId = l.id }
            }
        }
        Spacer(Modifier.height(14.dp))
        // ---- the league: follow every game
        val every = followsWhole(league, follows)
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val origin = remember(league.id) { leagueOrigin(league) }
            if (origin.label.isNotEmpty()) {
                if (origin.flag != null) MuiFlag(origin.flag, 26.dp) else MuiGlobe(26.dp)
                Spacer(Modifier.width(12.dp))
            }
            MuiText(league.name, size = 22, strong = true, modifier = Modifier.weight(1f))
            MuiPill(
                if (every) stringResource(R.string.mfo_following_every_game) else stringResource(R.string.mfo_follow_every_game), every,
                modifier = Modifier.muiStep(steps, 2), height = 40.dp, vector = if (every) Icons.Filled.Check else Icons.Filled.Add,
                onClick = { toggleWhole(vm, league, follows) },
            )
        }
        Spacer(Modifier.height(12.dp))
        // ---- a league of events or guide shows: names to look for, titles to leave out, and which listings it shows
        if (league.guideOnly || league.kind == LeagueKind.EVENT) {
            NamesAndTitles(steps, 3, onSheet)
            Spacer(Modifier.height(16.dp))
        }
        ListingSourceRow(vm, league, follows, steps)
        // ---- its teams
        val teams by produceState<List<TeamInfo>?>(null, league.id) {
            value = null
            // Found in the guide: there's no list of teams to ask for.
            if (league.guideOnly) { value = emptyList(); return@produceState }
            // A short wait, so moving along the leagues doesn't fetch every one passed.
            delay(300)
            value = runCatching { vm.teams(league) }.getOrDefault(emptyList()).sortedBy { it.name.lowercase() }
        }
        val list = teams
        val grid = rememberMuiGridRows()
        when {
            list == null -> MuiText(stringResource(R.string.mfo_loading_teams), size = 16, color = Mui.Dim, modifier = Modifier.padding(4.dp))
            list.isEmpty() -> MuiText(stringResource(R.string.mfo_no_teams), size = 16, color = Mui.Dim, maxLines = 2, modifier = Modifier.padding(4.dp))
            else -> LazyColumn(
                Modifier.muiStep(steps, 5, free = true).fillMaxSize().focusGroup(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 60.dp),
            ) {
                teamGrid("t:${league.id}", list, follows, grid, MuiRowCount()) { vm.repo.toggleTeam(it) }
            }
        }
    }
}

private fun LazyListScope.teamGrid(
    prefix: String, list: List<TeamInfo>, follows: SportsFollows, grid: MuiGridRows, count: MuiRowCount, outlined: Boolean = false,
    requesterFor: (TeamInfo) -> FocusRequester? = { null },
    /** Rows keep their place while the teams in them change, so the highlight stays put. */
    byPlace: Boolean = false, onClick: (TeamInfo) -> Unit
) {
    list.chunked(TEAM_COLUMNS).forEachIndexed { i, row ->
        val at = count.next()
        item(key = if (byPlace) "$prefix:$i" else "$prefix:${row.first().key}") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEachIndexed { col, t -> TeamCard(t, follows.followedTeam(t) != null, outlined, Modifier.weight(1f).muiGridCell(grid, at, col, row.size), requesterFor(t)) { onClick(t) } }
                repeat(TEAM_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TeamCard(team: TeamInfo, followed: Boolean, outlined: Boolean, modifier: Modifier, requester: FocusRequester?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    MuiFocusBox(modifier, shape = shape, scale = 1f, requester = requester, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxWidth().height(64.dp).clip(shape)
                .background(
                    when {
                        focused -> Mui.Focus
                        followed -> Mui.accent.copy(alpha = 0.16f)
                        outlined -> Color.Transparent
                        else -> Mui.Card
                    }
                )
                .then(if (outlined && !focused && !followed) Modifier.border(1.dp, Mui.Track, shape) else Modifier)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MuiTeamLogo(team, 40.dp)
            Spacer(Modifier.width(12.dp))
            MuiText(team.name, size = 16, weight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
            when {
                followed -> Icon(Icons.Filled.Star, null, tint = Mui.accent, modifier = Modifier.size(20.dp))
                outlined -> Icon(Icons.Filled.Add, null, tint = Mui.Dim, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun LeaguePill(league: League, selected: Boolean, followed: Boolean, requester: FocusRequester?, onPick: () -> Unit) {
    MuiFocusBox(
        shape = RoundedCornerShape(50), scale = 1.04f, ringGap = if (selected) 2.dp else 0.dp, requester = requester,
        onFocusChange = { if (it) onPick() }, onClick = onPick,
    ) { _ ->
        val fg = if (selected) Mui.onAccent else Mui.Text
        Row(
            Modifier.height(44.dp).clip(RoundedCornerShape(50)).background(if (selected) Mui.accent else Mui.Card).padding(start = 8.dp, end = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val logo = rememberLeagueLogo(league)
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                if (logo != null) MuiLeagueMark(logo, 24.dp, tint = fg, fallbackText = league.short)
                else MuiText(league.short.take(3), size = 11, weight = FontWeight.Black, color = fg)
            }
            Spacer(Modifier.width(8.dp))
            MuiText(league.name, size = 16, strong = selected, color = fg)
            if (followed) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (selected) Mui.onAccent else Mui.accent))
            }
        }
    }
}

// ------------------------------------------------------------------ names, titles and listings

/** What the two buttons of [NamesAndTitles] open, over the right side of the page (as the league menu does). */
private enum class FollowSheet { NAME, TITLES }

/** "Follow a name" (a player, a driver) and "Exclude titles". */
@Composable
private fun NamesAndTitles(steps: MuiSteps, at: Int, onSheet: (FollowSheet) -> Unit) {
    Row(Modifier.muiStep(steps, at).fillMaxWidth().padding(start = 4.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        MuiPill(stringResource(R.string.iptv_sports_follow_a_name_title), false, height = 40.dp, vector = Icons.Filled.Add, onClick = { onSheet(FollowSheet.NAME) })
        MuiPill(stringResource(R.string.iptv_sports_exclude_titles), false, height = 40.dp, vector = Icons.Filled.VisibilityOff, onClick = { onSheet(FollowSheet.TITLES) })
    }
}

/** The guide titles left out of Sports: add one, or pick one to edit or remove it. */
@Composable
private fun ExcludedTitles(vm: SportsViewModel, follows: SportsFollows, onClose: () -> Unit) {
    var picked by remember { mutableStateOf<String?>(null) }
    var typing by remember { mutableStateOf(false) }
    val title = picked
    when {
        typing -> MuiTextPrompt(
            title = stringResource(if (title == null) R.string.iptv_sports_exclude_a_title else R.string.iptv_sports_edit_excluded_title),
            initial = title.orEmpty(), hint = stringResource(R.string.iptv_sports_exclude_title_hint),
            onDone = { text ->
                vm.repo.updateFollows { it.withExcludedGuideTitle(title, text) }
                typing = false; picked = null
            },
            onClose = { typing = false },
        )
        title != null -> MuiMenu(
            title = title, onClose = { picked = null },
            items = listOf(
                MuiItem(stringResource(R.string.home_rows_edit), icon = Icons.Filled.Edit) { typing = true },
                MuiItem(stringResource(R.string.iptv_network_remove), icon = Icons.Filled.Close) {
                    vm.repo.updateFollows { it.withoutExcludedGuideTitle(title) }
                    picked = null
                },
            ),
        )
        else -> MuiMenu(
            title = stringResource(R.string.iptv_sports_excluded_guide_titles),
            subtitle = stringResource(R.string.iptv_sports_excluded_guide_titles_hint), onClose = onClose,
            items = listOf(MuiItem(stringResource(R.string.iptv_sports_add_a_title), icon = Icons.Filled.Add) { typing = true }) +
                follows.excludedGuideTitles.map { t -> MuiItem(t) { picked = t } },
        )
    }
}

/** Which event cards a league found in the guide shows: the schedule's, the guide's, or both. */
@Composable
private fun ListingSourceRow(vm: SportsViewModel, league: League, follows: SportsFollows, steps: MuiSteps) {
    val scheduled by vm.listingSourceLeagues.collectAsStateWithLifecycle()
    val available = SportsEventListings.hasSourceChoice(league) || (league.guideOnly && league.id in scheduled) || league.id in follows.listingSources
    // Going back to Both must not take away the button that has the highlight.
    var seen by remember(league.id) { mutableStateOf(available) }
    LaunchedEffect(league.id, available) { if (available) seen = true }
    if (!available && !seen) return
    val source = follows.listingSource(league.id)
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 16.dp)) {
        MuiText(stringResource(R.string.iptv_sports_event_listings), size = 16, strong = true)
        Row(Modifier.muiStep(steps, 4).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            listOf(
                SportsListingSource.SCHEDULE to stringResource(R.string.iptv_sports_scheduled_events),
                SportsListingSource.GUIDE to stringResource(R.string.iptv_sports_tv_guide_listings),
                SportsListingSource.BOTH to stringResource(R.string.iptv_sports_both),
            ).forEach { (choice, label) ->
                MuiPill(label, source == choice, height = 40.dp,
                    onClick = { vm.repo.updateFollows { it.withListingSource(league.id, choice) } })
            }
        }
        MuiText(stringResource(R.string.iptv_sports_event_listings_hint), size = 14, color = Mui.Dim, maxLines = 4, modifier = Modifier.padding(top = 8.dp))
    }
}

// ------------------------------------------------------------------ Following

@Composable
private fun FollowingPane(
    vm: SportsViewModel, follows: SportsFollows, teamLeagues: List<Pair<Sport, List<League>>>,
    railFocus: FocusRequester, steps: MuiSteps, onSheet: (FollowSheet) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(4.dp))
        NamesAndTitles(steps, 1, onSheet)
        Spacer(Modifier.height(10.dp))
        FollowingList(vm, follows, teamLeagues, railFocus, steps)
    }
}

@Composable
private fun FollowingList(
    vm: SportsViewModel, follows: SportsFollows, teamLeagues: List<Pair<Sport, List<League>>>,
    railFocus: FocusRequester, steps: MuiSteps
) {
    val teams = remember(follows.teams) { follows.teams.map { it.asTeam() } }
    val listState = rememberLazyListState()
    val leagueIds = remember(follows) { (follows.pins + follows.leagues).distinct() }
    val extraVersion by vm.extraVersion.collectAsStateWithLifecycle()
    val leagues = remember(leagueIds, extraVersion) { leagueIds.mapNotNull { SportsCatalog.league(it) } }
    val keys = remember(teams, leagues, follows.words) {
        FollowingKeys(teams.map { "t:${it.key}" }, leagues.map { "l:${it.id}" }, follows.words.map { "w:$it" })
    }
    val cardFocus = remember { mutableMapOf<String, FocusRequester>() }
    fun focusOf(key: String) = cardFocus.getOrPut(key) { FocusRequester() }
    var pendingFocus by remember { mutableStateOf<Pair<String, String?>?>(null) }
    fun leaving(key: String) { pendingFocus = key to keys.after(key) }
    // Removing a card can replace the entire lazy row, or its whole section. Restore
    // focus to its neighbour after the updated follows have reached the UI.
    LaunchedEffect(pendingFocus, keys) {
        val (removed, target) = pendingFocus ?: return@LaunchedEffect
        if (removed in keys) return@LaunchedEffect
        if (target == null) {
            delay(60)
            runCatching { railFocus.requestFocus() }
        } else {
            val row = keys.itemIndexOf(target, TEAM_COLUMNS)
            if (row >= 0) {
                if (listState.layoutInfo.visibleItemsInfo.none { it.index == row }) listState.scrollToItem(row)
                repeat(3) {
                    delay(60)
                    val focused = runCatching { cardFocus[target]?.requestFocus() == true }.getOrDefault(false)
                    if (focused) { pendingFocus = null; return@LaunchedEffect }
                }
            }
        }
        pendingFocus = null
    }
    // Suggestions: teams of the leagues you follow (your teams' leagues first) that you don't follow yet.
    val suggested by produceState<List<TeamInfo>>(emptyList(), follows.teams.size, leagueIds) {
        delay(400)
        val from = (follows.teams.map { it.leagueId } + leagueIds).distinct().mapNotNull { SportsCatalog.league(it) }.filter { it.kind == com.nuvio.tv.livetv.sports.LeagueKind.TEAMS }.take(3)
        val out = ArrayList<TeamInfo>()
        for (l in from) {
            val list = runCatching { vm.teams(l) }.getOrDefault(emptyList())
            list.filter { follows.followedTeam(it) == null }.take(4).forEach { if (out.none { o -> o.id == it.id }) out.add(it) }
            if (out.size >= 8) break
        }
        value = out.take(8)
    }
    if (follows.isEmpty) {
        MuiText(stringResource(R.string.mfo_nothing_yet), size = 18, color = Mui.Dim, maxLines = 3, modifier = Modifier.padding(4.dp))
        return
    }
    val grid = rememberMuiGridRows()
    LazyColumn(
        Modifier.muiStep(steps, 2, free = true).fillMaxSize().focusGroup(),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 60.dp),
    ) {
        val count = MuiRowCount()
        if (teams.isNotEmpty()) {
            item(key = "h:teams") { PaneHeading(stringResource(R.string.mfo_teams_n, teams.size), stringResource(R.string.mfo_ok_unfollows)) }
            teamGrid("f", teams, follows, grid, count, requesterFor = { team -> focusOf("t:${team.key}") }) { team ->
                leaving("t:${team.key}")
                vm.repo.toggleTeam(team)
            }
        }
        if (leagues.isNotEmpty()) {
            item(key = "h:leagues") { PaneHeading(stringResource(R.string.mfo_leagues_n, leagues.size), if (teams.isEmpty()) stringResource(R.string.mfo_ok_unfollows) else null) }
            leagues.chunked(TEAM_COLUMNS).forEach { row ->
                val at = count.next()
                item(key = "fl:${row.first().id}") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEachIndexed { col, l ->
                            FollowedLeagueCard(l, Modifier.weight(1f).muiGridCell(grid, at, col, row.size), focusOf("l:${l.id}")) {
                                leaving("l:${l.id}")
                                if (l.id in follows.leagues) vm.repo.toggleLeague(l.id)
                                if (l.id in follows.pins) vm.repo.togglePin(l.id)
                            }
                        }
                        repeat(TEAM_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (follows.words.isNotEmpty()) {
            item(key = "h:words") { PaneHeading(stringResource(R.string.mfo_names_n, follows.words.size), null) }
            follows.words.chunked(TEAM_COLUMNS).forEach { row ->
                val at = count.next()
                item(key = "fw:${row.first()}") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEachIndexed { col, w -> WordCard(w, Modifier.weight(1f).muiGridCell(grid, at, col, row.size), focusOf("w:$w")) { leaving("w:$w"); vm.repo.removeWord(w) } }
                        repeat(TEAM_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (suggested.isNotEmpty()) {
            item(key = "h:sug") { PaneHeading(stringResource(R.string.mfo_suggested), null) }
            teamGrid("s", suggested, follows, grid, count, outlined = true, byPlace = true) { vm.repo.toggleTeam(it) }
        }
    }
}

/** Everything on the Following list, in its order. Each kind that has any gets a heading, then rows of cards. */
internal data class FollowingKeys(val teams: List<String>, val leagues: List<String>, val words: List<String>) {
    private val kinds get() = listOf(teams, leagues, words)

    operator fun contains(key: String) = kinds.any { key in it }

    /** Who gets the highlight when [key] is unfollowed: the next of its kind, the one before, else the nearest other kind (null: nothing left). */
    fun after(key: String): String? {
        val kind = kinds.indexOfFirst { key in it }
        if (kind < 0) return null
        val at = kinds[kind].indexOf(key)
        return kinds[kind].getOrNull(at + 1) ?: kinds[kind].getOrNull(at - 1)
            ?: kinds.drop(kind + 1).firstNotNullOfOrNull { it.firstOrNull() }
            ?: kinds.take(kind).asReversed().firstNotNullOfOrNull { it.lastOrNull() }
    }

    /** Which item of the list holds [key]'s row, or -1. */
    fun itemIndexOf(key: String, columns: Int): Int {
        var start = 0
        for (kind in kinds) {
            if (kind.isEmpty()) continue
            val at = kind.indexOf(key)
            if (at >= 0) return start + 1 + at / columns
            start += 1 + (kind.size + columns - 1) / columns
        }
        return -1
    }
}

private fun FollowedTeam.asTeam(): TeamInfo = TeamInfo(leagueId, teamId, name, name, abbr, null, color, null, logo)

@Composable
private fun PaneHeading(text: String, hint: String?) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        MuiText(text.uppercase(), size = 14, weight = FontWeight.Bold, color = Color(0xFF8F98A8), modifier = Modifier.weight(1f))
        if (hint != null) MuiText(hint, size = 14, color = Mui.Dim)
    }
}

@Composable
private fun FollowedLeagueCard(league: League, modifier: Modifier, requester: FocusRequester, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    MuiFocusBox(modifier, shape = shape, scale = 1f, requester = requester, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxWidth().height(64.dp).clip(shape).background(if (focused) Mui.Focus else Mui.accent.copy(alpha = 0.16f)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val logo = rememberLeagueLogo(league)
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                if (logo != null) MuiLeagueMark(logo, 34.dp, fallbackText = league.short)
                else MuiText(league.short.take(4), size = 13, weight = FontWeight.Black)
            }
            Spacer(Modifier.width(12.dp))
            MuiText(league.name, size = 16, weight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.Star, null, tint = Mui.accent, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun WordCard(word: String, modifier: Modifier, requester: FocusRequester, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    MuiFocusBox(modifier, shape = shape, scale = 1f, requester = requester, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxWidth().height(64.dp).clip(shape).background(if (focused) Mui.Focus else Mui.accent.copy(alpha = 0.16f)).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MuiText(word, size = 16, weight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.Star, null, tint = Mui.accent, modifier = Modifier.size(20.dp))
        }
    }
}

// ------------------------------------------------------------------ Edit League List

@Composable
private fun LeagueListPane(vm: SportsViewModel, sport: Sport, leagues: List<League>, settings: SportsSettings, follows: SportsFollows, steps: MuiSteps) {
    val mine = remember(follows) { vm.repo.followedLeagueIds(follows) }
    var moving by remember { mutableStateOf<League?>(null) }
    val on = leagues.count { SportsCatalog.isOn(it, settings, mine) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                MuiText(stringResource(sport.labelRes), size = 22, strong = true)
                MuiText(stringResource(R.string.mfo_on_of, on, leagues.size), size = 15, color = Mui.Dim)
            }
            Row(Modifier.muiStep(steps, 1), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                MuiPill(stringResource(R.string.mfo_turn_all_on), false, height = 40.dp,
                    onClick = { vm.repo.updateSettings { SportsCatalog.setShown(leagues, true, mine, it) } })
                MuiPill(stringResource(R.string.mfo_turn_all_off), false, height = 40.dp,
                    onClick = { vm.repo.updateSettings { SportsCatalog.setShown(leagues, false, mine, it) } })
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            Modifier.muiStep(steps, 2, free = true).fillMaxSize().focusGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 60.dp),
        ) {
            itemsIndexed(leagues, key = { _, l -> l.id }) { _, l ->
                val isOn = SportsCatalog.isOn(l, settings, mine)
                // On only because of a team you follow: the row says which.
                val because = remember(l.id, isOn, settings, follows) {
                    if (!isOn || SportsCatalog.shown(l, settings)) emptyList() else SportsCatalog.teamsBehind(l.id, follows)
                }
                LeagueSwitchRow(
                    l, on = isOn, following = followsWhole(l, follows), because = because.joinToString(", ") { it.name },
                    onLong = { moving = l },
                    onClick = { vm.repo.updateSettings { SportsCatalog.withOn(l, !isOn, mine, it) } },
                )
            }
        }
    }
    moving?.let { l ->
        val i = leagues.indexOfFirst { it.id == l.id }
        MuiReorderMenu(
            title = l.name, subtitle = stringResource(R.string.mfo_order_in_sports),
            backLabel = stringResource(R.string.mfo_move_up), forwardLabel = stringResource(R.string.mfo_move_down),
            canBack = i > 0, canForward = i in 0 until leagues.lastIndex,
            onMove = { by -> vm.repo.updateSettings { SportsCatalog.moveLeague(l, by, leagues, it) } },
            onClose = { moving = null },
            // On in Sports and followed are two things: following is offered here too.
            extra = listOf(
                if (followsWhole(l, follows)) MuiItem(stringResource(R.string.mui_stop_following_league, l.short), hint = stringResource(R.string.mui_league_off_hint), icon = Icons.Filled.Star) {
                    toggleWhole(vm, l, follows); moving = null
                } else MuiItem(stringResource(R.string.mfo_follow_every_game), icon = Icons.Filled.StarBorder) {
                    toggleWhole(vm, l, follows); moving = null
                },
            ),
        )
    }
}

@Composable
private fun LeagueSwitchRow(league: League, on: Boolean, following: Boolean, because: String, onLong: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    MuiFocusBox(Modifier.fillMaxWidth(), shape = shape, scale = 1f, onLong = onLong, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxWidth().height(58.dp).clip(shape).background(if (focused) Mui.Focus else Color.Transparent).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val logo = rememberLeagueLogo(league)
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(if (on) Color(0xFFE6E8EC) else Mui.Raised),
                contentAlignment = Alignment.Center,
            ) {
                if (logo != null) MuiLeagueMark(logo, 24.dp, tint = if (on) Color(0xFF16243F) else Mui.Dim, fallbackText = league.short)
                else MuiText(league.short.take(3), size = 10, weight = FontWeight.Black, color = if (on) Color(0xFF16243F) else Mui.Dim)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                MuiText(league.name, size = 18, weight = FontWeight.SemiBold, color = if (on) Mui.Text else Mui.Dim)
                val detail = when {
                    following -> stringResource(R.string.mfo_following)
                    because.isNotEmpty() -> stringResource(R.string.mfo_on_because, because)
                    league.guideOnly -> stringResource(R.string.mfo_from_your_guide)
                    else -> null
                }
                if (detail != null) MuiText(detail, size = 13, color = Mui.Dim)
            }
            MuiSwitch(on)
        }
    }
}

/** The design's small switch: the accent colour with the knob on the right when on, grey with it on the left when off. */
@Composable
internal fun MuiSwitch(on: Boolean) {
    Box(
        Modifier.width(44.dp).height(24.dp).clip(RoundedCornerShape(50)).background(if (on) Mui.accent else Mui.Track),
    ) {
        Box(
            Modifier.padding(3.dp).size(18.dp).offset(x = if (on) 20.dp else 0.dp)
                .clip(CircleShape).background(if (on) Mui.onAccent else Color(0xFF8F98A8)),
        )
    }
}
