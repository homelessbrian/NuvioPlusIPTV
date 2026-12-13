package com.nuvio.tv.livetv.sports

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Clean, typography-free league/competition marks for match cards and match detail headers.
 * Fetches the source logo once from public sports CDNs, applies crop + mode adaptation on a
 * 256px software Bitmap, and caches the resulting transparent PNG in filesDir/match_marks/.
 */
internal object SportsMatchMarks {

    enum class MarkMode {
        ALPHA_WHITE,
        WHITE_ONLY,
        DARK_TO_WHITE,
        COLOR_BLEND_WHITE,
        ORIG,
        ORIG_STRIP_WHITE,
    }

    data class MarkSpec(
        val url: String,
        val cropTop: Float = 0f,
        val cropBottom: Float = 1f,
        val mode: MarkMode,
    )

    val SPECS: Map<String, MarkSpec> = mapOf(
        "soccer/eng.1" to MarkSpec("https://assets.footylogos.com/logos/premier-league-england-white-logo-footylogos.svg", 0.0f, 1.0f, MarkMode.ALPHA_WHITE),
        "soccer/esp.1" to MarkSpec("https://assets.footylogos.com/logos/laliga-spain/laliga-spain-logo-footylogos.svg", 0.0f, 0.67f, MarkMode.ALPHA_WHITE),
        "soccer/fra.1" to MarkSpec("https://assets.footylogos.com/logos/ligue-1-france/ligue-1-france-logo-footylogos.svg", 0.0f, 0.67f, MarkMode.ALPHA_WHITE),
        "soccer/ita.1" to MarkSpec("https://a.espncdn.com/i/leaguelogos/soccer/500/12.png", 0.092f, 0.604f, MarkMode.COLOR_BLEND_WHITE),
        "soccer/ger.1" to MarkSpec("https://assets.footylogos.com/logos/bundesliga-germany/bundesliga-germany-logo-footylogos.svg", 0.0f, 0.8f, MarkMode.WHITE_ONLY),
        "soccer/uefa.champions" to MarkSpec("https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2.png", 0.0f, 0.72f, MarkMode.ALPHA_WHITE),
        "soccer/uefa.europa" to MarkSpec("https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2310.png", 0.0f, 0.53f, MarkMode.ALPHA_WHITE),
        "soccer/uefa.europa.conf" to MarkSpec("https://assets.football-logos.cc/logos/tournaments/700x700/uefa-conference-league.4a977457.png", 0.0f, 0.51f, MarkMode.ALPHA_WHITE),
        "soccer/usa.1" to MarkSpec("https://a.espncdn.com/i/leaguelogos/soccer/500-dark/19.png", 0.0f, 1.0f, MarkMode.ORIG),
        "soccer/fifa.world" to MarkSpec("https://assets.footylogos.com/logos/fifa-club-world-cup-logo-footylogos.svg", 0.0f, 1.0f, MarkMode.ORIG),
        "soccer/uefa.euro" to MarkSpec("https://a.espncdn.com/i/leaguelogos/soccer/500-dark/74.png", 0.0f, 1.0f, MarkMode.ORIG),
        "soccer/eng.fa" to MarkSpec("https://a.espncdn.com/i/leaguelogos/soccer/500-dark/40.png", 0.0f, 1.0f, MarkMode.ORIG),
        "basketball/nba" to MarkSpec("https://a.espncdn.com/combiner/i?img=/i/teamlogos/leagues/500-dark/nba.png&w=500&h=500&transparent=true", 0.0f, 1.0f, MarkMode.ORIG),
        "basketball/wnba" to MarkSpec("https://a.espncdn.com/i/teamlogos/leagues/500-dark/wnba.png", 0.0f, 1.0f, MarkMode.ALPHA_WHITE),
        "football/nfl" to MarkSpec("https://a.espncdn.com/i/teamlogos/leagues/500-dark/nfl.png", 0.0f, 1.0f, MarkMode.ORIG),
        "football/college-football" to MarkSpec("https://a.espncdn.com/redesign/assets/img/icons/NCAASports_Football.png", 0.0f, 1.0f, MarkMode.ORIG),
        "hockey/nhl" to MarkSpec("https://a.espncdn.com/i/teamlogos/leagues/500-dark/nhl.png", 0.0f, 1.0f, MarkMode.ORIG),
        "baseball/mlb" to MarkSpec("https://a.espncdn.com/combiner/i?img=/i/teamlogos/leagues/500-dark/mlb.png&w=500&h=500&transparent=true", 0.0f, 1.0f, MarkMode.ORIG),
        "mma/ufc" to MarkSpec("https://a.espncdn.com/i/teamlogos/leagues/500/ufc.png", 0.0f, 1.0f, MarkMode.ALPHA_WHITE),
        "mma/pfl" to MarkSpec("https://a.espncdn.com/i/teamlogos/leagues/500/pfl.png", 0.0f, 1.0f, MarkMode.ALPHA_WHITE),
        "guide/wwe" to MarkSpec("https://thumb.wikimedia.org/wikipedia/commons/thumb/0/03/WWE_Logo.svg/500px-WWE_Logo.svg.png?utm_source=commons.wikimedia.org&utm_campaign=imageinfo&utm_content=thumbnail", 0.0f, 1.0f, MarkMode.ALPHA_WHITE),
        "guide/aew" to MarkSpec("https://thumb.wikimedia.org/wikipedia/commons/thumb/2/29/All_Elite_Wrestling_logo_2022.svg/500px-All_Elite_Wrestling_logo_2022.svg.png?utm_source=commons.wikimedia.org&utm_campaign=imageinfo&utm_content=thumbnail", 0.0f, 1.0f, MarkMode.WHITE_ONLY),
        "racing/f1" to MarkSpec("https://a.espncdn.com/combiner/i?img=/i/teamlogos/leagues/500/f1.png", 0.0f, 1.0f, MarkMode.ALPHA_WHITE),
        "racing/nascar-premier" to MarkSpec("https://a.espncdn.com/combiner/i?img=/redesign/assets/img/icons/ESPN-icon-NASCAR.png", 0.0f, 1.0f, MarkMode.ORIG),
        "racing/irl" to MarkSpec("https://a.espncdn.com/combiner/i?img=/i/espn/teamlogos/500/indycar_series.png", 0.0f, 1.0f, MarkMode.ORIG),
        "guide/motogp" to MarkSpec("https://thumb.wikimedia.org/wikipedia/commons/thumb/a/af/MotoGP_logo_%282007-2024%29.svg/500px-MotoGP_logo_%282007-2024%29.svg.png?utm_source=commons.wikimedia.org&utm_campaign=imageinfo&utm_content=thumbnail", 0.0f, 1.0f, MarkMode.DARK_TO_WHITE),
        "tennis/atp" to MarkSpec("https://r2.thesportsdb.com/images/media/league/badge/q7aej51769857150.png", 0.0f, 1.0f, MarkMode.ALPHA_WHITE),
        "tennis/wta" to MarkSpec("https://r2.thesportsdb.com/images/media/league/logo/zo0s0r1783855031.png", 0.0f, 1.0f, MarkMode.ALPHA_WHITE),
        "golf/pga" to MarkSpec("https://a.espncdn.com/combiner/i?img=/i/teamlogos/leagues/500-dark/pgatour.png", 0.0f, 1.0f, MarkMode.ORIG),
        "golf/liv" to MarkSpec("https://a.espncdn.com/combiner/i?img=/i/teamlogos/leagues/500-dark/livgolf.png", 0.0f, 1.0f, MarkMode.ALPHA_WHITE),
        "rugby/180659" to MarkSpec("https://a.espncdn.com/guid/3c68c9b2-7e7c-3a78-9f96-cb954d22809d/logos/default-dark.png", 0.0f, 1.0f, MarkMode.ORIG),
        "rugby/164205" to MarkSpec("https://thumb.wikimedia.org/wikipedia/commons/thumb/b/b3/Rugby_World_Cup_Logo.png/500px-Rugby_World_Cup_Logo.png?utm_source=commons.wikimedia.org&utm_campaign=imageinfo&utm_content=thumbnail", 0.0f, 1.0f, MarkMode.ORIG_STRIP_WHITE),
        "rugby-league/3" to MarkSpec("https://a.espncdn.com/i/teamlogos/leagues/500/nrl.png", 0.0f, 1.0f, MarkMode.ORIG),
        "cricket/8048" to MarkSpec("https://a.espncdn.com/i/leaguelogos/cricket/500/8048.png", 0.0f, 1.0f, MarkMode.ORIG),
        "cricket/8044" to MarkSpec("https://a.espncdn.com/i/leaguelogos/cricket/500/8044.png", 0.0f, 1.0f, MarkMode.ORIG),
        "australian-football/afl" to MarkSpec("https://a.espncdn.com/i/teamlogos/leagues/500/afl.png", 0.0f, 1.0f, MarkMode.ORIG),
        "lacrosse/pll" to MarkSpec("https://a.espncdn.com/combiner/i?img=/i/teamlogos/leagues/500-dark/pll.png", 0.0f, 1.0f, MarkMode.ALPHA_WHITE),
        "guide/darts" to MarkSpec("https://thumb.wikimedia.org/wikipedia/commons/thumb/7/76/Professional_Darts_Corporation_logo.png/500px-Professional_Darts_Corporation_logo.png?utm_source=commons.wikimedia.org&utm_campaign=imageinfo&utm_content=thumbnail", 0.0f, 1.0f, MarkMode.ORIG_STRIP_WHITE),
    )

