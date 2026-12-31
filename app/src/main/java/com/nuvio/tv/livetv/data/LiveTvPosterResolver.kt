package com.nuvio.tv.livetv.data

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.poster.CustomPosterScreen
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.model.supportsExtra
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.ui.LiveTvSearchBridge
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds the poster Nuvio would show for a program, by searching the user's own addon catalogs
 * (the same catalogs Nuvio's search uses) for the program title. Uses the Home poster settings,
 * so custom posters match what the home screen shows. Only an exact or very close title match is
 * used; a wrong poster is worse than none.
 */
@Singleton
class LiveTvPosterResolver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val addonRepository: AddonRepository,
    private val catalogRepository: CatalogRepository,
    private val store: LiveTvPosterStore,
    private val layoutPrefs: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
    private val tmdbService: com.nuvio.tv.core.tmdb.TmdbService,
    private val metaRepository: com.nuvio.tv.domain.repository.MetaRepository,
    private val addonPreferences: com.nuvio.tv.data.local.AddonPreferences
) {
    private val cache = boundedCache<String, Result>(4_000)
    private val mutex = Mutex()

    private data class Result(val found: FoundPoster?)

    // ---- Your poster provider (Settings › Layout › custom posters, as on Home). What's remembered
    // is the title's own picture and ids; the provider's picture is made from them each time it's
    // shown, so changing or removing the provider takes effect at once.

    /** TMDB titles with no IMDb id (or no answer), asked once per run. */
    private val noImdb = boundedSet<String>(1_000)

    private suspend fun posterPattern(): String = com.nuvio.tv.core.poster.patternForScreen(
        layoutPrefs.customPosterUrlPattern.first(), CustomPosterScreen.HOME, layoutPrefs.customPosterEnabledScreens.first()
    )

    /** The IMDb id behind a "tmdb:" id: many poster providers only know titles by it. */
    private suspend fun imdbOf(id: String, type: String): String? {
        val tmdb = id.takeIf { it.startsWith("tmdb:") }?.removePrefix("tmdb:")?.toIntOrNull() ?: return null
        val key = "$type:$tmdb"
        if (key in noImdb) return null
        val imdb = try {
            withTimeoutOrNull(4_000) { tmdbService.tmdbToImdb(tmdb, if (type == "movie") "movie" else "tv") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Someone else's request for the same title was dropped: not an answer, and not this lookup's end.
            kotlin.coroutines.coroutineContext.ensureActive()
            return null
        }
        if (imdb.isNullOrBlank()) { noImdb += key; return null }
        return imdb
    }

    /** Your poster provider's picture for a title when one is set, else its own picture ([raw]). */
    suspend fun withProvider(raw: String, id: String, imdbId: String?, type: String): String {
        val pattern = posterPattern()
        if (pattern.isBlank() || id.isBlank()) return raw
        val url = com.nuvio.tv.core.poster.CustomPosterUrlResolver.resolve(
            pattern = pattern,
            ids = com.nuvio.tv.core.poster.CustomPosterUrlResolver.extractIds(id, explicitImdbId = imdbId ?: imdbOf(id, type)),
            type = type,
            shape = "poster"
        ) ?: return raw
        // The provider has no picture for it: the title's own is shown.
        com.nuvio.tv.core.image.CustomPosterFallbackInterceptor.remember(url, raw)
        return url
    }

    /** The poster of a title picked with Fix match, from your poster provider when one is set. */
    suspend fun posterOf(hit: Hit): String? {
        val raw = hit.meta.rawPosterUrl ?: hit.meta.poster
        val type = hit.meta.type.toApiString(hit.meta.rawType)
        // Picks come from TMDB: your add-ons' poster for that title, like everywhere else.
        if (hit.addonBaseUrl == com.nuvio.tv.livetv.ondemand.VodMatchJson.TMDB_SOURCE) return posterInOrder(raw, hit.meta.id, hit.meta.imdbId, type)
        return withProvider(raw ?: return null, hit.meta.id, hit.meta.imdbId, hit.meta.type.toApiString(hit.meta.rawType))
    }

    /** Remembered as [key]; a "tmdb:" title's IMDb id is looked up once and kept with it. */
    private suspend fun show(key: String, found: FoundPoster?): String? {
        if (found == null) return null
        if (found.imdbId == null && found.id.startsWith("tmdb:") && posterPattern().isNotBlank()) {
            imdbOf(found.id, found.type)?.let { imdb ->
                val full = found.copy(imdbId = imdb)
                cache[key] = Result(full)
                withContext(kotlinx.coroutines.Dispatchers.IO) { store.put(key, full.encode()) }
                return withProvider(full.raw, full.id, imdb, full.type)
            }
        }
        return withProvider(found.raw, found.id, found.imdbId, found.type)
    }

    private fun foundOf(hit: Hit?): FoundPoster? {
        val m = hit?.meta ?: return null
        val raw = m.rawPosterUrl ?: m.poster ?: return null
        return FoundPoster(raw, m.id, m.imdbId?.takeIf { it.isNotBlank() }, m.type.toApiString(m.rawType))
    }

    /** Whether a program is a movie or a series, and how sure we are. */
    enum class Kind { MOVIE, SERIES }
    /**
     * What kind of title the guide suggests. [strong]: only that kind is searched. Otherwise
     * both are, and [weight] is how much the suggested kind counts when picking between
     * same-named titles (a show on a 24/7 channel counts for a lot more than a guess from length).
     */
    data class TypeHint(val kind: Kind, val strong: Boolean, val weight: Double = 15.0)

    /** What the guide says about the program, used to tell same-named titles apart. */
    data class Clues(
        /** When known (On Demand titles with a TMDB id), the match with this IMDb id wins. */
        val imdbId: String? = null,
        val year: Int? = null,
        val people: List<String> = emptyList(),
        val description: String? = null
    )

    private val matchCache = boundedCache<String, Hit>(3_000)
    @Volatile private var pausedUntil = 0L
    @Volatile private var failuresInARow = 0
    private val noMatch = boundedSet<String>(3_000)

    /**
     * On Demand: finds a provider title in your own addon catalogs, so it opens on Nuvio's
     * details page with your metadata and posters. Null if none of your catalogs has it.
     */
    suspend fun matchFor(title: String, series: Boolean, year: Int?, imdbId: String? = null, urgent: Boolean = false): Hit? {
        val query = LiveTvSearchBridge.cleanTitle(title).ifBlank { title.trim() }
        if (query.length < 2) return null
        addonListKey()
        val key = matchKey(query, series, year, imdbId)
        matchCache[key]?.let { return it }
        if (key in noMatch) return null
        // Back off new network work without hiding a match already found for this title.
        if (System.currentTimeMillis() < pausedUntil) return null
        // On Demand has its own small queue, so browsing movies never holds up the guide's posters.
        // Opening a title ([urgent]) doesn't wait behind poster lookups in the queue.
        return withContext(if (urgent) Urgency(true) else kotlin.coroutines.EmptyCoroutineContext) { (if (urgent) urgentPermits else vodPermits).withPermit {
            val attempt = Attempt()
            val hit = runCatching {
                lookup(query, TypeHint(if (series) Kind.SERIES else Kind.MOVIE, strong = true), Clues(imdbId = imdbId, year = year), attempt, strictYear = true)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()?.copy(list = listNow)
            if (hit != null) matchCache[key] = hit else if (attempt.reached) noMatch += key
            if (hit == null && !attempt.reached) {
                if (++failuresInARow >= 5) { pausedUntil = System.currentTimeMillis() + 60_000; failuresInARow = 0 }
            } else failuresInARow = 0
            hit
        } }
    }

    private fun matchKey(query: String, series: Boolean, year: Int?, imdbId: String?) =
        normalize(query) + "|" + series + "|" + (year ?: "") + "|" + (imdbId ?: "")

    /**
     * Whether [matchFor] gave a real answer for this title (found, or none of your catalogs has
     * it), rather than nothing because lookups were paused or the addons couldn't be reached.
     * A title with no real answer should be tried again later, not remembered as having none.
     */
    fun answered(title: String, series: Boolean, year: Int?, imdbId: String? = null): Boolean {
        val query = LiveTvSearchBridge.cleanTitle(title).ifBlank { title.trim() }
        if (query.length < 2) return true
        val key = matchKey(query, series, year, imdbId)
        return matchCache[key] != null || key in noMatch
    }

    private val titleHits = boundedCache<String, Hit>(500)

    /**
     * Recordings: the title in your addons' catalogs that a recorded show's name matches (movie
     * or series), so its artwork (backdrop and logo) can be shown. Null if there's no good match.
     */
    suspend fun titleFor(name: String, hint: TypeHint? = null, cluesIn: Clues = Clues(), urgent: Boolean = false): Hit? {
        if (LiveTvRepository.isPlaceholderTitle(name) || isGenericName(name)) return null
        val query = LiveTvSearchBridge.cleanTitle(name).ifBlank { name.trim() }
        if (query.length < 2) return null
        addonListKey()
        // What the guide says about it (year, cast, description) picks between same-named titles,
        // the same way the poster is picked. A year in the title counts when the guide gives none.
        val clues = if (cluesIn.year == null) LiveTvSearchBridge.yearInTitle(name)?.let { cluesIn.copy(year = it) } ?: cluesIn else cluesIn
        // A recording with an episode number is a show: only shows are looked at (a same-named film can't win).
        val key = normalize(query) + (hint?.let { "|" + it.kind + it.strong } ?: "") + "|" + (clues.year ?: "") +
            (if (hint?.kind != Kind.SERIES) descriptionKey(clues.description) else "")
        titleHits[key]?.let { return it }
        // [urgent]: someone is waiting for it (Find & stream in the guide): the fast lane.
        val hit = withContext(Urgency(urgent)) {
            (if (urgent) urgentTitlePermits else permits).withPermit {
                val attempt = Attempt()
                val queries = listOf(query) + showNameCandidates(name, null).filter { normalize(it) != key }.take(1)
                var found: Hit? = null
                for (q in queries) {
                    found = try {
                        lookup(q, hint, if (q == query) clues else clues.copy(year = null), attempt)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    if (found != null) break
                }
                found
            }
        }
        if (hit != null) titleHits[key] = hit
        return hit
    }

    /**
     * "Test poster lookup" in settings: what the lookup sees for [title], in plain words, to
     * track down why a poster isn't showing. In the user's language (the error detail from an
     * addon itself stays as the addon worded it).
     */
    suspend fun diagnose(title: String): String {
        val strings = context.withAppLocale()
        val query = LiveTvSearchBridge.cleanTitle(title).ifBlank { title.trim() }
        val addons = withTimeoutOrNull(8_000) {
            addonRepository.getInstalledAddons().first { it.enabledAddons().isNotEmpty() }
        }?.enabledAddons() ?: return strings.getString(R.string.iptv_poster_diag_no_addons)
        val targets = searchTargets(addons)
        if (targets.isEmpty()) {
            return strings.getString(R.string.iptv_poster_diag_no_searchable, addons.size)
        }
        val lines = ArrayList<String>()
        lines += strings.getString(R.string.iptv_poster_diag_searching, query, targets.size, MAX_CATALOGS)
        val results = kotlinx.coroutines.coroutineScope {
            targets.take(MAX_CATALOGS * 2).map { (addon, catalog) ->
                async {
                    val r = withTimeoutOrNull(6_000) {
                        catalogRepository.getCatalog(
                            addonBaseUrl = addon.baseUrl, addonId = addon.id, addonName = addon.displayName,
                            catalogId = catalog.id, catalogName = catalog.name, type = catalog.apiType,
                            extraArgs = mapOf("search" to query), posterScreen = CustomPosterScreen.HOME
                        ).first { it !is NetworkResult.Loading }
                    }
                    Triple(addon, catalog, r)
                }
            }.map { it.await() }
        }
        val wanted = normalize(query)
        results.forEach { (addon, catalog, r) ->
            val text = when (r) {
                null -> strings.getString(R.string.iptv_poster_diag_timed_out)
                is NetworkResult.Error -> strings.getString(R.string.iptv_poster_diag_error, r.message)
                is NetworkResult.Success -> {
                    val items = r.data.items
                    val exact = items.firstOrNull { normalize(it.name) == wanted }
                    when {
                        exact == null -> strings.getString(R.string.iptv_poster_diag_results_no_match, items.size)
                        exact.poster.isNullOrBlank() -> strings.getString(R.string.iptv_poster_diag_results_no_poster, items.size, exact.name)
                        else -> strings.getString(R.string.iptv_poster_diag_results_with_poster, items.size, exact.name)
                    }
                }
                else -> strings.getString(R.string.iptv_poster_diag_no_answer)
            }
            lines += strings.getString(R.string.iptv_poster_diag_catalog_line, addon.displayName, catalog.name, catalog.apiType, text)
        }
        return lines.joinToString("\n")
    }

    /** Tracks whether a lookup actually reached any catalog (so failures aren't remembered). */
    private class Attempt { @Volatile var reached = false }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private val inFlight = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<String?>>()
    // A few lookups at once, so one slow title doesn't hold up every other poster.
    private val permits = kotlinx.coroutines.sync.Semaphore(3)
    // On Demand's posters: four titles at once, each asking your addons' catalogs together.
    private val vodPermits = kotlinx.coroutines.sync.Semaphore(4)
    private val requestPermits = kotlinx.coroutines.sync.Semaphore(4)
    private val urgentPermits = kotlinx.coroutines.sync.Semaphore(2)

    /**
     * Marks a lookup as for the show you're looking at right now (fast lane), as opposed to a
     * background fetch ahead of time (slow lane, never in the way).
     */
    private class Urgency(val urgent: Boolean) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<Urgency>
    }

    /** Fast lane: the highlighted show. More at once, and a shorter wait for slow addons. */
    private val urgentTitlePermits = kotlinx.coroutines.sync.Semaphore(2)
    private val urgentRequestPermits = kotlinx.coroutines.sync.Semaphore(6)
    /** Slow lane: fetching ahead of time, one search at a time. */
    private val backgroundRequestPermits = kotlinx.coroutines.sync.Semaphore(1)
    private val inFlightUrgent = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<String?>>()

    // ---- Your add-on list: which add-ons, in which order. Posters come from the highest one that has the
    // title, so what was found with another list (or another profile's) is looked up again.

    private val addonList = kotlinx.coroutines.flow.combine(
        addonPreferences.installedAddonUrls, addonPreferences.addonEnabledStates
    ) { urls, enabled ->
        val text = urls.joinToString("\n") + "|" + enabled.filterValues { !it }.keys.sorted().joinToString("\n")
        Integer.toHexString(text.hashCode()) + Integer.toHexString(text.length)
    }.stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Lazily, null)

    /** The add-on list as last seen by [addonListKey] ("" before that). Only a fingerprint: it holds no address. */
    @Volatile var listNow: String = ""
        private set

    /** A short fingerprint of your add-on list; a changed list forgets what this run found with the old one. */
    suspend fun addonListKey(): String {
        val now = addonList.value ?: withTimeoutOrNull(3_000) { addonList.filterNotNull().first() } ?: return listNow
        if (now != listNow) synchronized(this) {
            if (now != listNow) {
                if (listNow.isNotEmpty()) clearFound()
                listNow = now
            }
        }
        return now
    }

    /** Title id -> the poster your add-ons give for it ("" = none of them has one). */
    private val exactPosters = boundedCache<String, String>(2_000)
    private val exactPermits = kotlinx.coroutines.sync.Semaphore(3)

    /**
     * The poster your add-ons give for exactly this title ([id]: "tt…" or "tmdb:…"), from the highest one in your
     * list that has it, the same way Nuvio's title pages ask them. Saved on the TV. Null: none has it, or no answer.
     */
    suspend fun addonPoster(id: String, imdbId: String?, type: String): String? {
        val kind = if (type == "movie") "movie" else "series"
        val imdb = listOfNotNull(imdbId, id).firstOrNull { it.startsWith("tt") }?.substringBefore(':') ?: imdbOf(id, kind)
        val ask = imdb ?: id.takeIf { it.startsWith("tmdb:") } ?: return null
        val key = addonListKey() + "#id|" + kind + "|" + ask
        exactPosters[key]?.let { return it.ifEmpty { null } }
        withContext(kotlinx.coroutines.Dispatchers.IO) { store.get(key) }?.let { exactPosters[key] = it; return it.ifEmpty { null } }
        return exactPermits.withPermit {
            exactPosters[key]?.let { return@withPermit it.ifEmpty { null } }
            withTimeoutOrNull(8_000) { addonRepository.getInstalledAddons().first { it.enabledAddons().isNotEmpty() } } ?: return@withPermit null
            val answer = try {
                withTimeoutOrNull(8_000) { metaRepository.getMetaFromAllAddons(kind, ask).first { it !is NetworkResult.Loading } }
            } catch (e: kotlinx.coroutines.CancellationException) {
                kotlin.coroutines.coroutineContext.ensureActive()
                null
            } catch (e: Exception) {
                null
            }
            val poster = (answer as? NetworkResult.Success)?.data?.poster?.takeIf { it.isNotBlank() }
            // "None" is only remembered when they all answered.
            if (answer is NetworkResult.Success || (answer as? NetworkResult.Error)?.code == NetworkResult.META_NOT_FOUND_CODE) {
                exactPosters[key] = poster.orEmpty()
                withContext(kotlinx.coroutines.Dispatchers.IO) { store.put(key, poster) }
            }
            poster
        }
    }

    /**
     * The poster to show for a title known by its [id], by the same rule as the rest of the app: your poster provider's
     * when one is set, else your add-ons' (the highest that has it), else its own [raw] one. A [raw] picture that
     * isn't TMDB's or TVmaze's plain one came from an add-on already and stays.
     */
    suspend fun posterInOrder(raw: String?, id: String, imdbId: String?, type: String): String? {
        val plain = raw.isNullOrBlank() || PLAIN_HOSTS.any { raw.startsWith(it) }
        val own = if (!plain || (!raw.isNullOrBlank() && posterPattern().isNotBlank())) raw else addonPoster(id, imdbId, type) ?: raw
        return own?.takeIf { it.isNotBlank() }?.let { withProvider(it, id, imdbId, type) }
    }

    /** Forgets every Live TV poster and show info, so they're looked up again from your addons. */
    fun clearAll() {
        clearFound()
        aboutCache.clear()
        aboutMisses.clear()
        tmdbNamedCache.clear()
        inFlight.clear()
        inFlightUrgent.clear()
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { store.clear() }
    }

    /** What this run found in your add-ons. */
    private fun clearFound() {
        cache.clear()
        matchCache.clear()
        noMatch.clear()
        titleHits.clear()
        exactPosters.clear()
    }

    suspend fun posterFor(programTitle: String, hint: TypeHint? = null, cluesIn: Clues = Clues(), urgent: Boolean = true): String? {
        // "Programming" and the like aren't shows: the channel logo is the right picture.
        if (LiveTvRepository.isPlaceholderTitle(programTitle)) return null
        // "Netflix Drama", "Horror Movies", "Asian Kids Dubbed": a kind of thing, not a title.
        if (isGenericName(programTitle)) return null
        // A year in the title ("American Pie: Reunion (2012)") is used as the year clue.
        val clues = if (cluesIn.year == null) LiveTvSearchBridge.yearInTitle(programTitle)?.let { cluesIn.copy(year = it) } ?: cluesIn else cluesIn
        val query = LiveTvSearchBridge.cleanTitle(programTitle).ifBlank { programTitle.trim() }
        if (query.length < 2) return null
        // One lookup per show (not per episode): the key is the title, kind and year. Not a show:
        // its description too, so two different films with the same name each get their own
        // poster instead of the first one found being used for both.
        val titleKey = (if (query.contains(": ")) "c2|" else "") +
            normalize(query) + "|" + (hint?.kind ?: "any") + "|" + (hint?.weight?.toInt() ?: 0) + "|" + (clues.year ?: "") +
            (if (hint?.kind != Kind.SERIES) descriptionKey(clues.description) else "")
        val key = addonListKey() + "#" + titleKey
        cache[key]?.let { return show(key, it.found) }
        // Remembered from an earlier session: no search needed. Saved by an older version, it's
        // only a picture with no ids: with a poster provider set it's looked up once more (and
        // still used if that finds nothing).
        var older: String? = null
        withContext(kotlinx.coroutines.Dispatchers.IO) { store.get(key) }?.let { saved ->
            val found = FoundPoster.decode(saved)
            if (found == null && saved.isNotEmpty()) {
                if (posterPattern().isBlank()) return saved
                older = saved
            } else {
                cache[key] = Result(found)
                return show(key, found)
            }
        }
        // Found with another add-on list (or by an older version): looked up again, and used if that finds nothing.
        if (older == null) older = withContext(kotlinx.coroutines.Dispatchers.IO) { store.get(titleKey) }?.takeIf { it.isNotEmpty() }?.let { saved ->
            FoundPoster.decode(saved)?.let { withProvider(it.raw, it.id, it.imdbId, it.type) } ?: saved
        }
        // Fetching ahead (the rest of the group): runs as part of the caller, so it stops the
        // moment you move on to another group. It used to carry on by itself, so scrolling
        // through many groups queued hundreds of searches that kept the box busy for minutes,
        // even in full screen, and the video turned into a slide show.
        if (!urgent) {
            inFlightUrgent[key]?.let { return runCatching { it.await() }.getOrNull() ?: older }
            return withContext(Urgency(false)) {
                permits.withPermit { resolve(programTitle, query, hint, clues, key) }
            } ?: older
        }
        // One lookup per title at a time. Started only after it's registered, so a finished
        // lookup can never be left behind and answer "no poster" forever.
        // The show you're looking at gets its own lookup in the fast lane, even if a slower
        // background fetch for the same title is already under way.
        val lane = if (urgent) inFlightUrgent else inFlight
        val fresh = scope.async(Urgency(urgent), start = kotlinx.coroutines.CoroutineStart.LAZY) {
            (if (urgent) urgentTitlePermits else permits).withPermit { resolve(programTitle, query, hint, clues, key) }
        }
        val job = lane.putIfAbsent(key, fresh) ?: fresh.also { d ->
            d.invokeOnCompletion { lane.remove(key, d) }
            d.start()
        }
        if (job !== fresh) fresh.cancel()
        return runCatching { job.await() }.getOrNull() ?: older
    }

    private suspend fun resolve(programTitle: String, query: String, hint: TypeHint?, clues: Clues, key: String): String? {
        cache[key]?.let { return show(key, it.found) }
        if (System.currentTimeMillis() < pausedUntil) return null
        val attempt = Attempt()
        // Titles like "The Game - The Trey Wiggs Taps Back Episode" glue the show and episode
        // together. For series, try the show name first (that's what catalogs know); otherwise
        // the whole title first. Only one extra lookup, and only when the title has a separator.
        val shows = showNameCandidates(programTitle, null).filter { normalize(it) != normalize(query) }.take(1)
        // "Show: Episode" (series only) is tried after the whole title, and only as a series:
        // plenty of shows have a colon in their real name ("Fast: Home Rescue"), and "Fast" on its
        // own found a 2010 movie called FAST.
        val colonShow = colonShowName(programTitle, hint)?.takeIf { c -> normalize(c) != normalize(query) && shows.none { normalize(it) == normalize(c) } }
        val seriesOnly = hint?.copy(kind = Kind.SERIES, strong = true)
        val attempts = buildList {
            if (hint?.kind == Kind.SERIES) shows.forEach { add(it to true) }
            add(query to false)
            if (hint?.kind != Kind.SERIES) shows.forEach { add(it to true) }
            // 24/7 channels often put a brand in front ("OnePlay Paw Patrol"): if the full name
            // finds nothing, try it without the first word, then the first two.
            if (hint?.weight == SHOW_247_WEIGHT) {
                val words = query.split(' ').filter { it.isNotBlank() }
                for (drop in 1..2) {
                    if (words.size - drop >= 1) {
                        val rest = words.drop(drop).joinToString(" ")
                        if (rest.length >= 3) add(rest to true)
                    }
                }
            }
        }
        var poster: FoundPoster? = null
        for ((q, isShowName) in attempts + listOfNotNull(colonShow?.let { it to true })) {
            val hit = try {
                // For a show name, the guide's year belongs to the episode, so leave it out.
                if (q == colonShow) lookup(q, seriesOnly, clues.copy(year = null), attempt)
                // An episode number (or the guide saying "series") stays a sure sign it's a show,
                // for the show name too: it used to be relaxed here, which let a movie with the
                // same short name win.
                else if (isShowName) lookup(q, if (hint?.strong == true && hint.kind == Kind.SERIES) hint else hint?.copy(strong = false), clues.copy(year = null), attempt)
                else lookup(q, hint, clues, attempt)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            poster = foundOf(hit)
            if (poster != null) break
        }
        // None of your addons' catalogs has it (shows like "SportsCenter" often aren't in them):
        // TMDB's own entry with exactly that name, if there is one.
        if (poster == null) {
            for ((q, isShowName) in attempts + listOfNotNull(colonShow?.let { it to true })) {
                poster = runCatching { tmdbPoster(q, if (q == colonShow) seriesOnly else hint, if (isShowName) null else clues.year, if (isShowName) null else clues.description) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                    .getOrNull()
                if (poster != null) break
            }
            // Now that it's known which title it is, your add-ons are asked for that one.
            poster = poster?.let { p -> addonPoster(p.id, null, p.type)?.let { p.copy(raw = it) } ?: p }
        }
        // Only remember "no poster" when the catalogs actually answered. If addons hadn't
        // loaded yet or the network failed, try again next time instead of showing a logo forever.
        if (poster != null || attempt.reached) {
            cache[key] = Result(poster)
            store.put(key, poster?.encode()) // remembered across restarts
        }
        // Addons not answering (rate limits, offline): back off for a minute.
        if (poster == null && !attempt.reached) {
            if (++failuresInARow >= 5) { pausedUntil = System.currentTimeMillis() + 60_000; failuresInARow = 0 }
        } else failuresInARow = 0
        return show(key, poster)
    }

    private suspend fun lookup(query: String, hint: TypeHint?, clues: Clues, attempt: Attempt, strictYear: Boolean = false): Hit? {
        // Wait for the installed addons to load (the first value can be an empty placeholder).
        val addons = withTimeoutOrNull(8_000) {
            addonRepository.getInstalledAddons().first { it.enabledAddons().isNotEmpty() }
        }?.enabledAddons() ?: return null
        val all = searchTargets(addons)
        if (hint == null) return lookupIn(query, all.take(MAX_CATALOGS), clues, attempt, strictYear = strictYear)
        val preferredType = if (hint.kind == Kind.MOVIE) "movie" else "series"
        val preferred = all.filter { it.second.apiType == preferredType }.take(MAX_CATALOGS)
        // Strong hint (episode number, or the guide says "Movie"): only that kind. That's how a
        // sitcom never ends up with a movie poster.
        if (hint.strong) return lookupIn(query, preferred, clues, attempt, strictYear = strictYear)
        // Weak hint (just the show's length): look at both kinds and pick the likeliest. A
        // two-hour reality episode ("Bachelor in Paradise") used to stop at the first movie with
        // the same name (a 1961 film) without ever looking at the show.
        val others = all.filter { it.second.apiType != preferredType }.take(MAX_CATALOGS)
        return lookupIn(query, preferred + others, clues, attempt, preferredType, hint.weight, strictYear = strictYear)
    }

    /**
     * Collects every result with the right title, then picks the best one: same release year
     * wins (Total Recall 1990 vs 2012), then shared cast/directors, then how much the
     * descriptions have in common. If the guide gives a year and no result is within a year of
     * it, nothing is shown rather than a poster for the wrong film.
     */
    private suspend fun lookupIn(
        query: String,
        targets: List<Pair<Addon, CatalogDescriptor>>,
        clues: Clues,
        attempt: Attempt
,
        /** A weak preference for "movie" or "series" (from the show's length). */
        preferredType: String? = null,
        preferredWeight: Double = 15.0,
        /**
         * On Demand: the provider's year is the release year, so a same-named title from another
         * year is a different film ("Reporting Live", a 2026 film, got a 3-minute short's poster
         * and details). Titles more than a year off are left out; no match beats a wrong one.
         */
        strictYear: Boolean = false
    ): Hit? {
        val wanted = normalize(query)
        val exact = LinkedHashMap<String, Hit>()
        // Where each title came in its catalog's search results (addons list the best known /
        // most popular first): used to break ties between same-named titles.
        val rankOf = HashMap<String, Int>()
        var closeMatch: Hit? = null

        // Ask every catalog at once (not one after another), so a slow addon costs a few seconds
        // instead of holding up the poster while each catalog is tried in turn.
        val lane = kotlin.coroutines.coroutineContext[Urgency]
        // Fast lane (the show on screen, a title being opened): several searches at once, and a
        // slow addon is given up on sooner. Slow lane (Live TV fetching ahead): one at a time,
        // never in the way. Everything else (On Demand's poster grid) as before.
        val lanePermits = when (lane?.urgent) {
            true -> urgentRequestPermits
            false -> backgroundRequestPermits
            null -> requestPermits
        }
        val waitMs = if (lane?.urgent == true) 3_000L else 6_000L
        val results = kotlinx.coroutines.coroutineScope {
            targets.map { (addon, catalog) ->
                async {
                    lanePermits.withPermit {
                        withTimeoutOrNull(waitMs) {
                            catalogRepository.getCatalog(
                                addonBaseUrl = addon.baseUrl,
                                addonId = addon.id,
                                addonName = addon.displayName,
                                catalogId = catalog.id,
                                catalogName = catalog.name,
                                type = catalog.apiType,
                                extraArgs = mapOf("search" to query),
                                posterScreen = CustomPosterScreen.HOME
                            ).first { it !is NetworkResult.Loading }
                        }
                    }
                }
            }.map { it.await() }
        }

        for ((i, result) in results.withIndex()) {
            if (result is NetworkResult.Success) attempt.reached = true
            val (addon, catalog) = targets[i]
            val items = (result as? NetworkResult.Success)?.data?.items.orEmpty()
            items.withIndex()
                .filter { (_, it) -> normalize(it.name) == wanted && !it.poster.isNullOrBlank() }
                .forEach { (idx, it) ->
                    val id = it.imdbId ?: it.id
                    exact.putIfAbsent(id, Hit(it, addon.baseUrl, catalog.apiType))
                    rankOf[id] = minOf(rankOf[id] ?: Int.MAX_VALUE, idx)
                }
            if (closeMatch == null) {
                closeMatch = items.take(5).firstOrNull { item ->
                    val n = normalize(item.name)
                    !item.poster.isNullOrBlank() && n.isNotEmpty() &&
                        (n.startsWith(wanted) || wanted.startsWith(n)) &&
                        minOf(n.length, wanted.length) * 10 >= maxOf(n.length, wanted.length) * 7
                }?.let { Hit(it, addon.baseUrl, catalog.apiType) }
            }
        }

        val wantYear = clues.year
        if (strictYear && wantYear != null) {
            exact.entries.removeAll { entry ->
                val y = yearOf(entry.value.meta)
                y != null && kotlin.math.abs(y - wantYear) > 1
            }
        }
        if (exact.isNotEmpty()) {
            // Year, cast and description pick the best of several same-named titles; they never
            // throw away the only match (guides' years are often the airing, not the release).
            // Several titles with the same name ("The Office": a 1981 title, the UK series, the US
            // series): TMDB's vote counts say which one people actually know, a real measure of
            // popularity. Strong, but a matching year from the guide still comes first.
            // The guide's description, when it clearly tells of one of them, decides over
            // popularity (two films called "Halloween": the one the listing describes).
            val described = if (exact.size > 1) tmdbDescribed(query, clues.description) else null
            val favourite = if (exact.size > 1 && described == null) tmdbFavourite(query) else null
            val best = exact.entries.maxByOrNull { (id, hit) ->
                score(hit.meta, clues) + popularity(hit, clues, rankOf[id] ?: 10, preferredType, preferredWeight) +
                    (described?.let { d -> describedBonus(hit, d) } ?: 0.0) +
                    (favourite?.let { fav -> tmdbBonus(hit, fav) } ?: 0.0)
            }!!.value
            // Two add-ons can list the same title under different ids: the poster is the higher one's.
            val higher = exact.values.takeWhile { it !== best }.firstOrNull { sameTitle(it, best) } ?: return best
            return best.copy(meta = best.meta.copy(poster = higher.meta.poster, rawPosterUrl = higher.meta.rawPosterUrl))
        }
        val close = closeMatch ?: return null
        if (clues.year != null) {
            val y = yearOf(close.meta)
            if (y != null && kotlin.math.abs(y - clues.year) > 1) return null
        }
        return close
    }

    /**
     * Tie-breakers between same-named titles when the guide gives no year: the kind the show's
     * length suggests, how high the title came in the search results (addons list the best
     * known first), how recent it is (TV guides are mostly current shows and recent films), and
     * whether it's rated. Small next to a matching year, cast or ID, which still decide first.
     */
    private fun popularity(hit: Hit, clues: Clues, rank: Int, preferredType: String?, preferredWeight: Double = 15.0): Double {
        var bonus = 0.0
        if (preferredType != null && hit.type == preferredType) bonus += preferredWeight
        bonus += (8 - rank).coerceAtLeast(0) * 5.0
        if (clues.year == null) {
            val y = yearOf(hit.meta)
            val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
            if (y != null) {
                if (y >= thisYear - 25) bonus += 30.0
                else if (y < thisYear - 45) bonus -= 15.0
            }
            // A show that's still running ("2014-") is very likely what's on.
            if (hit.type == "series" && (hit.meta.releaseInfo ?: "").trim().endsWith("-")) bonus += 20.0
        }
        hit.meta.imdbRating?.let { if (it >= 6f) bonus += 10.0 }
        return bonus
    }

    private val aboutCache = boundedCache<String, Hit>(500)
    private val aboutMisses = boundedSet<String>(500)

    /**
     * What a title is (description, poster, year, rating) by its name alone, show or movie: for
     * 24/7 channels, which play one show (or one actor's films) around the clock with no guide.
     */
    suspend fun aboutTitle(name: String, urgent: Boolean = true): MetaPreview? {
        val key = normalize(name)
        if (key.length < 2 || key in aboutMisses || isGenericName(name)) return null
        aboutCache[key]?.let { return it.meta }
        val attempt = Attempt()
        var finished = false
        // The channel on screen goes in the fast lane; fetching ahead for the rest of the group
        // goes in the slow lane, one search at a time, so it never holds up the one you're on.
        val hit = withContext(Urgency(urgent)) {
            runCatching {
                withTimeoutOrNull(if (urgent) 15_000L else 60_000L) {
                    val hint = TypeHint(Kind.SERIES, strong = false, weight = SHOW_247_WEIGHT)
                    var found = lookup(name, hint, Clues(), attempt)
                    // A brand in front ("OnePlay Paw Patrol"): without the first word, then two.
                    if (found == null) {
                        val w = name.split(' ').filter { it.isNotBlank() }
                        for (drop in 1..2) {
                            val rest = w.drop(drop).joinToString(" ")
                            if (w.size - drop < 1 || rest.length < 3) continue
                            found = lookup(rest, hint, Clues(), attempt)
                            if (found != null) break
                        }
                    }
                    finished = true
                    found
                }
            }.getOrNull()
        }
        when {
            hit != null -> aboutCache[key] = hit
            // Only a real "your addons don't have it" is remembered. A lookup that ran out of time
            // (busy addons, many channels at once) is tried again next time, instead of leaving
            // the channel without a poster for the rest of the session.
            finished && attempt.reached -> aboutMisses += key
        }
        if (urgent) com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "24/7 show \"$name\": " + when {
                hit != null -> "found (${hit.meta.name})"
                !finished -> "your addons took too long, will try again"
                !attempt.reached -> "no addon answered"
                else -> "not in your addons' catalogs"
            }
        )
        return hit?.meta
    }

    private suspend fun <T> requestPermitsAware(block: suspend () -> T): T? =
        runCatching { withTimeoutOrNull(20_000) { block() } }.getOrNull()

    /** Whether two same-named results are one title under different kinds of id: same kind and year, no id saying otherwise. */
    private fun sameTitle(a: Hit, b: Hit): Boolean {
        if (a.type != b.type) return false
        val year = yearOf(a.meta) ?: return false
        if (year != yearOf(b.meta)) return false
        fun imdb(m: MetaPreview) = m.imdbId?.takeIf { it.isNotBlank() } ?: m.id.takeIf { it.startsWith("tt") }
        if (imdb(a.meta) != null && imdb(b.meta) != null) return false
        return a.meta.id.substringBefore(':') != b.meta.id.substringBefore(':')
    }

    /** A match in one of your addon catalogs: its details page and its poster. [list]: the add-on list it was found with. */
    data class Hit(val meta: MetaPreview, val addonBaseUrl: String, val type: String, val list: String = "")

    private fun score(item: MetaPreview, clues: Clues): Double {
        var score = 0.0
        // The same IMDb id is a certain match.
        if (clues.imdbId != null && (item.imdbId == clues.imdbId || item.id == clues.imdbId)) score += 1_000.0
        val y = yearOf(item)
        if (clues.year != null && y != null) {
            val diff = kotlin.math.abs(y - clues.year)
            score += when (diff) { 0 -> 100.0; 1 -> 80.0; else -> -100.0 }
        }
        if (clues.people.isNotEmpty()) {
            val names = clues.people.map { it.lowercase() }
            val hay = (item.director + item.writer).joinToString(" ").lowercase() + " " + item.description.orEmpty().lowercase()
            score += 30.0 * names.count { n -> n.substringAfterLast(' ').length > 2 && hay.contains(n.substringAfterLast(' ')) }
        }
        val a = words(clues.description)
        val b = words(item.description)
        if (a.isNotEmpty() && b.isNotEmpty()) {
            val shared = a.intersect(b).size
            val ratio = shared.toDouble() / minOf(a.size, b.size)
            score += 60.0 * ratio
            // Clearly the same story (several names and words in common): counts for a lot more.
            if (shared >= 3 && ratio >= 0.3) score += 100.0
        }
        return score
    }

    /** TMDB's best-known title with this exact name: its kind and year. */
    private data class TmdbFavourite(val type: String, val year: Int?)

    /** One TV show or movie on TMDB with exactly the name searched for. */
    private data class TmdbEntry(val id: Int, val type: String, val year: Int?, val votes: Int, val overview: String?, val poster: String?)

    /** Name -> TMDB's shows and movies with exactly that name (one search per name, shared). */
    private val tmdbNamedCache = boundedCache<String, List<TmdbEntry>>(1_000)

    /**
     * The TV shows and movies on TMDB named exactly [query] (remembered per name). Uses the TMDB
     * key the app is built with; none, or no answer, gives an empty list (not remembered).
     */
    private suspend fun tmdbNamed(query: String): List<TmdbEntry> {
        val key = com.nuvio.tv.BuildConfig.TMDB_API_KEY
        if (key.isBlank()) return emptyList()
        val wanted = normalize(query)
        if (wanted.length < 2) return emptyList()
        tmdbNamedCache[wanted]?.let { return it }
        return withContext(kotlinx.coroutines.Dispatchers.IO) {
            val out = ArrayList<TmdbEntry>()
            var answered = false
            for ((path, type, nameKey, dateKey) in listOf(
                listOf("tv", "series", "name", "first_air_date"),
                listOf("movie", "movie", "title", "release_date")
            )) {
                val results = runCatching {
                    val url = "https://api.themoviedb.org/3/search/$path?api_key=$key&query=" + java.net.URLEncoder.encode(query, "UTF-8")
                    InfoHttp.json(url)?.optJSONArray("results")
                }.getOrNull() ?: continue
                answered = true
                for (i in 0 until results.length()) {
                    val r = results.optJSONObject(i) ?: continue
                    if (normalize(r.optString(nameKey)) != wanted) continue
                    out += TmdbEntry(
                        id = r.optInt("id", 0),
                        type = type,
                        year = r.optString(dateKey).take(4).toIntOrNull(),
                        votes = r.optInt("vote_count", 0),
                        overview = r.optString("overview").takeIf { it.isNotBlank() },
                        poster = r.optString("poster_path").takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w342$it" }
                    )
                }
            }
            if (answered) tmdbNamedCache[wanted] = out
            out
        }
    }

    /**
     * Of the TV shows and movies on TMDB named exactly [query], the one with the most votes.
     * Only a clear favourite counts (a handful of votes says nothing).
     */
    private suspend fun tmdbFavourite(query: String): TmdbFavourite? =
        tmdbNamed(query).maxByOrNull { it.votes }?.takeIf { it.votes >= 50 }?.let { TmdbFavourite(it.type, it.year) }

    /**
     * Of the same-named shows and movies on TMDB, the one the guide's [description] clearly
     * describes (its story shares names and words with TMDB's summary, and clearly more than any
     * other has). Two films called "Halloween" are told apart by what happens in them; null when
     * the description doesn't clearly point to one.
     */
    private suspend fun tmdbDescribed(query: String, description: String?, entries: List<TmdbEntry>? = null): TmdbEntry? {
        val a = words(description)
        if (a.size < 4) return null
        val all = entries ?: tmdbNamed(query)
        if (all.size < 2) return null
        val scored = all.mapNotNull { e ->
            val b = words(e.overview)
            if (b.isEmpty()) return@mapNotNull null
            val shared = a.intersect(b).size
            Triple(e, shared, shared.toDouble() / minOf(a.size, b.size))
        }.sortedWith(compareByDescending<Triple<TmdbEntry, Int, Double>> { it.second }.thenByDescending { it.third })
        val best = scored.firstOrNull() ?: return null
        if (best.second < 3 || best.third < 0.2) return null
        val next = scored.getOrNull(1)
        if (next != null && best.second < next.second + 2 && best.third < next.third * 1.5) return null
        return best.first
    }

    /**
     * The poster of the TMDB show or movie named exactly [query], for titles none of your addons
     * know. The one the guide's description clearly tells of comes first; otherwise the kind the
     * guide suggests, then the best known (most votes). A movie must be within a year of the
     * guide's year, when it gives one (a show's year in the guide is the episode's, so it doesn't
     * count for shows).
     */
    private suspend fun tmdbPoster(query: String, hint: TypeHint?, year: Int?, description: String? = null): FoundPoster? {
        fun TmdbEntry.found() = poster?.let { FoundPoster(it, "tmdb:$id", null, type) }
        val wantSeries = hint?.kind?.let { it == Kind.SERIES }
        val found = tmdbNamed(query).filter { e ->
            e.poster != null && !(e.type == "movie" && year != null && e.year != null && kotlin.math.abs(e.year - year) > 1)
        }
        // A firm hint (an episode number, or "Movie") allows only that kind.
        val pool = if (wantSeries != null && hint?.strong == true) found.filter { (it.type == "series") == wantSeries } else found
        tmdbDescribed(query, description, pool)?.let { return it.found() }
        return pool.maxWithOrNull(
            compareBy<TmdbEntry>({ if (wantSeries != null && (it.type == "series") == wantSeries) 1 else 0 }, { it.votes })
        )?.found()
    }

    /**
     * How much the title the guide's description points to counts: same kind and (about) the same
     * year. Worth more than popularity, recency and search order together, so a lesser-known film
     * the description clearly tells of beats a famous one with the same name.
     */
    private fun describedBonus(hit: Hit, d: TmdbEntry): Double {
        if (hit.type != d.type) return 0.0
        val y = yearOf(hit.meta) ?: return 60.0
        val dy = d.year ?: return 60.0
        return if (kotlin.math.abs(y - dy) <= 1) 300.0 else 0.0
    }

    /** How much TMDB's favourite counts for a candidate: same kind and (about) the same year. */
    private fun tmdbBonus(hit: Hit, fav: TmdbFavourite): Double {
        if (hit.type != fav.type) return 0.0
        val y = yearOf(hit.meta) ?: return 40.0
        val fy = fav.year ?: return 40.0
        return if (kotlin.math.abs(y - fy) <= 1) 150.0 else 0.0
    }

    private fun yearOf(item: MetaPreview): Int? =
        YEAR_PATTERN.find(item.releaseInfo ?: item.released ?: "")?.value?.toIntOrNull()

    private val stopWords = setOf(
        "the", "a", "an", "and", "or", "of", "to", "in", "on", "for", "with", "his", "her", "their", "is",
        "are", "was", "who", "that", "this", "from", "by", "as", "at", "into", "after", "when", "while"
    )

    /** A short stand-in for a description, for cache keys ("" when it says too little). */
    private fun descriptionKey(description: String?): String {
        val w = words(description)
        return if (w.size < 4) "" else "|d" + Integer.toHexString(w.sorted().joinToString(" ").hashCode())
    }

    private fun words(text: String?): Set<String> =
        text.orEmpty().lowercase().split(NON_WORD_PATTERN)
            .filter { it.length > 3 && it !in stopWords }
            .toSet()

    /** Movie and series catalogs that need nothing but a search term, movies first. */
    private fun searchTargets(addons: List<Addon>): List<Pair<Addon, CatalogDescriptor>> =
        addons.flatMap { addon ->
            addon.catalogs
                .filter { c ->
                    c.supportsExtra("search") &&
                        c.extra.none { it.isRequired && !it.name.equals("search", ignoreCase = true) } &&
                        (c.apiType == "movie" || c.apiType == "series")
                }
                .map { addon to it }
        }

    private fun normalize(s: String): String =
        s.lowercase().replace("&", "and").filter { it.isLetterOrDigit() }

    companion object {
        /** Where plain posters come from when no add-on gave one. */
        private val PLAIN_HOSTS = listOf("https://image.tmdb.org/", "http://image.tmdb.org/", "https://static.tvmaze.com/", "http://static.tvmaze.com/")

        /** Catalogs searched per kind (movies / series) for one title. */
        private const val MAX_CATALOGS = 3
        private val YEAR_PATTERN = Regex("""(19|20)\d{2}""")
        private val NON_WORD_PATTERN = Regex("""[^a-z0-9]+""")

        /** " - ", " – ", " — " or " | " between a show name and an episode title. */
        private val SHOW_EPISODE_SEPARATOR = Regex("""\s+[-–—|]\s+""")

        /**
         * Possible show names hidden in a combined title, best first. "Show - Episode" always
         * counts; "Show: Episode" only for series, because plenty of films use a colon
         * ("Star Wars: A New Hope").
         */
        /** The part before ": " of a series' title ("Show: Episode"), or null. */
        fun colonShowName(title: String, hint: TypeHint?): String? {
            if (hint?.kind != Kind.SERIES) return null
            val cleaned = LiveTvSearchBridge.cleanTitle(title).ifBlank { title.trim() }
            if (!cleaned.contains(": ")) return null
            return cleaned.substringBefore(": ").trim().takeIf { it.length >= 2 }
        }

        fun showNameCandidates(title: String, hint: TypeHint?): List<String> {
            val cleaned = LiveTvSearchBridge.cleanTitle(title).ifBlank { title.trim() }
            val out = LinkedHashSet<String>()
            SHOW_EPISODE_SEPARATOR.split(cleaned).firstOrNull()?.trim()?.let { if (it.length >= 2 && it != cleaned) out += it }
            if (hint?.kind == Kind.SERIES && cleaned.contains(": ")) {
                cleaned.substringBefore(": ").trim().let { if (it.length >= 2) out += it }
            }
            return out.toList()
        }

        /**
         * What to search for in Nuvio ("Find & stream"): for a series with a combined
         * "Show - Episode" title, just the show name, so search finds the show.
         */
        fun searchTitleFor(program: EpgProgram, channel: LiveChannel?): String {
            val hint = typeHint(program, channel)
            if (hint?.kind == Kind.SERIES) showNameCandidates(program.title, hint).firstOrNull()?.let { return it }
            return program.title
        }
        private val movieWords = Regex("""\b(movie|movies|film|films|cinema|feature)\b""", RegexOption.IGNORE_CASE)
        private val seriesWords = Regex(
            """\b(series|sitcom|episode|episodes|soap|soap opera|talk show|reality|news|game show|drama series|comedy series)\b""",
            RegexOption.IGNORE_CASE
        )

        /**
         * Works out movie vs series from the guide: an episode number or the guide's category is a
         * strong signal; failing that, the running time (under about an hour is almost always a
         * series episode, over 80 minutes usually a movie) and the channel's group are weak ones.
         */
        private val TWENTY_FOUR_SEVEN = Regex("""(?i)\b24\s*[/\\|\-x]?\s*7\b""")

        /** Sports networks and leagues, by a channel's or group's name. */
        private val SPORTS_NAME = Regex(
            """(?i)\b(sports?|espn\w*|dazn|bein|eurosport\w*|supersport\w*|sportsnet\w*|tsn\d*|redzone|ppv|nfl|nba|wnba|mlb|nhl|mls|ufc|wwe|aew|pga|lpga|nascar|indycar|motogp|f1|formula\s*1|premier\s*league|la\s*liga|serie\s*a|bundesliga|ligue\s*1|champions\s*league|golf|tennis|cricket|rugby|darts|snooker|boxing|wrestling|racing|motorsports?|acc\s*network|sec\s*network|big\s*ten|pac-?12|fanduel|tvg|willow|arena\s*sport|setanta)\b"""
        )

        /** A category naming a sport ("Football", "Basketball"…) or a sports event. */
        private val SPORT_CATEGORY = Regex(
            """(?i)\b(sports?\s*event|football|soccer|basketball|baseball|hockey|boxing|mma|wrestling|golf|tennis|racing|motorsports?|cricket|rugby|athletics|cycling|volleyball|darts|snooker)\b"""
        )

        /** Categories that mean a regular programme, even on a sports channel. */
        private val SHOW_CATEGORY = Regex(
            """(?i)(non-?event|documentar|docuseries|series|movie|film|talk|magazine|interview|biograph|reality|comedy|drama)"""
        )

        /** "Lakers vs Celtics", "Arsenal v Chelsea", "Bears @ Packers". */
        private val VERSUS = Regex("""(?i)\S\s+(vs\.?|v\.?|@)\s+\S""")
        /** "NBA Basketball", "College Football": a game even on a channel that isn't a sports one, with no category given. */
        private val LEAGUE_GAME = Regex("""(?i)\b(nba|wnba|nfl|nhl|mlb|mls|ncaa|nwsl|(?:wo)?men's\s+college|college)\s+(basketball|football|hockey|baseball|soccer)\b""")
        /** "Bears at Packers" (only counted on sports channels: "Night at the Museum"). */
        private val AT_GAME = Regex("""\S\s+at\s+\S""")

        /** Words in event titles: leagues, sports, and game-day words ("Live", "Highlights"…). */
        private val EVENT_WORDS = Regex(
            """(?i)\b(live|highlights|pre-?game|post-?game|pre-?match|post-?match|countdown|kick-?off|half-?time|game\s*\d+|week\s*\d+|round\s*\d+|qualifying|practice|grand\s*prix|open|championships?|cup|tournament|playoffs?|finals?|semi-?finals?|quarter-?finals?|match|nfl|nba|wnba|mlb|nhl|mls|ncaa|ufc|wwe|aew|pga|lpga|nascar|indycar|motogp|f1|formula\s*1|atp|wta|premier\s*league|la\s*liga|serie\s*a|bundesliga|ligue\s*1|champions\s*league|europa\s*league|super\s*bowl|world\s*series|olympics?|college\s*(football|basketball|baseball|hockey)|football|basketball|baseball|hockey|soccer|boxing|wrestling|racing|golf|tennis|cricket|rugby|darts|snooker)\b"""
        )

        /**
         * Show the channel's logo instead of looking up a poster: a game or other sports event
         * ("Lakers at Celtics", "NFL Live", "UFC 300 Prelims"), or a sports channel with no real
         * listing. Looking those titles up found random films and shows with similar names.
         * Regular programmes on sports channels (documentaries like "SABAN - The Process",
         * talk shows) still get their posters.
         */
        fun isSports(channel: LiveChannel?, program: EpgProgram? = null): Boolean {
            val sportsChannel = channel != null && (SPORTS_NAME.containsMatchIn(channel.name) ||
                SPORTS_NAME.containsMatchIn(channel.group) || SPORTS_NAME.containsMatchIn(channel.tvgName.orEmpty()))
            val title = program?.title?.takeIf { it.isNotBlank() }
            // A sports channel showing nothing in particular: its logo.
            if (title == null || LiveTvRepository.isPlaceholderTitle(title) ||
                (channel != null && isChannelFiller(channel, program))
            ) return sportsChannel
            return isSportsTitle(title, program?.category, sportsChannel)
        }

        /** The same check from a title, its category and whether the channel is a sports one. */
        fun isSportsTitle(title: String, category: String?, sportsChannel: Boolean): Boolean {
            val cat = category.orEmpty()
            if (cat.isNotBlank() && SHOW_CATEGORY.containsMatchIn(cat)) return false // a documentary, a series…
            if (VERSUS.containsMatchIn(title) || LEAGUE_GAME.containsMatchIn(title)) return true
            if (cat.isNotBlank() && SPORT_CATEGORY.containsMatchIn(cat)) return true
            val sportsContext = sportsChannel || cat.contains("sport", ignoreCase = true)
            if (sportsContext && AT_GAME.containsMatchIn(title)) return true
            if (sportsContext && EVENT_WORDS.containsMatchIn(title)) return true
            return false
        }

        /** For recordings (they keep the channel's name and the show's title). */
        fun isSportsRecording(channelName: String?, title: String): Boolean =
            isSportsTitle(title, null, channelName != null && SPORTS_NAME.containsMatchIn(channelName))

        /** A 24/7 channel (by its name or its group). */
        fun is247(channel: LiveChannel): Boolean =
            TWENTY_FOUR_SEVEN.containsMatchIn(channel.name) || TWENTY_FOUR_SEVEN.containsMatchIn(channel.group) ||
                // The original names too: the channel name editor ("Add common") removes "24/7"
                // from what's shown, and groups can be renamed. The playlist's own names are kept
                // in the channel's key ("playlist|tvg-id|name"), its group id and its tvg-name.
                TWENTY_FOUR_SEVEN.containsMatchIn(channel.key) || TWENTY_FOUR_SEVEN.containsMatchIn(channel.groupId) ||
                (channel.tvgName?.let { TWENTY_FOUR_SEVEN.containsMatchIn(it) } ?: false)

        private val SHOW_PREFIX = Regex("""(?i)^\s*[A-Z]{2,3}\s*[:|\-]\s*""") // "US: …"
        private val SHOW_NOISE = Regex("""(?i)\b(fhd|uhd|hd|sd|4k|hevc|h265|live|tv|channel|marathon|non\s*-?\s*stop|all\s+episodes)\b""")
        private val SHOW_PUNCT = Regex("""[\[\](){}|:•·\-]+""")
        private val SPACES = Regex("""\s+""")

        /**
         * Words that only say what kind of thing is on (genres, languages, services, "movies",
         * "TV"...), never which show or film. A name made only of these ("Netflix Drama",
         * "24/7 Horror Movies", "Asian Kids Dubbed", "80s Action") has no poster to find:
         * searching it only turned up some random film that happens to be called "Drama".
         * Words that are also big film titles or series (Alien, Halloween, Ghost, Monster,
         * Zombie, Vampire) are left out on purpose, so "24/7 Alien" still finds the films.
         */
        private val GENERIC_WORDS: Set<String> = (
            // Genres and kinds of programme
            "action adventure animation animated anime animes biography biopic biopics comedy comedies crime " +
            "documentary documentaries docs docu doc drama dramas family fantasy history historical horror " +
            "music musical musicals mystery mysteries romance romantic romcom romcoms scifi science fiction " +
            "sport sports thriller thrillers war wars western westerns kids kid children childrens teen teens " +
            "cartoon cartoons toons classic classics cult noir holiday holidays christmas xmas halloween " +
            "martial arts kungfu kung fu disaster disasters superhero superheroes " +
            "spy spies heist psychological suspense slasher slashers indie independent foreign grindhouse " +
            "exploitation bmovie bmovies reality nature wildlife food cooking travel standup sitcom " +
            "sitcoms soap soaps telenovela telenovelas novela novelas shorts truecrime " +
            "faith christian religious inspirational erotic adult mature lgbt lgbtq urban " +
            "spaghetti samurai wuxia paranormal " +
            "supernatural epic epics period costume political legal " +
            "medical police cop cops detective detectives procedural cgi stopmotion " +
            "preschool toddler toddlers educational learning gameshow gameshows quiz " +
            "talk news weather lifestyle fashion diy science tech motorsport motorsports racing " +
            "fishing hunting outdoor outdoors fitness wrestling boxing mma " +
            // Languages, regions and versions
            "asian asia japanese japan chinese china korean korea kdrama kdramas cdrama jdrama indian india " +
            "bollywood tollywood kollywood hindi tamil telugu punjabi pakistani urdu bengali filipino pinoy thai " +
            "vietnamese indonesian malay latino latin latina spanish espanol español mexican french francais " +
            "français german deutsch italian italiano portuguese brazilian turkish arabic arab persian greek russian " +
            "polish dutch nordic scandinavian swedish danish norwegian finnish irish scottish british english " +
            "american african nigerian nollywood caribbean european euro international world global " +
            "dubbed dub dubs subbed sub subs subtitled subtitles multi multisub vostfr vf vo lat castellano " +
            // Services and networks (on their own they name no show)
            "netflix hbo max amazon prime video disney hulu paramount peacock apple showtime starz cinemax epix " +
            "mgm amc fx fxx tnt tbs sky bbc itv plex pluto tubi roku freevee crackle vudu redbox xumo fox abc nbc " +
            "cbs lifetime hallmark syfy ifc sundance tcm britbox acorn shudder crunchyroll funimation mubi " +
            "criterion nickelodeon nick cartoonnetwork boomerang discovery tlc hgtv a&e ae bravo usa " +
            "showmax canal canalplus rtl zdf ard rai mediaset viaplay stan binge foxtel crave cbc " +
            "original originals exclusive exclusives " +
            // Plain describing words
            "movie movies film films cinema cine flix flicks flick series show shows tv television channel " +
            "channels network station stream streaming vod ppv live 24 7 247 hd fhd uhd sd 4k hdr hevc new " +
            "newest latest recent best top greatest hits popular trending favourite favorite favourites " +
            "favorites mix mixed collection collections box office blockbuster blockbusters premiere premieres " +
            "release releases plus vip all nonstop marathon marathons retro golden era " +
            "decade decades oscar oscars award awards winner winners winning acclaimed " +
            "the a an of and n & in on for with us uk ca au en eng"
        ).split(' ').filter { it.isNotBlank() }.toSet()

        private val GENERIC_SPLIT = Regex("""[^\p{L}\p{N}&]+""")
        private val DECADE = Regex("""^(?:19|20)?\d0s$""")      // 80s, 1980s
        private val NUMBER = Regex("""^\d{1,3}$""")              // "Horror 2", "Action 1"

        /** True when [raw] is only genre / language / service words, so there's no title in it. */
        fun isGenericName(raw: String): Boolean {
            val text = showNameOf(raw).lowercase()
                .replace("sci-fi", "scifi").replace("sci fi", "scifi").replace("science fiction", "scifi")
                .replace("kung-fu", "kungfu").replace("b-movie", "bmovie").replace("true crime", "truecrime")
                .replace("rom-com", "romcom").replace("k-drama", "kdrama").replace("stand-up", "standup")
                .replace("stand up", "standup").replace("cartoon network", "cartoonnetwork")
                .replace("martial arts", "martial")
            val words = text.split(GENERIC_SPLIT).filter { it.isNotBlank() }
            if (words.isEmpty()) return true
            return words.all { it in GENERIC_WORDS || it == "martial" || DECADE.matches(it) || NUMBER.matches(it) }
        }

        /** "US: 24/7 South Park HD" -> "South Park" (what a 24/7 channel plays). */
        fun showNameOf(raw: String): String =
            com.nuvio.tv.livetv.ui.LiveTvSearchBridge.withoutSmallMarks(raw).replace(TWENTY_FOUR_SEVEN, " ")
                .replace(SHOW_PREFIX, " ")
                .replace(SHOW_NOISE, " ")
                .replace(SHOW_PUNCT, " ")
                .replace(SPACES, " ")
                .trim()

        /**
         * True when a 24/7 channel's listing is really just the channel itself: no guide at all,
         * a placeholder, one long block named after the channel ("24/7 South Park" all day), or a
         * block of many hours. Then the channel's show (by its name) is what's on.
         */
        fun isChannelFiller(channel: LiveChannel, program: EpgProgram?): Boolean {
            if (!is247(channel)) return false
            if (program == null || LiveTvRepository.isPlaceholderTitle(program.title)) return true
            if (TWENTY_FOUR_SEVEN.containsMatchIn(program.title)) return true
            val t = LiveTvRepository.normalize(showNameOf(program.title))
            val c = LiveTvRepository.normalize(showNameOf(channel.name))
            if (t.isEmpty() || c.isEmpty()) return true
            if (t == c || (t.length >= 4 && c.contains(t)) || (c.length >= 4 && t.contains(c))) return true
            return program.stopMs - program.startMs >= 6 * 60 * 60_000L
        }

        /** A title that opens with an episode number: "S4.E26 · The Maid", "S04E26 - The Maid", "4x26 The Maid". */
        private val EPISODE_FIRST = Regex(
            """(?i)^\s*(?:(?:new|live|premiere|repeat)\s*[:!\-–]\s*)?(?:s\s*\d{1,3}\s*[.\-:,]?\s*ep?\.?\s*\d{1,4}|\d{1,2}x\d{2,3})\b"""
        )

        /**
         * True when a listing's title starts with an episode number, so what follows is the
         * episode's name and not the show's. Looking that name up finds some other title
         * ("The Maid", an episode of My Wife and Kids, got the poster of a show called The Maid).
         */
        fun isEpisodeTitle(title: String): Boolean =
            EPISODE_FIRST.containsMatchIn(com.nuvio.tv.livetv.ui.LiveTvSearchBridge.withoutSmallMarks(title))

        /** The guide says it's a film, or it's as long as one with nothing saying it's an episode. */
        fun looksLikeFilm(program: EpgProgram): Boolean {
            if (!program.episode.isNullOrBlank() || isEpisodeTitle(program.title)) return false
            program.category?.let { cat ->
                if (movieWords.containsMatchIn(cat)) return true
                if (seriesWords.containsMatchIn(cat)) return false
            }
            return program.stopMs - program.startMs >= 80 * 60_000L
        }

        /** How much "it's a show" counts on 24/7 channels (enough to beat obscure same-named films). */
        const val SHOW_247_WEIGHT = 80.0

        fun typeHint(program: EpgProgram?, channel: LiveChannel?): TypeHint? {
            if (program == null) return null
            if (!program.episode.isNullOrBlank()) return TypeHint(Kind.SERIES, strong = true)
            // 24/7 channels nearly always play a TV show around the clock, in blocks of any
            // length: lean strongly to shows, whatever the block length suggests.
            if (channel != null && is247(channel)) return TypeHint(Kind.SERIES, strong = false, weight = SHOW_247_WEIGHT)
            program.category?.let { cat ->
                if (movieWords.containsMatchIn(cat)) return TypeHint(Kind.MOVIE, strong = true)
                if (seriesWords.containsMatchIn(cat)) return TypeHint(Kind.SERIES, strong = true)
            }
            val minutes = (program.stopMs - program.startMs) / 60_000
            channel?.group?.let { g ->
                if (movieWords.containsMatchIn(g) && minutes >= 75) return TypeHint(Kind.MOVIE, strong = false)
            }
            return when {
                minutes in 1..65 -> TypeHint(Kind.SERIES, strong = false)
                minutes >= 80 -> TypeHint(Kind.MOVIE, strong = false)
                else -> null
            }
        }
    }
}
