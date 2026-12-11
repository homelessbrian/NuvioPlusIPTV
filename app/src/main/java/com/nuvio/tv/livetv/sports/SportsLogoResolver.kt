package com.nuvio.tv.livetv.sports

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.nuvio.tv.livetv.data.ForkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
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
 * Five providers, in this order when the choice is Automatic (the first that has a real logo wins):
 *   1. TheSportsDB       its search API gives a badge; a short table of checked badge URLs covers the teams the API
 *                        answers with nothing for (the badge files exist on its CDN regardless).
 *   2. footylogos        no scraping and no guessing: a bundled index (assets/footylogos-index.json, name to slug) gives the
 *                        slug and the 512 px PNG is loaded from footylogos.com, the SVG only if the PNG fails.
 *   3. football-logos    a website, not an API: a club's page embeds its logo URLs, and the file name carries a hash that
 *                        differs per size, so the URL is READ from the page, never built from the name. One club at a
 *                        time, cached; a club whose page can't be read is a miss.
 *   4. SportsDataverse   a CSV manifest on GitHub plus a CDN, keyed by ESPN team id. Downloaded once, boiled down to a
 *                        small index on disk, refreshed once a week.
 *   5. ESPN              the logo the feed already carries: the weakest (limited coverage, some outdated), so last.
 * A provider picked in Sports settings is tried FIRST; the others follow in the order above, so a miss never leaves
 * a black circle while another provider has the crest.
 *
 * Nothing is bundled: every logo stays on its own CDN. Every candidate is checked by what it really is (the bytes
 * decode to an image of a sensible size), never by HTTP status alone, because ESPN answers a missing logo with a
 * 1-byte body. Answers (hits and misses) are kept on disk with a time limit, so outdated badges refresh by themselves,
 * and are dropped when the provider choice changes.
 */
internal object SportsLogoResolver {
    enum class Provider(val id: String, val label: String) {
        TSDB("tsdb", "TheSportsDB"),
        FOOTYLOGOS("footylogos", "footylogos"),
        FOOTBALL_LOGOS("footballlogos", "football-logos"),
        SDV("sdv", "SportsDataverse"),
        ESPN("espn", "ESPN"),
    }

    class Hit(val url: String, val provider: Provider)

    private val AUTO_ORDER = listOf(Provider.TSDB, Provider.FOOTYLOGOS, Provider.FOOTBALL_LOGOS, Provider.SDV, Provider.ESPN)

    /** The order for a stored choice: the picked provider first, the rest in the automatic order. */
    fun orderFor(choice: String): List<Provider> {
        val first = AUTO_ORDER.firstOrNull { it.id == choice } ?: return AUTO_ORDER
        return listOf(first) + AUTO_ORDER.filter { it != first }
    }

    /** Bumped when the provider choice changes: composables that resolved a logo resolve it again. */
    var generation by mutableIntStateOf(0)
        private set

    private const val HIT_TTL_MS = 14L * 24 * 3_600_000
    /** A confirmed "no such logo" is remembered for a few hours only (it used to be two days, which kept a late-added crest away). */
    private const val MISS_TTL_MS = 6L * 3_600_000
    /** A network failure or timeout is retried after this, and is never written to disk. */
    private const val FAIL_RETRY_MS = 5L * 60_000
    private const val MANIFEST_TTL_MS = 7L * 24 * 3_600_000
    private const val MANIFEST_URL = "https://raw.githubusercontent.com/sportsdataverse/sdv-assets/main/manifest/marks.csv"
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

    private fun cacheFile(ctx: Context) = File(ctx.cacheDir, "sports_logo_answers.json")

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

