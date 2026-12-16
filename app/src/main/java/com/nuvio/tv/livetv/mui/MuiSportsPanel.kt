package com.nuvio.tv.livetv.mui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsFollows
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.sports.Standings
import com.nuvio.tv.livetv.sports.cornerStatus
import com.nuvio.tv.livetv.sports.rememberScoringPlays
import com.nuvio.tv.livetv.sports.startLabel
import com.nuvio.tv.livetv.ui.formatClock
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * The panel on the right of All Events, a sport's page and a league's page (boards 35–37).
 *
 * Nothing playing: it follows the highlighted game: its score band, how many of your channels have it ("Hold OK to watch
 * it here"), and the league table with both teams marked; a cup game or a fight (no table) lists your channels with
 * what each shows instead. While something plays in the Sports video window (and the window is on in Sports
 * settings): the window, the game that plays, its latest scoring and the channel it plays on.
 */
@Composable
internal fun MuiSportsSidePanel(
    vm: SportsViewModel,
    highlighted: SportsEvent?,
    events: List<SportsEvent>,
    matches: Map<String, List<ChannelMatch>>,
    follows: SportsFollows,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    videoOn: Boolean,
    modifier: Modifier = Modifier,
) {
    val windowInUse by vm.windowInUse.collectAsState()
    val playingKey by vm.playingKey.collectAsState()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (videoOn && windowInUse) {
            // ---- board 37: the window and what plays in it
            val evId = remember(playingKey, events, matches, now / 60_000L) { com.nuvio.tv.livetv.sports.playingEventId(playingKey, events, matches, now) }
            val ev = events.firstOrNull { it.id == evId }
            val all = ev?.let { matches[it.id] }.orEmpty()
            val match = all.firstOrNull { it.channel.key == playingKey }
            // Not one of today's games (a regular show started from the guide, a catch-up): the channel and its show.
            val other = rememberWindowShow(vm, now)
            val channelName = match?.channel?.name ?: matches.values.asSequence().flatten().firstOrNull { it.channel.key == playingKey }?.channel?.name
                ?: other?.channel?.name
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                MuiSportsVideo(vm, Modifier.fillMaxSize())
                if (channelName != null) PlayingChip(channelName, Modifier.align(Alignment.TopStart).padding(10.dp))
            }
            // Highlighting another game while one plays: its score shows here too, so it is never hidden by the video.
            if (highlighted != null && highlighted.id != ev?.id) PanelScoreBand(highlighted, now, use24h, hideScores)
            if (ev != null) {
                PanelScoreBand(ev, now, use24h, hideScores)
                val plays = rememberScoringPlays(ev, hideScores, vm)
                if (plays.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Card).padding(horizontal = 14.dp, vertical = 10.dp)) {
                    PanelHeading(stringResource(R.string.iptv_sports_latest_scoring))
                    val sport = SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER
                    plays.takeLast(2).reversed().forEach { p ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                            MuiText(listOfNotNull(p.clock.takeIf { it.isNotBlank() }, p.teamAbbr, p.text.takeIf { it.isNotBlank() }).joinToString(" · "), size = 13, modifier = Modifier.weight(1f))
                            if (p.awayScore != null && p.homeScore != null) {
                                MuiText(if (sport.homeFirst) "${p.homeScore}–${p.awayScore}" else "${p.awayScore}–${p.homeScore}", size = 13, strong = true)
                            }
                        }
                    }
                }
            }
            if (channelName != null) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Card).padding(horizontal = 14.dp, vertical = 10.dp)) {
                PanelHeading(stringResource(R.string.msp_watching_on))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    MuiText(channelName, size = 15, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    match?.quality?.let { MuiText(it, size = 12, color = Mui.Dim) }
                }
                all.firstOrNull { it.channel.key != playingKey }?.let {
                    MuiText(stringResource(R.string.msp_also_on, it.channel.name), size = 13, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp))
                }
                if (ev == null && other != null) {
                    val label = if (other.catchup) stringResource(R.string.iptv_guide_catch_up) else null
                    other.title?.let { MuiText(listOfNotNull(label, it).joinToString(" · "), size = 14, maxLines = 2, modifier = Modifier.padding(top = 4.dp)) }
                    if (other.startMs != null && other.stopMs != null) {
                        MuiText(com.nuvio.tv.livetv.ui.formatClock(other.startMs, use24h) + " – " + com.nuvio.tv.livetv.ui.formatClock(other.stopMs, use24h),
                            size = 13, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
            return@Column
        }
        // ---- boards 35 / 36: the highlighted game. The content fades from one game to the next, not a hard swap.
        androidx.compose.animation.Crossfade(targetState = highlighted, animationSpec = androidx.compose.animation.core.tween(180), label = "mspPanel") { shown ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PanelHighlight(vm, shown, matches, follows, now, use24h, hideScores)
            }
        }
    }
}

