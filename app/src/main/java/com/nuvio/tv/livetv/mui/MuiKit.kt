@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick as accessibilityClick
import androidx.compose.ui.semantics.onLongClick as accessibilityLongClick

import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.positionInWindow
import android.graphics.BitmapFactory
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.imageLoader
import kotlinx.coroutines.flow.collectLatest
import com.nuvio.tv.R
import com.nuvio.tv.livetv.modern.ModernPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer as drawRecorded
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection

/*
 * The Modern Interface's own building blocks (Live TV and Sports, written from scratch).
 * They read colours from the Nuvio theme and nothing from the classic Live TV or Sports screens.
 *
 * Motion rules (Settings > Live TV > Look > Motion):
 *   smooth = focus grows a little + short fades;  light = fades only;  off = nothing moves.
 * Every animated value here is read inside graphicsLayer / drawBehind, so a focus change redraws
 * one small layer instead of recomposing the list.
 */

internal object Mui {
    // Values sampled from the design. They follow the app's AMOLED / Super AMOLED / accent
    // settings (MuiTheme sets them), so every colour is read through a getter.
    private var amoled by mutableStateOf(false)
    private var deep by mutableStateOf(false)
    private var accentColor by mutableStateOf(Color.White)
    private var onAccentColor by mutableStateOf(Color.Black)

    /**
     * Live TV display › Background colour (the saved key). "auto" (Match theme) keeps the flat Modern background; any
     * other colour is painted behind every Modern screen ([muiScreenBackground]) and the big panels let it show through.
     */
    var backdrop by mutableStateOf("auto")
    /** Live TV's 24-hour clock setting, for screens that show the time without reading Live TV settings. */
    var use24h by mutableStateOf(false)
    /**
     * The background Match theme stands for with the app's current theme (set by [MuiTheme]): the backdrop of the same
     * name (Arctic Blue -> Arctic Blue), otherwise the theme's own colours; "auto" keeps the flat look (White theme).
     */
    var themeBackdrop by mutableStateOf("auto")
    /** The background actually drawn: the picked one, or for Match theme the one that goes with the app's theme. */
    private val shownBackdrop: String get() =
        com.nuvio.tv.livetv.ui.GuideBackdrops.normalize(backdrop).let { if (it == "auto") themeBackdrop else it }
    val backdropOn: Boolean get() = shownBackdrop != "auto"
    /** The background's colour (null for the flat look and Onyx): the corner glows and the cards' slight tint. */
    val tint: Color? get() = com.nuvio.tv.livetv.ui.modernBackdropTint(shownBackdrop)
    /** The big screen panels and guide cells: solid cards with the background colour's slight tint. */
    val Sheer: Color get() = Card

    fun sync(amoled: Boolean, deep: Boolean, accent: Color, onAccent: Color) {
        this.amoled = amoled
        this.deep = deep
        this.accentColor = accent
        this.onAccentColor = onAccent
    }

    val Bg: Color get() = if (amoled) Color.Black else Color(0xFF0D0D0D)
    /**
     * With a background colour picked, the cards are darker and take a slight solid tint of that colour (no more plain
     * grey boxes on a coloured page); otherwise the flat Modern greys.
     */
    val Card: Color get() = tinted(if (deep) Color(0xFF0B0B0B) else Color(0xFF242424), Color(0xFF16161A), 0.13f)
    val Panel: Color get() = Card
    val Raised: Color get() = tinted(if (deep) Color(0xFF1A1A1A) else Color(0xFF2D2D2D), Color(0xFF1E1E23), 0.13f)

    private fun tinted(plain: Color, dark: Color, k: Float): Color {
        val t = tint ?: return plain
        return lerp(if (deep) plain else dark, t, if (deep) k * 0.6f else k)
    }
    /**
     * The highlight of the row the cursor is on: clearly lighter than the card (so it reads from the
     * couch) but nowhere near white, and nudged towards the Appearance accent.
     */
    val Focus: Color get() = lerp(if (deep) Color(0xFF262626) else Color(0xFF3C3C3C), accentColor, 0.10f)
    val Line: Color get() = if (deep) Color(0xFF2B2B2B) else Color(0xFF2E2E2E)
    val Track: Color get() = if (deep) Color(0xFF2F2F2F) else Color(0xFF444444)
    /** The grey tile behind a channel logo. */
    val LogoBg: Color get() = if (deep) Color(0xFF262626) else Color(0xFF3A3A3A)
    /** Super AMOLED: the cards are nearly black, so they get a thin outline to stay visible. */
    val deepMode: Boolean get() = deep
    val Text = Color(0xFFFFFFFF)
    val Dim = Color(0xFF808080)
    val Live = Color(0xFFFF5A5F)
    val LiveBg = Color(0xFF3F2427)
    val Star = Color(0xFFF5B041)
    val Scrim = Color(0xCC000000)
    /** The satin veil over a page while a drawer is in front of it: dims it, never hides it. */
    val Veil = Color(0x8C000000)

    /** The Appearance accent (white on the white theme). */
    val accent: Color get() = accentColor
    /** Text and icons on top of an accent-coloured surface. */
    val onAccent: Color get() = onAccentColor

    /** OK held this long is a long press (also for remotes that send no key repeats). */
    const val LONG_PRESS_MS = 500L
}

/**
 * Lays everything inside out as if the screen were [designWidthDp] wide (the width the design was
 * drawn at), so sizes, text and spacing keep the design's proportions on a small TV.
 */
@Composable
internal fun MuiScale(designWidthDp: Float = 1200f, force: Boolean = false, content: @Composable () -> Unit) {
    // A menu opened on top of an already scaled screen uses that screen's scale ([force]: scale again, for a
    // screen drawn inside one that set its own density, like overlay mode over the full-screen player).
    if (LocalMuiScaled.current && !force) { content(); return }
    val d = LocalDensity.current
    // Settings > Live TV > Look > Interface size: a bigger level lays the design out as if the screen
    // were narrower (so everything grows together and nothing is cut off); smaller shows more.
    val level = ModernPrefs.sizeFactor
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wDp = constraints.maxWidth / d.density
        val hDp = constraints.maxHeight / d.density
        // Fit both ways: a 16:10 monitor, a 4:3 or an ultrawide screen keeps the design's
        // proportions (nothing is cut at the bottom) and the spare width just shows more content.
        val designHeightDp = designWidthDp * 9f / 16f
        val k = (minOf(wDp / designWidthDp, hDp / designHeightDp) * level).coerceIn(0.5f, 2.4f)
        CompositionLocalProvider(
            LocalDensity provides Density(d.density * k, d.fontScale),
            LocalMuiK provides k,
            LocalMuiScaled provides true,
        ) { content() }
    }
}

/** How much [MuiScale] enlarged (or shrank) the design; real dp = design dp * k. */
internal val LocalMuiK = androidx.compose.runtime.compositionLocalOf { 1f }
internal val LocalMuiScaled = androidx.compose.runtime.compositionLocalOf { false }

/** A rounded card surface; on Super AMOLED (near-black cards on black) it also gets a thin outline. */
/** The time at the right end of a Modern top bar (as on Sports), ticking over on the minute. */
@Composable
internal fun MuiTopClock(modifier: Modifier = Modifier) {
    val now by androidx.compose.runtime.produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            kotlinx.coroutines.delay(60_000L - value % 60_000L + 50L)
        }
    }
    MuiText(com.nuvio.tv.livetv.ui.formatClock(now, Mui.use24h), size = 17, color = Mui.Text, modifier = modifier.padding(start = 8.dp, end = 4.dp))
}