    private val memoryFiles = ConcurrentHashMap<String, File>()
    private val inFlight = ConcurrentHashMap<String, Mutex>()
    private val gate = Semaphore(4)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var preloaded = false

    fun hasSpec(leagueId: String): Boolean = leagueId in SPECS

    fun peekFile(context: Context, leagueId: String): File? {
        memoryFiles[leagueId]?.let { if (it.exists() && it.length() > 0L) return it }
        val f = fileFor(context, leagueId)
        return if (f.exists() && f.length() > 0L) f.also { memoryFiles[leagueId] = it } else null
    }

    fun preload(context: Context, priorityIds: Collection<String>) {
        if (preloaded) return
        preloaded = true
        val appCtx = context.applicationContext
        scope.launch {
            val priority = priorityIds.filter { it in SPECS }
            val rest = SPECS.keys.filter { it !in priority }
            for (id in priority) {
                launch { getOrBuild(appCtx, id) }
            }
            for (chunk in rest.chunked(4)) {
                chunk.map { id -> launch { getOrBuild(appCtx, id) } }.forEach { it.join() }
                delay(100L)
            }
        }
    }

    suspend fun getOrBuild(context: Context, leagueId: String): File? {
        val spec = SPECS[leagueId] ?: return null
        peekFile(context, leagueId)?.let { return it }
        val lock = inFlight.getOrPut(leagueId) { Mutex() }
        return lock.withLock {
            peekFile(context, leagueId)?.let { return@withLock it }
            withContext(Dispatchers.IO) {
                gate.withPermit {
                    runCatching {
                        val loader = SingletonImageLoader.get(context.applicationContext)
                        val req = ImageRequest.Builder(context.applicationContext)
                            .data(spec.url)
                            .size(512, 512)
                            .allowHardware(false)
                            .build()
                        val res = loader.execute(req) as? SuccessResult ?: return@runCatching null
                        val raw = res.image.toBitmap().copy(Bitmap.Config.ARGB_8888, false)
                        val processed = adaptBitmap(raw, spec) ?: return@runCatching null
                        val out = fileFor(context.applicationContext, leagueId)
                        out.parentFile?.mkdirs()
                        val tmp = File(out.parentFile, out.name + ".tmp")
                        FileOutputStream(tmp).use { fos ->
                            processed.compress(Bitmap.CompressFormat.PNG, 100, fos)
                        }
                        if (tmp.renameTo(out)) {
                            memoryFiles[leagueId] = out
                            out
                        } else {
                            tmp.delete()
                            null
                        }
                    }.getOrNull()
                }
            }
        }
    }

