package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.livetv.data.LiveTvPosterResolver
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.home.HomeLiveRow
import com.nuvio.tv.livetv.home.TidyHomeRows
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.ui.util.localizedGenreLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/** The left-hand list: "All", "Recently added", then the providers' categories. */
sealed interface OnDemandSection {
    val key: String
    data object All : OnDemandSection { override val key = "__all__" }
    data object Recent : OnDemandSection { override val key = "__recent__" }
    data class Category(val category: VodCategory, val playlistName: String?) : OnDemandSection {
        override val key: String get() = category.uid
    }
    /** Browsing by genre (from the provider's genre tags). */
    data class Genre(val name: String, val count: Int) : OnDemandSection {
        override val key: String get() = "genre:$name"
    }
}

data class OnDemandUiState(
    val kind: VodKind = VodKind.MOVIE,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val sections: List<OnDemandSection> = listOf(OnDemandSection.All, OnDemandSection.Recent),
    val selectedKey: String = OnDemandSection.All.key,
    val items: List<VodItem> = emptyList(),
    val loading: Boolean = true,
    val endReached: Boolean = false,
    val query: String = "",
    val sort: VodSort = VodSort.DEFAULT,
    /** Left list shows genres instead of the provider's categories. */
    val byGenre: Boolean = false,
    /** Whether this kind has genre information at all (shows the Genres switch). */
    val hasGenres: Boolean = false
)

/** Where selecting a title leads. */
sealed interface OnDemandTarget {
    /** Found in one of your addon catalogs: open it on Nuvio's details page. */
    data class Details(val itemId: String, val itemType: String, val addonBaseUrl: String?, val uid: String) : OnDemandTarget
    /** Not in your catalogs: show the provider's own details. */
    data class Provider(val item: VodItem) : OnDemandTarget
}

