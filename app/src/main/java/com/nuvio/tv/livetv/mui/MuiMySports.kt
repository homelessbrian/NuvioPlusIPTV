package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsFollows
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.sports.Standings
import com.nuvio.tv.livetv.sports.StandingsRow
import com.nuvio.tv.livetv.sports.cornerStatus
import com.nuvio.tv.livetv.sports.rememberScoringPlays
import com.nuvio.tv.livetv.sports.startLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

/*
 * My Sports' top half (board 19): the game the highlight is on, big — its score, the scorers, and
 * where it's on — and beside it its league's table around the two teams (your teams shaded). It
 * follows the highlight across the rows below, and starts on the first live or next game.
 */

/** Board 19: the spotlight is 292 of 720 px tall. */
/** The top of My Sports (the highlighted game, or the video window while one plays): short enough for two rows of games under it. */
internal val SPOTLIGHT_H: Dp = 160.dp

@Composable
internal fun MuiMySpotlight(
    vm: SportsViewModel,
    ev: SportsEvent,
    follows: SportsFollows,
    matches: Map<String, List<ChannelMatch>>,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    modifier: Modifier = Modifier,
) {
    // The highlight moves fast along a row: the scorers and the table follow once it settles.
    var settled by remember { mutableStateOf(ev) }
    LaunchedEffect(ev.id) { delay(450); settled = ev }
    val league = SportsCatalog.league(ev.leagueId)
    val st by produceState<Standings?>(null, settled.leagueId) {
        value = null
        val l = SportsCatalog.league(settled.leagueId)
        value = l?.takeIf { vm.repo.mayHaveTable(it) }?.let { runCatching { vm.repo.standings(it.id) }.getOrNull() }
    }
    Row(modifier.fillMaxWidth().height(SPOTLIGHT_H), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        SpotlightCard(vm, ev, settled, league, matches[ev.id].orEmpty(), now, use24h, hideScores, Modifier.weight(1f).fillMaxHeight())
        val table = st
        if (!hideScores && table != null) SpotlightTable(ev, table, follows, Modifier.width(360.dp).fillMaxHeight())
    }
}

@Composable
private fun SpotlightCard(
    vm: SportsViewModel, ev: SportsEvent, settled: SportsEvent, league: com.nuvio.tv.livetv.sports.League?, channels: List<ChannelMatch>,
    now: Long, use24h: Boolean, hideScores: Boolean, modifier: Modifier,
) {
    val ctx = LocalContext.current
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val two = sides.size == 2 && sport != Sport.TENNIS
    val c1 = if (two) rememberTeamPaint(sides[0].team) else officialLeagueColor(league)
    val c2 = if (two) rememberTeamPaint(sides[1].team) else companion(officialLeagueColor(league))
    // Scorers: the scoring plays of the game the highlight settled on.
    val plays = rememberScoringPlays(settled, hideScores, vm)
    // One line across: both crests and the score on the left, the game's details beside them.
    Row(
        modifier.clip(RoundedCornerShape(20.dp)).sportsGradient(c1, c2).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        if (two) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MuiTeamLogo(sides[0].team, 66.dp)
                MuiText(if (ev.hasScore && !hideScores) "${sides[0].score} – ${sides[1].score}" else "vs", size = 38, weight = FontWeight.Black)
                MuiTeamLogo(sides[1].team, 66.dp)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val status = when (ev.state) {
                    GameState.LIVE -> listOf(stringResource(R.string.mpb_live).uppercase(Locale.getDefault()), ev.status).filter { !it.isNullOrBlank() }.joinToString(" · ")
                    GameState.PRE -> startLabel(ctx, ev, use24h)
                    else -> cornerStatus(ctx, ev, use24h, hideScores).uppercase(Locale.getDefault())
                }
                if (ev.state == GameState.LIVE) MuiLiveTag(text = status) else SpotlightChip(status)
                league?.let { SpotlightChip(it.name) }
            }
            val title = if (sides.size == 2) "${sides[0].team.name} ${if (sport.homeFirst) "vs" else "at"} ${sides[1].team.name}" else ev.title
            MuiText(title, size = 22, strong = true, maxLines = if (two) 1 else 2)
            if (settled.id == ev.id && plays.isNotEmpty()) {
                val line = plays.asReversed().take(4).joinToString(" · ") { p -> listOfNotNull(p.text.takeIf { it.isNotBlank() }, p.clock.takeIf { it.isNotBlank() }).joinToString(" ") }
                if (line.isNotBlank()) MuiText(line, size = 14, color = Color(0xFFCFD5DF), maxLines = 1)
            } else if (sides.size != 2 && !ev.subtitle.isNullOrBlank()) MuiText(ev.subtitle, size = 14, color = Color(0xFFCFD5DF), maxLines = 1)
            val mine = channels.sortedByDescending { it.score }
            if (mine.isNotEmpty() && ev.state != GameState.POST) {
                val first = stringResource(R.string.msp_on_channel, shortChannelName(mine[0].channel.name))
                MuiText(if (mine.size > 1) "$first · " + stringResource(R.string.iptv_sports_network_plus_more, mine.size - 1) else first, size = 14, color = Color(0xFFCFD5DF), maxLines = 1)
            } else if (ev.broadcasts.isNotEmpty()) MuiText(ev.broadcasts.joinToString(" · "), size = 14, color = Color(0xFFCFD5DF), maxLines = 1)
        }
    }
}

