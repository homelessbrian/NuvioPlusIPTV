package com.nuvio.tv.livetv.mui

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Match card formats, written from the Match Card Formats guide. Pure Kotlin: no Compose, no Android.
 * Colour goes in as sRGB, comes out as a list of drawing layers (plain numbers) that MuiCardStyles.kt draws.
 *
 * Everything is worked in OKLCH (lightness, chroma, hue) so "darker" or "more vivid" never changes a colour's identity,
 * and mixing goes through OKLab so a red and a blue never meet in a muddy purple and red meets green in a clean dark.
 * The tuned values are in [CardLook.cfg]: change them there only.
 */

// ------------------------------------------------------------------ the four formats and their tuned values

enum class CardStyle(val id: String) {
    /** The default. */
    SPLIT("split"),
    /**
     * The teams' colours fading into the card. Saved under a new name: "gradient" used to be the default and is saved
     * for everyone who never picked a design, and they get today's default.
     */
    GRADIENT("color_fade"),
    /** Two bands, one per team, under each other. */
    STACKED("stacked"),
    /** Two tiles, one per team, side by side. */
    TILES("tiles"),
    GHOST("ghost"),
    STUDIO("studio");

    companion object {
        /** The designs offered, in the order they are listed. Ghost and Studio are no longer among them. */
        val offered = listOf(SPLIT, GRADIENT, STACKED, TILES)

        /** Any saved value that is not one of [offered] becomes the default. */
        fun of(id: String?) = offered.firstOrNull { it.id == id } ?: SPLIT
    }
}

/** One format's final slider values. */
class CardCfg(
    val vivid: Double, val lmin: Double, val lmax: Double,
    val crest: Double, val cgap: Double, val halo: Double,
    val angle: Double = 108.0, val blend: Double = 0.55, val depth: Double = 0.35, val glow: Double = 0.58,
    val tilt: Double = 4.0, val shade: Double = 0.21, val shadeAngle: Double? = null,
    val ghostOp: Double = 0.10, val ghostSize: Double = 1.3, val ghostX: Double = -28.0, val ribbon: Double = 0.22,
    val boltW: Double = 2.1, val boost: Double = 0.20, val beam: Double = 0.11,
)

object CardLook {
    const val CMIN = 0.12

    // [CardCfg.crest] is the largest crest a design draws, as a part of the card's height: crests are loaded at that
    // size. Where they go is in MuiCardFace.kt.
    fun cfg(style: CardStyle): CardCfg = when (style) {
        CardStyle.GRADIENT -> CardCfg(vivid = 1.30, lmin = 0.35, lmax = 0.70, crest = 0.55, cgap = 0.60, halo = 0.30)
        CardStyle.STACKED -> CardCfg(vivid = 1.05, lmin = 0.42, lmax = 0.58, crest = 0.27, cgap = 0.46, halo = 0.26)
        CardStyle.TILES -> CardCfg(vivid = 1.05, lmin = 0.42, lmax = 0.58, crest = 0.44, cgap = 0.46, halo = 0.26)
        CardStyle.SPLIT -> CardCfg(vivid = 1.20, lmin = 0.42, lmax = 0.63, crest = 0.58, cgap = 0.46, halo = 0.26, shade = 0.21, shadeAngle = 210.0)
        CardStyle.GHOST -> CardCfg(vivid = 1.24, lmin = 0.42, lmax = 0.63, crest = 0.58, cgap = 0.46, halo = 0.26, shade = 0.17, ghostOp = 0.10, ghostSize = 1.3, ghostX = -28.0, ribbon = 0.22)
        CardStyle.STUDIO -> CardCfg(vivid = 1.08, lmin = 0.42, lmax = 0.64, crest = 0.58, cgap = 0.46, halo = 0.40, boltW = 2.1, boost = 0.20, beam = 0.11)
    }
}

// ------------------------------------------------------------------ layers

class Stop(val at: Float, val argb: Int)

/** A polygon in percent of the card (x, y), or null for the whole card. */
typealias Poly = List<Pair<Float, Float>>

