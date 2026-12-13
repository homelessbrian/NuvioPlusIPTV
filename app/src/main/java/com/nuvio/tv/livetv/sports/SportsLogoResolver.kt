package com.nuvio.tv.livetv.sports

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.nuvio.tv.livetv.data.ForkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/*
 * One place that answers "which logo for this team?".
 *
 * Two providers, in this order (the first that has a real logo wins):
 *   1. TheSportsDB       its search API gives a badge; a short table of checked badge URLs covers the teams the API
 *                        answers with nothing for (the badge files exist on its CDN regardless).
 *   2. ESPN              the logo the feed already carries.
 * Fan logo sites are not used: they are small hobby sites, and every TV loading from them could get the app blocked.
 *
 * Nothing is bundled: every logo stays on its own CDN. Every candidate is checked by what it really is (the bytes
 * decode to an image of a sensible size), never by HTTP status alone, because ESPN answers a missing logo with a
 * 1-byte body. Answers (hits and misses) are kept on disk with a time limit, so outdated badges refresh by themselves,
 * and are dropped when the provider choice changes.
 */
internal object SportsLogoResolver {
    enum class Provider(val id: String, val label: String) {
        TSDB("tsdb", "TheSportsDB"),
        ESPN("espn", "ESPN"),
    }

    class Hit(val url: String, val provider: Provider)

    private val AUTO_ORDER = listOf(Provider.TSDB, Provider.ESPN)

    /** Always the same order now (there is no Logo Source setting): TheSportsDB, then the ESPN crest the feed carries. */
    @Suppress("UNUSED_PARAMETER")
    fun orderFor(choice: String): List<Provider> = AUTO_ORDER

    /** Bumped when the provider choice changes: composables that resolved a logo resolve it again. */
    var generation by mutableIntStateOf(0)
        private set

    private const val HIT_TTL_MS = 14L * 24 * 3_600_000
    /** A confirmed "no such logo" is remembered for a few hours only (it used to be two days, which kept a late-added crest away). */
    private const val MISS_TTL_MS = 6L * 3_600_000
    /** A network failure or timeout is retried after this, and is never written to disk. */
    private const val FAIL_RETRY_MS = 5L * 60_000
    private const val MIN_BYTES = 400
    private const val MAX_BYTES = 1_500_000

