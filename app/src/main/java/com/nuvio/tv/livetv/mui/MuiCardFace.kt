package com.nuvio.tv.livetv.mui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.Side
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.Standing
import com.nuvio.tv.livetv.sports.Standings
import com.nuvio.tv.livetv.sports.displayStatus
import com.nuvio.tv.livetv.ui.LiveMemo
import kotlin.math.roundToInt

/*
 * The four card designs (Split, Gradient, Stacked, Tiles): what a card says, where everything goes, and the drawing.
 * The game rows (one canvas per row), the single cards, the My Sports banner and the side panel all use this file, so
 * a design looks the same everywhere. Crests are placed by each caller at [FaceFrame.crests]. Everything here is laid
 * out left to right on the glass: in Arabic and Hebrew the caller hands the two teams over swapped.
 */

// ------------------------------------------------------------------ what a card says

/** The words of a card with no two teams: a race, a golf tournament, a fight card. */
internal data class FaceEvent(
    val title: String, val detail: String?,
    /** The running order, when scores may be shown. */
    val rows: List<Standing>,
    /** "1st", in the language on screen. */
    val first: String,
    val league: String, val leagueShort: String,
)

/** What the design shows beside the crests. [paler]: the side that lost (only once the score is on the card), or -1. */
internal data class FaceFacts(
    val names: List<FaceName> = emptyList(), val scores: Pair<String, String>? = null, val paler: Int = -1, val event: FaceEvent? = null,
) {
    fun turned() = copy(names = names.reversed(), scores = scores?.let { it.second to it.first }, paler = if (paler < 0) -1 else 1 - paler)
}

/** [record]: the team's wins and losses ("11-5"), or null when the card doesn't show it. */
internal data class FaceName(val name: String, val abbr: String, val record: String? = null)

internal fun faceFacts(ctx: Context, ev: SportsEvent, league: League?, sides: List<Side>, hideScores: Boolean): FaceFacts {
    val sport = league?.sport ?: Sport.OTHER
    if (sides.size != 2) {
        val rows = if (hideScores || ev.state == GameState.PRE || sport == Sport.FIGHTING || sport == Sport.WRESTLING || sport == Sport.TENNIS) emptyList()
        else ev.standings.take(3).map { it.copy(name = surname(it.name)) }
        val (title, detail) = if (sport == Sport.FIGHTING) fightWords(ev, hideScores) else ev.title to secondLine(ev)
        return FaceFacts(event = FaceEvent(title, detail, rows, Standings.ordinal(1, Standings.ordinalFormat(ctx)), league?.name.orEmpty(), league?.short.orEmpty()))
    }
    val scores = if (ev.hasScore && !hideScores) withoutOvers(sides[0].score.orEmpty()) to withoutOvers(sides[1].score.orEmpty()) else null
    val paler = if (scores == null || ev.state != GameState.POST || sides[0].winner == sides[1].winner) -1 else if (sides[0].winner) 1 else 0
    // Before the game, while it is on, and always in football. A record can tell how a game went, so not with scores hidden there.
    val records = if (sport == Sport.AMERICAN_FOOTBALL) !hideScores else ev.state == GameState.LIVE || (ev.state == GameState.PRE && scores == null)
    return FaceFacts(sides.map { s ->
        FaceName(s.team.name, s.team.abbr.ifBlank { surname(s.team.name).take(3).uppercase() }, s.record?.trim()?.takeIf { records && it.isNotEmpty() })
    }, scores, paler)
}

/** LIVE, with the clock beside it when scores are shown (a race or a round tells nothing, so it always has it). */
internal fun liveWords(ctx: Context, live: String, ev: SportsEvent, hideScores: Boolean): String {
    if (ev.statusCode == "live" || (hideScores && ev.sides.size == 2)) return live
    val status = displayStatus(ctx, ev, hideScores)?.takeIf { it.isNotBlank() && !it.equals(live, true) } ?: return live
    return "$live · $status"
}

private val NAME_ENDINGS = setOf("jr", "sr", "ii", "iii", "iv")

/** "Kyle Larson" -> "Larson", "Martin Truex Jr." -> "Truex": a card has room for one name. */
internal fun surname(name: String): String =
    name.trim().split(' ').filter { it.isNotBlank() }.lastOrNull { it.trimEnd('.').lowercase() !in NAME_ENDINGS } ?: name

