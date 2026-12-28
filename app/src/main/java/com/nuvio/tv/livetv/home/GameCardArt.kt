package com.nuvio.tv.livetv.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import com.nuvio.tv.livetv.mui.CardStyle
import com.nuvio.tv.livetv.mui.Layer
import com.nuvio.tv.livetv.mui.faceTones
import com.nuvio.tv.livetv.mui.matchPalette
import com.nuvio.tv.livetv.mui.sportVector
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.Standing

/** The design picked in Sports settings, for a card kept as a picture. */
internal data class GameLook(
    val style: CardStyle,
    /** The theme's card colour. */
    val card: Int,
    /** The part of the card kept free at each edge: launchers crop and round their cards, Home doesn't. */
    val margin: Float,
)

/**
 * Sports cards for Home and the launcher in the four designs, wide, square and tall: the same colours and the same places
 * as on the Sports page (mui/MuiCardFace.kt), with the channel on top and the league in a pill at the foot.
 */
internal object GameCardArt {
    private val STRONG: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    private val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private const val SOFT = 0xFFDBE2EE.toInt()
    private const val FAINT = 0xFFAAB4C5.toInt()
    private const val BOX = 0x80000000.toInt()
    private const val GOLD = 0xFFF2B705.toInt()
    private const val PALE = 153

    /** The room between the channel's name and the pill, and the card around it. [u]: a design unit in pixels. */
    private class Room(val shape: CardShape, val look: GameLook, val top: Float, val bottom: Float) {
        val w = shape.w.toFloat()
        val h = shape.h.toFloat()
        val tall = shape == CardShape.TALL
        val u = when (shape) { CardShape.WIDE -> w / 232f; CardShape.SQUARE -> w / 200f; CardShape.TALL -> w / 170f }
        val left = w * look.margin
        val right = w - left
        val cy get() = (top + bottom) / 2f
    }

    // ------------------------------------------------------------------ games