/** A tinted page's background: near-black with a soft glow of the colour in two corners of a [page] this big. */
internal class BackdropCoat(t: Color, private val page: Size) {
    private val big = maxOf(page.width, page.height)
    private val base = lerp(t, Color.Black, 0.95f)
    private val topLeft = Brush.radialGradient(
        listOf(t.copy(alpha = 0.30f), t.copy(alpha = 0.12f), Color.Transparent),
        center = Offset.Zero, radius = (big * 0.62f).coerceAtLeast(1f),
    )
    private val bottomRight = Brush.radialGradient(
        listOf(t.copy(alpha = 0.24f), t.copy(alpha = 0.09f), Color.Transparent),
        center = Offset(page.width, page.height), radius = (big * 0.56f).coerceAtLeast(1f),
    )

    /** [within]: only where something is drawn already, keeping how see-through it is. */
    fun paint(on: DrawScope, within: Boolean = false) = with(on) {
        val glow = if (within) BlendMode.SrcAtop else BlendMode.SrcOver
        drawRect(base, size = page, blendMode = if (within) BlendMode.SrcIn else BlendMode.SrcOver)
        drawRect(topLeft, size = page, blendMode = glow)
        drawRect(bottomRight, size = page, blendMode = glow)
    }
}

/**
 * Paints [block] once and keeps it as a finished picture. For what covers a lot of the screen: every frame puts the
 * whole page on screen again, and after a rest the TV's graphics chip runs slowly, so each extra coat is felt.
 */
internal fun GraphicsLayer.keep(scale: Density, size: IntSize, block: DrawScope.() -> Unit): GraphicsLayer {
    // A plain density: handing the layer a scope as its density can make it ask itself forever.
    record(Density(scale.density, scale.fontScale), LayoutDirection.Ltr, size, block)
    compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
    return this
}

/** Where the page that painted its background sits, so an edge inside it can fade to exactly what is behind it. */
internal class BackdropPage { var place: androidx.compose.ui.layout.LayoutCoordinates? = null }

internal val LocalBackdropPage = androidx.compose.runtime.staticCompositionLocalOf<BackdropPage?> { null }

/**
 * A Modern screen's background. With a background colour picked (Live TV display › Background): near-black with a soft
 * glow of that colour in the top-left and bottom-right corners; Onyx is plain black. Otherwise the flat Modern grey.
 */
@Composable
internal fun Modifier.muiScreenBackground(): Modifier {
    // Also right on a page outside MuiTheme (NuTube, Music, Multiview).
    MuiSyncColors()
    if (!Mui.backdropOn) return this.background(Mui.Bg)
    val t = Mui.tint ?: return this.background(Color.Black)
    // One modifier per colour, kept across redraws (the picture is painted once per size, not on every change).
    val painter = remember(t) {
        Modifier.drawWithCache {
            val coat = BackdropCoat(t, size)
            val picture = obtainGraphicsLayer().keep(this, IntSize(size.width.roundToInt(), size.height.roundToInt())) { coat.paint(this) }
            onDrawBehind { drawRecorded(picture) }
        }
    }
    return this.then(painter)
}

/**
 * The Modern background for Home's own layouts when On Demand draws its page with them: they paint this instead of the
 * theme's flat colour, and what they fade out (hero pictures, card rows) fades to exactly what is behind it.
 * [page] is where the whole page sits. Not provided on Home itself, which keeps the theme's flat colour.
 */
internal class PageCoat(private val tint: Color?, private val flat: Color, private val page: BackdropPage) {
    /** Paints the whole page's background, for a page this big. See [BackdropCoat.paint] for the flag. */
    fun painter(whole: Size): DrawScope.(Boolean) -> Unit {
        val coat = tint?.let { BackdropCoat(it, whole) }
        return { within ->
            if (coat != null) coat.paint(this, within)
            else drawRect(flat, size = whole, blendMode = if (within) BlendMode.SrcIn else BlendMode.SrcOver)
        }
    }

    /** Where the page sits in the app's window. */
    fun inWindow(): Offset = page.place?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero

    /** Where something sits on the page, and how big the page is. */
    fun spotOf(part: androidx.compose.ui.layout.LayoutCoordinates): Pair<Offset, Size>? =
        page.place?.takeIf { it.isAttached }?.let {
            it.localPositionOf(part, Offset.Zero) to Size(it.size.width.toFloat(), it.size.height.toFloat())
        }
}

internal val LocalPageCoat = androidx.compose.runtime.staticCompositionLocalOf<PageCoat?> { null }

/** The [PageCoat] for the background picked now. */
@Composable
internal fun rememberPageCoat(page: BackdropPage): PageCoat {
    MuiSyncColors()
    val tint = Mui.tint
    val flat = if (Mui.backdropOn) Color.Black else Mui.Bg
    return remember(tint, flat, page) { PageCoat(tint, flat, page) }
}

/** The background of Home's layouts: the theme's colour, or the Modern background on a page that provides one. */
@Composable
internal fun Modifier.homeLayoutBackground(): Modifier =
    if (LocalPageCoat.current != null) muiScreenBackground()
    else background(com.nuvio.tv.ui.theme.NuvioTheme.colors.Background)

/** Paints the page's background behind a page-sized box, as strongly as [alpha] says right now (0 = not at all). */
internal fun Modifier.pageCoat(coat: PageCoat, alpha: () -> Float): Modifier = drawWithCache {
    val whole = size
    val paint = coat.painter(whole)
    val picture = obtainGraphicsLayer().keep(this, IntSize(whole.width.roundToInt(), whole.height.roundToInt())) { paint(false) }
    onDrawBehind {
        val a = alpha()
        if (a > 0f) {
            picture.alpha = a
            drawRecorded(picture)
        }
    }
}

/**
 * Paints the page's background behind a page-sized box, leaving out only the spot where the hero's trailer shows (it plays
 * on a layer behind the whole page). The rest keeps the page's background, so the video's faded edges meet the same colour.
 */
internal fun Modifier.pageCoatAroundTrailer(
    coat: PageCoat,
    trailers: com.nuvio.tv.core.player.BackgroundTrailerController?,
    owner: String,
): Modifier = drawWithCache {
    val whole = size
    val paint = coat.painter(whole)
    val picture = obtainGraphicsLayer().keep(this, IntSize(whole.width.roundToInt(), whole.height.roundToInt())) { paint(false) }
    onDrawBehind {
        if (trailers?.isRenderingFor(owner) != true) {
            drawRecorded(picture)
            return@onDrawBehind
        }
        // No bounds: the trailer fills the whole screen.
        val video = trailers.activeRequest?.bounds ?: return@onDrawBehind
        val at = coat.inWindow()
        clipRect(
            left = video.left - at.x, top = video.top - at.y, right = video.right - at.x, bottom = video.bottom - at.y,
            clipOp = ClipOp.Difference,
        ) { drawRecorded(picture) }
    }
}

/** Draws [shape] (any colour, only how solid it is counts) in the page's own background, as it is at this spot. */
@Composable
internal fun Modifier.pageCoatShape(coat: PageCoat, shape: DrawScope.() -> Unit): Modifier {
    var spot by remember(coat) { mutableStateOf<Pair<Offset, Size>?>(null) }
    return onGloballyPositioned { spot = coat.spotOf(it) }.drawWithCache {
        val (at, whole) = spot ?: (Offset.Zero to size)
        val paint = coat.painter(whole)
        val picture = obtainGraphicsLayer().keep(this, IntSize(size.width.roundToInt(), size.height.roundToInt())) {
            shape()
            translate(-at.x, -at.y) { paint(true) }
        }
        onDrawBehind { drawRecorded(picture) }
    }
}

/**
 * Whatever runs off the left, right or bottom edge of a page-sized box fades into the page's background: strips of that
 * background, painted once and laid over the edges (no layer around the whole page).
 */
