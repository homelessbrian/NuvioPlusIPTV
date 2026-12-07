package com.nuvio.tv.livetv.player

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.media3.common.Player
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.coroutines.resume

/**
 * Which screen each player is drawing on, so the picture can be looked at after it moves
 * (from the Sports window to full screen, say). On some TV chips the picture freezes there
 * after one frame while the sound goes on; a tiny copy of the screen taken a second apart
 * shows whether it's still moving.
 */
internal object LivePictureCheck {
    private val views = WeakHashMap<Player, WeakReference<SurfaceView>>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    @Synchronized fun attach(player: Player, view: SurfaceView) { views[player] = WeakReference(view) }

    @Synchronized fun detach(player: Player, view: SurfaceView) {
        if (views[player]?.get() === view) views.remove(player)
    }

    @Synchronized private fun viewOf(player: Player): SurfaceView? = views[player]?.get()

    /** A tiny copy of what [player] is showing, or null if it can't be looked at. */
    suspend fun sample(player: Player): IntArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        val view = viewOf(player) ?: return null
        if (!view.isAttachedToWindow || view.width < 2 || view.height < 2) return null
        if (!view.holder.surface.isValid) return null
        val bmp = runCatching { Bitmap.createBitmap(SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null
        // Not recycled by hand: a copy still on its way after a timeout writes into it.
        val result = withTimeoutOrNull(SAMPLE_TIMEOUT_MS) {
            suspendCancellableCoroutine<Int> { cont ->
                runCatching {
                    PixelCopy.request(view, bmp, { r -> if (cont.isActive) cont.resume(r) }, main)
                }.onFailure { if (cont.isActive) cont.resume(PixelCopy.ERROR_UNKNOWN) }
            }
        }
        if (result != PixelCopy.SUCCESS) return null
        val pixels = IntArray(SAMPLE_W * SAMPLE_H).also { bmp.getPixels(it, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H) }
        // One colour all over (all black, as some boxes return for protected or tunnelled
        // video): says nothing about whether the picture moves.
        val first = pixels[0]
        return pixels.takeIf { p -> p.any { it != first } }
    }

    private const val SAMPLE_W = 48
    private const val SAMPLE_H = 27
    private const val SAMPLE_TIMEOUT_MS = 500L
}