/** Words a guide puts beside every fight, which say nothing about this one. */
private val EMPTY_WORDS = setOf("main card", "boxing", "ufc", "mma", "live", "fight card")

private fun secondLine(ev: SportsEvent): String? =
    ev.subtitle?.trim()?.takeIf { it.isNotEmpty() && !it.equals(ev.title.trim(), true) && it.lowercase() !in EMPTY_WORDS }

private val VERSUS = Regex("""\s+(?:vs\.?|v\.?)\s+""", RegexOption.IGNORE_CASE)
private val BEAT = Regex("""\s+def\.\s+""")

/** A fight card: who is fighting, then the event's name. */
internal fun fightWords(ev: SportsEvent, hideScores: Boolean): Pair<String, String?> {
    val title = ev.title.trim()
    val colon = title.indexOf(": ")
    if (colon > 0 && VERSUS.containsMatchIn(title.substring(colon))) return title.substring(colon + 2).trim() to title.substring(0, colon).trim()
    if (VERSUS.containsMatchIn(title)) return title to secondLine(ev)
    val bout = ev.standings.firstOrNull { VERSUS.containsMatchIn(it.name) || BEAT.containsMatchIn(it.name) }?.name ?: return title to secondLine(ev)
    // A finished bout has its winner first: with scores hidden the names go in alphabetical order.
    val words = if (hideScores) bout.split(VERSUS, BEAT).sorted().joinToString(" vs ") else bout
    return words to title
}

private fun String.split(a: Regex, b: Regex): List<String> = (if (b.containsMatchIn(this)) b else a).split(this).map { it.trim() }.filter { it.isNotEmpty() }

// ------------------------------------------------------------------ colours

private val tones = LiveMemo<Pair<Color, Color>, FaceTones>(48)
private fun rgb(c: Color) = doubleArrayOf(c.red.toDouble(), c.green.toDouble(), c.blue.toDouble())
private fun tonesOf(a: Color, b: Color): FaceTones = tones.get(a to b) { faceTones(rgb(a), rgb(b)) }

private val GOLD = Color(0xFFF2B705)
private val SOFT = Color(0xFFDBE2EE)
private val FAINT = Color(0xFFAAB4C5)
private val BOX = Color(0x80000000)
private const val PALE = 0.6f

// ------------------------------------------------------------------ where everything goes

internal class CrestSpot(val x: Float, val y: Float, val size: Float)

/**
 * One design laid out in a box of [w] x [h] pixels. [u] is how many pixels one design unit is (a card is 110 units tall);
 * the bands and tiles keep [top], [bottom] and [side] free. [scored]: a score is shown; [event]: there are no two teams.
 */
internal class FaceFrame(
    val style: CardStyle, val w: Float, val h: Float, val u: Float, val top: Float, bottom: Float, side: Float,
    val scored: Boolean, event: Boolean,
    /** Whether there is room for the teams' records (on a card and in the banner, not in the side panel). */
    val records: Boolean = false,
) {
    val plates: List<Rect> = when (style) {
        CardStyle.STACKED -> {
            val gap = 4 * u
            val tall = (h - top - bottom - gap) / 2f
            listOf(Rect(side, top, w - side, top + tall), Rect(side, top + tall + gap, w - side, h - bottom))
        }
        CardStyle.TILES -> {
            val gap = 5 * u
            val room = w - 2 * side - gap
            val first = if (event) room * 0.4f else room / 2f
            listOf(Rect(side, top, side + first, h - bottom), Rect(side + first + gap, top, w - side, h - bottom))
        }
        else -> emptyList()
    }

    val crests: List<CrestSpot> = when (style) {
        CardStyle.STACKED -> plates.map { CrestSpot(it.left + 20 * u, it.center.y, 28 * u) }
        CardStyle.TILES -> if (scored) plates.map { CrestSpot(it.center.x - 17 * u, it.center.y - 22 * u, 24 * u) }
        else plates.map { CrestSpot(it.center.x, it.center.y - 8 * u, 48 * u) }
        CardStyle.SPLIT -> if (scored) listOf(CrestSpot(w * 0.22f, 51 * u, 50 * u), CrestSpot(w * 0.78f, 51 * u, 50 * u))
        else listOf(CrestSpot(w * 0.27f, h * 0.555f, 64 * u), CrestSpot(w * 0.73f, h * 0.555f, 64 * u))
        else -> if (scored) listOf(CrestSpot(w * 0.16f, 66 * u, 44 * u), CrestSpot(w * 0.84f, 66 * u, 44 * u))
        else listOf(CrestSpot(w * 0.2f, 66 * u, 60 * u), CrestSpot(w * 0.8f, 66 * u, 60 * u))
    }

    companion object {
        /** A game card. */
        fun card(style: CardStyle, w: Float, h: Float, facts: FaceFacts): FaceFrame {
            val u = h / 110f
            return FaceFrame(style, w, h, u, 28 * u, 5 * u, 5 * u, facts.scores != null, facts.event != null, records = true)
        }
    }
}

