package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asImageBitmap
import com.nuvio.tv.livetv.sports.SportsLookPrefs
import com.nuvio.tv.livetv.sports.TeamInfo
import com.nuvio.tv.livetv.ui.LiveMemo
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/*
 * Draws the match card formats (see MuiCardMath.kt for the numbers). The drawing here is plain Compose: linear and radial
 * gradients, a polygon clip per half, a thin gold line on the cut, and (Split Ghost) a faint crest on each half's outer edge.
 */

/** The design the user picked in Sports settings (Gradient, Gradient 2, Split, Split Ghost, Studio). */
internal object CardStyles {
    val current: CardStyle get() = CardStyle.of(SportsLookPrefs.cardDesign)

    /** Whether [style] draws ghost crests (Split Ghost), so the read-ahead only prepares ghosts when they are drawn. */
    fun hasGhost(style: CardStyle): Boolean =
        cardArt(style, doubleArrayOf(0.5, 0.5, 0.5), doubleArrayOf(0.5, 0.5, 0.5)).layers.any { it is Layer.Ghost }
}

private fun rgbOf(c: Color) = doubleArrayOf(c.red.toDouble(), c.green.toDouble(), c.blue.toDouble())

// A game often appears in several rows. Share only the drawing instructions,
// never a team, bitmap, or size-dependent shader.
private data class Palette(val style: CardStyle, val left: Color, val right: Color)
private val palettes = LiveMemo<Palette, CardArt>(48)

internal fun matchPalette(style: CardStyle, left: Color, right: Color): CardArt =
    palettes.get(Palette(style, left, right)) { cardArt(style, rgbOf(left), rgbOf(right)) }

internal fun polyPath(p: Poly, size: Size): Path = Path().apply {
    p.forEachIndexed { i, (x, y) ->
        val px = x / 100f * size.width; val py = y / 100f * size.height
        if (i == 0) moveTo(px, py) else lineTo(px, py)
    }
    close()
}

/** A CSS linear-gradient line for [angle] degrees (0 = up, 90 = right) over a box of [size]. */
private fun cssBrush(angle: Float, stops: List<Stop>, size: Size): Brush {
    val a = Math.toRadians(angle.toDouble())
    val len = (abs(size.width * sin(a)) + abs(size.height * cos(a))).toFloat()
    val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
    val c = Offset(size.width / 2f, size.height / 2f)
    return Brush.linearGradient(
        colorStops = stops.map { it.at to Color(it.argb) }.toTypedArray(),
        start = Offset(c.x - dx * len / 2f, c.y - dy * len / 2f),
        end = Offset(c.x + dx * len / 2f, c.y + dy * len / 2f),
    )
}

internal fun DrawScope.drawLayer(layer: Layer) {
    // In Arabic and Hebrew the crests swap sides, so the colours behind them do too.
    if (layoutDirection == LayoutDirection.Rtl) scale(-1f, 1f) { drawUnmirrored(layer) } else drawUnmirrored(layer)
}

private fun DrawScope.drawUnmirrored(layer: Layer) {
    when (layer) {
        is Layer.Linear -> {
            val brush = cssBrush(layer.angle, layer.stops, size)
            if (layer.clip == null) drawRect(brush) else clipPath(polyPath(layer.clip, size)) { drawRect(brush) }
        }
        is Layer.Bloom -> {
            val cx = layer.cx / 100f * size.width; val cy = layer.cy / 100f * size.height
            val rx = layer.rx / 100f * size.width; val ry = layer.ry / 100f * size.height
            withTransform({ translate(cx, cy); scale(1f, ry / rx, Offset.Zero) }) {
                drawCircle(Brush.radialGradient(colorStops = layer.stops.map { it.at to Color(it.argb) }.toTypedArray(), center = Offset.Zero, radius = rx), radius = rx, center = Offset.Zero)
            }
        }
        is Layer.Line -> {
            val p = Path()
            layer.pts.forEachIndexed { i, (x, y) -> val px = x / 100f * size.width; val py = y / 100f * size.height; if (i == 0) p.moveTo(px, py) else p.lineTo(px, py) }
            drawPath(p, Color(layer.argb), style = Stroke(layer.widthDp.dp.toPx()))
        }
        is Layer.Ghost -> {}
    }
}