internal fun Modifier.pageCoatEdges(coat: PageCoat, side: Dp, bottom: Dp): Modifier = drawWithCache {
    val wide = size.width.roundToInt()
    val tall = size.height.roundToInt()
    val w = side.toPx().coerceAtMost(size.width / 4f).roundToInt()
    val h = bottom.toPx().coerceAtMost(size.height / 4f).roundToInt()
    if (w <= 0 || h <= 0) return@drawWithCache onDrawWithContent { drawContent() }
    val paint = coat.painter(size)
    val density: Density = this
    fun strip(area: IntSize, x: Int, y: Int, mask: Brush): GraphicsLayer = obtainGraphicsLayer().keep(density, area) {
        translate(-x.toFloat(), -y.toFloat()) { paint(false) }
        drawRect(mask, blendMode = BlendMode.DstIn)
    }
    val fade = listOf(Color.Transparent, Color.Black)
    val left = strip(IntSize(w, tall), 0, 0, Brush.horizontalGradient(fade.reversed(), startX = 0f, endX = w.toFloat()))
    val right = strip(IntSize(w, tall), wide - w, 0, Brush.horizontalGradient(fade, startX = 0f, endX = w.toFloat()))
    val below = strip(IntSize(wide, h), 0, tall - h, Brush.verticalGradient(fade, startY = 0f, endY = h.toFloat()))
    onDrawWithContent {
        drawContent()
        drawRecorded(left)
        translate((wide - w).toFloat(), 0f) { drawRecorded(right) }
        translate(0f, (tall - h).toFloat()) { drawRecorded(below) }
    }
}

internal fun Modifier.muiCard(radius: Dp = 26.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return this.clip(shape).background(Mui.Sheer).then(
        if (Mui.deepMode) Modifier.border(1.dp, Mui.Line, shape) else Modifier,
    )
}

/**
 * Keeps a row clear of the floating navigation pill. It reads the pill's measured edge (see
 * [NavChrome]) in the layout phase, so it follows the pill as it grows or shrinks without
 * recomposing, and works at any TV size, monitor size or interface size. [startEdge] is where the
 * row would start without the pill (the screen's start margin).
 */
/** The same space at the left, right and bottom edge of every redesigned screen. */
internal val MuiMargin = 28.dp

/** The height of everything in a new-look top bar: the tabs and the round buttons are the same height. */
internal val MuiTopBarHeight = 44.dp

internal fun Modifier.muiNavPillInset(enabled: Boolean, startEdge: Dp, gap: Dp = 14.dp): Modifier =
    if (!enabled) this else this.layout { measurable, constraints ->
        val inset = (NavChrome.pillEndPx.intValue + gap.roundToPx() - startEdge.roundToPx()).coerceAtLeast(0)
        val placeable = measurable.measure(
            constraints.copy(
                minWidth = (constraints.minWidth - inset).coerceAtLeast(0),
                maxWidth = (constraints.maxWidth - inset).coerceAtLeast(0),
            ),
        )
        layout(placeable.width + inset, placeable.height) { placeable.placeRelative(inset, 0) }
    }

/**
 * Sets how far down a screen's top bar starts. Without the floating pill it is [fallbackTop]; with it,
 * the bar's centre line is the pill's centre line, so Channels / Guide / My Sports stay level with the
 * pill at every interface size. (The screens scale their dp with the Interface size; the pill is
 * outside that scale, so a fixed dp top drifts away from it.) Read in the layout phase: no recomposition.
 * Apply it before any padding, on the screen's full-size container.
 */
@Composable
internal fun Modifier.muiTopBarInset(enabled: Boolean, fallbackTop: Dp, rowHeight: Dp): Modifier {
    var originY by remember { mutableIntStateOf(0) }
    return this
        .onGloballyPositioned { originY = it.positionInRoot().y.roundToInt() }
        .layout { measurable, constraints ->
            val centre = NavChrome.pillCenterYPx.intValue
            val top = if (enabled && centre > 0) {
                (centre - originY - rowHeight.roundToPx() / 2).coerceAtLeast(0)
            } else {
                fallbackTop.roundToPx()
            }
            val placeable = measurable.measure(
                constraints.copy(
                    minHeight = (constraints.minHeight - top).coerceAtLeast(0),
                    maxHeight = (constraints.maxHeight - top).coerceAtLeast(0),
                ),
            )
            layout(placeable.width, placeable.height + top) { placeable.placeRelative(0, top) }
        }
}

/** Whether the floating navigation pill is shown (set by the nav host), so every new-look page frames its top bar the same. */
internal object MuiChrome {
    var reserveNavPill by mutableStateOf(false)
}

/**
 * The frame every new-look full page uses, so the top bars of Live TV, Sports, On Demand, Downloads, Recordings and
 * Calendar sit in exactly the same place (no shift when switching pages): the bar level with the navigation pill (or
 * 27 from the top), the same margin on both sides. Apply on the page's full-size container, before other padding.
 */
@Composable
internal fun Modifier.muiPageFrame(): Modifier =
    this.muiTopBarInset(MuiChrome.reserveNavPill, 27.dp, MuiTopBarRowHeight).padding(start = MuiMargin, end = MuiMargin)

/** The top bar row inside [muiPageFrame]: a fixed height, starting after the navigation pill when it is shown. */
@Composable
internal fun Modifier.muiTopBarRow(): Modifier =
    this.fillMaxWidth().height(MuiTopBarRowHeight).muiNavPillInset(MuiChrome.reserveNavPill, MuiMargin)

/** The top bar row's height (the buttons inside are [MuiTopBarHeight]). */
internal val MuiTopBarRowHeight = 50.dp
/** Space between the round buttons on the right of a top bar, and before the clock. */
internal val MuiTopBarGap = 10.dp
internal val MuiTopBarClockGap = 18.dp

/** The top-bar clock, the same on every page. */
@Composable
internal fun MuiBarClock(text: String, modifier: Modifier = Modifier) {
    MuiText(text, size = 15, weight = FontWeight.SemiBold, color = Mui.Dim, modifier = modifier)
}

/**
 * A menu or dialog owns the remote while it is open: Left and Right that nothing inside used would
 * otherwise reach the app's navigation menu and open it (leaving the menu behind it unusable).
 */
/**
 * Like [muiTrapSideKeys], but Left and Right still move the focus between the things inside (two buttons side
 * by side). They go nowhere outside: the owner of the remote keeps it. A plain trap swallows the key before
 * the focus search sees it, which left side-by-side buttons unreachable.
 */
@Composable
internal fun Modifier.muiSideKeysInside(): Modifier {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    return this.onKeyEvent { e ->
        val left = e.key == Key.DirectionLeft
        if (!left && e.key != Key.DirectionRight) return@onKeyEvent false
        if (e.type == KeyEventType.KeyDown) {
            focus.moveFocus(if (left) androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right)
        }
        true
    }
}

/**
 * Puts the highlight on [target] and keeps trying until it really lands. A pop-up may not be laid out yet on a slow
 * TV, and the menu it replaced may be handing the highlight back in the same moment, so one try is not enough.
 */
internal suspend fun muiTakeFocus(target: FocusRequester?, firstDelayMs: Long = 40L) {
    if (target == null) return
    delay(firstDelayMs)
    repeat(40) {
        if (runCatching { target.requestFocus() }.getOrDefault(false)) return
        delay(50)
    }
}

/** The last item that had the highlight (any MuiFocusBox). */
internal object MuiFocusMemory {
    var last: FocusRequester? = null
    /**
     * Set for a moment when a panel closes: the item it gives the highlight back to. A panel that opens in the
     * same moment (one menu replacing another, e.g. the channel menu opening Assign EPG) takes it over, so the
     * highlight stays in the new panel and goes back to the original opener only when that one closes.
     */
    var handoff: FocusRequester? = null
}

/**
 * Put inside a side panel or menu: remembers the item that opened it, and gives the highlight back to that
 * item when the panel closes (so Back lands on the ⚙ or the row you opened it from, not somewhere else).
 * A panel that replaces this one straight away keeps the highlight instead (see [MuiFocusMemory.handoff]).
 */
