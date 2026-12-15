package com.nuvio.tv.livetv.sports

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.ChannelLogo
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.modern.ModernMatchCard
import com.nuvio.tv.livetv.modern.ModernPrefs
import com.nuvio.tv.livetv.ui.ModernLook
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.livetv.sports.probe.SportsProbeResult
import com.nuvio.tv.livetv.sports.probe.SportsProbeStatusLine
import com.nuvio.tv.livetv.sports.probe.sportsRowQuality
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The Sports look, shared by every Sports page and pop-up so they all match: dark cards with a
 * thin border, each team on its own band in its colour, a status column on the right, the league
 * logo on the left. The highlight is a white border with a soft red glow; the game playing in the
 * video window glows in the theme's accent instead. All of it is flat colour and gradients (no
 * blur, nothing that animates all the time), so it stays light on slower TV boxes.
 */

internal object SportsLook {
    // Translucent and a shade lighter (not flat near-black), so cards read as glass over the
    // hub's own background, matching the full-screen player's bar and gear panel. Alpha alone
    // barely shows against a background this close in tone, so the edge is bumped up too.
    val Card get() = if (ModernLook.on) ModernLook.Card else Color(0xAD1E212C)
    val CardRaised get() = if (ModernLook.on) ModernLook.CardRaised else Color(0xB8282C3A)
    val Border get() = if (ModernLook.on) ModernLook.Divider else Color.White.copy(alpha = 0.20f)
    val Divider get() = if (ModernLook.on) ModernLook.Divider else Color.White.copy(alpha = 0.08f)
    val Dim get() = if (ModernLook.on) ModernLook.TextTertiary else Color(0xFF8B90A0)
    val Faint get() = if (ModernLook.on) ModernLook.TextDisabled else Color(0xFF5D6170)
    val Live = Color(0xFFE53935)
    val Flash = Color(0xFFFFD54A)
    val Ink get() = if (ModernLook.on) ModernLook.Background else Color(0xFF0B0C10)
    val Shape get() = RoundedCornerShape(if (ModernLook.on) 18.dp else 14.dp)
    val SmallShape get() = RoundedCornerShape(if (ModernLook.on) 14.dp else 10.dp)

    /** Scores with every digit the same width, so 9 → 10 doesn't shift the row. */
    val ScoreStyle = TextStyle(fontFeatureSettings = "tnum", fontWeight = FontWeight.Black)
}

/**
 * One set of gaps for every Sports page, so the rows at the top and the lists under them are
 * spaced the same way everywhere. Each row of buttons at the top keeps [RowPad] above and below
 * itself, so [RowGap] between two of them shows as an even 12dp.
 */
internal object SportsSpace {
    /** The height of the buttons and tabs in the rows at the top of a page. */
    val Control = 32.dp
    /** Above and below a row of buttons at the top (room for the highlight). */
    val RowPad = 2.dp
    /** Between two rows at the top of a page (12dp once each row's [RowPad] is added). */
    val RowGap = 8.dp
    /** Between cards, across and down. */
    val Card = 10.dp
    /** Above a section's heading in a list ("LIVE NOW", "COMING UP"): 20dp with the card gap. */
    val SectionTop = 10.dp
    /** Kept clear above the hint line at the bottom of a page. */
    val Bottom = 30.dp
}

/** A team colour made dark enough for white text on top of it. */
internal fun bandColor(c: Color): Color = lerp(c, SportsLook.Ink, if (c.luminance() > 0.5f) 0.5f else if (c.luminance() > 0.25f) 0.25f else 0.08f)

/**
 * The card frame: dark surface and thin border. Highlighted: the app's own focus ring (the same
 * 2dp ring in the theme's colours as posters and rows everywhere else) and a little bigger, no
 * glow. Playing in the window (or a big event): a border in [accent].
 * [chosen] (picked, or playing in a Multiview pane): the card is tinted with the theme colour
 * and keeps its plain border, so only the remote's highlight is ever an outline.
 */
@Composable
internal fun Modifier.sportsFrame(
    focused: Boolean,
    playing: Boolean = false,
    accent: Color,
    radius: Dp = 14.dp,
    background: Color = SportsLook.Card,
    clipContent: Boolean = true,
    chosen: Boolean = false
): Modifier {
    val cardShape = RoundedCornerShape(radius)
    val fill = if (chosen) lerp(background, NuvioTheme.colors.Secondary, 0.26f) else background
    val ring = NuvioTheme.focusRing.brush()
    val focusScale = if (focused && (!ModernLook.on || ModernPrefs.scaleOn)) 1.02f else 1f
    val frame = if (clipContent) {
        graphicsLayer {
            scaleX = focusScale
            scaleY = focusScale
            shape = cardShape
            clip = true
        }.background(fill)
    } else {
        // The schedule row insets all its children. Only its background needs rounded corners.
        scale(focusScale).background(fill, cardShape)
    }
    return frame
        // The border on top of everything inside (team bands reach the edges).
        .drawWithContent {
            drawContent()
            val w = (if (focused || playing) 2.dp else 1.dp).toPx()
            val topLeft = Offset(w / 2, w / 2)
            val box = Size(size.width - w, size.height - w)
            val corner = CornerRadius((radius.toPx() - w / 2).coerceAtLeast(0f))
            if (focused) drawRoundRect(ring, topLeft = topLeft, size = box, cornerRadius = corner, style = Stroke(w))
            else drawRoundRect(if (playing) accent else SportsLook.Border, topLeft = topLeft, size = box, cornerRadius = corner, style = Stroke(w))
        }
}

// ------------------------------------------------------------------ logos and marks

/**
 * The league's logo in the card's left column (from ESPN), or its short name on its colour. Sports
 * found only in the guide (darts, wrestling…) show the sport's symbol.
 */