    private fun cacheKey(t: TeamInfo) = "${SportsLookPrefs.logoProvider}|${t.leagueId}|${t.id}|${norm(t.name)}"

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
        if (loaded && topLogos != null) return
        withContext(Dispatchers.IO) {
            val app = ctx.applicationContext
            runCatching { ensureLoaded(app) }
            runCatching { instant(app, TeamInfo("", "", "", "", "", null, null, null, null)) }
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
                    Provider.FOOTYLOGOS -> fromFootylogos(ctx, team)
                    Provider.FOOTBALL_LOGOS -> fromFootballLogos(team)
                    Provider.SDV -> fromSdv(ctx, team)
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

    // ------------------------------------------------------------------ 2. footylogos (a bundled index, no scraping)

    /**
     * assets/footylogos-index.json: footylogos.com's own slugs, one per club or competition (the {"clubs": {...}} object form
     * still loads); replaceable by a newer copy in the app's files. The slug is never guessed on the TV: a name that is not
     * in the index is a miss.
     */
    private class FootyIndex(val clubs: Map<String, String>, val competitions: Map<String, String>)

    @Volatile private var footyIndex: FootyIndex? = null

    /**
     * The bundled index (assets/footylogos-index.json) is a list of footylogos.com's own slugs; a slug is its name in words
     * ("1-fc-koln" is "1 fc koln"), so the name is read from the slug. The older {"clubs": {...}} object form still loads.
     * A newer copy in the app's files folder wins over the bundled one.
     */
    private fun footy(ctx: Context): FootyIndex = footyIndex ?: synchronized(this) {
        footyIndex ?: run {
            val text = runCatching { File(ctx.filesDir, "footylogos-index.json").takeIf { it.exists() }?.readText() }.getOrNull()
                ?: runCatching { ctx.assets.open("footylogos-index.json").bufferedReader().use { it.readText() } }.getOrNull()
            val all = HashMap<String, String>()
            runCatching {
                val t = (text ?: "[]").trimStart()
                if (t.startsWith("[")) {
                    val arr = org.json.JSONArray(t)
                    for (i in 0 until arr.length()) { val slug = arr.optString(i); if (slug.isNotBlank()) all.putIfAbsent(norm(slug.replace('-', ' ')), slug) }
                } else {
                    val root = JSONObject(t)
                    for (n in listOf("clubs", "competitions")) root.optJSONObject(n)?.let { o -> for (k in o.keys()) all.putIfAbsent(k, o.optString(k)) }
                }
            }
            FootyIndex(all, all).also { footyIndex = it }
        }
    }

    /** A competition's footylogos logo: its SVG (the PNG download answers 404 for leagues and competitions). */
    private fun footyCompetitionUrl(slug: String) = "https://assets.footylogos.com/logos/$slug/$slug-logo-footylogos.svg"

    private fun footyUrl(slug: String) = "https://www.footylogos.com/dls/logo/rgba-v1/$slug.png"

    /**
     * A team's footylogos slug from its name, or null when the name is not in the bundled index.
     * The slug is never guessed: a name that is not in the index is a miss. The same three steps as [fromFootylogos].
     */
    internal fun footySlug(ctx: Context, team: TeamInfo): String? {
        val idx = footy(ctx).clubs
        idx[norm(team.fullName)]?.let { return it }
        idx[norm(team.name)]?.let { return it }
        // The third step is [nameMatches] against every key, in the index's own order. Reading and normalising all 5,563 keys
        // again for every team made a miss cost seconds on a weak TV, so the keys are turned into words once and the team's two
        // names once; the comparison is the same one, so the same slug comes out.
        val keys = footyKeyTokens ?: synchronized(this) {
            footyKeyTokens ?: idx.entries.map { tokens(it.key) to it.value }.also { footyKeyTokens = it }
        }
        val own = listOf(tokens(team.name), tokens(team.fullName))
        return keys.firstOrNull { (k, _) ->
            k.isNotEmpty() && own.any { t -> t == k || (k.size >= 2 && containsRun(t, k)) || (t.size >= 2 && containsRun(k, t)) }
        }?.second
    }

    @Volatile private var footyKeyTokens: List<Pair<List<String>, String>>? = null

    private fun fromFootylogos(ctx: Context, team: TeamInfo): Answer {
        val idx = footy(ctx).clubs
        val slugFound = idx[norm(team.fullName)] ?: idx[norm(team.name)]
            ?: idx.entries.firstOrNull { nameMatches(team, it.key) }?.value
            ?: return Answer.None
        val png = footyUrl(slugFound)
        // The 512 px PNG first; the SVG only if the PNG fails.
        return when (check(png)) {
            1 -> Answer.Found(png)
            -1 -> Answer.Failed
            else -> Answer.Found("https://www.footylogos.com/dls/logo/svg/$slugFound.svg")
        }
    }

    // ------------------------------------------------------------------ 3. football-logos

    /** Clubs whose page address and logo were checked by hand. */
    private val FL_DIRECT = mapOf(
        "usm alger" to "https://assets.football-logos.cc/logos/algeria/512x512/usm-alger.8fa7f7e1.png",
    )

    /** The site groups clubs by country; the league id of the game says which. */
    private val FL_COUNTRY = mapOf(
        "eng" to "england", "esp" to "spain", "ita" to "italy", "ger" to "germany", "fra" to "france",
        "ned" to "netherlands", "por" to "portugal", "bel" to "belgium", "tur" to "turkey", "sco" to "scotland",
        "gre" to "greece", "aut" to "austria", "den" to "denmark", "swe" to "sweden", "nor" to "norway",
        "bra" to "brazil", "arg" to "argentina", "mex" to "mexico", "usa" to "united-states", "alg" to "algeria",
        "mar" to "morocco", "rsa" to "south-africa", "ksa" to "saudi-arabia",
    )

    private val FL_URL = Regex("""https://assets\.football-logos\.cc/logos/[a-z0-9-]+/(\d+)x\1/[a-z0-9-]+\.[0-9a-f]{8}\.png""")

    private fun fromFootballLogos(team: TeamInfo): Answer {
        FL_DIRECT.entries.firstOrNull { nameMatches(team, it.key) }?.let { return Answer.Found(it.value) }
        val code = team.leagueId.substringAfter('/', "").substringBefore('.')
        val country = FL_COUNTRY[code] ?: return Answer.None
        val (status, page) = get("https://football-logos.cc/$country/${slug(team.fullName.ifBlank { team.name })}/")
        if (page == null) return answerOf(status, null)
        // The page embeds the logo's URLs (a hash per size): read them, take the size nearest 512.
        val found = FL_URL.findAll(page).map { it.value to it.groupValues[1].toInt() }.toList()
        return answerOf(status, found.minByOrNull { kotlin.math.abs(it.second - 512) }?.first)
    }

    // ------------------------------------------------------------------ 3. SportsDataverse

    private var sdvIndex: Map<String, String>? = null
    private val sdvLock = Mutex()

    private fun sdvFile(ctx: Context) = File(ctx.cacheDir, "sdv_soccer_index.tsv")

    private suspend fun sdv(ctx: Context): Map<String, String> {
        sdvIndex?.let { return it }
        return sdvLock.withLock {
            sdvIndex?.let { return@withLock it }
            val f = sdvFile(ctx)
            val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < MANIFEST_TTL_MS
            if (!fresh) runCatching { downloadManifest(f) }
            val map = HashMap<String, String>()
            if (f.exists()) runCatching {
                f.forEachLine { line -> val i = line.indexOf('\t'); if (i > 0) map[line.substring(0, i)] = line.substring(i + 1) }
            }
            // An empty index (the download failed) is not kept: the next lookup tries the manifest again.
            if (map.isNotEmpty()) sdvIndex = map
            map
        }
    }

    /**
     * Streams the manifest (about 20 MB) and keeps only what is needed: one line per soccer team,
     * "espnId TAB archive_url", the default logo that is still current. Written to a temp file and renamed, so a
     * half-finished download never replaces a good index. Nothing but this small index stays on the device.
     */
    private fun downloadManifest(target: File) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        http.newCall(Request.Builder().url(MANIFEST_URL).header("User-Agent", UA).build()).execute().use { r ->
            if (!r.isSuccessful) return
            val reader = (r.body ?: return).charStream().buffered()
            val header = readCsvRow(reader) ?: return
            fun col(n: String) = header.indexOf(n)
            val cLevel = col("level"); val cLeague = col("league"); val cId = col("entity_id"); val cType = col("mark_type")
            val cVar = col("variant"); val cUrl = col("archive_url"); val cTo = col("valid_to"); val cSeen = col("last_seen")
            if (listOf(cLevel, cLeague, cId, cType, cVar, cUrl).any { it < 0 }) return
            // espnId -> (url, last_seen, current)
            val best = HashMap<String, Triple<String, String, Boolean>>()
            while (true) {
                val row = readCsvRow(reader) ?: break
                if (row.size <= cUrl || row[cLevel] != "team" || row[cType] != "logo" || row[cVar] != "default") continue
                val id = row[cLeague] + ":" + row[cId]; val url = row[cUrl]
                if (id.isBlank() || url.isBlank()) continue
                val current = cTo < 0 || row.getOrNull(cTo).isNullOrBlank()
                val seen = row.getOrNull(cSeen).orEmpty()
                val old = best[id]
                if (old == null || (current && !old.third) || (current == old.third && seen > old.second)) best[id] = Triple(url, seen, current)
            }
            if (best.isEmpty()) return
            tmp.bufferedWriter().use { w -> for ((id, v) in best) { w.write(id); w.write("\t"); w.write(v.first); w.write("\n") } }
            tmp.renameTo(target)
        }
    }