    private val http: OkHttpClient by lazy {
        ForkHttp.builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS).followRedirects(true).build()
    }

    // ------------------------------------------------------------------ memory + disk cache of answers

    private class Entry(val url: String?, val provider: String?, val at: Long)

    private val memory = HashMap<String, Entry>()
    private val lock = Any()
    @Volatile private var loaded = false
    @Volatile private var dirty = false

    // v2: answers saved before the fan logo sites were dropped are not reused.
    private fun cacheFile(ctx: Context) = File(ctx.cacheDir, "sports_logo_answers_v2.json")

    private fun ensureLoaded(ctx: Context) = synchronized(lock) {
        if (loaded) return@synchronized
        loaded = true
        runCatching {
            val f = cacheFile(ctx)
            if (!f.exists()) return@runCatching
            val o = JSONObject(f.readText())
            val now = System.currentTimeMillis()
            for (k in o.keys()) {
                val e = o.getJSONObject(k)
                val at = e.optLong("at")
                val url = e.optString("url").takeIf { it.isNotBlank() }
                if (now - at < (if (url != null) HIT_TTL_MS else MISS_TTL_MS)) memory[k] = Entry(url, e.optString("p").takeIf { it.isNotBlank() }, at)
            }
        }
    }

    private fun save(ctx: Context) {
        if (!dirty) return
        dirty = false
        runCatching {
            val o = JSONObject()
            synchronized(lock) {
                for ((k, e) in memory) o.put(k, JSONObject().put("url", e.url ?: "").put("p", e.provider ?: "").put("at", e.at))
            }
            cacheFile(ctx).writeText(o.toString())
        }
    }

    /** The provider choice changed: forget the answers (they came from the old order) and tell the cards to ask again. */
    fun providerChanged() {
        synchronized(lock) { memory.clear(); dirty = false }
        failedUntil.clear()
        generation++
    }

    private fun cacheKey(t: TeamInfo) = "auto|${t.leagueId}|${t.id}|${norm(t.name)}"

    // ------------------------------------------------------------------ answers without waiting

    /**
     * The answer [resolve] would give straight from memory, with no file read and no network, or null when it has to ask.
     * A card takes this as its first value: a crest that was resolved before (this run or an earlier one, through
     * sports_logo_answers.json) is the one drawn on the first frame, instead of the feed's crest being swapped for it a
     * moment later (which restarted the crest's load and its shadow every time a card came back on screen).
     */
    fun peek(team: TeamInfo): String? {
        if (!loaded) return null
        val e = synchronized(lock) { memory[cacheKey(team)] } ?: return null
        val u = e.url ?: return null
        if (System.currentTimeMillis() - e.at >= HIT_TTL_MS) return null
        return u.takeIf { Provider.values().any { p -> p.id == e.provider } }
    }

    /** A league's logo straight from memory (the hand-checked list, then a saved answer); null when it has to ask. */
    fun peekLeague(leagueId: String): String? {
        SportsLeagueLogos.urlFor(leagueId)?.let { return it }
        if (!loaded) return null
        val e = synchronized(lock) { memory["L|$leagueId"] } ?: return null
        if (System.currentTimeMillis() - e.at >= HIT_TTL_MS) return null
        return e.url
    }

    /**
     * Reads the saved answers and the bundled crest index once, off the screen thread (they used to be read by the first card
     * that asked, on the screen thread). Cheap to call again: it returns at once after the first time.
     */
    suspend fun warm(ctx: Context) {
        if (loaded) return
        withContext(Dispatchers.IO) {
            val app = ctx.applicationContext
            runCatching { ensureLoaded(app) }
        }
    }

    // ------------------------------------------------------------------ the public call

    /** Three lookups at once, so different teams resolve in parallel without hammering any one host. */
    private val gate = kotlinx.coroutines.sync.Semaphore(3)
    /** The same team asked for twice at the same moment is looked up once. */
    private val pending = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<Hit?>>()
    /** Keys whose last lookup failed on the network: tried again after [FAIL_RETRY_MS]. Memory only. */
    private val failedUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile var paused = false

    /** The three ways one provider can answer. */
    private sealed class Answer {
        class Found(val url: String) : Answer()
        /** The provider answered and has nothing for this team. */
        object None : Answer()
        /** The provider could not be reached (network error, timeout, a 5xx): says nothing about the logo. */
        object Failed : Answer()
    }

    /**
     * The best logo for [team], trying the providers in order. Returns null if none has one (the card then shows the
     * crest the feed gave, or its letters as the very last resort).
     */
    suspend fun resolve(ctx: Context, team: TeamInfo): Hit? {
        val app = ctx.applicationContext
        ensureLoaded(app)
        val key = cacheKey(team)
        val now = System.currentTimeMillis()
        synchronized(lock) { memory[key] }?.let { e ->
            if (now - e.at < (if (e.url != null) HIT_TTL_MS else MISS_TTL_MS)) {
                return e.url?.let { u -> Provider.values().firstOrNull { it.id == e.provider }?.let { Hit(u, it) } }
            }
        }
        if ((failedUntil[key] ?: 0L) > now) return null
        // Background lookups wait while a video plays (see MuiPlayer): a card that is already cached is not affected.
        if (paused) return null
        val mine = kotlinx.coroutines.CompletableDeferred<Hit?>()
        val other = pending.putIfAbsent(key, mine)
        if (other != null) return other.await()
        try {
            val result = gate.withPermit { withContext(Dispatchers.IO) { lookup(app, team) } }
            val hit = (result as? Hit)
            when {
                hit != null -> { synchronized(lock) { memory[key] = Entry(hit.url, hit.provider.id, System.currentTimeMillis()) }; dirty = true }
                result === CONFIRMED_MISS -> { synchronized(lock) { memory[key] = Entry(null, null, System.currentTimeMillis()) }; dirty = true }
                else -> failedUntil[key] = System.currentTimeMillis() + FAIL_RETRY_MS
            }
            withContext(Dispatchers.IO) { save(app) }
            mine.complete(hit)
            return hit
        } catch (e: Throwable) {
            mine.complete(null)
            throw e
        } finally {
            pending.remove(key)
        }
    }

    /** Marks "every provider answered, none has it" (a [Hit] is a hit; null is "at least one provider could not be reached"). */
    private val CONFIRMED_MISS = Any()

    private suspend fun lookup(ctx: Context, team: TeamInfo): Any? {
        var anyFailed = false
        for (p in orderFor(SportsLookPrefs.logoProvider)) {
            val answer = runCatching {
                when (p) {
                    Provider.TSDB -> fromTsdb(team)
                    Provider.ESPN -> if (team.logo.isNullOrBlank()) Answer.None else Answer.Found(team.logo)
                }
            }.getOrDefault(Answer.Failed)
            when (answer) {
                is Answer.Found -> when (check(answer.url)) {
                    1 -> return Hit(answer.url, p)
                    -1 -> anyFailed = true
                    else -> {}
                }
                Answer.Failed -> anyFailed = true
                Answer.None -> {}
            }
        }
        return if (anyFailed) null else CONFIRMED_MISS
    }

    // ------------------------------------------------------------------ checking a candidate by its bytes

    /**
     * 1 when [url] really is an image of a sensible size, 0 when it is not (a 404, a 1-byte body, a page of text), -1 when
     * it could not be reached at all (network error, timeout, 5xx). Never trusts the status code alone.
     */
    private fun check(url: String): Int = try {
        http.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
            when {
                r.code >= 500 || r.code == 429 -> -1
                !r.isSuccessful -> 0
                else -> {
                    val body = r.body ?: return@use 0
                    val len = body.contentLength()
                    if (len in 0 until MIN_BYTES || len > MAX_BYTES) return@use 0
                    val bytes = body.source().let { src -> src.request(MAX_BYTES.toLong() + 1); src.buffer.snapshot().toByteArray() }
                    if (bytes.size < MIN_BYTES || bytes.size > MAX_BYTES) return@use 0
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    // An SVG does not decode here: it is accepted when it starts like one and is big enough to be a drawing.
                    val svg = o.outWidth <= 0 && String(bytes, 0, minOf(bytes.size, 400)).let { it.contains("<svg", true) }
                    if (svg || (o.outWidth >= 24 && o.outHeight >= 24)) 1 else 0
                }
            }
        }
    } catch (_: java.io.IOException) { -1 } catch (_: RuntimeException) { -1 }

    private const val UA = "NuvioTV-Sports/1.0"

    /** (status, body): status -1 when the host could not be reached. */
    private fun get(url: String): Pair<Int, String?> = try {
        http.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
            r.code to (if (r.isSuccessful) r.body?.string() else null)
        }
    } catch (_: java.io.IOException) { -1 to null } catch (_: RuntimeException) { -1 to null }

    private fun answerOf(status: Int, found: String?): Answer = when {
        found != null -> Answer.Found(found)
        status == -1 || status >= 500 || status == 429 -> Answer.Failed
        else -> Answer.None
    }

    // ------------------------------------------------------------------ names

    private fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun slug(s: String) = norm(s).replace(' ', '-')

    /** Words that are not part of a club's identity: stripped before names are compared. */
    private val NOISE = setOf(
        "fc", "sc", "cf", "ac", "afc", "cd", "ca", "fk", "sk", "bk", "if", "sv", "ssc", "as", "us", "club", "clube", "clubs",
        "associacao", "association", "asociacion", "associazione", "football", "futbol", "futebol", "calcio", "de", "da", "do", "of", "the",
        "sporting", "athletic", "atletico",
    )

    /** A name as its meaningful words ("Associacao Black Bulls" and "Black Bulls Maputo" both contain "black bulls"). */
    private fun tokens(name: String): List<String> = norm(name).split(' ').filter { it.isNotEmpty() && it !in NOISE }

    private fun containsRun(hay: List<String>, needle: List<String>): Boolean {
        if (needle.isEmpty() || needle.size > hay.size) return false
        for (i in 0..hay.size - needle.size) if (hay.subList(i, i + needle.size) == needle) return true
        return false
    }

    /** True when the team's name is [key] itself or [key] with only a prefix or a city or a noise word around it. */
    private fun nameMatches(team: TeamInfo, key: String): Boolean {
        val k = tokens(key)
        if (k.isEmpty()) return false
        return listOf(team.name, team.fullName).any { n -> val t = tokens(n); t == k || (k.size >= 2 && containsRun(t, k)) || (t.size >= 2 && containsRun(k, t)) }
    }

    // ------------------------------------------------------------------ 1. TheSportsDB

    /**
     * Badges checked by hand for teams the search API answers with nothing for. The files exist on the CDN.
     * (Keyed by the team's meaningful words; see [nameMatches].)
     */
    private val TSDB_DIRECT = mapOf(
        "black bulls" to "https://r2.thesportsdb.com/images/media/team/badge/jrrbkt1732237858.png",
        "usm alger" to "https://r2.thesportsdb.com/images/media/team/badge/8tf8my1776275531.png",
    )

    /** TheSportsDB's name for the sport of a league id ("soccer/..." is Soccer, "basketball/nba" is Basketball, "football/nfl" is American Football...). */
    private fun tsdbSportMatches(leagueId: String, sport: String): Boolean {
        val prefix = leagueId.substringBefore('/')
        val want = when (prefix) {
            "soccer" -> "Soccer"; "basketball" -> "Basketball"; "football" -> "American Football"; "hockey" -> "Ice Hockey"
            "baseball" -> "Baseball"; "rugby", "rugby-league" -> "Rugby"; "cricket" -> "Cricket"; "volleyball" -> "Volleyball"
            "lacrosse" -> "Lacrosse"; "australian-football" -> "Australian Football"; else -> return true
        }
        return sport.equals(want, true) || sport.startsWith(want, true)
    }

    private fun fromTsdb(team: TeamInfo): Answer {
        TSDB_DIRECT.entries.firstOrNull { nameMatches(team, it.key) }?.let { return Answer.Found(it.value) }
        // The search is for football clubs and national teams of the games the app shows; one request per team.
        val (status, body) = get("https://www.thesportsdb.com/api/v1/json/${SportsPosters.apiKeyForLogos()}/searchteams.php?t=" +
            java.net.URLEncoder.encode(team.fullName.ifBlank { team.name }, "UTF-8"))
        if (body == null) return answerOf(status, null)
        val teams = runCatching { JSONObject(body).optJSONArray("teams") }.getOrNull() ?: return Answer.None
        for (i in 0 until teams.length()) {
            val t = teams.optJSONObject(i) ?: continue
            if (!tsdbSportMatches(team.leagueId, t.optString("strSport"))) continue
            val tn = t.optString("strTeam")
            val same = tokens(tn) == tokens(team.fullName.ifBlank { team.name }) || tokens(tn) == tokens(team.name)
            if (!same) continue
            t.optString("strBadge").takeIf { it.isNotBlank() }?.let { return Answer.Found(it) }
        }
        return Answer.None
    }

    // ------------------------------------------------------------------ league logos (LeagueLogoResolver)

    private var tsdbLeagues: List<Triple<List<String>, String, String>>? = null // (name tokens, alternate names, badge)

    /** TheSportsDB's soccer league list once (name, alternates, badge), kept for the run. */
    private fun tsdbLeagueList(): List<Triple<List<String>, String, String>>? {
        tsdbLeagues?.let { return it }
        val (_, body) = get("https://www.thesportsdb.com/api/v1/json/${SportsPosters.apiKeyForLogos()}/search_all_leagues.php?s=Soccer")
        val arr = runCatching { JSONObject(body ?: return null).optJSONArray("countries") ?: JSONObject(body).optJSONArray("leagues") }.getOrNull() ?: return null
        val out = ArrayList<Triple<List<String>, String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val badge = o.optString("strBadge").ifBlank { o.optString("strLogo") }
            if (badge.isBlank()) continue
            out += Triple(tokens(o.optString("strLeague")), o.optString("strLeagueAlternate"), badge)
        }
        return out.also { if (it.isNotEmpty()) tsdbLeagues = it }
    }

    /**
     * The league logo: 1 hand-checked overrides, 2 TheSportsDB's league badges, 3 ESPN's own league logo.
     * Returns null when nothing has one (the caller keeps what it had).
     */
    suspend fun resolveLeague(ctx: Context, leagueId: String, leagueName: String, feedLogo: String?): String? = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        SportsLeagueLogos.install(app)
        SportsLeagueLogos.urlFor(leagueId)?.let { return@withContext it }
        ensureLoaded(app)
        val key = "L|$leagueId"
        val now = System.currentTimeMillis()
        synchronized(lock) { memory[key] }?.let { e -> if (now - e.at < (if (e.url != null) HIT_TTL_MS else MISS_TTL_MS)) return@withContext e.url }
        if ((failedUntil[key] ?: 0L) > now || paused) return@withContext null
        var failed = false
        var found: String? = null
        val want = tokens(leagueName)
        if (want.isNotEmpty()) {
            run {
                val list = tsdbLeagueList()
                if (list == null) failed = true
                else list.firstOrNull { it.first == want || norm(it.second).split(',').any { alt -> tokens(alt) == want } }?.third?.let { u ->
                    when (check(u)) { 1 -> found = u; -1 -> failed = true; else -> {} }
                }
            }
        }
        if (found == null && !feedLogo.isNullOrBlank()) found = feedLogo
        when {
            found != null -> { synchronized(lock) { memory[key] = Entry(found, "league", System.currentTimeMillis()) }; dirty = true; save(app) }
            failed -> failedUntil[key] = System.currentTimeMillis() + FAIL_RETRY_MS
            else -> { synchronized(lock) { memory[key] = Entry(null, null, System.currentTimeMillis()) }; dirty = true; save(app) }
        }
        found
    }

    // ------------------------------------------------------------------ instant crests for a cold start

    /** Was a bundled list of fan-site crests; ESPN and TheSportsDB answers are used instead, so nothing is instant. */
    @Suppress("UNUSED_PARAMETER")
    fun instant(ctx: Context, team: TeamInfo): String? = null
}