@Composable
internal fun LeagueMark(league: League?, size: Dp) {
    val logo = league?.let { SportsFeeds.leagueLogos[it.id] }
    when {
        logo != null -> SportsLogoImage(logo, size, league?.name)
        // A wrestling promotion without an approved logo (AEW, TNA): its name in its colour,
        // lettering only (like the NXT tile), rather than the sport's symbol.
        league != null && league.sport == Sport.WRESTLING && league.short.length <= 4 -> Box(
            Modifier.size(size).clip(RoundedCornerShape(size * 0.22f)).background(leagueColor(league))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(size * 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            LiveText(league.short.take(4), color = Color.White, size = (size.value * (if (league.short.length > 3) 0.24f else 0.3f)).coerceAtLeast(6f).sp, weight = FontWeight.Black)
        }
        league == null || league.guideOnly -> Box(
            Modifier.size(size).clip(RoundedCornerShape(size * 0.25f)).background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center
        ) { LiveText((league?.sport ?: Sport.OTHER).icon, size = (size.value * 0.55f).sp) }
        else -> Box(
            Modifier.size(width = size, height = size * 1.1f).clip(RoundedCornerShape(size * 0.2f)).background(leagueColor(league)),
            contentAlignment = Alignment.Center
        ) {
            LiveText(league.short, color = Color.White, size = (size.value * 0.26f).coerceAtLeast(7f).sp, weight = FontWeight.Black, maxLines = 2)
        }
    }
}

/**
 * The mark in a card's league column: the league's logo, except for shows with their own
 * branding inside a league (NXT inside WWE): that show's own logo from TheSportsDB when the
 * schedule file has one, else an "NXT" tile in its gold on black (lettering, not a logo image).
 */
@Composable
internal fun EventMark(ev: SportsEvent, league: League?, size: Dp) {
    if (league == null || league.sport != Sport.WRESTLING) { LeagueMark(league, size); return }
    val brand = remember(ev.title, league.id) { SportsFeeds.brandLogo(league.id, ev.title) }
    if (brand != null) {
        AsyncImage(model = brand, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(size))
        return
    }
    if (SportsCatalog.hasWord(SportsCatalog.norm(ev.title), "nxt")) {
        Box(
            Modifier.size(size).clip(RoundedCornerShape(size * 0.22f)).background(Color(0xFF111111))
                .border(1.dp, Color(0xFFF2D06B).copy(alpha = 0.6f), RoundedCornerShape(size * 0.22f)),
            contentAlignment = Alignment.Center
        ) { LiveText("NXT", color = Color(0xFFF2D06B), size = (size.value * 0.3f).sp, weight = FontWeight.Black) }
        return
    }
    LeagueMark(league, size)
}

/** A team's logo as it is (no disc, no glow); Modern Interface: over a very subtle dark centred shadow for depth, otherwise on a faint light spot so dark logos still show. Its short name when there's no logo. */
@Composable
internal fun TeamLogo(team: TeamInfo?, size: Dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (team?.logo != null) {
            Box(
                Modifier.size(size * 0.86f)
                    .background(
                        Brush.radialGradient(
                            if (ModernLook.on) listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0f))
                            else listOf(Color.White.copy(alpha = 0.16f), Color.Transparent)
                        ),
                        CircleShape
                    )
            )
            SportsLogoImage(team.logo, size, null)
        } else {
            val c = teamColor(team)
            Box(
                Modifier.size(size * 0.86f).clip(CircleShape).background(c).border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                LiveText(
                    (team?.abbr?.ifBlank { null } ?: team?.name?.take(3) ?: "?").uppercase().take(4),
                    color = if (c.luminance() > 0.55f) SportsLook.Ink else Color.White,
                    size = (size.value * 0.26f).sp, weight = FontWeight.Black
                )
            }
        }
    }
}

/** A small rounded label: LIVE, PLAYING, FINAL, a start time… */
@Composable
internal fun SportsBadge(text: String, background: Color, color: Color, modifier: Modifier = Modifier) {
    LiveText(
        text,
        modifier = modifier.clip(RoundedCornerShape(5.dp)).background(background).padding(horizontal = 6.dp, vertical = 1.5.dp),
        color = color, size = 9.sp, weight = FontWeight.Black
    )
}

/**
 * PLAYING: an outline in the theme's colour, so it never reads as the solid red LIVE pill.
 * Same height as the other badges (the border takes the place of some padding).
 */
@Composable
internal fun PlayingBadge(color: Color = NuvioTheme.colors.Secondary, text: String? = null, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(5.dp)
    val label = text ?: stringResource(R.string.iptv_sports_playing_badge)
    LiveText(
        label,
        modifier = modifier.clip(shape).border(1.dp, color, shape).padding(horizontal = 5.dp, vertical = 0.5.dp),
        color = color, size = 9.sp, weight = FontWeight.Black
    )
}

/**
 * The game the playing channel is for, out of [events]: the one picked to watch, or (started some
 * other way) the one on that channel that's live, else the nearest in time. One channel often
 * carries several games, and only one of them should say PLAYING.
 */
internal fun playingEventId(
    playingKey: String?,
    events: List<SportsEvent>,
    matches: Map<String, List<ChannelMatch>>,
    now: Long
): String? {
    if (playingKey == null) return null
    SportsLaunch.pickedGame(playingKey)?.let { return it }
    return events.asSequence()
        .filter { e -> matches[e.id]?.any { it.channel.key == playingKey } == true }
        .minWithOrNull(compareBy<SportsEvent>(
            { if (it.state == GameState.LIVE) 0 else if (it.state == GameState.PRE) 1 else 2 },
            { kotlin.math.abs(it.startMs - now) }
        ))?.id
}

/** A score that flashes briefly when the same game or team's score changes. */
@Composable
internal fun ScoreLabel(eventId: String, score: String, dim: Boolean, size: TextUnit, teamId: String? = null) {
    var last by remember(eventId, teamId) { mutableStateOf(score) }
    var flash by remember(eventId, teamId) { mutableStateOf(false) }
    LaunchedEffect(eventId, teamId, score) {
        if (score != last) {
            last = score
            flash = true
            delay(2_500)
            flash = false
        }
    }
    val shape = RoundedCornerShape(6.dp)
    androidx.compose.material3.Text(
        text = score,
        style = SportsLook.ScoreStyle,
        fontSize = size,
        color = if (dim && !flash) Color.White.copy(alpha = 0.5f) else Color.White,
        maxLines = 1,
        modifier = if (flash) Modifier.clip(shape).background(SportsLook.Flash.copy(alpha = 0.18f)).border(1.5.dp, SportsLook.Flash, shape).padding(horizontal = 5.dp)
        else Modifier.padding(horizontal = 5.dp)
    )
}

// ------------------------------------------------------------------ team bands and status

/** Identifies the team with possession or at bat. */
@Composable
internal fun OffensiveMarker(sport: Sport?, side: Side, size: TextUnit) {
    val label = when (sport) {
        Sport.AMERICAN_FOOTBALL -> stringResource(R.string.iptv_sports_has_possession, side.team.name)
        Sport.BASEBALL, Sport.CRICKET -> stringResource(R.string.iptv_sports_batting, side.team.name)
        else -> return
    }
    LiveText(sport.icon, size = size, modifier = Modifier.padding(horizontal = 3.dp)
        .clearAndSetSemantics { contentDescription = label })
}

@Composable
internal fun HeroTeamName(side: Side, sport: Sport, live: Boolean, hideScores: Boolean, align: Alignment.Horizontal, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = align) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveText(side.rankedName(), modifier = Modifier.weight(1f, fill = false), color = Color.White, size = 19.sp, weight = FontWeight.Black)
            if (side.onOffense && live && !hideScores) OffensiveMarker(sport, side, 19.sp)
        }
        if (sport == Sport.AMERICAN_FOOTBALL && !hideScores) {
            side.record?.let { LiveText(it, color = Color.White.copy(alpha = 0.75f), size = 11.sp) }
        }
    }
}