@Composable
internal fun SpotlightChip(text: String) {
    MuiText(text, size = 13, strong = true, modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x80000000)).padding(horizontal = 10.dp, vertical = 4.dp))
}

@Composable
internal fun SpotlightTable(ev: SportsEvent, st: Standings, follows: SportsFollows, modifier: Modifier) {
    val league = SportsCatalog.league(ev.leagueId)
    val teams = ev.sides.map { it.team }
    fun isGame(r: StandingsRow) = teams.any { t -> r.id == t.id || r.name.equals(t.name, true) || r.shortName.equals(t.name, true) }
    fun isMine(r: StandingsRow) = follows.teams.any { it.leagueId == ev.leagueId && (it.teamId == r.id) }
    val group = st.groups.firstOrNull { g -> g.rows.any { isGame(it) } } ?: st.groups.firstOrNull() ?: return
    val ptsKey = st.columns.lastOrNull()?.key
    val idx = group.rows.indices.filter { isGame(group.rows[it]) }
    // Five rows around the game's teams (seven before the top of My Sports was made shorter).
    val from = if (idx.isEmpty()) 0 else (idx.min() - 1).coerceIn(0, (group.rows.size - 5).coerceAtLeast(0))
    val rows = group.rows.drop(from).take(5)
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(Mui.Card).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        MuiText(stringResource(R.string.msp_league_table, (if (st.groups.size > 1) group.name else league?.name ?: "")).uppercase(Locale.getDefault()),
            size = 12, strong = true, color = Color(0xFF8F98A8), modifier = Modifier.padding(bottom = 2.dp), maxLines = 1)
        rows.forEach { r ->
            val shade = isGame(r) || isMine(r)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (shade) Mui.accent.copy(alpha = 0.16f) else Color.Transparent).padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MuiText("${r.pos}", size = 14, color = if (shade) Mui.Text else Mui.Dim, modifier = Modifier.width(26.dp))
                MuiText(r.shortName.ifBlank { r.name }, size = 14, strong = shade, modifier = Modifier.weight(1f), maxLines = 1)
                ptsKey?.let { k -> MuiText(r.values[k] ?: "", size = 14, strong = true) }
            }
        }
    }
}

/**
 * Board 34: while a channel plays in the Sports video window, the top of My Sports is that window and the game it
 * shows (NOW PLAYING: its status, score, title and the channel), with Full screen, Game page and Stop.
 */