sealed class Layer {
    /** A linear gradient at a CSS angle (0 = up, 90 = right), optionally limited to a polygon. */
    class Linear(val angle: Float, val stops: List<Stop>, val clip: Poly? = null) : Layer()
    /** A soft elliptical bloom: centre and radii in percent of the card's width (x) and height (y). */
    class Bloom(val cx: Float, val cy: Float, val rx: Float, val ry: Float, val stops: List<Stop>) : Layer()
    /** A thin line along a polyline (percent), drawn on the cut. */
    class Line(val pts: Poly, val argb: Int, val widthDp: Float) : Layer()
    /** A big faint crest of one team on its half's outer edge, clipped to that half. */
    class Ghost(val left: Boolean, val clip: Poly, val opacity: Float, val heightFactor: Float, val xPercent: Float, val tintArgb: Int, val dark: Boolean) : Layer()
}

class CardArt(val layers: List<Layer>)

// ------------------------------------------------------------------ OKLab / OKLCH

class Lch(val l: Double, val c: Double, val h: Double)

private fun srgbToLinear(v: Double) = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
private fun linearToSrgb(v: Double) = if (v <= 0.0031308) v * 12.92 else 1.055 * v.pow(1 / 2.4) - 0.055

internal fun rgbToLab(r: Double, g: Double, b: Double): DoubleArray {
    val lr = srgbToLinear(r); val lg = srgbToLinear(g); val lb = srgbToLinear(b)
    val l = cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)
    val m = cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)
    val s = cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)
    return doubleArrayOf(
        0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
    )
}

/** OKLab to linear sRGB, unclamped. */
private fun labToLinear(L: Double, a: Double, b: Double, rgb: DoubleArray) {
    val l = (L + 0.3963377774 * a + 0.2158037573 * b).let { it * it * it }
    val m = (L - 0.1055613458 * a - 0.0638541728 * b).let { it * it * it }
    val s = (L - 0.0894841775 * a - 1.2914855480 * b).let { it * it * it }
    rgb[0] = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
    rgb[1] = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
    rgb[2] = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
}

internal fun rgbToLch(r: Double, g: Double, b: Double): Lch {
    val lab = rgbToLab(r, g, b)
    val c = hypot(lab[1], lab[2])
    var h = Math.toDegrees(atan2(lab[2], lab[1]))
    if (h < 0) h += 360.0
    return Lch(lab[0], c, if (c < 1e-4) 0.0 else h)
}

private fun inGamut(v: DoubleArray) = v.all { it >= -0.0005 && it <= 1.0005 }

/** OKLCH to 0xFFRRGGBB. A colour a screen cannot show keeps its lightness and hue and loses chroma (13 bisection steps). */
internal fun lchArgb(l: Double, c: Double, h: Double): Int {
    val L = l.coerceIn(0.0, 1.0)
    val hr = Math.toRadians(h)
    // Only chroma changes during the search. Reuse this stop's hue and RGB scratch space.
    val cosH = cos(hr)
    val sinH = sin(hr)
    val lin = DoubleArray(3)
    fun convert(chroma: Double) = labToLinear(L, chroma * cosH, chroma * sinH, lin)
    convert(c)
    if (!inGamut(lin)) {
        var lo = 0.0
        var hi = c
        repeat(13) {
            val mid = (lo + hi) / 2
            convert(mid)
            if (inGamut(lin)) lo = mid else hi = mid
        }
        convert(lo)
    }
    fun ch(v: Double) = (linearToSrgb(v.coerceIn(0.0, 1.0)) * 255.0 + 0.5).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(lin[0]) shl 16) or (ch(lin[1]) shl 8) or ch(lin[2])
}

private fun withAlpha(argb: Int, alpha: Double): Int = ((alpha.coerceIn(0.0, 1.0) * 255 + 0.5).toInt() shl 24) or (argb and 0xFFFFFF)

private fun hueDist(a: Double, b: Double): Double { val d = abs(a - b) % 360.0; return min(d, 360.0 - d) }

// ------------------------------------------------------------------ normalising the two team colours

/** How yellow a hue is: 1 at hue 98, 0 at about 56 degrees either side. Yellow turns to khaki when darkened. */
private fun wyel(h: Double) = max(0.0, 1.0 - hueDist(h, 98.0) / 56.0)

