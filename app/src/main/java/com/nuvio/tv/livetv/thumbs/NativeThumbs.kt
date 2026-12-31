package com.nuvio.tv.livetv.thumbs

import android.graphics.Bitmap
import android.util.Log
import java.nio.ByteBuffer

/**
 * Seek thumbnails read with the FFmpeg already in the app (MPV's), in libnuvioseekthumb
 * (app/src/main/cpp/seekthumb): seeks with the file's own index, reads only the keyframe and decodes it on
 * the CPU. Much less to download than Android's MediaMetadataRetriever, and it never needs the TV's video
 * decoder, which the playing video may be using. Idea from Nuvio Arc (GPL-3).
 *
 * When the library or MPV's FFmpeg can't be loaded (or is a different version than it was built for),
 * [available] is false and thumbnails are made the old way.
 */
internal object NativeThumbs {
    private const val TAG = "NativeThumbs"
    private const val OPEN_TIMEOUT_MS = 20_000
    private const val FRAME_TIMEOUT_MS = 20_000
    private const val RETRY_TIMEOUT_MS = 4_000

    /** Null when it works; otherwise why not (for the start-up report). */
    val problem: String? by lazy {
        val why: String? = try {
            System.loadLibrary("nuvioseekthumb")
            nativeInit()
        } catch (t: Throwable) {
            t.javaClass.simpleName + ": " + (t.message ?: "")
        }
        if (why != null) Log.w(TAG, "not available: $why")
        why
    }

    val available: Boolean get() = problem == null

    /** One open video. Use from one thread; [abort] may be called from any thread. */
    class Reader private constructor(private var handle: Long, val width: Int, val height: Int, val durationMs: Long) {
        private val buffer: ByteBuffer = ByteBuffer.allocateDirect(MAX_W * MAX_H * 2)
        private val size = IntArray(2)

        /** The native code's answer to the last [frameAt] that gave no picture (0: none). */
        var lastError = 0
            private set

        /** Normally only the preceding keyframe. For a black keyframe, [precise] decodes up to [ms]. */
        fun frameAt(ms: Long, maxW: Int, maxH: Int, precise: Boolean = false): Bitmap? {
            val h = handle
            if (h == 0L) return null
            val w = maxW.coerceAtMost(MAX_W)
            val ht = maxH.coerceAtMost(MAX_H)
            buffer.clear()
            val timeout = if (precise) RETRY_TIMEOUT_MS else FRAME_TIMEOUT_MS
            lastError = nativeFrame(h, ms.coerceAtLeast(0L), w, ht, buffer, timeout, size, precise)
            if (lastError != 0) return null
            if (size[0] <= 0 || size[1] <= 0) return null
            val bmp = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.RGB_565)
            buffer.position(0)
            buffer.limit(size[0] * size[1] * 2)
            bmp.copyPixelsFromBuffer(buffer)
            return bmp
        }

        fun abort() {
            val h = handle
            if (h != 0L) nativeAbort(h)
        }

        fun close() {
            val h = handle
            handle = 0L
            if (h != 0L) nativeClose(h)
        }

        companion object {
            private const val MAX_W = 320
            private const val MAX_H = 180

            /**
             * Opens a link (with its request headers, through [proxy] if given) or a file path; null when it
             * can't be read. An https link needs [certificates], the file of trusted certificates.
             */
            fun open(
                url: String,
                headers: Map<String, String> = emptyMap(),
                proxy: String? = null,
                certificates: String? = null,
            ): Reader? {
                if (!available) return null
                val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value.orEmpty()
                val lines = headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
                    .entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
                val info = IntArray(3)
                val h = runCatching { nativeOpen(url, lines, ua, proxy.orEmpty(), certificates.orEmpty(), OPEN_TIMEOUT_MS, info) }.getOrDefault(0L)
                if (h == 0L) return null
                return Reader(h, info[0], info[1], info[2].toLong())
            }
        }
    }

    @JvmStatic private external fun nativeInit(): String?
    @JvmStatic private external fun nativeOpen(url: String, headers: String, userAgent: String, proxy: String, caFile: String, timeoutMs: Int, info: IntArray): Long
    @JvmStatic private external fun nativeFrame(handle: Long, ms: Long, maxW: Int, maxH: Int, dst: ByteBuffer, timeoutMs: Int, size: IntArray, precise: Boolean): Int
    @JvmStatic private external fun nativeAbort(handle: Long)
    @JvmStatic private external fun nativeClose(handle: Long)
}
