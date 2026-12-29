package com.nuvio.tv.ui.screens.player.seekpreview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Stored Seekr API key (Settings > Playback > Seek Thumbnails). */
internal object SeekrKeyPrefs {
    private const val PREFS = "nuvio_seekr_prefs"
    private const val KEY_API_KEY = "api_key"
    private val DEFAULT_API_KEY = com.nuvio.tv.BuildConfig.SEEKR_API_KEY

    private val _apiKey = MutableStateFlow(DEFAULT_API_KEY)
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context): String {
        if (loaded) return _apiKey.value
        synchronized(this) {
            if (loaded) return _apiKey.value
            val stored = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_API_KEY, null)
                .orEmpty()
                .trim()
                .ifEmpty { DEFAULT_API_KEY }
            _apiKey.value = stored
            loaded = true
            return stored
        }
    }

    fun save(context: Context, key: String) {
        val trimmed = key.trim()
        _apiKey.value = trimmed
        loaded = true
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_API_KEY, trimmed)
            .apply()
    }

    suspend fun validate(key: String): Boolean = withContext(Dispatchers.IO) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return@withContext false
        runCatching {
            val req = Request.Builder()
                .url("https://api.seekr.tv/v1/keys/validate")
                .header("X-API-Key", trimmed)
                .build()
            SeekrClient.http.newCall(req).execute().use { res ->
                res.isSuccessful &&
                    res.body?.string().orEmpty().replace(" ", "").contains("\"valid\":true")
            }
        }.getOrDefault(false)
    }
}

internal data class SeekrCue(
    val startMs: Long,
    val endMs: Long,
    val sheetUrl: String,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
)

internal enum class SeekrLookupStatus {
    IDLE,
    LOADING,
    READY,
    UNAVAILABLE,
}

/**
 * Lightweight Seekr.tv client (https://api.seekr.tv/sprites + signed WebVTT sprite sheets).
 * Uses BitmapRegionDecoder so low-RAM Android TV boxes only decode the cropped tile needed.
 */
