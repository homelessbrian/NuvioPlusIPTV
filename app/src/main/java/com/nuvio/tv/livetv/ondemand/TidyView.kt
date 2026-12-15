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
import kotlinx.coroutines.flow.first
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

/** Tidy View's TMDB lists, each shown as a Movies row and a Series row, in this order. */
enum class TidyList(val id: String, val tmdbPath: String?) {
    TRENDING("trend", null), POPULAR("popular", "popular"), TOP_RATED("top", "top_rated")
}

/** What can be switched off in Tidy View (the On Demand settings): saved as these ids. */
object TidyParts {
    const val PREFIX = "part:"
    const val GENRES = "part:genres"
    const val DIRECTORS = "part:directors"
    fun of(list: TidyList) = PREFIX + list.id
}

/**
 * Tidy View on the On Demand page: instead of the provider's own groups, Trending, Popular and
 * Top Rated rows of movies and series (your titles, in TMDB's order), then a Genres collection
 * and a Directors collection, each folder opening every matching title you have.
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
    private const val ADULT = "adult"
    /** The Genres collection's "Other" folder (titles in none of the genres shown). */
    const val OTHER_FOLDER = "__other"
    /** The Genres collection's "Adult" folder, last: adult groups, only while they aren't locked. */
    const val ADULT_FOLDER = "__adult"
    /** Cards shown only the first time, while titles are sorted into genres / directors are found (they don't open). */
    const val SORTING_FOLDER = "__sorting"
    const val FINDING_FOLDER = "__finding"
    const val GENRES = "tidy_genres"
    const val DIRECTORS = "tidy_directors"

    /** How many titles a Trending row shows at most. */
    const val TREND_LIMIT = 200

    fun trend(kind: VodKind, name: String) = VodCategory(PLAYLIST, kind, TREND, name, 0)
    /** A Trending / Popular / Top Rated row. */
    fun list(which: TidyList, kind: VodKind, name: String) = VodCategory(PLAYLIST, kind, which.id, name, 0)
    /** Which TMDB list a row shows, or null when it isn't one of those rows. */
    fun listOfRow(c: VodCategory): TidyList? = if (!isTidy(c)) null else TidyList.entries.firstOrNull { it.id == c.id }
    /** A Trending / Popular / Top Rated row's uid ("movie:tidy:popular"): TMDB's order, no Sort. */
    fun isListUid(uid: String) = TidyList.entries.any { uid.endsWith(":$PLAYLIST:${it.id}") }
    fun other(kind: VodKind, name: String) = VodCategory(PLAYLIST, kind, OTHER, name, 0)
    fun isOther(c: VodCategory) = isTidy(c) && c.id == OTHER
    fun adult(kind: VodKind, name: String) = VodCategory(PLAYLIST, kind, ADULT, name, 0)
    fun isAdult(c: VodCategory) = isTidy(c) && c.id == ADULT
    /** One of [TidyGenres.ALL] ([TidyGenres.Genre.key]); [shown] is the row's name ("Trending Comedy Movies"). */
    fun genre(kind: VodKind, key: String, shown: String) = VodCategory(PLAYLIST, kind, GENRE + key, shown, 0)
    /** [owned] is how many of the director's films you have (not how many they made). */
    fun director(d: TidyViewSource.Director, owned: Int) = VodCategory(PLAYLIST, VodKind.MOVIE, DIRECTOR + d.id, d.name, owned)

    fun isTidy(c: VodCategory) = c.playlistId == PLAYLIST
    fun isTrend(c: VodCategory) = isTidy(c) && c.id == TREND
    /** A Genres or Directors folder (opened from its collection, never shown as a row). */
    fun isFolder(c: VodCategory) = isTidy(c) && listOfRow(c) == null
    /** The collection folder a group belongs to ("comedy", [OTHER_FOLDER], "dir138"), or null for a row. */
    fun folderIdOf(c: VodCategory): String? = when {
        isOther(c) -> OTHER_FOLDER
        isAdult(c) -> ADULT_FOLDER
        genreOf(c) != null -> folderKey(genreOf(c)!!)
        directorOf(c) != null -> "dir" + directorOf(c)
        else -> null
    }
    fun genreOf(c: VodCategory): String? = c.id.takeIf { isTidy(c) && it.startsWith(GENRE) }?.removePrefix(GENRE)
    /** The Genres folder for one of [TidyGenres.ALL] ("comedy"). */
    fun genreFolder(g: TidyGenres.Genre) = folderKey(g.key)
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
    private val repository: OnDemandRepository,
    private val db: OnDemandDatabase
) {
    /** One trending title, in TMDB's order, with its [TidyGenres] bits. */
    data class Trend(val tmdbId: Int, val title: String, val year: Int?, val backdrop: String?, val genres: Int = 0)

    /** A director, every film they directed, and a wide picture from one of them (for the page's top). */
    data class Director(
        val id: Int, val name: String, val photo: String?, val films: List<OnDemandDatabase.TitlePick>, val backdrop: String? = null,
        /** From TMDB, for the page's top while their card is highlighted (in the app's language, else English). */
        val bio: String? = null, val born: String? = null, val died: String? = null, val place: String? = null
    )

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
    /** Popular and Top Rated (fetched in the background; the page never waits for them). */
    private var lists: Map<TidyList, Map<VodKind, List<Trend>>> = emptyMap()
    private val listsAt = HashMap<TidyList, Long>()
    private val listTriedAt = HashMap<TidyList, Long>()
    private val listJobs = HashMap<TidyList, Job>()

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

    /**
     * The saved Popular or Top Rated titles of [kind] (Trending: [trending]). Missing or old ones
     * are fetched in the background, and the page redraws when they're in ([updates]).
     */
    suspend fun titleList(which: TidyList, kind: VodKind): List<Trend> {
        if (which == TidyList.TRENDING) return trending(kind)
        return withContext(Dispatchers.IO) {
            lock.withLock {
                readSaved()
                refreshListIfDue(which)
                lists[which]?.get(kind).orEmpty()
            }
        }
    }

    /** Starts fetching Popular and Top Rated now when they're due (alongside Trending on the first open). */
    suspend fun warmLists() = withContext(Dispatchers.IO) {
        lock.withLock {
            readSaved()
            TidyList.entries.filter { it.tmdbPath != null }.forEach { refreshListIfDue(it) }
        }
    }

    /** Called under [lock]. */
    private fun refreshListIfDue(which: TidyList) {
        val now = System.currentTimeMillis()
        val maxAge = if (which == TidyList.TOP_RATED) TOP_RATED_MS else TRENDING_MS
        if (now - (listsAt[which] ?: 0L) <= maxAge || listJobs[which]?.isActive == true) return
        // Offline or TMDB down: not asked again on every page draw.
        if (now - (listTriedAt[which] ?: 0L) < LIST_RETRY_MS) return
        listTriedAt[which] = now
        listJobs[which] = scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
            val fresh = fetchList(which)
            if (fresh.values.any { it.isNotEmpty() }) {
                lock.withLock {
                    lists = lists + (which to fresh)
                    listsAt[which] = System.currentTimeMillis()
                    save()
                }
                _updates.value++
            }
        }
    }

    /** The saved directors (refreshed in the background when they're a few days old). */
    suspend fun directors(): List<Director> = withContext(Dispatchers.IO) {
        lock.withLock {
            readSaved()
            if ((directors.isEmpty() || directorsVersion != repository.version.value || System.currentTimeMillis() - directorsAt > DIRECTORS_MS) &&
                directorsJob?.isActive != true) {
                directorsJob = scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) { refreshDirectors() }
            }
            directors
        }
    }

    /** A Trending row: your titles in TMDB's order, and each one's TMDB backdrop (for genre tiles). */
    data class TrendRow(val items: List<VodItem>, val backdrops: List<String?>)

    private val rowCache = HashMap<String, TrendRow>()
    private val rankStamps = HashMap<VodKind, String>()
    private val countCache = HashMap<String, IntArray>()

    /**
     * Your copies of this week's trending [kind], at most [TidyIds.TREND_LIMIT]. Worked out once
     * per catalog version and setting ([stamp]) and kept, so going back to the page is instant.
     */
    suspend fun trendRow(kind: VodKind, exclude: Set<String>, playlist: String?, stamp: String): TrendRow =
        listRow(TidyList.TRENDING, kind, exclude, playlist, stamp)

    /** Like [trendRow], for any of the lists (Trending, Popular, Top Rated). */
    suspend fun listRow(which: TidyList, kind: VodKind, exclude: Set<String>, playlist: String?, stamp: String): TrendRow {
        val list = titleList(which, kind)
        val at = lock.withLock { if (which == TidyList.TRENDING) trendingAt else listsAt[which] ?: 0L }
        val prefix = "${which.id}|${kind.key}|"
        val key = "$prefix$stamp|$playlist|${exclude.size}:${exclude.hashCode()}|$at"
        synchronized(rowCache) { rowCache[key] }?.let { return it }
        val picks = list.map { OnDemandDatabase.TitlePick(it.tmdbId.toString(), it.title, it.year) }
        if (which == TidyList.TRENDING) {
            // Every copy of a trending title is marked with its place, for genre rows (trending first).
            val ranks = "$at|${repository.version.value}"
            // Written in the background: the page doesn't wait for it (or for a genre pass writing).
            if (synchronized(rankStamps) { rankStamps.put(kind, ranks) } != ranks) {
                scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
                    runCatching { db.setTrendRanks(kind, picks) }.onFailure { synchronized(rankStamps) { rankStamps.remove(kind) } }
                }
            }
        }
        val found = if (picks.isEmpty()) emptyList() else repository.inOrder(kind, picks, exclude, playlist, TidyIds.TREND_LIMIT)
        val row = TrendRow(found.map { it.second }, found.map { list[it.first].backdrop })
        synchronized(rowCache) {
            rowCache.keys.filter { it.startsWith(prefix) }.forEach { rowCache.remove(it) }
            rowCache[key] = row
        }
        return row
    }

    /**
     * How many titles of [kind] each genre has ([OnDemandDatabase.tidyGenreCounts]), with this
     * playlist and these groups left out. Counted once per catalog version and genre update.
     */
    suspend fun genreCounts(kind: VodKind, exclude: Set<String>, playlist: String?): IntArray {
        val key = "${kind.key}|${repository.version.value}|$genreStamp|$playlist|${exclude.size}:${exclude.hashCode()}"
        synchronized(countCache) { countCache[key] }?.let { return it }
        val counts = repository.tidyGenreCounts(kind, exclude, playlist)
        synchronized(countCache) {
            countCache.keys.filter { it.startsWith(kind.key + "|") }.forEach { countCache.remove(it) }
            countCache[key] = counts
        }
        return counts
    }

    // ------------------------------------------------------------ genres

    /** Goes up each time titles' genres were worked out (genre rows and counts are read again). */
    @Volatile var genreStamp = 0
        private set
    private var genreJob: Job? = null
    @Volatile private var taggedVersion = -1
    private var genreMade = 0L
    private var genreCheckedAt = 0L
    /** This device has sorted its titles into genres once (until then the page shows a "Sorting" card). */
    @Volatile private var genresSettled = false
    private val settledFlow = MutableStateFlow(false)
    @Volatile private var genreWaited = false

    /**
     * True once titles have been sorted into genres on this device. The very first time, waits up
     * to [waitMs] for that (once; later calls answer straight away) so the page opens sorted.
     */
    suspend fun genresReady(waitMs: Long): Boolean {
        withContext(Dispatchers.IO) { lock.withLock { readSaved() } }
        if (genresSettled) return true
        ensureGenres()
        if (genreWaited) return genresSettled
        genreWaited = true
        withTimeoutOrNull(waitMs) { settledFlow.first { it } }
        return genresSettled
    }

    /**
     * Makes sure every title has its genres, in the background ([updates] says when there are
     * new ones). The first time: straight away from the provider's genres and group names, then
     * from nuvio-data's genre file (downloaded once, looked at again twice a day) in a few seconds.
     */
    fun ensureGenres() {
        val version = repository.version.value
        if (genreJob?.isActive == true) return
        val fileDue = System.currentTimeMillis() - genreCheckedAt > GENRE_CHECK_MS
        if (version == taggedVersion && !fileDue) return
        genreJob = scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
            lock.withLock { readSaved() }
            try {
                // Quick first pass (no file yet, or new titles since the last one).
                if (runCatching { db.needsTidyGenres(orGuessed = false) }.getOrDefault(false)) tagged()
                taggedVersion = version
                if (System.currentTimeMillis() - genreCheckedAt > GENRE_CHECK_MS && downloadGenreFile()) tagged()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("TidyView", "Could not work out genres", e)
            }
            // The first sort is over (the genre file in, or tried): the "Sorting" card goes.
            if (!genresSettled) {
                genresSettled = true
                settledFlow.value = true
                lock.withLock { save() }
                _updates.value++
            }
        }
    }

    private fun tagged() {
        val n = db.tagTidyGenres()
        if (n > 0) {
            genreStamp++
            _updates.value++
        }
    }

    /** The genre file, when it's new (true when a new one was saved). */
    private suspend fun downloadGenreFile(): Boolean {
        val index = runCatching { JSONObject(httpText(GENRE_URL + "index.json")) }.getOrNull()
        lock.withLock {
            // Not there (offline, or not made yet): asked again in an hour rather than half a day.
            genreCheckedAt = System.currentTimeMillis() - if (index == null) GENRE_CHECK_MS - GENRE_RETRY_MS else 0L
            save()
        }
        val made = index?.optLong("made") ?: return false
        if (made <= 0 || (made == lock.withLock { genreMade } && db.hasGenreFile())) return false
        // Downloaded first, then read in: the catalog isn't held up while it downloads.
        val tmp = File(context.cacheDir, "tidy_genres.tsv.gz")
        val count = try {
            val ok = http.newCall(okhttp3.Request.Builder().url(GENRE_URL + "tmdb.tsv.gz").build()).execute().use { r ->
                val body = r.body
                if (!r.isSuccessful || body == null) false
                else { tmp.outputStream().use { out -> body.byteStream().copyTo(out) }; true }
            }
            if (!ok) return false
            java.util.zip.GZIPInputStream(tmp.inputStream().buffered()).bufferedReader().use { reader ->
                db.replaceGenreFile(generateSequence { reader.readLine() }.mapNotNull { parseGenreLine(it) })
            }
        } finally {
            tmp.delete()
        }
        if (count < 1000) return false
        lock.withLock {
            genreMade = made
            save()
        }
        return true
    }

    private fun parseGenreLine(line: String): OnDemandDatabase.GenreFileRow? {
        val f = line.split('\t')
        if (f.size < 5) return null
        val kind = when (f[0]) { "m" -> VodKind.MOVIE; "s" -> VodKind.SERIES; else -> return null }
        val bits = TidyGenres.fromTmdbIds(f[3])
        if (f[1].isBlank() || f[4].isBlank()) return null
        return OnDemandDatabase.GenreFileRow(kind, f[1], f[2].toIntOrNull(), bits, f[4], f.getOrNull(5))
    }

    private val http by lazy {
        com.nuvio.tv.livetv.data.ForkHttp.builder()
            .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            // Our builds read nuvio-data's files through our own service (see ForkService).
            .addInterceptor(com.nuvio.tv.livetv.data.ForkService.dataInterceptor)
            .build()
    }

    private fun httpText(url: String): String =
        http.newCall(okhttp3.Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            r.body?.string() ?: throw java.io.IOException("empty answer")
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

    /** The first look for directors on this device is still going (the page shows a "Finding" card). */
    fun directorsPending(): Boolean = !directorsTried && directors.isEmpty() && directorsAt == 0L
    @Volatile private var directorsTried = false

    private var visibleDirectors: Pair<String, List<Pair<Director, Int>>>? = null

    /**
     * The directors to show, each with how many of their films you have: only those with at least two
     * films in what you can see (the picked playlist, minus hidden groups), so a director's folder is
     * never empty when opened.
     */
    suspend fun directorsIn(exclude: Set<String>, playlist: String?): List<Pair<Director, Int>> {
        val all = directors()
        val key = "${System.identityHashCode(all)}|${exclude.hashCode()}|$playlist|${repository.version.value}"
        visibleDirectors?.takeIf { it.first == key }?.let { return it.second }
        // (The database reads every film in one go whatever the limit, so counting them all costs nothing extra.)
        val list = all.map { d -> d to repository.inOrder(VodKind.MOVIE, d.films, exclude, playlist, d.films.size).size }.filter { it.second >= 2 }
        visibleDirectors = key to list
        return list
    }

    // ------------------------------------------------------------ TMDB

    private suspend fun fetchTrending(): Map<VodKind, List<Trend>> = fetchList(TidyList.TRENDING)

    private suspend fun fetchList(which: TidyList): Map<VodKind, List<Trend>> = coroutineScope {
        val gate = Semaphore(6)
        VodKind.entries.associateWith { kind ->
            val media = if (kind == VodKind.SERIES) "tv" else "movie"
            (1..TRENDING_PAGES).map { page ->
                async {
                    gate.withPermit {
                        runCatching {
                            val path = which.tmdbPath
                            (if (path == null) tmdbApi.getTrending(media, KEY, page) else tmdbApi.getTitleList(media, path, KEY, page)).body()?.results
                        }.getOrNull().orEmpty()
                    }
                }
            }.awaitAll().flatten().mapNotNull { r ->
                val title = (r.title ?: r.name)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Trend(r.id, title, yearOf(r.releaseDate ?: r.firstAirDate), r.backdropPath?.let { BACKDROP + it },
                    TidyGenres.fromTmdbIds(r.genreIds.orEmpty().joinToString(",")))
            }.distinctBy { it.tmdbId }
        }
    }

    // What TMDB said, kept between refreshes so new movies in your VOD only cost a lookup for
    // those movies: each movie's directors, each director's films, and each director's details.
    private data class Person(val name: String, val photo: String?)
    private data class Film(val id: Int, val title: String, val year: Int?, val backdrop: String?, val votes: Int)
    private data class Filmography(val at: Long, val films: List<Film>)
    private data class Details(val at: Long, val lang: String, val bio: String?, val born: String?, val died: String?, val place: String?)
    private val movieDirectors = HashMap<Int, List<Int>>()
    private val people = HashMap<Int, Person>()
    private val filmographies = HashMap<Int, Filmography>()
    private val personDetails = HashMap<Int, Details>()
    private var lookupsLoaded = false
    private val lookupFile = File(context.filesDir, "tidy_directors.json")
    /** The catalog version the directors were last worked out for (new VOD = worked out again). */
    @Volatile private var directorsVersion = -1

    /**
     * Directors: the directors of movies you have (their TMDB ids from the provider, and this
     * week's trending ones you have), ranked by how many of those they made; then each one's
     * films, kept when you have at least two of them. Run again whenever your VOD changes; only
     * movies and directors not looked up before go to TMDB (looked up again after a month).
     */
    private suspend fun refreshDirectors() {
        try {
            val version = repository.version.value
            lock.withLock { readLookups() }
            val now = System.currentTimeMillis()
            val trend = trending(VodKind.MOVIE)
            val picks = trend.take(SAMPLE).map { OnDemandDatabase.TitlePick(it.tmdbId.toString(), it.title, it.year) }
            val owned = repository.inOrder(VodKind.MOVIE, picks, emptySet(), null, SAMPLE).map { picks[it.first].tmdbId!! }
            val sample = (owned + repository.moviesWithTmdb(SAMPLE).mapNotNull { it.tmdbId?.trim() })
                .mapNotNull { it.toIntOrNull() }.distinct().take(SAMPLE * 2)
            if (sample.isEmpty()) {
                directorsVersion = version
                lock.withLock { directorsAt = System.currentTimeMillis(); save() }
                return
            }
            val gate = Semaphore(6)
            // Each movie's directors: only movies not looked up before.
            val newMovies = lock.withLock { sample.filter { it !in movieDirectors } }
            coroutineScope {
                newMovies.map { id ->
                    async {
                        com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                        id to gate.withPermit { runCatching { tmdbApi.getMovieCredits(id, KEY).body() }.getOrNull() }
                    }
                }.awaitAll()
            }.forEach { (id, credits) ->
                val crew = credits?.crew ?: return@forEach
                val found = crew.filter { it.job == "Director" && it.id != null && !it.name.isNullOrBlank() }.distinctBy { it.id }
                lock.withLock {
                    movieDirectors[id] = found.map { it.id!! }
                    found.forEach { c -> people[c.id!!] = Person(c.name!!, c.profilePath?.let { PHOTO + it }) }
                }
            }
            val hits = HashMap<Int, Int>()
            lock.withLock { sample.forEach { m -> movieDirectors[m].orEmpty().forEach { hits[it] = (hits[it] ?: 0) + 1 } } }
            val top = hits.entries.sortedByDescending { it.value }.take(CANDIDATES).map { it.key }
            // Each candidate's films: from the saved list unless it's a month old.
            coroutineScope {
                lock.withLock { top.filter { id -> filmographies[id]?.let { now - it.at > LOOKUP_MS } != false } }.map { id ->
                    async {
                        com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                        val crew = gate.withPermit { runCatching { tmdbApi.getPersonCombinedCredits(id, KEY).body()?.crew }.getOrNull() }
                            ?: return@async
                        val films = crew.filter { it.job == "Director" && it.adult != true && (it.mediaType == null || it.mediaType == "movie") }
                            .distinctBy { it.id }
                            .sortedByDescending { it.releaseDate.orEmpty() }
                            .mapNotNull { f -> (f.title ?: f.originalTitle)?.takeIf { it.isNotBlank() }?.let { t ->
                                Film(f.id, t, yearOf(f.releaseDate), f.backdropPath?.let { BACKDROP + it }, f.voteCount ?: 0)
                            } }
                        lock.withLock { filmographies[id] = Filmography(now, films) }
                    }
                }.awaitAll()
            }
            val found = top.mapNotNull { id ->
                val (person, films) = lock.withLock { (people[id] ?: return@mapNotNull null) to (filmographies[id]?.films ?: return@mapNotNull null) }
                val filmPicks = films.map { OnDemandDatabase.TitlePick(it.id.toString(), it.title, it.year) }
                val have = repository.inOrder(VodKind.MOVIE, filmPicks, emptySet(), null, filmPicks.size).map { it.first }
                if (have.size < 2) return@mapNotNull null
                // The page's picture: the best-known of their films you have (any of theirs if none has one).
                val wide = (have.map { films[it] }.filter { it.backdrop != null }.maxByOrNull { it.votes }
                    ?: films.filter { it.backdrop != null }.maxByOrNull { it.votes })?.backdrop
                // Ranked by how well known the films you have are (their TMDB vote counts), not by how many.
                Director(id, person.name, person.photo, filmPicks, wide) to have.sumOf { films[it].votes.toLong() }
            }
            val lang = com.nuvio.tv.LocaleCache.localeTag.takeIf { it != com.nuvio.tv.LocaleCache.UNSET && it.isNotBlank() }
                ?: java.util.Locale.getDefault().toLanguageTag()
            val list = coroutineScope {
                found.sortedByDescending { it.second }.take(MAX_DIRECTORS).map { it.first }.map { d ->
                    async {
                        val saved = lock.withLock { personDetails[d.id] }?.takeIf { it.lang == lang && now - it.at <= LOOKUP_MS }
                        val info = saved ?: run {
                            com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                            val p = gate.withPermit { runCatching { tmdbApi.getPersonDetails(d.id, KEY, lang).body() }.getOrNull() }
                                ?: return@run null
                            val bio = p.biography?.takeIf { it.isNotBlank() }
                                ?: if (lang.lowercase().startsWith("en")) null
                                else gate.withPermit { runCatching { tmdbApi.getPersonDetails(d.id, KEY, "en-US").body()?.biography }.getOrNull() }
                                    ?.takeIf { it.isNotBlank() }
                            Details(now, lang, bio?.trim(), p.birthday?.takeIf { it.isNotBlank() }, p.deathday?.takeIf { it.isNotBlank() },
                                p.placeOfBirth?.takeIf { it.isNotBlank() }).also { lock.withLock { personDetails[d.id] = it } }
                        }
                        d.copy(bio = info?.bio, born = info?.born, died = info?.died, place = info?.place)
                    }
                }.awaitAll()
            }
            lock.withLock {
                val changed = list != directors
                directors = list
                directorsAt = System.currentTimeMillis()
                directorsVersion = version
                save()
                saveLookups()
                if (changed) _updates.value++
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not tried again for this catalog version (no retry on every page draw); the next VOD change or a day later does.
            directorsVersion = repository.version.value
            Log.w("TidyView", "Could not find directors", e)
        } finally {
            // The first look is over: a "Finding directors" card shown meanwhile goes (or turns into the directors).
            if (!directorsTried) {
                directorsTried = true
                if (directors.isEmpty()) _updates.value++
            }
        }
    }

    private fun readLookups() {
        if (lookupsLoaded) return
        lookupsLoaded = true
        runCatching {
            if (!lookupFile.exists()) return
            val o = JSONObject(lookupFile.readText())
            o.optJSONObject("m")?.let { m -> m.keys().forEach { k ->
                val a = m.getJSONArray(k); movieDirectors[k.toInt()] = (0 until a.length()).map { a.getInt(it) }
            } }
            o.optJSONObject("p")?.let { m -> m.keys().forEach { k ->
                val x = m.getJSONObject(k); people[k.toInt()] = Person(x.getString("n"), x.optString("p").takeIf { it.isNotBlank() })
            } }
            o.optJSONObject("f")?.let { m -> m.keys().forEach { k ->
                val x = m.getJSONObject(k); val a = x.getJSONArray("f")
                filmographies[k.toInt()] = Filmography(x.optLong("at"), (0 until a.length()).map { i ->
                    val y = a.getJSONObject(i)
                    Film(y.getInt("i"), y.getString("t"), y.optInt("y").takeIf { it > 0 }, y.optString("b").takeIf { it.isNotBlank() }, y.optInt("v"))
                })
            } }
            o.optJSONObject("d")?.let { m -> m.keys().forEach { k ->
                val x = m.getJSONObject(k)
                personDetails[k.toInt()] = Details(x.optLong("at"), x.optString("l"), x.optString("bio").takeIf { it.isNotBlank() },
                    x.optString("bd").takeIf { it.isNotBlank() }, x.optString("dd").takeIf { it.isNotBlank() }, x.optString("pl").takeIf { it.isNotBlank() })
            } }
        }.onFailure { Log.w("TidyView", "Saved director lookups unreadable", it) }
    }

    private fun saveLookups() {
        runCatching {
            // Only what's still useful: movies in this sample's world stay small (a few hundred).
            if (movieDirectors.size > 3_000) movieDirectors.clear()
            if (filmographies.size > 400) filmographies.clear()
            val o = JSONObject()
            o.put("m", JSONObject().apply { movieDirectors.forEach { (k, v) -> put(k.toString(), JSONArray(v)) } })
            val wanted = movieDirectors.values.flatten().toSet() + filmographies.keys
            people.keys.retainAll(wanted)
            o.put("p", JSONObject().apply { people.forEach { (k, v) -> put(k.toString(), JSONObject().put("n", v.name).put("p", v.photo.orEmpty())) } })
            o.put("f", JSONObject().apply { filmographies.forEach { (k, v) ->
                put(k.toString(), JSONObject().put("at", v.at).put("f", JSONArray().apply {
                    v.films.forEach { f -> put(JSONObject().put("i", f.id).put("t", f.title).put("y", f.year ?: 0).put("b", f.backdrop.orEmpty()).put("v", f.votes)) }
                }))
            } })
            personDetails.keys.retainAll(filmographies.keys)
            o.put("d", JSONObject().apply { personDetails.forEach { (k, v) ->
                put(k.toString(), JSONObject().put("at", v.at).put("l", v.lang).put("bio", v.bio.orEmpty()).put("bd", v.born.orEmpty())
                    .put("dd", v.died.orEmpty()).put("pl", v.place.orEmpty()))
            } })
            val tmp = File(lookupFile.parentFile, lookupFile.name + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(lookupFile)) { lookupFile.delete(); tmp.renameTo(lookupFile) }
        }.onFailure { Log.w("TidyView", "Could not save director lookups", it) }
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
            genreMade = o.optLong("genreMade")
            genreCheckedAt = o.optLong("genreCheckedAt")
            // Saved before this was kept: a device that already checked for the genre file has sorted once.
            genresSettled = o.optBoolean("genresSettled") || genreMade > 0 || genreCheckedAt > 0
            settledFlow.value = genresSettled
            val t = o.optJSONObject("trending")
            trending = VodKind.entries.associateWith { kind ->
                val arr = t?.optJSONArray(kind.key) ?: JSONArray()
                (0 until arr.length()).map { i ->
                    val x = arr.getJSONObject(i)
                    // Saved before genres were kept: fetched again in the background.
                    if (!x.has("g")) trendingAt = 0L
                    Trend(x.getInt("id"), x.getString("t"), x.optInt("y").takeIf { it > 0 }, x.optString("b").takeIf { it.isNotBlank() }, x.optInt("g"))
                }
            }
            lists = TidyList.entries.filter { it.tmdbPath != null }.associateWith { which ->
                listsAt[which] = o.optLong("list_${which.id}At")
                val l = o.optJSONObject("list_${which.id}")
                VodKind.entries.associateWith { kind ->
                    val arr = l?.optJSONArray(kind.key) ?: JSONArray()
                    (0 until arr.length()).map { i ->
                        val x = arr.getJSONObject(i)
                        Trend(x.getInt("id"), x.getString("t"), x.optInt("y").takeIf { it > 0 }, x.optString("b").takeIf { it.isNotBlank() }, x.optInt("g"))
                    }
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
                // Saved before directors had a wide picture or their details: looked up again in the background.
                if (!x.has("b") || !x.has("bio")) directorsAt = 0L
                Director(x.getInt("id"), x.getString("n"), x.optString("p").takeIf { it.isNotBlank() }, (0 until f.length()).map { j ->
                    val y = f.getJSONObject(j)
                    OnDemandDatabase.TitlePick(y.optString("i").takeIf { it.isNotBlank() }, y.getString("t"), y.optInt("y").takeIf { it > 0 })
                }, x.optString("b").takeIf { it.isNotBlank() }, x.optString("bio").takeIf { it.isNotBlank() },
                    x.optString("bd").takeIf { it.isNotBlank() }, x.optString("dd").takeIf { it.isNotBlank() }, x.optString("pl").takeIf { it.isNotBlank() })
            }
        }.onFailure { Log.w("TidyView", "Saved Tidy View lists unreadable", it) }
    }

    private fun save() {
        runCatching {
            val o = JSONObject()
            o.put("trendingAt", trendingAt)
            o.put("directorsAt", directorsAt)
            o.put("genreMade", genreMade)
            o.put("genreCheckedAt", genreCheckedAt)
            o.put("genresSettled", genresSettled)
            o.put("trending", JSONObject().apply {
                trending.forEach { (kind, list) ->
                    put(kind.key, JSONArray().apply {
                        list.forEach { t -> put(JSONObject().put("id", t.tmdbId).put("t", t.title).put("y", t.year ?: 0).put("b", t.backdrop.orEmpty()).put("g", t.genres)) }
                    })
                }
            })
            lists.forEach { (which, byKind) ->
                o.put("list_${which.id}At", listsAt[which] ?: 0L)
                o.put("list_${which.id}", JSONObject().apply {
                    byKind.forEach { (kind, list) ->
                        put(kind.key, JSONArray().apply {
                            list.forEach { t -> put(JSONObject().put("id", t.tmdbId).put("t", t.title).put("y", t.year ?: 0).put("b", t.backdrop.orEmpty()).put("g", t.genres)) }
                        })
                    }
                })
            }
            o.put("genreNames", JSONObject().apply {
                genreNameCache.forEach { (lang, m) -> put(lang, JSONObject().apply { m.forEach { (k, v) -> put(k, v) } }) }
            })
            o.put("directors", JSONArray().apply {
                directors.forEach { d ->
                    put(JSONObject().put("id", d.id).put("n", d.name).put("p", d.photo.orEmpty()).put("b", d.backdrop.orEmpty())
                        .put("bio", d.bio.orEmpty()).put("bd", d.born.orEmpty()).put("dd", d.died.orEmpty()).put("pl", d.place.orEmpty()).put("f", JSONArray().apply {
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
        /** Top Rated barely moves: once a day. */
        const val TOP_RATED_MS = 24 * 60 * 60 * 1000L
        const val LIST_RETRY_MS = 30 * 60 * 1000L
        const val DIRECTORS_MS = 24 * 60 * 60 * 1000L
        /** Saved TMDB lookups for directors (their films, their details) are redone after a month. */
        const val LOOKUP_MS = 30 * 24 * 60 * 60 * 1000L
        const val SAMPLE = 150
        const val CANDIDATES = 80
        const val MAX_DIRECTORS = 40
        /** nuvio-data's genre file (through our own service in our builds). */
        const val GENRE_URL = "https://raw.githubusercontent.com/homelessbrian/nuvio-data/main/genres/"
        const val GENRE_CHECK_MS = 12 * 60 * 60 * 1000L
        const val GENRE_RETRY_MS = 60 * 60 * 1000L
    }
}
