package com.nuvio.tv.livetv.mui

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer as drawRecorded
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.asPainter
import com.nuvio.tv.livetv.modern.ModernPrefs
import com.nuvio.tv.livetv.sports.*
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Where a row's cursor is. One per row, kept while the row is scrolled away. */
internal class GameStripCursor(initial: Int, var id: String? = null) {
    var index by mutableIntStateOf(initial)

    companion object {
        val Saver = androidx.compose.runtime.saveable.listSaver<GameStripCursor, Any>(
            save = { listOf(it.index, it.id.orEmpty()) },
            restore = { GameStripCursor(it[0] as Int, (it[1] as String).ifEmpty { null }) },
        )
    }
}

/** The row on its way to the cursor's card: the cursor is there at once and the cards slide after it, as a list scrolls. */
internal class RowSlide {
    /** How far the cards still are from their place, in whole pixels, so a move too small to see draws nothing. */
    val away = mutableFloatStateOf(0f)
    private var left = 0f
    private var going: Job? = null

    /** The cards start [by] pixels further off than they are now. A press during a slide adds to it, as in a list. */
    fun start(by: Float, scope: CoroutineScope) {
        val scale = scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        // With animations off on the TV nothing slides.
        if (scale == 0f) return
        move(left + by)
        if (going?.isActive == true) return
        going = scope.launch {
            // A list starts its glide anew on every frame, for whatever distance is left by then. So the cards set off
            // quickly and slow down over about half a second, however short the glide itself is.
            val glide = muiScrollSpec().vectorize(Float.VectorConverter)
            val still = AnimationVector1D(0f)
            var last = withFrameNanos { it }
            while (abs(left) >= 0.5f) withFrameNanos { now ->
                move(glide.getValueFromNanos(((now - last) / scale).roundToLong(), AnimationVector1D(left), still, still).value)
                last = now
            }
            move(0f)
        }
    }

    private fun move(to: Float) {
        left = to
        away.floatValue = to.roundToInt().toFloat()
    }
}

/**
 * Counts the pictures and colours that have come in. Every press draws the row anyway, and picks up whatever is
 * there, so an arrival has its cards painted again only once the highlight has rested.
 */
private class Arrivals {
    var count = 0
        private set
    private val news = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    fun add() {
        count++
        news.trySend(Unit)
    }

    /** [prepare] paints the cards that changed, one a frame. */
    suspend fun publish(prepare: suspend () -> Unit) {
        for (one in news) {
            delay(32)
            while (true) {
                val left = com.nuvio.tv.RemoteMotion.pressedAt + REST_MS - android.os.SystemClock.uptimeMillis()
                if (left <= 0L) break
                delay(left)
            }
            com.nuvio.tv.RemoteMotion.awaitIdle()
            prepare()
        }
    }

    private companion object {
        const val REST_MS = 220L
    }
}

/** Everything one card shows, worked out without composing anything. Equal when nothing on it changed. */
private data class StripCard(
    val ev: SportsEvent, val league: League?, val sides: List<Side>, val two: Boolean, val crests: Boolean,
    val caption: String, val badge: String?, val day: String?, val tag: String?, val more: Int,
    val reminded: Boolean, val playing: Boolean,
)

/**
 * A whole row of game cards as ONE focus target drawn on one canvas, looking like [MuiMatchCard]. Moving along it
 * changes a number and redraws; bringing a row on screen composes one node instead of five cards.
 */