internal object SeekrClient {
    internal val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    suspend fun loadTrack(
        apiKey: String,
        contentId: String?,
        videoId: String?,
        contentType: String?,
        season: Int?,
        episode: Int?,
        durationMs: Long,
    ): SeekrTrack? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || durationMs <= 0L) return@withContext null

        val rawId = contentId.orEmpty().ifBlank { videoId.orEmpty() }
            .removePrefix("tmdb:")
            .removePrefix("movie:")
            .removePrefix("series:")
            .substringBefore(':')
            .substringBefore('/')
            .trim()
        val imdbId = rawId.takeIf { it.startsWith("tt", ignoreCase = true) }
            ?: videoId?.let { Regex("""tt\d+""").find(it)?.value }
        val tmdbId = rawId.toIntOrNull()
            ?: contentId?.removePrefix("tmdb:")?.substringBefore(':')?.toIntOrNull()
        if (imdbId == null && tmdbId == null) return@withContext null

        val isSeries = contentType?.lowercase() in setOf("series", "tv", "show") &&
            season != null && season > 0 && episode != null && episode > 0

        val params = buildList {
            add("duration_ms=$durationMs")
            if (isSeries) {
                if (tmdbId != null) add("show_tmdb_id=$tmdbId")
                else add("show_imdb_id=${enc(imdbId!!)}")
                add("season=$season")
                add("episode=$episode")
            } else {
                if (tmdbId != null) add("tmdb_id=$tmdbId")
                else add("imdb_id=${enc(imdbId!!)}")
            }
        }.joinToString("&")

        val jsonBody = runCatching {
            val req = Request.Builder()
                .url("https://api.seekr.tv/sprites?$params")
                .header("X-API-Key", apiKey)
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                res.body?.string() ?: return@withContext null
            }
        }.getOrNull() ?: return@withContext null

        val data = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return@withContext null
        val vttUrl = data.optString("vtt_url").takeIf { it.isNotBlank() } ?: return@withContext null
        val scale = data.optDouble("scale", 1.0).takeIf { it.isFinite() && it > 0.0 } ?: 1.0

        val vttText = runCatching {
            val req = Request.Builder().url(vttUrl).build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                res.body?.string() ?: return@withContext null
            }
        }.getOrNull() ?: return@withContext null

        val cues = parseVttCues(vttText, vttUrl)
        if (cues.isEmpty()) return@withContext null
        SeekrTrack(cues, scale)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    internal fun parseVttCues(vttText: String, baseUrl: String): List<SeekrCue> {
        val cues = ArrayList<SeekrCue>()
        val lines = vttText.split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.contains("-->")) {
                val parts = line.split("-->")
                val startMs = parseVttTimeMs(parts[0])
                val endMs = parseVttTimeMs(parts.getOrNull(1)?.trim()?.substringBefore(' ').orEmpty())
                val payload = StringBuilder()
                while (i + 1 < lines.size) {
                    val next = lines[i + 1].trim()
                    if (next.isEmpty() || next.contains("-->")) break
                    i++
                    payload.append(next)
                }
                val raw = payload.toString()
                if (raw.isNotEmpty()) {
                    val hashIdx = raw.indexOf("#xywh=")
                    if (hashIdx >= 0) {
                        val url = resolveUrl(raw.substring(0, hashIdx), baseUrl)
                        val coords = raw.substring(hashIdx + 6).split(',').map { it.trim().toIntOrNull() ?: 0 }
                        if (coords.size >= 4 && coords[2] > 0 && coords[3] > 0) {
                            cues.add(SeekrCue(startMs, endMs, url, coords[0], coords[1], coords[2], coords[3]))
                        }
                    } else {
                        cues.add(SeekrCue(startMs, endMs, resolveUrl(raw, baseUrl), 0, 0, 0, 0))
                    }
                }
            }
            i++
        }
        return cues.sortedBy { it.startMs }
    }

    private fun resolveUrl(target: String, baseUrl: String): String =
        if (target.startsWith("http://", true) || target.startsWith("https://", true)) {
            target
        } else {
            runCatching { java.net.URI(baseUrl).resolve(target).toString() }.getOrDefault(target)
        }

    private fun parseVttTimeMs(raw: String): Long {
        val parts = raw.trim().split(':')
        val seconds = when (parts.size) {
            3 -> (parts[0].toDoubleOrNull() ?: 0.0) * 3600.0 +
                (parts[1].toDoubleOrNull() ?: 0.0) * 60.0 +
                (parts[2].toDoubleOrNull() ?: 0.0)
            2 -> (parts[0].toDoubleOrNull() ?: 0.0) * 60.0 +
                (parts[1].toDoubleOrNull() ?: 0.0)
            else -> parts[0].toDoubleOrNull() ?: 0.0
        }
        return (seconds * 1000.0).toLong().coerceAtLeast(0L)
    }
}

/**
 * Holds a loaded Seekr VTT cue list, fetches compressed sprite sheets with LRU bounding, and
 * decodes individual tiles via BitmapRegionDecoder off the main thread.
 */
