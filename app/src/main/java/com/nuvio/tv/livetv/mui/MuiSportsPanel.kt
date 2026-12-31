package com.nuvio.tv.livetv.mui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.ScoringPlay
import com.nuvio.tv.livetv.sports.Side
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsAddonSource
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsFollows
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.sports.cornerStatus
import com.nuvio.tv.livetv.sports.displayStatus
import com.nuvio.tv.livetv.sports.guideLine
import com.nuvio.tv.livetv.sports.rememberScoringPlays
import com.nuvio.tv.livetv.sports.startLabel
import com.nuvio.tv.livetv.ui.formatClock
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
    val current = vm.sportsWindow.collectAsState().value
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (videoOn && current != null) {
            val playingKey = current.key
            val ev = events.firstOrNull { it.id == current.eventId }
            val all = ev?.let { matches[it.id] }.orEmpty()
            val match = all.firstOrNull { it.channel.key == playingKey }
            // A network selected in Sports can have no identified game.
            val other = rememberWindowShow(vm, now)
            val channelName = match?.channel?.name ?: matches.values.asSequence().flatten().firstOrNull { it.channel.key == playingKey }?.channel?.name
                ?: other?.channel?.name
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                MuiSportsVideo(vm, Modifier.fillMaxSize())
                if (channelName != null) PlayingChip(channelName, Modifier.align(Alignment.TopStart).padding(10.dp))
            }
            // Highlighting another game while one plays: its score shows here too, so it is never hidden by the video.
            val another = highlighted?.takeIf { it.id != ev?.id }
            val plays = if (ev != null) rememberScoringPlays(ev, hideScores, vm) else emptyList()
            // What there is room for under the video: less on a short panel (a second score, a bigger Interface size), never cut off.
            SubcomposeLayout(Modifier.fillMaxWidth().weight(1f, fill = false)) { limits ->
                val measured = HashMap<PanelPiece, Placeable>()
                fun measure(piece: PanelPiece) = measured.getOrPut(piece) {
                    subcompose(piece) {
                        when (piece) {
                            PanelPiece.HIGHLIGHTED -> another?.let { PanelScoreBand(it, now, use24h, hideScores) }
                            PanelPiece.HIGHLIGHTED_SLIM -> another?.let { PanelScoreBand(it, now, use24h, hideScores, slim = true) }
                            PanelPiece.PLAYING -> ev?.let { PanelScoreBand(it, now, use24h, hideScores) }
                            PanelPiece.PLAYING_SLIM -> ev?.let { PanelScoreBand(it, now, use24h, hideScores, slim = true) }
                            PanelPiece.TWO_PLAYS -> ev?.let { PanelPlays(it, plays.takeLast(2)) }
                            PanelPiece.ONE_PLAY -> ev?.let { PanelPlays(it, plays.takeLast(1)) }
                            PanelPiece.WATCHING -> PanelWatching(channelName.orEmpty(), match?.quality, all.firstOrNull { it.channel.key != playingKey }?.channel?.name, other.takeIf { ev == null }, use24h)
                            PanelPiece.WATCHING_LINE -> PanelWatchingLine(channelName.orEmpty())
                        }
                    }.first().measure(Constraints(minWidth = limits.maxWidth, maxWidth = limits.maxWidth))
                }
                val gap = 10.dp.roundToPx()
                val shown = panelPieces(another != null, ev != null, plays.size, channelName != null, limits.maxHeight, gap) { measure(it).height }.map(::measure)
                layout(limits.maxWidth, (shown.sumOf { it.height + gap } - gap).coerceIn(0, limits.maxHeight)) {
                    var y = 0
                    shown.forEach { it.place(0, y); y += it.height + gap }
                }
            }
            return@Column
        }
        // ---- boards 35 / 36: the highlighted game. The content fades from one game to the next, not a hard swap.
        // With animations off on the TV no fade can show, so the panel is updated in place instead of built again.
        val still = rememberCoroutineScope().coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor == 0f
        if (still) PanelHighlight(vm, highlighted, matches, follows, now, use24h, hideScores)
        else androidx.compose.animation.Crossfade(targetState = highlighted, animationSpec = androidx.compose.animation.core.tween(180), label = "mspPanel") { shown ->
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
        PanelScoreBand(ev, now, use24h, hideScores)
        val mine = remember(matches, ev.id) { matches[ev.id].orEmpty().sortedByDescending { it.score } }
        if (mine.isNotEmpty() && ev.state != GameState.POST) {
            val settings = vm.settings.collectAsState().value
            MuiText(stringResource(holdOkChannelsHint(ev.state == GameState.LIVE,
                settings.gameAutoplay != com.nuvio.tv.livetv.sports.SportsAutoplayMode.OFF, settings.videoWindow), mine.size),
                size = 14, color = Color(0xFFCFD5DF))
        } else if (ev.broadcasts.isNotEmpty()) MuiText(ev.broadcasts.joinToString(" · "), size = 14, color = Color(0xFFCFD5DF))
        val league = SportsCatalog.league(ev.leagueId)
        val st = rememberSpotlightTable(vm, league, hideScores)
        if (st != null) {
            SpotlightTable(ev, st, follows, Modifier.fillMaxWidth().weight(1f, fill = false))
        } else {
            // Hidden scores hide the table too, and one can still be on its way: only a league without one says so.
            val noTable = !hideScores && league != null && !vm.repo.mayHaveTable(league)
            ChannelsCard(vm, ev, mine, now, use24h, noTable, Modifier.fillMaxWidth())
        }
}