@Composable
internal fun MuiReturnFocusOnClose() {
    val opener = remember { arrayOf(MuiFocusMemory.last) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        // Opened in place of a panel that just closed: its opener becomes ours, and it won't take the highlight back.
        MuiFocusMemory.handoff?.let { opener[0] = it; MuiFocusMemory.handoff = null }
        onDispose {
            val r = opener[0] ?: return@onDispose
            MuiFocusMemory.handoff = r
            val h = android.os.Handler(android.os.Looper.getMainLooper())
            h.post {
                // Another panel took it over: the highlight stays there.
                if (MuiFocusMemory.handoff !== r) return@post
                MuiFocusMemory.handoff = null
                runCatching { r.requestFocus() }
                // Twice: the screen underneath may still be laying out the first time.
                h.postDelayed({ if (MuiFocusMemory.last !== r) runCatching { r.requestFocus() } }, 90L)
            }
        }
    }
}

/**
 * A side panel or menu owns the remote while it is open. Back closes it (caught before the app's own Back
 * handlers, which could open the main menu instead), and Left / Right only move between the things inside it:
 * they never reach the navigation menu.
 */
@Composable
internal fun Modifier.muiOwnsRemote(onClose: () -> Unit): Modifier {
    val close by rememberUpdatedState(onClose)
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val backDown = remember { booleanArrayOf(false) }
    return this
        .onPreviewKeyEvent { e ->
            if (e.key != Key.Back && e.key != Key.Escape) return@onPreviewKeyEvent false
            when (e.type) {
                KeyEventType.KeyDown -> backDown[0] = true
                KeyEventType.KeyUp -> if (backDown[0]) { backDown[0] = false; close() }
                else -> Unit
            }
            true
        }
        .onKeyEvent { e ->
            val left = e.key == Key.DirectionLeft
            if (!left && e.key != Key.DirectionRight) return@onKeyEvent false
            if (e.type == KeyEventType.KeyDown) {
                focus.moveFocus(if (left) androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right)
            }
            true
        }
}

/**
 * For every list, row and grid of the new look: coming back into it (from a tab, a button, a panel or another
 * list) lands on the item you were last on; the first time, on [fallback] (the playing channel, the current tab,
 * the picked option) when it is given.
 */
internal fun Modifier.muiRememberFocus(fallback: FocusRequester? = null): Modifier =
    this.focusRestorer(fallback ?: FocusRequester.Default)

/**
 * Back on a menu page works like Home: the first Back takes the highlight to the first card of the row it is
 * in, the next one opens the side menu (and Back from the menu goes to Home). Rows of cards mark themselves
 * with [muiBackRow]; the page's Back calls [rememberMuiRowBack] first and opens the menu when it returns false.
 */
internal object MuiRowBack {
    private var row: Any? = null
    private var home: androidx.compose.runtime.State<(() -> Boolean)?>? = null

    internal fun focused(token: Any, start: androidx.compose.runtime.State<(() -> Boolean)?>) { row = token; home = start }
    internal fun left(token: Any) { if (row === token) { row = null; home = null } }

    /** True when the highlight was moved (or is on its way) to the row's first card; false when it is already there. */
    internal fun toRowStart(
        focus: androidx.compose.ui.focus.FocusManager,
        scope: kotlinx.coroutines.CoroutineScope,
        rtl: Boolean,
    ): Boolean {
        val token = row ?: return false
        home?.value?.let { return it() }
        val toward = if (rtl) androidx.compose.ui.focus.FocusDirection.Right else androidx.compose.ui.focus.FocusDirection.Left
        val away = if (rtl) androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right
        // One step: false at the first card (nothing there, or the step left the row and was undone).
        fun step(): Boolean {
            if (!focus.moveFocus(toward)) return false
            if (row !== token) { focus.moveFocus(away); return false }
            return true
        }
        if (!step()) return false
        scope.launch {
            var misses = 0
            repeat(500) {
                if (row !== token) return@launch
                if (step()) misses = 0
                else {
                    // Cards further back may not be laid out yet: give the row a frame, then try once more.
                    if (++misses > 2) return@launch
                    androidx.compose.runtime.withFrameNanos { }
                }
            }
        }
        return true
    }
}

/**
 * Marks a row of cards for [MuiRowBack]. [start], when given, takes the highlight to the row's own starting
 * card instead of the first one (My Sports rows open on the game on now) and returns false when it's already there.
 */
internal fun Modifier.muiBackRow(start: (() -> Boolean)? = null): Modifier = this.composed {
    val token = remember { Any() }
    val startState = rememberUpdatedState(start)
    androidx.compose.runtime.DisposableEffect(token) { onDispose { MuiRowBack.left(token) } }
    this.onFocusChanged { if (it.hasFocus) MuiRowBack.focused(token, startState) else MuiRowBack.left(token) }
}

/** The page's first Back step: see [MuiRowBack]. */
@Composable
internal fun rememberMuiRowBack(): () -> Boolean {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    return remember(focus, scope, rtl) { { MuiRowBack.toRowStart(focus, scope, rtl) } }
}

internal fun Modifier.muiTrapSideKeys(): Modifier = this.onKeyEvent { e ->
    e.key == Key.DirectionLeft || e.key == Key.DirectionRight
}

/**
 * Tells a fresh key press from the repeats of a key that is being held, using only what Compose's
 * KeyEvent offers (the key and its type). A KeyDown for the key that is already down, arriving
 * within [WINDOW_MS] of the previous one, is a repeat; a KeyUp clears it. The time window keeps a
 * KeyUp that went to another view from turning the next real press into a "repeat".
 */
internal class MuiKeyRepeat {
    private var downKey: Key? = null
    private var lastDownAt = 0L

    /** Call for every KeyDown. True when this one is a repeat of the held key. */
    fun isRepeat(key: Key): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        val repeat = downKey == key && now - lastDownAt < WINDOW_MS
        downKey = key
        lastDownAt = now
        return repeat
    }

    /** Call for every KeyUp. */
    fun up(key: Key) {
        if (downKey == key) downKey = null
    }

    private companion object {
        // Android waits about 500 ms before the first repeat, then repeats every ~50 ms.
        const val WINDOW_MS = 700L
    }
}

/**
 * Left/Right that would run past the edge of a screen. A press opens the navigation menu (as it
 * always did), but a key that is merely held down no longer does: the repeat that arrives after the
 * focus has reached the first card is swallowed, so holding Left never flings you into the menu.
 */
@Composable
internal fun Modifier.muiHoldLeftStopsAtEdge(): Modifier {
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    val rep = remember { MuiKeyRepeat() }
    return this.onKeyEvent { e ->
        val left = e.key == Key.DirectionLeft
        val right = e.key == Key.DirectionRight
        if (!left && !right) return@onKeyEvent false
        when (e.type) {
            KeyEventType.KeyUp -> { rep.up(e.key); false }
            KeyEventType.KeyDown -> if (rep.isRepeat(e.key)) {
                fm.moveFocus(if (left) androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right)
                true
            } else false
            else -> false
        }
    }
}

/** The two lines of a name that wraps after [firstLineEnd] characters. */
internal fun splitName(name: String, firstLineEnd: Int): Pair<String, String> {
    val at = firstLineEnd.coerceIn(0, name.length)
    return name.substring(0, at).trimEnd() to name.substring(at).trimStart()
}

/**
 * A channel name on up to two lines. One too long for both keeps its end: the first line wraps as
 * usual and the second is cut at its start, so "… LEAGUE 1" and "… LEAGUE 2" stay apart.
 */
