package com.nuvio.tv.livetv.sports

import android.content.Context
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.livetv.data.ForkHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Real event posters and fanart for the Sports page, from TheSportsDB's free v1 API. Used for the
 * events that have no two crests to draw (UFC, tennis, golf, racing, fight cards, shows). Each ESPN
 * event is matched to its TheSportsDB event by name and date ([PosterEngine]); what is found, and what
 * is not found, is kept in the app's cache, so a card asks the network at most once a week.
 * Nothing found means the card stays the drawn one.
 *
 * Our own builds ask through our livetv-cloud service, which holds the paid key ([SportsTsdbApi]). Only a
 * build without the app key asks TheSportsDB itself: with a key typed in Sports settings (no longer offered),
 * else the build secret THESPORTSDB_API_KEY, else the public demo key "123". No key is ever part of the source.
 */
internal object SportsPosters {
    private const val DEMO_KEY = "123"
    private const val UA = "NuvioTV-Sports/1.0"
    private const val MAX_ENTRIES = 800
    private const val SAVE_DELAY_MS = 4_000L

    /** Games of two teams keep their crest card. Set to true to look for posters for them too. */
    private const val POSTERS_FOR_TEAM_GAMES = false

    /** The key the person typed in Sports settings (""= none). */
    @Volatile private var userKey = ""

    /**
     * The person's own key first, then the build secret THESPORTSDB_API_KEY (for a build of one's own),
     * and only then the shared public demo key, which is rate-limited for everyone.
     */
    private val apiKey: String
        get() = userKey.ifEmpty { BuildConfig.THESPORTSDB_API_KEY.trim().ifEmpty { DEMO_KEY } }

    /** The key for builds that ask TheSportsDB itself (see [SportsTsdbApi]). */
    fun publicKey(): String = apiKey

    /** Called when Sports settings change. A different key starts the lookups afresh. */
    fun setUserKey(key: String) {
        val k = key.trim()
        if (k == userKey) return
        userKey = k
        pausedUntil = 0L
        engine?.reset()
    }

    private val http: OkHttpClient by lazy {
        ForkHttp.builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .addInterceptor(com.nuvio.tv.livetv.data.AroundVpn.interceptor(com.nuvio.tv.livetv.data.AroundVpn.SPORTS))
            .build()
    }

    /** After a "too many requests" answer nothing is asked for a minute. */
    @Volatile private var pausedUntil = 0L

    /** True while a video plays (see MuiPlayer): background lookups wait, what is cached still shows. */
    @Volatile var paused = false

    @Volatile private var engine: PosterEngine? = null
    @Volatile private var store: DiskArtStore? = null

    /** Whether this event is one that gets a poster (not a two-crest game, unless asked for). */
    fun wants(ev: SportsEvent, league: League?): Boolean =
        POSTERS_FOR_TEAM_GAMES || league?.kind == LeagueKind.EVENT || ev.away == null || ev.home == null

    /** What is already known for [ev], with no waiting: lets a card that was seen before draw straight away. */
    fun peek(ev: SportsEvent): EventArt? = store?.get(keyOf(ev))?.art?.takeIf { it.hasAny }

    /** The artwork for [ev], or null (none found, no network, or not an event that gets one). Safe to cancel. */
    suspend fun artFor(context: Context, ev: SportsEvent, league: League?): EventArt? {
        if (!wants(ev, league)) return null
        val e = engine(context.applicationContext)
        val sides = ev.ordered(league?.sport ?: Sport.OTHER)
        val two = sides.size == 2
        return e.artFor(
            PosterQuery(
                key = keyOf(ev),
                title = ev.title.takeIf { it.isNotBlank() },
                home = if (two) sides[0].team.name else null,
                away = if (two) sides[1].team.name else null,
                startMs = ev.startMs,
                sport = league?.sport?.let { tsdbSport(it) },
                multiDay = league?.kind == LeagueKind.EVENT || ev.sessions.isNotEmpty(),
                leagueName = league?.name,
                leagueFallback = league?.sport == Sport.FIGHTING, // tennis: no tour poster on a match card (it would flood every card)
            )
        )
    }

    private fun keyOf(ev: SportsEvent) = "${ev.leagueId}|${ev.id}"

    /** TheSportsDB's name for a sport; null where we are not sure (those events are found by name alone). */
    private fun tsdbSport(s: Sport): String? = when (s) {
        Sport.AMERICAN_FOOTBALL -> "American Football"
        Sport.BASKETBALL -> "Basketball"
        Sport.HOCKEY -> "Ice Hockey"
        Sport.BASEBALL -> "Baseball"
        Sport.FOOTBALL -> "Soccer"
        Sport.RUGBY -> "Rugby"
        Sport.FIGHTING, Sport.WRESTLING -> "Fighting"
        Sport.RACING -> "Motorsport"
        Sport.GOLF -> "Golf"
        Sport.TENNIS -> "Tennis"
        Sport.CRICKET -> "Cricket"
        Sport.DARTS -> "Darts"
        Sport.SNOOKER -> "Snooker"
        Sport.HANDBALL -> "Handball"
        Sport.VOLLEYBALL -> "Volleyball"
        else -> null
    }

    private suspend fun engine(app: Context): PosterEngine {
        engine?.let { return it }
        return withContext(Dispatchers.IO) {
            synchronized(this@SportsPosters) {
                engine ?: run {
                    val dir = SportsDiskCache.directory(app.filesDir, app.cacheDir)
                    val s = DiskArtStore(File(dir, "tsdb-art.json")).also { it.load() }
                    store = s
                    PosterEngine(fetch = { path -> request(path) }, store = s).also { engine = it }
                }
            }
        }
    }