    fun game(c: Canvas, shape: CardShape, s: CardSpec.Game, a: Int, b: Int, first: Bitmap?, second: Bitmap?) {
        val look = s.look
        val t = tones(a, b)
        val w = shape.w.toFloat()
        val h = shape.h.toFloat()
        val tall = shape == CardShape.TALL
        c.drawColor(look.card)
        when (look.style) {
            CardStyle.SPLIT -> {
                val (one, two) = splitStops(a, b)
                if (tall) {
                    slab(c, one, 0f, 0f, w, h * 0.53f, floatArrayOf(0f, 0f, w, 0f, w, h * 0.47f, 0f, h * 0.53f))
                    slab(c, two, 0f, h * 0.47f, w, h, floatArrayOf(0f, h * 0.53f, w, h * 0.47f, w, h, 0f, h))
                    c.drawLine(0f, h * 0.53f, w, h * 0.47f, stroke(GOLD, w * 0.012f))
                } else {
                    slab(c, one, w * 0.54f, 0f, 0f, h, floatArrayOf(0f, 0f, w * 0.54f, 0f, w * 0.46f, h, 0f, h))
                    slab(c, two, w * 0.54f, 0f, w, h, floatArrayOf(w * 0.54f, 0f, w, 0f, w, h, w * 0.46f, h))
                    c.drawLine(w * 0.54f, 0f, w * 0.46f, h, stroke(GOLD, w * 0.009f))
                }
            }
            CardStyle.STACKED, CardStyle.TILES -> Unit
            else -> {
                val colors = intArrayOf(t.a0, t.a1, look.card, look.card, t.b1, t.b0)
                val at = floatArrayOf(0f, 0.2f, 0.46f, 0.54f, 0.8f, 1f)
                c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, if (tall) 0f else w, if (tall) h else 0f, colors, at, Shader.TileMode.CLAMP) })
            }
        }
        val room = frame(c, shape, look, s.channelName, s.status, s.tags)
        val u = room.u
        val scores = s.scores
        fun seen(i: Int) = if (i == s.paler) PALE else 255
        val sides = listOf(Side(s.away, first, a), Side(s.home, second, b))
        when (look.style) {
            CardStyle.STACKED -> plates(room).forEachIndexed { i, r ->
                plate(c, r, if (i == 0) t.a0 else t.b0, if (i == 0) t.a1 else t.b1, true, corner(room), seen(i))
                val side = sides[i]
                val score = scores?.let { if (i == 0) it.first else it.second }
                if (tall) {
                    val size = 48 * u
                    val x = maxOf(r.left + 9 * u, room.left)
                    crest(c, side, x + size / 2f, r.centerY(), size, seen(i))
                    val from = x + size + 9 * u
                    val end = minOf(r.right - 5 * u, room.right)
                    val name = fit(side.team.name, 15 * u, 10 * u, end - from, BOLD, Color.WHITE)
                    if (score == null) text(c, name, from, r.centerY(), seen(i))
                    else {
                        val n = fit(score, 22 * u, 12 * u, end - from - 16 * u, STRONG, Color.WHITE)
                        val boxH = 32 * u
                        text(c, name, from, r.centerY() - boxH / 2f - 2 * u, seen(i))
                        val box = RectF(from, r.centerY() + 3 * u, from + n.width + 22 * u, r.centerY() + 3 * u + boxH)
                        c.drawRoundRect(box, 8 * u, 8 * u, fill(BOX))
                        text(c, n, box.centerX(), box.centerY(), seen(i), true)
                    }
                } else {
                    val size = minOf(r.height() * 0.84f, 50 * u)
                    val x = maxOf(r.left + 20 * u, room.left)
                    crest(c, side, x + size / 2f, r.centerY(), size, seen(i))
                    var end = room.right - 4 * u
                    if (score != null) {
                        val n = fit(score, 18 * u, 10 * u, r.width() * 0.4f, STRONG, Color.WHITE)
                        val box = RectF(end - maxOf(34 * u, n.width + 12 * u), r.centerY() - 13.5f * u, end, r.centerY() + 13.5f * u)
                        c.drawRoundRect(box, 7 * u, 7 * u, fill(BOX))
                        text(c, n, box.centerX(), box.centerY(), seen(i), true)
                        end = box.left - 6 * u
                    }
                    val from = x + size + 9 * u
                    text(c, fit(side.team.name, 15 * u, 10 * u, end - from, BOLD, Color.WHITE), from, r.centerY(), seen(i))
                }
            }
            CardStyle.TILES -> plates(room).forEachIndexed { i, r ->
                plate(c, r, if (i == 0) t.a0 else t.b0, if (i == 0) t.a1 else t.b1, false, corner(room), seen(i))
                val side = sides[i]
                val abbr = side.team.abbr.ifBlank { LauncherCards.initials(side.team.name) }
                val score = scores?.let { if (i == 0) it.first else it.second }
                // The middle of the part of the tile that no launcher cuts off.
                val cx = (maxOf(r.left, room.left) + minOf(r.right, room.right)) / 2f
                val cy = r.centerY()
                val wide = minOf(r.right, room.right) - maxOf(r.left, room.left) - 4 * u
                if (tall) {
                    val size = minOf((if (score != null) 46 else 62) * u, wide)
                    val label = fit(abbr, 16 * u, 10 * u, wide, STRONG, Color.WHITE)
                    if (score == null) {
                        crest(c, side, cx, cy - 13 * u, size, 255)
                        text(c, label, cx, cy + 32 * u, 255, true)
                    } else {
                        crest(c, side, cx, cy - 40 * u, size, seen(i))
                        text(c, label, cx, cy - 4 * u, seen(i), true)
                        text(c, fit(score, 48 * u, 14 * u, wide, STRONG, Color.WHITE), cx, cy + 34 * u, seen(i), true)
                    }
                } else if (score == null) {
                    val name = fit(side.team.name, 12.5f * u, 9 * u, wide, BOLD, Color.WHITE)
                    val size = minOf(46 * u, r.height() - name.height - 6 * u)
                    val from = cy - (size + 3 * u + name.height) / 2f
                    crest(c, side, cx, from + size / 2f, size, 255)
                    text(c, name, cx, from + size + 3 * u + name.height / 2f, 255, true)
                } else {
                    val label = fit(abbr, 13 * u, 9 * u, wide - 28 * u, BOLD, Color.WHITE)
                    val n = fit(score, minOf(38 * u, r.height() * 0.6f), 12 * u, wide, STRONG, Color.WHITE)
                    val size = minOf(24 * u, r.height() * 0.36f)
                    val from = cy - (size + n.size * 0.95f) / 2f
                    val row = size + 5 * u + label.width
                    crest(c, side, cx - row / 2f + size / 2f, from + size / 2f, size, seen(i))
                    text(c, label, cx - row / 2f + size + 5 * u, from + size / 2f, seen(i))
                    text(c, n, cx, from + size + n.size * 0.5f, seen(i), true)
                }
            }
            else -> {
                val split = look.style == CardStyle.SPLIT
                val mid = if (tall) h / 2f else 0f
                // "vs" only where nothing else parts the two teams.
                val capsuleH = if (scores == null) (if (split) 6 * u else 22 * u) else 30 * u
                if (tall) {
                    val halfH = minOf(mid - capsuleH / 2f - room.top, room.bottom - mid - capsuleH / 2f)
                    val size = minOf(48 * u, halfH - 24 * u)
                    for (i in 0..1) {
                        val center = if (i == 0) (room.top + mid - capsuleH / 2f) / 2f else (mid + capsuleH / 2f + room.bottom) / 2f
                        val name = fit(sides[i].team.name, 15 * u, 10 * u, room.right - room.left, BOLD, Color.WHITE)
                        val from = center - (size + 4 * u + name.height) / 2f
                        crest(c, sides[i], w / 2f, from + size / 2f, size, seen(i))
                        text(c, name, w / 2f, from + size + 4 * u + name.height / 2f, seen(i), true)
                    }
                    middle(c, room, scores, s.paler, w / 2f, mid, room.right - room.left, split)
                } else {
                    val name = fit("Ag", 12.5f * u, 9 * u, w, BOLD, Color.WHITE)
                    val size = minOf((if (shape == CardShape.SQUARE) 60 else 44) * u, room.bottom - room.top - name.height - 3 * u)
                    val off = if (scores == null) 0.25f else 0.21f
                    val from = room.cy - (size + 3 * u + name.height) / 2f
                    val nameW = 2 * minOf(w * off - room.left * 0.6f, w * 0.2f)
                    for (i in 0..1) {
                        val cx = if (i == 0) w * off else w * (1f - off)
                        crest(c, sides[i], cx, from + size / 2f, size, seen(i))
                        text(c, fit(sides[i].team.name, 12.5f * u, 8.5f * u, nameW, BOLD, Color.WHITE), cx, from + size + 3 * u + name.height / 2f, seen(i), true)
                    }
                    middle(c, room, scores, s.paler, w / 2f, from + size / 2f, w * (1f - 2 * off) - size - 4 * u, split)
                }
            }
        }
    }

    /** The score between the two teams, or "vs" (Gradient). */
    private fun middle(c: Canvas, r: Room, scores: Pair<String, String>?, paler: Int, cx: Float, cy: Float, maxW: Float, split: Boolean) {
        val u = r.u
        if (scores == null) {
            if (!split) text(c, fit("vs", 14 * u, 10 * u, maxW, BOLD, 0xFFC6CFDD.toInt()), cx, cy, 255, true)
            return
        }
        val pad = if (split) 8 * u else 0f
        val gap = 4 * u
        var size = (if (split) 20 else 24) * u
        lateinit var left: Line
        lateinit var right: Line
        lateinit var dash: Line
        while (true) {
            left = line(scores.first, size, STRONG, Color.WHITE)
            right = line(scores.second, size, STRONG, Color.WHITE)
            dash = line("-", size * 0.75f, MEDIUM, FAINT)
            if (left.width + right.width + dash.width + 2 * gap + 2 * pad <= maxW || size <= 8 * u) break
            size *= 0.94f
        }
        val wide = left.width + right.width + dash.width + 2 * gap
        if (split) c.drawRoundRect(RectF(cx - wide / 2f - pad, cy - size * 0.72f, cx + wide / 2f + pad, cy + size * 0.72f), 9 * u, 9 * u, fill(0xE6080E22.toInt()))
        text(c, left, cx - wide / 2f, cy, if (paler == 0) PALE else 255)
        text(c, dash, cx - wide / 2f + left.width + gap, cy, 255)
        text(c, right, cx + wide / 2f - right.width, cy, if (paler == 1) PALE else 255)
    }

    // ------------------------------------------------------------------ races, golf, fights

    fun event(c: Canvas, shape: CardShape, s: CardSpec.Event) {
        val look = s.look
        val t = tones(s.color, s.color)
        val w = shape.w.toFloat()
        val h = shape.h.toFloat()
        val tall = shape == CardShape.TALL
        c.drawColor(look.card)
        when (look.style) {
            CardStyle.SPLIT -> {
                val stops = splitStops(s.color, s.color).first
                if (tall) {
                    slab(c, stops, 0f, 0f, w, h * 0.53f, floatArrayOf(0f, 0f, w, 0f, w, h * 0.47f, 0f, h * 0.53f))
                    c.drawLine(0f, h * 0.53f, w, h * 0.47f, stroke(GOLD, w * 0.012f))
                } else {
                    slab(c, stops, w * 0.45f, 0f, 0f, h, floatArrayOf(0f, 0f, w * 0.45f, 0f, w * 0.37f, h, 0f, h))
                    c.drawLine(w * 0.45f, 0f, w * 0.37f, h, stroke(GOLD, w * 0.009f))
                }
            }
            CardStyle.STACKED, CardStyle.TILES -> Unit
            else -> c.drawRect(0f, 0f, w, h, Paint().apply {
                shader = LinearGradient(0f, 0f, if (tall) 0f else w, if (tall) h else 0f,
                    intArrayOf(t.a0, t.a1, look.card, look.card), floatArrayOf(0f, 0.26f, 0.6f, 1f), Shader.TileMode.CLAMP)
            })
        }
        val room = frame(c, shape, look, s.channelName, s.status, s.tags)
        val u = room.u
        val mark = sportVector(s.sport)
        when (look.style) {
            CardStyle.STACKED -> {
                val both = plates(room)
                both.forEachIndexed { i, r -> plate(c, r, if (i == 0) t.a0 else t.a1, t.a1, true, corner(room), 255) }
                val start = maxOf(both[0].left + (if (tall) 9 else 20) * u, room.left)
                val end = minOf(both[0].right - 6 * u, room.right)
                if (s.rows.size >= 2) both.forEachIndexed { i, r ->
                    val row = s.rows[i]
                    text(c, fit(row.pos, (if (tall) 30 else 19) * u, 10 * u, 30 * u, STRONG, Color.WHITE), start + 12 * u, r.centerY(), 255, true)
                    val from = start + 32 * u
                    val detail = row.detail?.takeIf { it.isNotBlank() }?.let { fit(it, 14 * u, 9 * u, (end - from) * 0.55f, BOLD, Color.WHITE) }
                    if (tall) {
                        val name = fit(row.name, 16 * u, 10 * u, end - from, BOLD, Color.WHITE)
                        text(c, name, from, r.centerY() - if (detail != null) 16 * u else 0f, 255)
                        if (detail != null) {
                            val box = RectF(from, r.centerY() + 1 * u, from + detail.width + 20 * u, r.centerY() + 29 * u)
                            c.drawRoundRect(box, 8 * u, 8 * u, fill(BOX))
                            text(c, detail, box.centerX(), box.centerY(), 255, true)
                        }
                    } else {
                        var limit = end
                        if (detail != null) {
                            val box = RectF(end - maxOf(34 * u, detail.width + 12 * u), r.centerY() - 13 * u, end, r.centerY() + 13 * u)
                            c.drawRoundRect(box, 7 * u, 7 * u, fill(BOX))
                            text(c, detail, box.centerX(), box.centerY(), 255, true)
                            limit = box.left - 6 * u
                        }
                        text(c, fit(row.name, 15 * u, 10 * u, limit - from, BOLD, Color.WHITE), from, r.centerY(), 255)
                    }
                } else {
                    val size = if (tall) 48 * u else minOf(34 * u, both[0].height() * 0.85f)
                    icon(c, mark, start + size / 2f, both[0].centerY(), size)
                    val from = start + size + 9 * u
                    if (tall) {
                        text(c, fit(s.leagueShort, 17 * u, 10 * u, end - from, STRONG, Color.WHITE), from, both[0].centerY(), 255)
                        words(c, s, room, start, both[1].centerY(), end - start, 17 * u, centred = false)
                    } else {
                        text(c, fit(s.title, 15 * u, 10 * u, end - from, BOLD, Color.WHITE), from, both[0].centerY(), 255)
                        text(c, fit(s.detail ?: s.league, 13 * u, 9 * u, end - from, MEDIUM, SOFT), from, both[1].centerY(), 255)
                    }
                }
            }
            CardStyle.TILES -> {
                val both = plates(room, event = true)
                both.forEachIndexed { i, r -> plate(c, r, if (i == 0) t.a0 else t.a1, t.a1, false, corner(room), 255) }
                fun middleOf(r: RectF) = (maxOf(r.left, room.left) + minOf(r.right, room.right)) / 2f
                fun widthOf(r: RectF) = minOf(r.right, room.right) - maxOf(r.left, room.left) - 5 * u
                val (one, two) = both
                val size = minOf(52 * u, widthOf(one), one.height() * 0.6f)
                icon(c, mark, middleOf(one), one.centerY() - 9 * u, size)
                text(c, fit(s.leagueShort, 13 * u, 8 * u, widthOf(one), STRONG, Color.WHITE), middleOf(one), one.centerY() - 9 * u + size / 2f + 10 * u, 255, true)
                val lead = s.rows.firstOrNull()
                if (lead != null) {
                    val n = fit(lead.detail?.takeIf { it.isNotBlank() } ?: s.first, 34 * u, 12 * u, widthOf(two), STRONG, Color.WHITE)
                    text(c, n, middleOf(two), two.centerY() - 10 * u, 255, true)
                    text(c, fit(lead.name, 14 * u, 9 * u, widthOf(two), BOLD, Color.WHITE), middleOf(two), two.centerY() + 18 * u, 255, true)
                } else words(c, s, room, middleOf(two), two.centerY(), widthOf(two), 15 * u, centred = true)
            }
            else -> if (tall) {
                val mid = h / 2f
                icon(c, mark, w / 2f, (room.top + mid - 6 * u) / 2f, 74 * u)
                val cy = (mid + 8 * u + room.bottom) / 2f
                if (s.rows.isNotEmpty()) order(c, s.rows, room, maxOf(room.left, 16 * u), minOf(room.right, w - 16 * u), cy)
                else words(c, s, room, w / 2f, cy, room.right - room.left, 18 * u, centred = true)
            } else {
                icon(c, mark, w * 0.215f, room.cy, minOf(54 * u, room.bottom - room.top))
                if (s.rows.isNotEmpty()) order(c, s.rows, room, w * 0.47f, room.right, room.cy)
                else words(c, s, room, w * 0.47f, room.cy, room.right - w * 0.47f, 16 * u, centred = false)
            }
        }
    }

    /** The first three of a race or a tournament. */
    private fun order(c: Canvas, rows: List<Standing>, r: Room, from: Float, end: Float, cy: Float) {
        val u = r.u
        val size = minOf(14.5f * u, (r.bottom - r.top) / 3.6f)
        val step = size * 1.42f
        rows.forEachIndexed { i, row ->
            val y = cy + (i - (rows.size - 1) / 2f) * step
            val color = if (i == 0) Color.WHITE else SOFT
            val face = if (i == 0) BOLD else MEDIUM
            text(c, line(row.pos, size, MEDIUM, FAINT), from, y, 255)
            val detail = row.detail?.takeIf { it.isNotBlank() }?.let { fit(it, size, size * 0.7f, (end - from) * 0.4f, face, color) }
            if (detail != null) text(c, detail, end - detail.width, y, 255)
            text(c, fit(row.name, size, size * 0.75f, end - from - 1.3f * size - (detail?.let { it.width + 5 * u } ?: 0f), face, color), from + 1.3f * size, y, 255)
        }
    }

    /** An event's title on one or two lines and what goes under it. */
    private fun words(c: Canvas, s: CardSpec.Event, r: Room, x: Float, cy: Float, maxW: Float, size: Float, centred: Boolean) {
        val whole = fit(s.title, size, size * 0.8f, 1e6f, BOLD, Color.WHITE)
        val parts = s.title.split(' ')
        val title = if (whole.width <= maxW || parts.size < 2) listOf(fit(s.title, size, size * 0.6f, maxW, BOLD, Color.WHITE)) else {
            var n = parts.size - 1
            while (n > 1 && line(parts.take(n).joinToString(" "), size, BOLD, Color.WHITE).width > maxW) n--
            listOf(parts.take(n), parts.drop(n)).map { fit(it.joinToString(" "), size, size * 0.65f, maxW, BOLD, Color.WHITE) }
        }
        val all = title + listOfNotNull(s.detail?.let { fit(it, size * 0.8f, size * 0.6f, maxW, MEDIUM, SOFT) })
        var y = cy - all.sumOf { it.height.toDouble() }.toFloat() / 2f
        for (l in all) { text(c, l, x, y + l.height / 2f, 255, centred); y += l.height }
    }

    // ------------------------------------------------------------------ pieces

    private class Side(val team: CardSpec.Team, val logo: Bitmap?, val color: Int)

    /** The channel's name on top and the pill at the foot; what is left between them is the card's own. */
    private fun frame(c: Canvas, shape: CardShape, look: GameLook, channel: String?, status: String?, tags: List<CardTag>): Room {
        val w = shape.w.toFloat()
        val h = shape.h.toFloat()
        val q = w / 100f
        val top = h * (if (look.margin > 0.1f) look.margin else if (shape == CardShape.TALL) 0.025f else 0.045f)
        val bottom = h - top
        val inside = w * (1f - 2 * look.margin)
        var from = top
        channel?.takeIf { it.isNotBlank() }?.let {
            val name = fit(it, 4.6f * q, 3.4f * q, inside * 0.9f, MEDIUM, 0xFFE8EDF5.toInt())
            // Split's colours run right to the top: the name needs something dark behind it.
            if (look.style == CardStyle.SPLIT) c.drawRoundRect(RectF(w / 2f - name.width / 2f - 3 * q, top, w / 2f + name.width / 2f + 3 * q, top + name.height * 1.1f), name.height, name.height, fill(0xCC0B0D11.toInt()))
            text(c, name, w / 2f, top + name.height * 0.55f, 255, true)
            from = top + name.height * 1.1f
        }
        val to = LauncherCards.foot(c, status, tags, w / 2f, bottom, inside, q)
        return Room(shape, look, from + 1.4f * q, to - 1.4f * q)
    }

    private fun corner(r: Room) = if (r.tall) 10 * r.u else 0f

    /** The two bands (Stacked) or tiles (Tiles). Wide cards have them from edge to edge. */
    private fun plates(r: Room, event: Boolean = false): List<RectF> {
        val side = if (r.tall) 5 * r.u else 0f
        val gap = (if (r.tall) 5 else 3) * r.u
        return if (r.look.style == CardStyle.STACKED) {
            val tall = (r.bottom - r.top - gap) / 2f
            listOf(RectF(side, r.top, r.w - side, r.top + tall), RectF(side, r.top + tall + gap, r.w - side, r.bottom))
        } else {
            val room = r.w - 2 * side - gap
            val one = if (event && !r.tall) room * 0.4f else room / 2f
            listOf(RectF(side, r.top, side + one, r.bottom), RectF(side + one + gap, r.top, r.w - side, r.bottom))
        }
    }

    private fun plate(c: Canvas, r: RectF, from: Int, to: Int, across: Boolean, corner: Float, alpha: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = if (across) LinearGradient(r.left, 0f, r.right, 0f, from, to, Shader.TileMode.CLAMP) else LinearGradient(0f, r.top, 0f, r.bottom, from, to, Shader.TileMode.CLAMP)
            this.alpha = alpha
        }
        c.drawRoundRect(r, corner, corner, p)
    }

    private fun slab(c: Canvas, colors: IntArray, x0: Float, y0: Float, x1: Float, y1: Float, points: FloatArray) {
        val path = Path().apply {
            moveTo(points[0], points[1])
            for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
            close()
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(x0, y0, x1, y1, colors, null, Shader.TileMode.CLAMP) })
    }

    /** A team's crest as it is, with a soft shadow; its letters on its colour when there is no crest. */
    private fun crest(c: Canvas, side: Side, cx: Float, cy: Float, size: Float, alpha: Int) {
        val art = side.logo?.let { LauncherCards.trim(it) }?.takeIf { it.width > 1 && it.height > 1 }
        if (art == null) {
            val r = size / 2f
            c.drawCircle(cx, cy, r, fill(0xFFF5F7FA.toInt()).apply { this.alpha = alpha })
            val abbr = side.team.abbr.ifBlank { LauncherCards.initials(side.team.name) }.take(3).uppercase()
            text(c, fit(abbr, r * 0.72f, r * 0.4f, r * 1.6f, STRONG, 0xFF1B2230.toInt()), cx, cy, alpha, true)
            return
        }
        val k = minOf(size / art.width, size / art.height)
        val bw = art.width * k
        val bh = art.height * k
        val at = RectF(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        runCatching {
            val shadow = art.extractAlpha()
            val drop = size * 0.03f
            c.drawBitmap(shadow, null, RectF(at.left, at.top + drop, at.right, at.bottom + drop), Paint(paint).apply { color = Color.BLACK; this.alpha = 72 * alpha / 255 })
            shadow.recycle()
        }
        c.drawBitmap(art, null, at, paint.apply { this.alpha = alpha })
    }

    private fun icon(c: Canvas, icon: ImageVector, cx: Float, cy: Float, size: Float) {
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        c.scale(size / icon.viewportWidth, size / icon.viewportHeight)
        val paint = fill(Color.WHITE)
        fun draw(group: VectorGroup) {
            for (node in group) when (node) {
                is VectorGroup -> draw(node)
                is VectorPath -> {
                    val path = PathParser().addPathNodes(node.pathData).toPath()
                    if (node.pathFillType == PathFillType.EvenOdd) path.fillType = PathFillType.EvenOdd
                    c.drawPath(path.asAndroidPath(), paint)
                }
            }
        }
        draw(icon.root)
        c.restore()
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun stroke(color: Int, width: Float) = fill(color).apply { style = Paint.Style.STROKE; strokeWidth = width }

    /** One line of text, measured. */
    private class Line(val text: String, val paint: TextPaint, val size: Float) {
        val width = paint.measureText(text)
        val height = paint.fontSpacing
    }

    private fun line(text: String, size: Float, face: Typeface, color: Int) =
        Line(text, TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = face; this.color = color }, size)

    /** [text] at [size], smaller (not below [least]) when that makes it fit [maxW], and then cut with "…". */
    private fun fit(text: String, size: Float, least: Float, maxW: Float, face: Typeface, color: Int): Line {
        val room = maxW.coerceAtLeast(1f)
        var l = line(text, size, face, color)
        while (l.width > room && l.size * 0.94f >= least) l = line(text, l.size * 0.94f, face, color)
        return if (l.width <= room) l else Line(TextUtils.ellipsize(text, l.paint, room, TextUtils.TruncateAt.END).toString(), l.paint, l.size)
    }

    /** [l] around the middle [cy], from [x] on or centred on it. */
    private fun text(c: Canvas, l: Line, x: Float, cy: Float, alpha: Int, centred: Boolean = false) {
        val before = l.paint.alpha
        l.paint.alpha = before * alpha / 255
        c.drawText(l.text, if (centred) x - l.width / 2f else x, cy - (l.paint.descent() + l.paint.ascent()) / 2f, l.paint)
        l.paint.alpha = before
    }

    private fun rgb(c: Int) = doubleArrayOf(Color.red(c) / 255.0, Color.green(c) / 255.0, Color.blue(c) / 255.0)
    private fun tones(a: Int, b: Int) = faceTones(rgb(a), rgb(b))
    private fun splitStops(a: Int, b: Int): Pair<IntArray, IntArray> {
        val layers = matchPalette(CardStyle.SPLIT, androidx.compose.ui.graphics.Color(a), androidx.compose.ui.graphics.Color(b)).layers
        fun of(i: Int) = (layers[i] as Layer.Linear).stops.map { it.argb }.toIntArray()
        return of(0) to of(1)
    }
}
