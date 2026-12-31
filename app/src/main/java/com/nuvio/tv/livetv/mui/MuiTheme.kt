package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.sports.SportsLeagueLogos
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.SoundEffectConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.sports.SportsLogoImage
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import com.nuvio.tv.livetv.data.ForkHttp
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.SportsImages
import com.nuvio.tv.livetv.sports.TeamColors
import com.nuvio.tv.livetv.sports.TeamInfo
import com.nuvio.tv.livetv.sports.leagueColor
import com.nuvio.tv.livetv.sports.teamColor
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/*
 * Pieces shared by the Modern screens: the theme hook (AMOLED / Super AMOLED / accent), the
 * focus-move sound, the animated "playing" bars, league colours and logo colours.
 */

/** Only the colours of [MuiTheme] (accent, AMOLED, the theme's background): for screens with a look of their own (Music, NuTube) whose highlights follow the accent. */
@Composable
internal fun MuiSyncColors() {
    val c = NuvioTheme.colors
    val black = Color.Black
    val amoled = c.Background == black
    val deep = amoled && c.BackgroundCard == black
    val accent = c.Secondary
    val onAccent = c.OnSecondary
    remember(amoled, deep, accent, onAccent) { Mui.sync(amoled, deep, accent, onAccent) }
    // Match theme: the Modern background that goes with the app's theme.
    val appTheme = com.nuvio.tv.ui.theme.LocalAppTheme.current
    remember(appTheme, c) {
        Mui.themeBackdrop = when (appTheme) {
            com.nuvio.tv.domain.model.AppTheme.ARCTIC_BLUE, com.nuvio.tv.domain.model.AppTheme.OCEAN -> "arctic"
            com.nuvio.tv.domain.model.AppTheme.ROSE_GOLD, com.nuvio.tv.domain.model.AppTheme.ROSE -> "rose"
            com.nuvio.tv.domain.model.AppTheme.EMERALD, com.nuvio.tv.domain.model.AppTheme.JADE -> "emerald"
            com.nuvio.tv.domain.model.AppTheme.GRAPHITE -> "graphite"
            com.nuvio.tv.domain.model.AppTheme.GOLD, com.nuvio.tv.domain.model.AppTheme.AMBER -> "copper"
            com.nuvio.tv.domain.model.AppTheme.VIOLET -> "original"
            com.nuvio.tv.domain.model.AppTheme.WHITE -> "auto"
            // Crimson, Custom: the theme's own colours, as the classic guide's Match theme does.
            else -> com.nuvio.tv.livetv.ui.GuideColors.backdrop("auto", c)
        }
    }
    // The launcher's sports cards use the same card colour, also when the app isn't open.
    val card = Mui.Card.toArgb()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(card) {
        withContext(Dispatchers.IO) { com.nuvio.tv.livetv.home.LiveTvLauncherRows.keepCardColor(ctx.applicationContext, card) }
    }
}

/**
 * Wraps a Modern screen so its colours follow the app's Appearance settings: AMOLED turns the
 * background pure black, Super AMOLED also darkens the cards, and the accent colour drives the
 * focus ring, selected pills, progress and icons. Reads the real app theme (not the legacy guide's).
 */
@Composable
internal fun MuiTheme(content: @Composable () -> Unit) {
    MuiSyncColors()
    // The app's own font (Settings > Appearance > Fonts): every Text in the redesigned screens and their
    // menus inherits it, instead of the platform default.
    val family = androidx.tv.material3.MaterialTheme.typography.bodyMedium.fontFamily
    androidx.compose.material3.ProvideTextStyle(
        androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(fontFamily = family)),
        content,
    )
}

// ------------------------------------------------------------------ sound

/** Remembers the last D-pad key so the focus that follows it can click in the right direction. */
internal object MuiSound {
    @Volatile private var code: Key? = null
    @Volatile private var at = 0L

    fun note(key: Key) {
        code = key
        at = System.currentTimeMillis()
    }

    /** The system click for the focus move that just happened, or null when no D-pad key caused it. */
    fun take(): Int? {
        if (System.currentTimeMillis() - at > 400L) return null
        at = 0L
        return when (code) {
            Key.DirectionUp -> SoundEffectConstants.NAVIGATION_UP
            Key.DirectionDown -> SoundEffectConstants.NAVIGATION_DOWN
            Key.DirectionLeft -> SoundEffectConstants.NAVIGATION_LEFT
            Key.DirectionRight -> SoundEffectConstants.NAVIGATION_RIGHT
            else -> null
        }
    }
}

/** Put on a screen's root: notes the D-pad keys that move the focus (it never consumes them). */
internal fun Modifier.muiKeySound(): Modifier = this.onPreviewKeyEvent { e ->
    if (e.type == KeyEventType.KeyDown) {
        val k = e.key
        if (k == Key.DirectionUp || k == Key.DirectionDown || k == Key.DirectionLeft || k == Key.DirectionRight) {
            MuiSound.note(k)
        }
    }
    false
}

// ------------------------------------------------------------------ playing bars