@Composable
private fun ColumnScope.PanelHighlight(
    vm: SportsViewModel, highlighted: SportsEvent?, matches: Map<String, List<ChannelMatch>>, follows: SportsFollows,
    now: Long, use24h: Boolean, hideScores: Boolean,
) {
        val ev = highlighted ?: run {
            MuiText(stringResource(R.string.msp_panel_empty), size = 15, color = Mui.Dim, maxLines = 3)
            return
        }
        // The highlight moves quickly along a row: the table and the channels follow once it settles.
        var settled by remember { mutableStateOf(ev) }
        LaunchedEffect(ev.id) { delay(350); settled = ev }
        PanelScoreBand(ev, now, use24h, hideScores)
        val mine = remember(matches, ev.id) { matches[ev.id].orEmpty().sortedByDescending { it.score } }
        if (mine.isNotEmpty() && ev.state != GameState.POST) {
            MuiText(stringResource(R.string.msp_on_n_channels_hold, mine.size), size = 14, color = Color(0xFFCFD5DF))
        } else if (ev.broadcasts.isNotEmpty()) MuiText(ev.broadcasts.joinToString(" · "), size = 14, color = Color(0xFFCFD5DF))
        val league = SportsCatalog.league(settled.leagueId)
        val table by produceState<Pair<String, Standings?>>(settled.leagueId to null, settled.leagueId) {
            value = settled.leagueId to null
            value = settled.leagueId to league?.takeIf { vm.repo.mayHaveTable(it) }?.let { runCatching { vm.repo.standings(it.id) }.getOrNull() }
        }
        val st = table.second.takeIf { table.first == settled.leagueId && settled.id == ev.id }
        if (!hideScores && st != null) {
            SpotlightTable(settled, st, follows, Modifier.fillMaxWidth().weight(1f, fill = false))
        } else if (settled.id == ev.id) {
            ChannelsCard(vm, ev, mine, now, use24h, Modifier.fillMaxWidth())
        }
}

/** A small "● Channel name" chip over the video. */
@Composable
private fun PlayingChip(name: String, modifier: Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Color(0x9E000000)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Mui.Live))
        Spacer(Modifier.width(6.dp))
        MuiText(name, size = 12, weight = FontWeight.Bold)
    }
}

@Composable
private fun PanelHeading(text: String) =
    MuiText(text.uppercase(Locale.getDefault()), size = 12, strong = true, color = Color(0xFF8F98A8))