// ------------------------------------------------------------------ drawing

/** One line of text, cut with … when it is wider than [maxWidth]. */
internal typealias FaceText = (value: String, size: Int, color: Color, maxWidth: Float, strong: Boolean) -> TextLayoutResult

@Composable
internal fun rememberFaceText(): FaceText {
    val measurer = rememberTextMeasurer(cacheSize = 16)
    val base = androidx.compose.material3.LocalTextStyle.current
    return remember(measurer, base) {
        { value, size, color, maxWidth, strong ->
            measurer.measure(
                value,
                base.merge(TextStyle(color = color, fontSize = size.sp,
                    fontFamily = if (strong) com.nuvio.tv.ui.theme.MuiStrongFamily else base.fontFamily,
                    fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal)),
                overflow = TextOverflow.Ellipsis, softWrap = false, maxLines = 1,
                constraints = Constraints(maxWidth = maxWidth.roundToInt().coerceAtLeast(1)),
            )
        }
    }
}

private const val WIDE = 8000f

/** [size] made smaller until [value] fits [room], but not below [least]. */
private fun FaceText.fitted(value: String, size: Int, least: Int, color: Color, room: Float): TextLayoutResult {
    var at = size
    while (at > least && this.invoke(value, at, color, WIDE, true).size.width > room) at--
    return this.invoke(value, at, color, room, true)
}

/** [value] on one line, or on two when it is too long for one. */
private fun FaceText.wrapped(value: String, size: Int, color: Color, room: Float): List<TextLayoutResult> {
    if (this.invoke(value, size, color, WIDE, true).size.width <= room) return listOf(this.invoke(value, size, color, room, true))
    val words = value.split(' ')
    var n = words.size - 1
    while (n > 1 && this.invoke(words.take(n).joinToString(" "), size, color, WIDE, true).size.width > room) n--
    if (n < 1) return listOf(this.invoke(value, size, color, room, true))
    return listOf(this.invoke(words.take(n).joinToString(" "), size, color, room, true), this.invoke(words.drop(n).joinToString(" "), size, color, room, true))
}

private fun DrawScope.at(t: TextLayoutResult, x: Float, y: Float, alpha: Float = 1f) = drawText(t, topLeft = Offset(x, y), alpha = alpha)

/** [lines] under each other around the middle [cy]; [centred] on [x], or starting there. */
private fun DrawScope.lines(lines: List<TextLayoutResult>, x: Float, cy: Float, centred: Boolean, alpha: Float = 1f) {
    var y = cy - lines.sumOf { it.size.height } / 2f
    for (line in lines) {
        at(line, if (centred) x - line.size.width / 2f else x, y, alpha)
        y += line.size.height
    }
}

/** Everything behind the crests. [a] and [b]: the two teams' colours (a league's colour twice for an event). */
internal fun DrawScope.faceBack(f: FaceFrame, a: Color, b: Color, card: Color, facts: FaceFacts) {
    val event = facts.event != null
    val t = tonesOf(a, b)
    if (f.style != CardStyle.SPLIT || event) drawRect(card, size = Size(f.w, f.h))
    when (f.style) {
        CardStyle.SPLIT -> {
            if (event) {
                slant(splitStops(a, b, left = true), 0f, f.w * 0.45f, 0f, f.w * 0.37f, f.h)
                drawLine(GOLD, Offset(f.w * 0.45f, 0f), Offset(f.w * 0.37f, f.h), 2.2.dp.toPx())
            } else matchPalette(CardStyle.SPLIT, a, b).layers.forEach { drawUnmirrored(it) }
        }
        CardStyle.STACKED, CardStyle.TILES -> f.plates.forEachIndexed { i, r ->
            val from = Color(if (event) (if (i == 0) t.a0 else t.a1) else if (i == 0) t.a0 else t.b0)
            val to = Color(if (i == 0 || event) t.a1 else t.b1)
            val brush = if (f.style == CardStyle.STACKED) Brush.horizontalGradient(listOf(from, to), r.left, r.right)
            else Brush.verticalGradient(listOf(from, to), r.top, r.bottom)
            drawRoundRect(brush, r.topLeft, r.size, CornerRadius(9 * f.u), alpha = if (i == facts.paler) PALE else 1f)
        }
        else -> drawRect(
            if (event) Brush.horizontalGradient(0f to Color(t.a0), 0.26f to Color(t.a1), 0.6f to card, startX = 0f, endX = f.w)
            else Brush.horizontalGradient(0f to Color(t.a0), 0.2f to Color(t.a1), 0.46f to card, 0.54f to card, 0.8f to Color(t.b1), 1f to Color(t.b0), startX = 0f, endX = f.w),
            size = Size(f.w, f.h),
        )
    }
}