/**
 * Three rounded bars that move while a channel plays. They are driven by the frame clock and a sine
 * wave (not by the animation system), so they keep moving in every Motion setting, after coming back
 * from full screen, and when the system's animation scale is lowered. The clock is only read while
 * drawing, so a frame redraws this tiny canvas and recomposes nothing.
 */
@Composable
internal fun MuiPlayingBars(modifier: Modifier = Modifier, color: Color = Mui.Text, size: Dp = 24.dp) {
    var clock by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { clock = it }
    }
    Canvas(modifier.size(size)) {
        val t = clock / 1_000_000_000f
        val tau = (2.0 * Math.PI).toFloat()
        // Three periods that do not line up, so the bars never move in step.
        drawBars(
            color,
            0.62f + 0.38f * kotlin.math.sin(t * tau / 0.90f),
            0.58f + 0.42f * kotlin.math.sin(t * tau / 1.25f + 1.7f),
            0.60f + 0.40f * kotlin.math.sin(t * tau / 1.05f + 3.4f),
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBars(color: Color, a: Float, b: Float, c: Float) {
    val bw = size.width * 0.24f
    val gap = (size.width - bw * 3f) / 2f
    val hs = floatArrayOf(a, b, c)
    for (i in 0..2) {
        val h = size.height * hs[i]
        drawRoundRect(
            color, topLeft = Offset(i * (bw + gap), size.height - h), size = Size(bw, h),
            cornerRadius = CornerRadius(bw / 2f, bw / 2f),
        )
    }
}

/** Decode a bitmap downsampled so its longest side is near [targetLongest], so a large image never allocates a full-size bitmap first. */
/**
 * The body of an image answer, or null when it is bigger than [maxBytes]. A chunked answer has no length to check up
 * front ([okhttp3.ResponseBody.contentLength] is -1), so the read stops one byte past the limit instead of buffering
 * whatever the server sends.
 */
private fun readCapped(body: okhttp3.ResponseBody, maxBytes: Long): ByteArray? {
    if (body.contentLength() > maxBytes) return null
    val src = body.source()
    src.request(maxBytes + 1)
    if (src.buffer.size > maxBytes) return null
    return src.buffer.readByteArray()
}

private fun decodeSampled(bytes: ByteArray, targetLongest: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val longest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
    var sample = 1
    while (longest / sample > targetLongest) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

// ------------------------------------------------------------------ league marks and colours

/**
 * A league logo reduced to its symbol, as a white silhouette. League logos often come with a wordmark
 * (the symbol with the league's name written under or beside it) or as a solid coloured square; tinting
 * those white leaves the text, or a plain white block. This reads a small copy of the image, finds the
 * parts that belong to the symbol, drops separate words, and keeps only that, once per logo.
 */
internal object MuiMarks {
    /** Not a usable symbol (a filled block, or nothing): show the league's short name instead. */
    private val REJECT: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8)
    /** A badge that is a coloured shape of its own (a disc, a rounded square): shown as it is, in colour. */
    private val FILLED: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8)
    private val cache = android.util.LruCache<String, Bitmap>(120)
    /** A filled badge cut to its visible edges, so it can be centred and filled into a circle (Bundesliga). */
    private val crops = android.util.LruCache<String, Bitmap>(40)
    fun crop(url: String): Bitmap? = crops.get(url)

    /** The design shows the whole logo in white, its name written under the emblem included. */
    private const val KEEP_WORDMARK = true

    fun peek(url: String): Bitmap? = cache.get(url)
    fun isRejected(b: Bitmap?): Boolean = b === REJECT
    fun isFilled(b: Bitmap?): Boolean = b === FILLED

    /** The silhouette, [REJECT] when there is no symbol to show, or null when the image could not be read (yet). */
    suspend fun symbol(url: String): Bitmap? {
        cache.get(url)?.let { return it }
        val out = withContext(Dispatchers.Default) { runCatching { compute(url) }.getOrNull() } ?: return null
        cache.put(url, out)
        return out
    }

    private fun fetch(url: String): Bitmap? {
        val address = SportsImages.sized(url, 192) ?: url
        val bytes = ForkHttp.base.newCall(Request.Builder().url(address).build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val body = r.body ?: return null
            readCapped(body, 1_500_000L)
        } ?: return null
        return decodeSampled(bytes, 128)
    }

    private fun compute(url: String): Bitmap? {
        val full = fetch(url) ?: return null
        val longest = maxOf(full.width, full.height).coerceAtLeast(1)
        val bmp = if (longest > 128) {
            val k = 128f / longest
            Bitmap.createScaledBitmap(full, (full.width * k).toInt().coerceAtLeast(1), (full.height * k).toInt().coerceAtLeast(1), true)
        } else full
        if (bmp !== full) full.recycle()
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        // 0. A logo that is a coloured badge of its own (Serie A's blue square, Bundesliga's red one, ATP's disc): most
        //    of the image is opaque and it is not a light background. A white silhouette of that is a white block,
        //    so such a logo is shown as it is, in colour.
        run {
            var opaque = 0
            var sr = 0L; var sg = 0L; var sb = 0L
            for (p in px) if (((p ushr 24) and 0xFF) >= 200) {
                opaque++; sr += (p shr 16) and 0xFF; sg += (p shr 8) and 0xFF; sb += p and 0xFF
            }
            if (opaque >= px.size * 55 / 100) {
                val luma = (0.299 * sr + 0.587 * sg + 0.114 * sb) / opaque
                if (luma < 205.0) {
                    // Cut the badge to its visible edges (nothing transparent around it) so it sits centred.
                    var bx0 = w; var bx1 = -1; var by0 = h; var by1 = -1
                    for (y in 0 until h) for (x in 0 until w) if (((px[y * w + x] ushr 24) and 0xFF) >= 24) {
                        if (x < bx0) bx0 = x; if (x > bx1) bx1 = x; if (y < by0) by0 = y; if (y > by1) by1 = y
                    }
                    if (bx1 - bx0 >= 8 && by1 - by0 >= 8) {
                        runCatching { Bitmap.createBitmap(bmp, bx0, by0, bx1 - bx0 + 1, by1 - by0 + 1) }.getOrNull()?.let { crops.put(url, it) }
                    }
                    return FILLED
                }
            }
        }

        // 1. A 0..255 "ink" value per pixel: the alpha when the logo is transparent, otherwise how far
        //    the pixel is from the background colour (the colour of the corners).
        var seeThrough = 0
        for (p in px) if (((p ushr 24) and 0xFF) < 200) seeThrough++
        val ink = IntArray(w * h)
        if (seeThrough > px.size / 50) {
            for (i in px.indices) ink[i] = (px[i] ushr 24) and 0xFF
        } else {
            val corners = intArrayOf(px[0], px[w - 1], px[(h - 1) * w], px[h * w - 1])
            val bg = corners.sortedBy { c -> ((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF) }[1]
            val br = (bg shr 16) and 0xFF
            val bgc = (bg shr 8) and 0xFF
            val bb = bg and 0xFF
            for (i in px.indices) {
                val p = px[i]
                val d = kotlin.math.abs(((p shr 16) and 0xFF) - br) + kotlin.math.abs(((p shr 8) and 0xFF) - bgc) + kotlin.math.abs((p and 0xFF) - bb)
                ink[i] = ((d - 45) * 255 / 120).coerceIn(0, 255)
            }
        }

        // 2. Separate pieces (4-connected, at ink >= 100), biggest first.
        val label = IntArray(w * h)
        val areas = ArrayList<Int>()
        val minX = ArrayList<Int>(); val maxX = ArrayList<Int>(); val minY = ArrayList<Int>(); val maxY = ArrayList<Int>()
        val stack = IntArray(w * h)
        for (start in ink.indices) {
            if (ink[start] < 100 || label[start] != 0) continue
            val id = areas.size + 1
            var sp = 0
            stack[sp++] = start
            label[start] = id
            var area = 0
            var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
            while (sp > 0) {
                val cur = stack[--sp]
                area++
                val cx = cur % w
                val cy = cur / w
                if (cx < x0) x0 = cx; if (cx > x1) x1 = cx; if (cy < y0) y0 = cy; if (cy > y1) y1 = cy
                if (cx > 0 && ink[cur - 1] >= 100 && label[cur - 1] == 0) { label[cur - 1] = id; stack[sp++] = cur - 1 }
                if (cx < w - 1 && ink[cur + 1] >= 100 && label[cur + 1] == 0) { label[cur + 1] = id; stack[sp++] = cur + 1 }
                if (cy > 0 && ink[cur - w] >= 100 && label[cur - w] == 0) { label[cur - w] = id; stack[sp++] = cur - w }
                if (cy < h - 1 && ink[cur + w] >= 100 && label[cur + w] == 0) { label[cur + w] = id; stack[sp++] = cur + w }
            }
            areas += area; minX += x0; maxX += x1; minY += y0; maxY += y1
        }
        if (areas.isEmpty()) return REJECT
        // A filled block (no contrast between the shape and its surroundings) is not a symbol.
        val inkTotal = areas.sum()
        if (inkTotal > w * h * 0.92f) return REJECT

        // 3. Keep the biggest piece, pieces of similar size (the letters of a word-only logo), and anything
        //    that sits inside the biggest piece's box (parts of the emblem). Smaller pieces outside it
        //    (the league name under or beside the symbol) are dropped.
        var main = 0
        for (i in areas.indices) if (areas[i] > areas[main]) main = i
        val keep = BooleanArray(areas.size)
        for (i in areas.indices) {
            val inside = minX[i] >= minX[main] && maxX[i] <= maxX[main] && minY[i] >= minY[main] && maxY[i] <= maxY[main]
            keep[i] = KEEP_WORDMARK || i == main || inside || areas[i] >= areas[main] * 0.30f
        }
        var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
        for (i in areas.indices) if (keep[i]) {
            if (minX[i] < x0) x0 = minX[i]; if (maxX[i] > x1) x1 = maxX[i]
            if (minY[i] < y0) y0 = minY[i]; if (maxY[i] > y1) y1 = maxY[i]
        }
        val cw = x1 - x0 + 1
        val ch = y1 - y0 + 1
        if (cw < 3 || ch < 3) return REJECT
        // A white silhouette only looks right for a clear emblem. Letters (a wordmark: "UFC", "CHAMPIONS"
        // cut into pieces) or a solid block (the badge's background) come out as nonsense: those leagues
        // show their short name instead.
        var outside = 0
        var keptInk = 0L
        for (i in areas.indices) if (keep[i]) {
            val inside = minX[i] >= minX[main] && maxX[i] <= maxX[main] && minY[i] >= minY[main] && maxY[i] <= maxY[main]
            if (i != main && !inside) outside++
            keptInk += areas[i]
        }
        if (!KEEP_WORDMARK && !markIsUsable(outside, keptInk, cw.toLong() * ch)) return REJECT
        // Whatever the wordmark setting, a silhouette that is a near-solid rectangle is a white block, never a logo
        // (Serie A): the real logo is shown in its own colours instead.
        if (keptInk.toDouble() / (cw.toLong() * ch) > 0.86) return REJECT
        // 4. White pixels with the ink as their alpha, cropped to the symbol with a pixel of air around it.
        val out = IntArray(cw * ch)
        for (y in 0 until ch) for (x in 0 until cw) {
            val i = (y + y0) * w + (x + x0)
            val l = label[i]
            val a = if (l != 0 && keep[l - 1]) ink[i] else if (l == 0 && ink[i] > 0 && keepNear(label, keep, w, h, x + x0, y + y0)) ink[i] else 0
            out[y * cw + x] = (a shl 24) or 0x00FFFFFF
        }
        return Bitmap.createBitmap(out, cw, ch, Bitmap.Config.ARGB_8888)
    }

    /**
     * Whether a silhouette is worth showing: at most one separate piece beside the main one (two or more
     * means letters), and not a nearly solid rectangle (the shape fills too much of its own box).
     */
    internal fun markIsUsable(piecesOutsideMain: Int, keptInk: Long, boxArea: Long): Boolean =
        piecesOutsideMain <= 1 && boxArea > 0 && keptInk.toDouble() / boxArea <= 0.80

    /** Soft edge pixels (below the piece threshold) next to a kept piece keep their anti-aliasing. */
    private fun keepNear(label: IntArray, keep: BooleanArray, w: Int, h: Int, x: Int, y: Int): Boolean {
        for (dy in -1..1) for (dx in -1..1) {
            val nx = x + dx
            val ny = y + dy
            if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
            val l = label[ny * w + nx]
            if (l != 0 && keep[l - 1]) return true
        }
        return false
    }
}

/**
 * A league logo drawn as a white symbol: the logo's emblem only (no wordmark), whatever shape the
 * image comes in. If the image has no usable emblem the league's short name is shown instead.
 * [symbolOnly] = false keeps the old behaviour (the whole image in one colour), used for team crests.
 */
@Composable
internal fun MuiLeagueMark(
    url: String,
    size: Dp,
    modifier: Modifier = Modifier,
    tint: Color? = Color.White,
    symbolOnly: Boolean = true,
    fallbackText: String? = null,
    /** The size a badge-shaped logo (see [MuiMarks.isFilled]) is shown at: it is the whole badge, not a symbol in it. */
    fullSize: Dp = size,
    /** The mark sits in a round badge: a filled badge logo is centred and fills about 98% of the circle. */
    circle: Boolean = false,
    /** A faint round shape where the mark goes while its symbol is being made (match cards), instead of a blank gap. */
    skeleton: Boolean = false,
) {
    if (symbolOnly) {
        var tried by remember(url) { mutableStateOf(MuiMarks.peek(url) != null) }
        val mark by produceState<Bitmap?>(MuiMarks.peek(url), url) {
            if (value == null) { value = MuiMarks.symbol(url); tried = true }
        }
        val b = mark
        when {
            b != null && !MuiMarks.isRejected(b) && !MuiMarks.isFilled(b) -> androidx.compose.foundation.Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = if (tint != null) ColorFilter.tint(tint) else null,
                modifier = modifier.size(size),
            )
            // A badge of its own (a coloured disc or square): the real logo, in colour, at the badge's full size.
            MuiMarks.isFilled(b) && circle -> {
                val crop = MuiMarks.crop(url)
                androidx.compose.foundation.layout.Box(modifier.size(fullSize * 0.98f).clip(androidx.compose.foundation.shape.CircleShape), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    if (crop != null) androidx.compose.foundation.Image(crop.asImageBitmap(), null, contentScale = ContentScale.Fit, alignment = androidx.compose.ui.Alignment.Center, modifier = Modifier.fillMaxSize())
                    else SportsLogoImage(url, fullSize, null, Modifier.fillMaxSize())
                }
            }
            MuiMarks.isFilled(b) -> androidx.compose.foundation.layout.Box(
                modifier.size(fullSize).clip(androidx.compose.foundation.shape.RoundedCornerShape(fullSize * 0.22f)),
            ) { SportsLogoImage(url, fullSize, null, Modifier.fillMaxSize()) }
            // No emblem to cut out, or an image that could not be read: the real logo as it is. Never the league's
            // name in plain text, never a blank tile.
            b != null || tried -> SportsLogoImage(url, size, null, modifier.size(size))
            else -> androidx.compose.foundation.layout.Spacer(
                modifier.size(size).let { if (skeleton) it.background(Color.White.copy(alpha = 0.10f), androidx.compose.foundation.shape.CircleShape) else it },
            )
        }
        return
    }
    val px = with(LocalDensity.current) { size.roundToPx() }
    val small = remember(url, px) { SportsImages.sized(url, px) }
    var failed by remember(url) { mutableStateOf(false) }
    AsyncImage(
        model = if (small != null && !failed) small else url,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        colorFilter = if (tint != null) ColorFilter.tint(tint) else null,
        modifier = modifier.size(size),
        onError = { if (small != null) failed = true },
    )
}

private val OFFICIAL = mapOf(
    "soccer/fra.1" to 0xFF0033FFL,
    "soccer/eng.1" to 0xFF37003CL,
    "soccer/esp.1" to 0xFFFF4B44L,
    "soccer/ita.1" to 0xFF008FD7L,
    "soccer/ger.1" to 0xFFD20515L,
    "soccer/uefa.champions" to 0xFF0A1E5EL,
    "soccer/uefa.europa" to 0xFFF26B21L,
    "soccer/uefa.europa.conf" to 0xFF00A859L,
    "soccer/usa.1" to 0xFF13294BL,
    "soccer/usa.nwsl" to 0xFF1B2A5CL,
    "soccer/mex.1" to 0xFF0B7A3EL,
    "soccer/fifa.world" to 0xFF6B0F3AL,
    "soccer/eng.2" to 0xFF1B3A5CL,
    "soccer/eng.fa" to 0xFFB0102AL,
    "soccer/eng.league_cup" to 0xFF1F4E2EL,
    "soccer/sco.1" to 0xFF0B2B5BL,
    "basketball/nba" to 0xFF1D428AL,
    "basketball/wnba" to 0xFFE8531FL,
    "football/nfl" to 0xFF013369L,
    "hockey/nhl" to 0xFF2A2F3AL,
    "baseball/mlb" to 0xFF041E42L,
    "mma/ufc" to 0xFFD20A0AL,
    "mma/pfl" to 0xFF1E6FD9L,
    "racing/f1" to 0xFFE10600L,
    "racing/irl" to 0xFF0A4DA2L,
    "racing/nascar-premier" to 0xFF1A1A1AL,
    "golf/pga" to 0xFF0A2240L,
    "golf/lpga" to 0xFF0072BCL,
    "tennis/atp" to 0xFF0C2D57L,
    "tennis/wta" to 0xFF5B2A86L,
)

/** The league's official colour (its own badge colour when we do not know it). */
internal fun officialLeagueColor(l: League?): Color = l?.let { OFFICIAL[it.id] }?.let { Color(it) } ?: leagueColor(l)

/** The same colour a shade lighter. */
internal fun lighter(c: Color, by: Float = 0.24f): Color = androidx.compose.ui.graphics.lerp(c, Color.White, by)

/**
 * A card colour made deep and saturated, the way the design's gradients are: never pale, never washed out
 * towards white. A colour with a real hue gets its saturation raised; a grey or white team colour stays grey
 * but dark (it does not turn red). Used for the match card gradients.
 */
internal fun deepen(c: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    val coloured = hsv[1] >= 0.15f
    hsv[1] = if (coloured) maxOf(hsv[1], 0.80f) else hsv[1]
    // Deep: the brightness is pulled down and capped (a light team colour used to come out pastel).
    hsv[2] = if (coloured) (hsv[2] * 0.80f).coerceIn(0.24f, 0.58f) else hsv[2].coerceIn(0.20f, 0.34f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/**
 * The subtle gradient behind logos (league badges, tiles): the base colour at the start, a slightly darker shade
 * of the same colour at the end, along a 75 degree line (nearly top to bottom, leaning a little to the right).
 */
internal fun Modifier.badgeGradient(base: Color): Modifier = drawWithCache {
    val a = Math.toRadians(75.0)
    val dx = kotlin.math.cos(a).toFloat()
    val dy = kotlin.math.sin(a).toFloat()
    val half = (kotlin.math.abs(dx * size.width) + kotlin.math.abs(dy * size.height)) / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    val brush = Brush.linearGradient(
            listOf(base, androidx.compose.ui.graphics.lerp(base, Color.Black, 0.26f)),
            start = Offset(c.x - dx * half, c.y - dy * half), end = Offset(c.x + dx * half, c.y + dy * half),
        )
    onDrawBehind { drawRect(brush) }
}

/**
 * A linear gradient along a CSS-style angle ([cssDegrees]: 0 = to the top, 90 = to the right, 135 = towards the bottom
 * right) whose line is as long as the box needs it to be, so the first colour sits exactly in one corner and the
 * last in the opposite one (the same as CSS `linear-gradient(135deg, ...)`), whatever the box's proportions.
 * [mirrored]: left and right swap in Arabic and Hebrew, so a team's colour stays behind its crest.
 */
internal fun Modifier.angleGradient(colors: List<Color>, cssDegrees: Float, stops: List<Float>? = null, mirrored: Boolean = false): Modifier = drawWithCache {
    // The brush is built when the size or colours change, not on every frame drawn.
    val a = Math.toRadians(cssDegrees.toDouble())
    val turned = mirrored && layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
    val dx = kotlin.math.sin(a).toFloat() * (if (turned) -1f else 1f)
    val dy = -kotlin.math.cos(a).toFloat()
    val half = (kotlin.math.abs(dx * size.width) + kotlin.math.abs(dy * size.height)) / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    val start = Offset(c.x - dx * half, c.y - dy * half)
    val end = Offset(c.x + dx * half, c.y + dy * half)
    val brush = if (stops == null) Brush.linearGradient(colors, start = start, end = end)
    else Brush.linearGradient(*stops.zip(colors).toTypedArray(), start = start, end = end)
    onDrawBehind { drawRect(brush) }
}

/**
 * A card colour as the spec has it: a vivid display colour, not the official brand one. A colour with a hue gets
 * saturation 0.80 to 0.90 and a bright value (0.50 to 0.90); white or grey team colours stay grey, mid-bright.
 */
internal fun vivid(c: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    if (hsv[1] < 0.15f) {
        hsv[1] = 0f
        hsv[2] = hsv[2].coerceIn(0.42f, 0.60f)
    } else {
        hsv[1] = hsv[1].coerceIn(0.80f, 0.90f)
        hsv[2] = hsv[2].coerceIn(0.50f, 0.90f)
    }
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** The card's middle stop: a 50/50 mix of both colours at about half its brightness (the hue stays a blend of both). */
internal fun cardMiddle(a: Color, b: Color, k: Float = 0.5f): Color = Color(
    red = (a.red + b.red) / 2f * k, green = (a.green + b.green) / 2f * k, blue = (a.blue + b.blue) / 2f * k, alpha = 1f,
)

/**
 * The match card: `linear-gradient(135deg, A 0%, M 50%, B 100%)` (the spec; unchanged shape), with the colour handling
 * of the MatchBackdrop system on top so the two sides blend smoothly and neither is washed out:
 *  - two sides of the same colour family: B travels about 26 degrees round the wheel, so the card has two colours;
 *  - the brighter side is eased, so a yellow team does not swamp a navy one;
 *  - the middle goes along the SHORT hue arc and is dark (never an RGB blend, which passes through grey), and a
 *    red/green middle stays neutral instead of olive;
 *  - two extra stops (25% and 75%) ease each corner into the middle, so there is no hard edge at the transition.
 */
internal fun Modifier.matchGradient(a: Color, b: Color): Modifier =
    angleGradient(matchColors(a, b), 135f, MATCH_STOPS, mirrored = true)

internal val MATCH_STOPS = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)

/** The colour maths for a pair of teams, done once: cards are redrawn far more often than pairs change. */
private val matchColorCache = android.util.LruCache<Pair<Color, Color>, List<Color>>(128)

internal fun matchColors(a: Color, b: Color): List<Color> =
    matchColorCache.get(a to b) ?: computeMatchColors(a, b).also { matchColorCache.put(a to b, it) }

private fun computeMatchColors(a: Color, b: Color): List<Color> {
    var va = vivid(a)
    var vb = vivid(b)
    val ha = FloatArray(3).also { android.graphics.Color.colorToHSV(va.toArgb(), it) }
    val hb = FloatArray(3).also { android.graphics.Color.colorToHSV(vb.toArgb(), it) }
    val coloured = ha[1] > 0.15f && hb[1] > 0.15f
    // 1. Same family on both sides: keep A, move B away.
    if (coloured) {
        val gap = kotlin.math.abs(ha[0] - hb[0]).let { minOf(it, 360f - it) }
        if (gap < 35f) {
            val lean = if (ha[0] < 200f || ha[0] >= 330f) 1f else -1f
            hb[0] = ((ha[0] + lean * 26f) % 360f + 360f) % 360f
            hb[2] = (hb[2] + 0.04f).coerceIn(0.62f, 0.92f)
            vb = Color(android.graphics.Color.HSVToColor(hb))
        }
    }
    // 2. Balance: ease the brighter side (relative luminance) so neither washes the other out.
    fun luma(c: Color) = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
    val ya = luma(va); val yb = luma(vb)
    fun ease(c: Color, own: Float, other: Float): Color =
        if (own <= 1.6f * other || own <= 0f) c else androidx.compose.ui.graphics.lerp(Color.Black, c, (1.6f * other / own).coerceIn(0.80f, 1f))
    va = ease(va, ya, yb)
    vb = ease(vb, yb, ya)
    // 3. The dark middle along the short hue arc.
    android.graphics.Color.colorToHSV(va.toArgb(), ha)
    android.graphics.Color.colorToHSV(vb.toArgb(), hb)
    val mid = if (coloured) {
        val d = ((hb[0] - ha[0] + 540f) % 360f) - 180f
        val hm = (ha[0] + d / 2f + 360f) % 360f
        val mud = hm in 40f..110f
        val sat = if (mud) 0.22f else minOf(0.62f, (ha[1] + hb[1]) / 2f)
        val v = (((ha[2] + hb[2]) / 2f) * 0.36f).coerceIn(0.18f, 0.34f)
        Color(android.graphics.Color.HSVToColor(floatArrayOf(hm, sat, v)))
    } else cardMiddle(va, vb)
    val q1 = androidx.compose.ui.graphics.lerp(va, mid, 0.62f)
    val q3 = androidx.compose.ui.graphics.lerp(mid, vb, 0.38f)
    return listOf(va, q1, mid, q3, vb)
}

/** League circle colours from the design render (start at the top left, end at the bottom right), by league id. */
private val LEAGUE_CIRCLE: Map<String, Pair<Long, Long>> = mapOf(
    "soccer/eng.1" to (0xFF5E298DL to 0xFF481E6CL),
    "soccer/fra.1" to (0xFF0A4FE6L to 0xFF0A3BC0L),
    "soccer/esp.1" to (0xFFEE4650L to 0xFFD32643L),
    "soccer/uefa.champions" to (0xFF132484L to 0xFF071261L),
    "soccer/ita.1" to (0xFF0D59DEL to 0xFF0B3CAAL),
)

/** A league's circle: its colour at the top left, the same hue at about 77% of the brightness at the bottom right. */
internal fun leagueCircleColors(l: League?): Pair<Color, Color> {
    // The bundled league configuration (league-logos-final.json) is the primary source of every disc's two colours.
    l?.id?.let { SportsLeagueLogos.cfg(it) }?.let { return Color(it.bg) to Color(it.bg2) }
    LEAGUE_CIRCLE[l?.id]?.let { return Color(it.first) to Color(it.second) }
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(officialLeagueColor(l).toArgb(), hsv)
    // The official near-black colours vanish on the dark page: lifted to a colour that shows.
    hsv[2] = hsv[2].coerceIn(if (hsv[1] < 0.15f) 0.34f else 0.50f, 0.92f)
    val start = Color(android.graphics.Color.HSVToColor(hsv))
    hsv[1] = (hsv[1] * 1.04f).coerceAtMost(1f)
    hsv[2] *= 0.77f
    return start to Color(android.graphics.Color.HSVToColor(hsv))
}

/** The league circle's fill: `linear-gradient(135deg, start, end)`. */
internal fun Modifier.leagueCircleGradient(l: League?): Modifier {
    val (a, b) = leagueCircleColors(l)
    // Configured leagues run 225 degrees, from the first colour at the top right to the second at the bottom left.
    return angleGradient(listOf(a, b), if (l?.id?.let { SportsLeagueLogos.cfg(it) } != null) 225f else 135f)
}

/** Vivid card colours measured in the design render, by team name (matched as whole words). */
private val TEAM_VIVID: List<Pair<Regex, Long>> = listOf(
    "arsenal" to 0xFFC71E27L, "chelsea" to 0xFF193B8BL, "sevilla" to 0xFFC5181DL, "valencia" to 0xFFE2821AL,
    "roma" to 0xFF851931L, "napoli" to 0xFF1899D2L, "lyon|lyonnais" to 0xFF1B4A9AL, "marseille" to 0xFF2C9ED3L,
).map { Regex("\\b(${it.first})\\b", RegexOption.IGNORE_CASE) to it.second }

/** The exact vivid colour for a team the design render measured, else null. */
internal fun measuredTeamColor(name: String): Color? {
    val kept = measuredColors.get(name) ?: (TEAM_VIVID.firstOrNull { it.first.containsMatchIn(name) }?.second ?: 0L).also { measuredColors.put(name, it) }
    return if (kept == 0L) null else Color(kept)
}

private val measuredColors = android.util.LruCache<String, Long>(600)

/**
 * The one rule for a team's colour on every card and line: the measured colour, the feed's own colour that isn't black, white
 * or grey, then the colour of its crest once that has been read. Null: none of these is known (yet).
 */
internal fun knownTeamPaint(team: TeamInfo): Color? =
    measuredTeamColor(team.name)
        ?: teamCardColor(TeamColors.paint(team))?.let { Color(it) }
        ?: team.logo?.takeIf { it.isNotBlank() }?.let { MuiLogoColors.peek(it) }

/** [knownTeamPaint] for cards made in the background (the launcher's): reads the crest when that is what it takes. */
internal suspend fun teamPaint(team: TeamInfo): Color =
    knownTeamPaint(team) ?: team.logo?.takeIf { it.isNotBlank() }?.let { runCatching { MuiLogoColors.dominant(it) }.getOrNull() } ?: teamColor(team)

/** A second colour for a card that has only one (a fight card, a tour event): the same colour turned along the wheel. */
internal fun companion(c: Color, degrees: Float = 32f): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    hsv[0] = (hsv[0] + degrees) % 360f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/**
 * The main colour of a logo, found once and kept (a small copy of the image is read and its most
 * common vivid colour taken). A team's card then follows its logo, not a colour the feed guessed.
 */
internal object MuiLogoColors {
    private val cache = android.util.LruCache<String, Int>(600)
    private const val NONE = 0

    fun peek(url: String): Color? = cache.get(url)?.let { if (it == NONE) null else Color(it) }

    /** Urls whose read failed (offline, HTTP error, unreadable image): not remembered as "no colour", tried again later. */
    private val failedAt = android.util.LruCache<String, Long>(600)
    private const val RETRY_MS = 60_000L

    /**
     * The logo's main colour, or null. Only a real answer is kept for the session (a colour, or "this logo has none").
     * A failed read is not: it is tried again after [RETRY_MS], so one dropped connection never leaves a team without
     * its logo colour until the app restarts.
     */
    suspend fun dominant(url: String): Color? {
        cache.get(url)?.let { return if (it == NONE) null else Color(it) }
        failedAt.get(url)?.let { if (System.currentTimeMillis() - it < RETRY_MS) return null }
        val c = try {
            withContext(Dispatchers.IO) { compute(url) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            failedAt.put(url, System.currentTimeMillis())
            return null
        }
        failedAt.remove(url)
        cache.put(url, c ?: NONE)
        return c?.let { Color(it) }
    }

    /** The colour, null when the logo has none worth using. Throws when the image could not be read (see [dominant]). */
    private fun compute(url: String): Int? {
        val address = SportsImages.sized(url, 64) ?: url
        val bytes = ForkHttp.base.newCall(Request.Builder().url(address).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            val body = r.body ?: throw java.io.IOException("empty body")
            readCapped(body, 500_000L)
        } ?: throw java.io.IOException("unreadable image")
        val full = decodeSampled(bytes, 48) ?: throw java.io.IOException("unreadable image")
        val longest = maxOf(full.width, full.height).coerceAtLeast(1)
        val bmp = if (longest > 48) {
            val k = 48f / longest
            Bitmap.createScaledBitmap(full, (full.width * k).toInt().coerceAtLeast(1), (full.height * k).toInt().coerceAtLeast(1), true)
        } else full
        if (bmp !== full) full.recycle()
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val hsv = FloatArray(3)
        val weight = FloatArray(12)
        val sr = FloatArray(12)
        val sg = FloatArray(12)
        val sb = FloatArray(12)
        var opaque = 0
        var vivid = 0f
        var lumSum = 0f
        for (p in px) {
            val a = (p ushr 24) and 0xFF
            if (a < 140) continue
            opaque++
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            lumSum += (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            android.graphics.Color.RGBToHSV(r, g, b, hsv)
            if (hsv[1] < 0.38f || hsv[2] < 0.28f) continue
            val bin = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
            val wt = hsv[1] * hsv[2]
            weight[bin] += wt
            sr[bin] += r * wt
            sg[bin] += g * wt
            sb[bin] += b * wt
            vivid += wt
        }
        if (opaque == 0) return null
        var best = 0
        for (i in 1 until 12) if (weight[i] > weight[best]) best = i
        if (weight[best] > opaque * 0.04f && vivid > 0f) {
            val wt = weight[best]
            val r = (sr[best] / wt).toInt().coerceIn(0, 255)
            val g = (sg[best] / wt).toInt().coerceIn(0, 255)
            val b = (sb[best] / wt).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        // No vivid colour (black, white or grey marks): dark marks give a dark grey, light ones nothing.
        val avg = lumSum / opaque
        if (avg > 0.72f) return null
        val v = (avg * 255f).toInt().coerceIn(40, 120)
        return (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
}

/** A bright crest accent can outweigh an entire dark kit. Prefer the supplied
 * team colour, or its alternate for monochrome primaries such as Pittsburgh's. */
internal fun teamCardColor(team: TeamInfo): Long? {
    if (!TeamColors.isReal(team)) return null
    fun chromatic(rgb: Long): Boolean {
        val r = (rgb shr 16).toInt() and 255
        val g = (rgb shr 8).toInt() and 255
        val b = rgb.toInt() and 255
        return maxOf(r, g, b) - minOf(r, g, b) >= 24
    }
    return team.color?.takeIf(::chromatic) ?: team.altColor?.takeIf(::chromatic)
}

@Composable
internal fun rememberTeamPaint(team: TeamInfo): Color = rememberTeamPaint(team, null)

@Composable
internal fun rememberTeamPaint(team: TeamInfo, showArt: State<Boolean>?): Color {
    measuredTeamColor(team.name)?.let { return it }
    val known = TeamColors.paint(team)
    teamCardColor(known)?.let { return Color(it) }
    val url = team.logo?.takeIf { it.isNotBlank() } ?: return teamColor(known)
    // A colour miss can download and decode the crest. Wait for the same
    // signal as the artwork, but keep saved colours while scrolling.
    if (showArt != null && !showArt.value) return MuiLogoColors.peek(url) ?: teamColor(known)
    return androidx.compose.runtime.key(url) {
        val logo by produceState(MuiLogoColors.peek(url)) { value = MuiLogoColors.dominant(url) }
        logo ?: teamColor(known)
    }
}