@Composable
internal fun MuiGameStrip(
    /** The row's key in the page's list. */
    rowKey: String,
    events: List<SportsEvent>,
    cursor: GameStripCursor,
    requester: FocusRequester,
    dates: SportsCardDates,
    use24h: Boolean,
    hideScores: Boolean,
    matches: Map<String, List<ChannelMatch>>,
    reminders: Set<String>,
    playingId: String?,
    artwork: SportsArtworkPositions,
    modifier: Modifier = Modifier,
    /** Games before the cursor are not drawn (My Sports); otherwise the one before peeks in, as in a list. */
    hideEarlier: Boolean,
    onFocused: (SportsEvent) -> Unit,
    onHold: ((SportsEvent, FocusRequester) -> Unit)?,
    onOpen: (SportsEvent, FocusRequester) -> Unit,
) {
    if (events.isEmpty()) return
    val context = LocalContext.current
    val ctx = context.applicationContext
    val density = LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val base = androidx.compose.material3.LocalTextStyle.current
    val layouts = remember(base, density) { HashMap<String, TextLayoutResult>() }
    val style = CardStyles.current
    val look = CardLook.cfg(style)
    val accent = Mui.accent
    val onAccent = Mui.onAccent
    val raised = Mui.Raised
    val dim = Mui.Dim
    val white = Mui.Text
    // A vector painter is a small composition of its own: only rows with a reminder need one.
    val bell = if (events.any { it.id in reminders }) rememberVectorPainter(Icons.Filled.NotificationsActive) else null
    val playingText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_sports_playing_badge)
    val liveText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.home_hero_live)
    var focused by remember { mutableStateOf(false) }
    // The cursor stays on its game when the list changes under it.
    // The cursor is only read while drawing and in effects, so a press never recomposes the row.
    remember(events, cursor) {
        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
            val i = events.indexOfFirst { it.id == cursor.id }
            if (i >= 0) cursor.index = i else {
                cursor.index = cursor.index.coerceIn(0, events.lastIndex)
                cursor.id = events[cursor.index].id
            }
        }
    }

    val cardW = with(density) { CARD_W.toPx() }
    val maxArtH = with(density) { CARD_H.toPx() }
    val gap = with(density) { CARD_GAP.toPx() }
    val room = with(density) { GLOW_ROOM.toPx() }
    val crestPx = (maxArtH * look.crest.toFloat()).roundToInt()
    val markPx = (maxArtH * LEAGUE_MARK_FRACTION).roundToInt().coerceAtLeast(1)

    fun text(value: String, size: Int, color: Color, maxWidth: Float, strong: Boolean = false): TextLayoutResult =
        layouts.getOrPut("$size|${color.value}|${maxWidth.roundToInt()}|$strong|$value") {
            if (layouts.size > 400) layouts.clear()
            measurer.measure(
                value,
                base.merge(TextStyle(color = color, fontSize = size.sp,
                    fontFamily = if (strong) com.nuvio.tv.ui.theme.MuiStrongFamily else base.fontFamily,
                    fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal)),
                overflow = TextOverflow.Ellipsis, softWrap = false, maxLines = 1,
                constraints = Constraints(maxWidth = maxWidth.roundToInt().coerceAtLeast(1)),
            )
        }

    val captionH = with(density) { text("Ag", 16, white, cardW, strong = true).size.height.toDp() }
    val captionBlock = 8.dp + captionH + 4.dp + 20.dp

    val cards = remember(events, matches, reminders, playingId, hideScores, use24h, dates) { HashMap<String, StripCard>() }
    fun makeCard(ev: SportsEvent): StripCard {
        val league = SportsCatalog.league(ev.leagueId)
        val sport = league?.sport ?: Sport.OTHER
        val sides = ev.ordered(sport)
        val two = sides.size == 2
        val midnight = ev.hasTime && sport == Sport.FIGHTING &&
            java.util.Calendar.getInstance().run {
                timeInMillis = ev.startMs
                get(java.util.Calendar.HOUR_OF_DAY) == 0 && get(java.util.Calendar.MINUTE) == 0
            }
        val channels = matches[ev.id]
        return StripCard(
            ev, league, sides, two, two && sport != Sport.TENNIS,
            caption = if (two) "${sides[0].team.name} ${if (sport.homeFirst) "vs" else "at"} ${sides[1].team.name}" else ev.title,
            badge = finishedCardScore(ev.state, sides, hideScores)
                ?: if (ev.state != GameState.LIVE && !midnight) startLabel(context, ev, use24h) else null,
            day = dates.label(ev.startMs, midnight),
            tag = channels?.firstOrNull()?.channel?.name?.let { shortChannelName(it) },
            more = ((channels?.size ?: 0) - 1).coerceAtLeast(0),
            reminded = ev.id in reminders,
            playing = ev.id == playingId,
        )
    }
    fun cardAt(i: Int): StripCard = events[i].let { ev -> cards.getOrPut(ev.id) { makeCard(ev) } }

    val graphics = LocalGraphicsContext.current
    val shelf = artwork.shelf
    val row = remember(rowKey, graphics) { CardRow(rowKey) }
    DisposableEffect(row, shelf) {
        shelf.rows.add(row)
        onDispose {
            shelf.rows.remove(row)
            row.release(graphics)
        }
    }

    // Pictures for the cards on screen and one beyond. Drawing only ever looks them up.
    val arrivals = remember { Arrivals() }
    // Pictures that could not be had: not asked for again on every press.
    val missing = remember { HashSet<String>() }
    val crestImages = remember { HashMap<String, ImageBitmap>() }
    val shadows = remember { HashMap<String, ImageBitmap>() }
    val pictures = remember { HashMap<String, ImageBitmap>() }
    val logoUrls = remember { HashMap<String, String>() }
    fun logoUrl(team: TeamInfo): String? = logoUrls[team.key] ?: SportsLogoResolver.peek(team) ?: team.logo

    LaunchedEffect(events, crestPx, style) {
        snapshotFlow { cursor.index }.collectLatest { index ->
            val from = (index - 1).coerceIn(0, events.lastIndex)
            val near = events.subList(from, minOf(events.size, index + 6))
            // Drop strong references before loading the next window. Coil owns shared bitmaps.
            val crests = near.flatMap { ev -> ev.ordered(SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER) }
                .mapNotNullTo(HashSet()) { logoUrl(it.team) }
            crestImages.keys.retainAll(crests)
            shadows.keys.retainAll(crests)
            pictures.keys.retainAll(near.mapNotNullTo(HashSet()) { SportsPosters.peek(it)?.cardImage })
            val loader = coil3.SingletonImageLoader.get(ctx)
            for (ev in near) {
                val league = SportsCatalog.league(ev.leagueId)
                val sport = league?.sport ?: Sport.OTHER
                val sides = ev.ordered(sport)
                if (league != null) knownLeagueBadge(league.id)?.let { url ->
                    val slot = artwork.badges.slot(url, markPx)
                    if (slot.image == null) {
                        slot.loadBadge(ctx, url, markPx)
                        if (slot.image != null) arrivals.add()
                    }
                }
                if (sides.size == 2 && sport != Sport.TENNIS) {
                    for (side in sides) {
                        val url = logoUrl(side.team)?.takeIf { it.isNotBlank() } ?: continue
                        if (url !in crestImages) {
                            val cached = artwork.logos.get(url, crestPx)?.takeUnless { it.isRecycled }
                            val bitmap = cached ?: runCatching {
                                var image = loader.execute(crestRequest(ctx, url, crestPx)).image
                                if (image == null) image = loader.execute(
                                    SportsImages.request(ctx, SportsImages.secure(url), crestPx)).image
                                (image as? coil3.BitmapImage)?.bitmap
                            }.getOrNull()
                            if (bitmap != null) {
                                artwork.logos.put(url, crestPx, bitmap)
                                crestImages[url] = bitmap.asImageBitmap()
                                arrivals.add()
                            }
                        }
                        if (url !in shadows) {
                            val shadow = CrestMasks.peekShadow(url)
                                ?: runCatching { CrestMasks.shadowStored(ctx, url) ?: CrestMasks.shadow(ctx, url) }.getOrNull()
                            if (shadow != null) { shadows[url] = shadow.asImageBitmap(); arrivals.add() }
                        }
                    }
                }
                if (CardStyles.hasGhost(style) && sides.size == 2 && sport != Sport.TENNIS) {
                    for (side in sides) {
                        val url = side.team.logo?.takeIf { it.isNotBlank() } ?: continue
                        val key = "ghost|${side.team.key}|$url"
                        if (key in missing || CrestMasks.peekGhost(side.team, url) != null) continue
                        val ghost = runCatching { CrestMasks.ghost(ctx, side.team, url) }
                        if (ghost.getOrNull() != null) arrivals.add()
                        else if (ghost.exceptionOrNull() !is kotlinx.coroutines.CancellationException) missing += key
                    }
                }
                if (SportsPosters.wants(ev, league)) {
                    val art = SportsPosters.peek(ev) ?: runCatching { SportsPosters.artFor(ctx, ev, league) }.getOrNull()
                    val url = art?.cardImage
                    if (url != null && url !in pictures) {
                        val image = runCatching { loader.execute(artRequest(ctx, url, 640, 360)).image }.getOrNull()
                        (image as? coil3.BitmapImage)?.bitmap?.let { pictures[url] = it.asImageBitmap(); arrivals.add() }
                    }
                }
            }
        }
    }
    // Team colours and provider logos that are only known after a lookup, once the row has settled.
    LaunchedEffect(events) {
        snapshotFlow { cursor.index }.collectLatest { index ->
            delay(300)
            com.nuvio.tv.RemoteMotion.awaitIdle()
            for (ev in events.subList((index - 1).coerceIn(0, events.lastIndex), minOf(events.size, index + 6))) {
                val sport = SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER
                if (ev.sides.size != 2 || sport == Sport.TENNIS) continue
                for (side in ev.sides) {
                    val team = side.team
                    if (SportsLogoResolver.peek(team) == null && team.key !in logoUrls) {
                        runCatching { SportsLogoResolver.resolve(ctx, team)?.url }.getOrNull()
                            ?.let { logoUrls[team.key] = it; arrivals.add() }
                    }
                    val url = logoUrl(team)?.takeIf { it.isNotBlank() } ?: continue
                    if (measuredTeamColor(team.name) == null && teamCardColor(TeamColors.paint(team)) == null &&
                        MuiLogoColors.peek(url) == null && MuiLogoColors.dominant(url) != null) arrivals.add()
                }
            }
        }
    }

    fun paintOf(team: TeamInfo): Color {
        measuredTeamColor(team.name)?.let { return it }
        val known = TeamColors.paint(team)
        teamCardColor(known)?.let { return Color(it) }
        return logoUrl(team)?.let { MuiLogoColors.peek(it) } ?: teamColor(known)
    }

    val latestFocused by rememberUpdatedState(onFocused)
    LaunchedEffect(events) {
        snapshotFlow { if (focused) events[cursor.index.coerceIn(0, events.lastIndex)] else null }
            .collect { if (it != null) latestFocused(it) }
    }

    val corner = with(density) { CARD_R.toPx() }

    fun DrawScope.chip(value: String, background: Color, color: Color, x: Float, y: Float, padX: Float, padY: Float, room: Float): Float {
        val label = text(value, 12, color, (room - 2 * padX).coerceAtLeast(1f))
        val w = label.size.width + 2 * padX
        val h = label.size.height + 2 * padY
        drawRoundRect(background, Offset(x, y), Size(w, h), CornerRadius(h / 2f))
        drawText(label, topLeft = Offset(x + padX, y + padY))
        return w
    }

    fun DrawScope.image(bitmap: ImageBitmap, cx: Float, cy: Float, box: Float, alpha: Float = 1f, tint: Color? = null) {
        val scale = box / maxOf(bitmap.width, bitmap.height)
        val w = (bitmap.width * scale).roundToInt()
        val h = (bitmap.height * scale).roundToInt()
        drawImage(bitmap, dstOffset = IntOffset((cx - w / 2f).roundToInt(), (cy - h / 2f).roundToInt()),
            dstSize = IntSize(w, h), alpha = alpha,
            colorFilter = tint?.let { ColorFilter.tint(it, BlendMode.SrcIn) })
    }

    fun DrawScope.crest(team: TeamInfo, cx: Float, cy: Float, size: Float, shade: Float) {
        val url = logoUrl(team)?.takeIf { it.isNotBlank() }
        if (url == null) {
            val color = teamColor(team)
            drawCircle(Brush.linearGradient(listOf(color, lerp(color, Color.Black, 0.26f)),
                Offset(cx - size * 0.13f, cy - size / 2f), Offset(cx + size * 0.13f, cy + size / 2f)), size / 2f, Offset(cx, cy))
            val label = text(team.abbr.take(3), (size / this.density / 3.2f).toInt().coerceAtLeast(10), white, size)
            drawText(label, topLeft = Offset(cx - label.size.width / 2f, cy - label.size.height / 2f))
            return
        }
        val bitmap = crestImages[url] ?: artwork.logos.get(url, crestPx)?.takeUnless { it.isRecycled }?.asImageBitmap()
        if (bitmap == null) {
            drawCircle(Color.White.copy(alpha = 0.10f), radius = size * 0.36f, center = Offset(cx, cy))
            return
        }
        (shadows[url] ?: CrestMasks.peekShadow(url)?.asImageBitmap())?.let {
            image(it, cx, cy + 2.dp.toPx(), size, shade.coerceIn(0.25f, 0.30f), Color.Black)
        }
        image(bitmap, cx, cy, size)
    }

    fun DrawScope.art(card: StripCard, h: Float) {
        val league = card.league
        val official = officialLeagueColor(league)
        val c1 = if (card.crests) paintOf(card.sides[0].team) else official
        val c2 = if (card.crests) paintOf(card.sides[1].team) else companion(official)
        drawRect(raised)
        val poster = if (SportsPosters.wants(card.ev, league)) SportsPosters.peek(card.ev) else null
        val url = poster?.cardImage
        val picture = url?.let { pictures[it] }
        if (picture != null) {
            // Cropped to the card; a tall poster from the top, where its title usually is.
            val scale = maxOf(cardW / picture.width, h / picture.height)
            val srcW = (cardW / scale).roundToInt().coerceAtMost(picture.width)
            val srcH = (h / scale).roundToInt().coerceAtMost(picture.height)
            val top = if (url == poster.poster) 0 else (picture.height - srcH) / 2
            drawImage(picture, IntOffset((picture.width - srcW) / 2, top), IntSize(srcW, srcH),
                dstSize = IntSize(cardW.roundToInt(), h.roundToInt()))
            val shadeH = 46.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent), 0f, shadeH), size = Size(cardW, shadeH))
        } else if (card.crests) {
            // The design's own layers, in card coordinates.
            val art = matchPalette(style, c1, c2)
            art.layers.forEach { layer ->
                if (layer is Layer.Ghost) {
                    val team = card.sides[if (layer.left) 0 else 1].team
                    val logo = team.logo
                    val mask = if (logo.isNullOrBlank()) null else CrestMasks.peekGhost(team, logo)
                    if (mask != null) clipPath(polyPath(layer.clip, Size(cardW, h))) {
                        val boxH = h * layer.heightFactor
                        val boxW = boxH * 1.5f
                        val shift = cardW * (kotlin.math.abs(layer.xPercent) / 100f)
                        val scale = minOf(boxW / mask.bitmap.width, boxH / mask.bitmap.height)
                        val w = mask.bitmap.width * scale
                        val left = if (layer.left) -shift else cardW - w + shift
                        val alpha = when {
                            mask.contourOnly -> 0.12f
                            layer.dark -> maxOf(0.30f, layer.opacity * 3f)
                            else -> maxOf(0.18f, layer.opacity * 2f)
                        }
                        drawImage(mask.bitmap.asImageBitmap(),
                            dstOffset = IntOffset(left.roundToInt(), ((h - mask.bitmap.height * scale) / 2f).roundToInt()),
                            dstSize = IntSize(w.roundToInt(), (mask.bitmap.height * scale).roundToInt()),
                            alpha = alpha, colorFilter = ColorFilter.tint(Color(layer.tintArgb), BlendMode.SrcIn))
                    }
                } else drawLayer(layer)
            }
        } else {
            val colors = matchColors(c1, c2)
            val a = Math.toRadians(135.0)
            val dx = kotlin.math.sin(a).toFloat()
            val dy = -kotlin.math.cos(a).toFloat()
            val half = (kotlin.math.abs(dx * cardW) + kotlin.math.abs(dy * h)) / 2f
            drawRect(Brush.linearGradient(*MATCH_STOPS.zip(colors).toTypedArray(),
                start = Offset(cardW / 2f - dx * half, h / 2f - dy * half),
                end = Offset(cardW / 2f + dx * half, h / 2f + dy * half)), size = Size(cardW, h))
        }
        val inset = h * 0.07f
        val px8 = 8.dp.toPx()
        val px2 = 2.dp.toPx()
        val gap6 = LEAGUE_MARK_GAP.toPx()
        val bellSide = if (card.reminded && bell != null) h * 0.14f else 0f
        val right = cardW - inset - if (bellSide > 0f) bellSide + gap6 else 0f
        // The mark is measured first: a long score gives way to it, and the mark moves aside for the score.
        val badge = league?.let { knownLeagueBadge(it.id) }?.let { artwork.badges.slot(it, markPx).image }?.asPainter(ctx)
        val source = badge?.intrinsicSize ?: Size.Zero
        val side = h * LEAGUE_MARK_FRACTION
        val scale = if (source.width > 0f && source.height > 0f) minOf(side / source.width, side / source.height) else 1f
        val label = if (league != null && badge == null) text(league.short, 13, white, cardW) else null
        val markW = when {
            badge != null -> if (source.width > 0f) source.width * scale else side
            label != null -> label.size.width.toFloat()
            else -> 0f
        }
        val room = cardTagRoom(right, inset, markW, gap6)
        val tagW = if (card.playing) chip(playingText, accent, onAccent, inset, inset, px8, px2, room)
        else if (card.ev.state == GameState.LIVE) chip(liveText, Color(0xAD000000), Color(0xFFE0262D), inset, inset, 9.dp.toPx(), px2, room)
        else if (card.badge != null) chip(card.badge, Color(0xAD000000), Color.White, inset, inset, px8, px2, room)
        else 0f
        if (bellSide > 0f && bell != null) {
            translate(cardW - inset - bellSide, inset) { with(bell) { draw(Size(bellSide, bellSide), colorFilter = ColorFilter.tint(Color.White)) } }
        }
        val markX = leagueMarkLeft(cardW, right, markW, inset + tagW, gap6)
        if (badge != null) {
            val tall = if (source.height > 0f) source.height * scale else side
            translate(markX, h * 0.17f - tall / 2f) { with(badge) { draw(Size(markW, tall)) } }
        } else if (label != null) drawText(label, topLeft = Offset(markX, h * 0.17f - 9.dp.toPx()))
        if (picture != null) return
        if (card.crests) {
            val size = h * look.crest.toFloat()
            val spread = look.cgap.toFloat() * 0.5f
            crest(card.sides[0].team, cardW * (0.5f - spread), h * 0.555f, size, look.halo.toFloat())
            crest(card.sides[1].team, cardW * (0.5f + spread), h * 0.555f, size, look.halo.toFloat())
        } else {
            val width = cardW - 28.dp.toPx()
            val lines = if (card.two) listOf(
                text(card.sides[0].team.name, 16, white, width), text("vs", 12, Color(0xFFE6E8EC), width),
                text(card.sides[1].team.name, 16, white, width),
            ) else listOfNotNull(
                text(card.ev.title, 17, white, width),
                card.ev.subtitle?.takeIf { it.isNotBlank() }?.let { text(it, 13, Color(0xFFE6E8EC), width) },
            )
            val pad = 28.dp.toPx()
            var y = pad + (h - pad - lines.sumOf { it.size.height }) / 2f
            for (line in lines) {
                drawText(line, topLeft = Offset(14.dp.toPx(), y))
                y += line.size.height
            }
        }
    }

    /** The pictures and colours a card is drawn from, so one arriving redraws only the cards that use it. */
    fun artOf(card: StripCard): List<Any?> {
        val found = ArrayList<Any?>(8)
        found += card.league?.let { knownLeagueBadge(it.id) }?.let { artwork.badges.slot(it, markPx).image }
        if (card.crests) for (side in card.sides) {
            val team = side.team
            val url = logoUrl(team)?.takeIf { it.isNotBlank() }
            found += url
            found += paintOf(team)
            if (url != null) {
                found += crestImages[url] ?: artwork.logos.get(url, crestPx)?.takeUnless { it.isRecycled }
                found += shadows[url] ?: CrestMasks.peekShadow(url)
            }
            found += team.logo?.takeIf { it.isNotBlank() }?.let { CrestMasks.peekGhost(team, it) }
        }
        if (SportsPosters.wants(card.ev, card.league)) found += SportsPosters.peek(card.ev)?.cardImage?.let { pictures[it] }
        return found
    }

    fun DrawScope.focusFrame(h: Float, seen: Float) {
        fun ring(by: Float, color: Color, width: Float) = drawRoundRect(color, Offset(-by, -by),
            Size(cardW + 2 * by, h + 2 * by), CornerRadius(corner + by), style = Stroke(width), alpha = seen)
        val inner = 1.dp.toPx()
        val w = 3.dp.toPx() + inner
        for (i in 1..6) ring(w + i * 2.6.dp.toPx(), accent.copy(alpha = 0.115f * (1f - (i - 1) / 6f)), 2.8.dp.toPx())
        ring(inner / 2f, Color(0xFF0D0D0D), inner)
        ring(inner + 1.25.dp.toPx(), accent, 2.5.dp.toPx())
    }

    fun DrawScope.below(card: StripCard, h: Float) {
        val caption = text(card.caption, 16, white, cardW, strong = true)
        var y = h + 8.dp.toPx()
        drawText(caption, topLeft = Offset((cardW - caption.size.width) / 2f, y))
        y += caption.size.height + 4.dp.toPx()
        val line = 20.dp.toPx()
        val space = 6.dp.toPx()
        val padX = 6.dp.toPx()
        val day = card.day?.let { text(it, 13, dim, cardW) }
        val more = if (card.tag != null && card.more > 0) text("+${card.more}", 13, dim, cardW) else null
        val used = (day?.size?.width?.plus(space) ?: 0f) + (more?.size?.width?.plus(space) ?: 0f)
        val tag = card.tag?.let { text(it, 12, white, (cardW - used - 2 * padX).coerceAtLeast(1f)) }
        val total = used + (tag?.let { it.size.width + 2 * padX } ?: -space)
        var x = ((cardW - total) / 2f).coerceAtLeast(0f)
        fun put(label: TextLayoutResult, left: Float) = drawText(label, topLeft = Offset(left, y + (line - label.size.height) / 2f))
        day?.let { put(it, x); x += it.size.width + space }
        tag?.let {
            val tall = it.size.height + 2.dp.toPx()
            drawRoundRect(raised, Offset(x, y + (line - tall) / 2f), Size(it.size.width + 2 * padX, tall), CornerRadius(5.dp.toPx()))
            put(it, x + padX)
            x += it.size.width + 2 * padX + space
        }
        more?.let { put(it, x) }
    }

    /** How tall the card itself is in a row this tall. */
    fun artHeight(total: Float): Float =
        with(density) { (total - 8.dp.toPx() - 8.dp.toPx() - captionBlock.toPx()).coerceIn(1f, maxArtH) }

    /** Paints a card again if anything on it changed since; true when there was something to do. */
    fun prepare(card: StripCard, h: Float): Boolean {
        val picture = row.pictures.getOrPut(card.ev.id) { CardPicture(graphics.createGraphicsLayer()) }
        if (picture.artAt != arrivals.count) {
            picture.artAt = arrivals.count
            picture.art = artOf(card)
        }
        val stamp = listOf(card, h, style, accent, raised, dim, white, picture.art)
        if (picture.stamp == stamp) return false
        picture.stamp = stamp
        picture.height = h
        val wide = cardW.roundToInt()
        val tall = h.roundToInt()
        val under = with(density) { captionBlock.toPx() }.roundToInt() + 1
        val outline = Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, wide.toFloat(), tall.toFloat(), CornerRadius(corner)))
        }
        // A plain density: handing the layer a draw scope as its density makes it ask itself forever.
        picture.layer.record(density, direction, IntSize(wide, tall + under)) {
            inset(0f, 0f, 0f, under.toFloat()) { clipPath(outline) { art(card, h) } }
            translate(0f, tall.toFloat()) { below(card, 0f) }
        }
        // Kept as one finished picture, so the gradients, crests and text are not painted again every frame.
        picture.layer.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
        return true
    }

    /** Prepares the cards around [index] one at a time, so no single frame has to paint a whole row. */
    suspend fun prepareAround(index: Int) {
        val at = index.coerceIn(0, events.lastIndex)
        val h = row.height.floatValue
        if (h <= 0f) return // Not measured yet: comes back once it is.
        val reach = maxOf(6, row.across)
        for (i in (at..at + reach) + (at - 1)) {
            if (i in events.indices) shelf.paint(row) { prepare(cardAt(i), h) }
        }
        // Far-off cards give their pictures back; a row without the highlight only keeps what it shows on arrival.
        val spare = if (focused) 2 else 0
        val near = events.subList(maxOf(0, at - 1 - spare), minOf(events.size, at + reach + 1 + spare)).mapTo(HashSet()) { it.id }
        row.release(graphics) { it in near }
    }
    val latestPrepare by rememberUpdatedState(suspend { prepareAround(cursor.index) })
    LaunchedEffect(arrivals) { arrivals.publish { latestPrepare() } }
    LaunchedEffect(cards, style, accent, raised, row, shelf.round.intValue) {
        snapshotFlow { Triple(cursor.index, row.height.floatValue, focused) }.collectLatest { latestPrepare() }
    }

    val slide = remember { RowSlide() }
    val slides = ModernPrefs.animationsOn && !LocalCardsJump.current
    val scope = rememberCoroutineScope()
    // While Down or Up is held and the rows fly past, no card shows the ring (as in MuiFocusBox).
    val passing = LocalSportsLanding.current?.dragging
    MuiFocusBox(
        modifier = modifier.fillMaxWidth().height(8.dp + CARD_H + captionBlock + 8.dp)
            .onPreviewKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionRight -> 1
                    Key.DirectionLeft -> -1
                    else -> return@onPreviewKeyEvent false
                }
                val next = cursor.index.coerceIn(0, events.lastIndex) + step
                // Left of the first game goes on to the side menu; right of the last stays put.
                if (next !in events.indices) return@onPreviewKeyEvent step > 0 || event.nativeKeyEvent.repeatCount > 0
                if (event.type == KeyEventType.KeyDown) {
                    cursor.index = next
                    cursor.id = events[next].id
                    if (slides) slide.start(step * (cardW + gap), scope)
                }
                true
            }
            // Not observed: screen readers get real cards instead of this strip (useGameStrip), and other
            // accessibility services would otherwise be sent the page again on every press.
            .semantics {
                contentDescription = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
                    cardAt(cursor.index.coerceIn(0, events.lastIndex)).caption
                }
            },
        scale = 1f,
        ring = false,
        requester = requester,
        onFocusChange = { focused = it },
        onLong = onHold?.let { hold -> { hold(events[cursor.index.coerceIn(0, events.lastIndex)], requester) } },
        onClick = { onOpen(events[cursor.index.coerceIn(0, events.lastIndex)], requester) },
    ) {
        Box(Modifier.fillMaxWidth().height(8.dp + CARD_H + captionBlock + 8.dp).onSizeChanged {
            // Known as soon as the row is measured, so its cards are painted before it is on screen.
            row.height.floatValue = artHeight(it.height.toFloat())
        }.drawBehind {
            row.changes.intValue // Draw again when a card was painted.
            val top = 8.dp.toPx()
            val h = artHeight(size.height)
            val current = cursor.index.coerceIn(0, events.lastIndex)
            val canvasWidth = size.width
            val canvasHeight = size.height
            val away = LinkedHashMap(row.pictures)
            val span = cardW + gap
            // Where the cursor's card is: its place, or on the way there.
            val start = room + slide.away.floatValue
            clipRect(0f, -room, canvasWidth, canvasHeight + room) {
                fun show(i: Int) {
                    val x = start + (i - current) * span
                    // My Sports: a game fades out as it slides past the first place.
                    val seen = if (hideEarlier && x < room) 1f + (x - room) / span else 1f
                    if (seen < 0.01f) return
                    val card = cardAt(i)
                    // A card that only needs an update keeps its picture until its turn comes (prepareAround).
                    // Not observed: the row's changes above say when to draw again.
                    if (away.remove(card.ev.id)?.height != h)
                        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { prepare(card, h) }
                    val layer = row.pictures.getValue(card.ev.id).layer
                    if (layer.alpha != seen) layer.alpha = seen
                    // Whole pixels, so a card kept as a picture stays sharp.
                    translate(x.roundToInt().toFloat(), top.roundToInt().toFloat()) {
                        // Under the picture, which holds the caption too: the glow never covers the words.
                        if (focused && i == current && passing?.value != true) focusFrame(h, seen)
                        drawRecorded(layer)
                    }
                }
                val first = (current - floor((start + cardW) / span).toInt()).coerceIn(0, events.lastIndex)
                val last = (current + ceil((canvasWidth - start) / span).toInt() - 1).coerceIn(first, events.lastIndex)
                for (i in first..last) if (i != current) show(i)
                // On top, so its glow lies over the cards beside it.
                show(current)
                row.across = ceil((canvasWidth - room) / span).toInt()
            }
            // The ones just off either end stay ready for the next press.
            drawUnseen(away.values)
        })
    }
}