/** What the panel can show under the video, from the top down. A slim score is one line: two of them take the room of one full score. */
internal enum class PanelPiece { HIGHLIGHTED, PLAYING, HIGHLIGHTED_SLIM, PLAYING_SLIM, TWO_PLAYS, ONE_PLAY, WATCHING, WATCHING_LINE }

/**
 * The pieces to show in [room]: everything when it fits. Otherwise two scores become slim ones, then the scoring list gets
 * shorter and goes, then the channel becomes one line, then a lone score becomes slim. [height] is only asked for what is tried.
 */
internal fun panelPieces(
    highlighted: Boolean, playing: Boolean, plays: Int, watching: Boolean, room: Int, gap: Int, height: (PanelPiece) -> Int,
): List<PanelPiece> {
    val full = listOfNotNull(PanelPiece.HIGHLIGHTED.takeIf { highlighted }, PanelPiece.PLAYING.takeIf { playing })
    val slim = listOfNotNull(PanelPiece.HIGHLIGHTED_SLIM.takeIf { highlighted }, PanelPiece.PLAYING_SLIM.takeIf { playing })
    val scores = if (full.size > 1) slim else full
    val scoring = listOfNotNull(PanelPiece.TWO_PLAYS.takeIf { plays > 0 })
    val channel = listOfNotNull(PanelPiece.WATCHING.takeIf { watching })
    val line = listOfNotNull(PanelPiece.WATCHING_LINE.takeIf { watching })
    val choices = listOfNotNull(
        full + scoring + channel,
        scores + scoring + channel,
        (scores + PanelPiece.ONE_PLAY + channel).takeIf { plays > 1 },
        scores + channel,
        scores + line,
        slim + line,
        slim,
    )
    return choices.firstOrNull { pieces -> pieces.sumOf { height(it) + gap } - gap <= room } ?: slim
}