@Composable
internal fun MuiTwoLineName(
    name: String,
    /** The column's width, so a new one measures the name again. */
    width: androidx.compose.ui.unit.Dp,
    size: Int,
    color: Color = Mui.Text,
    modifier: Modifier = Modifier,
) {
    var firstLineEnd by remember(name, width, size) { mutableStateOf<Int?>(null) }
    val end = firstLineEnd
    if (end == null) {
        Text(
            text = name, modifier = modifier, color = color, fontSize = size.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (it.lineCount == 2 && it.isLineEllipsized(1)) firstLineEnd = it.getLineEnd(0) },
        )
    } else {
        val (first, rest) = splitName(name, end)
        androidx.compose.foundation.layout.Column(modifier) {
            Text(first, color = color, fontSize = size.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
            Text(rest, color = color, fontSize = size.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.StartEllipsis)
        }
    }
}

@Composable
internal fun MuiText(
    text: String,
    modifier: Modifier = Modifier,
    size: Int = 14,
    color: Color = Mui.Text,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = 1,
    align: androidx.compose.ui.text.style.TextAlign? = null,
    /** Real bold. Off for everything except the selected pill, section headings and match titles. [weight] is kept for callers and does not change the look. */
    strong: Boolean = false,
    /** A single line too long for its room slides along once, as the classic guide does. Only for the focused item. */
    marquee: Boolean = false,
    /** A single line too long for its room is cut in the middle, so "… 1" and "… 2" stay apart. */
    keepEnd: Boolean = false,
) {
    val slide = marquee && maxLines == 1
    val middle = keepEnd && maxLines == 1 && !slide
    // A different text starts a fresh pass even if it measures to the same width.
    androidx.compose.runtime.key(if (slide) text else null) {
        Text(
            text = text,
            modifier = if (slide) modifier.basicMarquee(iterations = 1, initialDelayMillis = 1_200) else modifier,
            color = color,
            fontSize = size.sp,
            fontFamily = if (strong) com.nuvio.tv.ui.theme.MuiStrongFamily else null,
            fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal,
            maxLines = maxLines,
            textAlign = align,
            softWrap = !slide && !middle,
            overflow = if (slide) TextOverflow.Clip else if (middle) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
        )
    }
}

/**
 * A long press opens a menu while OK is still held. The held key keeps repeating into the menu and
 * its release arrives there too, which used to click the menu's first button. After a long press
 * fires, every OK down that is a repeat of that same hold, and the release, are swallowed; the
 * next fresh press (a gap longer than a key-repeat interval) works normally.
 */
internal object MuiOkGuard {
    private var awaitingRelease = false
    private var lastDownAt = 0L

    fun longFired() { awaitingRelease = true; lastDownAt = android.os.SystemClock.uptimeMillis() }

    /** True when this OK key-down belongs to the hold that opened a menu and must be ignored. */
    fun swallowDown(): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        val gap = now - lastDownAt
        lastDownAt = now
        if (!awaitingRelease) return false
        if (gap > 700L) { awaitingRelease = false; return false }
        return true
    }

    /** True when this OK release ends that hold and must not click anything. */
    fun swallowUp(): Boolean {
        if (!awaitingRelease) return false
        awaitingRelease = false
        return true
    }
}

private class PressState {
    var down = false
    var fired = false
    var job: Job? = null
}

private fun growRound(r: androidx.compose.ui.geometry.RoundRect, by: Float): androidx.compose.ui.geometry.RoundRect {
    fun g(c: androidx.compose.ui.geometry.CornerRadius) = androidx.compose.ui.geometry.CornerRadius(c.x + by, c.y + by)
    return androidx.compose.ui.geometry.RoundRect(r.left - by, r.top - by, r.right + by, r.bottom + by, g(r.topLeftCornerRadius), g(r.topRightCornerRadius), g(r.bottomRightCornerRadius), g(r.bottomLeftCornerRadius))
}

/** The box's own outline pushed outwards by [by] px, corner radii growing with it so the curves stay concentric. */
private fun outsideOutline(shape: Shape, size: Size, dir: androidx.compose.ui.unit.LayoutDirection, d: androidx.compose.ui.unit.Density, by: Float): androidx.compose.ui.graphics.Outline =
    when (val o = shape.createOutline(size, dir, d)) {
        is androidx.compose.ui.graphics.Outline.Rounded -> androidx.compose.ui.graphics.Outline.Rounded(growRound(o.roundRect, by))
        is androidx.compose.ui.graphics.Outline.Rectangle -> androidx.compose.ui.graphics.Outline.Rounded(androidx.compose.ui.geometry.RoundRect(o.rect.inflate(by), androidx.compose.ui.geometry.CornerRadius(by)))
        else -> o
    }

/** Corners of the tiles in tightly packed lists (the guide, the Channels tab). Pop-ups and cards with room around them stay rounder. */
internal val MuiListTileCorner = 10.dp
internal val MuiListTileShape = RoundedCornerShape(MuiListTileCorner)

/**
 * One focusable thing: draws a focus ring, grows a little when focused (Motion "smooth"), and
 * gives OK a short press ([onClick]) and a long press ([onLong]). The click fires when OK is
 * released, so the key-up never reaches whatever opened under it.
 */
@Composable
internal fun MuiFocusBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    scale: Float = 1.04f,
    ring: Boolean = true,
    requester: FocusRequester? = null,
    onFocusChange: (Boolean) -> Unit = {},
    onLong: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    fill: Color? = null,
    /** A soft glow in the accent colour around the box while it is focused (cards). */
    glow: Boolean = false,
    /**
     * A dark gap between the box's edge and its focus ring, so a ring in the same colour as the box (a team card in the
     * accent colour, the selected pill) never blends into it. Cards: 1 dp. The selected pill passes 2 dp. Null: 1 dp on
     * a glow card, none otherwise.
     */
    ringGap: Dp? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val drag = if (glow) LocalSportsLanding.current?.dragging else null
    val gap = ringGap ?: if (glow) 1.dp else 0.dp
    var focused by remember { mutableStateOf(false) }
    val view = androidx.compose.ui.platform.LocalView.current
    // The fill and the cursor bar are drawn from the same state in the same frame, so they can never disagree.
    val fillAlpha = if (focused) 1f else 0f
    // The focus ring, stroke and glow follow the accent colour of Settings > Appearance (read through Mui, like the pills).
    val ringColor = Mui.accent
    // Guide cells opt out of scaling. They don't need an animation or a graphics layer per cell.
    val zoom = if (scale == 1f) Modifier else {
        val s by animateFloatAsState(if (focused && ModernPrefs.scaleOn) scale else 1f,
            tween(80, easing = androidx.compose.animation.core.LinearOutSlowInEasing), label = "muiFocus")
        Modifier.graphicsLayer { scaleX = s; scaleY = s }
    }
    val scope = rememberCoroutineScope()
    val press = remember { PressState() }
    val rep = remember { MuiKeyRepeat() }
    val click by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLong)
    val focusChange by rememberUpdatedState(onFocusChange)
    // Every box can be found again: a side panel or menu that opens from it sends the highlight back here
    // when it closes (MuiFocusMemory).
    val own = requester ?: remember { FocusRequester() }
    Box(
        modifier = modifier
            // The focused item is raised above its neighbours, so a neighbour never paints over its ring.
            .zIndex(if (focused) 1f else 0f)
            .then(zoom)
            .focusRequester(own)
            .onFocusChanged {
                if (focused != it.isFocused) {
                    focused = it.isFocused
                    if (it.isFocused) MuiFocusMemory.last = own
                    if (it.isFocused) MuiSound.take()?.let { fx -> view.playSoundEffect(fx) }
                    focusChange(it.isFocused)
                }
            }
            .drawBehind {
                if (fill != null && fillAlpha > 0f) {
                    drawOutline(shape.createOutline(size, layoutDirection, this), fill, alpha = fillAlpha)
                }
                if (focused && glow && drag?.value != true) {
                    // A soft white glow just outside the crisp stroke: concentric rings (same corner radius, growing),
                    // fading outwards. Only on the focused card.
                    val w = 3.dp.toPx() + gap.toPx()
                    for (i in 1..6) {
                        drawOutline(outsideOutline(shape, size, layoutDirection, this, w + i * 2.6.dp.toPx()), ringColor.copy(alpha = 0.115f * (1f - (i - 1) / 6f)), style = Stroke(2.8.dp.toPx()))
                    }
                }
            }
            .drawWithContent {
                drawContent()
                // The ring sits ON the outside edge of the box: its inner edge is the box edge and its corners are
                // concentric with the box's own (never inset into the pill, never a different radius). In the accent colour. Raised above neighbours by the zIndex above.
                if (focused && ring && drag?.value != true) {
                    val w = if (glow) 2.5.dp.toPx() else 2.5.dp.toPx()
                    val g = gap.toPx()
                    // The dark gap first (#0D0D0D, the page colour), then the accent ring outside it.
                    if (g > 0f) drawOutline(outsideOutline(shape, size, layoutDirection, this, g / 2f), Color(0xFF0D0D0D), style = Stroke(g))
                    drawOutline(outsideOutline(shape, size, layoutDirection, this, g + w / 2f), ringColor, style = Stroke(w))
                }
            }
            .onKeyEvent { e ->
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (!ok || (click == null && long == null)) return@onKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> {
                        if (MuiOkGuard.swallowDown()) return@onKeyEvent true
                        if (!rep.isRepeat(e.key)) {
                            press.down = true
                            press.fired = false
                            press.job?.cancel()
                            if (long != null) {
                                press.job = scope.launch {
                                    delay(Mui.LONG_PRESS_MS)
                                    if (press.down && !press.fired) {
                                        press.fired = true
                                        MuiOkGuard.longFired()
                                        long?.invoke()
                                    }
                                }
                            }
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        rep.up(e.key)
                        val was = press.down
                        press.down = false
                        press.job?.cancel()
                        if (MuiOkGuard.swallowUp()) return@onKeyEvent true
                        if (was && !press.fired) click?.invoke()
                        was
                    }
                    else -> false
                }
            }
            .semantics(mergeDescendants = onClick != null || onLong != null) {
                if (onClick != null || onLong != null) role = Role.Button
                if (onClick != null) accessibilityClick { click?.invoke(); true }
                if (onLong != null) accessibilityLongClick { long?.invoke(); true }
            }
            .focusable(),
    ) { content(focused) }
}