/** The names with their records, the score, or an event's words. Drawn after the crests. [icon]: the sport's icon, for an event. */
internal fun DrawScope.faceFront(f: FaceFrame, facts: FaceFacts, icon: Painter?, text: FaceText) {
    val event = facts.event
    if (event != null) { eventFront(f, event, icon, text); return }
    val u = f.u
    // Letter sizes follow the box: sizes are given for a full-size card.
    val k = u / density
    fun s(size: Int) = (size * k).roundToInt().coerceAtLeast(8)
    val scores = facts.scores
    fun seen(i: Int) = if (i == facts.paler) PALE else 1f
    fun recordText(i: Int, size: Int, room: Float): TextLayoutResult? =
        if (f.records) facts.names[i].record?.let { text(it, s(size), SOFT, room, false) } else null
    fun underCrests() = f.crests.forEachIndexed { i, spot ->
        recordText(i, 10, f.w * 0.36f)?.let { at(it, spot.x - it.size.width / 2f, f.h - 8 * u - it.size.height / 2f, seen(i)) }
    }
    when (f.style) {
        CardStyle.STACKED -> f.plates.forEachIndexed { i, r ->
            var right = r.right - 5 * u
            if (scores != null) {
                val n = text.fitted(if (i == 0) scores.first else scores.second, s(19), s(12), Color.White, r.width * 0.45f)
                val box = maxOf(n.size.width + 10 * u, 38 * u)
                val tall = 28 * u
                drawRoundRect(BOX, Offset(right - box, r.center.y - tall / 2f), Size(box, tall), CornerRadius(7 * u))
                at(n, right - box / 2f - n.size.width / 2f, r.center.y - n.size.height / 2f, seen(i))
                right -= box + 5 * u
            }
            val from = r.left + 41 * u
            val name = text.fitted(facts.names[i].name, s(14), s(11), Color.White, right - from)
            val record = recordText(i, 10, right - from)
            at(name, from, r.center.y - (if (record == null) 0f else 6 * u) - name.size.height / 2f, seen(i))
            if (record != null) at(record, from, r.center.y + 9 * u - record.size.height / 2f, seen(i))
        }
        CardStyle.TILES -> f.plates.forEachIndexed { i, r ->
            val abbr = facts.names[i].abbr
            if (scores != null) {
                val label = text(abbr, s(13), Color.White, r.width / 2f, true)
                // The record goes under the letters, beside the crest.
                val record = recordText(i, 9, r.width / 2f)
                at(label, r.center.x - 1 * u, r.center.y - (if (record == null) 22 else 28) * u - label.size.height / 2f, seen(i))
                if (record != null) at(record, r.center.x - 1 * u, r.center.y - 15 * u - record.size.height / 2f, seen(i))
                val n = text.fitted(if (i == 0) scores.first else scores.second, s(38), s(14), Color.White, r.width - 8 * u)
                at(n, r.center.x - n.size.width / 2f, r.center.y + 13 * u - n.size.height / 2f, seen(i))
            } else {
                val label = text(abbr, s(12), Color.White, r.width - 8 * u, true)
                val gap = 5 * u
                val record = (r.width - 8 * u - label.size.width - gap).takeIf { it > 0f }?.let { recordText(i, 10, it) }
                val x = r.center.x - (label.size.width + (record?.let { gap + it.size.width } ?: 0f)) / 2f
                at(label, x, r.center.y + 26 * u - label.size.height / 2f)
                if (record != null) at(record, x + label.size.width + gap, r.center.y + 26 * u - record.size.height / 2f)
            }
        }
        CardStyle.SPLIT -> if (scores != null) {
            val room = (f.w - 40 * u) / 2f
            val left = text.fitted(scores.first, s(21), s(11), Color.White, room)
            val right = text.fitted(scores.second, s(21), s(11), Color.White, room)
            val dash = text("-", s(16), FAINT, room, false)
            val gap = 5 * u
            val wide = left.size.width + right.size.width + dash.size.width + 2 * gap + 24 * u
            val tall = maxOf(left.size.height, right.size.height) + 2 * u
            val y = f.h - 6 * u - tall
            val x = (f.w - wide) / 2f
            drawRoundRect(Color(0xE6080E22), Offset(x, y), Size(wide, tall), CornerRadius(10 * u))
            at(left, x + 12 * u, y + (tall - left.size.height) / 2f, seen(0))
            at(dash, x + 12 * u + left.size.width + gap, y + (tall - dash.size.height) / 2f)
            at(right, x + wide - 12 * u - right.size.width, y + (tall - right.size.height) / 2f, seen(1))
            // The records stand on both sides of the score.
            for (i in 0..1) recordText(i, 10, (x - 8 * u).coerceAtLeast(1f))?.let {
                val middle = x / 2f + 2 * u
                at(it, (if (i == 0) middle else f.w - middle) - it.size.width / 2f, y + (tall - it.size.height) / 2f, seen(i))
            }
        } else underCrests()
        else -> {
            val cy = f.crests[0].y
            if (scores == null) {
                val vs = text("vs", s(17), Color(0xFFC6CFDD), f.w, true)
                at(vs, (f.w - vs.size.width) / 2f, cy - vs.size.height / 2f)
            } else {
                val dash = text("-", s(16), FAINT, f.w, false)
                val gap = 4 * u
                // What is left between the two crests, halved.
                val room = (f.crests[1].x - f.crests[0].x - f.crests[0].size - dash.size.width - 4 * gap) / 2f
                val left = text.fitted(scores.first, s(25), s(10), Color.White, room)
                val right = text.fitted(scores.second, s(25), s(10), Color.White, room)
                var x = (f.w - left.size.width - right.size.width - dash.size.width - 2 * gap) / 2f
                at(left, x, cy - left.size.height / 2f, seen(0)); x += left.size.width + gap
                at(dash, x, cy - dash.size.height / 2f); x += dash.size.width + gap
                at(right, x, cy - right.size.height / 2f, seen(1))
            }
            underCrests()
        }
    }
}