/** One team on its own band in its colour: logo, name (★ when followed), record, and the score. */
@Composable
internal fun TeamBand(
    eventId: String,
    side: Side,
    showScore: Boolean,
    dim: Boolean,
    followed: Boolean,
    modifier: Modifier = Modifier,
    logo: Dp = 30.dp,
    name: TextUnit = 13.sp,
    score: TextUnit = 22.sp,
    extra: String? = side.record,
    offenseSport: Sport? = null,
    inlineRecord: Boolean = false,
    /** Before the game: this team's place, form and chances, where the score goes later. */
    trailing: (@Composable () -> Unit)? = null
) {
    val c = bandColor(teamColor(side.team))
    Row(
        modifier
            .fillMaxWidth()
            .then(if (ModernLook.on && !ModernPrefs.cardGradient) Modifier else Modifier.background(Brush.horizontalGradient(0f to c.copy(alpha = 0.92f), 0.7f to c.copy(alpha = 0.28f), 1f to c.copy(alpha = 0.05f))))
            .padding(start = 9.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TeamLogo(side.team, logo)
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveText(side.rankedName(), modifier = Modifier.weight(1f, fill = false), color = if (dim) Color.White.copy(alpha = 0.75f) else Color.White, size = name, weight = FontWeight.ExtraBold)
                if (followed) LiveText(" ★", color = Color(0xFFF5C400), size = name * 0.8f)
                if (inlineRecord) side.record?.let { LiveText("  $it", color = Color.White.copy(alpha = 0.7f), size = name * 0.82f) }
            }
            extra?.takeIf { it.isNotBlank() }?.let { LiveText(it, color = Color.White.copy(alpha = 0.6f), size = name * 0.68f, weight = FontWeight.SemiBold) }
        }
        if (side.onOffense) OffensiveMarker(offenseSport, side, name)
        if (showScore) ScoreLabel(eventId, side.score.orEmpty(), dim, score, teamId = side.team.id)
        else trailing?.invoke()
    }
}

/** The badge for a game's state: PLAYING (in the window), LIVE, FINAL, postponed or its start time. */
@Composable
internal fun StateBadge(ev: SportsEvent, playing: Boolean, use24h: Boolean) {
    val colors = NuvioTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    when {
        playing -> PlayingBadge()
        ev.state == GameState.LIVE -> SportsBadge(stringResource(R.string.iptv_sports_live_badge), SportsLook.Live, Color.White)
        ev.state == GameState.POST -> SportsBadge(stringResource(R.string.iptv_sports_final_badge), Color.White.copy(alpha = 0.12f), Color.White)
        ev.state == GameState.OFF -> SportsBadge((displayStatus(context, ev) ?: context.getString(R.string.iptv_sports_postponed)).uppercase(), Color(0x33FF8A80), Color(0xFFFF8A80))
        // Set to record: the start time, and REC under it.
        isRecording(ev) -> Column(horizontalAlignment = Alignment.End) {
            SportsBadge(startLabel(context, ev, use24h), Color.White.copy(alpha = 0.10f), Color.White)
            Spacer(Modifier.height(3.dp))
            RecBadge()
        }
        else -> SportsBadge(startLabel(context, ev, use24h), Color.White.copy(alpha = 0.10f), Color.White)
    }
}

/** A thin red bar: how far through the game is. */
@Composable
internal fun GameProgress(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.14f))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(SportsLook.Live))
    }
}

/** The status column on the right of a game card: badge, clock, the down and distance, the bar. */
@Composable
internal fun StatusColumn(ev: SportsEvent, playing: Boolean, now: Long, use24h: Boolean, hideScores: Boolean, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(
        modifier
            .fillMaxHeight()
            .drawBehind { drawRect(SportsLook.Divider, size = Size(1.dp.toPx(), size.height)) }
            .padding(start = 11.dp, end = 20.dp),
        verticalArrangement = Arrangement.Center
    ) {
        StateBadge(ev, playing, use24h)
        Spacer(Modifier.height(4.dp))
        val clockText = when (ev.state) {
            GameState.LIVE -> cornerStatus(context, ev, use24h, hideScores)
            GameState.POST -> if (ev.statusCode in setOf("final", "ft") || ev.status in setOf("Final", "FT")) {
                if (ev.hasTime) formatClock(ev.startMs, use24h) else ""
            } else displayStatus(context, ev) ?: if (ev.hasTime) formatClock(ev.startMs, use24h) else ""
            GameState.PRE -> (if (ev.hasTime && ev.startMs - now < 6 * 3_600_000L) untilLabel(context, ev.startMs, now, Long.MAX_VALUE) else "").ifBlank { displayNote(context, ev).orEmpty() }
            GameState.OFF -> ""
        }
        if (clockText.isNotBlank()) LiveText(clockText, color = Color.White, size = 12.sp, weight = FontWeight.Black)
        ev.situation?.takeIf { ev.state == GameState.LIVE && !hideScores }?.let {
            LiveText(it.substringAfter(" · ", it), color = Color(0xFFAAB0BE), size = 9.sp, maxLines = 1)
        }
        if (ev.state == GameState.LIVE) {
            Spacer(Modifier.height(6.dp))
            GameProgress(progressOf(ev, now))
        }
    }
}

// ------------------------------------------------------------------ the game card

/**
 * A game: the league logo on the left, each team on its own band with its score, the status
 * column on the right. Events without two teams (a race, a fight card, wrestling) get one band
 * with the sport's symbol and the event's name.
 */
/** A game card got the highlight (the Sports page looks for a finished game's replays ahead of time). */
internal object GameFocus {
    @Volatile var onGame: ((SportsEvent) -> Unit)? = null
    @Volatile var onFocusChanged: ((Any, SportsEvent, Boolean) -> Unit)? = null

    fun changed(owner: Any, event: SportsEvent, focused: Boolean) {
        if (focused) onGame?.invoke(event)
        onFocusChanged?.invoke(owner, event, focused)
    }
}

/** A late blur from another card, including another copy of the same event, cannot clear focus. */
internal class GameCardFocus {
    private var owner: Any? = null
    private var eventId: String? = null