/** A rounded button / tab: white when selected (like the design), a dark pill otherwise, with an optional icon. */
@Composable
internal fun MuiPill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    requester: FocusRequester? = null,
    icon: String? = null,
    vector: ImageVector? = null,
    onFocusChange: (Boolean) -> Unit = {},
    onLong: (() -> Unit)? = null,
    onClick: () -> Unit,
    height: Dp = 50.dp,
    off: Color = Mui.Card,
    /** The text and icon colour while the pill is off (not selected). Null: the normal text colour. */
    offFg: Color? = null,
    /** The fill while the pill is focused (not selected). Null: the off fill, with only the focus ring. */
    focusBg: Color? = null,
    /** The name's text size. */
    size: Int = 17,
) {
    MuiFocusBox(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        scale = 1.04f,
        requester = requester,
        onFocusChange = onFocusChange,
        onLong = onLong,
        onClick = onClick,
        // On the selected (accent) pill a 2 dp dark gap keeps the accent focus ring from disappearing into the fill.
        ringGap = if (selected) 2.dp else 0.dp,
    ) { focused ->
        val bg = when {
            selected -> Mui.accent
            focused && focusBg != null -> focusBg
            else -> off
        }
        val fg = when {
            selected -> Mui.onAccent
            focused && focusBg != null -> Mui.onAccent
            offFg != null -> offFg
            else -> Mui.Text
        }
        Row(
            Modifier.height(height).clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (vector != null) {
                Icon(vector, null, tint = fg, modifier = Modifier.size(17.dp))
                Spacer(Modifier.size(10.dp))
            } else if (icon != null) {
                MuiText(icon, size = 15)
                Spacer(Modifier.size(10.dp))
            }
            MuiText(text, size = size, strong = selected, color = fg)
        }
    }
}

/** A round icon-only button (the design's back / replay buttons). */
@Composable
internal fun MuiRoundButton(
    vector: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 50.dp,
    onClick: () -> Unit,
) {
    MuiFocusBox(modifier = modifier, shape = CircleShape, scale = 1f, onClick = onClick) { _ ->
        Box(Modifier.size(size).clip(CircleShape).background(Mui.Card), contentAlignment = Alignment.Center) {
            Icon(vector, label, tint = Mui.Text, modifier = Modifier.size(size * 0.42f))
        }
    }
}

/**
 * A channel logo on a square grey tile (so any logo reads on black). With no logo, or one that
 * will not load, the tile shows the channel's initials (or a TV when there is no name either).
 */
@Composable
internal fun MuiLogo(url: String?, height: Dp, modifier: Modifier = Modifier, wide: Float = 1f, name: String? = null) {
    var failed by remember(url) { mutableStateOf(false) }
    val ok = !url.isNullOrBlank() && !failed && !com.nuvio.tv.livetv.ui.DeadLogos.isDead(url)
    val isWide = wide > 1f
    Box(
        // wide > 1: a wider slot, so wide logos (most channel logos) fill it instead of shrinking into a square.
        modifier.size(width = height * wide.coerceAtLeast(1f), height = height), // no box behind it: logos of every colour read straight on the dark panel
        contentAlignment = Alignment.Center,
    ) {
        if (ok) {
            val ctx = LocalContext.current
            // One fixed small size, so the same decoded bitmap is shared by the list, the guide, the bars
            // and the prefetch below (cheap on memory, and a cache hit instead of a second download).
            // Wide slots load a wider copy so a wide logo stays sharp at its bigger size.
            val request = remember(url, isWide) { logoRequest(ctx, url!!, isWide) }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(height * (if (isWide) 0.06f else 0.1f)),
                onError = {
                    failed = true
                    com.nuvio.tv.livetv.ui.DeadLogos.failed(url!!, it.result.throwable)
                },
            )
        } else {
            val letters = name?.let { logoInitials(it) }.orEmpty()
            if (letters.isNotEmpty()) {
                Text(letters, color = Mui.Dim, fontWeight = FontWeight.Bold, fontSize = (height.value * 0.34f).sp, maxLines = 1)
            } else {
                Icon(Icons.Filled.Tv, null, tint = Mui.Dim, modifier = Modifier.size(height * 0.5f))
            }
        }
    }
}

private fun logoRequest(ctx: android.content.Context, url: String, wide: Boolean = false) =
    coil3.request.ImageRequest.Builder(ctx).data(url).size(width = if (wide) 256 else 128, height = 128).build()

/**
 * Loads the logos just below the visible rows ahead of time: a few at a time, only after the list
 * has stopped moving for a moment, and never more than [limit], so a weak TV is not flooded.
 */
@Composable
internal fun PrefetchLogos(state: androidx.compose.foundation.lazy.LazyListState, urls: List<String?>, ahead: Int = 40, limit: Int = 40) {
    val ctx = LocalContext.current
    val list by rememberUpdatedState(urls)
    androidx.compose.runtime.LaunchedEffect(state) {
        // Starts again when the list scrolls OR when another category's channels arrive (the position can stay at 0).
        androidx.compose.runtime.snapshotFlow { Triple(state.firstVisibleItemIndex, list.size, list.firstOrNull()) }.collectLatest { (first, _, _) ->
            delay(60)
            val all = list
            // Rows just above too (going back up), and a screenful and more below.
            val from = (first - 4).coerceAtLeast(0)
            val to = (first + ahead).coerceAtMost(all.size)
            var n = 0
            for (i in from until to) {
                val u = all[i]
                if (u.isNullOrBlank() || com.nuvio.tv.livetv.ui.DeadLogos.isDead(u)) continue
                ctx.imageLoader.enqueue(logoRequest(ctx, u))
                if (++n >= limit) break
            }
        }
    }
}