private fun DrawScope.eventFront(f: FaceFrame, e: FaceEvent, icon: Painter?, text: FaceText) {
    val u = f.u
    val k = u / density
    fun s(size: Int) = (size * k).roundToInt().coerceAtLeast(8)
    fun mark(cx: Float, cy: Float, size: Float) {
        if (icon != null) translate(cx - size / 2f, cy - size / 2f) { with(icon) { draw(Size(size, size), colorFilter = ColorFilter.tint(Color.White)) } }
    }
    when (f.style) {
        CardStyle.STACKED -> if (e.rows.size >= 2) f.plates.forEachIndexed { i, r ->
            val row = e.rows[i]
            val pos = text(row.pos, s(19), Color.White, 30 * u, true)
            at(pos, r.left + 18 * u - pos.size.width / 2f, r.center.y - pos.size.height / 2f)
            var right = r.right - 5 * u
            row.detail?.takeIf { it.isNotBlank() }?.let {
                val n = text.fitted(it, s(13), s(10), Color.White, r.width * 0.4f)
                val box = maxOf(n.size.width + 10 * u, 34 * u)
                drawRoundRect(BOX, Offset(right - box, r.center.y - 13 * u), Size(box, 26 * u), CornerRadius(7 * u))
                at(n, right - box / 2f - n.size.width / 2f, r.center.y - n.size.height / 2f)
                right -= box + 5 * u
            }
            val name = text.fitted(row.name, s(14), s(11), Color.White, right - r.left - 34 * u)
            at(name, r.left + 34 * u, r.center.y - name.size.height / 2f)
        } else {
            val (one, two) = f.plates
            mark(one.left + 19 * u, one.center.y, 28 * u)
            val from = one.left + 38 * u
            val title = text.fitted(e.title, s(14), s(11), Color.White, one.right - from - 6 * u)
            at(title, from, one.center.y - title.size.height / 2f)
            val under = text(e.detail ?: e.league, s(13), SOFT, two.right - from - 6 * u, false)
            at(under, from, two.center.y - under.size.height / 2f)
        }
        CardStyle.TILES -> {
            val (one, two) = f.plates
            mark(one.center.x, one.center.y - 8 * u, 42 * u)
            val name = text.fitted(e.leagueShort, s(12), s(9), Color.White, one.width - 6 * u)
            at(name, one.center.x - name.size.width / 2f, one.center.y + 23 * u - name.size.height / 2f)
            val room = two.width - 12 * u
            val lead = e.rows.firstOrNull()
            if (lead != null) lines(listOf(
                text.fitted(lead.detail?.takeIf { it.isNotBlank() } ?: e.first, s(32), s(14), Color.White, room),
                text.fitted(lead.name, s(13), s(10), Color.White, room),
            ), two.center.x, two.center.y, centred = true)
            else lines(text.wrapped(e.title, s(14), Color.White, room) + listOfNotNull(e.detail?.let { text(it, s(12), SOFT, room, false) }),
                two.center.x, two.center.y, centred = true)
        }
        else -> {
            val cy = 66 * u
            mark(f.w * 0.2f, cy, 50 * u)
            val from = f.w * 0.47f
            val right = f.w - 10 * u
            if (e.rows.isNotEmpty()) {
                val rows = e.rows.mapIndexed { i, r ->
                    val color = if (i == 0) Color.White else SOFT
                    val detail = r.detail?.takeIf { it.isNotBlank() }?.let { text(it, s(12), color, (right - from) * 0.5f, i == 0) }
                    Triple(text(r.pos, s(12), FAINT, 20 * u, false),
                        text(r.name, s(12), color, right - from - 15 * u - (detail?.let { it.size.width + 4 * u } ?: 0f), i == 0), detail)
                }
                val gap = 2 * u
                var y = cy - (rows.sumOf { it.second.size.height } + gap * (rows.size - 1)) / 2f
                for ((pos, name, detail) in rows) {
                    at(pos, from, y)
                    at(name, from + 15 * u, y)
                    if (detail != null) at(detail, right - detail.size.width, y)
                    y += name.size.height + gap
                }
            } else lines(text.wrapped(e.title, s(14), Color.White, right - from) + listOfNotNull(e.detail?.let { text(it, s(12), SOFT, right - from, false) }),
                from, cy, centred = false)
        }
    }
}