    /** One CSV row (quotes and commas inside quotes handled); null at the end of the stream. */
    private fun readCsvRow(r: java.io.BufferedReader): List<String>? {
        val out = ArrayList<String>(24)
        val sb = StringBuilder()
        var quoted = false
        var any = false
        while (true) {
            val c = r.read()
            if (c < 0) { if (!any) return null; out.add(sb.toString()); return out }
            any = true
            val ch = c.toChar()
            when {
                quoted -> if (ch == '"') { r.mark(1); val n = r.read(); if (n == '"'.code) sb.append('"') else { quoted = false; if (n >= 0) r.reset() } } else sb.append(ch)
                ch == '"' -> quoted = true
                ch == ',' -> { out.add(sb.toString()); sb.setLength(0) }
                ch == '\n' -> { out.add(sb.toString()); return out }
                ch == '\r' -> {}
                else -> sb.append(ch)
            }
        }
    }

    private suspend fun fromSdv(ctx: Context, team: TeamInfo): Answer {
        // Every sport the manifest holds, keyed "<league>:<ESPN team id>": soccer teams are under "soccer", the others under
        // their league name ("nba", "nfl"...).
        val idx = sdv(ctx)
        val url = listOf(team.leagueId.substringBefore('/'), team.leagueId.substringAfter('/')).firstNotNullOfOrNull { idx[it + ":" + team.id] }
        return url?.let { Answer.Found(it) } ?: Answer.None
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
     * The league logo through the same chain as the teams: 1 hand-checked overrides, 2 the footylogos competition index,
     * 3 football-logos (it has no league data to read: a miss), 4 TheSportsDB's league badges, 5 SportsDataverse (its index
     * holds teams only: a miss), 6 ESPN's own league logo. Returns null when nothing has one (the caller keeps what it had).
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
            footy(app).competitions[norm(leagueName)]?.let { slug -> val u = footyCompetitionUrl(slug); if (check(u) == 1) found = u }
            if (found == null) {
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

    @Volatile private var topLogos: Map<List<String>, String>? = null

    /**
     * A crest for the big clubs and national teams straight from the bundled assets/top-logos.json (name to footylogos slug),
     * with no network wait: the card shows it at once, and the provider chain still replaces it if it finds a better one.
     */
    fun instant(ctx: Context, team: TeamInfo): String? {
        val idx = topLogos ?: synchronized(this) {
            topLogos ?: run {
                val m = HashMap<List<String>, String>()
                runCatching {
                    val o = JSONObject(ctx.assets.open("top-logos.json").bufferedReader().use { it.readText() })
                    val base = o.optString("png"); val clubs = o.optJSONObject("clubs")
                    if (clubs != null) for (k in clubs.keys()) m[tokens(k)] = base + clubs.optString(k) + ".png"
                }
                topLogos = m
                m
            }
        }
        val name = tokens(team.name); val full = tokens(team.fullName)
        return idx[name] ?: idx[full]
    }
}