/** The game in short: both crests in the teams' colours, the status (LIVE · 67', the time), the score and the league. */
@Composable
internal fun PanelScoreBand(ev: SportsEvent, now: Long, use24h: Boolean, hideScores: Boolean) {
    val ctx = LocalContext.current
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val two = sides.size == 2 && sport != Sport.TENNIS
    val c1 = if (two) rememberTeamPaint(sides[0].team) else officialLeagueColor(league)
    val c2 = if (two) rememberTeamPaint(sides[1].team) else companion(officialLeagueColor(league))
    Row(
        Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(16.dp)).sportsGradient(c1, c2).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (two) MuiTeamLogo(sides[0].team, 56.dp)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val status = when (ev.state) {
                GameState.LIVE -> listOf(stringResource(R.string.mpb_live).uppercase(Locale.getDefault()), ev.status).filter { !it.isNullOrBlank() }.joinToString(" · ")
                GameState.PRE -> listOfNotNull(
                    startLabel(ctx, ev, use24h).takeIf { !ev.hasTime || !sameDay(ev.startMs, now) },
                    com.nuvio.tv.livetv.sports.countdownLabel(ctx, ev.startMs, now).takeIf { ev.hasTime && ev.startMs - now < 24 * 3_600_000L },
                ).joinToString(" · ").uppercase(Locale.getDefault())
                else -> cornerStatus(ctx, ev, use24h, hideScores).uppercase(Locale.getDefault())
            }
            if (status.isNotBlank()) MuiText(status, size = 12, weight = FontWeight.Bold, color = if (ev.state == GameState.LIVE) Color(0xFFFFB3B5) else Color(0xFFCFD5DF))
            when {
                !two -> MuiText(ev.title, size = 18, strong = true, maxLines = 2)
                ev.hasScore && !hideScores -> MuiText("${sides[0].score} – ${sides[1].score}", size = 32, weight = FontWeight.Black)
                ev.state == GameState.PRE && ev.hasTime -> MuiText(formatClock(ev.startMs, use24h), size = 28, weight = FontWeight.Black)
                else -> MuiText("vs", size = 24, weight = FontWeight.Black)
            }
            league?.let { SpotlightChip(it.name) }
        }
        if (two) MuiTeamLogo(sides[1].team, 56.dp)
    }
}

private fun sameDay(a: Long, b: Long): Boolean {
    val ca = java.util.Calendar.getInstance().apply { timeInMillis = a }
    val cb = java.util.Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(java.util.Calendar.YEAR) == cb.get(java.util.Calendar.YEAR) && ca.get(java.util.Calendar.DAY_OF_YEAR) == cb.get(java.util.Calendar.DAY_OF_YEAR)
}

/**
 * Board 36: a game with no table (a cup tie, a fight): your channels that have it, each saying whether it shows the
 * game at its time or has something else on now, with its quality.
 */
@Composable
private fun ChannelsCard(vm: SportsViewModel, ev: SportsEvent, mine: List<ChannelMatch>, now: Long, use24h: Boolean, modifier: Modifier) {
    if (mine.isEmpty()) return
    val shown = mine.distinctBy { it.channel.key }.take(5)
    val onNow by produceState<Map<String, EpgProgram?>>(emptyMap(), ev.id, now / 300_000L) {
        value = runCatching { vm.repo.nowAndNext(shown.map { it.channel.key }.toSet()).mapValues { it.value.first } }.getOrDefault(emptyMap())
    }
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Mui.Card).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelHeading(stringResource(R.string.msp_on_your_channels))
        shown.forEach { m ->
            val p = onNow[m.channel.key]
            val showsIt = m.program != null || p == null || p.startMs >= ev.startMs - 30 * 60_000L
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    MuiText(m.channel.name, size = 15, weight = FontWeight.SemiBold)
                    MuiText(
                        if (showsIt || ev.state == GameState.LIVE) stringResource(R.string.msp_shows_it_at, formatClock(ev.startMs, use24h))
                        else stringResource(R.string.msp_something_else_now, p?.title ?: ""),
                        size = 12, color = Mui.Dim,
                    )
                }
                m.quality?.let {
                    Box(Modifier.clip(RoundedCornerShape(6.dp)).border(1.dp, Mui.Dim, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                        MuiText(it, size = 11, weight = FontWeight.Bold, color = Mui.Text.copy(alpha = 0.85f))
                    }
                }
            }
        }
        MuiText(stringResource(R.string.msp_no_table_note), size = 12, color = Mui.Dim, maxLines = 2)
    }
}

@Composable
private fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsState() = this.collectAsStateWithLifecycle()