/** A tennis player: the initials on a light disc, where a team has its crest. */
internal fun DrawScope.initialsDisc(name: String, cx: Float, cy: Float, size: Float, text: FaceText, alpha: Float = 1f) {
    drawCircle(Color(0xFFF5F7FA), size / 2f, Offset(cx, cy), alpha)
    val label = text(initialsOf(name), (size / density * 0.36f).roundToInt().coerceAtLeast(8), Color(0xFF1B2230), size, true)
    at(label, cx - label.size.width / 2f, cy - label.size.height / 2f, alpha)
}

/** "J. Sinner" -> "JS". */
internal fun initialsOf(name: String): String {
    val words = name.split(' ', '-').filter { w -> w.firstOrNull()?.isLetter() == true }
    return (words.firstOrNull()?.take(1).orEmpty() + (if (words.size > 1) words.last().take(1) else "")).uppercase()
}

// ------------------------------------------------------------------ wide pieces: coloured ends

private fun splitStops(a: Color, b: Color, left: Boolean): List<Color> =
    (matchPalette(CardStyle.SPLIT, a, b).layers[if (left) 0 else 1] as Layer.Linear).stops.map { Color(it.argb) }

/** A slanted slab from [x0] to [topX] at the top and [bottomX] at the bottom, lighter at the top. */
private fun DrawScope.slant(colors: List<Color>, x0: Float, topX: Float, y: Float, bottomX: Float, h: Float) {
    val p = Path().apply { moveTo(x0, y); lineTo(topX, y); lineTo(bottomX, y + h); lineTo(x0, y + h); close() }
    drawPath(p, Brush.linearGradient(colors, Offset(topX, y), Offset(x0, y + h)))
}

/**
 * The background of a wide piece (the banner, the side panel, the game page's header): both teams' colours at the ends,
 * [end] wide, and the theme's card colour between them, where the words go.
 */