    fun update(card: Any, id: String, focused: Boolean): String? {
        if (focused) { owner = card; eventId = id }
        else if (owner === card) { owner = null; eventId = null }
        return eventId
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GameCard(
    ev: SportsEvent,
    follows: SportsFollows,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    playing: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val focusOwner = remember(ev.id) { Any() }
    androidx.compose.runtime.DisposableEffect(focusOwner) {
        onDispose { GameFocus.changed(focusOwner, ev, false) }
    }
    val accent = NuvioTheme.colors.Secondary
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val premium = sides.size != 2 && eventLook(ev, league).premium
    // Modern Interface: a game between two sides is the design's match card (same focus, click and
    // long press as below; events without two sides keep the band layout, restyled by SportsLook).
    if (ModernLook.on && sides.size == 2) {
        Box(
            modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused; GameFocus.changed(focusOwner, ev, it.isFocused) }
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick
                )
        ) {
            ModernMatchCard(
                ev = ev,
                use24h = use24h,
                hideScores = hideScores,
                focused = focused,
                modifier = Modifier.fillMaxWidth(),
                playing = playing,
                follows = follows
            )
        }
        return
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(86.dp)
            // Big events (WrestleMania…): a gold border, same size as every other card.
            .sportsFrame(focused, premium, Color(0xFFFFCE54))
            .onFocusChanged { focused = it.isFocused; GameFocus.changed(focusOwner, ev, it.isFocused) }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(Modifier.fillMaxSize()) {
            Box(
                Modifier.width(48.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.03f))
                    .drawBehind { drawRect(SportsLook.Divider, topLeft = Offset(size.width - 1.dp.toPx(), 0f), size = Size(1.dp.toPx(), size.height)) },
                contentAlignment = Alignment.Center
            ) { EventMark(ev, league, 28.dp) }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (sides.size == 2) {
                    val showScore = ev.hasScore && !hideScores
                    val lead = if (showScore) sides.maxByOrNull { it.score?.toDoubleOrNull() ?: 0.0 } else null
                    val tied = showScore && sides[0].score == sides[1].score
                    sides.forEach { side ->
                        TeamBand(
                            eventId = ev.id,
                            side = side,
                            showScore = showScore,
                            dim = showScore && !tied && side != lead,
                            followed = follows.followsTeam(ev.leagueId, side.team.id),
                            offenseSport = sport.takeIf { ev.state == GameState.LIVE && !hideScores },
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    EventBand(ev, league, sport, Modifier.fillMaxSize(), scroll = focused)
                }
            }
            StatusColumn(ev, playing, now, use24h, hideScores, Modifier.width(118.dp))
        }
        LiveText("›", color = SportsLook.Dim, size = 16.sp, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 7.dp))
    }
}

/** How an event without two teams is shown: its headline, colour, label and whether it's a big event. */
internal class EventLook(val headline: String, val color: Color, val text: Color, val label: String?, val premium: Boolean, val labelRes: Int? = null)



/**
 * Wrestling shows in their own colours (just colours, no logos): Raw red, SmackDown blue, NXT
 * gold on black, AEW gold, TNA blue. Big events (WrestleMania, All In…) get the gold Premium Live
 * Event label. Other sports' events (a race, a fight card) use the league's colour and name.
 */
internal fun eventLook(ev: SportsEvent, league: League?): EventLook {
    val sport = league?.sport ?: Sport.OTHER
    val t = SportsCatalog.norm(ev.title)
    fun has(w: String) = SportsCatalog.hasWord(t, w)
    if (sport == Sport.WRESTLING) {
        // "WWE Friday Night SmackDown" -> "Friday Night SmackDown": the promotion is in the logo column.
        val headline = wrestlingHeadline(ev.title)
        // Not for looks back ("Greatest Moments - WrestleMania in the 80s").
        val premium = SportsCatalog.PREMIUM_EVENTS.any { has(SportsCatalog.norm(it).trim()) } &&
            SportsCatalog.WRESTLING_NOT_LIVE.none { has(SportsCatalog.norm(it).trim()) }
        val (color, text) = when {
            premium -> Color(0xFF5A1478) to Color.White
            has("smackdown") -> Color(0xFF0052CC) to Color.White
            has("raw") -> Color(0xFFC8102E) to Color.White
            has("nxt") -> Color(0xFF282828) to Color(0xFFF2D06B)
            has("dynamite") || has("aew") || league?.id == "guide/aew" -> Color(0xFF96732B) to Color.White
            has("collision") -> Color(0xFF6B2D8F) to Color.White
            has("tna") || has("impact") -> Color(0xFF1E5AC8) to Color.White
            else -> leagueColor(league) to Color.White
        }
        return EventLook(headline, color, text, null, premium, labelRes = if (premium) R.string.iptv_sports_premium_live_event else R.string.iptv_sports_weekly_show)
    }
    return EventLook(ev.title, leagueColor(league), Color.White, league?.name?.uppercase(), false)
}

/**
 * The band of an event without two teams: a small label (WEEKLY SHOW, ★ PREMIUM LIVE EVENT, the
 * league), the event's name big in its colour, and where it is. The same height as a game's two
 * team bands, so cards always line up.
 */
@Composable
internal fun EventBand(ev: SportsEvent, league: League?, sport: Sport, modifier: Modifier = Modifier, big: Boolean = false, scroll: Boolean = big) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val look = eventLook(ev, league)
    val c = bandColor(look.color)
    val gold = Color(0xFFFFCE54)
    Row(
        modifier
            .background(
                if (look.premium) Brush.horizontalGradient(0f to c.copy(alpha = 0.95f), 0.75f to Color(0xFFD4AF37).copy(alpha = 0.30f), 1f to Color.Transparent)
                else Brush.horizontalGradient(0f to c.copy(alpha = 0.92f), 0.72f to c.copy(alpha = 0.25f), 1f to c.copy(alpha = 0.04f))
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (sport != Sport.WRESTLING) {
            Box(
                Modifier.size(if (big) 44.dp else 30.dp).clip(RoundedCornerShape(9.dp)).background(Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) { LiveText(sport.icon, size = if (big) 22.sp else 15.sp) }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            (look.labelRes?.let { stringResource(it) } ?: look.label)?.let {
                SportsBadge(
                    it,
                    if (look.premium) gold else Color.Black.copy(alpha = 0.35f),
                    if (look.premium) SportsLook.Ink else Color.White
                )
                Spacer(Modifier.height(2.dp))
            }
            // A long name scrolls (on the highlighted card, and on the game page) so all of it can be read.
            LiveText(look.headline, color = look.text, size = if (big) 28.sp else 19.sp, weight = FontWeight.Black, maxLines = 1, marquee = scroll)
            (displayNote(context, ev) ?: ev.word?.let { stringResource(R.string.iptv_sports_mentions_word, it) } ?: displaySubtitle(context, ev))?.let {
                OneLine(it, Color.White.copy(alpha = 0.72f), if (big) 13.sp else 10.sp)
            }
        }
    }
}

/** Grey card shapes while the games load, so the page doesn't jump when they arrive. */
@Composable
internal fun PlaceholderCard(modifier: Modifier = Modifier, height: Dp = 86.dp) {
    Box(
        modifier.fillMaxWidth().height(height).clip(SportsLook.Shape)
            .background(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.04f))))
    )
}

// ------------------------------------------------------------------ coming up