/** One team colour prepared for a card: vivid, inside the lightness range, a neutral crest made a calm blue-grey. */
internal fun normOne(rgb: DoubleArray, k: CardCfg): Lch {
    val x = rgbToLch(rgb[0], rgb[1], rgb[2])
    if (x.c < 0.032) return Lch((0.30 + 0.34 * x.l).coerceIn(0.32, 0.54), 0.014, 262.0)
    val w = wyel(x.h)
    val hi = k.lmax + 0.13 * w
    val lo = k.lmin + 0.08 * w
    val t = ((x.l.coerceIn(0.18, 0.86)) - 0.18) / (0.86 - 0.18)
    val l = lo + t * (hi - lo)
    val c = (max(x.c, CardLook.CMIN) * k.vivid).coerceIn(CardLook.CMIN * 0.8, 0.25)
    return Lch(l, c, (x.h - 10.0 * w + 360.0) % 360.0)
}

/** Both colours; two of the same family (hues within 26 degrees) are pulled apart in lightness. */
internal fun pairColors(a: DoubleArray, b: DoubleArray, k: CardCfg): Pair<Lch, Lch> {
    var x = normOne(a, k); var y = normOne(b, k)
    if (x.c > 0.04 && y.c > 0.04 && hueDist(x.h, y.h) < 26.0) {
        if (x.l >= y.l) { x = Lch(x.l + 0.05, x.c, x.h); y = Lch(y.l - 0.06, y.c, y.h) }
        else { x = Lch(x.l - 0.06, x.c, x.h); y = Lch(y.l + 0.05, y.c, y.h) }
    }
    return x to y
}

private fun argbOf(c: Lch) = lchArgb(c.l, c.c, c.h)

// ------------------------------------------------------------------ format 1: gradient (the bridge and two blooms)

private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t

private fun gradientArt(a: Lch, b: Lch, k: CardCfg): CardArt {
    val la = DoubleArray(3).also { v -> val r = Math.toRadians(a.h); v[0] = a.l; v[1] = a.c * cos(r); v[2] = a.c * sin(r) }
    val lb = DoubleArray(3).also { v -> val r = Math.toRadians(b.h); v[0] = b.l; v[1] = b.c * cos(r); v[2] = b.c * sin(r) }
    val opp = min(1.0, hueDist(a.h, b.h) / 180.0)
    fun wRed(h: Double) = max(0.0, 1.0 - hueDist(h, 25.0) / 45.0)
    fun wGreen(h: Double) = max(0.0, 1.0 - hueDist(h, 145.0) / 50.0)
    fun wYel(h: Double) = max(0.0, 1.0 - hueDist(h, 100.0) / 50.0)
    fun wBlue(h: Double) = max(0.0, 1.0 - hueDist(h, 262.0) / 60.0)
    val rg = max(wRed(a.h) * wGreen(b.h), wRed(b.h) * wGreen(a.h))
    val yb = max(wYel(a.h) * wBlue(b.h), wYel(b.h) * wBlue(a.h))
    // The bridge: the average in the a/b plane, calmed where the pair would turn to mud, and a deliberately dark middle.
    val calm = (1.0 - 0.65 * rg - 0.30 * yb).coerceIn(0.1, 1.0)
    val ma = (la[1] + lb[1]) / 2 * calm; val mb = (la[2] + lb[2]) / 2 * calm
    val base = lerp(min(la[0], lb[0]), (la[0] + lb[0]) / 2, 0.4)
    val lm = base * (1.0 - (k.depth + 0.14 * rg + 0.06 * opp).coerceIn(0.0, 0.9))
    // Blend width: low = short steep transitions near the middle, high = a wide soft mix.
    val bw = ((k.blend - 0.15) / 0.85).coerceIn(0.0, 1.0)
    val steep = lerp(4.2, 0.75, bw)
    val q = lerp(2.2, 1.32, bw)
    // The curve is a quadratic Bezier through the bridge, sampled at 15 stops.
    val c1 = doubleArrayOf(2 * lm - 0.5 * (la[0] + lb[0]), 2 * ma - 0.5 * (la[1] + lb[1]), 2 * mb - 0.5 * (la[2] + lb[2]))
    val stops = ArrayList<Stop>(15)
    val normalizer = Math.tanh(steep)
    for (i in 0..14) {
        val t = i / 14.0
        var s = 0.5 + 0.5 * Math.tanh(steep * (2 * t - 1)) / normalizer
        s = if (s < 0.5) 0.5 * (2 * s).pow(q / 1.6) else 1 - 0.5 * (2 * (1 - s)).pow(q / 1.6)
        val u = 1 - s
        val L = u * u * la[0] + 2 * u * s * c1[0] + s * s * lb[0]
        val A = u * u * la[1] + 2 * u * s * c1[1] + s * s * lb[1]
        val B = u * u * la[2] + 2 * u * s * c1[2] + s * s * lb[2]
        var c = hypot(A, B); var h = Math.toDegrees(atan2(B, A)); if (h < 0) h += 360.0
        // A dark yellow turns olive: keep its hue a little warmer.
        if (hueDist(h, 100.0) < 30.0 && L < 0.6) h -= 8.0 * (1.0 - hueDist(h, 100.0) / 30.0)
        stops += Stop(t.toFloat(), lchArgb(L, c, h))
    }
    val layers = ArrayList<Layer>()
    layers += Layer.Linear(k.angle.toFloat(), stops)
    // Two soft blooms, one per team, near the card's ends along the gradient direction.
    val ang = Math.toRadians(k.angle)
    val rx = lerp(72.0, 118.0, bw).toFloat(); val ry = lerp(114.0, 162.0, bw).toFloat()
    fun bloom(c: Lch, cx: Double, cy: Double): Layer.Bloom {
        val col = lchArgb((c.l + 0.05).coerceIn(0.46, 0.78), c.c * 1.08, c.h)
        val st = (0..5).map { i -> val s = i / 5.0; Stop(s.toFloat(), withAlpha(col, k.glow * 0.60 * (1 - s * s).pow(2))) }
        return Layer.Bloom(cx.toFloat(), cy.toFloat(), rx, ry, st)
    }
    layers += bloom(a, 50 - 34 * sin(ang), 54 + 20 * cos(ang))
    layers += bloom(b, 50 + 34 * sin(ang), 54 - 20 * cos(ang))
    return CardArt(layers)
}