internal fun Modifier.matchEnds(style: CardStyle, first: Color, second: Color, card: Color, end: Dp): Modifier = drawBehind {
    val turned = layoutDirection == LayoutDirection.Rtl
    val a = if (turned) second else first
    val b = if (turned) first else second
    val e = end.toPx().coerceAtMost(size.width / 2f)
    val t = tonesOf(a, b)
    drawRect(card)
    when (style) {
        CardStyle.SPLIT -> {
            val low = e - size.height * 0.14f
            slant(splitStops(a, b, true), 0f, e, 0f, low, size.height)
            slant(splitStops(a, b, false), size.width, size.width - low, 0f, size.width - e, size.height)
            val line = Stroke(2.2.dp.toPx())
            drawPath(Path().apply { moveTo(e, 0f); lineTo(low, size.height); moveTo(size.width - low, 0f); lineTo(size.width - e, size.height) }, GOLD, style = line)
        }
        CardStyle.STACKED, CardStyle.TILES -> {
            val m = 7.dp.toPx()
            val slab = Size(e - m, size.height - 2 * m)
            fun plate(x: Float, c0: Int, c1: Int, flip: Boolean) {
                val colors = if (flip) listOf(Color(c1), Color(c0)) else listOf(Color(c0), Color(c1))
                val brush = if (style == CardStyle.STACKED) Brush.horizontalGradient(colors, x, x + slab.width)
                else Brush.verticalGradient(listOf(Color(c0), Color(c1)), m, m + slab.height)
                drawRoundRect(brush, Offset(x, m), slab, CornerRadius(12.dp.toPx()))
            }
            plate(m, t.a0, t.a1, false)
            plate(size.width - m - slab.width, t.b0, t.b1, true)
        }
        else -> {
            val fade = (e * 1.7f / size.width).coerceAtMost(0.46f)
            drawRect(Brush.horizontalGradient(0f to Color(t.a0), fade * 0.4f to Color(t.a1), fade to card, 1f - fade to card, 1f - fade * 0.4f to Color(t.b1), 1f to Color(t.b0)))
        }
    }
}

/** The colours at the two ends: the teams', or the league's own. */
@Composable
internal fun rememberEndColors(sides: List<Side>, league: League?, sport: Sport): Pair<Color, Color> {
    val official = officialLeagueColor(league)
    return when {
        sides.size != 2 -> official to official
        sport == Sport.TENNIS -> official to companion(official)
        else -> rememberTeamPaint(sides[0].team) to rememberTeamPaint(sides[1].team)
    }
}

/** A team's crest, or a tennis player's initials. */
@Composable
internal fun FaceCrest(side: Side, sport: Sport, size: Dp) {
    if (sport != Sport.TENNIS) { MuiTeamLogo(side.team, size); return }
    Box(Modifier.size(size).clip(CircleShape).background(Color(0xFFF5F7FA)), contentAlignment = Alignment.Center) {
        MuiText(initialsOf(side.team.name), size = (size.value * 0.36f).roundToInt(), strong = true, color = Color(0xFF1B2230))
    }
}

/** What stands at an end of a wide piece: the crests, or for an event the sport's icon and the league. */
@Composable
internal fun EndMark(index: Int, sides: List<Side>, league: League?, sport: Sport, size: Dp) {
    if (sides.size == 2) FaceCrest(sides[index], sport, size)
    else if (index == 0) Image(rememberVectorPainter(sportVector(sport)), null, Modifier.size(size), colorFilter = ColorFilter.tint(Color.White))
    else MuiText(league?.short.orEmpty(), size = if (size > 60.dp) 20 else 15, strong = true)
}

/** Only the bands or tiles of Stacked and Tiles, as the banner and the side panel have them. [scale]: 1 = as on a card. */
@Composable
internal fun FacePlates(
    style: CardStyle, facts: FaceFacts, a: Color, b: Color, scale: Float, icon: Painter?, modifier: Modifier = Modifier,
    records: Boolean = false,
    crest: @Composable (index: Int, size: Dp) -> Unit,
) {
    val text = rememberFaceText()
    FaceBox(facts, a, b, modifier, { w, h, u, it -> FaceFrame(style, w, h, u * scale, 0f, 0f, 0f, it.scores != null, it.event != null, records) }, text, Color.Transparent, icon, crest)
}

/** The whole face of a card: background, crests, names and score. */
@Composable
internal fun MuiCardFace(
    style: CardStyle, facts: FaceFacts, a: Color, b: Color, icon: Painter?, modifier: Modifier = Modifier,
    crest: (@Composable (index: Int, size: Dp) -> Unit)?,
) = FaceBox(facts, a, b, modifier, { w, h, _, it -> FaceFrame.card(style, w, h, it) }, rememberFaceText(), Mui.Card, icon, crest)

