package com.nuvio.tv.livetv.sports

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import androidx.compose.ui.platform.LocalContext
import coil3.request.ImageRequest
import java.net.URI

/**
 * Team and league logos at the size they are shown. ESPN sends 500 px logos and TheSportsDB
 * full-size badges for marks that are 20 to 60 dp on screen; this asks both for a smaller copy
 * (ESPN's own resizer, TheSportsDB's "small" version), so a first look at a page downloads and
 * decodes far less. Anything else is loaded as it is.
 */
internal object SportsImages {
    /** Pixel sizes asked for, so the image cache keeps a few copies per logo, not one per slot. */
    private val SIZES = intArrayOf(64, 128, 256, 512)
    private val ESPN_HOST = Regex("""a\d?\.espncdn\.com""")

    /** A smaller copy of [url] for a slot [px] pixels wide, or null to load [url] itself. */
    /** http:// is upgraded to https:// (the hosts all serve both, and a plain request is refused on newer Android). */
    fun secure(url: String): String = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url

    /** The image request a fixed [px] slot uses for [data] (see SportsLogoImage's exactSize); also used to read ahead. */
    fun request(ctx: android.content.Context, data: String, px: Int): coil3.request.ImageRequest =
        coil3.request.ImageRequest.Builder(ctx).data(data).size(px, px).precision(coil3.size.Precision.INEXACT).build()

    fun sized(rawUrl: String, px: Int): String? {
        if (px <= 0) return null
        val url = secure(rawUrl)
        val want = SIZES.firstOrNull { it >= px } ?: return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val path = uri.rawPath ?: return null
        if (uri.rawQuery != null || uri.rawFragment != null) return null
        return when {
            ESPN_HOST.matches(host) &&
                (path.startsWith("/i/teamlogos/") || path.startsWith("/i/leaguelogos/")) ->
                "https://a.espncdn.com/combiner/i?img=$path&w=$want&h=$want"
            (host == "thesportsdb.com" || host.endsWith(".thesportsdb.com")) &&
                path.contains("/images/media/") &&
                (path.endsWith(".png", ignoreCase = true) || path.endsWith(".jpg", ignoreCase = true)) ->
                // The base file is the 512 px badge; "medium" is the 500 px copy. (The old "small" copy was too blurry for crests.)
                "$url/medium"
            else -> null
        }
    }
}

/**
 * A logo for a [size] slot, loaded at about that size (see [SportsImages]). If the smaller
 * copy can't be had, the full image is loaded instead, so a logo never goes missing because of this.
 */
@Composable
internal fun SportsLogoImage(
    url: String,
    size: Dp,
    contentDescription: String?,
    modifier: Modifier = Modifier.size(size),
    /** Drawn while the logo is on its way (nothing by default). */
    placeholder: Painter? = null,
    /** Called once the logo is on screen (nothing by default). */
    onSuccess: (() -> Unit)? = null,
    /**
     * The slot is exactly [size] (the modifier is [size] too): the request carries that size, so a logo already in the image
     * memory cache is drawn on the very first frame (with the size known up front Coil answers from memory at once, instead
     * of waiting for the layout and showing the placeholder for a frame). Same pixels, same scaling.
     */
    exactSize: Boolean = false,
) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val small = remember(url, px) { SportsImages.sized(url, px) }
    var smallFailed by remember(small) { mutableStateOf(false) }
    val data = if (small != null && !smallFailed) small else SportsImages.secure(url)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Always decoded at about the slot's size, so a big crest never sits in memory at full size.
    val model = remember(ctx, data, px) { SportsImages.request(ctx, data, px.coerceAtLeast(1)) }
    AsyncImage(
        model = model,
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        modifier = modifier,
        placeholder = placeholder,
        onSuccess = if (onSuccess != null) { _ -> onSuccess() } else null,
        onError = { if (small != null) smallFailed = true },
    )
}

/**
 * A faint round shape for a logo that has not arrived yet, so a match card is not empty where the crest goes. Still (no shimmer,
 * no animation): it costs one circle per logo and nothing per frame, and it is gone the moment the logo is there.
 */
internal object LogoSkeleton : Painter() {
    override val intrinsicSize: Size = Size.Unspecified
    override fun DrawScope.onDraw() {
        drawCircle(Color.White.copy(alpha = 0.10f), radius = size.minDimension * 0.36f)
    }
}
