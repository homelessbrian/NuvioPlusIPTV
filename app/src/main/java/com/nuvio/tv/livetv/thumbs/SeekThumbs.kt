package com.nuvio.tv.livetv.thumbs

import com.nuvio.tv.livetv.inAppLanguage
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.record.LiveTvNotice
import androidx.media3.common.C
import androidx.media3.common.Format
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Limited-range YUV black (Y=16), RGB_565 rounding, and JPEG compression leave blank/black
 * frames with low non-zero channel values (e.g. #080808..#101010) rather than pure #000000.
 */
private const val NEAR_BLACK_CHANNEL_MAX = 16

private fun isVisibleThumbnailPixel(pixel: Int): Boolean =
    ((pixel ushr 16) and 0xff) > NEAR_BLACK_CHANNEL_MAX ||
        ((pixel ushr 8) and 0xff) > NEAR_BLACK_CHANNEL_MAX ||
        (pixel and 0xff) > NEAR_BLACK_CHANNEL_MAX

/** Check the small software bitmap off the UI thread. Keep even very dark pictures with detail. */
private fun Bitmap.look(): PictureLook {
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    return PictureLook.of(pixels)
}

private fun Bitmap.isBlackThumbnail(): Boolean {
    if (isVisibleThumbnailPixel(getPixel(width / 2, height / 2))) return false
    val row = IntArray(width)
    for (y in 0 until height) {
        getPixels(row, 0, width, 0, y, width, 1)
        if (row.any(::isVisibleThumbnailPixel)) return false
    }
    return true
}

/**
 * Whether picture state [state] is worth making now. 3 is a piece the fast reader couldn't read
 * while the video played: asked again once paused, when Android's reader may be used. A video
 * with several of those and no picture at all isn't read further while it plays.
 */
internal fun seekThumbWanted(state: Byte, playing: Boolean, made: Int, waiting: Int): Boolean = when (state.toInt()) {
    0 -> !playing || made > 0 || waiting < 8
    3 -> !playing
    else -> false
}

/** What [readWithin] got back in time; [value] is null when there was nothing to show. */
internal class Answer<T>(val value: T?)

/**
 * Runs [read] on a thread of its own and waits at most [millis]. Null when it hasn't come back:
 * the thread is left to finish by itself.
 */
internal fun <T> readWithin(millis: Long, read: () -> T?): Answer<T>? {
    val task = java.util.concurrent.FutureTask { read() }
    Thread(task, "SeekThumbCheck").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    return try {
        Answer(task.get(millis, java.util.concurrent.TimeUnit.MILLISECONDS))
    } catch (_: java.util.concurrent.TimeoutException) {
        null
    } catch (_: java.util.concurrent.ExecutionException) {
        Answer(null)
    }
}

/** Takes ownership of a newly decoded thumbnail. Only a fresh read gets one more attempt. */
internal fun Bitmap.usableThumbnail(retry: (() -> Bitmap?)? = null): Bitmap? {
    if (!isBlackThumbnail()) return this
    recycle()
    val next = retry?.invoke() ?: return null
    if (!next.isBlackThumbnail()) return next
    next.recycle()
    return null
}

/** What a player is showing now: from its video format. [transfer] is Media3's colour transfer. */
internal data class PlayingFormat(val mime: String, val width: Int, val height: Int, val transfer: Int?)

/** The playing video in words, for the report: size, codec and HDR type. */
internal fun seekThumbVideo(format: PlayingFormat?, width: Int, height: Int): String {
    val w = format?.width?.takeIf { it > 0 } ?: width
    val h = format?.height?.takeIf { it > 0 } ?: height
    val size = if (w > 0 && h > 0) "${w}x$h" else "size unknown"
    val codec = format?.mime?.substringAfter('/') ?: "codec unknown"
    val range = when {
        format == null -> "HDR type unknown"
        format.mime.equals("video/dolby-vision", ignoreCase = true) -> "Dolby Vision"
        format.transfer == C.COLOR_TRANSFER_ST2084 -> "HDR (PQ)"
        format.transfer == C.COLOR_TRANSFER_HLG -> "HDR (HLG)"
        format.transfer == null || format.transfer == Format.NO_VALUE -> "HDR type unknown"
        else -> "SDR"
    }
    return "$size $codec, $range"
}

/**
 * Seek thumbnails: small pictures of the video along the seek bar, made on this device from the
 * video file itself (no server support needed). The idea follows Nuvio Arc's seek thumbnails
 * (ysosrs123/NuvioTV-Fork, GPL-3.0); this is a lighter version built on Android's own frame
 * reader, so the video decoding happens in Android's media service rather than in the app's memory.
 *
 * Works on: one-file videos over HTTP (MP4, MKV and similar), streamed HLS links (read piece by
 * piece from their smallest version, see [SeekThumbsHls]), saved recordings and catch-up saved on
 * this device (their pieces), and HLS catch-up. Not on live TV, torrents, DASH or protected streams.
 *
 * One session per player ([Owner]); a new video replaces that player's session. Pictures are kept
 * small (about 240x135) in a size-capped folder in the app cache, plus a few in memory.
 */
object SeekThumbs {
    private const val TAG = "SeekThumbs"

    enum class Owner { MAIN, LIVE }

    sealed class Source {
        abstract val key: String
        /** A one-file video over HTTP. */
        data class Remote(val url: String, val headers: Map<String, String>, override val key: String) : Source()
        /** A one-file video on this device: a downloaded movie or episode (a file:// or content:// link). */
        data class Local(val uri: String, override val key: String) : Source()
        /** A saved recording (or a catch-up saved while it plays): its playlist of pieces on this device. */
        data class Recording(val playlist: File, override val key: String) : Source()
        /**
         * A streamed (HLS) link. With [programStartMs], times are placed by the stream's own clock
         * (catch-up that came as the live stream with rewind): time 0 is that clock time.
         */
        /**
         * Live TV's rewind buffer: pieces on this box, oldest dropping off as it rolls. Times are
         * counted from [anchorWallMs] (clock time); [firstPieceWallMs] is the clock time of the
         * first piece still in the list.
         */
        class Buffer(
            val playlist: File,
            override val key: String,
            val anchorWallMs: Long,
            val firstPieceWallMs: () -> Long?,
        ) : Source()
        data class Hls(
            val url: String,
            val headers: Map<String, String>,
            override val key: String,
            val programStartMs: Long? = null,
            val policy: com.nuvio.tv.livetv.stalker.StalkerMediaPolicy? = null,
        ) : Source()
    }

    /** What the player tells the engine about playback, read from the engine's own thread. */
    class Playback(
        val isPlaying: () -> Boolean,
        val positionMs: () -> Long,
        /** How far the player has loaded ahead of where it is. */
        val bufferedAheadMs: () -> Long,
        /** Meant to play but waiting for video (starting or loading): not a pause. */
        val isLoading: () -> Boolean = { false },
    )

    const val MSG_MAKING = "Making thumbnails…"
    const val MSG_SLOW = "Thumbnails are slow to load"
    const val MSG_LOW_MEMORY = "Thumbnails paused: low memory"
    const val MSG_LIVE = "No thumbnails for Live TV"
    const val MSG_STREAMED = "No thumbnails for DASH links"
    const val MSG_CATCHUP_SAVE = "Turn on Faster Catch-Up Skipping for thumbnails"
    const val MSG_PROTECTED = "This stream is protected: no thumbnails"
    const val MSG_TORRENT = "No thumbnails for torrents"
    const val MSG_ONE_DECODER = "No thumbnails: this TV needs its only video decoder for the video"
    const val MSG_YOUTUBE = "No thumbnails for YouTube videos"

    /** Nothing to say and no picture: the preview spot shows just the time. */
    const val MSG_NONE = ""

    /** What each player is showing now, for [SeekThumbDecoders] and the report. */
    private val playingFormats = java.util.concurrent.ConcurrentHashMap<Owner, PlayingFormat>()

    /** The players tell this what they're showing; thumbnails then check the TV has a decoder to spare. */
    fun playingFormat(owner: Owner, mime: String?, width: Int, height: Int, transfer: Int? = null) {
        if (mime == null) playingFormats.remove(owner)
        else playingFormats[owner] = PlayingFormat(mime, width, height, transfer)
    }

    const val THUMB_W = 240
    const val THUMB_H = 135
    private const val MB = 1024L * 1024L
    /** Pictures held in memory (RGB 565, ~65 KB each at 240x135): about 3 MB. */
    private const val MEMORY_BYTES = 3 * 1024 * 1024
    /** Below this much free room in the app's own memory, making thumbnails pauses. */
    private const val APP_HEADROOM_BYTES = 24L * MB
    private const val SEEK_ACTIVE_MS = 8_000L
    /** A saved recording or replay: how long it plays smoothly before thumbnails start being made. */
    private const val SETTLE_MS = 15_000L
    private const val FOUR_K = "4k|"
    /** Every COARSE-th picture is made first, so the whole bar soon has pictures to show. */
    private const val COARSE = 6
    /** How often Android's reader is asked about a spot the fast reader saw as black. */
    private const val MAX_CROSS_CHECKS = 6
    /** After this many black spots and no picture, the preview stops saying they're being made. */
    private const val QUIET_AFTER_BLACK = 8
    /** How long Android's reader gets to answer about a black spot. */
    private const val SECOND_OPINION_MS = 8_000L
    /** With no picture yet, how long one read may take before the preview says it is slow. */
    private const val FIRST_PICTURE_MS = 25_000L
    private val sessionIds = java.util.concurrent.atomic.AtomicInteger()

    /** Goes up whenever a picture is ready, so the preview redraws. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    /** Per player, the message the preview spot shows when it has no picture (null: none). */
    private val _messages = MutableStateFlow<Map<Owner, String?>>(emptyMap())
    val messages: StateFlow<Map<Owner, String?>> = _messages.asStateFlow()

    private val memory = object : LruCache<String, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val sessions = HashMap<Owner, Session>()
    /** Videos that can't make thumbnails (this app run), with why: not tried again every few seconds. */
    private val failed = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val loader = Executors.newSingleThreadExecutor { r -> Thread(r, "SeekThumbLoad").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    private fun setMessage(owner: Owner, message: String?) {
        val now = _messages.value
        if (now[owner] == message) return
        _messages.value = now + (owner to message)
    }

    /**
     * Starts (or keeps) thumbnails for [source] in [owner]'s player. Call again when the video's
     * size or settings change; the same video keeps its session and its pictures.
     */
    fun open(
        context: Context,
        owner: Owner,
        source: Source,
        durationMs: Long,
        videoHeight: Int,
        hdr: Boolean,
        playback: Playback,
        /** Where the source starts on the seek bar (catch-up that began partway into the show). */
        shiftMs: Long = 0L,
    ) {
        val app = context.applicationContext
        val settings = SeekThumbSettings.load(app)
        synchronized(sessions) {
            if (!settings.enabled || durationMs < 30_000L) {
                sessions.remove(owner)?.stop()
                setMessage(owner, null)
                return
            }
            // Streamed links are read from their smallest version: checked once that's known.
            if (!settings.include4k && source !is Source.Hls && (videoHeight > 1088 || hdr)) {
                sessions.remove(owner)?.stop()
                setMessage(owner, app.inAppLanguage().getString(R.string.iptv_thumbs_msg_4k_off))
                return
            }
            // The fast reader decodes on the CPU, so it never takes the playing video's decoder.
            if (!NativeThumbs.available) playingFormats[owner]?.let { (mime, w, h, _) ->
                if (!SeekThumbDecoders.safe(mime, w, h)) {
                    sessions.remove(owner)?.stop()
                    setMessage(owner, MSG_ONE_DECODER)
                    return
                }
            }
            (failed[source.key] ?: failed[FOUR_K + source.key]?.takeIf { !settings.include4k })?.let { reason ->
                sessions.remove(owner)?.stop()
                setMessage(owner, reason)
                return
            }
            val interval = intervalFor(durationMs)
            val existing = sessions[owner]
            if (existing != null && existing.source.key == source.key && existing.intervalMs == interval &&
                existing.alive && existing.covers(durationMs) && existing.mode == settings.whenToMake &&
                existing.shiftMs == shiftMs) {
                existing.playback = playback
                existing.source = source
                existing.durationMs = durationMs
                return
            }
            sessions.remove(owner)?.stop()
            val s = Session(app, owner, source, durationMs, interval, playback, settings.whenToMake, shiftMs, settings.include4k)
            sessions[owner] = s
            setMessage(owner, MSG_MAKING)
            s.start()
        }
    }

    /** No thumbnails for what [owner]'s player is playing now; [reason] is shown in the preview spot. */
    fun unsupported(owner: Owner, reason: String) {
        synchronized(sessions) { sessions.remove(owner)?.stop() }
        setMessage(owner, reason)
    }

    /** The player stopped or moved on: its session ends (saved pictures stay). */
    fun close(owner: Owner) {
        synchronized(sessions) { sessions.remove(owner)?.stop() }
        setMessage(owner, null)
    }

    /** The user is seeking to [positionMs]: pictures there are made first. */
    fun want(owner: Owner, positionMs: Long) {
        val s = synchronized(sessions) { sessions[owner] } ?: return
        s.want(positionMs)
    }

    /**
     * The picture for [positionMs], or null while there is none (yet). Never blocks. [reach] is how
     * many pictures away one may be borrowed from: 0 asks for this spot's own picture only.
     */
    fun frame(owner: Owner, positionMs: Long, reach: Int = 4): Bitmap? {
        val s = synchronized(sessions) { sessions[owner] } ?: return null
        return s.frame(positionMs, reach)
    }

    /** Whether this spot's own picture is already made (in memory or saved), loaded yet or not. */
    fun made(owner: Owner, positionMs: Long): Boolean {
        val s = synchronized(sessions) { sessions[owner] } ?: return false
        return s.made(positionMs)
    }

    /**
     * The clock time the seek bar's pictures count from, for Live TV's rewind buffer (null for
     * everything else, which counts from the start of the bar).
     */
    fun origin(owner: Owner): Long? =
        synchronized(sessions) { (sessions[owner]?.source as? Source.Buffer)?.anchorWallMs }

    /** Whether [owner]'s player has a working session (pictures can come). */
    fun active(owner: Owner): Boolean = synchronized(sessions) { sessions[owner]?.alive == true }

    /** Spacing of the pictures: about 300 over the video, 10 s to 60 s apart. */
    internal fun intervalFor(durationMs: Long): Long =
        ((durationMs / 300L).coerceIn(10_000L, 60_000L) / 1000L) * 1000L

    // ------------------------------------------------------------------ storage

    private fun root(context: Context): File = File(context.applicationContext.cacheDir, "seek_thumbs")

    /** How much the saved thumbnails take up, in bytes. Reads the folder: not on the main thread. */
    fun savedBytes(context: Context): Long =
        root(context).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Deletes every saved thumbnail. Players playing now keep going and make new ones. */
    fun clearAll(context: Context) {
        synchronized(sessions) { sessions.values.forEach { it.forgetSaved() } }
        memory.evictAll()
        failed.clear()
        root(context).listFiles()?.forEach { it.deleteRecursively() }
        _version.value++
    }

    /** Keeps the folder under the storage limit: the titles used longest ago go first. */
    internal fun trim(context: Context, keep: File?) {
        val limit = SeekThumbSettings.load(context).storageMb * MB
        val dirs = root(context).listFiles()?.filter { it.isDirectory } ?: return
        val sized = dirs.map { d -> Triple(d, d.lastModified(), d.listFiles()?.sumOf { it.length() } ?: 0L) }
        var total = sized.sumOf { it.third }
        if (total <= limit) return
        for ((d, _, size) in sized.sortedBy { it.second }) {
            if (total <= limit) break
            if (d == keep) continue
            d.deleteRecursively()
            total -= size
        }
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    /** Memory is short (Android's own warning, or little room left in the app's memory). */
    private fun memoryTight(context: Context): String? {
        val rt = Runtime.getRuntime()
        val headroom = rt.maxMemory() - (rt.totalMemory() - rt.freeMemory())
        if (headroom < APP_HEADROOM_BYTES) return "app memory ${headroom / MB} MB free"
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return if (mi.lowMemory) "device memory ${mi.availMem / MB} MB free" else null
    }

    // ------------------------------------------------------------------ one video

    private class Piece(val name: String, val startMs: Long, val durMs: Long)
    private class PieceList(val modified: Long, val pieces: List<Piece>, val initName: String?, val file: File)

    private class Session(
        val context: Context,
        val owner: Owner,
        @Volatile var source: Source,
        @Volatile var durationMs: Long,
        val intervalMs: Long,
        @Volatile var playback: Playback,
        val mode: SeekThumbSettings.When,
        val shiftMs: Long,
        val include4k: Boolean,
    ) {
        @Volatile var alive = true
        private val lock = Object()
        // A recording still being made gets room to grow (4 hours more) before a new session is needed.
        private val count = ((durationMs + if (source is Source.Recording || source is Source.Buffer) 4 * 3_600_000L else 0L) / intervalMs + 1)
            .toInt().coerceAtMost(3_000)
        /** 0: not tried, 1: saved, 2: tried, no picture, 3: tried while playing (see [seekThumbWanted]). */
        private val state = ByteArray(count)
        private val dir = File(root(context), sha1(source.key + "|" + intervalMs))
        private val loading = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Int, Boolean>())
        @Volatile private var target = -1
        @Volatile private var lastSeekAt = 0L
        private var retriever: MediaMetadataRetriever? = null
        /** What [retriever] reads from in the VPN's HTTP modes. */
        private var routed: RoutedMediaData? = null
        /** The fast reader (NativeThumbs); dropped for Android's reader if it can't read this video. */
        @Volatile private var native: NativeThumbs.Reader? = null
        /** How a link is read under the VPN, for as long as the VPN settings stay the same. */
        private var route: ThumbRoute? = null
        private var nativeOff = !NativeThumbs.available
        /** The trusted certificates the MPV library ships, put on the box for its player and for ours. */
        private val certificates: String? by lazy {
            runCatching {
                `is`.xyz.mpv.Utils.copyAssets(context)
                File(context.filesDir, "cacert.pem").takeIf { it.length() > 0 }?.path
            }.getOrNull()
        }
        private var nativeMade = 0
        private var nativeMisses = 0
        @Volatile private var made = 0
        private var misses = 0
        private var failures = 0
        private var lowMemoryNoted = false
        private val id = sessionIds.incrementAndGet()
        private val diagnostics = SeekThumbDiagnostics(
            keep = { counts -> LiveTvLoadReport.keepThumbnailLine(id, "${summary()}: $counts") },
            log = LiveTvLoadReport::add,
        )
        /** The video's size as the fast reader opened it. */
        private var videoWidth = 0
        private var videoHeight = 0
        private var crossChecks = 0
        private var switchedForBlack = false
        /** Spots that came out black while there's still no picture. */
        private val blackSpots = mutableListOf<Int>()
        private val firstWait = SeekThumbWait()
        private val watchdog = android.os.Handler(android.os.Looper.getMainLooper())
        private val tooSlow = Runnable { sayItIsSlow() }
        /** Which reader made the last picture, or why there is none. For the report. */
        private var readerNote = ""
        /** The last picture was left for a pause, and how many have been. */
        private var leftForPause = false
        private var waiting = 0
        private var pieceList: PieceList? = null
        private var hls: SeekThumbsHls? = null
        /** A downloaded file kept open while this video's pictures are made (content:// links). */
        private var localFd: android.os.ParcelFileDescriptor? = null
        private val thread = Thread({ run() }, "SeekThumbs-$owner").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 }

        fun start() = thread.start()

        /** A recording that's still growing gets a new session once it outgrows this one. */
        fun covers(d: Long): Boolean = d / intervalMs + 1 <= count

        fun stop() {
            alive = false
            native?.abort()
            synchronized(lock) { lock.notifyAll() }
        }

        fun forgetSaved() {
            synchronized(state) { for (i in state.indices) if (state[i] == 1.toByte()) state[i] = 0 }
        }

        private fun index(positionMs: Long): Int =
            (positionMs.toDouble() / intervalMs).roundToLong().toInt().coerceIn(0, count - 1)

        private fun memKey(i: Int) = dir.name + ":" + i

        fun want(positionMs: Long) {
            target = index(positionMs)
            lastSeekAt = SystemClock.elapsedRealtime()
            synchronized(lock) { lock.notifyAll() }
        }

        fun made(positionMs: Long): Boolean {
            val i = index(positionMs)
            return state[i] == 1.toByte() || memory.get(memKey(i)) != null
        }

        fun frame(positionMs: Long, reach: Int): Bitmap? {
            val i = index(positionMs)
            memory.get(memKey(i))?.let { return it }
            if (state[i] == 1.toByte()) load(i)
            // A neighbour that's already in memory, while this one loads or is made.
            for (d in 1..reach) {
                memory.get(memKey(i - d))?.let { return it }
                memory.get(memKey(i + d))?.let { return it }
                if (d <= 2) {
                    if (i - d >= 0 && state[i - d] == 1.toByte()) load(i - d)
                    if (i + d < count && state[i + d] == 1.toByte()) load(i + d)
                }
            }
            return null
        }

        private fun load(i: Int) {
            if (!loading.add(i)) return
            loader.execute {
                try {
                    val f = File(dir, "$i.jpg")
                    val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                    val decoded = BitmapFactory.decodeFile(f.path, opts)
                    val remote = source is Source.Remote || source is Source.Local
                    val cached = if (remote) decoded?.usableThumbnail() else decoded
                    if (cached != null) {
                        diagnostics.picture(seekThumbTime(i * intervalMs), "the saved folder", cached.look())
                        memory.put(memKey(i), cached)
                        _version.value++
                    } else if (remote && alive && state[i] == 1.toByte()) {
                        // Older versions saved black keyframes as finished pictures. Repair on demand.
                        f.delete()
                        state[i] = 0
                        synchronized(lock) { lock.notifyAll() }
                    }
                } catch (_: Throwable) {
                } finally {
                    loading.remove(i)
                }
            }
        }

        private fun waitFor(ms: Long) {
            synchronized(lock) { if (alive) lock.wait(ms) }
        }

        private fun run() {
            try {
                dir.mkdirs()
                dir.setLastModified(System.currentTimeMillis())
                dir.listFiles()?.forEach { f ->
                    f.name.removeSuffix(".jpg").toIntOrNull()?.let { if (it in 0 until count) state[it] = 1 }
                }
                trim(context, dir)
                val saved = state.count { it == 1.toByte() }
                val kind = when (source) {
                    is Source.Recording -> "recording"
                    is Source.Remote -> "video file"
                    is Source.Local -> "downloaded file"
                    is Source.Hls -> "streamed link"
                    is Source.Buffer -> "rewind buffer"
                }
                val reader = if (NativeThumbs.available) "fast reader" else "Android's reader (${NativeThumbs.problem})"
                LiveTvLoadReport.add("Seek thumbnails: on for this $kind (one every ${intervalMs / 1000} s, $saved of $count already saved, ${mode.label.lowercase()}, $reader)")
                if (saved > 0) {
                    setMessage(owner, MSG_MAKING)
                    // A preview requested before the directory scan can now load and check its JPEG.
                    _version.value++
                }
                while (alive) {
                    val next = pick()
                    if (next < 0) { diagnostics.totals(); waitFor(1_000); continue }
                    memoryTight(context)?.let { why -> lowMemory(why); waitFor(5_000); continue }
                    if (lowMemoryNoted) setMessage(owner, firstWait.message)
                    val urgent = next == target || abs(next - target) <= 2 && seeking()
                    if (!make(next)) break
                    if (!urgent) waitFor(
                        when {
                            playback.isLoading() -> 1_000
                            // A saved recording or replay is read from the same drive as the video: gently.
                            playback.isPlaying() -> if (source is Source.Recording || source is Source.Local) 2_000 else 1_000
                            else -> 250
                        }
                    )
                }
            } catch (t: Throwable) {
                Log.w(TAG, "thumbnails stopped: ${t.javaClass.simpleName}")
                fail("Thumbnails stopped working for this video")
            } finally {
                diagnostics.totals()
                val r = retriever
                retriever = null
                runCatching { routed?.close() }
                routed = null
                runCatching { r?.release() }
                val n = native
                native = null
                runCatching { n?.close() }
                route?.close()
                route = null
                val fd = localFd
                localFd = null
                runCatching { fd?.close() }
                if (made > 0) runCatching { trim(context, dir) }
            }
        }

        private fun seeking() = SystemClock.elapsedRealtime() - lastSeekAt < SEEK_ACTIVE_MS

        /** Since when the video has been playing without stopping to load (0: not now). */
        @Volatile private var steadySince = 0L

        /** The next picture to make, or -1 when there's nothing to do right now. */
        private fun pick(): Int {
            val t = target
            val playing = playback.isPlaying() || playback.isLoading()
            fun wanted(i: Int) = seekThumbWanted(state[i], playing, made, waiting)
            if (t >= 0 && seeking()) {
                // Where the user is seeking, then the pictures either side of it.
                for (d in 0..3) {
                    if (t + d < count && wanted(t + d)) return t + d
                    if (d > 0 && t - d >= 0 && wanted(t - d)) return t - d
                }
            }
            // A commercial check under way gets the box to itself: only what's being sought is made.
            if (com.nuvio.tv.livetv.record.RecordingCommercials.scanning.value != null &&
                !com.nuvio.tv.livetv.record.RecordingCommercials.scanPaused.value) return -1
            val p = playback
            // Loading or starting isn't paused: the video needs the drive and the decoder then.
            if (p.isLoading()) { steadySince = 0L; return -1 }
            val paused = !p.isPlaying()
            val now = SystemClock.elapsedRealtime()
            if (paused) steadySince = 0L else if (steadySince == 0L) steadySince = now
            // A saved recording or replay: nothing made until it has played smoothly for a while.
            if (source is Source.Recording && !paused && now - steadySince < SETTLE_MS) return -1
            val allowed = when (mode) {
                SeekThumbSettings.When.SEEKING -> paused || seeking()
                SeekThumbSettings.When.WATCHING -> paused || seeking() || p.bufferedAheadMs() >= 30_000L
                SeekThumbSettings.When.RIGHT_AWAY -> paused || seeking() || p.bufferedAheadMs() >= 15_000L
            }
            if (!allowed) return -1
            if (mode == SeekThumbSettings.When.RIGHT_AWAY) {
                for (i in 0 until count) if (wanted(i)) return i
                return -1
            }
            // Outwards from where you are (or were seeking), nearer first: first one in every
            // COARSE (so the whole bar soon has something near), then the rest.
            val from = if (seeking() && t >= 0) t else index(p.positionMs())
            for (d in 0 until count) {
                val a = from + d
                val b = from - d
                if (a < count && a % COARSE == 0 && wanted(a)) return a
                if (d > 0 && b >= 0 && b % COARSE == 0 && wanted(b)) return b
                if (a >= count && b < 0) break
            }
            for (d in 0 until count) {
                val a = from + d
                val b = from - d
                if (a < count && wanted(a)) return a
                if (d > 0 && b >= 0 && wanted(b)) return b
                if (a >= count && b < 0) break
            }
            return -1
        }

        private fun lowMemory(why: String) {
            setMessage(owner, MSG_LOW_MEMORY)
            if (lowMemoryNoted) return
            lowMemoryNoted = true
            LiveTvLoadReport.add("Seek thumbnails: paused to keep playback smooth ($why)")
            LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_thumbs_notice_paused_low_memory))
            SeekThumbSettings.update(context) { it.copy(lastLowMemoryAt = System.currentTimeMillis()) }
        }

        private fun fail(reason: String, key: String = source.key) {
            alive = false
            failed[key] = reason
            LiveTvLoadReport.add("Seek thumbnails: $reason")
            setMessage(owner, reason)
        }

        /** Makes picture [i]. False when this video can't make pictures at all (the session ends). */
        private fun make(i: Int): Boolean {
            val atMs = (i * intervalMs).coerceAtMost((durationMs - 1_000L).coerceAtLeast(0L)).coerceAtLeast(if (i == 0) 1_000L else 0L)
            // In the source's own time (catch-up that began partway in starts later on the bar).
            val srcMs = atMs - shiftMs
            if (srcMs < 0L) { state[i] = 2; return true }
            // The rewind buffer: where that time is in the pieces still kept (older ones dropped off).
            val bufferMs = (source as? Source.Buffer)?.let { b ->
                val first = b.firstPieceWallMs() ?: return true
                b.anchorWallMs + srcMs - first
            }
            if (bufferMs != null && bufferMs < 0L) { state[i] = 2; return true }
            val s = source
            readerNote = "no frame at that time"
            leftForPause = false
            if (made == 0) watchdog.postDelayed(tooSlow, FIRST_PICTURE_MS)
            val bmp = try {
                when (s) {
                    is Source.Remote -> remoteFrame(s, srcMs)
                    is Source.Local -> localFrame(s, srcMs)
                    is Source.Recording -> recordingFrame(s.playlist, srcMs)
                    is Source.Buffer -> recordingFrame(s.playlist, bufferMs ?: return true)
                    is Source.Hls -> hlsFrame(s, srcMs)
                }
            } catch (e: IllegalArgumentException) {
                failures++
                readerNote = e.javaClass.simpleName
                null
            } catch (e: RuntimeException) {
                readerNote = e.javaClass.simpleName
                failures++
                null
            } finally {
                watchdog.removeCallbacks(tooSlow)
            }
            if (!alive) { bmp?.recycle(); return false }
            if (bmp == null) {
                val list = (source as? Source.Recording)?.playlist ?: (source as? Source.Buffer)?.playlist
                if (list != null && beyondRecorded(list, bufferMs ?: srcMs)) {
                    // Past the end: a recording still being made gets it later; a finished one never will.
                    if (System.currentTimeMillis() - list.lastModified() > 30_000L) state[i] = 2
                    else waitFor(5_000)
                    return true
                }
                if (leftForPause) {
                    // Not a miss: Android's reader hasn't had its turn.
                    state[i] = 3
                    waiting++
                    diagnostics.missing(seekThumbTime(atMs), readerNote)
                    return true
                }
                state[i] = 2
                misses++
                diagnostics.missing(seekThumbTime(atMs), readerNote)
                if (!alive) return false
                if (failures >= 3 && made == 0) { fail("The server didn't send thumbnail pictures"); return false }
                if (misses >= 8 && made == 0) { fail("This video's format can't make thumbnails on this device"); return false }
                return true
            }
            failures = 0
            if (made == 0) watchdog.postDelayed(tooSlow, FIRST_PICTURE_MS)
            var small = if (s is Source.Remote || s is Source.Local) {
                fit(bmp).usableThumbnail {
                    // Another keyframe seek can land on the same black frame. Try a nearby
                    // picture between keyframes, stepping back instead at the end of the file.
                    val offset = if (atMs + 1_000L < durationMs) 1_000L else -1_000L
                    val near = (srcMs + offset).coerceAtLeast(0L)
                    try {
                        if (!alive) null
                        else if (s is Source.Local) localFrame(s, near, precise = true)?.let(::fit)
                        else remoteFrame(s as Source.Remote, near, precise = true)?.let(::fit)
                    } catch (_: RuntimeException) {
                        null
                    }
                }
            } else fit(bmp)
            watchdog.removeCallbacks(tooSlow)
            if (small == null && alive) small = otherReaderFrame(s, srcMs)
            if (!alive) { small?.recycle(); return false }
            if (small == null) {
                // A fade to black isn't a decoder failure. Leave room for a neighbouring picture.
                state[i] = 2
                diagnostics.dropped(seekThumbTime(atMs), readerNote)
                if (made == 0) {
                    blackSpots.add(i)
                    if (blackSpots.size >= QUIET_AFTER_BLACK || state.all { it == 2.toByte() }) stopSayingMaking()
                }
                return true
            }
            try {
                File(dir, "$i.jpg.tmp").let { tmp ->
                    tmp.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 78, it) }
                    tmp.renameTo(File(dir, "$i.jpg"))
                }
            } catch (_: Throwable) {
            }
            state[i] = 1
            diagnostics.picture(seekThumbTime(atMs), readerNote, small.look())
            memory.put(memKey(i), small)
            made++
            if (made % 50 == 0) runCatching { trim(context, dir) }
            if (made == 1) {
                firstWait.picture()
                blackSpots.clear()
                setMessage(owner, MSG_MAKING)
            }
            _version.value++
            return true
        }

        private fun fit(b: Bitmap): Bitmap {
            if (b.width <= THUMB_W && b.height <= THUMB_H && b.config == Bitmap.Config.RGB_565) return b
            val scale = minOf(THUMB_W.toFloat() / b.width, THUMB_H.toFloat() / b.height).coerceAtMost(1f)
            val w = (b.width * scale).toInt().coerceAtLeast(1)
            val h = (b.height * scale).toInt().coerceAtLeast(1)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
            android.graphics.Canvas(out).drawBitmap(b, null, android.graphics.Rect(0, 0, w, h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            if (out !== b) b.recycle()
            return out
        }

        private fun grab(r: MediaMetadataRetriever, atUs: Long, option: Int = MediaMetadataRetriever.OPTION_CLOSEST_SYNC): Bitmap? =
            if (Build.VERSION.SDK_INT >= 27) {
                if (Build.VERSION.SDK_INT >= 30) {
                    val params = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.RGB_565 }
                    r.getScaledFrameAtTime(atUs, option, THUMB_W, THUMB_H, params)
                } else {
                    r.getScaledFrameAtTime(atUs, option, THUMB_W, THUMB_H)
                }
            } else {
                r.getFrameAtTime(atUs, option)
            }

        private fun remoteFrame(s: Source.Remote, atMs: Long, precise: Boolean = false): Bitmap? {
            val way = routeTo(s.url)
            if (way == null) {
                stopSayingMaking()
                return null
            }
            return fileFrame(s.url, s.headers, atMs, precise, way.proxy) { it.setDataSource(s.url, s.headers) }
        }

        /** The route to [url], opened again after the VPN settings change. Null: don't read it. */
        private fun routeTo(url: String): ThumbRoute? {
            route?.let { if (it.current) return it }
            // Readers opened on the old route must not stay on it.
            val oldNative = native
            native = null
            runCatching { oldNative?.close() }
            val oldRetriever = retriever
            retriever = null
            runCatching { routed?.close() }
            routed = null
            runCatching { oldRetriever?.release() }
            route?.close()
            nativeOff = !NativeThumbs.available
            return ThumbRoute.open(context, url).also { route = it }
        }

        /**
         * A downloaded file on this box (internal storage or a USB drive). A content:// link is
         * opened once and read through its file descriptor, by both readers.
         */
        private fun localFrame(s: Source.Local, atMs: Long, precise: Boolean = false): Bitmap? {
            val uri = android.net.Uri.parse(s.uri)
            if (uri.scheme.equals("content", true)) {
                val fd = localFd ?: runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
                if (fd == null) {
                    fail("This video couldn't be opened for thumbnails")
                    return null
                }
                localFd = fd
                return fileFrame("/proc/self/fd/${fd.fd}", emptyMap(), atMs, precise) { it.setDataSource(fd.fileDescriptor) }
            }
            val path = uri.path?.takeIf { it.isNotBlank() } ?: s.uri.removePrefix("file://")
            return fileFrame(path, emptyMap(), atMs, precise) { it.setDataSource(path) }
        }

        private fun fileFrame(
            url: String,
            headers: Map<String, String>,
            atMs: Long,
            precise: Boolean,
            proxy: String? = null,
            openAndroid: (MediaMetadataRetriever) -> Unit,
        ): Bitmap? {
            if (!nativeOff) {
                val reader = native ?: NativeThumbs.Reader.open(url, headers, proxy, certificates)?.also { r ->
                    native = r
                    videoWidth = r.width
                    videoHeight = r.height
                    if (!include4k && (r.height > 1088 || r.width > 1920)) {
                        fail(context.inAppLanguage().getString(R.string.iptv_thumbs_msg_4k_off), FOUR_K + source.key)
                        return null
                    }
                }
                if (reader == null) {
                    if (!alive) return null
                    nativeOff = true
                    LiveTvLoadReport.add("Seek thumbnails: the fast reader couldn't open this video, using Android's")
                } else {
                    val bmp = reader.frameAt(atMs, THUMB_W, THUMB_H, precise)
                    readerNote = if (bmp != null) "the fast reader" else "fast reader error ${reader.lastError}"
                    if (precise) return bmp
                    if (bmp != null) { nativeMade++; return bmp }
                    if (!alive) return null
                    nativeMisses++
                    if (nativeMade == 0 && nativeMisses >= 3) {
                        nativeOff = true
                        native = null
                        runCatching { reader.close() }
                        LiveTvLoadReport.add("Seek thumbnails: the fast reader got no pictures from this video, using Android's")
                    } else {
                        return null
                    }
                }
            }
            // Android's reader may need the TV's video decoder: not when the playing video needs the only one.
            playingFormats[owner]?.let { (mime, w, h, _) ->
                if (!SeekThumbDecoders.safe(mime, w, h)) {
                    fail(MSG_ONE_DECODER)
                    return null
                }
            }
            val r = retriever ?: try {
                MediaMetadataRetriever().also { made ->
                    // It can't be given the VPN's proxy, so it is handed the data instead.
                    if (proxy != null) made.setDataSource(RoutedMediaData(url, headers).also { routed = it })
                    else openAndroid(made)
                }.also { retriever = it }
            } catch (e: Exception) {
                fail("This video couldn't be opened for thumbnails")
                return null
            }
            val option = if (precise) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            val bmp = grab(r, atMs * 1000L, option)
            readerNote = if (bmp != null) "Android's reader" else "Android's reader gave no frame"
            return bmp
        }

        /**
         * The fast reader has only given black pictures: asks Android's reader for the same spot.
         * If that one shows something, it's used from here on and the black spots are made again.
         * Asked a few times only, so a video that really starts in the dark costs little, and not
         * again once it hasn't answered in time.
         */
        private fun otherReaderFrame(s: Source, srcMs: Long): Bitmap? {
            if (made > 0 || nativeOff || native == null || crossChecks >= MAX_CROSS_CHECKS) return null
            if (s is Source.Remote && route?.proxy != null) return null
            playingFormats[owner]?.let { (mime, w, h, _) -> if (!SeekThumbDecoders.safe(mime, w, h)) return null }
            crossChecks++
            val answer = readWithin(SECOND_OPINION_MS) { askAndroid(s, srcMs) }
            if (answer == null) {
                crossChecks = MAX_CROSS_CHECKS
                LiveTvLoadReport.add("Seek thumbnails: Android's reader didn't answer in ${SECOND_OPINION_MS / 1000} s, not asked again")
                stopSayingMaking()
                return null
            }
            val bmp = answer.value ?: return null
            nativeOff = true
            val old = native
            native = null
            runCatching { old?.close() }
            switchedForBlack = true
            readerNote = "Android's reader"
            blackSpots.forEach { state[it] = 0 }
            blackSpots.clear()
            LiveTvLoadReport.add("Seek thumbnails: the fast reader's pictures were black and Android's aren't, using Android's")
            return bmp
        }

        /**
         * One picture from a retriever of its own: it can block for good inside the TV's decoder,
         * so it isn't the session's and nothing waits for it but [readWithin].
         */
        private fun askAndroid(s: Source, atMs: Long): Bitmap? {
            val r = MediaMetadataRetriever()
            var fd: android.os.ParcelFileDescriptor? = null
            return try {
                when (s) {
                    is Source.Remote -> r.setDataSource(s.url, s.headers)
                    is Source.Local -> {
                        val uri = android.net.Uri.parse(s.uri)
                        if (uri.scheme.equals("content", true)) {
                            fd = context.contentResolver.openFileDescriptor(uri, "r")
                            r.setDataSource(fd!!.fileDescriptor)
                        } else {
                            r.setDataSource(uri.path?.takeIf { it.isNotBlank() } ?: s.uri.removePrefix("file://"))
                        }
                    }
                    else -> return null
                }
                // The same keyframe the fast reader saw, so the two can be compared.
                grab(r, atMs * 1000L, MediaMetadataRetriever.OPTION_PREVIOUS_SYNC)?.let(::fit)?.usableThumbnail()
            } catch (_: Exception) {
                null
            } finally {
                runCatching { r.release() }
                runCatching { fd?.close() }
            }
        }

        /** No picture and none in sight: the preview shows just the time until one comes. */
        private fun stopSayingMaking() {
            if (!alive || made > 0) return
            firstWait.nothingInSight()
            setMessage(owner, MSG_NONE)
        }

        /** The first picture is taking too long: the preview says so, and reading goes on. */
        private fun sayItIsSlow() {
            if (!alive || made > 0 || !firstWait.slow()) return
            setMessage(owner, MSG_SLOW)
            LiveTvLoadReport.add("Seek thumbnails: no picture after ${FIRST_PICTURE_MS / 1000} s, still trying")
        }

        /** This video and how its pictures are read, for the report's summary line. */
        private fun summary(): String {
            val reader = when {
                source !is Source.Remote && source !is Source.Local -> if (NativeThumbs.available) "fast reader first" else "Android's reader"
                switchedForBlack -> "Android's reader (the fast reader's pictures were black)"
                nativeOff -> "Android's reader"
                else -> "fast reader"
            }
            return "${seekThumbVideo(playingFormats[owner], videoWidth, videoHeight)}, $reader"
        }

        // -------------------------------------------------------------- streamed links

        private fun hlsFrame(s: Source.Hls, srcMs: Long): Bitmap? {
            val reader = hls ?: try {
                SeekThumbsHls(s.url, s.headers, s.policy).also { r ->
                    if (s.programStartMs != null && !r.hasClock()) {
                        fail("No thumbnails for this catch-up stream")
                        return null
                    }
                    if (!include4k && (r.height > 1088 || r.hdr)) {
                        fail(context.inAppLanguage().getString(R.string.iptv_thumbs_msg_4k_off), FOUR_K + source.key)
                        return null
                    }
                    hls = r
                }
            } catch (e: SeekThumbsHls.Unsupported) {
                fail(e.message ?: MSG_PROTECTED)
                return null
            } catch (e: java.io.IOException) {
                failures++
                return null
            }
            val tmp = File(dir, "piece.tmp")
            return try {
                val within = (if (s.programStartMs != null) reader.pieceAt(null, s.programStartMs + srcMs, tmp)
                    else reader.pieceAt(srcMs, null, tmp))
                if (within == null) {
                    readerNote = "the stream has no piece at that time"
                    return null
                }
                pieceFrame(tmp, within.coerceAtLeast(0L))
            } catch (e: SeekThumbsHls.Unsupported) {
                fail(e.message ?: MSG_PROTECTED)
                null
            } catch (e: java.io.IOException) {
                failures++
                // Only our own "HTTP 404" text: other network messages can contain the link.
                readerNote = "piece download failed (" +
                    (e.message?.takeIf { it.startsWith("HTTP ") } ?: e.javaClass.simpleName) + ")"
                null
            } finally {
                tmp.delete()
            }
        }

        // -------------------------------------------------------------- recordings

        private fun pieces(listFile: File): PieceList? {
            // Pieces saved with separate sound: the list points at the picture's own list.
            var playlist = listFile
            var text = runCatching { playlist.readText() }.getOrNull() ?: return null
            if (text.contains("#EXT-X-STREAM-INF")) {
                val video = text.lineSequence().map { it.trim() }.dropWhile { !it.startsWith("#EXT-X-STREAM-INF") }
                    .drop(1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return null
                playlist = File(listFile.parentFile, video)
                text = runCatching { playlist.readText() }.getOrNull() ?: return null
            }
            val modified = playlist.lastModified()
            pieceList?.let { if (it.modified == modified && it.file == playlist) return it }
            val out = ArrayList<Piece>()
            var init: String? = null
            var dur = 0.0
            var at = 0L
            for (raw in text.lineSequence()) {
                val l = raw.trim()
                when {
                    l.startsWith("#EXT-X-MAP:") -> init = Regex("""URI="([^"]+)"""").find(l)?.groupValues?.get(1)
                    l.startsWith("#EXTINF:") -> dur = l.removePrefix("#EXTINF:").substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                    l.isNotEmpty() && !l.startsWith("#") -> {
                        val ms = (dur * 1000).toLong()
                        out.add(Piece(l, at, ms))
                        at += ms
                        dur = 0.0
                    }
                }
            }
            return PieceList(modified, out, init, playlist).also { pieceList = it }
        }

        private fun beyondRecorded(playlist: File, atMs: Long): Boolean {
            val list = pieces(playlist) ?: return true
            val end = list.pieces.lastOrNull()?.let { it.startMs + it.durMs } ?: 0L
            return atMs >= end
        }

        private fun recordingFrame(playlist: File, atMs: Long): Bitmap? {
            val list = pieces(playlist) ?: return null
            val piece = list.pieces.lastOrNull { it.startMs <= atMs } ?: return null
            if (atMs >= piece.startMs + piece.durMs + 1_000) return null
            val folder = playlist.parentFile ?: return null
            val file = File(folder, piece.name)
            if (!file.exists()) return null
            // Pieces with a separate start file (fMP4): read as one file with it in front.
            val readFrom: File = list.initName?.let { initName ->
                val init = File(folder, initName)
                if (!init.exists()) return null
                File(dir, "piece.tmp").also { tmp ->
                    tmp.outputStream().use { o ->
                        init.inputStream().use { it.copyTo(o) }
                        file.inputStream().use { it.copyTo(o) }
                    }
                }
            } ?: file
            return try {
                pieceFrame(readFrom, (atMs - piece.startMs).coerceAtLeast(0L))
            } finally {
                if (readFrom !== file) readFrom.delete()
            }
        }

        /** A picture from one saved piece: the fast reader first (CPU), then Android's. */
        private fun pieceFrame(file: File, withinMs: Long): Bitmap? {
            var fast = "not available"
            if (NativeThumbs.available) {
                fast = "couldn't open the piece"
                NativeThumbs.Reader.open(file.path)?.let { reader ->
                    try {
                        reader.frameAt(withinMs, THUMB_W, THUMB_H)?.let {
                            readerNote = "the fast reader"
                            return it
                        }
                        fast = "error ${reader.lastError}"
                        reader.frameAt(0L, THUMB_W, THUMB_H)?.let {
                            readerNote = "the fast reader (start of the piece instead, $fast)"
                            return it
                        }
                    } finally {
                        reader.close()
                    }
                }
            }
            // Android's reader uses the TV's video decoder, the one playing the video: only while
            // paused, or on boxes where the fast reader isn't there at all. Otherwise skipped.
            if (NativeThumbs.available && (playback.isPlaying() || playback.isLoading())) {
                readerNote = "fast reader $fast; Android's reader not used while the video plays"
                leftForPause = true
                return null
            }
            val r = MediaMetadataRetriever()
            return try {
                r.setDataSource(file.path)
                val bmp = grab(r, withinMs * 1000L) ?: grab(r, 0L) ?: r.frameAtTime
                readerNote = if (bmp != null) "Android's reader (fast reader $fast)"
                    else "Android's reader gave no frame (fast reader $fast)"
                bmp
            } finally {
                runCatching { r.release() }
            }
        }
    }
}