/** A game still to come: start time, league, both teams with logos and records, the channel. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun UpcomingRow(
    ev: SportsEvent,
    channel: String?,
    follows: SportsFollows,
    reminded: Boolean,
    use24h: Boolean,
    playing: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val focusOwner = remember(ev.id) { Any() }
    androidx.compose.runtime.DisposableEffect(focusOwner) {
        onDispose { GameFocus.changed(focusOwner, ev, false) }
    }
    val accent = NuvioTheme.colors.Secondary
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    Row(
        modifier
            .fillMaxWidth()
            .height(50.dp)
            .sportsFrame(focused, false, accent, radius = 12.dp, clipContent = false)
            .onFocusChanged { focused = it.isFocused; GameFocus.changed(focusOwner, ev, it.isFocused) }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val time = startLabel(context, ev, use24h)
        val ampm = time.takeLast(2).takeIf { it == "AM" || it == "PM" }
        Row(Modifier.width(62.dp), verticalAlignment = Alignment.Bottom) {
            LiveText(if (ampm != null) time.dropLast(2).trim() else time, color = Color.White, size = 14.sp, weight = FontWeight.Black)
            ampm?.let { LiveText(" $it", color = SportsLook.Dim, size = 8.sp, weight = FontWeight.Bold) }
        }
        EventMark(ev, league, 20.dp)
        Box(Modifier.padding(horizontal = 10.dp).width(1.dp).height(26.dp).background(SportsLook.Divider))
        if (sides.size == 2) {
            UpcomingTeam(sides[0], follows.followsTeam(ev.leagueId, sides[0].team.id), Modifier.weight(1f))
            LiveText(if (sport.homeFirst) "v" else "@", color = SportsLook.Dim, size = 11.sp, modifier = Modifier.padding(horizontal = 6.dp))
            UpcomingTeam(sides[1], follows.followsTeam(ev.leagueId, sides[1].team.id), Modifier.weight(1f))
        } else {
            LiveText(sport.icon, size = 15.sp)
            Spacer(Modifier.width(8.dp))
            LiveText(ev.title, color = Color.White, size = 12.sp, weight = FontWeight.ExtraBold, modifier = Modifier.weight(1f), marquee = focused)
        }
        if (reminded) {
            LiveText("🔔", size = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
        }
        channel?.let {
            LiveText(
                it,
                modifier = Modifier.widthIn(max = 120.dp).background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(7.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                color = Color.White, size = 9.sp, weight = FontWeight.Black
            )
        }
        LiveText("›", color = SportsLook.Dim, size = 16.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun UpcomingTeam(side: Side, followed: Boolean, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TeamLogo(side.team, 26.dp)
        Spacer(Modifier.width(7.dp))
        Column {
            LiveText(side.rankedName() + if (followed) " ★" else "", color = Color.White, size = 11.sp, weight = FontWeight.ExtraBold)
            side.record?.let { LiveText(it, color = SportsLook.Dim, size = 8.sp) }
        }
    }
}

// ------------------------------------------------------------------ the top of the page

/** Yesterday / Today / Tomorrow: the day on screen filled with the theme colour. */
@Composable
internal fun DayTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    // The same height as the buttons in the top bar, so the rows line up evenly.
    Box(
        modifier
            .height(SportsSpace.Control)
            .clip(shape)
            .background(if (selected) NuvioTheme.colors.Secondary else Color.Transparent)
            .border(
                if (focused) NuvioTheme.focusRing.border(1.5.dp)
                else androidx.compose.foundation.BorderStroke(1.5.dp, Color.Transparent),
                shape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        LiveText(
            text,
            color = if (selected) NuvioTheme.colors.OnSecondary else SportsLook.Dim,
            size = 12.sp, weight = FontWeight.Bold
        )
    }
}

/**
 * A filter at the top of the Sports page. My Teams, Live and All always show their name next
 * to the icon ([withLabel]); a sport is just its symbol. The one switched on is filled with the theme colour.
 */
@Composable
internal fun FilterIcon(
    icon: String,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    iconColor: Color? = null,
    withLabel: Boolean = false,
    labelPadding: Dp = 12.dp,
    vector: ImageVector? = null,
    badge: Int? = null,
    labelOnFocus: Boolean = false,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    // [labelOnFocus]: a round icon button that only spells out its name while it has the highlight.
    val showLabel = withLabel || (labelOnFocus && focused)
    val tint = iconColor ?: if (selected) NuvioTheme.colors.OnSecondary else Color(0xFFD7DAE3)
    Row(
        modifier
            .height(SportsSpace.Control)
            .widthIn(min = SportsSpace.Control)
            .clip(shape)
            .background(
                when {
                    selected -> NuvioTheme.colors.Secondary
                    focused -> SportsLook.CardRaised
                    else -> SportsLook.Card
                }
            )
            .border(if (focused) NuvioTheme.focusRing.border(2.dp) else androidx.compose.foundation.BorderStroke(1.dp, SportsLook.Border), shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .then(if (labelOnFocus) Modifier.animateContentSize() else Modifier)
            .padding(horizontal = if (showLabel) labelPadding else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (vector != null) {
            Icon(vector, contentDescription = if (showLabel) null else label, tint = tint, modifier = Modifier.size(17.dp))
        } else {
            LiveText(icon, color = tint, size = 14.sp, weight = FontWeight.Bold)
        }
        if (showLabel) {
            Spacer(Modifier.width(6.dp))
            LiveText(label, color = if (selected) SportsLook.Ink else Color.White, size = 12.sp, weight = FontWeight.ExtraBold)
        }
        if (badge != null && badge > 0) {
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.height(16.dp).widthIn(min = 16.dp).clip(RoundedCornerShape(50)).background(SportsLook.Live).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                LiveText(badge.toString(), color = Color.White, size = 10.sp, weight = FontWeight.ExtraBold)
            }
        }
    }
}

/** A section's heading: "● LIVE NOW", "COMING UP", with the count on the right. */
@Composable
internal fun SectionHeader(
    title: String,
    live: Boolean = false,
    count: Int? = null,
    modifier: Modifier = Modifier,
    /** In a list that already spaces its items: 0, so the heading sits one card gap above its cards. */
    bottom: Dp = 6.dp,
    /** Beside buttons that set the row's own spacing: 0. */
    top: Dp = SportsSpace.SectionTop
) {
    Row(modifier.fillMaxWidth().padding(top = top, bottom = bottom), verticalAlignment = Alignment.CenterVertically) {
        if (live) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(SportsLook.Live))
            Spacer(Modifier.width(7.dp))
        }
        LiveText(title, color = if (live) Color.White else Color(0xFFC9CCD6), size = 11.sp, weight = FontWeight.Black)
        Spacer(Modifier.weight(1f))
        count?.let { LiveText(if (it == 1) stringResource(R.string.iptv_sports_one_game) else stringResource(R.string.iptv_sports_games_count, it), color = SportsLook.Dim, size = 11.sp, weight = FontWeight.Bold) }
    }
}

// ------------------------------------------------------------------ buttons, rows and pop-ups