@HiltViewModel
class OnDemandViewModel @Inject constructor(
    private val repository: OnDemandRepository,
    private val prefs: LiveTvPreferences,
    private val resolver: LiveTvPosterResolver,
    private val tmdb: com.nuvio.tv.core.tmdb.TmdbService,
    private val tmdbMetadata: com.nuvio.tv.core.tmdb.TmdbMetadataService,
    private val metaRepository: com.nuvio.tv.domain.repository.MetaRepository,
    private val trailerService: com.nuvio.tv.data.trailer.TrailerService,
    private val watchProgressRepository: com.nuvio.tv.domain.repository.WatchProgressRepository,
    private val watchedSeriesStateHolder: com.nuvio.tv.data.local.WatchedSeriesStateHolder,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val layoutPrefs: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
    private val matchFixes: com.nuvio.tv.livetv.data.TitleMatchFixes,
    private val tidy: TidyViewSource
) : ViewModel() {

    /** The title picked with Fix match for this one, if any (it always wins). */
    private suspend fun pinned(item: VodItem): LiveTvPosterResolver.Hit? =
        matchFixes.get(com.nuvio.tv.livetv.data.TitleMatchFixes.vodKey(item.uid))

    /** The pick for this title, for the Fix match window. */
    fun pinnedNow(item: VodItem): LiveTvPosterResolver.Hit? =
        matchFixes.fixes.value[com.nuvio.tv.livetv.data.TitleMatchFixes.vodKey(item.uid)]

    /** Shows and movies for the Fix match search. */
    suspend fun searchMatches(text: String, series: Boolean?, year: Int?) = matchFixes.search(text, series, year)

    /**
     * Fix match: this title is [picked] from now on (poster, artwork, details, and what it opens);
     * null goes back to automatic. Also clears a name typed with the old "Fix poster".
     */
    fun pickMatch(item: VodItem, picked: com.nuvio.tv.livetv.data.TitleMatchFixes.Candidate?) {
        viewModelScope.launch {
            val hit = picked?.let { runCatching { matchFixes.toHit(it) }.rethrowCancel().getOrNull() }
            if (picked != null && hit == null) return@launch
            repository.setPosterFix(item, "", null)
            matchFixes.set(com.nuvio.tv.livetv.data.TitleMatchFixes.vodKey(item.uid), hit, picked?.tmdbId)
            posters.remove(item.uid)
            names.remove(item.uid)
            homeMatched.remove(item.uid)
            homeHits.remove(item.uid)
            homeDetailed.remove(item.uid)
            forgetHomeMatch(item)
            discardHomeCard(item.uid)
            if (hit != null) useMatch(item, hit, detailed = true)
            else {
                enrichOne(item, urgent = true)
                if (!homeMatched.containsKey(item.uid)) posterFor(item)
            }
            updateHomeRows()
        }
    }

    /** Your poster provider's pattern for Home rows (Settings › Layout), or "" when none. */
    @Volatile private var posterPattern: String = ""

    private val imdbIds = com.nuvio.tv.livetv.data.boundedCache<String, String>(2_000)

    /** The provider's TMDB id as an IMDb id (what Nuvio and its addons use), if it has one. */
    private suspend fun imdbFor(item: VodItem): String? {
        imdbIds[item.uid]?.let { return it.ifBlank { null } }
        val id = item.tmdbId?.toIntOrNull()?.let { t ->
            runCatching { tmdb.tmdbToImdb(t, if (item.kind == VodKind.SERIES) "tv" else "movie") }.getOrNull()
        }
        imdbIds[item.uid] = id.orEmpty()
        return id
    }

    /** This title's match was found with another add-on list than today's (it's shown, and looked up again). */
    private fun foundWithOldList(uid: String) = homeHits[uid]?.let { it.list != resolver.listNow } == true

    private fun matchTitle(item: VodItem) = OnDemandDatabase.displayTitle(item.name)

    /**
     * Titles to try in your addons: the cleaned title, then the part after a " - " or ": " when
     * there is one ("007 - A View to a Kill" -> "A View to a Kill", "Marvel - Iron Man" ->
     * "Iron Man"), for series-style names the provider puts in front.
     */
    private fun matchTitles(item: VodItem): List<String> {
        val clean = matchTitle(item)
        val after = AFTER_SEPARATOR.find(clean)?.groupValues?.get(1)?.trim()
        // A series listed by season ("Loki S02", "Dark Season 1"): the show's own name too.
        val show = if (item.kind == VodKind.SERIES) clean.replace(SEASON_TAIL, "").trim().takeIf { it.length >= 2 && it != clean } else null
        // A year at the end with just a space ("Troll 2 2025"): the name without it, after the full one.
        val noYear = OnDemandDatabase.withoutTrailingYear(clean)
        return listOfNotNull(clean, noYear, show, after?.takeIf { it.length >= 2 }).distinct()
    }

    /**
     * The title in your addons. With "Fix poster", the name you typed; otherwise the cleaned
     * names. [imdb]: the provider's own id for it, when known, which picks out the right one
     * among same-named titles.
     */
    private suspend fun matchAny(item: VodItem, urgent: Boolean, imdb: String? = null, forPoster: Boolean = true): LiveTvPosterResolver.Hit? {
        // Picked with Fix match (from TMDB): that title, with your add-ons' poster for it.
        pinned(item)?.let { pick ->
            if (!forPoster) return pick
            val own = if (settings.value.onDemandAddonPosters) resolver.addonPoster(pick.meta.id, pick.meta.imdbId, pick.type) else null
            return pick.copy(meta = if (own == null) pick.meta else pick.meta.copy(poster = own, rawPosterUrl = null), list = resolver.addonListKey())
        }
        repository.posterFix(item)?.let { (title, year) ->
            return resolver.matchFor(title, item.kind == VodKind.SERIES, year, urgent = urgent)
        }
        for (t in matchTitles(item)) {
            resolver.matchFor(t, item.kind == VodKind.SERIES, item.year, imdbId = imdb, urgent = urgent)?.let { return it }
        }
        return null
    }

    /**
     * Whether a failed [matchAny] was a real answer (none of your catalogs has it) rather than
     * lookups being paused or your addons not answering; then the title is tried again later.
     */
    private suspend fun matchAnswered(item: VodItem, imdb: String?): Boolean {
        if (pinned(item) != null) return true
        repository.posterFix(item)?.let { (title, year) -> return resolver.answered(title, item.kind == VodKind.SERIES, year) }
        return matchTitles(item).all { resolver.answered(it, item.kind == VodKind.SERIES, item.year, imdb) }
    }

    /**
     * The title as TMDB knows it, as a card's match (poster, backdrop, description, rating, and a
     * "tmdb:" id for trailers), for titles none of your addons has. One request, saved.
     */
    private suspend fun tmdbMatch(item: VodItem): LiveTvPosterResolver.Hit? {
        val f = runCatching { repository.tmdbFacts(item) }.rethrowCancel().getOrNull() ?: return null
        val id = f.tmdbId ?: return null
        if (f.poster == null && f.backdrop == null) return null
        val series = item.kind == VodKind.SERIES
        val meta = com.nuvio.tv.domain.model.MetaPreview(
            id = "tmdb:$id",
            type = if (series) com.nuvio.tv.domain.model.ContentType.SERIES else com.nuvio.tv.domain.model.ContentType.MOVIE,
            rawType = if (series) "series" else "movie",
            name = f.title?.takeIf { it.isNotBlank() } ?: OnDemandDatabase.displayTitle(item.name),
            // Known by its id now: your add-ons' poster for it (in their order), else TMDB's.
            poster = (if (settings.value.onDemandAddonPosters) resolver.addonPoster("tmdb:$id", null, if (series) "series" else "movie") else null) ?: f.poster,
            posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
            background = f.backdrop,
            logo = null,
            description = f.overview,
            releaseInfo = (f.year ?: item.year)?.toString(),
            imdbRating = f.rating?.toFloat(),
            genres = item.genre?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        )
        return LiveTvPosterResolver.Hit(meta, VodMatchJson.TMDB_SOURCE, if (series) "series" else "movie", resolver.addonListKey())
    }

    /** True when the provider's id says the match is another title (a same-named film, a remake). */
    private fun wrongTitle(hit: LiveTvPosterResolver.Hit, imdb: String?): Boolean =
        imdb != null && hit.meta.imdbId != imdb && hit.meta.id != imdb

    /** "Fix poster": look this title up by [title] (and [year]) from now on; a blank title goes back to automatic. */
    fun fixPoster(item: VodItem, title: String, year: Int?) {
        viewModelScope.launch {
            repository.setPosterFix(item, title, year)
            posters.remove(item.uid)
            names.remove(item.uid)
            homeMatched.remove(item.uid)
            homeHits.remove(item.uid)
            homeDetailed.remove(item.uid)
            forgetHomeMatch(item)
            enrichOne(item, urgent = true)
            if (!homeMatched.containsKey(item.uid)) posterFor(item)
            // The home row reuses unchanged cards: mark this one changed so the fix shows.
            discardHomeCard(item.uid)
            updateHomeRows()
        }
    }

    /** The name and year set with "Fix poster" for this title, if any. */
    suspend fun posterFixFor(item: VodItem): Pair<String, Int?>? = repository.posterFix(item)

    private val names = com.nuvio.tv.livetv.data.boundedCache<String, String>(3_000)

    /** The proper name from your addons once matched ("A View to a Kill"), else the cleaned title. */
    suspend fun nameFor(item: VodItem): String =
        names[item.uid] ?: repository.cachedTitle(item)?.also { names[item.uid] = it } ?: OnDemandDatabase.displayTitle(item.name)

    /** Every version of a title (qualities, categories, providers), best quality first. */
    suspend fun versions(item: VodItem) = repository.versions(item)

    private val _ui = MutableStateFlow(OnDemandUiState(sort = lastSort))
    val ui: StateFlow<OnDemandUiState> = _ui.asStateFlow()

    val settings: StateFlow<LiveTvSettings> =
        prefs.settings.stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvSettings())
    val user: StateFlow<LiveUserState> =
        prefs.userState.stateIn(viewModelScope, SharingStarted.Eagerly, LiveUserState())
    val status = repository.status
    private val playlistNames: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The playlist of the title last highlighted on the On Demand page. */
    private val focusedPlaylist = MutableStateFlow<String?>(null)

    /** The grid layout's header: "On Demand - <playlist>", for the title you're on. */
    val homeHeader: StateFlow<String> = kotlinx.coroutines.flow.combine(focusedPlaylist, playlistNames) { id, names ->
        id?.let { names[it] }?.takeIf { it.isNotBlank() }?.let { str(R.string.iptv_od_header_playlist, it) } ?: str(R.string.iptv_od_header)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, str(R.string.iptv_od_header))

    private var groupLabels: Pair<VodGroupNames, Map<String, String>>? = null

    private var loadJob: Job? = null
    /** Hidden and locked categories as of the last reload (the settings flow can lag behind). */
    @Volatile private var excludedNow: Set<String> = emptySet()
    private val posters = com.nuvio.tv.livetv.data.boundedCache<String, String>(3_000)

    init {
        repository.start()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { VodPictures.tidy(appContext) }
        // A poster provider set in Nuvio (RPDB and the like) shows on On Demand cards too.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(layoutPrefs.customPosterUrlPattern, layoutPrefs.customPosterEnabledScreens) { pattern, screens ->
                com.nuvio.tv.core.poster.patternForScreen(pattern, com.nuvio.tv.core.poster.CustomPosterScreen.HOME, screens)
            }.distinctUntilChanged().collect { p ->
                if (p == posterPattern) return@collect
                posterPattern = p
                updateHomeRows()
            }
        }
        viewModelScope.launch { repository.version.collect { reload() } }
        // New genres from the background fill: refresh the lists, keep your place.
        viewModelScope.launch { repository.genreUpdates.drop(1).collect { refreshGenres() } }
        // Tidy View: a fresher trending list or new directors came in: redraw the page.
        // While the page is still being worked out, the redraw waits for it to finish (starting
        // over each time something came in kept big catalogs loading for minutes).
        viewModelScope.launch {
            tidy.updates.drop(1).collect {
                if (homeActive && _home.value.tidy) {
                    if (homeLoadJob?.isActive == true) tidyRedrawPending = true else loadHome()
                }
                // Its rows on Home: read again now, or when Home is back on screen.
                val rows = homeRowSpecs.filter { it.isTidy }
                if (rows.isNotEmpty()) {
                    homeRowsPending.addAll(rows.map { it.rowId })
                    if (homeScreenRowsActive) readHomeScreenRows(homeRowSpecs)
                }
            }
        }
        // Only reload when hidden or locked categories actually change (not on every saved setting).
        viewModelScope.launch {
            prefs.userState.map { listOf(it.vodHiddenCategories, it.lockedGroups, it.hiddenPlaylists, it.vodPlaylist) }
                .distinctUntilChanged()
                .drop(1)
                .collect { reload(keepSelection = true) }
        }
        viewModelScope.launch { ParentalControls.unlocked.drop(1).collect { reload(keepSelection = true); if (homeActive) loadHome() } }
        viewModelScope.launch { ParentalControls.adultUnlocked.drop(1).collect { reload(keepSelection = true); if (homeActive) loadHome() } }
        // Names change without rereading catalog pages or restarting metadata enrichment.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                prefs.settings.map { VodGroupNames.from(it) }.distinctUntilChanged(),
                prefs.userState.map { it.vodGroupNames }.distinctUntilChanged()
            ) { policy, renamed -> policy to renamed }
                .onEach { groupLabels = it }
                .drop(1)
                .collect { (policy, renamed) ->
                    // Invalidate an older asynchronous card build, then change only labels.
                    homePublishVersion.incrementAndGet()
                    homeGroups = homeGroups.map { (c, n) -> c to if (TidyIds.isTidy(c)) n else policy.display(c.name, renamed[c.uid]) }
                    _home.value = withGroupLabels(_home.value)
                }
        }
    }

    fun selectKind(kind: VodKind) {
        if (kind == _ui.value.kind) return
        _ui.value = _ui.value.copy(kind = kind, selectedKey = OnDemandSection.All.key, query = "")
        reload()
    }

    fun select(section: OnDemandSection) {
        _ui.value = _ui.value.copy(selectedKey = section.key, query = "")
        loadItems(reset = true)
    }

    /**
     * Nuvio's search (the On Demand row): your provider's movies and series whose names match,
     * movies first. Hidden and locked groups are left out, as everywhere else.
     */
    suspend fun searchEverywhere(text: String, limit: Int = 40): List<VodItem> {
        val q = text.trim()
        if (q.length < 2) return emptyList()
        val user = prefs.userState.first()
        val s = prefs.settings.first()
        val all = repository.categories(VodKind.MOVIE) + repository.categories(VodKind.SERIES)
        val hidden = user.vodHiddenCategories + all.filter { c ->
            c.playlistId in user.hiddenPlaylists ||
            ParentalControls.isLocked("vod:${c.uid}", c.name, s, user.lockedGroups)
        }.map { it.uid }
        val merge = s.vodMergeDuplicates
        // Fair between logins: one from each in turn, so the login imported first can't fill
        // every place when two catalogs have similar titles.
        // Movies and series at the same time.
        val (moviesRaw, seriesRaw) = kotlinx.coroutines.coroutineScope {
            val m = async { repository.search(VodKind.MOVIE, q, hidden, merge = merge) }
            val sr = async { repository.search(VodKind.SERIES, q, hidden, merge = merge) }
            m.await() to sr.await()
        }
        val movies = interleaveByPlaylist(moviesRaw)
        val series = interleaveByPlaylist(seriesRaw)
        // Some of each, so a long list of movies doesn't hide the series.
        val half = limit / 2
        val m = movies.take(maxOf(half, limit - series.size))
        val sr = series.take(limit - m.size)
        return m + sr
    }

    fun search(text: String) {
        _ui.value = _ui.value.copy(query = text.trim())
        loadItems(reset = true)
    }

    fun loadMore() {
        val s = _ui.value
        if (s.loading || s.endReached || s.query.isNotBlank()) return
        loadItems(reset = false)
    }

    fun refreshNow() = repository.refreshNow()

    /** New genres arrived: update the genre list (and counts) without reloading the posters. */
    private fun refreshGenres() {
        viewModelScope.launch {
            val genres = repository.genres(_ui.value.kind)
            val cur = _ui.value
            if (!cur.byGenre) {
                _ui.value = cur.copy(hasGenres = genres.isNotEmpty())
                return@launch
            }
            val head = cur.sections.filter { it !is OnDemandSection.Genre }
            _ui.value = cur.copy(
                hasGenres = genres.isNotEmpty(),
                sections = head + genres.map { (g, n) -> OnDemandSection.Genre(g, n) }
            )
        }
    }

    fun toggleGenres() {
        _ui.value = _ui.value.copy(byGenre = !_ui.value.byGenre, selectedKey = OnDemandSection.All.key)
        reload()
    }

    fun setSort(sort: VodSort) {
        if (sort == _ui.value.sort) return
        lastSort = sort
        _ui.value = _ui.value.copy(sort = sort)
        loadItems(reset = true)
    }

    // ------------------------------------------------------------------ locks and hiding

    /** Categories that need the PIN right now. */
    fun isLocked(section: OnDemandSection): Boolean {
        val c = (section as? OnDemandSection.Category)?.category ?: return false
        return ParentalControls.isLocked("vod:${c.uid}", c.name, settings.value, user.value.lockedGroups)
    }

    fun unlock(section: OnDemandSection, pin: String): Boolean {
        val c = (section as? OnDemandSection.Category)?.category ?: return true
        return ParentalControls.unlock("vod:${c.uid}", pin, settings.value)
    }

    fun setLocked(section: OnDemandSection, locked: Boolean) {
        val c = (section as? OnDemandSection.Category)?.category ?: return
        viewModelScope.launch { prefs.setGroupLocked("vod:${c.uid}", locked) }
    }

    /** Every category of this kind, hidden ones included (Manage visibility). */
    suspend fun allCategories(): List<OnDemandSection.Category> {
        val names = playlistNames.value
        val multi = repository.categories(_ui.value.kind).map { it.playlistId }.distinct().size > 1
        return repository.categories(_ui.value.kind).map { OnDemandSection.Category(it, if (multi) names[it.playlistId] else null) }
    }

    fun saveVisibility(all: List<OnDemandSection.Category>, hidden: Set<String>) {
        val ids = all.map { it.key }.toSet()
        viewModelScope.launch { prefs.updateVodHiddenCategories(show = ids - hidden, hide = hidden intersect ids) }
    }

    // ------------------------------------------------------------------ opening and posters

    /** Your own addon's poster when it has the title; otherwise the provider's. */
    suspend fun posterFor(item: VodItem): String? {
        posters[item.uid]?.let { return withProvider(item, it) }
        // "Use posters from my addons" off: the provider's image, no lookups at all.
        if (!settings.value.onDemandAddonPosters) return item.icon
        // Picked with Fix match (maybe on another TV): that title's poster.
        matchFixes.fixes.value[com.nuvio.tv.livetv.data.TitleMatchFixes.vodKey(item.uid)]?.let { p ->
            (resolver.addonPoster(p.meta.id, p.meta.imdbId, p.type) ?: p.meta.rawPosterUrl ?: p.meta.poster)
                ?.let { posters[item.uid] = it; return withProvider(item, it, p.meta) }
        }
        // Remembered from an earlier visit (kept between app starts).
        // (Found with another add-on list, or before these were noted: looked up again, and kept if that finds nothing.)
        var older: String? = null
        repository.cachedPoster(item)?.let { (cached, checked) ->
            val fresh = System.currentTimeMillis() - checked < WEEK_MS
            val foundWith = if (cached.isBlank()) null else repository.savedMatches(listOf(item))[item.uid]?.first?.list
            val current = if (foundWith != null) foundWith == resolver.addonListKey() else fresh
            if (cached.isNotBlank() && !current) older = cached
            else if (cached.isNotBlank()) { posters[item.uid] = cached; return withProvider(item, cached) }
            if (cached.isBlank() && fresh) return item.icon
        }
        // The provider's TMDB id, when it sends one, says exactly which title it is: same-named
        // films, remakes and titles in another language no longer get another title's poster.
        // One lookup per title, remembered with the poster. (Not with "Fix poster": then the
        // name you typed decides.)
        val fixed = repository.posterFix(item) != null || pinned(item) != null
        val imdb = if (fixed) null else kotlinx.coroutines.withTimeoutOrNull(4_000) { imdbFor(item) }
        var hit = matchAny(item, urgent = false, imdb = imdb)
        val answered = hit != null || matchAnswered(item, imdb)
        var byId: String? = null
        if (!fixed && (hit == null || wrongTitle(hit, imdb))) {
            val t = tmdbMatch(item)
            if (t != null) { hit = t; byId = t.meta.poster; noteMatch(item, t, detailed = true) }
        } else if (hit != null) noteMatch(item, hit, detailed = false)
        // Nothing found only because lookups were paused or your addons didn't answer: not
        // remembered as "no poster" (that kept the provider's picture for a week).
        val raw = hit?.meta?.let { it.rawPosterUrl ?: it.poster }
        if (hit != null || answered) repository.cachePoster(item, raw ?: byId ?: older, hit?.meta?.name)
        hit?.meta?.name?.let { names[item.uid] = it }
        // The same match carries the title's genres: keep them for "By genre".
        hit?.meta?.genres?.takeIf { it.isNotEmpty() }?.let { repository.fillGenres(item, it) }
        val poster = raw ?: byId ?: older ?: item.icon
        if (poster != null) posters[item.uid] = poster
        return poster?.let { withProvider(item, it, hit?.meta) }
    }

    /** [poster], or your poster provider's picture for the title when one is set (as on Home). */
    private fun withProvider(item: VodItem, poster: String, matched: com.nuvio.tv.domain.model.MetaPreview? = null): String =
        VodHomeIds.customPoster(item, matched ?: homeMatched[item.uid], posterPattern) ?: poster

    /** Adult titles (by their own name or their category's): played without saving their place. */
    suspend fun isAdult(item: VodItem): Boolean = runCatching { repository.isAdult(item) }.getOrDefault(false)

    /**
     * The title a card was matched to earlier, or the one TMDB knows by its name and year, so it opens on
     * Nuvio's details page too. A TMDB match gets its IMDb id here (your add-ons know titles by it), kept for next time.
     */
    private suspend fun cardMatch(item: VodItem): LiveTvPosterResolver.Hit? {
        // A title or name you picked yourself decides alone.
        if (pinned(item) != null || repository.posterFix(item) != null) return null
        val known = homeHits[item.uid] ?: repository.savedMatches(listOf(item))[item.uid]?.first
        // From an add-on: only while your add-on list is the same (it may be gone since).
        if (known != null && known.addonBaseUrl != VodMatchJson.TMDB_SOURCE && known.list == resolver.addonListKey()) return known
        val onTmdb = known?.takeIf { it.addonBaseUrl == VodMatchJson.TMDB_SOURCE }
        if (onTmdb?.meta?.imdbId != null) return onTmdb
        val type = if (item.kind == VodKind.SERIES) "series" else "movie"
        val tmdbId = onTmdb?.meta?.id?.removePrefix("tmdb:")?.toIntOrNull()
            ?: runCatching { repository.tmdbFacts(item) }.rethrowCancel().getOrNull()?.tmdbId ?: return null
        val imdb = runCatching { tmdb.tmdbToImdb(tmdbId, if (item.kind == VodKind.SERIES) "tv" else "movie") }
            .rethrowCancel().getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        if (onTmdb != null) {
            val named = onTmdb.copy(meta = onTmdb.meta.copy(imdbId = imdb))
            if (homeHits[item.uid] === onTmdb) { homeHits[item.uid] = named; homeMatched[item.uid] = named.meta }
            repository.saveMatch(item, VodMatchJson.encode(named), detailed = true)
            return named
        }
        val meta = com.nuvio.tv.domain.model.MetaPreview(
            id = "tmdb:$tmdbId",
            type = if (item.kind == VodKind.SERIES) com.nuvio.tv.domain.model.ContentType.SERIES else com.nuvio.tv.domain.model.ContentType.MOVIE,
            rawType = type,
            name = OnDemandDatabase.displayTitle(item.name),
            poster = null,
            posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
            background = null,
            logo = null,
            description = null,
            releaseInfo = item.year?.toString(),
            imdbRating = null,
            genres = emptyList(),
            imdbId = imdb
        )
        return LiveTvPosterResolver.Hit(meta, VodMatchJson.TMDB_SOURCE, type)
    }

    suspend fun targetFor(item: VodItem): OnDemandTarget {
        // Adult titles never open Nuvio's details page (which would put them in Continue watching).
        if (repository.isAdult(item)) return OnDemandTarget.Provider(item)
        val type = if (item.kind == VodKind.SERIES) "series" else "movie"
        // The catalog search and the TMDB id lookup run at the same time, and neither may hold
        // the screen up for long: past a few seconds we open with whatever we have.
        val (hit, imdb) = kotlinx.coroutines.coroutineScope {
            val idJob = async { kotlinx.coroutines.withTimeoutOrNull(3_000) { imdbFor(item) } }
            val hitJob = async {
                kotlinx.coroutines.withTimeoutOrNull(4_000) { matchAny(item, urgent = true, forPoster = false) }
            }
            // Not needed when the provider's own id leads somewhere (at once when it sends none).
            val cardJob = async {
                if (idJob.await() != null) null else kotlinx.coroutines.withTimeoutOrNull(4_000) { cardMatch(item) }
            }
            val found = hitJob.await()
            val id = idJob.await()
            // Your add-ons don't have it (or were too slow) and the provider gave no id: what its card shows.
            if (found == null && id == null) cardJob.await() to null
            else { cardJob.cancel(); found to id }
        }
        hit?.meta?.genres?.takeIf { it.isNotEmpty() }?.let { repository.fillGenres(item, it) }
        // Known from TMDB (its card's match, or picked with Fix match): opens by its IMDb id with your own addons.
        if (hit != null && hit.addonBaseUrl == VodMatchJson.TMDB_SOURCE) {
            return hit.meta.imdbId?.let { OnDemandTarget.Details(it, type, null, item.uid) } ?: OnDemandTarget.Provider(item)
        }
        return when {
            hit != null && (imdb == null || hit.meta.imdbId == imdb || hit.meta.id == imdb) ->
                OnDemandTarget.Details(hit.meta.id, hit.meta.rawType.ifBlank { hit.type }, hit.addonBaseUrl, item.uid)
            // Known by id: Nuvio opens it with your own metadata addons.
            imdb != null -> OnDemandTarget.Details(imdb, type, null, item.uid)
            hit != null -> OnDemandTarget.Details(hit.meta.id, hit.meta.rawType.ifBlank { hit.type }, hit.addonBaseUrl, item.uid)
            else -> OnDemandTarget.Provider(item)
        }
    }

    /** A title's details, or null when the provider can't give them (a portal that's down must not crash the page). */
    suspend fun info(item: VodItem): VodInfo? = try {
        repository.info(item)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
    suspend fun movieUrl(item: VodItem): String? = repository.movieUrl(item)

    // ------------------------------------------------------------------ loading

    private fun reload(keepSelection: Boolean = false) {
        viewModelScope.launch {
            val kind = _ui.value.kind
            val user = prefs.userState.first()
            val names = playlistNames.value
            val all = repository.categories(kind)
            val multi = all.map { it.playlistId }.distinct().size > 1
            val picked = pickedPlaylistOf(user, all)
            val visible = all.filter { !user.hidesVodCategory(it.uid) && (picked == null || it.playlistId == picked) }
                .map { OnDemandSection.Category(it, if (multi && picked == null) names[it.playlistId] else null) }
            val genres = repository.genres(kind)
            val byGenre = _ui.value.byGenre && genres.isNotEmpty()
            val sections = listOf(OnDemandSection.All, OnDemandSection.Recent) +
                if (byGenre) genres.map { (g, n) -> OnDemandSection.Genre(g, n) } else visible
            val s = prefs.settings.first()
            excludedNow = user.vodHiddenCategories + all.filter { c ->
                c.playlistId in user.hiddenPlaylists || (picked != null && c.playlistId != picked) ||
                ParentalControls.isLocked("vod:${c.uid}", c.name, s, user.lockedGroups)
            }.map { it.uid }
            val selected = _ui.value.selectedKey.takeIf { k -> keepSelection && sections.any { it.key == k } }
                ?: OnDemandSection.All.key
            _ui.value = _ui.value.copy(
                sections = sections,
                selectedKey = selected,
                byGenre = byGenre,
                hasGenres = genres.isNotEmpty(),
                movieCount = runCatching { repository.categories(VodKind.MOVIE).sumOf { it.count } }.getOrDefault(0),
                seriesCount = runCatching { repository.categories(VodKind.SERIES).sumOf { it.count } }.getOrDefault(0)
            )
            loadItems(reset = true)
        }
    }

    /** Hidden categories, plus locked ones (kept out of All, Recently added and search). */
    private fun excluded(): Set<String> = excludedNow

    // ================================================================ the Nuvio-style page

    private val _home = MutableStateFlow(VodHomeState())
    /** Rows (your provider's groups) for the On Demand page in Nuvio's home layouts. */
    val home: StateFlow<VodHomeState> = _home

    private val homeItems = java.util.concurrent.ConcurrentHashMap<String, List<VodItem>>()
    private val homeEnded = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val homeCacheLock = Any()
    private val homeMatched: VodHomeCache<com.nuvio.tv.domain.model.MetaPreview> = VodHomeCache(HOME_DETAIL_ITEMS, HOME_DETAIL_CHARS,
        weight = ::homeMetaChars, pinned = { homeFocusedUid }, removed = { uid ->
            homeHits.remove(uid); homeDetailed.remove(uid); homeTried.remove(uid); markHomeChanged(uid)
        }, lock = homeCacheLock)
    private val homeTried = VodHomeSet(HOME_DETAIL_ITEMS)
    private val homeFullItems = VodHomeCache<VodItem>(HOME_DETAIL_ITEMS, HOME_DETAIL_CHARS,
        weight = { it.name.length.toLong() + it.id.length + it.icon.orEmpty().length + it.providerPlot.orEmpty().length +
            it.stalkerRef?.command.orEmpty().length + it.stalkerSeriesVariant.orEmpty().length }, pinned = { homeFocusedUid }, lock = homeCacheLock)
    private var homeFullItemRevision: Int? = null
    private val homeItemRows = VodHomeCache<String>(HOME_DETAIL_ITEMS, Long.MAX_VALUE)
    @Volatile private var homeGroups: List<Pair<VodCategory, String>> = emptyList()
    private var homeEnrichJob: kotlinx.coroutines.Job? = null
    private var homeLoadJob: Job? = null
    @Volatile private var homeGeneration = 0
    private val homeMoreJobs = HashMap<String, Job>()
    private val homeInitialJobs = HashMap<String, Job>()
    private val homeRefreshNeeded = HashSet<String>()
    private val homeReadFailures = HashMap<String, Int>()
    private val homeReadGate = kotlinx.coroutines.sync.Semaphore(2)
    @Volatile private var homeFocusRow: String? = null
    @Volatile private var homeActive = false
    private val homeRowVersions = ConcurrentHashMap<String, Long>()
    private val homeMetadataClock = java.util.concurrent.atomic.AtomicLong()
    private data class CachedHomeRow(
        val items: List<VodItem>, val metadataVersion: Long, val name: String,
        val pattern: String, val hasMore: Boolean, val row: com.nuvio.tv.domain.model.CatalogRow
    )
    private val homeRowCache = ConcurrentHashMap<String, CachedHomeRow>()
    private data class HomeRowReadSpec(val revision: Int, val category: VodCategory, val sort: Pair<VodSort, Long>, val merge: Boolean, val english: Boolean, val extra: String = "")
    private val homeReadSpecs = HashMap<String, HomeRowReadSpec>()
    internal var homeFocusState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState()
    internal var homeGridFocusState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState()
    private val _homeFocusEpoch = MutableStateFlow(0)
    internal val homeFocusEpoch: StateFlow<Int> = _homeFocusEpoch.asStateFlow()
    private var homeFocusResetRow: String? = null
    private val discardedHomeShells = ConcurrentHashMap.newKeySet<String>()

    private fun discardHomeCard(uid: String) { discardedHomeShells += uid; markHomeChanged(uid) }

    private fun rememberHomeMatch(uid: String, id: String) {
        homeItems.values.forEach { (it as? VodHomeItems)?.rememberMatch(uid, id) }
    }

    private fun forgetHomeMatch(item: VodItem) {
        VodHomeIds.forgetMatch(item)
        homeItems.values.forEach { (it as? VodHomeItems)?.forgetMatch(item.uid) }
    }

    private fun homeMatchId(uid: String): String? {
        (homeFocusRow?.let { homeItems[it] } as? VodHomeItems)?.matchId(uid)?.let { return it }
        homeItemRows[uid]?.let { (homeItems[it] as? VodHomeItems)?.matchId(uid) }?.let { return it }
        return homeItems.values.firstNotNullOfOrNull { (it as? VodHomeItems)?.matchId(uid) }
    }

    private fun markHomeChanged(uid: String) {
        val stamp = homeMetadataClock.incrementAndGet()
        homeItems.forEach { (row, items) ->
            if ((items as? VodHomeItems)?.containsUid(uid) == true) homeRowVersions[row] = stamp
        }
    }

    private fun setHomeItems(row: String, items: List<VodItem>) {
        ensureFullItemRevision()
        homeItems[row] = VodHomeItems.create(items, homeFullItems)
        items.forEach { homeItemRows[it.uid] = row }
        items.forEach { item -> VodHomeIds.matchId(VodHomeIds.metaId(item.uid))?.let { (homeItems[row] as? VodHomeItems)?.rememberMatch(item.uid, it) } }
        homeRowVersions[row] = homeMetadataClock.incrementAndGet()
    }

    private fun appendHomeItems(row: String, more: List<VodItem>) {
        ensureFullItemRevision()
        homeItems[row] = (homeItems[row] as? VodHomeItems)?.append(more) ?: VodHomeItems.create(more, homeFullItems)
        more.forEach { homeItemRows[it.uid] = row }
        more.forEach { item -> VodHomeIds.matchId(VodHomeIds.metaId(item.uid))?.let { (homeItems[row] as? VodHomeItems)?.rememberMatch(item.uid, it) } }
        homeRowVersions[row] = homeMetadataClock.incrementAndGet()
    }

    /** Only heavy detail data is evicted: every published prefix and paging offset survives. */
    private fun homeWorkingRowKeys(): Set<String> {
        val rows = LinkedHashSet<String>()
        homeFocusRow?.takeIf { homeActive || (homeScreenRowsActive && homeRowSpecs.any { spec -> homeRowKey(spec.rowId) == it }) }?.let(rows::add)
        val focusedKind = homeGroups.firstOrNull { it.first.uid == homeFocusRow }?.first?.kind ?: OnDemandHomeTab.last
        if (homeActive) for (kind in listOf(focusedKind) + VodKind.entries.filter { it != focusedKind }) {
            val groups = homeGroups.filter { it.first.kind == kind }
            val at = groups.indexOfFirst { it.first.uid == homeFocusRow }.coerceAtLeast(0)
            groups.subList((at - 2).coerceAtLeast(0), (at + HOME_PREFETCH_ROWS).coerceAtMost(groups.size))
                .forEach { rows += it.first.uid }
        }
        if (!homeActive && homeScreenRowsActive && homeRowSpecs.isNotEmpty()) {
            val at = homeRowSpecs.indexOfFirst { homeRowKey(it.rowId) == homeFocusRow }.coerceAtLeast(0)
            homeRowSpecs.subList((at - 2).coerceAtLeast(0), (at + HOME_PREFETCH_ROWS).coerceAtMost(homeRowSpecs.size))
                .forEach { rows += homeRowKey(it.rowId) }
        }
        return rows
    }

    private fun homeWorkingItems(): List<VodItem> {
        ensureFullItemRevision()
        val keep = LinkedHashMap<String, VodItem>()
        for (row in homeWorkingRowKeys()) {
            val items = homeItems[row] ?: continue
            val center = homeFocusedUid?.let { (items as? VodHomeItems)?.position(it) }?.coerceAtLeast(0) ?: 0
            val from = (center - HOME_PAGE).coerceAtLeast(0)
            val to = (center + HOME_PAGE * 2).coerceAtMost(items.size)
            for (i in from until to) {
                if (keep.size >= HOME_DETAIL_ITEMS) break
                val item = items[i]
                keep.putIfAbsent(item.uid, item)
            }
        }
        return keep.values.toList()
    }

    private fun trimHomeWorkingSet() {
        val keep = homeWorkingItems().mapTo(HashSet()) { it.uid }
        homeFocusedUid?.let(keep::add)
        homeMatched.retain(keep); homeHits.retain(keep)
        homeDetailed.retain(keep); homeTried.retain(keep); homeFullItems.retain(keep)
    }

    private var homeWarmJob: Job? = null
    private var homeWarmAnchor: String? = null

    init {
        viewModelScope.launch {
            com.nuvio.tv.livetv.data.PlaybackMemory.compact.collect { compact ->
                if (compact) {
                    homeWarmJob?.cancel()
                    homeWarmAnchor = null
                    // Full provider fields reload by UID and revision in resolveHomeItem.
                    // The cache itself protects the focused item.
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        homeFullItems.retain(emptySet())
                    }
                }
            }
        }
    }

    private fun warmHomeWorkingSet() {
        homeWarmJob?.cancel()
        homeWarmJob = viewModelScope.launch {
            val queue = homeWorkingItems()
            primePosters(queue)
            updateHomeRows()
        }
    }

    /** A row-context hint avoids choosing another occurrence of the same provider title. */
    fun focusHomeRow(row: String?) {
        if (row == null || row == homeFocusRow) return
        homeFocusRow = row
        homeWarmAnchor = null
        homeGroups.firstOrNull { it.first.uid == row }?.first?.let { requestHomeWindow(it.kind, row) }
        enrichHome()
    }

    /** Full provider fields are fetched only when a title is opened, never from a UI getter. */
    suspend fun resolveHomeItem(metaId: String): VodItem? {
        val uid = VodHomeIds.uidOf(metaId) ?: return null
        repeat(2) {
            val generation = homeGeneration
            val rowsGeneration = homeRowsGeneration
            val revision = ensureFullItemRevision()
            val anchor = homeItemByUid(uid) ?: return null
            val cached = homeFullItems[uid]
            val full = cached ?: repository.itemByUid(uid) ?: return null
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (generation == homeGeneration && rowsGeneration == homeRowsGeneration && revision == repository.version.value) {
                if (cached == null) homeFullItems[uid] = full
                // SQLite's current command/source identity wins. Only the row's display
                // context differs for the same provider id in two catalog rows.
                return if (full.categoryId == anchor.categoryId && full.copies == anchor.copies) full
                    else full.copy(categoryId = anchor.categoryId, copies = anchor.copies)
            }
        }
        return null
    }

    internal data class HomeReadStamp(val catalog: Int, val page: Int, val rows: Int)
    internal fun homeReadStamp() = HomeReadStamp(repository.version.value, homeGeneration, homeRowsGeneration)
    internal fun homeReadStampCurrent(stamp: HomeReadStamp) = stamp == homeReadStamp()

    private suspend fun <T> homeSnapshot(metaId: String, action: suspend (VodItem) -> T): T? {
        val stamp = homeReadStamp()
        val item = resolveHomeItem(metaId) ?: return null
        if (!homeReadStampCurrent(stamp)) return null
        val result = action(item)
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        return if (homeReadStampCurrent(stamp)) result else null
    }

    suspend fun homeTarget(metaId: String): OnDemandTarget? = homeSnapshot(metaId) { targetFor(it) }
    data class HomeOptions(val item: VodItem, val details: Pair<com.nuvio.tv.domain.model.MetaPreview, String?>?)
    suspend fun homeOptions(metaId: String): HomeOptions? = homeSnapshot(metaId) { HomeOptions(it, optionsForItem(it)) }

    private fun ensureFullItemRevision(): Int = synchronized(homeCacheLock) {
        val revision = repository.version.value
        if (homeFullItemRevision != revision) { homeFullItems.clear(); homeFullItemRevision = revision }
        revision
    }

    /** Apply the latest display policy at publication, even if a catalogue read was in flight. */
    private fun withGroupLabels(state: VodHomeState, labels: Pair<VodGroupNames, Map<String, String>>? = groupLabels): VodHomeState {
        val (policy, renamed) = labels ?: return state
        val groups = state.groups.map { g ->
            g.copy(name = renamed[g.uid]?.takeIf { it.isNotBlank() } ?: g.defaultName,
                cleanedDefaultName = policy.display(g.defaultName),
                manuallyNamed = !renamed[g.uid].isNullOrBlank())
        }
        val names = groups.associate { it.uid to it.displayName }
        val rows = state.rows.map { row ->
            val name = names[row.catalogId]
            if (name == null || name == row.catalogName) row else row.copy(catalogName = name)
        }
        return state.copy(groups = groups, rows = rows)
    }

    private var homeAddonList = ""

    /** Add-ons added, removed or moved since the last time: every title's poster is looked at again. */
    private suspend fun checkAddonList() {
        val list = resolver.addonListKey()
        if (list == homeAddonList) return
        if (homeAddonList.isNotEmpty()) { posters.clear(); homeTried.retain(emptySet()); homeDetailed.retain(emptySet()) }
        homeAddonList = list
    }

    /** Builds the page: every group in your order, hidden and locked ones left out. */
    fun loadHome() {
        homeLoadJob?.cancel()
        homeInitialJobs.values.toList().forEach { it.cancel() }
        homeInitialJobs.clear()
        homeMoreJobs.values.toList().forEach { it.cancel() }
        homeMoreJobs.clear()
        homeEnrichJob?.cancel()
        homeWarmJob?.cancel()
        homeWarmAnchor = null
        retryJob?.cancel()
        val generation = ++homeGeneration
        homeActive = true
        tidyRedrawPending = false
        homeLoadJob = viewModelScope.launch {
          try {
            checkAddonList()
            val cats = repository.categories(VodKind.MOVIE) + repository.categories(VodKind.SERIES)
            val labelsBeforeRead = groupLabels
            val user = prefs.userState.first()
            val s = prefs.settings.first()
            val orderIndex = user.vodGroupOrder.withIndex().associate { (i, uid) -> uid to i }
            val ordered = cats.withIndex()
                .sortedWith(compareBy({ orderIndex[it.value.uid] ?: Int.MAX_VALUE }, { it.index }))
                .map { it.value }
            val groupNames = VodGroupNames.from(s)
            // Groups of a playlist this profile doesn't show aren't listed at all.
            val entries = ordered.filter { it.playlistId !in user.hiddenPlaylists }.map { c ->
                VodGroupEntry(
                    uid = c.uid,
                    defaultName = c.name,
                    name = user.vodGroupNames[c.uid]?.takeIf { it.isNotBlank() } ?: c.name,
                    visible = c.uid !in user.vodHiddenCategories,
                    kind = c.kind,
                    sort = user.vodSorts[c.uid],
                    cleanedDefaultName = groupNames.display(c.name),
                    manuallyNamed = !user.vodGroupNames[c.uid].isNullOrBlank()
                )
            }
            // The playlist picked at the top of the page (every playlist when none is).
            val picked = if (folderOnly != null) null else pickedPlaylistOf(user, cats)
            publishPlaylistChoices(user, cats, picked)
            val visible = ordered.filter { c ->
                !user.hidesVodCategory(c.uid) && (picked == null || c.playlistId == picked) &&
                    !ParentalControls.isLocked("vod:${c.uid}", c.name, settings.value, user.lockedGroups)
            }
            val tidyOn = user.vodTidy || folderOnly != null
            var collections: List<com.nuvio.tv.domain.model.Collection> = emptyList()
            var tidyExtra: Map<String, String> = emptyMap()
            if (tidyOn) {
                // Tidy View: Trending rows and the Genres / Directors folders instead of the groups.
                prepareTidy(user, s, cats, visible, picked)
                // Only a folder opened from Home: nothing of the page around it is needed.
                val built = if (folderOnly == null) buildTidy(visible)
                    else buildTidy(visible, lists = false, genres = true, directors = true, adult = false)
                // A director from a row on Home who isn't among the ones Tidy View shows now.
                val other = folderOnly?.takeIf { it.startsWith("dir") }?.removePrefix("dir")?.toIntOrNull()
                    ?.takeIf { id -> built.groups.none { TidyIds.directorOf(it) == id } }
                    ?.let { TidyIds.director(it).copy(name = tidy.directorName(it).orEmpty()) }
                homeGroups = (built.groups + listOfNotNull(other)).map { it to it.name }
                collections = built.collections
                tidyExtra = built.extra
            } else {
                homeGroups = visible.map { it to groupNames.display(it.name, user.vodGroupNames[it.uid]) }
            }
            // Before anything is highlighted, the header names the first group's playlist.
            if (focusedPlaylist.value == null) focusedPlaylist.value = homeGroups.firstOrNull()?.first?.playlistId
            // Keep usable rows while refreshing. Removed, hidden and locked groups are
            // dropped immediately; Home's separately configured VOD rows have their own keys.
            val shownGroups = homeGroups.map { it.first }
            val allowed = shownGroups.mapTo(HashSet()) { it.uid }
            val readSpecs = shownGroups.associate { c -> c.uid to HomeRowReadSpec(repository.version.value, c,
                VodSort.parse(user.vodSorts[c.uid]) ?: VodSort.parse(s.vodDefaultSort) ?: (VodSort.DEFAULT to 1L),
                s.vodMergeDuplicates, s.vodHideNonEnglish, tidyExtra[c.uid].orEmpty() + "|" + (if (TidyIds.isTidy(c)) "${tidyExclude.hashCode()}|$tidyPlaylist" else "0")) }
            val changed = readSpecs.filter { (uid, spec) -> homeReadSpecs[uid] != spec }.keys
            if (homeReadSpecs.isNotEmpty() && homeReadSpecs != readSpecs) {
                // A saved far-card position belongs to its old query. Re-anchor only
                // once the first row in this tab has its authoritative replacement;
                // unchanged re-entry keeps every prefix and focus snapshot intact.
                homeFocusRow = if (tidyOn) shownGroups.firstOrNull()?.uid
                    else visible.firstOrNull { it.kind == OnDemandHomeTab.last }?.uid ?: visible.firstOrNull()?.uid
                homeFocusResetRow = homeFocusRow?.takeIf { it in changed }
                if (homeFocusResetRow == null) resetHomePageFocus()
            }
            homeReadSpecs.clear()
            homeReadSpecs.putAll(readSpecs)
            homeRowCache.keys.retainAll(allowed)
            homeRowVersions.keys.retainAll(allowed + homeRowSpecs.map { homeRowKey(it.rowId) })
            homeItems.keys.filter { !it.startsWith("homerow:") && it !in allowed }.forEach { homeItems.remove(it) }
            homeFocusedUid = homeLastFocusedUid?.takeIf { homeItemByUid(it) != null }
            homeRefreshNeeded.retainAll(allowed)
            homeRefreshNeeded.addAll(changed)
            homeReadFailures.clear()
            homeEnded.retainAll(allowed)
            homeEnded.removeAll(homeRefreshNeeded)
            homeRead.keys.retainAll(allowed)
            homeRead.keys.removeAll(homeRefreshNeeded)
            homeSorts = user.vodSorts
            val rows = buildHomeRows()
            val pending = pendingHomeKinds(rows)
            val labels = groupLabels?.takeIf { it !== labelsBeforeRead } ?: (groupNames to user.vodGroupNames)
            homeGroups = homeGroups.map { (c, n) -> c to if (TidyIds.isTidy(c)) n else labels.first.display(c.name, labels.second[c.uid]) }
            // A page that was stopped partway (left, or started over) is never shown: it would
            // look empty ("Nothing to show yet").
            if (generation != homeGeneration) return@launch
            _home.value = withGroupLabels(VodHomeState(rows = rows, groups = entries, loading = rows.isEmpty() && pending.isNotEmpty(), pendingKinds = pending,
                availableKinds = visible.mapTo(mutableSetOf()) { it.kind },
                tidy = tidyOn, tidyKnown = true, collections = collections, emptyFolders = emptyFolders()), labels)
            if (generation != homeGeneration) return@launch
            // Only a screenful per tab initially. Each completed row is published; more
            // groups follow the focused row instead of loading hundreds before first paint.
            VodKind.entries.forEach { requestHomeWindow(it, homeFocusRow) }
            openFolder?.let { id -> homeGroups.map { it.first }.filter { TidyIds.folderIdOf(it) == id }.forEach { loadInitialHomeRow(it) } }
            warmHomeWorkingSet()
            // Something new came in while this page was worked out: redraw it once now.
            if (tidyRedrawPending && tidyOn) {
                tidyRedrawPending = false
                viewModelScope.launch { if (homeActive && generation == homeGeneration && _home.value.tidy) loadHome() }
            }
          } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
          } catch (e: Exception) {
            if (generation == homeGeneration) {
                _home.value = _home.value.copy(loading = false, pendingKinds = emptySet())
                android.util.Log.w("OnDemand", "Could not load home groups", e)
            }
          }
        }
    }

    // ---- Tidy View

    /** Set by the page of one genre or director opened from Home: that folder is shown whether Tidy View is on or off. */
    private var folderOnly: String? = null
    fun openFolderOnly(folderId: String) { folderOnly = folderId }

    /** Works out what Tidy View leaves out for this profile now ([visible] are the groups it shows), before any of its reads. */
    private suspend fun prepareTidy(user: LiveUserState, s: LiveTvSettings, cats: List<VodCategory>, visible: List<VodCategory>, picked: String?) {
        val visibleUids = visible.mapTo(HashSet()) { it.uid }
        // Adult groups (by name, as parental controls see them) only go in the Adult
        // folder, and only while they're shown (not locked); never in genres, Trending or Directors.
        fun adultGroup(c: VodCategory) = ParentalControls.isAdult(c.name) ||
            user.vodGroupNames[c.uid]?.let { ParentalControls.isAdult(it) } == true
        tidyAdult = visible.filter { adultGroup(it) }.map { it.uid }.toSet()
        // Adult titles in ordinary groups: in the Adult folder only while adult content isn't locked.
        tidyAdultLocked = ParentalControls.adultLocked(s)
        tidyAdultTitles = !tidyAdultLocked
        // Locked adult groups (not ones this profile hid): the Adult card still shows, with a lock.
        tidyAdultHidden = cats.any { c ->
            adultGroup(c) && c.uid !in visibleUids && !user.hidesVodCategory(c.uid) &&
                c.playlistId !in user.hiddenPlaylists && (picked == null || c.playlistId == picked)
        }
        // Titles in adult groups are marked adult, except regular movies and shows (TMDB
        // knows them): those go in their genres like any other title.
        // If they couldn't be checked, adult groups are left out of everything as before.
        val marked = repository.tagAdultTitles(cats.filter { adultGroup(it) }.mapTo(HashSet()) { it.uid })
        if (marked > 0) tidy.titlesRemarked()
        tidyExclude = cats.asSequence().filter { (it.uid !in visibleUids || (marked < 0 && it.uid in tidyAdult)) && (picked == null || it.playlistId == picked) }.map { it.uid }.toSet()
        tidyPlaylist = picked
        tidyHidden = user.vodTidyHidden
    }

    /** Tidy View's reads: what's left out (hidden, locked, other playlists), the one playlist, the catalog version. */
    @Volatile private var tidyExclude: Set<String> = emptySet()
    @Volatile private var tidyPlaylist: String? = null
    /** Adult groups that are showing (not locked): Tidy View's Adult folder. */
    @Volatile private var tidyAdult: Set<String> = emptySet()
    @Volatile private var tidyAdultTitles = false
    @Volatile private var tidyAdultLocked = false
    @Volatile private var tidyAdultHidden = false

    /** Tidy View's Adult card is locked: opening it asks for the parental PIN. */
    fun isTidyFolderLocked(folderId: String): Boolean = folderId == TidyIds.ADULT_FOLDER && tidyAdultLocked

    /** The parental PIN for On Demand's adult content (stays open until the app closes); the page redraws. */
    fun unlockAdult(pin: String): Boolean = ParentalControls.unlockAdult(pin, settings.value)
    private fun adultFilter() = TidyFilter(adult = true, adultGroups = tidyAdult, adultTitles = tidyAdultTitles)
    /** Tidy View parts switched off ("part:<id>") and hidden genres / directors (folder ids), for this profile. */
    @Volatile private var tidyHidden: Set<String> = emptySet()
    /** Every genre's and director's name by folder id (also hidden ones), for the hidden list in the settings. */
    @Volatile private var tidyAllNames: Map<String, Pair<String, Boolean>> = emptyMap()
    /** Tidy View's lists changed while the page was being worked out (redrawn when it's done). */
    @Volatile private var tidyRedrawPending = false

    /** Like runCatching, but a stopped page stays stopped (its reads aren't taken as "nothing found"). */
    private inline fun <T> tidyTry(block: () -> T): T? = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("OnDemand", "Tidy View read failed", e)
        null
    }

    private class TidyBuild(
        val groups: List<VodCategory>,
        val collections: List<com.nuvio.tv.domain.model.Collection>,
        /** Per group, what its titles depend on besides the catalog (the trending list, a director's films). */
        val extra: Map<String, String>
    )

    /**
     * Tidy View's rows and folders: Trending Movies, Trending Series, then the Genres collection
     * (one folder per genre, movies and series) and the Directors collection. Everything here
     * comes from lists kept on the device, so the page doesn't wait for TMDB. Home and a folder
     * opened from it ask for the parts they show, whatever is switched off on the page itself.
     */
    private suspend fun buildTidy(
        visible: List<VodCategory>,
        lists: Boolean = true,
        genres: Boolean = TidyParts.GENRES !in tidyHidden,
        directors: Boolean = TidyParts.DIRECTORS !in tidyHidden,
        adult: Boolean = true,
        firstWaitMs: Long = TIDY_FIRST_SORT_WAIT_MS
    ): TidyBuild {
        val kinds = VodKind.entries.filter { k -> visible.any { it.kind == k } }
        val folderNames = LinkedHashMap<String, String>()
        val folderCounts = HashMap<String, Int>()
        val wide = HashMap<String, String>()
        val groups = ArrayList<VodCategory>()
        val extra = HashMap<String, String>()
        val trendRows = HashMap<VodKind, TidyPages.Row>()
        // Genres: one short, fixed list (TidyGenres), each title's genres worked out in the
        // background. The very first time, the page waits a little for that (alongside Trending)
        // and otherwise shows a "Sorting" card until it's done, never a half-sorted list.
        val genresReady = kotlinx.coroutines.coroutineScope {
            val ready = async { tidyTry { tidy.genresReady(firstWaitMs) } ?: true }
            tidyTry { tidy.warmLists() }
            // Trending, Popular and Top Rated: a Movies row and a Series row each.
            for (which in TidyList.entries) for (k in kinds) {
                // Without the rows themselves, Trending is still where the genres' pictures come from.
                if (if (lists) TidyParts.of(which) in tidyHidden else !(genres && which == TidyList.TRENDING)) continue
                val row = tidyTry { tidy.listRow(which, k, tidyExclude, tidyPlaylist) } ?: continue
                if (row.uids.isEmpty()) continue
                if (which == TidyList.TRENDING) trendRows[k] = row
                row.uids.forEachIndexed { i, uid -> row.backdrops[i]?.let { wide[uid] = it } }
                if (!lists) continue
                val series = k == VodKind.SERIES
                val c = TidyIds.list(which, k, str(when (which) {
                    TidyList.TRENDING -> if (series) R.string.iptv_od_trending_series else R.string.iptv_od_trending_movies
                    TidyList.POPULAR -> if (series) R.string.iptv_od_popular_series else R.string.iptv_od_popular_movies
                    TidyList.TOP_RATED -> if (series) R.string.iptv_od_top_rated_series else R.string.iptv_od_top_rated_movies
                }))
                groups += c
                extra[c.uid] = row.content
            }
            ready.await()
        }
        val genresOn = genres
        // Only genres this playlist really has titles in are shown.
        val counts = kinds.associateWith { k ->
            (if (genresReady && genresOn) tidyTry { tidy.genreCounts(k, tidyExclude, tidyPlaylist) } else null)
                ?.takeIf { it.size == TidyGenres.ALL.size + 1 } ?: IntArray(TidyGenres.ALL.size + 1)
        }
        val lang = com.nuvio.tv.LocaleCache.localeTag.takeIf { it != com.nuvio.tv.LocaleCache.UNSET && it.isNotBlank() }
            ?: java.util.Locale.getDefault().toLanguageTag()
        val local = tidyTry { tidy.genreNames(lang) } ?: emptyMap()
        fun shown(g: TidyGenres.Genre) = local[g.en.lowercase()]
            // TMDB has no name in this language: upstream Nuvio's own genre names, already
            // translated, instead of the English fallback.
            ?: localizedGenreLabel(appContext.withAppLocale(), g.en)
        val stamp = tidy.genreStamp.toString()
        val shownGenres = TidyGenres.ALL
            .map { g -> g to kinds.sumOf { counts[it]!![g.bit] } }
            .filter { it.second > 0 }
            .map { it.first }
            // Ones you hid (hold OK on the card) stay out.
            .filter { TidyIds.genreFolder(it) !in tidyHidden }
            // A to Z by the name shown (in the app's language); Other stays last.
            .sortedWith(compareBy(java.text.Collator.getInstance().apply { strength = java.text.Collator.PRIMARY }) { shown(it) })
        // Each card its own picture: the backdrop of a trending title in that genre (yours first,
        // else any of this week's trending ones), never one another card already has. Genres
        // with the fewest pictures to pick from choose first.
        val trendTitles = trendRows.values.flatMap { row ->
            row.uids.indices.mapNotNull { i -> row.backdrops[i]?.let { Triple(i, row.genres[i], it) } }
        }.sortedBy { it.first }
        val tmdbTrends = kinds.flatMap { k -> (tidyTry { tidy.trending(k) } ?: emptyList()).withIndex().map { it } }
            .sortedBy { it.index }.mapNotNull { (_, t) -> t.backdrop?.let { t.genres to it } }
        fun pictures(mask: Int): List<String> =
            (trendTitles.filter { it.second and mask != 0 }.map { it.third } + tmdbTrends.filter { it.first and mask != 0 }.map { it.second }).distinct()
        val used = HashSet<String>()
        val covers = HashMap<String, String?>()
        val choices = shownGenres.associateWith { pictures(it.mask) }
        shownGenres.sortedBy { choices[it]!!.size }.forEach { g ->
            val pick = choices[g]!!.firstOrNull { it !in used } ?: choices[g]!!.firstOrNull()
            pick?.let { used += it }
            covers[g.key] = pick
        }
        val genreFolders = ArrayList<com.nuvio.tv.domain.model.CollectionFolder>()
        if (!genresReady && genresOn && kinds.isNotEmpty()) {
            genreFolders += com.nuvio.tv.domain.model.CollectionFolder(
                id = TidyIds.SORTING_FOLDER, title = str(R.string.iptv_od_sorting_genres),
                tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(null),
                heroDescription = str(R.string.iptv_od_sorting_genres_info)
            )
        }
        shownGenres.forEach { g ->
            val name = shown(g)
            kinds.forEach { k ->
                if (counts[k]!![g.bit] > 0) {
                    val c = TidyIds.genre(k, g.key, str(if (k == VodKind.SERIES) R.string.iptv_od_trending_genre_series else R.string.iptv_od_trending_genre_movies, name))
                    groups += c
                    extra[c.uid] = stamp
                }
            }
            folderNames[TidyIds.genreFolder(g)] = name
            kinds.forEach { k -> folderCounts["${k.key}:${TidyIds.genreFolder(g)}"] = counts[k]!![g.bit] }
            genreFolders += com.nuvio.tv.domain.model.CollectionFolder(
                id = TidyIds.genreFolder(g), title = name, heroBackdropUrl = covers[g.key],
                tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(g.key)
            )
        }
        // Other: titles in none of those genres.
        val otherName = str(R.string.iptv_od_other)
        val otherKinds = if (TidyIds.OTHER_FOLDER in tidyHidden) emptyList() else kinds.filter { k -> counts[k]!![TidyGenres.ALL.size] > 0 }
        if (otherKinds.isNotEmpty()) {
            otherKinds.forEach { k ->
                val c = TidyIds.other(k, str(if (k == VodKind.SERIES) R.string.iptv_od_series else R.string.iptv_od_movies))
                groups += c
                extra[c.uid] = stamp
            }
            val cover = pictures(-1).firstOrNull { it !in used }
            folderNames[TidyIds.OTHER_FOLDER] = otherName
            otherKinds.forEach { k -> folderCounts["${k.key}:${TidyIds.OTHER_FOLDER}"] = counts[k]!![TidyGenres.ALL.size] }
            genreFolders += com.nuvio.tv.domain.model.CollectionFolder(
                id = TidyIds.OTHER_FOLDER, title = otherName, heroBackdropUrl = cover,
                tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(null)
            )
        }
        // Adult: last, only while parental controls let its groups show.
        val adultOn = adult && genresOn && TidyIds.ADULT_FOLDER !in tidyHidden
        val adultKinds = if (!adultOn) emptyList() else kinds.filter { k ->
            (tidyAdultTitles || tidyAdult.any { it.startsWith(k.key + ":") }) && (tidyTry {
                repository.items(k, null, tidyExclude - tidyAdult, false, 1, 0, playlist = tidyPlaylist, tidy = adultFilter())
            } ?: emptyList()).isNotEmpty()
        }
        // Locked: the card alone (no rows, no picture), when there's adult content behind the lock.
        val adultBehindLock = adultOn && tidyAdultLocked && (tidyAdultHidden || kinds.any { k ->
            (tidyTry { repository.items(k, null, tidyExclude - tidyAdult, false, 1, 0, playlist = tidyPlaylist,
                tidy = TidyFilter(adult = true, adultTitles = true)) } ?: emptyList()).isNotEmpty()
        })
        if (adultBehindLock) {
            val adultName = str(R.string.iptv_od_adult)
            folderNames[TidyIds.ADULT_FOLDER] = adultName
            genreFolders += com.nuvio.tv.domain.model.CollectionFolder(
                id = TidyIds.ADULT_FOLDER, title = adultName,
                tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(null), textCardLocked = true
            )
        } else if (adultKinds.isNotEmpty()) {
            val adultName = str(R.string.iptv_od_adult)
            adultKinds.forEach { k ->
                val c = TidyIds.adult(k, str(if (k == VodKind.SERIES) R.string.iptv_od_series else R.string.iptv_od_movies))
                groups += c
                extra[c.uid] = "${tidyAdult.sorted().hashCode()}|$tidyAdultTitles"
            }
            folderNames[TidyIds.ADULT_FOLDER] = adultName
            genreFolders += com.nuvio.tv.domain.model.CollectionFolder(
                id = TidyIds.ADULT_FOLDER, title = adultName,
                tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(null)
            )
        }
        // Directors: movies only (worked out in the background, a few hundred TMDB requests).
        val directorsOn = directors
        val shownDirectors = (if (VodKind.MOVIE in kinds && directorsOn) tidyTry { tidy.directorsIn(tidyExclude, tidyPlaylist) } ?: emptyList() else emptyList())
            .filter { "dir${it.first.id}" !in tidyHidden }
        // Names for the settings' hidden list (genres in the app's language, directors by name).
        tidyAllNames = buildMap {
            TidyGenres.ALL.forEach { put(TidyIds.genreFolder(it), shown(it) to false) }
            put(TidyIds.OTHER_FOLDER, str(R.string.iptv_od_other) to false)
            put(TidyIds.ADULT_FOLDER, str(R.string.iptv_od_adult) to false)
            if (tidyHidden.any { it.startsWith("dir") }) (tidyTry { tidy.directors() } ?: emptyList()).forEach { put("dir${it.id}", it.name to true) }
        }
        val directorWord = str(R.string.cast_role_director)
        // The very first look for directors (a few hundred TMDB lookups): a card says so meanwhile.
        val findingDirectors = shownDirectors.isEmpty() && directorsOn && VodKind.MOVIE in kinds && tidy.directorsPending()
        val directorFolders = if (findingDirectors) listOf(com.nuvio.tv.domain.model.CollectionFolder(
            id = TidyIds.FINDING_FOLDER, title = str(R.string.iptv_od_finding_directors),
            tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(null),
            heroDescription = str(R.string.iptv_od_finding_directors_info)
        )) else shownDirectors.map { (d, owned) ->
            val c = TidyIds.director(d, owned)
            groups += c
            extra[c.uid] = owned.toString()
            folderNames["dir${d.id}"] = d.name
            folderCounts["${VodKind.MOVIE.key}:dir${d.id}"] = owned
            // The headshot is the card; the page's top shows a wide picture from one of their films
            // (a tall headshot there only showed the top of their head).
            com.nuvio.tv.domain.model.CollectionFolder(
                id = "dir${d.id}", title = d.name, coverImageUrl = d.photo, heroBackdropUrl = d.backdrop,
                tileShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
                // While highlighted, the top shows who they are: born (and died), where, and their story.
                heroDescription = d.bio, heroTypeText = directorWord, heroPlaceText = d.place,
                heroYearText = d.born?.take(4)?.let { b -> d.died?.take(4)?.let { "$b–$it" } ?: b }
            )
        }
        val collections = buildList {
            if (genreFolders.isNotEmpty()) add(com.nuvio.tv.domain.model.Collection(id = TidyIds.GENRES, title = str(R.string.iptv_od_genres), folders = genreFolders))
            if (directorFolders.isNotEmpty()) add(com.nuvio.tv.domain.model.Collection(id = TidyIds.DIRECTORS, title = str(R.string.iptv_od_directors), folders = directorFolders))
        }
        tidyFolderNames = folderNames
        tidyFolderCounts = folderCounts
        tidyWide = wide
        synchronized(folderHeroes) { folderHeroes.clear(); genrePictures.clear() }
        return TidyBuild(groups, collections, extra)
    }

    /** One line of Tidy View's part of the On Demand settings: a part with its switch. */
    data class TidyPart(val id: String, val label: String, val on: Boolean)
    /** Something hidden in Tidy View: a genre or a director (its folder id), with its name. */
    data class TidyHiddenEntry(val id: String, val name: String, val director: Boolean)
    data class TidySettings(val parts: List<TidyPart>, val hidden: List<TidyHiddenEntry>)

    /** Tidy View's parts (on or off) and what's hidden, for the top of the On Demand settings. */
    fun tidySettings(): TidySettings {
        val hidden = tidyHidden
        val parts = listOf(
            TidyParts.of(TidyList.TRENDING) to R.string.iptv_od_part_trending,
            TidyParts.of(TidyList.POPULAR) to R.string.iptv_od_part_popular,
            TidyParts.of(TidyList.TOP_RATED) to R.string.iptv_od_part_top_rated,
            TidyParts.GENRES to R.string.iptv_od_genres,
            TidyParts.DIRECTORS to R.string.iptv_od_directors
        ).map { (id, res) -> TidyPart(id, str(res), id !in hidden) }
        val names = tidyAllNames
        val folders = hidden.filterNot { it.startsWith(TidyParts.PREFIX) }.map { id ->
            val known = names[id]
            TidyHiddenEntry(id, known?.first ?: id.removePrefix("dir"), known?.second ?: id.startsWith("dir"))
        }.sortedWith(compareBy({ it.director }, { it.name.lowercase() }))
        return TidySettings(parts, folders)
    }

    /** A Genres or Directors card you can hide (not the first-time "Sorting" / "Finding" cards). */
    fun canHideTidyFolder(folderId: String): Boolean =
        folderId != TidyIds.SORTING_FOLDER && folderId != TidyIds.FINDING_FOLDER

    /** Hold OK on a genre or director → Hide: kept out of Tidy View for this profile (the settings can bring it back). */
    fun hideTidyFolder(folderId: String) {
        if (!canHideTidyFolder(folderId)) return
        saveTidyHidden(tidyHidden + folderId)
    }

    /** The settings' Tidy View part: parts switched off and genres / directors hidden. */
    fun saveTidyHidden(hidden: Set<String>) {
        if (hidden == tidyHidden) return
        tidyHidden = hidden
        viewModelScope.launch {
            prefs.setVodTidyHidden(hidden)
            if (homeActive) loadHome()
        }
    }

    /** Tidy View's folders' names, by folder id (the folder page's title). */
    @Volatile private var tidyFolderNames: Map<String, String> = emptyMap()
    /** How many titles of each kind a Tidy View folder holds ("movie:comedy"), for the Modern Interface's tiles. */
    @Volatile private var tidyFolderCounts: Map<String, Int> = emptyMap()

    /** One page of a row: the provider's group, or a Tidy View row or folder. */
    private suspend fun readHomePage(c: VodCategory, limit: Int, offset: Int, sort: VodSort, seed: Long): List<VodItem> {
        val merge = settings.value.vodMergeDuplicates
        if (!TidyIds.isTidy(c)) return repository.items(c.kind, c, emptySet(), false, limit, offset, sort, merge = merge, seed = seed)
        // Genre rows: what's trending first, then the rest (or only the sort picked in See all).
        val trendFirst = homeSorts[c.uid] == null
        TidyIds.genreOf(c)?.let { key ->
            val g = TidyGenres.byKey(key) ?: return emptyList()
            return repository.items(c.kind, null, tidyExclude, false, limit, offset, sort, merge = merge, seed = seed, playlist = tidyPlaylist,
                tidy = TidyFilter(genreMask = g.mask, trendFirst = trendFirst))
        }
        if (TidyIds.isOther(c)) return repository.items(c.kind, null, tidyExclude, false, limit, offset, sort, merge = merge, seed = seed,
            playlist = tidyPlaylist, tidy = TidyFilter(other = true, trendFirst = trendFirst))
        if (TidyIds.isAdult(c)) return repository.items(c.kind, null, tidyExclude - tidyAdult, false, limit, offset, sort, merge = merge, seed = seed,
            playlist = tidyPlaylist, tidy = adultFilter())
        val all = TidyIds.directorOf(c)?.let { id -> tidy.directorItems(id, tidyExclude, tidyPlaylist) }
            ?: tidy.rowItems(tidy.listRow(TidyIds.listOfRow(c) ?: TidyList.TRENDING, c.kind, tidyExclude, tidyPlaylist), tidyExclude)
        return all.drop(offset).take(limit)
    }

    /** A Tidy View folder's rows (a genre's movies, then its series), by uid. */
    fun tidyFolderRows(folderId: String): List<String> =
        homeGroups.map { it.first }.filter { TidyIds.folderIdOf(it) == folderId }.sortedBy { it.kind.ordinal }.map { it.uid }

    /** A Tidy View folder's name ("Comedy", a director's name). */
    fun tidyFolderName(folderId: String): String? = tidyFolderNames[folderId]
    fun tidyFolderCount(folderId: String, kind: VodKind): Int? = tidyFolderCounts["${kind.key}:$folderId"]

    // ---- The hero at the top of the page

    /** TMDB's wide picture for the titles in the Trending, Popular and Top Rated rows, by item uid (before they're matched). */
    @Volatile private var tidyWide: Map<String, String> = emptyMap()

    /** A card with the wide picture the hero shows: its own, else TMDB's from Tidy View's lists (null when it has none). */
    fun widePicture(card: com.nuvio.tv.domain.model.MetaPreview): String? =
        (card.background?.takeIf { it.isNotBlank() } ?: VodHomeIds.uidOf(card.id)?.let { tidyWide[it] }
            ?: card.landscapePoster?.takeIf { it.isNotBlank() })?.let(::heroSize)

    /** The hero is drawn much bigger than a card: TMDB's larger copy of the same picture. */
    private fun heroSize(url: String) = url.replace("/t/p/w780/", "/t/p/w1280/")

    /** What the hero shows for a genre or director: how many titles, a few of their names, and a wide picture of its own. */
    data class TidyFolderHero(val picture: String?, val names: List<String>, val count: Int?)

    private val folderHeroes = HashMap<String, TidyFolderHero>()
    /** Per kind, each genre's picture (by genre key; "" is Other). */
    private val genrePictures = HashMap<VodKind, Map<String, String>>()

    fun knownFolderHero(folderId: String, kind: VodKind): TidyFolderHero? = synchronized(folderHeroes) { folderHeroes["${kind.key}:$folderId"] }

    suspend fun tidyFolderHero(folderId: String, kind: VodKind): TidyFolderHero {
        knownFolderHero(folderId, kind)?.let { return it }
        val counts = tidyFolderCounts
        val filter = if (folderId == TidyIds.OTHER_FOLDER) TidyFilter(other = true, trendFirst = true)
            else TidyGenres.ALL.firstOrNull { TidyIds.genreFolder(it) == folderId }?.let { TidyFilter(genreMask = it.mask, trendFirst = true) }
        // Adult, and the first-time "Sorting" and "Finding" cards: no picture and no names. Directors bring their own picture.
        if (filter == null) return TidyFolderHero(
            picture = folderId.takeIf { it.startsWith("dir") }?.removePrefix("dir")?.toIntOrNull()?.let { tidy.director(it)?.backdrop }?.let(::heroSize),
            names = emptyList(), count = counts["${kind.key}:$folderId"]
        )
        // The titles the folder opens with.
        val first = tidyTry {
            repository.items(kind, null, tidyExclude, false, 4, 0, merge = settings.value.vodMergeDuplicates, playlist = tidyPlaylist, tidy = filter)
        } ?: emptyList()
        val picture = genrePicturesOf(kind)[TidyGenres.ALL.firstOrNull { it.mask == filter.genreMask }?.key.orEmpty()]
        val hero = TidyFolderHero(picture?.let(::heroSize), first.map { nameFor(it) }.distinct(), counts["${kind.key}:$folderId"])
        // Kept only while the page it was worked out for is still the one showing.
        synchronized(folderHeroes) { if (counts === tidyFolderCounts) folderHeroes["${kind.key}:$folderId"] = hero }
        return hero
    }

    /**
     * Each genre's own picture for [kind]: from a title of yours in that genre (this week's trending ones first, then
     * Popular and Top Rated, then any that was matched before), and only when you have none with a picture, from TMDB's
     * trending list. No two genres share one while there are others to pick from.
     */
    private suspend fun genrePicturesOf(kind: VodKind): Map<String, String> {
        synchronized(folderHeroes) { genrePictures[kind] }?.let { return it }
        val counts = tidyFolderCounts
        val yours = TidyList.entries.flatMap { which ->
            val row = tidyTry { tidy.listRow(which, kind, tidyExclude, tidyPlaylist) } ?: return@flatMap emptyList()
            row.uids.indices.mapNotNull { i -> row.backdrops[i]?.let { row.genres[i] to it } }
        }
        val trending = (tidyTry { tidy.trending(kind) } ?: emptyList()).mapNotNull { t -> t.backdrop?.let { t.genres to it } }
        suspend fun matchedBefore(filter: TidyFilter): List<String> {
            val some = tidyTry { repository.items(kind, null, tidyExclude, false, 60, 0, playlist = tidyPlaylist, tidy = filter) } ?: return emptyList()
            val matches = tidyTry { repository.savedMatches(some) } ?: return emptyList()
            return some.mapNotNull { matches[it.uid]?.first?.meta?.background?.takeIf(String::isNotBlank) }
        }
        val shown = TidyGenres.ALL.filter { (counts["${kind.key}:${TidyIds.genreFolder(it)}"] ?: 0) > 0 }
        val choices = HashMap<String, List<String>>()
        shown.forEach { g ->
            choices[g.key] = yours.filter { it.first and g.mask != 0 }.map { it.second }.distinct()
                .ifEmpty { matchedBefore(TidyFilter(genreMask = g.mask, trendFirst = true)) }
                .ifEmpty { trending.filter { it.first and g.mask != 0 }.map { it.second } }
        }
        if ((counts["${kind.key}:${TidyIds.OTHER_FOLDER}"] ?: 0) > 0) choices[""] = matchedBefore(TidyFilter(other = true, trendFirst = true))
        val used = HashSet<String>()
        val picked = HashMap<String, String>()
        // Genres with the fewest pictures to pick from choose first.
        choices.entries.sortedBy { it.value.size }.forEach { (key, from) ->
            (from.firstOrNull { it !in used } ?: from.firstOrNull())?.let { used += it; picked[key] = it }
        }
        synchronized(folderHeroes) { if (counts === tidyFolderCounts) genrePictures[kind] = picked }
        return picked
    }

    private var bannerJob: Job? = null

    /** The banner's titles: matched, with their logo and description, before each one's turn comes. */
    fun warmBanner(cardIds: List<String>) {
        bannerJob?.cancel()
        bannerJob = viewModelScope.launch {
            for (id in cardIds) {
                val uid = VodHomeIds.uidOf(id) ?: continue
                if (uid in homeDetailed) continue
                val item = homeItemByUid(uid) ?: continue
                if (!homeMatched.containsKey(uid) || !homeHits.containsKey(uid) || foundWithOldList(uid)) enrichOne(item)
                if (homeMatched.containsKey(uid)) fetchDetails(uid)
                updateHomeRows()
            }
        }
    }

    /** The folder last opened: read again when Tidy View finds something new while it's on screen. */
    private var openFolder: String? = null

    /** A Tidy View folder was opened: read the first page of each of its rows now. */
    fun openTidyFolderPage(folderId: String) {
        openFolder = folderId
        val rows = tidyFolderRows(folderId)
        homeFocusRow = rows.firstOrNull()
        rows.forEach { uid -> homeGroups.firstOrNull { it.first.uid == uid }?.first?.let { loadInitialHomeRow(it) } }
    }

    /** A Tidy View row's or folder's name (shown while its titles are read). */
    fun tidyFolderTitle(uid: String): String? = homeGroups.firstOrNull { it.first.uid == uid && TidyIds.isTidy(it.first) }?.second

    /** The sort saved for a row that isn't one of the provider's groups (a Tidy View folder). */
    fun savedSort(uid: String): String? = homeSorts[uid]

    /** Folders that were read and have nothing in them (their See all says so instead of loading). */
    private fun emptyFolders(): Set<String> = homeGroups.asSequence().map { it.first }
        .filter { TidyIds.isFolder(it) && it.uid !in homeRefreshNeeded && homeItems[it.uid].isNullOrEmpty() }
        .map { it.uid }.toSet()

    /** Tidy View on or off (saved for this profile); the page is rebuilt. */
    fun setTidy(on: Boolean) {
        if (on == _home.value.tidy) return
        _home.value = _home.value.copy(tidy = on, tidyKnown = true, rows = emptyList(), collections = emptyList(), loading = true)
        viewModelScope.launch {
            prefs.setVodTidy(on)
            if (homeActive) loadHome()
        }
    }

    // ---- The playlist picker at the top of the page

    /** One playlist in the picker: hidden ones are listed dimmed, with the reason, and can't be picked. */
    data class VodPlaylistChoice(val id: String, val name: String, val detail: String, val hidden: Boolean)

    private val _playlistChoices = MutableStateFlow<List<VodPlaylistChoice>>(emptyList())
    /** Playlists with movies or series; the picker only shows when there are two or more. */
    val playlistChoices: StateFlow<List<VodPlaylistChoice>> = _playlistChoices.asStateFlow()
    private val _pickedPlaylist = MutableStateFlow<String?>(null)
    /** The playlist shown on the page, or null for every playlist. */
    val pickedPlaylist: StateFlow<String?> = _pickedPlaylist.asStateFlow()

    /** The saved pick, while that playlist still has On Demand and this profile shows it. */
    private fun pickedPlaylistOf(user: LiveUserState, cats: List<VodCategory>): String? =
        user.vodPlaylist?.takeIf { id -> id !in user.hiddenPlaylists && cats.any { it.playlistId == id } }

    private fun publishPlaylistChoices(user: LiveUserState, cats: List<VodCategory>, picked: String?) {
        val names = playlistNames.value
        // In the order of your playlists (Settings and Live TV), not the order their groups were saved in.
        val place = names.keys.withIndex().associate { (i, id) -> id to i }
        val byPlaylist = cats.groupBy { it.playlistId }.entries.sortedBy { place[it.key] ?: Int.MAX_VALUE }
        _playlistChoices.value = byPlaylist.map { (id, list) ->
            val movies = list.any { it.kind == VodKind.MOVIE }
            val series = list.any { it.kind == VodKind.SERIES }
            val hidden = id in user.hiddenPlaylists
            VodPlaylistChoice(
                id = id,
                name = names[id]?.takeIf { it.isNotBlank() } ?: str(R.string.iptv_od_playlist),
                detail = str(when {
                    hidden -> R.string.iptv_od_pl_hidden
                    movies && series -> R.string.iptv_od_pl_both
                    movies -> R.string.iptv_od_pl_movies
                    else -> R.string.iptv_od_pl_series
                }),
                hidden = hidden
            )
        }
        _pickedPlaylist.value = picked
    }

    /** Show only [playlistId] on the page (null = every playlist); saved for this profile. */
    fun pickPlaylist(playlistId: String?) {
        if (playlistId == _pickedPlaylist.value) return
        _pickedPlaylist.value = playlistId
        viewModelScope.launch {
            prefs.setVodPlaylist(playlistId)
            if (homeActive) loadHome()
        }
    }

    private fun requestHomeWindow(kind: VodKind, focused: String? = null) {
        if (!homeActive) return
        // Tidy View's folders are only read when one is opened.
        val rows = homeGroups.map { it.first }.filterNot { TidyIds.isFolder(it) }
        vodHomeWindow(rows, kind, focused?.takeIf { f -> rows.any { it.uid == f } }, HOME_PREFETCH_ROWS).forEach { loadInitialHomeRow(it) }
    }

    private fun loadInitialHomeRow(category: VodCategory) {
        val uid = category.uid
        if (uid !in homeRefreshNeeded || (homeReadFailures[uid] ?: 0) >= 2 || homeInitialJobs[uid]?.isActive == true) return
        val generation = homeGeneration
        val revision = repository.version.value
        homeInitialJobs[uid] = viewModelScope.launch {
            try {
                homeReadGate.withPermit {
                    val (sort, seed) = sortOf(uid)
                    val raw = readHomePage(category, HOME_PAGE, 0, sort, seed)
                    val page = dedupe(emptyList(), raw)
                    primePosters(page)
                    if (generation != homeGeneration || revision != repository.version.value) return@withPermit
                    setHomeItems(uid, page)
                    homeRead[uid] = raw.size
                    homeRefreshNeeded.remove(uid)
                    homeReadFailures.remove(uid)
                    if (raw.size < HOME_PAGE) homeEnded += uid else homeEnded -= uid
                    updateHomeRows()
                    enrichHome()
                    // Language filtering can empty a whole category. Continue until the
                    // first screenful is usable rather than leaving later groups unreachable.
                    if (page.isEmpty()) loadNextHomeRow(category.kind)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == homeGeneration) {
                    android.util.Log.w("OnDemand", "Could not read a home row", e)
                    // One retry for transient storage/read failures; reopening the page
                    // starts a fresh attempt. Keep any usable previous rows on screen.
                    val failures = (homeReadFailures[uid] ?: 0) + 1
                    homeReadFailures[uid] = failures
                    if (failures == 1) viewModelScope.launch {
                        kotlinx.coroutines.delay(1_000)
                        if (homeActive && generation == homeGeneration) loadInitialHomeRow(category)
                    }
                    if (failures >= 2) loadNextHomeRow(category.kind)
                    val pending = pendingHomeKinds(_home.value.rows)
                    _home.value = _home.value.copy(loading = _home.value.rows.isEmpty() && pending.isNotEmpty(), pendingKinds = pending)
                }
            } finally { if (homeInitialJobs[uid] === coroutineContext[Job]) homeInitialJobs.remove(uid) }
        }
    }

    private fun loadNextHomeRow(kind: VodKind) {
        homeGroups.asSequence().map { it.first }.filterNot { TidyIds.isFolder(it) }.firstOrNull {
            it.kind == kind && it.uid in homeRefreshNeeded && (homeReadFailures[it.uid] ?: 0) < 2 && homeInitialJobs[it.uid]?.isActive != true
        }?.let { loadInitialHomeRow(it) }
    }

    private fun resetHomePageFocus() {
        homeFocusResetRow = null
        homeFocusState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState()
        homeGridFocusState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState()
        homeFocusJob?.cancel()
        homeFocusedUid = null
        homeLastFocusedUid = null
        _homeFocusEpoch.value++
    }

    /** Stop optional page work as soon as navigation takes the user away. */
    fun stopHome() {
        homeActive = false
        ++homeGeneration
        homeLoadJob?.cancel()
        bannerJob?.cancel()
        homeInitialJobs.values.toList().forEach { it.cancel() }
        homeInitialJobs.clear()
        homeMoreJobs.values.toList().forEach { it.cancel() }
        homeMoreJobs.clear()
        homeEnrichJob?.cancel()
        homeFocusJob?.cancel()
        homeWarmJob?.cancel()
        homeWarmAnchor = null
        homeFocusedUid = null
        retryJob?.cancel()
        viewModelScope.launch { updateHomeRows() }
    }

    /** More titles for one group, as you scroll along it. */
    fun loadMoreHome(uid: String) {
        if (uid in homeRefreshNeeded) return
        if (uid in homeEnded) return
        val (c, _) = homeGroups.firstOrNull { it.first.uid == uid } ?: return
        // One page at a time per group (scrolling asks again and again near the end).
        if (!homeLoadingMore.add(uid)) return
        val generation = homeGeneration
        val revision = repository.version.value
        homeMoreJobs[uid] = viewModelScope.launch {
          try {
            val have = homeItems[uid].orEmpty()
            val (sort, seed) = sortOf(uid)
            // Read on from where the catalog left off (not from how many are shown: titles
            // dropped as duplicates would otherwise be read again, page after page).
            var offset = homeRead[uid] ?: have.size
            // A page where every title was already shown (copies of earlier ones) added nothing,
            // and the row never asked for more again: it stopped there (30 titles out of
            // hundreds). Keep reading until there's something new, or the group has ended.
            var more: List<VodItem>
            var pages = 0
            var ended = uid in homeEnded
            while (true) {
                val raw = readHomePage(c, HOME_PAGE, offset, sort, seed)
                offset += raw.size
                if (raw.size < HOME_PAGE) ended = true
                more = dedupe(have, raw)
                if (more.isNotEmpty() || ended || ++pages >= 40) break
            }
            primePosters(more)
            if (generation != homeGeneration || revision != repository.version.value || sortOf(uid) != (sort to seed)) return@launch
            homeRead[uid] = offset
            if (ended) homeEnded += uid
            appendHomeItems(uid, more)
            updateHomeRows()
            enrichHome()
          } finally {
            homeLoadingMore.remove(uid)
            if (homeMoreJobs[uid] === coroutineContext[Job]) homeMoreJobs.remove(uid)
          }
        }
    }

    private val homeLoadingMore = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** How many catalog rows each group has read so far (its next page starts there). */
    private val homeRead = java.util.concurrent.ConcurrentHashMap<String, Int>()

    // ------------------------------------------------------------------ sorting

    /** The sort picked for each group (saved), as last loaded. */
    @Volatile private var homeSorts: Map<String, String> = emptyMap()

    /**
     * "Merge Duplicates": [more] without titles already in [have] (or earlier in [more]). The
     * catalog merges by TMDB id, or by name and year when there's none, so a copy with a TMDB id
     * and one without stayed apart; sorting A–Z put them side by side. Same name and year, or
     * same TMDB id, counts as the same title here. Play still offers every copy.
     */
    private fun dedupe(have: List<VodItem>, more: List<VodItem>): List<VodItem> {
        if (!settings.value.vodMergeDuplicates) return more
        val tmdbSeen = HashSet<String>()
        // Name -> the years seen with it (0 = no year). A copy without a year matches any year,
        // so "Movie" and "Movie (2019)" are one title.
        val namesSeen = HashMap<String, MutableSet<Int>>()
        fun isDup(i: VodItem): Boolean {
            val t = i.tmdbId?.takeIf { it.isNotBlank() }
            if (t != null && t in tmdbSeen) return true
            val n = OnDemandDatabase.normalize(i.name)
            if (n.isEmpty()) return false
            val years = namesSeen[n] ?: return false
            val y = i.year ?: 0
            // Copies a year apart are the same title (one provider lists the release, another the premiere).
            return y == 0 || 0 in years || y in years || (y - 1) in years || (y + 1) in years
        }
        fun note(i: VodItem) {
            i.tmdbId?.takeIf { it.isNotBlank() }?.let { tmdbSeen += it }
            val n = OnDemandDatabase.normalize(i.name)
            if (n.isNotEmpty()) namesSeen.getOrPut(n) { HashSet() } += (i.year ?: 0)
        }
        have.forEach { note(it) }
        return more.filter { i -> if (isDup(i)) false else { note(i); true } }
    }

    /** A group's sort: the one picked for it, else Default Sort Order from Settings. */
    private fun sortOf(uid: String): Pair<VodSort, Long> =
        VodSort.parse(homeSorts[uid]) ?: VodSort.parse(settings.value.vodDefaultSort) ?: (VodSort.DEFAULT to 1L)

    /** What a group is sorted by right now (for the Sort button). */
    fun currentSort(uid: String): VodSort = sortOf(uid).first

    /** The default sort's name, for "Default (…)" in the sort list. */
    fun defaultSortLabel(): String = str(vodSortLabelResource(VodSort.parse(settings.value.vodDefaultSort)?.first ?: VodSort.DEFAULT))

    /** Text in the app's language. */
    private fun str(@androidx.annotation.StringRes id: Int, vararg args: Any): String =
        appContext.withAppLocale().getString(id, *args)

    /**
     * Sort picked for one group (null = back to the default). Saved for this profile, and the
     * group's row (and its See all) loads again from the top in the new order.
     */
    fun setGroupSort(uid: String, sort: VodSort?) {
        val saved = sort?.let { VodSort.encode(it) }
        homeSorts = if (saved == null) homeSorts - uid else homeSorts + (uid to saved)
        _home.value = _home.value.copy(groups = _home.value.groups.map { if (it.uid == uid) it.copy(sort = saved) else it })
        homeInitialJobs.remove(uid)?.cancel()
        val generation = homeGeneration
        val revision = repository.version.value
        homeInitialJobs[uid] = viewModelScope.launch {
          try {
            prefs.setVodSort(uid, saved)
            val (c, _) = homeGroups.firstOrNull { it.first.uid == uid } ?: return@launch
            val (s, seed) = sortOf(uid)
            val raw = readHomePage(c, HOME_PAGE, 0, s, seed)
            val page = dedupe(emptyList(), raw)
            primePosters(page)
            if (generation != homeGeneration || revision != repository.version.value) return@launch
            homeRefreshNeeded.remove(uid)
            setHomeItems(uid, page)
            homeRead[uid] = raw.size
            if (raw.size < HOME_PAGE) homeEnded += uid else homeEnded -= uid
            updateHomeRows()
            enrichHome()
          } finally { if (homeInitialJobs[uid] === coroutineContext[Job]) homeInitialJobs.remove(uid) }
        }
    }
    private var seeAllJob: kotlinx.coroutines.Job? = null

    /** "See all" on a row: proper posters and names for every title in it, not just the first few. */
    fun enrichSeeAll(uid: String) {
        seeAllJob?.cancel()
        seeAllJob = viewModelScope.launch {
            val list = homeItems[uid].orEmpty()
            enrichAll(list.filter { posters[it.uid] == null } + list.filter { posters[it.uid] != null })
        }
    }

    /**
     * Posters and names for [queue], a few titles at a time (one at a time took half a minute
     * for a row), in order. The page is redrawn a few times a second while they come in.
     */
    private suspend fun enrichAll(queue: List<VodItem>, publish: suspend () -> Unit = ::updateHomeRows) {
        if (refreshPictures(queue)) publish()
        val dirty = java.util.concurrent.atomic.AtomicBoolean(false)
        kotlinx.coroutines.coroutineScope {
            val redraw = launch {
                while (true) {
                    kotlinx.coroutines.delay(400)
                    if (dirty.getAndSet(false)) publish()
                }
            }
            forEachVodWorker(queue, ENRICH_AT_ONCE) { item ->
                if (!homeTried.add(item.uid)) return@forEachVodWorker
                // One title failing doesn't stop the others.
                try {
                    if (enrichOne(item)) {
                        homeTried.remove(item.uid)
                        retryLater.set(true)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // Stopped part-way (the rows were reloaded): not counted as tried, so the
                    // next pass looks it up (it used to be skipped until the app restarted).
                    homeTried.remove(item.uid)
                    throw e
                } catch (e: Exception) { }
                dirty.set(true)
            }
            redraw.cancel()
        }
        if (dirty.get()) publish()
        // Titles whose lookups couldn't run (paused after your addons kept failing): once more
        // after the pause, then the provider's own picture is saved for the rest.
        if (retryLater.getAndSet(false)) scheduleRetry(queue, publish)
        savePictures(queue, publish)
    }

    private val retryLater = java.util.concurrent.atomic.AtomicBoolean(false)
    private var retryJob: Job? = null

    private fun scheduleRetry(queue: List<VodItem>, publish: suspend () -> Unit) {
        if (retryJob?.isActive == true) return
        retryJob = viewModelScope.launch {
            kotlinx.coroutines.delay(RETRY_AFTER_MS)
            enrichAll(queue.filter { it.uid !in homeTried }, publish)
        }
    }

    // ------------------------------------------------------------------ provider pictures

    /** Provider pictures saved on the device, by title (see [VodPictures]). */
    private val icons = com.nuvio.tv.livetv.data.boundedCache<String, String>(HOME_DETAIL_ITEMS)

    private fun rememberedHomeCard(uid: String): com.nuvio.tv.domain.model.MetaPreview? {
        fun inRow(row: String?): com.nuvio.tv.domain.model.MetaPreview? {
            if (row == null) return null
            val at = (homeItems[row] as? VodHomeItems)?.position(uid)?.takeIf { it >= 0 } ?: return null
            val cards = homeRowCache[row]?.row?.items
                ?: _homeScreenRows.value[row.removePrefix("homerow:")]?.items
            return cards?.getOrNull(at)
        }
        inRow(homeFocusRow)?.let { return it }
        inRow(homeItemRows[uid])?.let { return it }
        for (row in homeItems.keys) inRow(row)?.let { return it }
        return null
    }

    /** A quota eviction must not leave a remembered file:// pointing at a missing file. */
    private suspend fun refreshPictures(queue: List<VodItem>): Boolean {
        val candidates = queue.filter { posters[it.uid] == null && !it.icon.isNullOrBlank() }
        val saved = candidates.mapNotNull { it.icon }.distinct().mapNotNull { url ->
            VodPictures.saved(appContext, url)?.let { url to it }
        }.toMap()
        var changed = false
        for (item in candidates) {
            val path = saved[item.icon]
            val previous = if (path == null) icons.remove(item.uid) else icons.put(item.uid, path)
            val card = rememberedHomeCard(item.uid)
            val staleFile = path == null && (card?.poster?.startsWith("file://") == true || card?.rawPosterUrl?.startsWith("file://") == true)
            if (previous != path || staleFile) { discardHomeCard(item.uid); changed = true }
        }
        return changed
    }

    /**
     * The provider's own picture, saved on the device, for titles with nothing better: provider
     * picture servers are slow and often tell apps not to keep a copy, so a card showed it once
     * and went grey when it was drawn again.
     */
    private suspend fun savePictures(queue: List<VodItem>, publish: suspend () -> Unit = ::updateHomeRows) {
        val need = queue.filter { posters[it.uid] == null && homeMatched[it.uid] == null && icons[it.uid] == null && !it.icon.isNullOrBlank() }
        if (need.isEmpty()) return
        val got = java.util.concurrent.atomic.AtomicInteger()
        forEachVodWorker(need, 4) { item ->
            com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
            VodPictures.save(appContext, item.icon!!)?.let {
                icons[item.uid] = it
                discardHomeCard(item.uid)
                got.incrementAndGet()
            }
        }
        if (got.get() > 0) publish()
    }

    fun stopSeeAll() { seeAllJob?.cancel() }

    /** Posters already found in earlier visits (saved on the device): shown straight away. */
    private suspend fun primePosters(items: List<VodItem>, withDetails: Boolean = true) {
        // Matches saved on earlier visits: the card comes back complete (poster, backdrop, logo,
        // details), with no lookup, like a row from your addons.
        val saved = if (withDetails) repository.savedMatches(items.filter { !homeMatched.containsKey(it.uid) || !homeHits.containsKey(it.uid) }) else emptyMap()
        val cachedPosters = repository.cachedPosters(items.filter { !posters.containsKey(it.uid) })
        val list = resolver.addonListKey()
        for (item in items) {
            var changed = false
            val previousPoster = posters[item.uid]
            val previousName = names[item.uid]
            VodHomeIds.rememberReal(item, null)
            val fixed = if (withDetails) matchFixes.fixes.value[com.nuvio.tv.livetv.data.TitleMatchFixes.vodKey(item.uid)] else null
            val previousHit = homeHits[item.uid]
            val needsFixed = fixed != null && (previousHit == null || previousHit.addonBaseUrl != fixed.addonBaseUrl ||
                previousHit.type != fixed.type || previousHit.meta.id != fixed.meta.id)
            ((if (needsFixed) fixed?.let { it to true } else null) ?: saved[item.uid])?.let { (hit, detailed) ->
                homeHits[item.uid] = hit
                homeMatched[item.uid] = hit.meta
                rememberHomeMatch(item.uid, hit.meta.id)
                changed = true
                // Found with another add-on list: shown, but looked up again.
                if (homeMatched.containsKey(item.uid) && homeHits.containsKey(item.uid) && hit.list == list) {
                    homeTried += item.uid
                    if (detailed) homeDetailed += item.uid
                }
                hit.meta.name.takeIf { it.isNotBlank() }?.let { names[item.uid] = it }
                (hit.meta.rawPosterUrl ?: hit.meta.poster)?.let { posters[item.uid] = it }
                VodHomeIds.rememberReal(item, hit.meta.id)
            }
            if (posters[item.uid] == null) {
                cachedPosters[item.uid]?.takeIf { it.isNotBlank() }?.let { posters[item.uid] = it; changed = true }
            }
            if (previousPoster != posters[item.uid] || previousName != names[item.uid]) discardHomeCard(item.uid)
            else if (changed) markHomeChanged(item.uid)
        }
        refreshPictures(items)
    }

    /** The rows rebuilt off the main thread, then shown. */
    private suspend fun updateHomeRows() {
        val request = homePublishVersion.incrementAndGet()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { trimHomeWorkingSet() }
        val discarded = discardedHomeShells.toSet()
        val rows = buildHomeRows()
        if (request != homePublishVersion.get()) return
        val pending = pendingHomeKinds(rows)
        _home.value = _home.value.copy(rows = rows, loading = rows.isEmpty() && pending.isNotEmpty(), pendingKinds = pending, emptyFolders = emptyFolders())
        homeFocusResetRow?.takeIf { it !in homeRefreshNeeded }?.let { resetRow ->
            val kind = homeGroups.firstOrNull { it.first.uid == resetRow }?.first?.kind
            val type = if (kind == VodKind.SERIES) com.nuvio.tv.domain.model.ContentType.SERIES else com.nuvio.tv.domain.model.ContentType.MOVIE
            val first = rows.firstOrNull { it.type == type }
            // An empty replacement may expose the next old row. Wait for that
            // first usable row too, rather than restoring into its stale prefix.
            if (first?.catalogId !in homeRefreshNeeded) resetHomePageFocus()
        }
        if (homeRowSpecs.isNotEmpty()) publishHomeScreenRows(trim = false)
        discardedHomeShells.removeAll(discarded)
    }
    private val homePublishVersion = java.util.concurrent.atomic.AtomicLong()

    private fun pendingHomeKinds(rows: List<com.nuvio.tv.domain.model.CatalogRow>): Set<VodKind> =
        homeGroups.asSequence().map { it.first }
            .filter { !TidyIds.isFolder(it) && it.uid in homeRefreshNeeded && (homeReadFailures[it.uid] ?: 0) < 2 }
            .map { it.kind }.filter { kind ->
                val type = if (kind == VodKind.MOVIE) com.nuvio.tv.domain.model.ContentType.MOVIE else com.nuvio.tv.domain.model.ContentType.SERIES
                rows.none { it.type == type }
            }.toSet()

    // ============================================== On Demand rows on Nuvio's home screen

    /** One On Demand row added to Home: what it shows (see HomeLiveRow.source) and how many titles. */
    data class HomeScreenRowSpec(val rowId: String, val source: String, val limit: Int, val name: String, val wide: Boolean = false) {
        internal val isContinue get() = source == HomeLiveRow.VOD_CONTINUE
        internal val isTidy get() = TidyHomeRows.isTidy(source)
        /** A row of genre or director tiles, not of titles. */
        internal val isTiles get() = TidyHomeRows.isTiles(source)
    }
    private data class HomeContinueUpdate(
        val pages: Map<HomeScreenRowSpec, List<VodItem>>,
        val targets: Map<String, WatchProgress>
    )

    @Volatile private var homeRowSpecs: List<HomeScreenRowSpec> = emptyList()
    @Volatile private var homeScreenRowsActive = false
    @Volatile private var homeRowsGeneration = 0
    private val homeRowsPending = LinkedHashSet<String>()
    private val homeRowMoreJobs = HashMap<String, Job>()
    private val homeRowKinds = ConcurrentHashMap<String, VodKind>()
    private var homeRowsJob: Job? = null
    private var homeContinueJob: Job? = null
    private val homeScreenPublishMutex = Mutex()
    private val _homeScreenRows = MutableStateFlow<Map<String, com.nuvio.tv.domain.model.CatalogRow>>(emptyMap())
    private var homeScreenPosterPattern: String? = null

    /** Home's On Demand rows as Nuvio catalog rows, by row id (a row with no titles is left out). */
    val homeScreenRows: StateFlow<Map<String, com.nuvio.tv.domain.model.CatalogRow>> = _homeScreenRows

    private val _homeScreenTiles = MutableStateFlow<Map<String, com.nuvio.tv.domain.model.Collection>>(emptyMap())
    /** Home's Genres and Directors rows as Nuvio collections, by row id (left out while there's nothing in them). */
    val homeScreenTiles: StateFlow<Map<String, com.nuvio.tv.domain.model.Collection>> = _homeScreenTiles.asStateFlow()

    /** The catalog's version: changes when a playlist's movies and series are read again. */
    val catalogVersion: StateFlow<Int> = repository.version

    private fun homeRowKey(rowId: String) = "homerow:$rowId"

    private fun homeScreenStampCurrent(stamp: HomeReadStamp) =
        stamp.rows == homeRowsGeneration && stamp.catalog == repository.version.value

    /**
     * Loads Home's On Demand rows: each one's first titles (a group, or the newest movies or
     * series), with posters found the same way as on the On Demand page. Hidden and locked
     * groups show nothing (their row is left off Home).
     */
    fun loadHomeScreenRows(specs: List<HomeScreenRowSpec>) {
        homeRowSpecs = specs
        homeRowsPending.clear()
        homeRowsPending.addAll(specs.filterNot { it.isContinue }.map { it.rowId })
        readHomeScreenRows(specs)
        watchHomeContinueRows()
    }

    private fun readHomeScreenRows(specs: List<HomeScreenRowSpec>) {
        homeRowsJob?.cancel()
        homeRowMoreJobs.values.toList().forEach { it.cancel() }
        homeRowMoreJobs.clear()
        homeScreenRowsActive = true
        val generation = ++homeRowsGeneration
        val revision = repository.version.value
        homeRowsJob = viewModelScope.launch {
            checkAddonList()
            val user = prefs.userState.first()
            val s = prefs.settings.first()
            val cats = repository.categories(VodKind.MOVIE) + repository.categories(VodKind.SERIES)
            val excluded = user.vodHiddenCategories + cats.filter { c ->
                c.playlistId in user.hiddenPlaylists ||
                ParentalControls.isLocked("vod:${c.uid}", c.name, s, user.lockedGroups)
            }.map { it.uid }
            val merge = s.vodMergeDuplicates
            val tidyVisible = if (specs.none { it.isTidy }) emptyList() else {
                // Every playlist, like Home's other rows: the one picked on the On Demand page is for that page.
                cats.filter { c -> !user.hidesVodCategory(c.uid) && c.uid !in excluded }
                    .also { prepareTidy(user, s, cats, it, picked = null) }
            }
            homeSorts = user.vodSorts
            homeItems.keys.filter { it.startsWith("homerow:") && specs.none { sp -> homeRowKey(sp.rowId) == it } }
                .forEach { homeItems.remove(it) }
            val rowIds = specs.mapTo(HashSet()) { it.rowId }
            homeRowRead.keys.retainAll(rowIds)
            homeRowCatalog.keys.retainAll(rowIds)
            homeRowEnded.retainAll(rowIds)
            homeRowVersions.keys.filter { it.startsWith("homerow:") && it.removePrefix("homerow:") !in rowIds }
                .forEach { homeRowVersions.remove(it) }
            for (spec in specs) {
                if (spec.isTiles || spec.rowId !in homeRowsPending) continue
                // A row set to show all its titles reads a page now and more as you scroll along it.
                val size = if (spec.limit == 0) HOME_PAGE else spec.limit
                val (kind, raw) = readHomeRow(spec, 0, size, user, s, cats, excluded, merge)
                val page = dedupe(emptyList(), withoutRemovedFromHome(raw, user))
                // Tidy View looked again and this row starts the same: it stays as it is, with what was already scrolled in.
                val have = homeItems[homeRowKey(spec.rowId)].orEmpty()
                if (spec.isTidy && homeRowCatalog[spec.rowId] == revision && page.isNotEmpty() && have.size >= page.size &&
                    page.indices.all { have[it].uid == page[it].uid }) {
                    homeRowsPending.remove(spec.rowId)
                    continue
                }
                primePosters(page, withDetails = homeRowKey(spec.rowId) in homeWorkingRowKeys())
                if (generation != homeRowsGeneration || revision != repository.version.value) return@launch
                setHomeItems(homeRowKey(spec.rowId), page)
                homeRowCatalog[spec.rowId] = revision
                homeRowRead[spec.rowId] = raw.size
                if (spec.limit != 0 || raw.size < size) homeRowEnded += spec.rowId
                else homeRowEnded -= spec.rowId
                if (kind != null) homeRowKinds[spec.rowId] = kind else homeRowKinds.remove(spec.rowId)
                homeRowsPending.remove(spec.rowId)
            }
            publishHomeScreenRows()
            readHomeScreenTiles(specs.filter { it.isTiles }, tidyVisible)
            if (generation != homeRowsGeneration || revision != repository.version.value) return@launch
            // Posters and names from your addons, the titles still showing the provider's picture first.
            val queue = homeWorkingItems()
            if (queue.any { !homeMatched.containsKey(it.uid) || !homeHits.containsKey(it.uid) }) {
                primePosters(queue)
                publishHomeScreenRows()
            }
            enrichAll(queue.filter { posters[it.uid] == null } + queue.filter { posters[it.uid] != null })
            warmHomeScreenRowDetails(specs.filterNot { it.isContinue })
        }
    }

    /** Home's Genres and Directors rows: Tidy View's own collections, under the row's name. Never the Adult tile. */
    private suspend fun readHomeScreenTiles(specs: List<HomeScreenRowSpec>, visible: List<VodCategory>) {
        val ids = specs.mapTo(HashSet()) { it.rowId }
        if (specs.any { it.rowId in homeRowsPending }) {
            val built = tidyTry {
                buildTidy(visible, lists = false, genres = specs.any { it.source == TidyHomeRows.GENRES },
                    directors = specs.any { it.source == TidyHomeRows.DIRECTORS }, adult = false, firstWaitMs = 0L)
            } ?: return
            _homeScreenTiles.value = specs.mapNotNull { spec ->
                val from = built.collections.firstOrNull { it.id == if (spec.source == TidyHomeRows.GENRES) TidyIds.GENRES else TidyIds.DIRECTORS }
                // (The first-time "Sorting" and "Finding" cards open nothing: the row waits until there are tiles.)
                val folders = from?.folders?.filter { canHideTidyFolder(it.id) }.orEmpty()
                if (from == null || folders.isEmpty()) null
                else spec.rowId to from.copy(id = HomeLiveRow.KEY_PREFIX + spec.rowId, title = spec.name, folders = folders)
            }.toMap()
            homeRowsPending.removeAll(ids)
        } else if (_homeScreenTiles.value.keys.any { it !in ids }) {
            _homeScreenTiles.value = _homeScreenTiles.value.filterKeys { it in ids }
        }
    }

    /** Progress changes replace Continue rows without restarting catalog reads or pagination. */
    private fun watchHomeContinueRows() {
        homeContinueJob?.cancel()
        val specs = homeRowSpecs.filter { it.isContinue }
        if (specs.isEmpty()) return
        val stamp = homeReadStamp()
        homeContinueJob = viewModelScope.launch {
            // Artwork belongs to this Home visit, not to each playback position.
            val visit = this
            var artwork: Job? = null
            var publishedIds: List<List<String>>? = null
            watchProgressRepository.allProgress
                .map { progress -> progress.filter { VodHomeIds.uidOf(it.contentId) != null } }
                .distinctUntilChanged()
                .collectLatest { progress ->
                    val user = prefs.userState.first()
                    val settings = prefs.settings.first()
                    val limit = specs.maxOf { if (it.limit == 0) CONTINUE_ALL else it.limit }
                    val started = continueWatching(progress, user, settings, limit)
                    val items = started.map { (item, _) -> item }
                    val pages = specs.associateWith { spec ->
                        dedupe(emptyList(), items.take(if (spec.limit == 0) CONTINUE_ALL else spec.limit))
                    }
                    if (!homeScreenStampCurrent(stamp)) return@collectLatest
                    val targets = started.associate { (item, at) -> item.uid to at }
                    val ids = pages.values.map { page -> page.map { it.uid } }
                    if (publishedIds == ids) {
                        // Cards are unchanged, but the episode or resume time may be new.
                        continueAt = targets
                        return@collectLatest
                    }
                    val workingRows = homeWorkingRowKeys()
                    for ((spec, page) in pages) {
                        primePosters(page, withDetails = homeRowKey(spec.rowId) in workingRows)
                    }
                    val update = HomeContinueUpdate(pages, targets)
                    publishHomeScreenRows(trim = false, affectedUids = targets.keys, continueUpdate = update, stamp = stamp)
                    if (!homeScreenStampCurrent(stamp)) return@collectLatest
                    publishedIds = ids
                    artwork?.cancel()
                    artwork = visit.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { trimHomeWorkingSet() }
                        val queue = homeWorkingItems().filter { it.uid in targets }
                        val publish = suspend {
                            publishHomeScreenRows(affectedUids = targets.keys, stamp = stamp)
                        }
                        enrichAll(queue.filter { posters[it.uid] == null } + queue.filter { posters[it.uid] != null }, publish)
                        warmHomeScreenRowDetails(specs, publish)
                    }
                }
        }
    }

    /** Warm backdrop and logo for the first titles so Home can show them as focus moves. */
    private suspend fun warmHomeScreenRowDetails(
        specs: List<HomeScreenRowSpec>, publish: suspend () -> Unit = { publishHomeScreenRows() }
    ) {
        var detailed = 0
        for (spec in specs) {
            for (item in homeItems[homeRowKey(spec.rowId)].orEmpty().take(HOME_ROW_DETAILS)) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (!homeHits.containsKey(item.uid) || item.uid in homeDetailed) continue
                com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                fetchDetails(item.uid)
                if (++detailed % 4 == 0) publish()
            }
        }
        if (detailed > 0) publish()
    }

    /** Release optional Home detail ownership while its navigation entry is retained. */
    fun stopHomeScreenRows() {
        homeScreenRowsActive = false
        ++homeRowsGeneration
        homeRowsJob?.cancel()
        homeContinueJob?.cancel()
        homeRowMoreJobs.values.toList().forEach { it.cancel() }
        homeRowMoreJobs.clear()
        homeFocusJob?.cancel()
        homeWarmJob?.cancel()
        retryJob?.cancel()
        homeWarmAnchor = null
        homeFocusedUid = null
        viewModelScope.launch { publishHomeScreenRows() }
    }

    fun resumeHomeScreenRows() {
        homeScreenRowsActive = true
        homeFocusedUid = homeLastFocusedUid?.takeIf { homeItemByUid(it) != null }
        homeWarmAnchor = null
        if (homeRowsPending.isNotEmpty()) readHomeScreenRows(homeRowSpecs) else warmHomeWorkingSet()
        watchHomeContinueRows()
    }

    /** One page of a Home catalog row: a group or the newest movies or series. */
    private suspend fun readHomeRow(
        spec: HomeScreenRowSpec, offset: Int, size: Int,
        user: LiveUserState, s: LiveTvSettings, cats: List<VodCategory>, excluded: Set<String>, merge: Boolean
    ): Pair<VodKind?, List<VodItem>> {
        TidyHomeRows.category(spec.source)?.let { c ->
            // A genre or director hidden in Tidy View is hidden here too.
            if (TidyIds.folderIdOf(c)?.let { it in tidyHidden } == true) return null to emptyList()
            val (sort, seed) = sortOf(c.uid)
            return c.kind to (tidyTry { readHomePage(c, size, offset, sort, seed) } ?: emptyList())
        }
        val recentKind = when (spec.source) {
            "recent:movie" -> VodKind.MOVIE
            "recent:series" -> VodKind.SERIES
            else -> null
        }
        return if (recentKind != null) {
            recentKind to repository.items(recentKind, null, excluded, true, size, offset, VodSort.DEFAULT, merge = merge)
        } else {
            val uid = spec.source.removePrefix("group:")
            val c = cats.firstOrNull { it.uid == uid }
            if (c == null || c.uid in excluded) null to emptyList()
            else {
                val (sort, seed) = VodSort.parse(user.vodSorts[c.uid]) ?: VodSort.parse(s.vodDefaultSort) ?: (VodSort.DEFAULT to 1L)
                c.kind to repository.items(c.kind, c, emptySet(), false, size, offset, sort, merge = merge, seed = seed)
            }
        }
    }

    /** How far each Home row has read, which rows have no more, and which are loading more. */
    private val homeRowRead = ConcurrentHashMap<String, Int>()
    /** The catalog version each Home row's titles were read from. */
    private val homeRowCatalog = ConcurrentHashMap<String, Int>()
    private val homeRowEnded = ConcurrentHashMap.newKeySet<String>()
    private val homeRowLoading = ConcurrentHashMap.newKeySet<String>()

    /**
     * More titles for a Home row set to show all of them, as you scroll along it (like your
     * addons' rows): the next page, read on from where the last one ended.
     */
    fun loadMoreHomeScreenRow(catalogId: String) {
        val rowId = catalogId.removePrefix("home:")
        val spec = homeRowSpecs.firstOrNull { it.rowId == rowId } ?: return
        if (spec.isContinue || spec.limit != 0 || rowId in homeRowEnded || !homeRowLoading.add(rowId)) return
        val generation = homeRowsGeneration
        val revision = repository.version.value
        homeRowMoreJobs[rowId] = viewModelScope.launch {
            try {
                val user = prefs.userState.first()
                val s = prefs.settings.first()
                val cats = repository.categories(VodKind.MOVIE) + repository.categories(VodKind.SERIES)
                val excluded = user.vodHiddenCategories + cats.filter { c ->
                    c.playlistId in user.hiddenPlaylists ||
                        ParentalControls.isLocked("vod:${c.uid}", c.name, s, user.lockedGroups)
                }.map { it.uid }
                val key = homeRowKey(rowId)
                val have = homeItems[key].orEmpty()
                var offset = homeRowRead[rowId] ?: have.size
                var more: List<VodItem>
                var pages = 0
                var ended = rowId in homeRowEnded
                // A page of copies of titles already shown adds nothing: keep reading until
                // there's something new or the row has ended.
                while (true) {
                    val (_, raw) = readHomeRow(spec, offset, HOME_PAGE, user, s, cats, excluded, s.vodMergeDuplicates)
                    offset += raw.size
                    if (raw.size < HOME_PAGE) ended = true
                    more = dedupe(have, withoutRemovedFromHome(raw, user))
                    if (more.isNotEmpty() || ended || ++pages >= 20) break
                }
                primePosters(more)
                if (generation != homeRowsGeneration || revision != repository.version.value) return@launch
                homeRowRead[rowId] = offset
                if (ended) homeRowEnded += rowId
                appendHomeItems(key, more)
                publishHomeScreenRows()
                enrichAll(more)
            } finally {
                homeRowLoading.remove(rowId)
                if (homeRowMoreJobs[rowId] === coroutineContext[Job]) homeRowMoreJobs.remove(rowId)
            }
        }
    }

    private suspend fun publishHomeScreenRows(
        trim: Boolean = true,
        affectedUids: Set<String>? = null,
        continueUpdate: HomeContinueUpdate? = null,
        stamp: HomeReadStamp? = null
    ) = homeScreenPublishMutex.withLock {
        if (stamp != null && !homeScreenStampCurrent(stamp)) return@withLock
        if (trim) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { trimHomeWorkingSet() }
        val configuredSpecs = homeRowSpecs
        val specs = if (affectedUids == null) configuredSpecs else configuredSpecs.filter { spec ->
            spec in continueUpdate?.pages.orEmpty() ||
                (homeItems[homeRowKey(spec.rowId)] as? VodHomeItems)?.let { row ->
                    affectedUids.any(row::containsUid)
                } == true
        }
        val refreshedShells = affectedUids?.filter { it in discardedHomeShells }.orEmpty()
        val previous = _homeScreenRows.value
        val reuseShell = homeScreenPosterPattern == posterPattern
        val rows = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            specs.mapNotNull { spec ->
                val replacement = continueUpdate?.pages?.get(spec)
                val items = replacement ?: homeItems[homeRowKey(spec.rowId)].orEmpty()
                val kind = replacement?.firstOrNull()?.kind ?: homeRowKinds[spec.rowId]
                if (items.isEmpty() || kind == null) return@mapNotNull null
                spec.rowId to VodHomeIds.row(
                    uid = "home:${spec.rowId}",
                    name = spec.name,
                    kind = kind,
                    items = items.mapIndexed { i, item ->
                        homeCard(item, posterPattern, spec.wide, if (reuseShell) previous[spec.rowId]?.items?.getOrNull(i) else null)
                            .let { if (spec.isContinue) it.copy(id = VodHomeIds.continueMetaId(item.uid)) else it }
                    },
                    hasMore = !spec.isContinue && spec.limit == 0 && spec.rowId !in homeRowEnded,
                    page = (items.size + HOME_PAGE - 1) / HOME_PAGE,
                    addonName = str(R.string.iptv_settings_on_demand)
                ).let { it.copy(supportsSkip = it.hasMore) }
            }.toMap()
        }
        // Keep the old cards and their resume targets together while the replacement renders.
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (stamp != null && !homeScreenStampCurrent(stamp)) return@withLock
        if (continueUpdate != null) {
            for ((spec, page) in continueUpdate.pages) {
                setHomeItems(homeRowKey(spec.rowId), page)
                homeRowKinds[spec.rowId] = page.firstOrNull()?.kind ?: VodKind.MOVIE
            }
            continueAt = continueUpdate.targets
        }
        if (affectedUids != null) {
            val patched = previous - specs.map { it.rowId }.toSet() + rows
            _homeScreenRows.value = buildMap {
                for (spec in configuredSpecs) {
                    patched[spec.rowId]?.let { put(spec.rowId, it) }
                }
            }
            discardedHomeShells.removeAll(refreshedShells)
        } else {
            if (specs.none { it.isContinue }) continueAt = emptyMap()
            _homeScreenRows.value = rows
            homeScreenPosterPattern = posterPattern
        }
    }

    private fun homeCard(item: VodItem, pattern: String, wide: Boolean, previous: com.nuvio.tv.domain.model.MetaPreview?): com.nuvio.tv.domain.model.MetaPreview {
        val matched = homeMatched[item.uid]
        if (matched == null && item.uid !in discardedHomeShells && previous != null && VodHomeIds.uidOf(previous.id) == item.uid) {
            return homeCardShell(previous)
        }
        return VodHomeIds.toMeta(item, matched, posters[item.uid] ?: icons[item.uid],
            names[item.uid] ?: OnDemandDatabase.displayTitle(item.name), pattern, wide)
    }

    /**
     * The page's rows, worked out off the main thread: cleaning up thousands of provider titles
     * (tags like "EN -", "4K") on the main thread froze slower devices (Fire TV Stick 4K) long
     * enough for Android to close the app.
     */
    private suspend fun buildHomeRows(): List<com.nuvio.tv.domain.model.CatalogRow> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { buildHomeRowsNow() }

    /**
     * Copies that are the same title but weren't caught by name or TMDB id (one playlist names it
     * differently, or sends no TMDB id): once both are matched to the same title in Nuvio, only the
     * first shows. Play asks which copy to use (see [VodTwins]).
     */
    private fun mergeMatched(items: List<VodItem>): List<VodItem> {
        if (!settings.value.vodMergeDuplicates || items.size < 2) return items
        val first = HashMap<String, String>()
        var dropped = false
        val out = items.filter { item ->
            val id = homeMatched[item.uid]?.id?.takeIf { it.isNotBlank() } ?: return@filter true
            val kept = first.putIfAbsent(id, item.uid) ?: return@filter true
            VodTwins.note(kept, item.uid)
            dropped = true
            false
        }
        return if (dropped) out else items
    }

    private fun buildHomeRowsNow(): List<com.nuvio.tv.domain.model.CatalogRow> = homeGroups.mapNotNull { (c, name) ->
        val stored = homeItems[c.uid].orEmpty()
        if (stored.isEmpty()) return@mapNotNull null
        val items = stored
        val stamp = homeRowVersions[c.uid] ?: 0L
        val pattern = posterPattern
        val hasMore = c.uid !in homeEnded
        val cached = homeRowCache[c.uid]
        if (cached != null && cached.items === stored && cached.metadataVersion == stamp &&
            cached.pattern == pattern && cached.hasMore == hasMore) {
            if (cached.name == name) return@mapNotNull cached.row
            // A label edit retains the cards, focus keys and metadata already on screen.
            val renamed = cached.row.copy(catalogName = name)
            homeRowCache[c.uid] = cached.copy(name = name, row = renamed)
            return@mapNotNull renamed
        }
        val shown = mergeMatched(items)
        val previous = if (cached?.pattern == pattern) cached.row.items.associateBy { VodHomeIds.uidOf(it.id) } else emptyMap()
        val row = VodHomeIds.row(
            uid = c.uid,
            name = name,
            kind = c.kind,
            items = shown.map { item -> homeCard(item, pattern, false, previous[item.uid]) },
            hasMore = hasMore,
            page = (items.size + HOME_PAGE - 1) / HOME_PAGE,
            addonName = str(R.string.iptv_settings_on_demand)
        )
        homeRowCache[c.uid] = CachedHomeRow(stored, stamp, name, pattern, hasMore, row)
        row
    }

    /**
     * Fills in posters, backdrops, logos and details from your addons, a few rows at a time in
     * the background (what's on screen first), so the hero and cards look like Nuvio's own.
     */
    private fun enrichHome() {
        if (!homeActive) return
        homeEnrichJob?.cancel()
        retryJob?.cancel()
        homeEnrichJob = viewModelScope.launch {
            // What's on screen first (the first titles of the first rows), and titles still
            // showing the provider's picture before ones that already have a saved poster.
            val focused = homeGroups.firstOrNull { it.first.uid == homeFocusRow }?.first
            val kind = focused?.kind ?: OnDemandHomeTab.last
            val window = vodHomeWindow(homeGroups.map { it.first }, kind, homeFocusRow, HOME_PREFETCH_ROWS)
            val queue = window.withIndex().flatMap { (row, g) ->
                homeItems[g.uid].orEmpty().take(ENRICH_PER_ROW).withIndex().map { (i, item) -> Triple(row, i, item) }
            }.sortedBy { (row, i, item) ->
                (if (posters[item.uid] != null) 2 else if (row < 4 && i < 8) 0 else 1)
            }.map { it.third }
            primePosters(queue)
            enrichAll(queue)
            // Full details (clear logos) for the first few titles of the first rows.
            var detailed = 0
            for (c in window.take(3)) {
                for (item in homeItems[c.uid].orEmpty().take(6)) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (!homeHits.containsKey(item.uid) || item.uid in homeDetailed) continue
                    fetchDetails(item.uid)
                    detailed++
                }
            }
            if (detailed > 0) updateHomeRows()
        }
    }

    /** Titles whose full details (clear logo etc.) were already fetched. */
    private val homeDetailed = VodHomeSet(HOME_DETAIL_ITEMS)
    /** Each match's addon and type, to fetch its full details. */
    private val homeHits: VodHomeCache<com.nuvio.tv.livetv.data.LiveTvPosterResolver.Hit> = VodHomeCache(HOME_DETAIL_ITEMS, HOME_DETAIL_CHARS,
        weight = { homeMetaChars(it.meta) }, pinned = { homeFocusedUid }, removed = { uid -> homeMatched.remove(uid) }, lock = homeCacheLock)

    /**
     * The title's full details from your addons, the way Home gets them for its hero: search
     * results only sometimes include the clear logo (and backdrop, description, rating), the
     * full details almost always do.
     */
    private suspend fun fetchDetails(uid: String) {
        val hit = homeHits[uid] ?: return
        if (!homeDetailed.add(uid)) return
        try {
        // Found on TMDB itself: its details came with it.
        if (hit.addonBaseUrl == VodMatchJson.TMDB_SOURCE) return
        val full = runCatching {
            kotlinx.coroutines.withTimeoutOrNull(5_000) {
                // The addon the match came from (one request, not one per addon).
                metaRepository.getMeta(addonBaseUrl = hit.addonBaseUrl, type = hit.type, id = hit.meta.id)
                    .first { it !is com.nuvio.tv.core.network.NetworkResult.Loading }
            }
        }.rethrowCancel().getOrNull()
        val meta = (full as? com.nuvio.tv.core.network.NetworkResult.Success<*>)?.data as? com.nuvio.tv.domain.model.Meta
        if (meta == null) { homeDetailed.remove(uid); return }
        val base = homeMatched[uid] ?: hit.meta
        val enriched = base.copy(
            logo = meta.logo?.takeIf { it.isNotBlank() } ?: base.logo,
            background = meta.background?.takeIf { it.isNotBlank() } ?: base.background,
            description = meta.description?.takeIf { it.isNotBlank() } ?: base.description,
            releaseInfo = meta.releaseInfo?.takeIf { it.isNotBlank() } ?: base.releaseInfo,
            imdbRating = meta.imdbRating ?: base.imdbRating,
            genres = meta.genres.takeIf { it.isNotEmpty() } ?: base.genres,
            trailerYtIds = meta.trailerYtIds.takeIf { it.isNotEmpty() } ?: base.trailerYtIds
        )
        homeMatched[uid] = enriched
        markHomeChanged(uid)
        // Saved complete, so the card comes back with its backdrop and logo straight away.
        homeItemByUid(uid)?.let { item -> repository.saveMatch(item, VodMatchJson.encode(hit.copy(meta = enriched)), true) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            homeDetailed.remove(uid)
            throw e
        }
    }

    private fun homeItemByUid(uid: String): VodItem? {
        ensureFullItemRevision()
        fun inRow(row: String?): VodItem? = row?.let { (homeItems[it] as? VodHomeItems)?.find(uid) }
        inRow(homeFocusRow)?.let { return it }
        inRow(homeItemRows[uid])?.let { return it }
        for ((row, items) in homeItems) {
            val found = (items as? VodHomeItems)?.find(uid)
            if (found != null) { homeItemRows[uid] = row; return found }
        }
        return null
    }

    /** Looks a title up; true when lookups couldn't run just now and it should be tried again later. */
    private suspend fun enrichOne(item: VodItem, urgent: Boolean = false): Boolean {
        // Poster and title lookups (addon searches) wait while Nuvio's player is open.
        if (!urgent) com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
        // The provider's TMDB id picks out the right title among same-named ones (see posterFor).
        val fixed = repository.posterFix(item) != null || pinned(item) != null
        val imdb = if (fixed) null else kotlinx.coroutines.withTimeoutOrNull(4_000) { runCatching { imdbFor(item) }.getOrNull() }
        val found = runCatching { matchAny(item, urgent = urgent, imdb = imdb) }.rethrowCancel().getOrNull()
        if (!fixed && (found == null || wrongTitle(found, imdb))) {
            // Not in your addons (or only another title by that name): the title on TMDB, by the
            // provider's TMDB id or by name and year (poster, backdrop and details in one request).
            val t = tmdbMatch(item)
            if (t != null) { useMatch(item, t, detailed = true); return false }
            // Lookups paused or your addons not answering: tried again later (a title that came
            // up during a pause used to keep the provider's picture until the app restarted).
            if (found == null) {
                val answered = matchAnswered(item, imdb)
                // Nothing better with today's add-ons: what it had stays, and isn't looked up again.
                if (answered) homeHits[item.uid]?.takeIf { it.list != resolver.listNow }?.let { old ->
                    val kept = old.copy(list = resolver.listNow)
                    homeHits[item.uid] = kept
                    repository.saveMatch(item, VodMatchJson.encode(kept), item.uid in homeDetailed)
                }
                return !answered
            }
        }
        useMatch(item, found ?: return false, detailed = false)
        return false
    }

    /** A title's match: on its card now, and saved for next time (see [VodMatchJson]). */
    private suspend fun useMatch(item: VodItem, hit: LiveTvPosterResolver.Hit, detailed: Boolean) {
        homeHits[item.uid] = hit
        homeMatched[item.uid] = hit.meta
        if (detailed && homeMatched.containsKey(item.uid) && homeHits.containsKey(item.uid)) homeDetailed += item.uid
        // The title's own poster (your poster provider's is made from it when the card is drawn).
        (hit.meta.rawPosterUrl ?: hit.meta.poster)?.let { posters[item.uid] = it; repository.cachePoster(item, it, hit.meta.name) }
        hit.meta.name.takeIf { it.isNotBlank() }?.let { names[item.uid] = it }
        markHomeChanged(item.uid)
        hit.meta.genres.takeIf { it.isNotEmpty() && hit.addonBaseUrl != VodMatchJson.TMDB_SOURCE }?.let { repository.fillGenres(item, it) }
        noteMatch(item, hit, detailed)
    }

    /** Saves a match (and the title's real id, for Home's trailers and details). */
    private suspend fun noteMatch(item: VodItem, hit: LiveTvPosterResolver.Hit, detailed: Boolean) {
        VodHomeIds.rememberReal(item, hit.meta.id)
        rememberHomeMatch(item.uid, hit.meta.id)
        repository.saveMatch(item, VodMatchJson.encode(hit), detailed)
    }

    private var homeFocusJob: Job? = null
    @Volatile private var homeFocusedUid: String? = null
    @Volatile private var homeLastFocusedUid: String? = null

    /** Cached details stay immediate; network work follows settled remote focus. */
    fun focusHome(metaId: String, rowHint: String? = null) {
        val uid = VodHomeIds.uidOf(metaId) ?: return
        uid.split(':').getOrNull(1)?.let { focusedPlaylist.value = it }
        if (rowHint != null) focusHomeRow(rowHint)
        val item = homeItemByUid(uid) ?: return
        val row = rowHint ?: homeFocusRow?.takeIf { (homeItems[it] as? VodHomeItems)?.containsUid(uid) == true }
            ?: homeItemRows[uid] ?: "${item.kind.key}:${item.playlistId}:${item.categoryId}"
        homeItemRows[uid] = row
        if (homeFocusRow != row) focusHomeRow(row)
        if (homeFocusedUid == uid && homeFocusJob?.isActive == true) return
        homeFocusJob?.cancel()
        homeFocusedUid = uid
        homeLastFocusedUid = uid
        val detailsDropped = homeMatched.rebalance()
        val hitsDropped = homeHits.rebalance()
        homeFullItems.rebalance()
        if (detailsDropped || hitsDropped) viewModelScope.launch { updateHomeRows() }
        val at = (homeItems[row] as? VodHomeItems)?.position(uid) ?: 0
        val warmAnchor = "$row:${at.coerceAtLeast(0) / HOME_PAGE}"
        if (homeWarmAnchor != warmAnchor) {
            homeWarmAnchor = warmAnchor
            warmHomeWorkingSet()
        }
        homeFocusJob = viewModelScope.launch {
          try {
            if (uid !in homeDetailed) kotlinx.coroutines.delay(180)
            primePosters(listOf(item))
            if (refreshPictures(listOf(item))) updateHomeRows()
            if (uid in homeDetailed) return@launch
            homeTried += uid
            if (!homeMatched.containsKey(uid) || !homeHits.containsKey(uid) || foundWithOldList(uid)) enrichOne(item, urgent = true)
            if (!homeMatched.containsKey(uid)) {
                savePictures(listOf(item))
                return@launch
            }
            updateHomeRows()
            // Then the full details (clear logo…) for the hero.
            fetchDetails(uid)
            updateHomeRows()
          } catch (e: kotlinx.coroutines.CancellationException) {
            if (uid !in homeDetailed) homeTried.remove(uid)
            throw e
          }
        }
    }

    /** The matching title in your addons behind a card (its real id: trailers, like on Home). */
    fun matchedMeta(metaId: String): com.nuvio.tv.domain.model.MetaPreview? =
        VodHomeIds.uidOf(metaId)?.let { homeMatched[it] }

    // ------------------------------------------------------------ watched marks and the options menu

    /** Nuvio's watched movies and fully watched series, for the watched mark on cards (as on Home). */
    val watched: StateFlow<Pair<Set<String>, Set<String>>> = kotlinx.coroutines.flow.combine(
        watchProgressRepository.observeWatchedMovieIds(),
        watchedSeriesStateHolder.fullyWatchedSeriesIds
    ) { movies, series -> movies to series }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet<String>() to emptySet())

    /**
     * Whether a card's title is watched in Nuvio. Cards carry On Demand's own ids, so this looks
     * at the title it was matched to in your addons (and its IMDb id).
     */
    fun isWatched(card: com.nuvio.tv.domain.model.MetaPreview, sets: Pair<Set<String>, Set<String>>): Boolean {
        val uid = VodHomeIds.uidOf(card.id) ?: return false
        val ids = sets.let { if (card.apiType.equals("series", ignoreCase = true)) it.second else it.first }
        if (ids.isEmpty()) return false
        val m = homeMatched[uid]
        val retainedMatch = homeMatchId(uid)
        return (retainedMatch != null && retainedMatch in ids) || (card.imdbId?.let { it in ids } == true) || (m?.id != null && m.id in ids) ||
            (m?.imdbId != null && m.imdbId in ids) ||
            imdbIds[uid]?.takeIf { it.isNotBlank() }?.let { it in ids } == true
    }

    /**
     * What Home's options menu (details, library, watched) works on for a card: the title as
     * your addons know it, with its real id. Null when only your provider has it; those titles
     * can't be added to the library or marked watched, since Nuvio has nothing to file them under.
     */
    private suspend fun optionsForItem(item: VodItem): Pair<com.nuvio.tv.domain.model.MetaPreview, String?>? {
        val uid = item.uid
        val t = targetFor(item) as? OnDemandTarget.Details ?: return null
        val isSeries = item.kind == VodKind.SERIES
        val card = VodHomeIds.toMeta(item, homeMatched[uid], posters[item.uid], nameFor(item), posterPattern)
        val meta = card.copy(
            id = t.itemId,
            type = if (isSeries) com.nuvio.tv.domain.model.ContentType.SERIES else com.nuvio.tv.domain.model.ContentType.MOVIE,
            rawType = if (isSeries) "series" else "movie",
            imdbId = card.imdbId ?: t.itemId.takeIf { it.startsWith("tt") } ?: imdbIds[uid]?.takeIf { it.isNotBlank() }
        )
        // The watched mark follows straight away (the match is what the mark looks up).
        if (!homeMatched.containsKey(uid)) homeMatched[uid] = meta
        return meta to t.addonBaseUrl
    }

    // ------------------------------------------------------------ trailers (On Demand's own)

    /**
     * Trailers for the On Demand page, found with Nuvio's own trailer service but kept here,
     * apart from Home's. (Borrowing Home's left Home holding On Demand's trailer: Home's hero
     * kept its picture, and two trailer players ran at once until Android closed the app.)
     * Keyed by the card's id.
     */
    val trailerUrls = androidx.compose.runtime.mutableStateMapOf<String, String>()
    val trailerAudioUrls = androidx.compose.runtime.mutableStateMapOf<String, String>()
    private val trailerMisses = java.util.Collections.synchronizedSet(HashSet<String>())
    private var trailerJob: kotlinx.coroutines.Job? = null

    fun requestTrailer(cardId: String) {
        if (trailerUrls.containsKey(cardId) || cardId in trailerMisses) return
        trailerJob?.cancel()
        trailerJob = viewModelScope.launch {
            kotlinx.coroutines.delay(180) // wait for the highlight to settle
            val uid = VodHomeIds.uidOf(cardId) ?: return@launch
            val hit = homeHits[uid] ?: return@launch
            val real = homeMatched[uid] ?: hit.meta
            val year = YEAR.find(real.releaseInfo.orEmpty())?.value
            val source = runCatching {
                val tmdbId = runCatching { tmdb.ensureTmdbId(real.id, hit.type) }.getOrNull()
                trailerService.getTrailerPlaybackSource(title = real.name, year = year, tmdbId = tmdbId, type = hit.type)
                    ?: real.trailerYtIds.firstOrNull()?.let { yt ->
                        trailerService.getTrailerPlaybackSourceFromYouTubeUrl("https://www.youtube.com/watch?v=$yt", real.name, year)
                    }
            }.rethrowCancel().getOrNull()
            if (source?.videoUrl.isNullOrBlank()) { trailerMisses += cardId; return@launch }
            trailerUrls[cardId] = source!!.videoUrl
            source.audioUrl?.takeIf { it.isNotBlank() }?.let { trailerAudioUrls[cardId] = it }
        }
    }

    /** Leaving the page: no trailer lookups carry on in the background. */
    fun stopTrailers() { trailerJob?.cancel() }

    /** Where each started On Demand title was left (by item uid), for Continue Watching On Demand. */
    private var continueAt: Map<String, WatchProgress> = emptyMap()

    /**
     * The provider titles played from On Demand (saved under their "nuviovod:" ids) that you
     * started and haven't finished, last watched first: one card per movie or series, the series
     * on the episode you watched last. Hidden groups and playlists (and locked ones) stay out.
     */
    private suspend fun continueWatching(
        progress: List<WatchProgress>, user: LiveUserState, settings: LiveTvSettings, limit: Int
    ): List<Pair<VodItem, WatchProgress>> {
        val latest = progress.asSequence()
            .filter { p -> p.duration <= 0L || p.position < p.duration * 0.92 }
            .filter { p -> p.position > 0L || (p.progressPercent ?: 0f) > 0f }
            .sortedByDescending { it.lastWatched }
            .distinctBy { it.contentId }
            .toList()
        // Each category query counts titles across the whole kind. Share it only within this refresh.
        val categoryNames = mutableMapOf<VodKind, Map<String, String>>()
        val out = ArrayList<Pair<VodItem, WatchProgress>>()
        for (p in latest) {
            if (out.size >= limit) break
            val uid = VodHomeIds.uidOf(p.contentId) ?: continue
            val item = repository.itemByUid(uid) ?: continue
            val cat = "${item.kind.key}:${item.playlistId}:${item.categoryId}"
            if (user.hidesVodCategory(cat)) continue
            val catName = categoryNames.getOrPut(item.kind) {
                runCatching { repository.categories(item.kind).associate { it.uid to it.name } }
                    .rethrowCancel().getOrDefault(emptyMap())
            }[cat].orEmpty()
            if (ParentalControls.isLocked("vod:$cat", catName, settings, user.lockedGroups)) continue
            // Adult titles never show here (and their saved place is taken out).
            if (repository.isAdult(item)) continue
            out += item to p
        }
        return out
    }

    /** Titles taken off Home stay off its On Demand rows; Continue Watching On Demand keeps its own list. */
    private fun withoutRemovedFromHome(items: List<VodItem>, user: LiveUserState): List<VodItem> =
        if (user.vodHiddenHome.isEmpty()) items
        else items.filterNot { it.uid in user.vodHiddenHome }

    /**
     * Home's remove on an On Demand card. On a Continue Watching card its saved place is cleared, so
     * it leaves Continue Watching (the row reads again by itself); on any other card the title stops
     * showing on Home's On Demand rows (it stays in On Demand).
     */
    fun removeFromHome(metaId: String) {
        val uid = VodHomeIds.uidOf(metaId) ?: return
        viewModelScope.launch {
            if (VodHomeIds.isContinue(metaId)) {
                val contentId = continueAt[uid]?.contentId ?: VodHomeIds.metaId(uid)
                runCatching { watchProgressRepository.removeProgress(contentId) }
            } else {
                prefs.hideVodOnHome(uid)
                for (spec in homeRowSpecs) {
                    if (spec.isContinue) continue
                    val key = homeRowKey(spec.rowId)
                    val have = homeItems[key] ?: continue
                    if (have.none { it.uid == uid }) continue
                    setHomeItems(key, have.filterNot { it.uid == uid })
                }
                publishHomeScreenRows()
            }
        }
    }

    /** A Continue Watching On Demand card: the title and where it was left (null for any other card). */
    fun continueTarget(metaId: String): Pair<VodItem, com.nuvio.tv.domain.model.WatchProgress>? {
        if (!VodHomeIds.isContinue(metaId)) return null
        val item = homeItem(metaId) ?: return null
        val at = continueAt[item.uid] ?: return null
        return item to at
    }

    /** The title behind a card (for opening it). */
    fun homeItem(metaId: String): VodItem? {
        val uid = VodHomeIds.uidOf(metaId) ?: return null
        return homeItemByUid(uid)
    }

    /** Manage VOD Groups: save which groups show, their order and names, then rebuild. */
    fun saveGroups(entries: List<VodGroupEntry>, tidyHidden: Set<String>? = null) {
        viewModelScope.launch {
            // Tidy View's part of the settings (only shown while it's on).
            if (tidyHidden != null && tidyHidden != this@OnDemandViewModel.tidyHidden) {
                this@OnDemandViewModel.tidyHidden = tidyHidden
                prefs.setVodTidyHidden(tidyHidden)
            }
            prefs.saveVodGroups(
                hidden = entries.filter { !it.visible }.map { it.uid }.toSet(),
                order = entries.map { it.uid },
                names = entries.filter { it.name.isNotBlank() && (it.manuallyNamed || it.name != it.defaultName) }.associate { it.uid to it.name }
            )
            prefs.setVodSorts(entries.mapNotNull { e -> e.sort?.let { e.uid to it } }.toMap())
            loadHome()
        }
    }

    /** Manage VOD Groups → Reset to Default: every group shown, provider order and names. */
    fun resetGroups(tidyToo: Boolean = false) {
        viewModelScope.launch {
            // With Tidy View on: every part back on, nothing hidden there either.
            if (tidyToo) {
                tidyHidden = emptySet()
                prefs.setVodTidyHidden(emptySet())
            }
            prefs.saveVodGroups(hidden = emptySet(), order = emptyList(), names = emptyMap())
            prefs.setVodSorts(emptyMap())
            loadHome()
        }
    }

    private fun loadItems(reset: Boolean) {
        loadJob?.cancel()
        val state = _ui.value
        val offset = if (reset) 0 else state.items.size
        _ui.value = state.copy(loading = true, items = if (reset) emptyList() else state.items, endReached = if (reset) false else state.endReached)
        loadJob = viewModelScope.launch {
            val section = state.sections.firstOrNull { it.key == state.selectedKey } ?: OnDemandSection.All
            val merge = settings.value.vodMergeDuplicates
            val page = when {
                state.query.isNotBlank() -> repository.search(state.kind, state.query, excluded(), state.sort, merge = merge)
                section is OnDemandSection.Category -> repository.items(state.kind, section.category, emptySet(), false, PAGE, offset, state.sort, merge = merge)
                section is OnDemandSection.Genre -> repository.items(state.kind, null, excluded(), false, PAGE, offset, state.sort, genre = section.name, merge = merge)
                else -> repository.items(state.kind, null, excluded(), section == OnDemandSection.Recent, PAGE, offset, state.sort, merge = merge)
            }
            val cur = _ui.value
            _ui.value = cur.copy(
                items = if (reset) page else cur.items + page,
                loading = false,
                endReached = state.query.isNotBlank() || page.size < PAGE || (section == OnDemandSection.Recent && offset + page.size >= 200)
            )
        }
    }

    override fun onCleared() {
        ++homeGeneration
        ++homeRowsGeneration
        homeActive = false
        homeScreenRowsActive = false
        homeFocusedUid = null
        homeLastFocusedUid = null
        homeItems.clear()
        homeFullItems.clear()
        homeMatched.clear()
        homeHits.clear()
        homeRowCache.clear()
        super.onCleared()
    }

    private companion object {
        const val HOME_PAGE = 30
        const val HOME_PREFETCH_ROWS = 4
        /** The very first Tidy View open waits this long for titles to be sorted into genres. */
        const val TIDY_FIRST_SORT_WAIT_MS = 10_000L
        const val HOME_DETAIL_ITEMS = 512
        const val HOME_DETAIL_CHARS = 1_048_576L
        private val AFTER_SEPARATOR = Regex("""^.{1,40}?\s(?:-|–|—|:)\s+(.+)$""")
        /** A season at the end of a series name: "Loki S02", "Dark Season 1", "Casa Temporada 3". */
        private val SEASON_TAIL = Regex("(?i)[\\s\\-–—:._]*(?:(?:season|saison|temporada|staffel)\\s*\\d{1,2}|s\\d{1,2})(?:\\s*(?:e|ep|episode|x)\\s*\\d{1,4})?\\s*$")
        private val YEAR = Regex("""\b(19|20)\d{2}\b""")
        const val ENRICH_PER_ROW = 12
        /** Titles looked up at once for posters. */
        const val ENRICH_AT_ONCE = 4
        /** The sort you picked, kept while the app is open. */
        @Volatile var lastSort: VodSort = VodSort.DEFAULT
        const val PAGE = 120
        const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
        /** Paused lookups (your addons kept failing) are tried again after this. */
        const val RETRY_AFTER_MS = 75_000L
        /** Titles per Home row given full details (backdrop, logo) ahead of being highlighted. */
        const val HOME_ROW_DETAILS = 10
        /** Continue Watching On Demand set to show all: everything you've started, up to this many. */
        const val CONTINUE_ALL = 200
    }
}

/**
 * Lets a closed page's work stop: [runCatching] also catches the "cancelled" signal, and work
 * that carried on after it ran on the main thread until the app froze.
 */
private fun <T> Result<T>.rethrowCancel(): Result<T> {
    exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
    return this
}


/** Takes one result from each login in turn (their own order kept), so no single login crowds out the rest. */
internal fun interleaveByPlaylist(items: List<VodItem>): List<VodItem> {
    if (items.size < 2) return items
    val groups = items.groupBy { it.playlistId }.values.map { it.iterator() }
    if (groups.size < 2) return items
    val out = ArrayList<VodItem>(items.size)
    while (out.size < items.size) for (g in groups) if (g.hasNext()) out += g.next()
    return out
}