internal class SeekrTrack(
    val cues: List<SeekrCue>,
    val scale: Double = 1.0,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** Compressed JPEG bytes per sprite sheet URL (capped at ~8 MB). */
    private val sheetBytes = object : LruCache<String, ByteArray>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    /** Cropped tile bitmaps (capped at ~6 MB, RGB_565 friendly). */
    private val tileBitmaps = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val decodeMutex = Mutex()

    @Volatile
    private var closed = false

    val cueIntervalMs: Long
        get() = cues.firstOrNull()?.let { (it.endMs - it.startMs).takeIf { d -> d > 0L } } ?: 10_000L

    fun cueIndexAt(positionMs: Long): Int? {
        if (cues.isEmpty()) return null
        val sourceMs = (positionMs / scale).toLong().coerceAtLeast(0L)
        var lo = 0
        var hi = cues.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = cues[mid]
            when {
                sourceMs < c.startMs -> hi = mid - 1
                sourceMs >= c.endMs -> lo = mid + 1
                else -> return mid
            }
        }
        val candidateA = cues.getOrNull(lo)
        val candidateB = cues.getOrNull(hi)
        return when {
            candidateA == null -> hi.takeIf { it >= 0 }
            candidateB == null -> lo.takeIf { it in cues.indices }
            abs(candidateA.startMs - sourceMs) <= abs(candidateB.startMs - sourceMs) -> lo
            else -> hi
        }
    }

    /** Returns the cached tile bitmap if ready, otherwise triggers background fetch + decode. */
    fun cachedTileAtIndex(index: Int): Bitmap? {
        val cue = cues.getOrNull(index) ?: return null
        val tileKey = tileKey(cue)
        tileBitmaps.get(tileKey)?.let { return it }
        requestSheetAndDecode(cue)
        return null
    }

    /** Prefetches the first few sprite sheets immediately so scrubbing feels instant. */
    fun warmFirstSheets(count: Int = 2) {
        cues.asSequence().map { it.sheetUrl }.distinct().take(count).forEach { url ->
            requestSheet(url)
        }
    }

    /** Prefetches sheet neighbours around a scrubbed cue index. */
    fun warmAround(index: Int) {
        val urls = ((index - 2)..(index + 2))
            .mapNotNull { cues.getOrNull(it)?.sheetUrl }
            .distinct()
        urls.forEach { requestSheet(it) }
    }

    private fun tileKey(cue: SeekrCue): String = "${cue.sheetUrl}#${cue.x},${cue.y},${cue.w},${cue.h}"

    private fun requestSheet(url: String) {
        if (closed || sheetBytes.get(url) != null || !inFlight.add("s:$url")) return
        scope.launch {
            try {
                val req = Request.Builder().url(url).build()
                val bytes = SeekrClient.http.newCall(req).execute().use { res ->
                    if (res.isSuccessful) res.body?.bytes() else null
                }
                if (bytes != null && !closed) {
                    sheetBytes.put(url, bytes)
                    _revision.update { it + 1 }
                }
            } catch (_: Exception) {
                // Ignore transient sheet failures; fallback handles missing frames cleanly.
            } finally {
                inFlight.remove("s:$url")
            }
        }
    }

    private fun requestSheetAndDecode(cue: SeekrCue) {
        if (closed) return
        val key = tileKey(cue)
        if (tileBitmaps.get(key) != null) return
        val cachedBytes = sheetBytes.get(cue.sheetUrl)
        if (cachedBytes == null) {
            requestSheet(cue.sheetUrl)
            return
        }
        if (!inFlight.add("d:$key")) return
        scope.launch {
            try {
                val bitmap = decodeMutex.withLock { decodeTile(cachedBytes, cue) }
                if (bitmap != null && !closed) {
                    tileBitmaps.put(key, bitmap)
                    _revision.update { it + 1 }
                }
            } catch (_: Exception) {
                // Corrupt tile ignored cleanly.
            } finally {
                inFlight.remove("d:$key")
            }
        }
    }

    private fun decodeTile(bytes: ByteArray, cue: SeekrCue): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return if (cue.w > 0 && cue.h > 0) {
            val decoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
            } else {
                @Suppress("DEPRECATION")
                BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
            }
            try {
                val right = (cue.x + cue.w).coerceAtMost(decoder.width)
                val bottom = (cue.y + cue.h).coerceAtMost(decoder.height)
                if (cue.x >= right || cue.y >= bottom) null
                else decoder.decodeRegion(Rect(cue.x, cue.y, right, bottom), opts)
            } finally {
                decoder.recycle()
            }
        } else {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }
    }

    fun close() {
        closed = true
        scope.cancel()
        tileBitmaps.evictAll()
        sheetBytes.evictAll()
    }
}