/** A rounded button (actions on the game page, in pop-ups): white when highlighted. */
@Composable
internal fun SportsAction(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    /** A coloured dot before the text (Record's red one). */
    dot: Color? = null,
    /** A team's colour behind the button (a game page's follow buttons). */
    tint: Color? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    if (tint != null && dot == null) {
        LiveText(
            text,
            modifier = modifier
                .clip(shape)
                .background(tint.copy(alpha = if (selected) 0.95f else 0.55f))
                .border(
                    if (focused) NuvioTheme.focusRing.border(2.dp)
                    else androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = if (selected) 0.45f else 0.22f)),
                    shape
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            color = Color.White.copy(alpha = if (enabled) 1f else 0.45f),
            size = 12.sp, weight = FontWeight.ExtraBold
        )
        return
    }
    if (dot != null) {
        Row(
            modifier
                .clip(shape)
                .background(if (selected) NuvioTheme.colors.Secondary else SportsLook.Card)
                .border(
                    if (focused) NuvioTheme.focusRing.border(2.dp)
                    else androidx.compose.foundation.BorderStroke(1.dp, if (selected) NuvioTheme.colors.Secondary else SportsLook.Border),
                    shape
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(dot))
            Spacer(Modifier.width(7.dp))
            LiveText(text, color = (if (selected) NuvioTheme.colors.OnSecondary else Color.White).copy(alpha = if (enabled) 1f else 0.45f), size = 12.sp, weight = FontWeight.ExtraBold)
        }
        return
    }
    LiveText(
        text,
        modifier = modifier
            .clip(shape)
            .background(if (selected) NuvioTheme.colors.Secondary else SportsLook.Card)
            .border(
                if (focused) NuvioTheme.focusRing.border(2.dp)
                else androidx.compose.foundation.BorderStroke(1.dp, if (selected) NuvioTheme.colors.Secondary else SportsLook.Border),
                shape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        color = (if (selected) NuvioTheme.colors.OnSecondary else Color.White).copy(alpha = if (enabled) 1f else 0.45f),
        size = 12.sp, weight = FontWeight.ExtraBold
    )
}

/** A line in a Sports pop-up: white when highlighted, like the cards. */
@Composable
internal fun SportsMenuRow(
    label: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    /** A small button at the end of the line, reached with Right (for example "Turn all off"). */
    action: String? = null,
    onAction: () -> Unit = {},
    onClick: () -> Unit
) {
    if (action == null) {
        SportsMenuLine(label, modifier.fillMaxWidth(), detail, onClick)
        return
    }
    // The line and its button are two separate things to highlight (Right goes from one to the other).
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SportsMenuLine(label, modifier.weight(1f), detail, onClick)
        Spacer(Modifier.width(10.dp))
        SportsAction(action, onClick = onAction)
    }
}

@Composable
private fun SportsMenuLine(label: String, modifier: Modifier, detail: String?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .clip(SportsLook.SmallShape)
            .background(if (focused) NuvioTheme.colors.FocusBackground.copy(alpha = 0.25f) else Color.Transparent)
            .border(if (focused) NuvioTheme.focusRing.border(2.dp) else androidx.compose.foundation.BorderStroke(0.dp, Color.Transparent), SportsLook.SmallShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiveText(label, color = Color.White, size = 15.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        detail?.let { LiveText(it, color = SportsLook.Dim, size = 12.sp) }
    }
}

/**
 * A Sports pop-up: the same dark card and border as the game cards, with an optional band at
 * the top (the game, in its teams' colours). A long press that opened it can't also press the
 * first item (the rest of that press is swallowed), like Live TV's pop-ups.
 */
@Composable
internal fun SportsDialog(
    onDismiss: () -> Unit,
    width: Dp = 520.dp,
    header: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    var sawKeyDown by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .onPreviewKeyEvent { e ->
                    when (e.type) {
                        KeyEventType.KeyDown -> if (!sawKeyDown && e.nativeKeyEvent.repeatCount > 0) true else { sawKeyDown = true; false }
                        KeyEventType.KeyUp -> !sawKeyDown
                        else -> false
                    }
                }
                .widthIn(min = 320.dp, max = width)
                .heightIn(max = 620.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(SportsLook.Card)
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
        ) {
            header?.invoke()
            Column(Modifier.padding(18.dp)) { content() }
        }
    }
}

/** The top of a pop-up about a game: the two teams on their bands, or the event's band. */
@Composable
internal fun GameHeaderBands(ev: SportsEvent, hideScores: Boolean) {
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    if (sides.size == 2) {
        val showScore = ev.hasScore && !hideScores
        val lead = if (showScore) sides.maxByOrNull { it.score?.toDoubleOrNull() ?: 0.0 } else null
        val tied = showScore && sides[0].score == sides[1].score
        Column(Modifier.fillMaxWidth()) {
            sides.forEach { s ->
                TeamBand(ev.id, s, showScore, showScore && !tied && s != lead, followed = false, modifier = Modifier.height(46.dp), logo = 32.dp, name = 15.sp, score = 22.sp,
                    offenseSport = sport.takeIf { ev.state == GameState.LIVE && !hideScores })
            }
        }
    } else {
        EventBand(ev, league, sport, Modifier.fillMaxWidth().height(64.dp))
    }
}

/**
 * A channel on the game page, in one compact row: logo; the channel's name (tags like "UK:" taken
 * off) with PLAYING / MAYBE / BEST beside it; what its guide says (or, when the stream check found
 * a problem, that). On the right the picture quality as small badges (4K / FHD / HD / SD, plus the
 * frame rate when it's 50 or 60: solid when measured, dashed when only guessed) and, under them in
 * small text, the name's tags and the playlist it comes from. The show's progress runs along the bottom.
 */
