package com.nuvio.tv.livetv.ondemand

import android.content.Context
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.remote.api.TmdbApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tidy View on the On Demand page: instead of the provider's own groups, Trending Movies and
 * Trending Series rows (your titles, in TMDB's trending order), then a Genres collection and a
 * Directors collection, each folder opening every matching title you have.
 *
 * Its rows and folders are drawn by the page's usual machinery as made-up groups ([VodCategory]
 * with playlist [PLAYLIST]); this object names them.
 */
object TidyIds {
    const val PLAYLIST = "tidy"
    private const val TREND = "trend"
    private const val GENRE = "genre:"
    private const val DIRECTOR = "dir:"
    private const val OTHER = "other"
    /** The Genres collection's "Other" folder (titles in none of the genres shown). */
    const val OTHER_FOLDER = "__other"
    const val GENRES = "tidy_genres"
    const val DIRECTORS = "tidy_directors"

    /** How many titles a Trending row shows at most. */
    const val TREND_LIMIT = 200

    fun trend(kind: VodKind, name: String) = VodCategory(PLAYLIST, kind, TREND, name, 0)
    fun other(kind: VodKind, name: String) = VodCategory(PLAYLIST, kind, OTHER, name, 0)
    fun isOther(c: VodCategory) = isTidy(c) && c.id == OTHER
    /** [name] is the genre as the catalog has it (what's looked up); [shown] its name in the app's language. */
    fun genre(kind: VodKind, name: String, shown: String = name) = VodCategory(PLAYLIST, kind, GENRE + name, shown, 0)
    fun director(d: TidyViewSource.Director) = VodCategory(PLAYLIST, VodKind.MOVIE, DIRECTOR + d.id, d.name, d.films.size)

    fun isTidy(c: VodCategory) = c.playlistId == PLAYLIST
    fun isTrend(c: VodCategory) = isTidy(c) && c.id == TREND
    /** A Genres or Directors folder (opened from its collection, never shown as a row). */
    fun isFolder(c: VodCategory) = isTidy(c) && !isTrend(c)
    /** The collection folder a group belongs to ("action", [OTHER_FOLDER], "dir138"), or null for a row. */
    fun folderIdOf(c: VodCategory): String? = when {
        isOther(c) -> OTHER_FOLDER
        genreOf(c) != null -> folderKey(genreOf(c)!!)
        directorOf(c) != null -> "dir" + directorOf(c)
        else -> null
    }
    fun genreOf(c: VodCategory): String? = c.id.takeIf { isTidy(c) && it.startsWith(GENRE) }?.removePrefix(GENRE)
    fun directorOf(c: VodCategory): Int? = c.id.takeIf { isTidy(c) && it.startsWith(DIRECTOR) }?.removePrefix(DIRECTOR)?.toIntOrNull()

    /** A folder's uid for a kind ("movie:tidy:genre:Action"). */
    fun folderKey(name: String) = name.lowercase()
}

/**
 * What Tidy View needs from TMDB: this week's trending movies and shows, and directors whose films
 * you have. Saved on the device, so the page opens straight away: trending is refreshed every few
 * hours, directors every few days (in the background; they take a few hundred small requests).
 */
