package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.ForkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * A league table from TheSportsDB (lookuptable.php) for the leagues ESPN has none for: its standings answer HTTP 400 or come
 * back with no rows (Algerian Ligue 1, the CAF cups...). The answer is turned into the same "table" JSON the nuvio-data
 * files use, so Standings.parseTsdb reads it, and every row carries its badge for the crest.
 */
internal object SportsTsdbTable {
    private val http: OkHttpClient by lazy {
        ForkHttp.builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()
    }
    private val ids = HashMap<String, String?>()

    private fun get(url: String): String? = try {
        http.newCall(Request.Builder().url(url).header("User-Agent", "NuvioTV-Sports/1.0").build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    } catch (_: java.io.IOException) { null }

    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    /** TheSportsDB's id for [league]: found by name in its league list for the sport (and the league's country when it has one). */
    private fun leagueId(league: League): String? {
        synchronized(ids) { if (ids.containsKey(league.id)) return ids[league.id] }
        val key = SportsPosters.apiKeyForLogos()
        val sport = when (league.id.substringBefore('/')) { "soccer" -> "Soccer"; "basketball" -> "Basketball"; "rugby" -> "Rugby"; "hockey" -> "Ice_Hockey"; "baseball" -> "Baseball"; else -> "Soccer" }
        val country = league.id.substringAfter('/').substringBefore('.').let { COUNTRY[it] }
        val urls = listOfNotNull(
            country?.let { "https://www.thesportsdb.com/api/v1/json/$key/search_all_leagues.php?c=${java.net.URLEncoder.encode(it, "UTF-8")}&s=$sport" },
            "https://www.thesportsdb.com/api/v1/json/$key/search_all_leagues.php?s=$sport",
        )
        val want = norm(league.name)
        var found: String? = null
        for (u in urls) {
            val arr = runCatching { JSONObject(get(u) ?: return@runCatching null).let { it.optJSONArray("countries") ?: it.optJSONArray("leagues") } }.getOrNull() ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val names = listOf(o.optString("strLeague"), o.optString("strLeagueAlternate")).flatMap { it.split(',') }.map { norm(it) }
                if (want in names) { found = o.optString("idLeague").takeIf { it.isNotBlank() }; break }
            }
            if (found != null) break
        }
        synchronized(ids) { ids[league.id] = found }
        return found
    }

    private val COUNTRY = mapOf("alg" to "Algeria", "eng" to "England", "esp" to "Spain", "ita" to "Italy", "ger" to "Germany", "fra" to "France",
        "por" to "Portugal", "ned" to "Netherlands", "bra" to "Brazil", "arg" to "Argentina", "ksa" to "Saudi Arabia", "tur" to "Turkey", "sco" to "Scotland", "mar" to "Morocco")

    /** The table as the nuvio-data "table" JSON, or null when TheSportsDB has none either. */
    suspend fun fetch(league: League): String? = withContext(Dispatchers.IO) {
        val id = leagueId(league) ?: return@withContext null
        val key = SportsPosters.apiKeyForLogos()
        val y = Calendar.getInstance().get(Calendar.YEAR)
        val m = Calendar.getInstance().get(Calendar.MONTH)
        val start = if (m >= 6) y else y - 1
        // A season runs "2026-2027" for most football leagues; some leagues use the calendar year.
        for (season in listOf("$start-${start + 1}", "$y", "${y - 1}")) {
            val body = get("https://www.thesportsdb.com/api/v1/json/$key/lookuptable.php?l=$id&s=$season") ?: continue
            val rows = runCatching { JSONObject(body).optJSONArray("table") }.getOrNull() ?: continue
            if (rows.length() == 0) continue
            val out = JSONArray()
            for (i in 0 until rows.length()) {
                val r = rows.optJSONObject(i) ?: continue
                out.put(JSONObject()
                    .put("id", r.optString("idTeam")).put("name", r.optString("strTeam")).put("badge", r.optString("strBadge"))
                    .put("pos", r.optString("intRank").toIntOrNull() ?: (i + 1))
                    .put("p", r.optString("intPlayed")).put("w", r.optString("intWin")).put("d", r.optString("intDraw")).put("l", r.optString("intLoss"))
                    .put("gd", r.optString("intGoalDifference")).put("pts", r.optString("intPoints")).put("form", r.optString("strForm")))
            }
            if (out.length() > 0) return@withContext JSONObject().put("table", out).toString()
        }
        null
    }
}