@Composable
internal fun SportsChannelRow(
    m: ChannelMatch,
    finished: Boolean,
    playing: Boolean,
    now: Long,
    modifier: Modifier = Modifier,
    /** The event's start: a channel airing it at another time shows its own time. */
    eventStartMs: Long? = null,
    use24h: Boolean = false,
    /** The same channel's other copies folded into this row (ESPN HD, ESPN SD): kept as backups. */
    copies: List<ChannelMatch> = emptyList(),
    /** What the channel's guide says (on now, later, something else on): a coloured line of its own. */
    guide: GuideLine? = null,
    /** Observed stream health for this exact source; copies never inherit the leading result. */
    probe: SportsProbeResult? = null,
    showProbe: Boolean = false,
    /** A reordered, keyed row keeps its focus and scrolls with its channel rather than its old slot. */
    probePosition: Int? = null,
    /** The best picture of this game's channels: a small BEST beside the name. */
    best: Boolean = false,
    /** Picked, waiting for the channel check to let go of the provider: shows STARTING. */
    starting: Boolean = false,
    showMatchConfidence: Boolean = true,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(showProbe, probePosition, focused) {
        if (showProbe && probePosition != null && focused) {
            androidx.compose.runtime.withFrameNanos { }
            bringIntoView.bringIntoView()
        }
    }
    val accent = NuvioTheme.colors.Secondary
    val ink = Color.White
    val sub = SportsLook.Dim
    val withGuide = guide != null && !finished
    val (tags, name) = remember(m.channel.name) { ChannelNameTags.split(m.channel.name) }
    val check = probe.takeIf { showProbe }
    // Problems and account holds replace the guide line. Working checks need no extra line.
    val problem = check != null && check.status in PROBLEMS
    val down = check?.status == com.nuvio.tv.livetv.sports.probe.SportsProbeStatus.UNAVAILABLE
    Box(
        modifier
            .bringIntoViewRequester(bringIntoView)
            .fillMaxWidth()
            .height(56.dp)
            .sportsFrame(focused, false, accent, radius = 12.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp).graphicsLayer { alpha = if (down && !focused) 0.6f else 1f },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(width = 50.dp, height = 34.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) { ChannelLogo(m.channel.logo, backup = m.channel.logoBackup, size = 26.dp) }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveText(name, modifier = Modifier.weight(1f, fill = false), color = ink, size = 13.sp, weight = FontWeight.ExtraBold, maxLines = 1)
                    when {
                        starting && !playing -> { Spacer(Modifier.width(7.dp)); PlayingBadge(accent, text = stringResource(R.string.iptv_sports_starting_badge)) }
                        playing -> { Spacer(Modifier.width(7.dp)); PlayingBadge(accent) }
                        // The guide line already says whether it's on: the badge only flags a guess.
                        !showMatchConfidence || (m.sure && withGuide) -> Unit
                        m.sure -> { Spacer(Modifier.width(7.dp)); SportsBadge(stringResource(R.string.iptv_sports_showing_it), accent, NuvioTheme.colors.OnSecondary) }
                        else -> {
                            Spacer(Modifier.width(7.dp))
                            LiveText(
                                stringResource(R.string.iptv_sports_maybe_badge),
                                modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                                    .padding(horizontal = 7.dp, vertical = 1.dp),
                                color = Color(0xFFC9CCD6), size = 9.sp, weight = FontWeight.Black
                            )
                        }
                    }
                    if (best && !down) {
                        Spacer(Modifier.width(7.dp))
                        LiveText(stringResource(R.string.iptv_sports_best_badge), color = accent, size = 9.sp, weight = FontWeight.Black)
                    }
                }
                Spacer(Modifier.height(2.dp))
                val line = when {
                    focused && !m.sure -> stringResource(R.string.iptv_sports_guess_reason, m.how.text())
                    finished -> if (m.catchup) stringResource(R.string.iptv_sports_replay_from_start) else stringResource(R.string.iptv_sports_no_replay_channel)
                    else -> m.program?.title?.takeIf { it != m.channel.name } ?: m.channel.group
                }.let { base ->
                    val p = m.program
                    if (p != null && eventStartMs != null && kotlin.math.abs(p.startMs - eventStartMs) > 20 * 60_000L)
                        stringResource(R.string.iptv_sports_airs_at, com.nuvio.tv.livetv.ui.formatClock(p.startMs, use24h), base) else base
                }
                when {
                    problem || check?.waitingForAccount == true -> SportsProbeStatusLine(check, now)
                    withGuide && guide != null -> {
                        // "● Live PL: Everton v Liverpool": on now needs no words, the dot says it.
                        val detail = if (focused && !m.sure) line else guide.detail ?: line
                        val text = if (guide.kind == GuideKind.NOW) detail else "${guide.text} · $detail"
                        GuideLineText(GuideLine(guide.kind, text, guide.detail), textColor = if (guide.kind == GuideKind.NOW) Color(0xFFC9CCD6) else null)
                    }
                    else -> LiveText(line, color = sub, size = 10.sp, maxLines = 1)
                }
            }
            Spacer(Modifier.width(10.dp))
            val quality = remember(m.channel.name, m.channel.sourceId, m.quality, showProbe, probe) {
                sportsRowQuality(m, check)
            }
            // Its other copies: their qualities ("+ HD SD"), or how many when they don't say.
            val more = copies.takeIf { it.isNotEmpty() }?.let { c ->
                val qs = c.mapNotNull { it.quality }.distinct().filter { it != m.quality }
                if (qs.size == c.size) "+ " + qs.joinToString(" ") else "+${c.size}"
            }
            val from = listOfNotNull(
                tags.takeIf { it.isNotEmpty() }?.joinToString(" · "),
                m.channel.sourceName.takeIf { it.isNotBlank() },
                more
            ).joinToString(" · ")
            Column(Modifier.widthIn(max = 150.dp), horizontalAlignment = Alignment.End) {
                val tier = quality?.tier
                val rate = quality?.rateBadge
                if (tier != null || rate != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (tier != null) QualityBadge(tier, quality?.sizeMeasured == true, accent)
                    if (rate != null) QualityBadge(rate, quality?.rateMeasured == true, accent)
                }
                if (from.isNotEmpty()) {
                    if (tier != null || rate != null) Spacer(Modifier.height(3.dp))
                    LiveText(from, color = sub, size = 9.sp, weight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        m.program?.takeIf { !finished && !down && now in it.startMs until it.stopMs }?.let { p ->
            val f = ((now - p.startMs).toFloat() / (p.stopMs - p.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(f).height(2.dp).background(accent.copy(alpha = if (m.sure) 1f else 0.5f)))
        }
    }
}

private val PROBLEMS = setOf(
    com.nuvio.tv.livetv.sports.probe.SportsProbeStatus.UNAVAILABLE,
    com.nuvio.tv.livetv.sports.probe.SportsProbeStatus.UNVERIFIED,
    com.nuvio.tv.livetv.sports.probe.SportsProbeStatus.PROTECTED,
)

/**
 * A picture-quality badge on a channel row: 4K in the theme's colour, FHD white, HD grey, SD and
 * frame rates outlined. Measured on the stream: solid. Only guessed (from the channel's name or a
 * saved value): a dashed outline instead of a fill.
 */
@Composable
internal fun QualityBadge(text: String, measured: Boolean, accent: Color) {
    val shape = RoundedCornerShape(5.dp)
    // fill: the solid badge's colour; ink: its text; line: the dashed outline and text when guessed.
    val (fill, ink, line) = when (text) {
        "4K" -> Triple(accent, NuvioTheme.colors.OnSecondary, accent)
        "FHD" -> Triple(Color(0xFFE6E9F0), Color(0xFF141821), Color(0xFFE6E9F0))
        "HD" -> Triple(Color.White.copy(alpha = 0.24f), Color.White, Color.White.copy(alpha = 0.7f))
        else -> Triple(null, Color(0xFFC9CCD6), Color.White.copy(alpha = 0.45f))
    }
    val base = Modifier.clip(shape)
    val look = when {
        measured && fill != null -> base.background(fill)
        measured -> base.border(1.dp, Color.White.copy(alpha = 0.35f), shape)
        else -> base.drawBehind {
            val w = 1.dp.toPx()
            drawRoundRect(
                color = line,
                topLeft = Offset(w / 2, w / 2),
                size = Size(size.width - w, size.height - w),
                cornerRadius = CornerRadius(5.dp.toPx()),
                style = Stroke(width = w, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())))
            )
        }
    }
    LiveText(
        text,
        modifier = look.padding(horizontal = 5.dp, vertical = 1.dp),
        color = if (measured || fill == null) ink else line.copy(alpha = 1f),
        size = 10.sp, weight = FontWeight.Black, maxLines = 1
    )
}

