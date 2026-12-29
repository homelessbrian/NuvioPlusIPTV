package com.nuvio.tv.ui.screens.player.seekpreview

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import android.graphics.Bitmap
import kotlin.math.roundToInt

/** Frames either side of the centre: one in full and one cut off by the screen edge. */
internal const val FilmstripSideFrames = 2
internal const val FilmstripSize = FilmstripSideFrames * 2 + 1
internal val FilmstripGap = 12.dp
private const val CenterScale = 1.06f
private val FrameShape = RoundedCornerShape(8.dp)
private val CenterBorder = 2.dp

internal class FilmstripFrame(
    val cueStartMs: Long,
    val bitmap: Bitmap?,
)

internal class Filmstrip(
    val frames: List<FilmstripFrame?>,
) {
    val center: FilmstripFrame? get() = frames.getOrNull(FilmstripSideFrames)

    fun stepsTo(cueStartMs: Long): Int? {
        val idx = frames.indexOfFirst { it?.cueStartMs == cueStartMs }
        return if (idx < 0) null else idx - FilmstripSideFrames
    }
}

/**
 * Exact NuvioTV-Reshaped Netflix-style scrub filmstrip: centre frame outlined in white and scaled
 * slightly larger, with the frames before and after it sliding smoothly either side.
 */
@Composable
internal fun SeekPreviewFilmstripRow(
    strip: Filmstrip,
    slide: Animatable<Float, AnimationVector1D>,
    frameWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val frameHeight = frameWidth * 9f / 16f
    val stepPx = with(LocalDensity.current) { (frameWidth + FilmstripGap).toPx() }
    Box(modifier = modifier.fillMaxWidth().height(frameHeight * CenterScale)) {
        strip.frames.forEachIndexed { index, frame ->
            key(index) {
                val bitmap = frame?.bitmap
                if (bitmap != null && !bitmap.isRecycled) {
                    val place = index - FilmstripSideFrames
                    val isCenter = place == 0
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .offset { IntOffset(((place + slide.value) * stepPx).roundToInt(), 0) }
                            .size(frameWidth, frameHeight)
                            .then(
                                if (isCenter) Modifier.graphicsLayer {
                                    scaleX = CenterScale
                                    scaleY = CenterScale
                                } else Modifier
                            )
                            .clip(FrameShape)
                            .background(Color.Black)
                            .then(
                                if (isCenter) Modifier.border(CenterBorder, Color.White, FrameShape)
                                else Modifier
                            )
                    ) {
                        val image = remember(bitmap) { bitmap.asImageBitmap() }
                        Image(
                            painter = remember(image) { androidx.compose.ui.graphics.painter.BitmapPainter(image) },
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}