@Composable
internal fun MuiMyNowPlaying(
    vm: SportsViewModel,
    events: List<SportsEvent>,
    matches: Map<String, List<ChannelMatch>>,
    playingKey: String?,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    onFullScreen: () -> Unit,
    onGamePage: (SportsEvent, FocusRequester) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val evId = remember(playingKey, events, matches, now / 60_000L) { com.nuvio.tv.livetv.sports.playingEventId(playingKey, events, matches, now) }
    val ev = events.firstOrNull { it.id == evId }
    val match = ev?.let { e -> matches[e.id]?.firstOrNull { it.channel.key == playingKey } }
    // Not one of today's games (a regular show started from the guide, a catch-up): the channel and its show instead.
    val other = rememberWindowShow(vm, now)
    val channelName = match?.channel?.name ?: matches.values.asSequence().flatten().firstOrNull { it.channel.key == playingKey }?.channel?.name
        ?: other?.channel?.name
    val league = ev?.let { SportsCatalog.league(it.leagueId) }
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev?.ordered(sport).orEmpty()
    val two = sides.size == 2 && sport != Sport.TENNIS
    val c1 = if (two) rememberTeamPaint(sides[0].team) else officialLeagueColor(league)
    val c2 = if (two) rememberTeamPaint(sides[1].team) else companion(officialLeagueColor(league))
    // As tall as the top of My Sports so two rows of games still fit under it: a 16:9 window, Now playing beside it.
    Row(modifier.fillMaxWidth().height(SPOTLIGHT_H), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Box(Modifier.width(SPOTLIGHT_H * 16f / 9f).fillMaxHeight()) {
            MuiSportsVideo(vm, Modifier.fillMaxSize())
            if (channelName != null) Row(
                Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(50)).background(Color(0x9E000000)).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Mui.Live))
                Spacer(Modifier.width(6.dp))
                MuiText(shortChannelName(channelName), size = 13, weight = FontWeight.Bold, maxLines = 1)
            }
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).sportsGradient(c1, c2).padding(horizontal = 22.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (ev != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MuiText(stringResource(R.string.msp_now_playing).uppercase(Locale.getDefault()), size = 12, strong = true, color = Color(0xFFCFD5DF))
                    val status = when (ev.state) {
                        GameState.LIVE -> listOf(stringResource(R.string.mpb_live).uppercase(Locale.getDefault()), ev.status).filter { !it.isNullOrBlank() }.joinToString(" · ")
                        GameState.PRE -> startLabel(ctx, ev, use24h)
                        else -> cornerStatus(ctx, ev, use24h, hideScores).uppercase(Locale.getDefault())
                    }
                    if (ev.state == GameState.LIVE) MuiLiveTag(text = status) else SpotlightChip(status)
                    league?.let { SpotlightChip(it.name) }
                }
                // Crests, score and the game's name on one line, the channel under the name.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (two) {
                        MuiTeamLogo(sides[0].team, 42.dp)
                        MuiText(if (ev.hasScore && !hideScores) "${sides[0].score} – ${sides[1].score}" else "vs", size = 30, weight = FontWeight.Black)
                        MuiTeamLogo(sides[1].team, 42.dp)
                    }
                    Column(Modifier.weight(1f)) {
                        val title = if (sides.size == 2) "${sides[0].team.name} ${if (sport.homeFirst) "vs" else "at"} ${sides[1].team.name}" else ev.title
                        MuiText(title, size = 19, strong = true, maxLines = 1)
                        if (channelName != null) {
                            val q = match?.quality
                            MuiText(stringResource(R.string.msp_on_channel, shortChannelName(channelName)) + (q?.let { " · $it" } ?: ""), size = 13, color = Color(0xFFCFD5DF), maxLines = 1)
                        }
                    }
                }
            } else if (other != null) {
                // A channel that isn't one of today's games (from the guide, a league network, picked by hand):
                // the channel and the show on it, like the guide's info.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MuiText(stringResource(R.string.msp_now_playing).uppercase(Locale.getDefault()), size = 12, strong = true, color = Color(0xFFCFD5DF))
                    if (other.catchup) SpotlightChip(stringResource(R.string.iptv_guide_catch_up).uppercase(Locale.getDefault()))
                    else MuiLiveTag(text = stringResource(R.string.mpb_live).uppercase(Locale.getDefault()))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MuiLogo(other.channel.logo ?: other.channel.logoBackup, 36.dp, name = other.channel.name)
                    Column(Modifier.weight(1f)) {
                        MuiText(other.channel.name, size = 19, strong = true, maxLines = 1)
                        val times = if (other.startMs != null && other.stopMs != null)
                            com.nuvio.tv.livetv.ui.formatClock(other.startMs, use24h) + " – " + com.nuvio.tv.livetv.ui.formatClock(other.stopMs, use24h) else null
                        val line = listOfNotNull(other.title, times).joinToString(" · ")
                        if (line.isNotBlank()) MuiText(line, size = 13, color = Color(0xFFCFD5DF), maxLines = 1)
                    }
                }
            } else {
                MuiText(stringResource(R.string.msp_now_playing).uppercase(Locale.getDefault()), size = 12, strong = true, color = Color(0xFFCFD5DF))
                MuiText(channelName ?: "", size = 19, strong = true, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MuiPill(stringResource(R.string.msp_full_screen), selected = true, height = 36.dp, vector = Icons.Filled.Fullscreen, onClick = onFullScreen)
                if (ev != null) {
                    val opener = remember { FocusRequester() }
                    MuiPill(stringResource(R.string.msp_game_page), selected = false, height = 36.dp, off = Color(0x73000000),
                        requester = opener, onClick = { onGamePage(ev, opener) })
                }
                MuiPill(stringResource(R.string.msp_stop), selected = false, height = 36.dp, off = Color(0x73000000), onClick = onStop)
            }
        }
    }
}

/** What plays in the Sports video window when it isn't one of Sports' games: the channel and its show on now, or the catch-up. */
internal class WindowShow(
    val channel: com.nuvio.tv.livetv.model.LiveChannel,
    val title: String?,
    val startMs: Long?,
    val stopMs: Long?,
    val catchup: Boolean,
)

/** The channel in the window and what's on it (null: nothing plays). Read from the guide's now/next listings. */
@Composable
internal fun rememberWindowShow(vm: SportsViewModel, now: Long): WindowShow? {
    val state by vm.windowChannelState.collectAsStateWithLifecycle()
    val programs by vm.guidePrograms.collectAsStateWithLifecycle()
    val offset by remember(vm) { vm.liveSettings.map { it.epgOffsetMinutes }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = 0)
    val channel = vm.windowChannel(state.first)
    val catchupTitle = state.second
    val generation by vm.windowGuideGeneration.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(channel?.key, catchupTitle, offset, now / 60_000L, generation) {
        if (catchupTitle == null) channel?.key?.let(vm::requestWindowChannel)
    }
    val show = remember(programs, channel?.key, now / 60_000L, offset, catchupTitle) {
        if (channel == null || catchupTitle != null) null else vm.showOnNow(programs, channel.key, now, offset)
    }
    if (channel == null) return null
    return if (catchupTitle != null) WindowShow(channel, catchupTitle, null, null, catchup = true)
    else WindowShow(channel, show?.title, show?.startMs, show?.stopMs, catchup = false)
}