/** A card too small for words (the Calendar's month chips): the design's colours and the two crests. */
@Composable
internal fun MuiTinyFace(style: CardStyle, first: Color, second: Color, modifier: Modifier = Modifier, crest: @Composable (index: Int, size: Dp) -> Unit) {
    val turned = LocalLayoutDirection.current == LayoutDirection.Rtl
    val a = if (turned) second else first
    val b = if (turned) first else second
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val u = h / 40f
        val f = FaceFrame(style, w, h, u / 2f, u, u, u, scored = false, event = false)
        Canvas(Modifier.fillMaxSize()) { faceBack(f, a, b, Mui.Card, FaceFacts()) }
        val size = if (style == CardStyle.STACKED) h * 0.4f else h * 0.62f
        val spots = f.plates.map { it.center }.ifEmpty { listOf(Offset(w * 0.25f, h / 2f), Offset(w * 0.75f, h / 2f)) }
        spots.forEachIndexed { i, at ->
            with(density) {
                Box(Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset((at.x - size / 2f).toDp(), (at.y - size / 2f).toDp())) {
                    crest(if (turned) 1 - i else i, size.toDp())
                }
            }
        }
    }
}

@Composable
private fun FaceBox(
    given: FaceFacts, first: Color, second: Color, modifier: Modifier, frame: (Float, Float, Float, FaceFacts) -> FaceFrame,
    text: FaceText, card: Color, icon: Painter?, crest: (@Composable (index: Int, size: Dp) -> Unit)?,
) {
    // Crests swap sides in Arabic and Hebrew, and everything that belongs to them with them.
    val turned = LocalLayoutDirection.current == LayoutDirection.Rtl && given.event == null
    val facts = if (turned) given.turned() else given
    val a = if (turned) second else first
    val b = if (turned) first else second
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val f = frame(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), density.density, facts)
        Canvas(Modifier.fillMaxSize()) { faceBack(f, a, b, card, facts) }
        if (facts.event == null && crest != null) f.crests.forEachIndexed { i, spot ->
            with(density) {
                Box(Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset((spot.x - spot.size / 2f).toDp(), (spot.y - spot.size / 2f).toDp())
                    .alpha(if (i == facts.paler) PALE else 1f)) { crest(if (turned) 1 - i else i, spot.size.toDp()) }
            }
        }
        Canvas(Modifier.fillMaxSize()) { faceFront(f, facts, icon, text) }
    }
}

/**
 * The My Sports banner in the chosen design: the teams at the ends with the score beside the words (Split, Gradient),
 * or their bands or tiles at the start (Stacked, Tiles).
 */
@Composable
internal fun MatchBanner(
    style: CardStyle, facts: FaceFacts, a: Color, b: Color, icon: Painter?, modifier: Modifier = Modifier,
    mark: @Composable (index: Int, size: Dp) -> Unit, details: @Composable (Modifier) -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    if (style == CardStyle.STACKED || style == CardStyle.TILES) {
        Row(modifier.clip(shape).background(Mui.Card).padding(7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            FacePlates(style, facts, a, b, 1.5f, icon, Modifier.width(330.dp).fillMaxHeight(), records = true, crest = mark)
            details(Modifier.weight(1f).padding(end = 14.dp))
        }
        return
    }
    Box(modifier.clip(shape).matchEnds(style, a, b, Mui.Card, BANNER_END)) {
        for (i in 0..1) Box(Modifier.align(if (i == 0) Alignment.CenterStart else Alignment.CenterEnd).width(BANNER_END - 10.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            mark(i, 80.dp)
            BannerRecord(facts, i)
        }
        Row(Modifier.fillMaxSize().padding(horizontal = BANNER_END + 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            facts.scores?.let { (left, right) -> MuiText("$left – $right", size = if (left.length + right.length > 7) 26 else 38, weight = FontWeight.Black) }
            details(Modifier.weight(1f))
        }
    }
}

private val BANNER_END = 134.dp

/** A team's record under its crest, at an end of a wide piece. */
@Composable
internal fun BoxScope.BannerRecord(facts: FaceFacts, index: Int) {
    facts.names.getOrNull(index)?.record?.let { MuiText(it, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), size = 13, color = SOFT) }
}