// ------------------------------------------------------------------ formats 2 and 3: split, split ghost

private fun leftHalf(tilt: Double): Poly = listOf(0f to 0f, (50 + tilt).toFloat() to 0f, (50 - tilt).toFloat() to 100f, 0f to 100f)
private fun rightHalf(tilt: Double): Poly = listOf((50 + tilt - 0.28).toFloat() to 0f, 100f to 0f, 100f to 100f, (50 - tilt - 0.28).toFloat() to 100f)

private fun halfStops(c: Lch, shade: Double): List<Stop> = listOf(
    Stop(0f, lchArgb((c.l + shade * 0.75).coerceIn(0.36, 0.84), c.c * 1.05, c.h)),
    Stop(0.52f, argbOf(c)),
    Stop(1f, lchArgb((c.l - shade * 1.1).coerceIn(0.16, 0.68), c.c * 0.94, c.h)),
)

private const val GOLD = 0xFFF2B705.toInt()

private fun splitArt(a: Lch, b: Lch, k: CardCfg, ghost: Boolean): CardArt {
    val angL = (k.shadeAngle ?: 155.0).toFloat()
    val angR = if (k.shadeAngle != null) (360.0 - k.shadeAngle).toFloat() else 205f
    val lh = leftHalf(k.tilt); val rh = rightHalf(k.tilt)
    val layers = ArrayList<Layer>()
    layers += Layer.Linear(angL, halfStops(a, k.shade), lh)
    layers += Layer.Linear(angR, halfStops(b, k.shade), rh)
    if (ghost) {
        // A band of darkening across each half.
        fun ribbon(from: Float, to: Float, op: Double) = listOf(
            Stop(0f, 0x00000000), Stop(from / 100f, 0x00000000), Stop(from / 100f, withAlpha(0, op)), Stop(to / 100f, withAlpha(0, op)), Stop(to / 100f, 0x00000000), Stop(1f, 0x00000000))
        layers += Layer.Linear(125f, ribbon(44f, 66f, k.ribbon), lh)
        layers += Layer.Linear(125f, ribbon(28f, 52f, k.ribbon * 1.1), rh)
        // The outline takes the half's own colour, made darker (never white), at a low opacity; on a dark half the opacity
        // is raised to a floor of 30%, so the lines stay readable on dark clubs (Inter, Newcastle).
        fun tint(c: Lch) = lchArgb((c.l * 0.55).coerceIn(0.08, 0.40), c.c * 0.9, c.h)
        layers += Layer.Ghost(true, lh, k.ghostOp.toFloat(), k.ghostSize.toFloat(), k.ghostX.toFloat(), tint(a), a.l < 0.46)
        layers += Layer.Ghost(false, rh, k.ghostOp.toFloat(), k.ghostSize.toFloat(), k.ghostX.toFloat(), tint(b), b.l < 0.46)
    }
    layers += Layer.Line(listOf((50 + k.tilt).toFloat() to 0f, (50 - k.tilt).toFloat() to 100f), GOLD, 2.2f)
    return CardArt(layers)
}