    /** One call to the API; null when it failed (so the engine does not remember "none"). */
    private suspend fun request(path: String): List<TsdbEvent>? = withContext(Dispatchers.IO) {
        if (System.currentTimeMillis() < pausedUntil) return@withContext null
        try {
            val url = SportsTsdbApi.url(path)
            val req = SportsTsdbApi.auth(Request.Builder().url(url), url)
                .header("Accept", "application/json")
                .header("User-Agent", UA)
                .build()
            http.newCall(req).execute().use { r ->
                when {
                    r.code == 429 -> { pausedUntil = System.currentTimeMillis() + 60_000L; null }
                    !r.isSuccessful -> null
                    else -> parse(r.body?.string().orEmpty())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** {"events": [...]} or {"events": null}. Anything else (an error page, an invalid-key message) is a failure, not "none". */
    internal fun parse(body: String): List<TsdbEvent>? {
        val root = try { JSONObject(body) } catch (_: Exception) { return null }
        // A real answer always carries one of these lists, even when it is null ("nothing found"). Without any of them it is
        // an error message (a bad key, a limit, a maintenance page): a failure, never "none".
        if (!root.has("events") && !root.has("leagues") && !root.has("countries")) return null
        // Events, or (the league list) leagues, which TheSportsDB's old league call files under "countries".
        val arr = root.optJSONArray("events") ?: root.optJSONArray("leagues") ?: root.optJSONArray("countries") ?: return emptyList()
        val out = ArrayList<TsdbEvent>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            fun text(name: String): String? =
                if (o.isNull(name)) null else o.optString(name).trim().takeIf { it.isNotEmpty() && it != "null" }
            if (text("idEvent") == null && text("idLeague") != null) {
                val lid = text("idLeague") ?: continue
                val lname = text("strLeague") ?: continue
                out += TsdbEvent(
                    id = "L$lid", name = lname, alt = text("strLeagueAlternate"), dateMs = null,
                    art = EventArt(
                        poster = text("strPoster")?.let { https(it) },
                        fanart = (text("strFanart1") ?: text("strFanart2") ?: text("strFanart3"))?.let { https(it) },
                        banner = text("strBanner")?.let { https(it) },
                    ),
                )
                continue
            }
            val id = text("idEvent") ?: continue
            val name = text("strEvent") ?: continue
            out += TsdbEvent(
                id = id,
                name = name,
                alt = text("strEventAlternate"),
                dateMs = PosterEngine.parseTime(text("strTimestamp"), text("dateEvent")),
                art = EventArt(
                    poster = text("strPoster")?.let { https(it) },
                    thumb = text("strThumb")?.let { https(it) },
                    fanart = text("strFanart")?.let { https(it) },
                    banner = text("strBanner")?.let { https(it) },
                    video = text("strVideo")?.let { https(it) },
                ),
            )
        }
        return out
    }

    /** Cleartext is blocked on Android; TheSportsDB's pictures are on https. */
    private fun https(url: String) = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url

    // ------------------------------------------------------------------ the cache file

    /** In memory while the app runs, in one small JSON file between runs; written a few seconds after a change. */
    private class DiskArtStore(private val file: File) : ArtStore {
        private val entries = LinkedHashMap<String, ArtStore.Entry>()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var saving = false

        fun load() {
            try {
                if (!file.exists()) return
                val root = JSONObject(file.readText())
                val e = root.optJSONObject("e") ?: return
                for (k in e.keys()) {
                    val o = e.optJSONObject(k) ?: continue
                    fun text(n: String): String? = if (o.isNull(n)) null else o.optString(n).takeIf { it.isNotEmpty() && it != "null" }
                    synchronized(this) {
                        entries[k] = ArtStore.Entry(
                            EventArt(text("p"), text("t"), text("f"), text("b"), text("v")),
                            o.optLong("at"),
                        )
                    }
                }
            } catch (_: Exception) {
                // A damaged cache is only a cache: start empty.
            }
        }

        @Synchronized
        // Least recently used goes first: a look moves the entry to the end of the order.
        override fun get(key: String): ArtStore.Entry? = entries.remove(key)?.also { entries[key] = it }

        override fun forgetMissing() {
            val schedule: Boolean
            synchronized(this) {
                entries.entries.removeAll { !it.value.art.hasAny }
                schedule = !saving
                if (schedule) saving = true
            }
            // The forgetting is written out too, or the old "none" answers would come back at the next start.
            if (schedule) scope.launch { delay(SAVE_DELAY_MS); save() }
        }

        override fun put(key: String, art: EventArt, at: Long) {
            synchronized(this) {
                entries.remove(key)
                entries[key] = ArtStore.Entry(art, at)
                while (entries.size > MAX_ENTRIES) entries.remove(entries.keys.first())
                if (saving) return
                saving = true
            }
            scope.launch {
                delay(SAVE_DELAY_MS)
                save()
            }
        }

        private fun save() {
            val snapshot: Map<String, ArtStore.Entry>
            synchronized(this) {
                snapshot = LinkedHashMap(entries)
                saving = false
            }
            try {
                val e = JSONObject()
                for ((k, v) in snapshot) {
                    e.put(k, JSONObject().apply {
                        put("at", v.at)
                        v.art.poster?.let { put("p", it) }
                        v.art.thumb?.let { put("t", it) }
                        v.art.fanart?.let { put("f", it) }
                        v.art.banner?.let { put("b", it) }
                        v.art.video?.let { put("v", it) }
                    })
                }
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(JSONObject().put("v", 1).put("e", e).toString())
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            } catch (_: Exception) {
                // Not being able to save the cache costs one more lookup next time, nothing else.
            }
        }
    }
}
