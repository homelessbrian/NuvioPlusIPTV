package com.nuvio.tv.livetv.home

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.mui.CardStyle
import com.nuvio.tv.livetv.mui.CardStyles
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiSyncColors
import com.nuvio.tv.livetv.mui.companion
import com.nuvio.tv.livetv.mui.faceFacts
import com.nuvio.tv.livetv.mui.officialLeagueColor
import com.nuvio.tv.livetv.mui.teamPaint
import com.nuvio.tv.livetv.sports.GameOfShow
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEntryPoint
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsLive
import com.nuvio.tv.livetv.sports.cornerStatus
import com.nuvio.tv.livetv.ui.LiveText
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/*
 * A game where a movie or a series would have its poster: the same card as on Home and the launcher, in the design
 * picked in Sports settings. Used by the guide, the overlay, the play bar, search, Home's channel rows and Recordings.
 */

/**
 * What a game's card says. [aired]: a recording, a replay or a listing that is over: only the league, never the score,
 * the clock or who won, so nothing is given away.
 */
internal suspend fun gameCardSpec(
    context: Context, ev: SportsEvent, shape: CardShape, channelName: String?, use24h: Boolean, hideScores: Boolean,
    aired: Boolean, style: CardStyle, card: Int,
): CardSpec {
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val hide = hideScores || aired
    val facts = faceFacts(context, ev, league, sides, hide)
    val name = league?.short?.takeIf { it.isNotBlank() } ?: league?.name
    val clock = when {
        aired -> null
        // A tall card has no room for when a game began beside the league.
        shape != CardShape.WIDE && ev.state == GameState.LIVE && (hide || !ev.hasScore) -> null
        else -> cornerStatus(context, ev, use24h, hideScores)
    }
    val status = listOfNotNull(name, clock).joinToString("  ·  ").ifBlank { null }
    val tags = if (!aired && ev.state == GameState.LIVE) listOf(Tags.live(context)) else emptyList()
    val look = GameLook(style, card, 0.05f)
    val official = officialLeagueColor(league)
    facts.event?.let { event ->
        return CardSpec.Event(
            channelName, sport, official.toArgb(), event.league, event.leagueShort, event.title, event.detail, event.rows,
            event.first, status, tags, look
        )
    }
    val tennis = sport == Sport.TENNIS
    val colors = listOf(if (tennis) official else teamPaint(sides[0].team), if (tennis) companion(official) else teamPaint(sides[1].team))
    fun team(i: Int) = CardSpec.Team(
        name = sides[i].team.name.ifBlank { sides[i].team.fullName }, abbr = facts.names[i].abbr,
        color = colors[i].toArgb(), logo = sides[i].team.logo
    )
    return CardSpec.Game(channelName, team(0), team(1), status, tags, look, facts.scores, facts.paler)
}

/**
 * The game [program] on [channelKey] is (see [GameOfShow]), or null. [details]: gives the listing with its description,
 * which often names the teams when the title is only "NBA Basketball". No [program]: the live game on the channel.
 */
@Composable
internal fun rememberGameOn(channelKey: String?, program: EpgProgram?, details: (suspend (EpgProgram) -> EpgProgram)? = null): SportsEvent? {
    val context = LocalContext.current
    val repo = remember {
        runCatching { EntryPointAccessors.fromApplication(context.applicationContext, SportsEntryPoint::class.java).sportsRepository() }.getOrNull()
    } ?: return null
    val sports by repo.settings.collectAsState()
    if (channelKey == null || !sports.showInSidebar) return null
    // Nothing listed (a channel named after its game): the live game on it, if there is one.
    if (program == null) return SportsLive.cardByChannel.collectAsState().value[channelKey]
    // A game on now is known at once, so no other picture shows first.
    var found by remember(channelKey, program.startMs, program.title) {
        mutableStateOf(SportsLive.cardByChannel.value[channelKey]?.takeIf { program.isLive(System.currentTimeMillis()) })
    }
    LaunchedEffect(channelKey, program.startMs, program.stopMs, program.title) {
        val whole = runCatching { details?.invoke(program) }.getOrNull() ?: program
        combine(repo.known, repo.matches, SportsLive.cardByChannel) { known, matches, live -> Triple(known, matches, live) }
            .conflate()
            .collect { (known, matches, live) ->
                found = withContext(Dispatchers.Default) {
                    GameOfShow.find(channelKey, whole, known, matches, live, System.currentTimeMillis())
                }
            }
    }
    return found
}

/** [ev]'s card, filling the box it's in. The last picture stays up while a new score is drawn. */
@Composable
internal fun GamePosterCard(
    ev: SportsEvent, modifier: Modifier = Modifier, shape: CardShape = CardShape.TALL, channelName: String? = null, aired: Boolean = false,
) {
    val context = LocalContext.current
    val entry = remember { runCatching { EntryPointAccessors.fromApplication(context.applicationContext, SportsEntryPoint::class.java) }.getOrNull() }
        ?: return
    val hideScores = entry.sportsRepository().settings.collectAsState().value.hideScores
    val live by entry.sportsLivePrefs().settings.collectAsState(initial = LiveTvSettings())
    MuiSyncColors()
    val style = CardStyles.current
    val card = Mui.Card.toArgb()
    var picture by remember(ev.id, shape) { mutableStateOf<ImageBitmap?>(null) }
    var drawn by remember(ev.id, shape) { mutableStateOf<String?>(null) }
    LaunchedEffect(ev, shape, channelName, aired, hideScores, live.use24HourClock, style, card) {
        val spec = runCatching { gameCardSpec(context, ev, shape, channelName, live.use24HourClock, hideScores, aired, style, card) }.getOrNull()
            ?: return@LaunchedEffect
        val signature = spec.signature()
        if (signature == drawn) return@LaunchedEffect
        val made = withContext(Dispatchers.IO) {
            runCatching { LauncherCards.draw(spec, shape) { LauncherImages.logo(context, it) }.asImageBitmap() }.getOrNull()
        }
        if (made != null) { picture = made; drawn = signature }
    }
    Box(modifier.background(Mui.Card), contentAlignment = Alignment.Center) {
        val shown = picture
        if (shown != null) Image(shown, contentDescription = ev.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        // A moment before the first picture is ready: the game's name.
        else LiveText(ev.title, size = 10.sp, weight = FontWeight.SemiBold, maxLines = 3, align = TextAlign.Center, modifier = Modifier.padding(6.dp))
    }
}