/** "USA Paramount TV" -> "PT": up to two letters from the words that are not country or quality tags. */
private fun logoInitials(name: String): String {
    val skip = setOf("USA", "US", "UK", "FR", "HD", "FHD", "UHD", "SD", "4K", "TV", "EAST", "WEST", "LHD")
    val words = name.replace(Regex("^[\\[|(]?[A-Za-z]{2,3}[\\]|)]\\s*"), "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
    val real = words.filter { it.uppercase() !in skip && !it.all { c -> c.isDigit() } }.ifEmpty { words }
    return real.take(2).joinToString("") { it.take(1) }.uppercase()
}

@Composable
internal fun MuiLiveTag(modifier: Modifier = Modifier, text: String = stringResource(R.string.home_hero_live), dot: Boolean = false, solid: Boolean = false, pill: Boolean = false) {
    if (pill) {
        // The match card's tag (the design spec): a small pill, black at 68%, red text, top left.
        Box(modifier.clip(RoundedCornerShape(50)).background(Color(0xAD000000)).padding(horizontal = 9.dp, vertical = 2.dp)) {
            MuiText(text, size = 12, weight = FontWeight.Black, color = Color(0xFFE0262D))
        }
        return
    }
    Row(
        modifier.clip(RoundedCornerShape(6.dp)).background(if (solid) Color(0xCC000000) else Mui.LiveBg).padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(Mui.Live))
            Spacer(Modifier.size(6.dp))
        }
        MuiText(text, size = 14, weight = FontWeight.Bold, color = Mui.Live)
    }
}

/** The small grey NEXT chip. */
@Composable
internal fun MuiNextTag(modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(Mui.Raised).padding(horizontal = 9.dp, vertical = 3.dp)) {
        MuiText(stringResource(R.string.home_hero_next), size = 13, weight = FontWeight.Bold, color = Mui.Dim)
    }
}

/** A thin progress bar. */
@Composable
internal fun MuiProgress(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp, color: Color = Mui.accent) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(Mui.Track, size = size, cornerRadius = r)
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(color, size = Size(w, size.height), cornerRadius = r)
    }
}

// ------------------------------------------------------------------ flags

private val flagBitmaps = android.util.LruCache<String, ImageBitmap>(300)

/** A round country flag (the bundled 56 px circle flag, decoded once and kept). */
@Composable
internal fun MuiFlag(code: String, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    // Keyed: a row that turns to another country starts over instead of keeping the flag it had.
    val bitmap by androidx.compose.runtime.key(code) {
        produceState<ImageBitmap?>(flagBitmaps.get(code), code) {
            if (value == null) {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching { context.assets.open("flags/$code.png").use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
                }
                if (loaded != null) {
                    flagBitmaps.put(code, loaded)
                    value = loaded
                }
            }
        }
    }
    val shown = bitmap
    if (shown != null) Image(shown, null, modifier.size(size).clip(CircleShape)) else Spacer(modifier.size(size))
}

/** A small globe for International / World / 4K / Sports categories that name no country. */
@Composable
internal fun MuiGlobe(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension / 2f
        val w = r * 0.12f
        drawCircle(Mui.Raised, r)
        drawCircle(Mui.Dim, r - w / 2f, style = Stroke(w))
        drawLine(Mui.Dim, Offset(c.x - r, c.y), Offset(c.x + r, c.y), w * 0.7f)
        drawOval(Mui.Dim, Offset(c.x - r * 0.45f, c.y - r), Size(r * 0.9f, r * 2f), style = Stroke(w * 0.7f))
    }
}

/** The flag (or globe) for a category or channel title, or nothing when it names no country. */
@Composable
internal fun MuiFlagFor(title: String, size: Dp, modifier: Modifier = Modifier) {
    if (!ModernPrefs.flags) return
    when (val f = MuiFlags.detect(title)) {
        null -> Unit
        MuiFlags.GLOBE -> MuiGlobe(size, modifier)
        else -> MuiFlag(f, size, modifier)
    }
}

// ------------------------------------------------------------------ scrolling

/**
 * Moving the focus scrolls lists with a short glide (Motion smooth / light) or a jump (Motion
 * off), and leaves a peek of what is next: after scrolling down the next row still shows at the
 * bottom, and a row of cards shows the start of the next card at the right edge, so you can tell
 * there is more to scroll to. Used by the Sports page.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
@Composable
internal fun MuiScrollSpec(content: @Composable () -> Unit) {
    val peek = with(LocalDensity.current) { 64.dp.toPx() }
    val jump = LocalCardsJump.current
    val spec = remember(peek, jump) {
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float>
                get() = muiScrollSpec(jump)

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val end = offset + size
                val margin = minOf(peek, (containerSize - size).coerceAtLeast(0f) / 2f)
                return when {
                    offset >= margin && end <= containerSize - margin -> 0f
                    offset < margin && end > containerSize - margin -> 0f
                    offset < margin -> offset - margin
                    else -> end - (containerSize - margin)
                }
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * Rows of cards that scroll like the rows on Nuvio's Home: the highlighted card stays in the first
 * place, [start] from the row's left edge (the row's own start padding), and the row slides under it.
 * Near the end of a row, where the last cards can't reach the first place, the row simply stops.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
@Composable
internal fun MuiRowScroll(start: Dp = 28.dp, content: @Composable () -> Unit) {
    val startPx = with(LocalDensity.current) { start.toPx() }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val jump = LocalCardsJump.current
    val spec = remember(startPx, rtl, jump) {
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float>
                get() = muiScrollSpec(jump)

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val d = if (rtl) (offset + size) - (containerSize - startPx) else offset - startPx
                // Ignore sub-pixel differences so a card already in place never starts a glide.
                return if (kotlin.math.abs(d) < 1f) 0f else d
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * The glide used whenever the cursor moves a list. A short LINEAR tween: when a key is held, every
 * repeat starts a new glide, and ease-in/ease-out curves (or the default spring) stop and start again
 * at every row, which is what made scrolling stutter. Linear glides join up into one steady motion.
 * With Motion "Off", or where the page asks for a [jump], there is no glide at all.
 */
internal fun muiScrollSpec(jump: Boolean = false): AnimationSpec<Float> =
    if (ModernPrefs.animationsOn && !jump) tween(durationMillis = 110, easing = androidx.compose.animation.core.LinearEasing) else snap()

/** True on a page whose cards move in one step instead of sliding (Sports settings, Jump Between Cards). */
internal val LocalCardsJump = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Lists that keep the row you are on in the middle of the viewing area (channels and categories):
 * the cursor moves, the list glides the other way by exactly the same distance. Near the ends of a
 * list, where the row cannot be centred, the list simply stops.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
