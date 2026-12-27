package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.ForkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * The two main-event fighters' headshots from ESPN's UFC scoreboard, for a card TheSportsDB has no poster for (Fight Night
 * cards and prelims). The poster is then the two portraits side by side over the UFC gradient. One day's scoreboard is one
 * request and is kept for the run; a failure is retried after five minutes and never remembered as "none".
 */
internal object SportsUfcHeadshots {
    class Pair2(val left: String, val right: String)

    private val http: OkHttpClient by lazy {
        ForkHttp.builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).addInterceptor(com.nuvio.tv.livetv.data.AroundVpn.interceptor(com.nuvio.tv.livetv.data.AroundVpn.SPORTS))
            .build()
    }
    private val days = HashMap<String, Map<String, Pair2?>?>()
    private val failedUntil = HashMap<String, Long>()
    @Volatile var paused = false

    /** The headshots of [ev]'s main event, or null when ESPN has fewer than two (the caller keeps the typographic gradient). */
    suspend fun of(ev: SportsEvent): Pair2? {
        if (paused) return null
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        // A card that runs late Saturday night in the US is listed under Sunday's UTC date: both days are looked at.
        for (off in listOf(0L, -1L, 1L)) {
            val day = fmt.format(Date(ev.startMs + off * 86_400_000L))
            val map = scoreboard(day) ?: continue
            map[ev.id]?.let { return it }
        }
        return null
    }

    private suspend fun scoreboard(day: String): Map<String, Pair2?>? = withContext(Dispatchers.IO) {
        synchronized(this@SportsUfcHeadshots) { days[day]?.let { return@withContext it } }
        if ((synchronized(this@SportsUfcHeadshots) { failedUntil[day] } ?: 0L) > System.currentTimeMillis()) return@withContext null
        try {
            http.newCall(Request.Builder().url("https://site.api.espn.com/apis/site/v2/sports/mma/ufc/scoreboard?dates=$day").header("User-Agent", "NuvioTV-Sports/1.0").build()).execute().use { r ->
                if (!r.isSuccessful) { synchronized(this@SportsUfcHeadshots) { failedUntil[day] = System.currentTimeMillis() + 300_000L }; return@use null }
                val events = JSONObject(r.body?.string().orEmpty()).optJSONArray("events")
                val out = HashMap<String, Pair2?>()
                if (events != null) for (i in 0 until events.length()) {
                    val e = events.optJSONObject(i) ?: continue
                    val comps = e.optJSONArray("competitions") ?: continue
                    // The main event is the last bout listed.
                    val main = comps.optJSONObject(comps.length() - 1) ?: continue
                    val heads = main.optJSONArray("competitors")?.let { arr ->
                        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optJSONObject("athlete")?.optJSONObject("headshot")?.optString("href")?.takeIf { h -> h.isNotBlank() } }
                    }.orEmpty()
                    out[e.optString("id")] = if (heads.size >= 2) Pair2(heads[0], heads[1]) else null
                }
                synchronized(this@SportsUfcHeadshots) { days[day] = out }
                out
            }
        } catch (_: java.io.IOException) {
            synchronized(this@SportsUfcHeadshots) { failedUntil[day] = System.currentTimeMillis() + 300_000L }
            null
        } catch (_: org.json.JSONException) { null }
    }
}