@Composable
private fun PanelPlays(ev: SportsEvent, plays: List<ScoringPlay>) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Card).padding(horizontal = 14.dp, vertical = 10.dp)) {
        PanelHeading(stringResource(R.string.iptv_sports_latest_scoring))
        val sport = SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER
        plays.reversed().forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                MuiText(listOfNotNull(p.clock.takeIf { it.isNotBlank() }, p.teamAbbr, p.text.takeIf { it.isNotBlank() }).joinToString(" · "), size = 13, modifier = Modifier.weight(1f))
                if (p.awayScore != null && p.homeScore != null) {
                    MuiPlayScore(
                        if (sport.homeFirst) "${p.homeScore}–${p.awayScore}" else "${p.awayScore}–${p.homeScore}",
                        size = 13,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

/** The channel that plays. [show]: what it has on, when it plays no game the app knows. */
@Composable
private fun PanelWatching(channel: String, quality: String?, alsoOn: String?, show: WindowShow?, use24h: Boolean) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Card).padding(horizontal = 14.dp, vertical = 10.dp)) {
        PanelHeading(stringResource(R.string.msp_watching_on))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            MuiText(channel, size = 15, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            quality?.let { MuiText(it, size = 12, color = Mui.Dim) }
        }
        alsoOn?.let { MuiText(stringResource(R.string.msp_also_on, it), size = 13, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp)) }
        if (show != null) {
            val label = if (show.catchup) stringResource(R.string.iptv_guide_catch_up) else null
            show.title?.let { MuiText(listOfNotNull(label, it).joinToString(" · "), size = 14, maxLines = 2, modifier = Modifier.padding(top = 4.dp)) }
            if (show.startMs != null && show.stopMs != null) {
                MuiText(formatClock(show.startMs, use24h) + " – " + formatClock(show.stopMs, use24h), size = 13, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun PanelWatchingLine(channel: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Mui.Card).padding(horizontal = 14.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelHeading(stringResource(R.string.msp_watching_on))
        MuiText(channel, size = 13, modifier = Modifier.weight(1f))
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

/** The game in short: both crests in the teams' colours, the status (LIVE · 67', the time), the score and the league. [slim]: the score and status on one line. */
@Composable
internal fun PanelScoreBand(ev: SportsEvent, now: Long, use24h: Boolean, hideScores: Boolean, slim: Boolean = false) {
    val ctx = LocalContext.current
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val two = sides.size == 2
    val (c1, c2) = rememberEndColors(sides, league, sport)
    val style = CardStyles.current
    if (!slim && (style == CardStyle.STACKED || style == CardStyle.TILES)) { PanelPlates(ev, league, sport, sides, c1, c2, style, now, use24h, hideScores); return }
    val end = if (slim) 66.dp else 104.dp
    // The one-line form has no room for bands or tiles: Stacked and Tiles fade there.
    val back = if (slim && style != CardStyle.SPLIT) CardStyle.GRADIENT else style
    Row(
        Modifier.fillMaxWidth().height(if (slim) 47.dp else 104.dp).clip(RoundedCornerShape(16.dp)).matchEnds(back, c1, c2, Mui.Card, end),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val markSize = if (slim) 34.dp else 56.dp
        Box(Modifier.width(end - 6.dp), contentAlignment = Alignment.Center) { EndMark(0, sides, league, sport, markSize) }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val status = panelStatus(ctx, ev, now, use24h, hideScores)
            val statusColor = if (ev.state == GameState.LIVE) Color(0xFFFFB3B5) else Color(0xFFCFD5DF)
            if (slim) {
                BoxWithConstraints(Modifier.padding(horizontal = 10.dp)) {
                    val scoreRoom = if (status.isBlank()) maxWidth else maxWidth - 12.dp - SLIM_STATUS_ROOM
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        when {
                            !two -> MuiText(ev.title, size = 15, strong = true, modifier = Modifier.weight(1f, fill = false))
                            ev.hasScore && !hideScores -> PanelScore(sides, SLIM_SCORE_SIZES, Modifier.widthIn(max = scoreRoom))
                            ev.state == GameState.PRE && ev.hasTime -> MuiText(formatClock(ev.startMs, use24h), size = 18, weight = FontWeight.Black)
                            else -> MuiText("vs", size = 18, weight = FontWeight.Black)
                        }
                        if (status.isNotBlank()) MuiText(status, size = 12, weight = FontWeight.Bold, color = statusColor, modifier = if (two) Modifier.weight(1f, fill = false) else Modifier)
                    }
                }
                return@Column
            }
            if (status.isNotBlank()) MuiText(status, size = 12, weight = FontWeight.Bold, color = statusColor)
            when {
                !two -> MuiText(ev.title, size = 18, strong = true, maxLines = 2)
                ev.hasScore && !hideScores -> PanelScore(sides, SCORE_SIZES, Modifier.padding(horizontal = 6.dp))
                ev.state == GameState.PRE && ev.hasTime -> MuiText(formatClock(ev.startMs, use24h), size = 28, weight = FontWeight.Black)
                else -> MuiText("vs", size = 24, weight = FontWeight.Black)
            }
            val leader = if (two) null else remember(ev, hideScores) { faceFacts(ctx, ev, league, sides, hideScores).event?.rows?.firstOrNull() }
            if (leader != null) MuiText(listOfNotNull(leader.pos, leader.name, leader.detail).joinToString(" "), size = 13, color = Color(0xFFCFD5DF))
            else if (two) league?.let { MuiText(listOfNotNull(rememberSpread(ev, hideScores)?.short, it.name).joinToString(" · "), size = 13, color = Color(0xFFCFD5DF)) }
        }
        Box(Modifier.width(end - 6.dp), contentAlignment = Alignment.Center) { EndMark(1, sides, league, sport, markSize) }
    }
}

@Composable
private fun panelStatus(ctx: android.content.Context, ev: SportsEvent, now: Long, use24h: Boolean, hideScores: Boolean): String = when (ev.state) {
    GameState.LIVE -> listOf(stringResource(R.string.mpb_live).uppercase(Locale.getDefault()), displayStatus(ctx, ev, hideScores)).filter { !it.isNullOrBlank() }.joinToString(" · ")
    GameState.PRE -> listOfNotNull(
        startLabel(ctx, ev, use24h).takeIf { !ev.hasTime || !sameDay(ev.startMs, now) },
        com.nuvio.tv.livetv.sports.countdownLabel(ctx, ev.startMs, now).takeIf { ev.hasTime && ev.startMs - now < 24 * 3_600_000L },
    ).joinToString(" · ").uppercase(Locale.getDefault())
    else -> cornerStatus(ctx, ev, use24h, hideScores).uppercase(Locale.getDefault())
}

/** The game in short for Stacked and Tiles: the status and the league on a line, the bands or tiles under it. */
@Composable
private fun PanelPlates(
    ev: SportsEvent, league: com.nuvio.tv.livetv.sports.League?, sport: Sport, sides: List<Side>, c1: Color, c2: Color, style: CardStyle,
    now: Long, use24h: Boolean, hideScores: Boolean,
) {
    val ctx = LocalContext.current
    val facts = remember(ev, hideScores, ctx) { faceFacts(ctx, ev, league, sides, hideScores) }
    val icon = if (sides.size == 2) null else androidx.compose.ui.graphics.vector.rememberVectorPainter(sportVector(sport))
    // Bands and tiles have no place for the start time: it goes in front of how long until then.
    val time = if (ev.state == GameState.PRE && ev.hasTime && sameDay(ev.startMs, now)) formatClock(ev.startMs, use24h) else null
    val status = listOfNotNull(time, panelStatus(ctx, ev, now, use24h, hideScores).takeIf { it.isNotBlank() }).joinToString(" · ")
    Column(Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(16.dp)).background(Mui.Card).padding(6.dp)) {
        Row(Modifier.fillMaxWidth().height(22.dp).padding(horizontal = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            MuiText(status, size = 12, weight = FontWeight.Bold, color = if (ev.state == GameState.LIVE) Color(0xFFFFB3B5) else Color(0xFFCFD5DF), modifier = Modifier.weight(1f))
            val name = if (facts.event?.rows.isNullOrEmpty()) league?.name else ev.title
            MuiText(listOfNotNull(rememberSpread(ev, hideScores)?.short, name).joinToString(" · "), size = 12, color = Color(0xFFCFD5DF), modifier = Modifier.widthIn(max = 170.dp))
        }
        FacePlates(style, facts, c1, c2, 0.94f, icon, Modifier.fillMaxWidth().weight(1f)) { i, size -> EndMark(i, sides, league, sport, size) }
    }
}

/**
 * Both scores in the largest of [sizes] that fits the room there is. When even the smallest is too wide (a Test match:
 * "245 & 180/3 – 312 & 113/6"), each team gets its own line.
 */
@Composable
private fun PanelScore(sides: List<Side>, sizes: List<Int>, modifier: Modifier = Modifier) {
    val first = sides[0].score.orEmpty()
    val second = sides[1].score.orEmpty()
    val line = shortScore(first, second)
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val room = constraints.maxWidth
        // The same letters as MuiText draws.
        fun width(size: Int) = measurer.measure(
            line, style.merge(TextStyle(fontSize = size.sp, fontWeight = FontWeight.Normal)), softWrap = false, maxLines = 1,
        ).size.width
        val size = remember(line, room, sizes, style, LocalDensity.current) { largestThatFits(sizes, room, ::width) }
        if (size != null) MuiText(line, size = size, weight = FontWeight.Black)
        else Text(
            text = shortScore(first, second, between = " –\n"),
            color = Mui.Text,
            fontSize = sizes.last().sp,
            lineHeight = (sizes.last() * 1.2f).sp,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/** The first of [sizes] (largest first) whose [width] is at most [room], or null when none is. */
internal fun largestThatFits(sizes: List<Int>, room: Int, width: (Int) -> Int): Int? = sizes.firstOrNull { width(it) <= room }

/** Letter sizes for the score in the panel, and in its one-line form. */
private val SCORE_SIZES = listOf(32, 28, 24, 21, 18)
private val SLIM_SCORE_SIZES = listOf(20, 18, 16, 14)

/** What a long score leaves for the status beside it in the one-line form. */
private val SLIM_STATUS_ROOM = 52.dp

private fun sameDay(a: Long, b: Long): Boolean {
    val ca = java.util.Calendar.getInstance().apply { timeInMillis = a }
    val cb = java.util.Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(java.util.Calendar.YEAR) == cb.get(java.util.Calendar.YEAR) && ca.get(java.util.Calendar.DAY_OF_YEAR) == cb.get(java.util.Calendar.DAY_OF_YEAR)
}

/**
 * What a channel shows while the game is on, in the game page's words. Empty until the guide is [read], and for a
 * sports add-on's own stream, which has no guide.
 */
internal fun liveChannelText(context: android.content.Context, ev: SportsEvent, m: ChannelMatch, onNow: EpgProgram?, read: Boolean, now: Long, use24h: Boolean): String {
    if (m.channel.sourceId == SportsAddonSource.SOURCE_ID || (!read && m.program == null)) return ""
    return guideLine(context, ev, m, onNow, now, use24h).text
}

/**
 * Board 36: a game with no table (a cup tie, a fight): your channels that have it, each saying whether it shows the
 * game at its time or has something else on now, with its quality.
 */
@Composable
private fun ChannelsCard(vm: SportsViewModel, ev: SportsEvent, mine: List<ChannelMatch>, now: Long, use24h: Boolean, noTable: Boolean, modifier: Modifier) {
    if (mine.isEmpty()) return
    val shown = mine.distinctBy { it.channel.key }.take(5)
    // Read again when the channels shown change; until then a new one hasn't been looked up.
    val keys = shown.map { it.channel.key }.toSet()
    val guide by produceState<Pair<Set<String>, Map<String, EpgProgram?>>?>(null, ev.id, keys, now / 300_000L) {
        value = keys to runCatching { vm.repo.nowAndNext(keys).mapValues { it.value.first } }.getOrDefault(emptyMap())
    }
    val ctx = LocalContext.current
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Mui.Card).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelHeading(stringResource(R.string.msp_on_your_channels))
        shown.forEach { m ->
            val p = guide?.second?.get(m.channel.key)
            val read = guide?.first?.contains(m.channel.key) == true
            val showsIt = m.program != null || p == null || p.startMs >= ev.startMs - 30 * 60_000L
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    MuiText(m.channel.name, size = 15, weight = FontWeight.SemiBold)
                    MuiText(
                        when {
                            ev.state == GameState.LIVE -> liveChannelText(ctx, ev, m, p, read, now, use24h)
                            showsIt -> stringResource(R.string.msp_shows_it_at, formatClock(ev.startMs, use24h))
                            else -> stringResource(R.string.msp_something_else_now, p?.title ?: "")
                        },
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
        if (noTable) MuiText(stringResource(R.string.msp_no_table_note), size = 12, color = Mui.Dim, maxLines = 2)
    }
}

@Composable
private fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsState() = this.collectAsStateWithLifecycle()