@Composable
internal fun MuiCenterScroll(snapRow: androidx.compose.ui.unit.Dp? = null, content: @Composable () -> Unit) {
    // With [snapRow] (the height of one row, the list's height a whole number of rows) the row you are on is centred
    // to the nearest whole row, so the rows at the top and bottom are never cut off.
    val snapPx = snapRow?.let { with(LocalDensity.current) { it.toPx() } }
    val spec = remember(snapPx) {
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float>
                get() = muiScrollSpec()

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                var target = (containerSize - size) / 2f
                if (snapPx != null && snapPx > 0f) target = kotlin.math.floor(target / snapPx) * snapPx
                val d = offset - target
                // Ignore sub-pixel differences so a row that is already centred never starts a glide.
                return if (kotlin.math.abs(d) < 1f) 0f else d
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}


/** The one length of every list's edge fade, and the shorter one of rows of small buttons: shares of the screen's width. */
private const val FADE_SHARE = 20f / 1280f
private const val SMALL_FADE_SHARE = 12f / 1280f

/**
 * How long the edge fades of the new look are, in pixels: the same narrow strip on every page and at every Interface
 * size (it is taken from the screen, not from the page's own scale), so it stays small in inches on very big TVs.
 * [small]: rows of small buttons (sports, dates, leagues), where the full strip would cover too much of a button.
 */
@Composable
internal fun muiFadePx(small: Boolean = false): Float =
    androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics.widthPixels * (if (small) SMALL_FADE_SHARE else FADE_SHARE)

/** [muiFadePx] in the page's own dp. */
@Composable
internal fun muiFade(small: Boolean = false): Dp {
    val px = muiFadePx(small)
    return with(LocalDensity.current) { px.toDp() }
}

/** How much of the row cut off by the list's bottom edge is showing, in pixels; 0 when the last row is whole. */
internal fun androidx.compose.foundation.lazy.LazyListState.cutOffRowPx(): Int {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return 0
    return if (last.offset + last.size > info.viewportEndOffset) (info.viewportEndOffset - last.offset).coerceAtLeast(0) else 0
}

/**
 * Fades the content to transparent over [height] at the bottom, so a list running past the bottom of the
 * screen dissolves instead of being cut off. 0 means no fade. [beyond]: how much of the list lies past the edge of the
 * screen (its glow room); the fade ends at the edge itself. (One off-screen layer.)
 */
internal fun Modifier.muiBottomFade(height: androidx.compose.ui.unit.Dp, beyond: androidx.compose.ui.unit.Dp = 0.dp): Modifier =
    if (height <= 0.dp) this
    else this
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val past = beyond.toPx()
            val h = (height.toPx() + past).coerceAtMost(size.height / 2f)
            if (h <= past) return@drawWithContent
            drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - h, endY = size.height - past),
                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }

/**
 * Fades the content to transparent over the first [start] and the last [end] of its width, so a row that
 * runs past an edge dissolves instead of being cut off. A length of 0 means no fade on that side.
 * (One small off-screen layer, used on short rows only.)
 */
internal fun Modifier.muiEdgeFade(start: androidx.compose.ui.unit.Dp, end: androidx.compose.ui.unit.Dp): Modifier =
    if (start <= 0.dp && end <= 0.dp) this
    else this
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val w = size.width
            if (w <= 0f) return@drawWithContent
            // Rows start on the right in Arabic and Hebrew.
            val turned = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
            val s = (if (turned) end else start).toPx().coerceAtMost(w / 2f)
            val e = (if (turned) start else end).toPx().coerceAtMost(w / 2f)
            if (s > 0f) {
                drawRect(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = s),
                    size = androidx.compose.ui.geometry.Size(s, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            }
            if (e > 0f) {
                drawRect(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = w - e, endX = w),
                    topLeft = androidx.compose.ui.geometry.Offset(w - e, 0f), size = androidx.compose.ui.geometry.Size(e, size.height),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            }
        }

/**
 * A round top-bar button (Sports board): an icon, and its name beside it while it is highlighted. Used on every new-look top bar.
 * [showName]: always show the name (top-bar tabs: the picked tab keeps its name, the others stay round).
 * [badge]: a small count on the round icon while the name is hidden (Recordings' Scheduled / Series).
 */
@Composable
internal fun MuiTopRound(
    vector: ImageVector,
    label: String,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    requester: FocusRequester? = null,
    showName: Boolean = false,
    badge: String? = null,
    onFocusChange: (Boolean) -> Unit = {},
    onLong: (() -> Unit)? = null,
    /** The fill while not selected (on a panel in the card colour: [Mui.Raised]). */
    off: Color = Mui.Card,
    onClick: () -> Unit,
) {
    MuiFocusBox(
        modifier, shape = RoundedCornerShape(50), scale = 1f, requester = requester, onFocusChange = onFocusChange,
        onLong = onLong, onClick = onClick, ringGap = if (selected) 2.dp else 0.dp,
    ) { focused ->
        val fg = if (selected) Mui.onAccent else Mui.Text
        val named = focused || showName
        Box {
            Row(
                Modifier.height(MuiTopBarHeight).widthIn(min = MuiTopBarHeight).clip(RoundedCornerShape(50)).background(if (selected) Mui.accent else off)
                    .padding(horizontal = if (named) 14.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                Icon(vector, label.takeUnless { named }, tint = fg, modifier = Modifier.size(20.dp))
                if (named) { Spacer(Modifier.width(8.dp)); MuiText(label, size = 16, color = fg) }
            }
            if (!named && badge != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).heightIn(min = 16.dp).widthIn(min = 16.dp).clip(RoundedCornerShape(50))
                        .background(Mui.accent).padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) { MuiText(badge, size = 10, color = Mui.onAccent, strong = true) }
            }
        }
    }
}


/**
 * A round action button like overlay mode's (Watch, Record, From the start…): just its icon until the remote lands on
 * it, then it widens to show its name too. [tint]: the icon's colour (Record's red); null follows the text colour.
 */
@Composable
internal fun MuiActionRound(
    vector: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    requester: FocusRequester? = null,
    tint: Color? = null,
    size: Dp = 40.dp,
    /** On (Recording set, Following…): filled with the theme colour, like a selected pill. */
    selected: Boolean = false,
    onLong: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    MuiFocusBox(
        modifier, shape = RoundedCornerShape(50), scale = 1f, requester = requester, onLong = onLong, onClick = onClick,
        ringGap = if (selected) 2.dp else 0.dp,
    ) { focused ->
        val fg = if (selected) Mui.onAccent else Mui.Text
        Row(
            Modifier.height(size).widthIn(min = size).clip(RoundedCornerShape(50))
                .background(if (selected) Mui.accent else if (focused) Mui.Raised else Mui.Card)
                .padding(horizontal = if (focused) 16.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Icon(vector, label.takeUnless { focused }, tint = if (selected) fg else tint ?: fg, modifier = Modifier.size(18.dp))
            if (focused) { Spacer(Modifier.width(8.dp)); MuiText(label, size = 15, strong = true, color = fg) }
        }
    }
}

/** How much room a list leaves around its items for the focus outline and glow drawn outside them. */
internal val MuiGlowRoom = 12.dp

/**
 * For the new look's lists, rows and grids: the list is laid out [room] bigger on every side (and placed back by the
 * same amount), so the outline and glow drawn outside a focused item are not cut off where the list clips. Use it
 * with [muiGlowPadding], which pads the items back to where they were.
 */
internal fun Modifier.muiGlowRoom(room: Dp = MuiGlowRoom): Modifier = layout { measurable, c ->
    val r = room.roundToPx()
    val p = measurable.measure(
        c.copy(
            minWidth = if (c.minWidth > 0) c.minWidth + 2 * r else 0,
            maxWidth = if (c.hasBoundedWidth) c.maxWidth + 2 * r else c.maxWidth,
            minHeight = if (c.minHeight > 0) c.minHeight + 2 * r else 0,
            maxHeight = if (c.hasBoundedHeight) c.maxHeight + 2 * r else c.maxHeight,
        )
    )
    layout((p.width - 2 * r).coerceAtLeast(0), (p.height - 2 * r).coerceAtLeast(0)) { p.place(-r, -r) }
}

/** A list's content padding plus the room [muiGlowRoom] added on every side. */
internal fun muiGlowPadding(start: Dp = 0.dp, top: Dp = 0.dp, end: Dp = 0.dp, bottom: Dp = 0.dp, room: Dp = MuiGlowRoom) =
    androidx.compose.foundation.layout.PaddingValues(start = start + room, top = top + room, end = end + room, bottom = bottom + room)