    private fun fileFor(context: Context, leagueId: String): File {
        val safe = leagueId.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
        return File(File(context.filesDir, "match_marks"), "mark_${safe}.png")
    }

    private fun adaptBitmap(src: Bitmap, spec: MarkSpec): Bitmap? {
        var bmp = trimTransparent(src) ?: return null
        if (spec.cropTop > 0f || spec.cropBottom < 1f) {
            val y0 = (bmp.height * spec.cropTop).roundToInt().coerceIn(0, bmp.height - 1)
            val y1 = (bmp.height * spec.cropBottom).roundToInt().coerceIn(y0 + 1, bmp.height)
            bmp = Bitmap.createBitmap(bmp, 0, y0, bmp.width, y1 - y0)
            bmp = trimTransparent(bmp) ?: return null
        }

        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        when (spec.mode) {
            MarkMode.ORIG -> Unit
            MarkMode.ALPHA_WHITE -> {
                for (i in px.indices) {
                    val a = Color.alpha(px[i])
                    px[i] = if (a == 0) 0 else Color.argb(a, 255, 255, 255)
                }
            }
            MarkMode.WHITE_ONLY -> {
                for (i in px.indices) {
                    val c = px[i]
                    val a = Color.alpha(c)
                    if (a == 0) { px[i] = 0; continue }
                    val minRgb = min(Color.red(c), min(Color.green(c), Color.blue(c)))
                    val mask = ((minRgb - 150f) / 95f).coerceIn(0f, 1f)
                    val na = (a * mask).roundToInt().coerceIn(0, 255)
                    px[i] = if (na == 0) 0 else Color.argb(na, 255, 255, 255)
                }
            }
            MarkMode.DARK_TO_WHITE -> {
                for (i in px.indices) {
                    val c = px[i]
                    val a = Color.alpha(c)
                    if (a == 0) { px[i] = 0; continue }
                    val luma = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
                    val mask = ((180f - luma) / 140f).coerceIn(0f, 1f)
                    val na = (a * mask).roundToInt().coerceIn(0, 255)
                    px[i] = if (na == 0) 0 else Color.argb(na, 255, 255, 255)
                }
            }
            MarkMode.ORIG_STRIP_WHITE -> {
                for (i in px.indices) {
                    val c = px[i]
                    val a = Color.alpha(c)
                    if (a == 0) { px[i] = 0; continue }
                    val minRgb = min(Color.red(c), min(Color.green(c), Color.blue(c)))
                    val bg = ((245f - minRgb) / 55f).coerceIn(0f, 1f)
                    val na = (a * bg).roundToInt().coerceIn(0, 255)
                    px[i] = if (na == 0) 0 else Color.argb(na, Color.red(c), Color.green(c), Color.blue(c))
                }
            }
            MarkMode.COLOR_BLEND_WHITE -> {
                val cleanA = IntArray(px.size)
                val lumaArr = FloatArray(px.size)
                val samples = ArrayList<Float>(px.size / 2)
                for (i in px.indices) {
                    val c = px[i]
                    val a = Color.alpha(c)
                    val minRgb = min(Color.red(c), min(Color.green(c), Color.blue(c)))
                    val bg = ((245f - minRgb) / 55f).coerceIn(0f, 1f)
                    val na = (a * bg).roundToInt().coerceIn(0, 255)
                    cleanA[i] = na
                    val l = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
                    lumaArr[i] = l
                    if (na > 128) samples.add(l)
                }
                var lo = 0f
                var hi = 255f
                if (samples.isNotEmpty()) {
                    samples.sort()
                    lo = samples[((samples.size - 1) * 0.02f).roundToInt()]
                    hi = samples[((samples.size - 1) * 0.95f).roundToInt()]
                }
                val span = max(1f, hi - lo)
                for (i in px.indices) {
                    val na = cleanA[i]
                    if (na == 0) { px[i] = 0; continue }
                    val norm = ((lumaArr[i] - lo) / span).coerceIn(0f, 1f)
                    val g = (75f + norm * 180f).roundToInt().coerceIn(0, 255)
                    px[i] = Color.argb(na, g, g, g)
                }
            }
        }

        var out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        out = trimTransparent(out) ?: return null
        val maxSide = max(out.width, out.height)
        if (maxSide > 256) {
            val s = 256f / maxSide
            out = Bitmap.createScaledBitmap(
                out,
                max(1, (out.width * s).roundToInt()),
                max(1, (out.height * s).roundToInt()),
                true,
            )
        }
        return out
    }

    private fun trimTransparent(src: Bitmap): Bitmap? {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (Color.alpha(px[row + x]) > 10) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return null
        if (minX == 0 && minY == 0 && maxX == w - 1 && maxY == h - 1) return src
        return Bitmap.createBitmap(src, minX, minY, maxX - minX + 1, maxY - minY + 1)
    }
}
