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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import com.nuvio.tv.livetv.sports.displayStatus
import com.nuvio.tv.livetv.sports.rememberScoringPlays
import com.nuvio.tv.livetv.sports.startLabel
import kotlinx.coroutines.flow.first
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
    /** The game [ev] is about to change to. */
    next: SportsEvent,
    follows: SportsFollows,
    matches: Map<String, List<ChannelMatch>>,
    use24h: Boolean,
    hideScores: Boolean,
    modifier: Modifier = Modifier,
) {
    val copies = remember { SpotlightCopies(ev) }
    val shown = copies.showing(ev)
    SideEffect { copies.update(shown, ev, next) }
    LaunchedEffect(ev.id, next.id) { copies.fill(ev, next) }
    // The newest data for a game that is shown or about to be.
    val live = { game: SportsEvent -> if (game.id == ev.id) ev else if (game.id == next.id) next else game }
    Box(modifier.fillMaxWidth().height(SPOTLIGHT_H)) {
        copies.all.forEach { copy ->
            val card = copy.card
            if (card != null) Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (copy === shown) 1f else 0f }) {
                val details = copy.details?.let(live)
                Spotlight(
                    vm, live(card), details, copy.table?.let(live), follows, details?.let { matches[it.id] }.orEmpty(),
                    use24h, hideScores, copy.onScreen,
                )
            }
        }
    }
}

/** One game across the top of My Sports; its details and its table may still be another game's while it is out of sight. */
@Composable
private fun Spotlight(
    vm: SportsViewModel, ev: SportsEvent, detailsOf: SportsEvent?, tableOf: SportsEvent?, follows: SportsFollows,
    channels: List<ChannelMatch>, use24h: Boolean, hideScores: Boolean, onScreen: () -> Boolean,
) {
    val table = tableOf?.let { rememberSpotlightTable(vm, SportsCatalog.league(it.leagueId), hideScores, onScreen) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        SpotlightCard(vm, ev, detailsOf, channels, use24h, hideScores, onScreen, Modifier.weight(1f).fillMaxHeight())
        if (tableOf != null && table != null) SpotlightTable(tableOf, table, follows, Modifier.width(360.dp).fillMaxHeight())
    }
}

/**
 * The top of My Sports twice: one copy on screen and one out of sight, where the next game is put together a part at
 * a time. The whole panel then changes in one frame, as it should, and that frame has next to nothing left to do.
 */
internal class SpotlightCopies(first: SportsEvent) {
    inner class Copy {
        var card by mutableStateOf<SportsEvent?>(null, referentialEqualityPolicy())
        var details by mutableStateOf<SportsEvent?>(null, referentialEqualityPolicy())
        var table by mutableStateOf<SportsEvent?>(null, referentialEqualityPolicy())

        /** Nothing is downloaded for a copy that is out of sight: its game may never be shown. */
        val onScreen: () -> Boolean = { card?.id == shownId }

        fun holds(id: String) = card?.id == id && details?.id == id && table?.id == id
    }

    private var shownId by mutableStateOf(first.id)
    val all = List(2) { Copy() }
    private var front = all[0].apply { card = first; details = first; table = first }

    /** The copy to have on screen: [ev]'s, or the one that is there until [ev]'s is complete. */
    fun showing(ev: SportsEvent): Copy = all.firstOrNull { it.holds(ev.id) } ?: front

    /** Remembers what is on screen, and the newest data for both games for when others take their place. */
    fun update(shown: Copy, ev: SportsEvent, next: SportsEvent) {
        front = shown
        shown.card?.let { shownId = it.id }
        for (game in if (next.id == ev.id) listOf(ev) else listOf(ev, next)) for (copy in all) {
            if (copy.card?.id == game.id) copy.card = game
            if (copy.details?.id == game.id) copy.details = game
            if (copy.table?.id == game.id) copy.table = game
        }
    }

    suspend fun fill(ev: SportsEvent, next: SportsEvent) {
        fill(ev) { it !== front }
        fill(next) { !it.holds(ev.id) }
    }

    private suspend fun fill(game: SportsEvent, free: (Copy) -> Boolean) {
        if (all.any { it.holds(game.id) }) return
        val copy = all.first(free)
        copy.card = game
        repeat(2) { withFrameNanos { } }
        copy.details = game
        repeat(2) { withFrameNanos { } }
        copy.table = game
    }
}