// ------------------------------------------------------------------ format 4: studio

/** A colour leaning towards the light: cool colours towards blue-cyan (226), warm ones towards gold (68). */
private fun lean(c: Lch, boost: Double): Lch {
    val cool = c.h in 185.0..325.0
    val target = if (cool) 226.0 else 68.0
    val f = min(0.65, boost * 2.1)
    var d = ((target - c.h + 540.0) % 360.0) - 180.0
    return Lch(c.l, c.c, (c.h + d * f + 360.0) % 360.0)
}

private fun studioArt(a: Lch, b: Lch, k: CardCfg): CardArt {
    fun stops(c: Lch): List<Stop> {
        val s = lean(c, k.boost)
        return listOf(
            Stop(0f, lchArgb(s.l + k.boost, s.c, s.h)),
            Stop(0.48f, lchArgb(c.l + k.boost * 0.25, c.c, lean(c, k.boost * 0.5).h)),
            Stop(1f, lchArgb(c.l - 0.04, c.c, c.h)),
        )
    }
    fun cx(y: Double) = 50.0 + k.tilt * (1 - 2 * y / 100.0)
    val j = k.boltW
    val cut = listOf(
        cx(0.0) to 0.0, (cx(35.0) - j) to 35.0, (cx(35.0) + j) to 35.0,
        (cx(66.0) + j) to 66.0, (cx(66.0) - j) to 66.0, cx(100.0) to 100.0,
    ).map { it.first.toFloat() to it.second.toFloat() }
    val left: Poly = listOf(0f to 0f) + cut + listOf(0f to 100f)
    val right: Poly = (listOf(cut.first().first - 0.28f to 0f) + cut.drop(1).map { it.first - 0.28f to it.second } + listOf(100f to 100f, 100f to 0f)).let { pts ->
        // Order: top of the cut, down the cut, bottom right, top right.
        pts
    }
    val layers = ArrayList<Layer>()
    layers += Layer.Linear(165f, stops(a), left)
    layers += Layer.Linear(195f, stops(b), right)
    fun beams(): List<Stop> {
        val w = 0x00FFFFFF
        val white = withAlpha(0xFFFFFF, k.beam); val dark = withAlpha(0, k.beam * 0.78)
        return listOf(Stop(0f, w), Stop(0.20f, w), Stop(0.20f, white), Stop(0.32f, white), Stop(0.32f, w),
            Stop(0.55f, w), Stop(0.55f, dark), Stop(0.70f, dark), Stop(0.70f, 0x00000000), Stop(1f, 0x00000000))
    }
    layers += Layer.Linear(128f, beams(), left)
    layers += Layer.Linear(128f, beams(), right)
    return CardArt(layers)
}

// ------------------------------------------------------------------ the calmer colours of Gradient, Stacked and Tiles

/** Each team's colour for a band, tile or fade, and the darker one it runs into. */
class FaceTones(val a0: Int, val a1: Int, val b0: Int, val b1: Int)

fun faceTones(rgbA: DoubleArray, rgbB: DoubleArray): FaceTones {
    val (a, b) = pairColors(rgbA, rgbB, CardLook.cfg(CardStyle.STACKED))
    fun dark(c: Lch) = lchArgb((c.l - 0.14).coerceAtLeast(0.16), c.c * 0.85, c.h)
    return FaceTones(argbOf(a), dark(a), argbOf(b), dark(b))
}

// ------------------------------------------------------------------ entry point

/** The art for a card of [style] from the two team colours (sRGB, 0 to 1 per channel). */
fun cardArt(style: CardStyle, rgbA: DoubleArray, rgbB: DoubleArray): CardArt {
    val k = CardLook.cfg(style)
    val (a, b) = pairColors(rgbA, rgbB, k)
    return when (style) {
        CardStyle.GRADIENT, CardStyle.STACKED, CardStyle.TILES -> gradientArt(a, b, k)
        CardStyle.SPLIT -> splitArt(a, b, k, ghost = false)
        CardStyle.GHOST -> splitArt(a, b, k, ghost = true)
        CardStyle.STUDIO -> studioArt(a, b, k)
    }
}