private fun polyShape(p: Poly) = GenericShape { size, direction ->
    p.forEachIndexed { i, (x, y) ->
        val px = (if (direction == LayoutDirection.Rtl) 100f - x else x) / 100f * size.width; val py = y / 100f * size.height
        if (i == 0) moveTo(px, py) else lineTo(px, py)
    }
    close()
}

/**
 * The card's background for [style] from the two teams' colours. The crests, the LIVE tag and the league mark are drawn
 * over it by the card itself, and the focus ring and glow outside it.
 */
@Composable
internal fun MatchCardArt(style: CardStyle, c1: Color, c2: Color, teamA: TeamInfo?, teamB: TeamInfo?, modifier: Modifier = Modifier) {
    val art = remember(style, c1, c2) { matchPalette(style, c1, c2) }
    val firstGhost = art.layers.indexOfFirst { it is Layer.Ghost }.let { if (it < 0) art.layers.size else it }
    // No ghost crests means no size-dependent composables. Draw the same
    // layers directly without an extra subcomposition for each game in the row.
    if (firstGhost == art.layers.size) {
        Canvas(modifier.fillMaxSize()) { art.layers.forEach { drawLayer(it) } }
        return
    }
    val before = art.layers.subList(0, firstGhost)
    val ghosts = art.layers.filterIsInstance<Layer.Ghost>()
    val after = art.layers.drop(firstGhost).filter { it !is Layer.Ghost }
    BoxWithConstraints(modifier) {
        val cw = maxWidth; val ch = maxHeight
        Canvas(Modifier.fillMaxSize()) { before.forEach { drawLayer(it) } }
        ghosts.forEach { g ->
            val team = if (g.left) teamA else teamB
            val url = team?.logo
            if (!url.isNullOrBlank()) {
                val h = ch * g.heightFactor
                val x = cw * (kotlin.math.abs(g.xPercent) / 100f)
                Box(Modifier.fillMaxSize().clip(polyShape(g.clip))) {
                    GhostCrest(team, url, g, h, if (g.left) -x else x)
                }
            }
        }
        if (after.isNotEmpty()) Canvas(Modifier.fillMaxSize()) { after.forEach { drawLayer(it) } }
    }
}

/**
 * A big faint copy of a crest hanging off its half's outer edge: the team's monochrome footylogos crest (solid, so it
 * reads as the crest itself), tinted with the half's own colour, darkened, at a low opacity. A team with no white
 * version falls back to the crest's own outline, so no half is left with nothing.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.GhostCrest(team: TeamInfo?, url: String, g: Layer.Ghost, height: androidx.compose.ui.unit.Dp, offsetX: androidx.compose.ui.unit.Dp) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Drawing never fetches: the mask is the one already in memory or on disk, or the next one the single background worker makes
    // (see CrestMasks.ghost). Until then the half shows no ghost, and the outline is used only when there is no white version.
    // A ghost already in memory is there on the first frame (it used to start empty each time the card was drawn again).
    val known = androidx.compose.runtime.remember(url, team?.key) { CrestMasks.peekGhost(team, url) }
    val mask by androidx.compose.runtime.produceState(known, url, team?.key) {
        if (value == null) value = runCatching { CrestMasks.ghost(ctx, team, url) }.getOrNull()
    }
    val o = mask ?: return
    val alpha = when {
        o.contourOnly -> 0.12f
        g.dark -> maxOf(0.30f, g.opacity * 3f)
        else -> maxOf(0.18f, g.opacity * 2f)
    }
    androidx.compose.foundation.Image(
        bitmap = o.bitmap.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        alignment = if (g.left) Alignment.CenterStart else Alignment.CenterEnd,
        alpha = alpha,
        colorFilter = ColorFilter.tint(Color(g.tintArgb), BlendMode.SrcIn),
        modifier = Modifier.align(if (g.left) Alignment.CenterStart else Alignment.CenterEnd).offset(x = offsetX).height(height).width(height * 1.5f),
    )
}