/**
 * A new league starts with its own table if it was read before (the card beside it then keeps its width), otherwise
 * with none. Never pair its artwork with the previous standings.
 */
@Composable
internal fun rememberSpotlightTable(
    vm: SportsViewModel, league: com.nuvio.tv.livetv.sports.League?, hideScores: Boolean, onScreen: () -> Boolean = { true },
): Standings? {
    if (hideScores || league == null) return null
    return androidx.compose.runtime.key(league.id) {
        produceState(remember(vm) { if (vm.repo.mayHaveTable(league)) vm.repo.standings.value[league.id] else null }, vm) {
            if (vm.repo.mayHaveTable(league)) {
                if (!onScreen()) snapshotFlow(onScreen).first { it }
                com.nuvio.tv.RemoteMotion.awaitIdle()
                value = runCatching { vm.repo.standings(league.id) }.getOrNull()
            }
        }.value
    }
}

@Composable
private fun SpotlightCard(
    vm: SportsViewModel, ev: SportsEvent, detailsOf: SportsEvent?, channels: List<ChannelMatch>,
    use24h: Boolean, hideScores: Boolean, onScreen: () -> Boolean, modifier: Modifier,
) {
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val (c1, c2) = rememberEndColors(sides, league, sport)
    val ctx = LocalContext.current
    val facts = remember(ev, hideScores, ctx) { faceFacts(ctx, ev, league, sides, hideScores) }
    val icon = if (sides.size == 2) null else androidx.compose.ui.graphics.vector.rememberVectorPainter(sportVector(sport))
    MatchBanner(CardStyles.current, facts, c1, c2, icon, modifier, mark = { i, size -> EndMark(i, sides, league, sport, size) }) { room ->
        if (detailsOf != null) SpotlightDetails(vm, detailsOf, channels, use24h, hideScores, onScreen, room)
        else androidx.compose.foundation.layout.Spacer(room)
    }
}