/**
 * Tags providers put in front of channel names ("UK: ", "VIP: ", "CA: NOW: ", "[HD] ", "US | "),
 * split off for display: the name shows without them and the tags go in the small line under the
 * quality badges. Only short codes count (three letters or fewer, or a quality like FHD/UHD), and
 * a name is never left empty or a single letter. Picture-quality words anywhere in the name
 * ("4K", "UHD", "3840P", "1080p", "50fps", "HEVC", also in raised letters like ᵁᴴᴰ) are dropped
 * too, since the badges beside the name already show them.
 */
internal object ChannelNameTags {
    private val QUALITY = setOf("4K", "UHD", "FHD", "HD", "SD", "HEVC")

    fun split(name: String): Pair<List<String>, String> {
        val tags = mutableListOf<String>()
        var s = name.trim()
        while (true) {
            val bracket = when (s.firstOrNull()) { '[' -> ']'; '(' -> ')'; '|' -> '|'; else -> null }
            val (tag, rest) = if (bracket != null) {
                val end = s.indexOf(bracket, 1)
                if (end !in 2..6) break
                s.substring(1, end).trim() to s.substring(end + 1)
            } else {
                val word = s.takeWhile { it.isLetterOrDigit() || it == '+' }
                val after = s.substring(word.length).trimStart(' ')
                val code = word.length in 1..3 || word.uppercase() in QUALITY
                if (!code || after.isEmpty() || after[0] !in ":|") break
                word to after.substring(1)
            }
            val left = rest.trimStart(' ', '-', '–', ':', '|')
            if (tag.isBlank() || left.length < 2) break
            tags += tag.uppercase()
            s = left
        }
        return tags to withoutQualityWords(s)
    }

    private val QUALITY_WORD = Regex(
        "(?:8k|4k|uhd|qhd|fhd|hd|sd|hevc|h\\.?26[45]|x26[45]|hdr10\\+?|hdr|" +
            "[0-9]{3,4}[pi](?:[0-9]{2,3}(?:fps)?)?|[0-9]{3,4}[x×][0-9]{3,4}|[0-9]{2,3}(?:[.][0-9]{1,3})?fps)",
        RegexOption.IGNORE_CASE
    )
    private const val EDGE = "[](){}|/•·,:;*-–— "

    /** The name without its picture-quality words; unchanged when that would leave under 2 letters. */
    fun withoutQualityWords(name: String): String {
        // Raised or small letters glued to the name ("SPORTSᵁᴴᴰ") become their own word first.
        val spaced = StringBuilder()
        var wasRaised: Boolean? = null
        name.forEach { c ->
            val raised = c.isRaised()
            if (wasRaised != null && raised != wasRaised && !c.isWhitespace() && spaced.lastOrNull()?.isWhitespace() == false) spaced.append(' ')
            spaced.append(c)
            wasRaised = if (c.isWhitespace()) null else raised
        }
        val words = spaced.split(' ').filter { it.isNotEmpty() }
        val kept = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val plain = com.nuvio.tv.livetv.ui.ChannelNameSort.foldFancy(words[i]).trim { it in EDGE }
            val next = words.getOrNull(i + 1)?.let { com.nuvio.tv.livetv.ui.ChannelNameSort.foldFancy(it).trim { c -> c in EDGE } }
            when {
                // "Ultra HD", "Full HD"
                (plain.equals("ultra", true) || plain.equals("full", true)) && next.equals("hd", true) -> i += 2
                plain.isNotEmpty() && plain.split('/', '-').all { QUALITY_WORD.matches(it) } -> i++
                else -> { kept += words[i]; i++ }
            }
        }
        val out = kept.joinToString(" ")
            .replace(Regex("[(\\[{]\\s*[)\\]}]"), " ")      // brackets left empty
            .replace(Regex("\\s+"), " ")
            .trim { it in EDGE }
        return if (out.count { it.isLetterOrDigit() } >= 2) out else name.trim()
    }

    private fun Char.isRaised(): Boolean = code == 0x00B2 || code == 0x00B3 || code == 0x00B9 ||
        code in 0x02B0..0x02E4 || code in 0x1D2C..0x1D6A || code in 0x1D9C..0x1DBF || code in 0x2070..0x209F
}

/** A text that fits on one line, cut with "…" (for the narrow info strip under the video). */
@Composable
internal fun OneLine(text: String, color: Color, size: TextUnit, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier) {
    androidx.compose.material3.Text(text, color = color, fontSize = size, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/**
 * Holding ◀ or ▶ in a sideways list: one item at a time, and never out of the list (to the side
 * menu, or the list on the left) while the next item is still off screen.
 */
@Composable
internal fun Modifier.steadyRowKeys(
    state: androidx.compose.foundation.lazy.LazyListState,
    index: Int,
    count: Int,
    requesterAt: (Int) -> androidx.compose.ui.focus.FocusRequester
): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val target = when (e.key) {
            androidx.compose.ui.input.key.Key.DirectionLeft -> index - 1
            androidx.compose.ui.input.key.Key.DirectionRight -> index + 1
            else -> return@onPreviewKeyEvent false
        }
        // At the end: a held button stops there (a single press still moves on, as usual).
        if (target !in 0 until count) return@onPreviewKeyEvent e.nativeKeyEvent.repeatCount > 0
        if (state.layoutInfo.visibleItemsInfo.any { it.index == target }) {
            runCatching { requesterAt(target).requestFocus() }.isSuccess
        } else {
            scope.launch {
                state.scrollToItem(target)
                runCatching { requesterAt(target).requestFocus() }
            }
            true
        }
    }
}

/**
 * Holding a direction on the remote stays inside this list or row: a held ◀ ▶ (or ▲ ▼) stops at
 * the end instead of carrying on into another part of the screen (the side menu, the filters).
 * A single press still moves out, as usual. [horizontal] / [vertical]: which directions it holds.
 */
@Composable
internal fun Modifier.keepFocusWhileHeld(horizontal: Boolean = true, vertical: Boolean = true, neverRight: Boolean = false): Modifier {
    val held = remember { BooleanArray(1) }
    return this
        .onPreviewKeyEvent { e ->
            when (e.type) {
                KeyEventType.KeyDown -> held[0] = e.nativeKeyEvent.repeatCount > 0
                KeyEventType.KeyUp -> held[0] = false
            }
            false
        }
        .focusProperties {
            onExit = {
                val d = requestedFocusDirection
                val sideways = d == androidx.compose.ui.focus.FocusDirection.Left || d == androidx.compose.ui.focus.FocusDirection.Right
                val upDown = d == androidx.compose.ui.focus.FocusDirection.Up || d == androidx.compose.ui.focus.FocusDirection.Down
                // [neverRight]: nothing belongs to the right (a list beside the video window).
                if (neverRight && d == androidx.compose.ui.focus.FocusDirection.Right) cancelFocusChange()
                else if (held[0] && ((horizontal && sideways) || (vertical && upDown))) cancelFocusChange()
            }
        }
        .focusGroup()
}
