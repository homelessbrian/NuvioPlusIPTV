package com.nuvio.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Lock
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil3.request.ImageRequest
import com.nuvio.tv.core.image.collectionCover
import com.nuvio.tv.domain.model.CollectionFolder

fun collectionFolderCardImageUrl(
    folder: CollectionFolder,
    isFocused: Boolean
): String? {
    // GIF URL is only used as an animated overlay on focus (when focusGifEnabled is true).
    // When focusGifEnabled is off, fall back to cover image only — don't use the GIF
    // as a static poster since it would still animate via Coil's GIF decoder.
    return firstNonBlank(folder.coverImageUrl)
}

@Composable
internal fun rememberCollectionFolderCover(url: String?): ImageRequest? {
    val context = LocalContext.current
    return remember(context, url) {
        url?.let { ImageRequest.Builder(context).data(it).collectionCover().build() }
    }
}

private fun firstNonBlank(vararg candidates: String?): String? {
    return candidates.firstOrNull { !it.isNullOrBlank() }?.trim()
}

/**
 * A folder card that is just its name on a soft colour (Tidy View's genres): the colour fades
 * into the theme's card colour, so it follows the theme like every other card.
 */
@Composable
fun TextFolderCardFace(title: String, tint: Long, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier, locked: Boolean = false) {
    val color = androidx.compose.ui.graphics.Color(tint)
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(com.nuvio.tv.ui.theme.NuvioTheme.colors.BackgroundCard)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(color.copy(alpha = 0.9f), color.copy(alpha = 0.15f)))),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        val size = (maxHeight.value * 0.2f).coerceIn(14f, 30f)
        androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        if (locked) androidx.tv.material3.Icon(
            androidx.compose.material.icons.Icons.Default.Lock, contentDescription = null,
            tint = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary,
            modifier = androidx.compose.ui.Modifier.padding(bottom = 4.dp).size((size * 0.9f).dp)
        )
        androidx.tv.material3.Text(
            text = title,
            fontSize = size.sp,
            lineHeight = (size * 1.1f).sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
            color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = androidx.compose.ui.Modifier.padding(horizontal = 12.dp)
        )
        }
    }
}