@Composable
private fun SpotlightDetails(
    vm: SportsViewModel, ev: SportsEvent, channels: List<ChannelMatch>, use24h: Boolean, hideScores: Boolean,
    onScreen: () -> Boolean, modifier: Modifier,
) {
    val ctx = LocalContext.current
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val two = sides.size == 2 && sport != Sport.TENNIS
    // Scorers: the scoring plays of the game the highlight settled on.
    val plays = rememberScoringPlays(ev, hideScores, vm, onScreen)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val status = when (ev.state) {
                GameState.LIVE -> listOf(stringResource(R.string.mpb_live).uppercase(Locale.getDefault()), displayStatus(ctx, ev, hideScores)).filter { !it.isNullOrBlank() }.joinToString(" · ")
                GameState.PRE -> startLabel(ctx, ev, use24h)
                else -> cornerStatus(ctx, ev, use24h, hideScores).uppercase(Locale.getDefault())
            }
            if (ev.state == GameState.LIVE) MuiLiveTag(text = status) else SpotlightChip(status)
            league?.let { SpotlightChip(it.name) }
        }
        val title = if (sides.size == 2) "${sides[0].team.name} ${if (sport.homeFirst) "vs" else "at"} ${sides[1].team.name}" else ev.title
        MuiText(title, size = 22, strong = true, maxLines = if (two) 1 else 2)
        // A race or a golf tournament: who leads, where a game has its scorers.
        val order = if (sides.size == 2 || hideScores) "" else remember(ev) { faceFacts(ctx, ev, league, sides, hideScores).event?.rows.orEmpty() }
            .joinToString(" · ") { r -> listOfNotNull(r.pos, r.name, r.detail?.takeIf { it.isNotBlank() }).joinToString(" ") }
        if (plays.isNotEmpty()) {
            val line = plays.asReversed().take(4).joinToString(" · ") { p -> listOfNotNull(p.text.takeIf { it.isNotBlank() }, p.clock.takeIf { it.isNotBlank() }).joinToString(" ") }
            if (line.isNotBlank()) MuiText(line, size = 14, color = Color(0xFFCFD5DF), maxLines = 1)
        } else if (order.isNotEmpty()) MuiText(order, size = 14, color = Color(0xFFCFD5DF), maxLines = 1)
        else if (sides.size != 2 && !ev.subtitle.isNullOrBlank()) MuiText(ev.subtitle, size = 14, color = Color(0xFFCFD5DF), maxLines = 1)
        val mine = channels.sortedByDescending { it.score }
        val where = if (mine.isNotEmpty() && ev.state != GameState.POST) {
            val first = stringResource(R.string.msp_on_channel, shortChannelName(mine[0].channel.name))
            if (mine.size > 1) "$first · " + stringResource(R.string.iptv_sports_network_plus_more, mine.size - 1) else first
        } else ev.broadcasts.joinToString(" · ")
        val line = listOf(rememberSpread(ev, hideScores)?.words(ctx, ev.state == GameState.POST), where).filter { !it.isNullOrBlank() }.joinToString(" · ")
        if (line.isNotEmpty()) MuiText(line, size = 14, color = Color(0xFFCFD5DF), maxLines = 1)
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
    ev: SportsEvent?,
    matches: Map<String, List<ChannelMatch>>,
    playingKey: String,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    onFullScreen: () -> Unit,
    onGamePage: (SportsEvent, FocusRequester) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val match = ev?.let { e -> matches[e.id]?.firstOrNull { it.channel.key == playingKey } }
    // A network selected in Sports can have no identified game.
    val other = rememberWindowShow(vm, now)
    val channelName = match?.channel?.name ?: matches.values.asSequence().flatten().firstOrNull { it.channel.key == playingKey }?.channel?.name
        ?: other?.channel?.name
    val league = ev?.let { SportsCatalog.league(it.leagueId) }
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev?.ordered(sport).orEmpty()
    val two = sides.size == 2
    val (c1, c2) = rememberEndColors(sides, league, sport)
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
        val style = CardStyles.current
        val end = 118.dp
        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).let { if (ev != null) it.matchEnds(style, c1, c2, Mui.Card, end) else it.background(Mui.Card) }) {
        if (ev != null) {
            val facts = remember(ev, hideScores, ctx) { faceFacts(ctx, ev, league, sides, hideScores) }
            for (i in 0..1) Box(Modifier.align(if (i == 0) Alignment.CenterStart else Alignment.CenterEnd).width(end - 8.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                EndMark(i, sides, league, sport, 66.dp)
                BannerRecord(facts, i)
            }
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = if (ev != null) end + 14.dp else 22.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (ev != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MuiText(stringResource(R.string.msp_now_playing).uppercase(Locale.getDefault()), size = 12, strong = true, color = Color(0xFFCFD5DF))
                    val status = when (ev.state) {
                        GameState.LIVE -> listOf(stringResource(R.string.mpb_live).uppercase(Locale.getDefault()), displayStatus(ctx, ev, hideScores)).filter { !it.isNullOrBlank() }.joinToString(" · ")
                        GameState.PRE -> startLabel(ctx, ev, use24h)
                        else -> cornerStatus(ctx, ev, use24h, hideScores).uppercase(Locale.getDefault())
                    }
                    if (ev.state == GameState.LIVE) MuiLiveTag(text = status) else SpotlightChip(status)
                    league?.let { SpotlightChip(it.name) }
                }
                // The score and the game's name on one line, the channel under the name.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (two && ev.hasScore && !hideScores) MuiText(shortScore(sides[0].score.orEmpty(), sides[1].score.orEmpty()), size = 30, weight = FontWeight.Black)
                    Column(Modifier.weight(1f)) {
                        val title = if (sides.size == 2) "${sides[0].team.name} ${if (sport.homeFirst) "vs" else "at"} ${sides[1].team.name}" else ev.title
                        MuiText(title, size = 19, strong = true, maxLines = 1)
                        val spread = rememberSpread(ev, hideScores)?.words(ctx, ev.state == GameState.POST)
                        if (channelName != null) {
                            val q = match?.quality
                            MuiText(stringResource(R.string.msp_on_channel, shortChannelName(channelName)) + (q?.let { " · $it" } ?: "") + (spread?.let { " · $it" } ?: ""), size = 13, color = Color(0xFFCFD5DF), maxLines = 1)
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