@Singleton
class TidyViewSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tmdbApi: TmdbApi,
    private val repository: OnDemandRepository
) {
    /** One trending title, in TMDB's order. */
    data class Trend(val tmdbId: Int, val title: String, val year: Int?, val backdrop: String?)

    /** A director and every film they directed. */
    data class Director(val id: Int, val name: String, val photo: String?, val films: List<OnDemandDatabase.TitlePick>)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val file = File(context.filesDir, "tidy_view.json")
    private var loaded = false
    private var trending: Map<VodKind, List<Trend>> = emptyMap()
    @Volatile private var trendingAt = 0L
    @Volatile private var directors: List<Director> = emptyList()
    private var directorsAt = 0L
    private var directorsJob: Job? = null

    private var trendingJob: Job? = null

    private val _updates = MutableStateFlow(0)
    /** Goes up when a newer trending list or list of directors is ready (the page redraws). */
    val updates: StateFlow<Int> = _updates.asStateFlow()

    /**
     * Trending titles of [kind]. The saved list is used straight away; when it's a few hours old a
     * fresh one is fetched in the background ([updates] says when it's in). Only the very first
     * open, with nothing saved yet, waits for TMDB.
     */
    suspend fun trending(kind: VodKind): List<Trend> = withContext(Dispatchers.IO) {
        lock.withLock { readSaved() }
        if (lock.withLock { trending.values.all { it.isEmpty() } }) {
            val fresh = withTimeoutOrNull(20_000L) { fetchTrending() }
            if (fresh != null && fresh.values.any { it.isNotEmpty() }) lock.withLock {
                trending = fresh
                trendingAt = System.currentTimeMillis()
                save()
            }
        } else if (System.currentTimeMillis() - lock.withLock { trendingAt } > TRENDING_MS && trendingJob?.isActive != true) {
            trendingJob = scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
                val fresh = fetchTrending()
                if (fresh.values.any { it.isNotEmpty() }) {
                    lock.withLock {
                        trending = fresh
                        trendingAt = System.currentTimeMillis()
                        save()
                    }
                    _updates.value++
                }
            }
        }
        lock.withLock { trending[kind].orEmpty() }
    }

    /** The saved directors (refreshed in the background when they're a few days old). */
    suspend fun directors(): List<Director> = withContext(Dispatchers.IO) {
        lock.withLock {
            readSaved()
            if ((directors.isEmpty() || System.currentTimeMillis() - directorsAt > DIRECTORS_MS) && directorsJob?.isActive != true) {
                directorsJob = scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) { refreshDirectors() }
            }
            directors
        }
    }

    /** A Trending row: your titles in TMDB's order, and each one's TMDB backdrop (for genre tiles). */
    data class TrendRow(val items: List<VodItem>, val backdrops: List<String?>)

    private val rowCache = HashMap<String, TrendRow>()
    private val genreCache = HashMap<String, List<Pair<String, Int>>>()

    /**
     * Your copies of this week's trending [kind], at most [TidyIds.TREND_LIMIT]. Worked out once
     * per catalog version and setting ([stamp]) and kept, so going back to the page is instant.
     */
    suspend fun trendRow(kind: VodKind, exclude: Set<String>, playlist: String?, stamp: String): TrendRow {
        val list = trending(kind)
        val key = "${kind.key}|$stamp|$playlist|${exclude.size}:${exclude.hashCode()}|${lock.withLock { trendingAt }}"
        synchronized(rowCache) { rowCache[key] }?.let { return it }
        val picks = list.map { OnDemandDatabase.TitlePick(it.tmdbId.toString(), it.title, it.year) }
        val found = repository.inOrder(kind, picks, exclude, playlist, TidyIds.TREND_LIMIT)
        val row = TrendRow(found.map { it.second }, found.map { list[it.first].backdrop })
        synchronized(rowCache) {
            rowCache.keys.filter { it.startsWith(kind.key + "|") }.forEach { rowCache.remove(it) }
            rowCache[key] = row
        }
        return row
    }

    /** The catalog's genres (most titles first), counted once per catalog version. */
    suspend fun genres(kind: VodKind, catalogVersion: Int): List<Pair<String, Int>> {
        val key = "${kind.key}|$catalogVersion"
        synchronized(genreCache) { genreCache[key] }?.let { return it }
        val list = repository.genres(kind)
        synchronized(genreCache) {
            genreCache.keys.filter { it.startsWith(kind.key + "|") }.forEach { genreCache.remove(it) }
            genreCache[key] = list
        }
        return list
    }

    private val genreNameCache = HashMap<String, Map<String, String>>()

    /**
     * Genre names in the app's language: TMDB's English genre name (lower case) -> its name in
     * [lang], from TMDB's own genre lists. Empty for English. Kept on the device.
     */
    suspend fun genreNames(lang: String): Map<String, String> = withContext(Dispatchers.IO) {
        if (lang.isBlank() || lang.lowercase().startsWith("en")) return@withContext emptyMap()
        lock.withLock {
            readSaved()
            genreNameCache[lang]?.let { return@withContext it }
        }
        val fetched = withTimeoutOrNull(6_000L) {
            coroutineScope {
                fun list(movie: Boolean, language: String) = async {
                    runCatching {
                        (if (movie) tmdbApi.getMovieGenres(KEY, language) else tmdbApi.getTvGenres(KEY, language)).body()?.genres
                    }.getOrNull().orEmpty()
                }
                val en = listOf(list(true, "en-US"), list(false, "en-US")).awaitAll().flatten().associate { it.id to it.name }
                val local = listOf(list(true, lang), list(false, lang)).awaitAll().flatten().associate { it.id to it.name }
                if (en.isEmpty() || local.isEmpty()) null else buildMap<String, String> {
                    en.forEach { (id, name) -> local[id]?.takeIf { it.isNotBlank() }?.let { put(name.lowercase(), it) } }
                    // TV's joined genres ("Action & Adventure") are split apart in the catalog.
                    en.forEach { (id, name) ->
                        val parts = name.split('&').map { it.trim() }
                        val localParts = local[id]?.split('&')?.map { it.trim() }
                        if (parts.size == 2 && localParts?.size == 2) parts.zip(localParts).forEach { (a, b) -> putIfAbsent(a.lowercase(), b) }
                    }
                }
            }
        } ?: return@withContext emptyMap()
        lock.withLock {
            genreNameCache[lang] = fetched
            save()
        }
        fetched
    }

    /** A director's films you have, in order (newest first). */
    suspend fun directorItems(id: Int, exclude: Set<String>, playlist: String?): List<VodItem> {
        val d = director(id) ?: return emptyList()
        return repository.inOrder(VodKind.MOVIE, d.films, exclude, playlist, d.films.size).map { it.second }
    }

    fun director(id: Int): Director? = directors.firstOrNull { it.id == id }

    // ------------------------------------------------------------ TMDB

    private suspend fun fetchTrending(): Map<VodKind, List<Trend>> = coroutineScope {
        val gate = Semaphore(6)
        VodKind.entries.associateWith { kind ->
            val media = if (kind == VodKind.SERIES) "tv" else "movie"
            (1..TRENDING_PAGES).map { page ->
                async {
                    gate.withPermit {
                        runCatching { tmdbApi.getTrending(media, KEY, page).body()?.results }.getOrNull().orEmpty()
                    }
                }
            }.awaitAll().flatten().mapNotNull { r ->
                val title = (r.title ?: r.name)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Trend(r.id, title, yearOf(r.releaseDate ?: r.firstAirDate), r.backdropPath?.let { BACKDROP + it })
            }.distinctBy { it.tmdbId }
        }
    }

    /**
     * Directors: the directors of movies you have (their TMDB ids from the provider, and this
     * week's trending ones you have), ranked by how many of those they made; then each one's
     * films, kept when you have at least two of them.
     */
    private suspend fun refreshDirectors() {
        try {
            val trend = trending(VodKind.MOVIE)
            val picks = trend.take(SAMPLE).map { OnDemandDatabase.TitlePick(it.tmdbId.toString(), it.title, it.year) }
            val owned = repository.inOrder(VodKind.MOVIE, picks, emptySet(), null, SAMPLE).map { picks[it.first].tmdbId!! }
            val sample = (owned + repository.moviesWithTmdb(SAMPLE).mapNotNull { it.tmdbId?.trim() })
                .mapNotNull { it.toIntOrNull() }.distinct().take(SAMPLE * 2)
            if (sample.isEmpty()) return
            val gate = Semaphore(6)
            data class Seen(val name: String, val photo: String?, var hits: Int)
            val seen = HashMap<Int, Seen>()
            coroutineScope {
                sample.map { id ->
                    async {
                        com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                        gate.withPermit { runCatching { tmdbApi.getMovieCredits(id, KEY).body()?.crew }.getOrNull().orEmpty() }
                    }
                }.awaitAll()
            }.forEach { crew ->
                crew.filter { it.job == "Director" && it.id != null && !it.name.isNullOrBlank() }.distinctBy { it.id }.forEach { c ->
                    val s = seen.getOrPut(c.id!!) { Seen(c.name!!, c.profilePath?.let { PHOTO + it }, 0) }
                    s.hits++
                }
            }
            val top = seen.entries.sortedByDescending { it.value.hits }.take(CANDIDATES)
            val found = coroutineScope {
                top.map { (id, s) ->
                    async {
                        com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                        val crew = gate.withPermit { runCatching { tmdbApi.getPersonCombinedCredits(id, KEY).body()?.crew }.getOrNull() }
                            ?: return@async null
                        val films = crew.filter { it.job == "Director" && (it.mediaType == null || it.mediaType == "movie") }
                            .distinctBy { it.id }
                            .sortedByDescending { it.releaseDate.orEmpty() }
                            .mapNotNull { f ->
                                val t = (f.title ?: f.originalTitle)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                                OnDemandDatabase.TitlePick(f.id.toString(), t, yearOf(f.releaseDate))
                            }
                        val have = repository.inOrder(VodKind.MOVIE, films, emptySet(), null, films.size).size
                        if (have < 2) null else Director(id, s.name, s.photo, films) to have
                    }
                }.awaitAll().filterNotNull()
            }
            val list = found.sortedByDescending { it.second }.take(MAX_DIRECTORS).map { it.first }
            lock.withLock {
                directors = list
                directorsAt = System.currentTimeMillis()
                save()
            }
            _updates.value++
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TidyView", "Could not find directors", e)
        }
    }

    // ------------------------------------------------------------ saved copy

    private fun readSaved() {
        if (loaded) return
        loaded = true
        runCatching {
            if (!file.exists()) return
            val o = JSONObject(file.readText())
            trendingAt = o.optLong("trendingAt")
            directorsAt = o.optLong("directorsAt")
            val t = o.optJSONObject("trending")
            trending = VodKind.entries.associateWith { kind ->
                val arr = t?.optJSONArray(kind.key) ?: JSONArray()
                (0 until arr.length()).map { i ->
                    val x = arr.getJSONObject(i)
                    Trend(x.getInt("id"), x.getString("t"), x.optInt("y").takeIf { it > 0 }, x.optString("b").takeIf { it.isNotBlank() })
                }
            }
            o.optJSONObject("genreNames")?.let { g ->
                g.keys().forEach { lang ->
                    val m = g.getJSONObject(lang)
                    genreNameCache[lang] = m.keys().asSequence().associateWith { m.getString(it) }
                }
            }
            val d = o.optJSONArray("directors") ?: JSONArray()
            directors = (0 until d.length()).map { i ->
                val x = d.getJSONObject(i)
                val f = x.getJSONArray("f")
                Director(x.getInt("id"), x.getString("n"), x.optString("p").takeIf { it.isNotBlank() }, (0 until f.length()).map { j ->
                    val y = f.getJSONObject(j)
                    OnDemandDatabase.TitlePick(y.optString("i").takeIf { it.isNotBlank() }, y.getString("t"), y.optInt("y").takeIf { it > 0 })
                })
            }
        }.onFailure { Log.w("TidyView", "Saved Tidy View lists unreadable", it) }
    }

    private fun save() {
        runCatching {
            val o = JSONObject()
            o.put("trendingAt", trendingAt)
            o.put("directorsAt", directorsAt)
            o.put("trending", JSONObject().apply {
                trending.forEach { (kind, list) ->
                    put(kind.key, JSONArray().apply {
                        list.forEach { t -> put(JSONObject().put("id", t.tmdbId).put("t", t.title).put("y", t.year ?: 0).put("b", t.backdrop.orEmpty())) }
                    })
                }
            })
            o.put("genreNames", JSONObject().apply {
                genreNameCache.forEach { (lang, m) -> put(lang, JSONObject().apply { m.forEach { (k, v) -> put(k, v) } }) }
            })
            o.put("directors", JSONArray().apply {
                directors.forEach { d ->
                    put(JSONObject().put("id", d.id).put("n", d.name).put("p", d.photo.orEmpty()).put("f", JSONArray().apply {
                        d.films.forEach { f -> put(JSONObject().put("i", f.tmdbId.orEmpty()).put("t", f.title).put("y", f.year ?: 0)) }
                    }))
                }
            })
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }.onFailure { Log.w("TidyView", "Could not save Tidy View lists", it) }
    }

    private fun yearOf(date: String?): Int? = date?.take(4)?.toIntOrNull()?.takeIf { it > 1800 }

    private companion object {
        val KEY: String = BuildConfig.TMDB_API_KEY
        const val BACKDROP = "https://image.tmdb.org/t/p/w780"
        const val PHOTO = "https://image.tmdb.org/t/p/w342"
        /** 25 pages of 20: TMDB's top 500 this week, so ~200 of them are likely in a big catalog. */
        const val TRENDING_PAGES = 25
        const val TRENDING_MS = 6 * 60 * 60 * 1000L
        const val DIRECTORS_MS = 3 * 24 * 60 * 60 * 1000L
        const val SAMPLE = 150
        const val CANDIDATES = 80
        const val MAX_DIRECTORS = 40
    }
}
