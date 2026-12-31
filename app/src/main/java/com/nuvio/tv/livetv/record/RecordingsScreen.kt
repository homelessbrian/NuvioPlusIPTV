@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.inAppLanguage
import com.nuvio.tv.livetv.mui.muiStep
import com.nuvio.tv.livetv.mui.muiScreenBackground
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.guideDescriptionText
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.nuvio.tv.livetv.ui.okTapOrHold
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.ui.LIVE_RED
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.liveCorner
import com.nuvio.tv.livetv.ui.guideBackdrop
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import com.nuvio.tv.livetv.mui.muiPageFrame

// Made once: making a pattern is slow, and these were made again on every call.
private val WHITE_SPACE_RUN = Regex("\\s+")

/**
 * A recording's artwork: the show's backdrop, and its title logo to put over it; plus the
 * matched title's id (for Home's details look-ups) and the show's own description.
 */
data class RecordingArt(
    val backdrop: String?,
    val logo: String?,
    val titleId: String? = null,
    val about: String? = null,
    // The matched title's details, for the Modern Recordings page's details card (genres, year, length, rating, people).
    val genres: List<String> = emptyList(),
    val release: String? = null,
    val runtime: String? = null,
    val rating: String? = null,
    val director: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    /** False for artwork saved before the details were kept: looked up once more to add them. */
    val detailed: Boolean = false,
)

/** [RecordingArt] as one saved line set (backdrop, logo, id, about, then the details). */
private fun RecordingArt.saveText(): String = listOf(
    backdrop.orEmpty(), logo.orEmpty(), titleId.orEmpty(), about.orEmpty().replace('\n', '\u2028'),
    genres.joinToString("|"), release.orEmpty(), runtime.orEmpty(), rating.orEmpty(),
    director.joinToString("|"), cast.joinToString("|"), "v2",
).joinToString("\n") { it.replace('\n', ' ') }

private fun readRecordingArt(v: String): RecordingArt {
    val parts = v.split('\n')
    fun at(i: Int) = parts.getOrNull(i)?.ifBlank { null }
    fun list(i: Int) = at(i)?.split('|')?.filter { it.isNotBlank() }.orEmpty()
    return RecordingArt(
        at(0), at(1), at(2), at(3)?.replace('\u2028', '\n'),
        genres = list(4), release = at(5), runtime = at(6), rating = at(7),
        director = list(8), cast = list(9), detailed = at(10) == "v2",
    )
}

@HiltViewModel
class RecordingsViewModel @Inject constructor(
    val recorder: LiveTvRecorder,
    val scheduler: LiveTvRecordingScheduler,
    private val posterResolver: com.nuvio.tv.livetv.data.LiveTvPosterResolver,
    private val tmdbService: com.nuvio.tv.core.tmdb.TmdbService,
    private val tmdbMetadataService: com.nuvio.tv.core.tmdb.TmdbMetadataService,
    private val liveRepository: com.nuvio.tv.livetv.data.LiveTvRepository,
    private val livePrefs: com.nuvio.tv.livetv.data.LiveTvPreferences,
    private val channelStore: com.nuvio.tv.livetv.data.LiveTvChannelStore,
    private val matchFixes: com.nuvio.tv.livetv.data.TitleMatchFixes,
    private val tmdbApi: com.nuvio.tv.data.remote.api.TmdbApi
) : ViewModel() {
    val recordings = recorder.openRecordings
    internal val optimization = recorder.optimization
    /** How many recordings the parental lock is holding back. */
    val lockedCount: kotlinx.coroutines.flow.StateFlow<Int> =
        kotlinx.coroutines.flow.combine(recorder.recordings, recorder.openRecordings) { all, open -> (all.size - open.size).coerceAtLeast(0) }
            .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), 0)
    /** How far a move between drives has got (null when nothing is moving). */
    val move = recorder.move

    // Other TVs' recordings on the network folder show up as soon as the page opens.
    // The channel list is needed to tell which recordings are of a locked group.
    init { recorder.refreshLibrary(); liveRepository.ensureLoaded(updateCheckDelayMs = 20_000) }

    /**
     * The drives and folders recordings can be on, looked up in the background: a sleeping hard
     * drive can take several seconds to answer, and the page shouldn't wait for it to open.
     * Looked up again when recordings come or go (a drive plugged in, a move finished) or
     * Save Recordings To changes.
     */
    class Storage(
        val choices: List<RecordingStorage.Choice> = emptyList(),
        val places: List<RecordingStorage.Place> = emptyList(),
        /** Where new recordings go now (Save Recordings To). */
        val currentId: String = "",
        /** Room left there (Long.MAX_VALUE: not known yet, or a network folder that hasn't said). */
        val freeBytes: Long = Long.MAX_VALUE
    ) {
        /** The place id a recording is on ("" for this device), or null if its drive isn't plugged in. */
        fun idOf(rec: LiveTvRecording): String? = choiceOf(rec.dir)?.id
        fun choiceOf(dir: String): RecordingStorage.Choice? =
            choices.filter { dir.startsWith(it.dir.absolutePath + java.io.File.separator) }
                .maxByOrNull { it.dir.absolutePath.length }
    }
    private val _storage = MutableStateFlow(Storage())
    val storage: StateFlow<Storage> = _storage.asStateFlow()

    init {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.flow.combine(
                recorder.recordings.map { list -> list.map { it.dir } }.distinctUntilChanged(),
                recorder.move.map { it == null }.distinctUntilChanged(),
                livePrefs.settings.map { it.recordingStorage }.distinctUntilChanged()
            ) { _, _, wanted -> wanted }.collectLatest { wanted ->
                runCatching {
                    val context = recorder.appContext.inAppLanguage()
                    val all = RecordingStorage.choices(context)
                    val current = all.firstOrNull { it.id == wanted } ?: all.firstOrNull { it.isDevice }
                    val free = when {
                        current == null -> Long.MAX_VALUE
                        current.id == NetworkFolderStore.STORAGE_ID -> NetworkFolderStore.cachedSpace(context)?.first ?: Long.MAX_VALUE
                        else -> current.freeBytes
                    }
                    val id = current?.id.orEmpty()
                    _storage.value = Storage(all, RecordingStorage.places(context, id, all), id, free)
                }
            }
        }
    }

    /** New Recording's channel list: favorites, then channels watched recently. */
    val pickerChannels: kotlinx.coroutines.flow.StateFlow<List<com.nuvio.tv.livetv.model.LiveChannel>> =
        kotlinx.coroutines.flow.combine(liveRepository.channels, livePrefs.userState) { all, user ->
            val byKey = all.associateBy { it.key }
            (user.favorites + user.recent).distinct().mapNotNull { byKey[it] }.take(80)
        }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The channels as the guide shows them (the playlist's or the guide's logo, as chosen), for the logos here. */
    val displayChannels: kotlinx.coroutines.flow.StateFlow<List<com.nuvio.tv.livetv.model.LiveChannel>> = channelStore.displayChannels

    /** Playlist id -> its name, to say which playlist a recording is from (and which it uses). */
    val playlistNames: kotlinx.coroutines.flow.StateFlow<Map<String, String>> = livePrefs.playlists
        .map { list -> list.associate { it.id to it.name } }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyMap())

    /** The guide's look (background, panel darkness, highlight style), so this screen matches it. */
    val look: kotlinx.coroutines.flow.StateFlow<com.nuvio.tv.livetv.model.LiveTvSettings> = livePrefs.settings
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, com.nuvio.tv.livetv.model.LiveTvSettings())

    val use24h: kotlinx.coroutines.flow.StateFlow<Boolean> = livePrefs.settings
        .map { it.use24HourClock }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false)

    fun scheduleManual(channel: com.nuvio.tv.livetv.model.LiveChannel, title: String, startMs: Long, stopMs: Long, days: Set<Int> = emptySet()) {
        LiveTvNotice.show(scheduler.addManual(channel, title, startMs, stopMs, days))
    }
    val schedules = scheduler.schedules
    val series = scheduler.series
    val repeats = scheduler.repeats

    init {
        // Anything that should have started already (catch-up saves included) starts now.
        scheduler.fireOverdue()
    }

    /** "Saving from catch-up at 7:10 PM", "Not ready yet: trying again at 7:40 PM (2 of 3)". */
    fun catchupNote(s: RecordingSchedule): String {
        val at = scheduler.startsAt(s)
        val time = java.text.SimpleDateFormat(if (com.nuvio.tv.livetv.mui.Mui.use24h) "HH:mm" else "h:mm a", java.util.Locale.getDefault()).format(java.util.Date(at))
        val context = recorder.appContext.inAppLanguage()
        return when {
            s.attempts > 0 -> context.getString(R.string.iptv_rec_catchup_retry, time, s.attempts + 1, LiveTvRecordingScheduler.MAX_TRIES + 1)
            at <= System.currentTimeMillis() -> context.getString(R.string.iptv_rec_catchup_saving_now)
            else -> context.getString(R.string.iptv_rec_catchup_saved_at, time)
        }
    }

    private val _posters = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Recording id -> poster, looked up by title the same way the guide does. */
    val posters: StateFlow<Map<String, String>> = _posters.asStateFlow()
    private val tried = HashSet<String>()

    /** A show set to record or recorded: its name, channel, and whether it's surely a show (an episode number, a series rule). */
    data class TitleAsk(val title: String, val channelName: String?, val series: Boolean = false, val description: String? = null)

    private fun hintFor(series: Boolean) =
        if (series) com.nuvio.tv.livetv.data.LiveTvPosterResolver.TypeHint(com.nuvio.tv.livetv.data.LiveTvPosterResolver.Kind.SERIES, strong = true) else null

    // ---- "Fix match": your pick wins; otherwise the channel's country can pick between same-named shows.
    private val countryPicks = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private object NoPick

    /** The title picked with Fix match, or the one the channel's country points to; null = the automatic lookup. */
    private suspend fun pickedHit(title: String, channelName: String?, series: Boolean): com.nuvio.tv.livetv.data.LiveTvPosterResolver.Hit? {
        matchFixes.get(com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title))?.let { return it }
        val country = com.nuvio.tv.livetv.data.TitleMatchFixes.countryOf(channelName) ?: return null
        val key = posterKey(title) + "|" + country
        countryPicks[key]?.let { return it as? com.nuvio.tv.livetv.data.LiveTvPosterResolver.Hit }
        val clean = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.cleanTitle(title).ifBlank { title.trim() }
        val c = runCatching { matchFixes.byCountry(clean, country) }.getOrNull()
        val hit = c?.let { runCatching { matchFixes.toHit(it) }.getOrNull() }
        countryPicks[key] = hit ?: NoPick
        return hit
    }

    private suspend fun posterOf(ask: TitleAsk): String? {
        if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(ask.channelName, ask.title)) return null
        pickedHit(ask.title, ask.channelName, ask.series)?.let { hit -> posterResolver.posterOf(hit)?.let { return it } }
        return posterResolver.posterFor(
            ask.title, hintFor(ask.series),
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(description = ask.description), urgent = false
        )
    }

    private fun askOf(r: LiveTvRecording) = TitleAsk(r.title, r.channelName, !r.episode.isNullOrBlank(), r.description)

    private var lastRecordings: List<LiveTvRecording> = emptyList()

    fun loadPosters(list: List<LiveTvRecording>) {
        val previous = lastRecordings.associateBy { it.id }
        invalidateRecordingArt(list.filter { r -> previous[r.id]?.let { it.title != r.title } == true })
        lastRecordings = list
        val todo = list.filter { tried.add(it.id) }
        if (todo.isEmpty()) return
        viewModelScope.launch {
            for (r in todo) {
                if (showGame(r)) continue
                // Another sports recording: the channel's logo (game titles found random films).
                val poster = runCatching { posterOf(askOf(r)) }.getOrNull()
                if (poster != null && currentTitle(r)) _posters.value = _posters.value + (r.id to poster)
            }
        }
        watchGames()
    }

    // ---- Games: a card with both teams in the design picked in Sports settings, never the score.
    private val sportsRepo by lazy {
        runCatching {
            dagger.hilt.android.EntryPointAccessors.fromApplication(
                recorder.appContext, com.nuvio.tv.livetv.sports.SportsEntryPoint::class.java
            ).sportsRepository()
        }.getOrNull()
    }
    private var gamesJob: kotlinx.coroutines.Job? = null
    private val _scheduledGames = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Schedule id -> its game's card, for the Scheduled tab. */
    val scheduledGames: StateFlow<Map<String, String>> = _scheduledGames.asStateFlow()
    private var lastSchedules: List<RecordingSchedule> = emptyList()

    /** Shows [r]'s game card in the poster's place; false when it isn't a game that's known. */
    private suspend fun showGame(r: LiveTvRecording): Boolean {
        val repo = sportsRepo ?: return false
        val game = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { RecordingGames.gameOf(recorder.appContext, repo, r) }.getOrNull() } ?: return false
        val card = RecordingGames.card(recorder.appContext, repo, r.id, game) ?: return false
        if (currentTitle(r)) _posters.value = _posters.value + (r.id to card)
        return true
    }

    fun loadScheduledGames(list: List<RecordingSchedule>) {
        lastSchedules = list
        _scheduledGames.value = _scheduledGames.value.filterKeys { id -> list.any { it.id == id } }
        watchGames()
    }

    /** The scores may load after this page, and the design can change while it's open. */
    private fun watchGames() {
        val repo = sportsRepo ?: return
        if (gamesJob != null) gamesJob?.cancel()
        gamesJob = viewModelScope.launch {
            var design: String? = null
            kotlinx.coroutines.flow.combine(repo.known, repo.matches, repo.settings) { _, _, s -> s.cardDesign }.collectLatest { picked ->
                kotlinx.coroutines.delay(400)
                val redraw = design != null && design != picked
                val since = System.currentTimeMillis() - 8L * 24 * 3_600_000L
                for (r in lastRecordings) {
                    val shown = _posters.value[r.id]
                    if (if (shown == null) r.startedAtMs > since else redraw && shown.startsWith("file:")) showGame(r)
                }
                for (s in lastSchedules) {
                    if (!redraw && s.id in _scheduledGames.value) continue
                    val listing = com.nuvio.tv.livetv.model.EpgProgram(s.startMs, s.stopMs, s.title, description = s.description, episode = s.episode)
                    val game = kotlinx.coroutines.withContext(Dispatchers.Default) { RecordingGames.find(repo, s.channel.key, listing) } ?: continue
                    RecordingGames.card(recorder.appContext, repo, "schedule:" + s.id, game)?.let { _scheduledGames.value = _scheduledGames.value + (s.id to it) }
                }
                design = picked
            }
        }
    }

    private val _titlePosters = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Show title (see [posterKey]) -> poster, for the Scheduled and Series tabs. */
    val titlePosters: StateFlow<Map<String, String>> = _titlePosters.asStateFlow()
    private val triedTitles = HashSet<String>()
    private var lastTitles: List<TitleAsk> = emptyList()

    /** Posters for shows set to record (sports keep the channel logo). */
    fun loadTitlePosters(list: List<TitleAsk>) {
        lastTitles = list
        val todo = list.filter { it.title.isNotBlank() && triedTitles.add(posterKey(it.title)) }
        if (todo.isEmpty()) return
        viewModelScope.launch {
            for (ask in todo) {
                val poster = runCatching { posterOf(ask) }.getOrNull()
                if (poster != null) _titlePosters.value = _titlePosters.value + (posterKey(ask.title) to poster)
            }
        }
    }

    // ---- Artwork: the show's backdrop with its logo over it, like Nuvio's landscape cards.
    private val _art = MutableStateFlow<Map<String, RecordingArt>>(emptyMap())
    /** Recording id -> backdrop and logo (from TMDB, else your addons). */
    val art: StateFlow<Map<String, RecordingArt>> = _art.asStateFlow()
    private val triedArt = HashSet<String>()
    private val artPrefs = recorder.appContext.getSharedPreferences("livetv_recording_art", android.content.Context.MODE_PRIVATE)

    fun loadArt(list: List<LiveTvRecording>) {
        val todo = list.filter { triedArt.add(it.id) }
        if (todo.isEmpty()) return
        val fixed = matchFixes.fixes.value
        // Found before: straight away, no lookup (not when a Fix match pick is set: the pick decides).
        val saved = HashMap<String, RecordingArt>()
        todo.forEach { r ->
            if (fixed.containsKey(com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(r.title))) return@forEach
            runCatching { artPrefs.getString(r.id, null) }.getOrNull()?.let { v -> saved[r.id] = readRecordingArt(v) }
        }
        if (saved.isNotEmpty()) _art.value = _art.value + saved
        viewModelScope.launch {
            for (r in todo) {
                // Saved before this kept the title's id and details: shown now, looked up once more to add them.
                if (saved[r.id]?.let { it.titleId != null && it.detailed } == true) continue
                // Sports: no guessed artwork (the card shows the channel's logo).
                if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(r.channelName, r.title)) continue
                val found = runCatching { findArt(askOf(r)) }.getOrNull() ?: continue
                if (!currentTitle(r)) continue
                _art.value = _art.value + (r.id to found)
                runCatching { artPrefs.edit().putString(r.id, found.saveText()).apply() }
            }
        }
    }

    // ---- The same artwork and details by show name, for series rules that have nothing recorded to look it up from.
    private val _titleArt = MutableStateFlow<Map<String, RecordingArt>>(emptyMap())
    /** posterKey(title) -> backdrop, description and details. */
    val titleArt: StateFlow<Map<String, RecordingArt>> = _titleArt.asStateFlow()
    private val triedTitleArt = HashSet<String>()
    private var lastArtTitles: List<TitleAsk> = emptyList()

    fun loadTitleArt(list: List<TitleAsk>) {
        lastArtTitles = list
        val todo = list.filter { it.title.isNotBlank() && triedTitleArt.add(posterKey(it.title)) }
        if (todo.isEmpty()) return
        viewModelScope.launch {
            for (ask in todo) {
                if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(ask.channelName, ask.title)) continue
                val found = runCatching { findArt(ask) }.getOrNull() ?: continue
                _titleArt.value = _titleArt.value + (posterKey(ask.title) to found)
            }
        }
    }

    /** The picked title's artwork, else the show in your addons' catalogs, then its TMDB backdrop and logo. */
    private suspend fun findArt(ask: TitleAsk): RecordingArt? {
        pickedHit(ask.title, ask.channelName, ask.series)?.meta?.let { m ->
            val backdrop = m.background ?: m.landscapePoster ?: return null
            return RecordingArt(
                backdrop, m.logo, m.id.takeIf { it.isNotBlank() }, m.description?.takeIf { it.isNotBlank() },
                genres = m.genres, release = m.releaseInfo?.takeIf { it.isNotBlank() }, runtime = m.runtime?.takeIf { it.isNotBlank() },
                rating = m.imdbRating?.takeIf { it > 0f }?.let { String.format(java.util.Locale.US, "%.1f", it) },
                director = m.director, detailed = true,
            )
        }
        val hit = posterResolver.titleFor(ask.title, hintFor(ask.series)) ?: return null
        val movie = hit.type.equals("movie", ignoreCase = true)
        val tmdb = runCatching {
            tmdbService.ensureTmdbId(hit.meta.id, if (movie) "movie" else "series")?.let { id ->
                tmdbMetadataService.fetchEnrichment(
                    tmdbId = id,
                    contentType = if (movie) com.nuvio.tv.domain.model.ContentType.MOVIE else com.nuvio.tv.domain.model.ContentType.SERIES
                )
            }
        }.getOrNull()
        val backdrop = tmdb?.backdrop ?: hit.meta.background ?: hit.meta.landscapePoster
        val logo = tmdb?.logo ?: hit.meta.logo
        if (backdrop == null) return null
        val about = (tmdb?.description ?: hit.meta.description)?.takeIf { it.isNotBlank() }
        return RecordingArt(
            backdrop, logo, hit.meta.id.takeIf { it.isNotBlank() }, about,
            genres = tmdb?.genres?.takeIf { it.isNotEmpty() } ?: hit.meta.genres,
            release = (tmdb?.releaseInfo ?: hit.meta.releaseInfo)?.takeIf { it.isNotBlank() },
            runtime = tmdb?.runtimeMinutes?.takeIf { it > 0 }?.let { "$it min" } ?: hit.meta.runtime?.takeIf { it.isNotBlank() },
            rating = (tmdb?.rating?.takeIf { it > 0.0 } ?: hit.meta.imdbRating?.takeIf { it > 0f }?.toDouble())
                ?.let { String.format(java.util.Locale.US, "%.1f", it) },
            director = tmdb?.director?.takeIf { it.isNotEmpty() } ?: hit.meta.director,
            cast = tmdb?.castMembers?.map { it.name }?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: emptyList(),
            detailed = true,
        )
    }

    // ---- Episode names, for recordings whose guide gave none (shown first in a show's folder).
    private val _episodeNames = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Recording id -> the episode's name from Nuvio's own metadata (TMDB). */
    val episodeNames: StateFlow<Map<String, String>> = _episodeNames.asStateFlow()
    private val triedNames = HashSet<String>()
    private val namePrefs = recorder.appContext.getSharedPreferences("livetv_recording_episode_names", android.content.Context.MODE_PRIVATE)

    fun loadEpisodeNames(list: List<LiveTvRecording>) {
        val todo = list.filter { r ->
            r.title.isNotBlank() && recordingEpisodeName(r, emptyMap()) == null &&
                r.episode?.let { RECORDING_EPISODE_NUMBERS.containsMatchIn(it) } == true && triedNames.add(r.id)
        }
        if (todo.isEmpty()) return
        val saved = HashMap<String, String>()
        todo.forEach { r ->
            runCatching { namePrefs.getString(r.id, null) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { saved[r.id] = it }
        }
        if (saved.isNotEmpty()) _episodeNames.value = _episodeNames.value + saved
        viewModelScope.launch {
            for (r in todo) {
                if (r.id in saved) continue
                if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(r.channelName, r.title)) continue
                val name = runCatching { findEpisodeName(r) }.getOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: continue
                if (!currentTitle(r)) continue
                _episodeNames.value = _episodeNames.value + (r.id to name)
                runCatching { namePrefs.edit().putString(r.id, name).apply() }
            }
        }
    }

    /** The same show Nuvio would open (Fix match pick, else your addons' match), then TMDB's name for the episode. */
    private suspend fun findEpisodeName(r: LiveTvRecording): String? {
        val (season, episode) = r.episode?.let { RECORDING_EPISODE_NUMBERS.find(it) }
            ?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() } ?: return null
        val hit = pickedHit(r.title, r.channelName, true)
            ?: posterResolver.titleFor(r.title, hintFor(true)) ?: return null
        if (hit.type.equals("movie", ignoreCase = true)) return null
        val tmdbId = runCatching { tmdbService.ensureTmdbId(hit.meta.id, "series") }.getOrNull() ?: return null
        val episodes = runCatching { tmdbMetadataService.fetchEpisodeEnrichment(tmdbId, listOf(season)) }.getOrNull()
        return episodes?.get(season to episode)?.title
    }

    // ---- About: what the episode or movie is about, for recordings the guide gave no description.
    private val _about = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Recording id -> description from Nuvio's own metadata (TMDB, else your addons). */
    val about: StateFlow<Map<String, String>> = _about.asStateFlow()
    private val triedAbout = HashSet<String>()
    private val aboutPrefs = recorder.appContext.getSharedPreferences("livetv_recording_about", android.content.Context.MODE_PRIVATE)

    fun loadAbout(list: List<LiveTvRecording>) {
        val todo = list.filter { guideDescriptionText(it.description).isNullOrBlank() && it.title.isNotBlank() && triedAbout.add(it.id) }
        if (todo.isEmpty()) return
        val fixed = matchFixes.fixes.value
        val saved = HashMap<String, String>()
        todo.forEach { r ->
            if (fixed.containsKey(com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(r.title))) return@forEach
            runCatching { aboutPrefs.getString(r.id, null) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { saved[r.id] = it }
        }
        if (saved.isNotEmpty()) _about.value = _about.value + saved
        viewModelScope.launch {
            for (r in todo) {
                if (r.id in saved) continue
                // Sports: only the guide's own text (a title lookup finds the wrong things for games).
                val sports = com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(r.channelName, r.title)
                val text = runCatching { if (sports) guideAbout(r) else findAbout(r) }.getOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: continue
                if (!currentTitle(r)) continue
                _about.value = _about.value + (r.id to text)
                runCatching { aboutPrefs.edit().putString(r.id, text).apply() }
            }
        }
    }

    /**
     * The guide's own listing for this airing first (it may have had a description by the time
     * the recording finished, or one a guide update moved). Then the same title Nuvio would open
     * (Fix match pick, else your addons' match) and TMDB: an episode's own description by its
     * season and episode, else by the episode's name; a movie's description. A show with no
     * episode numbers or name gets nothing (its general description would read as if it were
     * this episode's).
     */
    private suspend fun findAbout(r: LiveTvRecording): String? {
        guideAbout(r)?.let { return it }
        val ask = askOf(r)
        val hit = pickedHit(ask.title, ask.channelName, ask.series)
            ?: posterResolver.titleFor(ask.title, hintFor(ask.series)) ?: return null
        val movie = hit.type.equals("movie", ignoreCase = true)
        val numbers = r.episode?.let { RECORDING_EPISODE_NUMBERS.find(it) }
            ?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        val episodeName = if (movie || numbers != null) null
            else (recordingEpisodeName(r, emptyMap()) ?: recordingTitleRest(r.title))
        if (!movie && numbers == null && episodeName == null) return null
        val tmdbId = runCatching { tmdbService.ensureTmdbId(hit.meta.id, if (movie) "movie" else "series") }.getOrNull()
        if (movie) {
            val tmdb = tmdbId?.let {
                runCatching { tmdbMetadataService.fetchEnrichment(it, com.nuvio.tv.domain.model.ContentType.MOVIE) }.getOrNull()
            }
            return tmdb?.description ?: hit.meta.description
        }
        val id = tmdbId ?: return null
        if (numbers == null) return episodeAboutByName(id, episodeName ?: return null)
        val episodes = runCatching { tmdbMetadataService.fetchEpisodeEnrichment(id, listOf(numbers.first)) }.getOrNull()
        return episodes?.get(numbers)?.overview
    }

    /** The guide's listing for the recorded airing, when it's still in the guide and has a description. */
    private suspend fun guideAbout(r: LiveTvRecording): String? {
        if (r.programStartMs <= 0L) return null
        val offset = runCatching { livePrefs.settings.first().epgOffsetMinutes * 60_000L }.getOrNull() ?: return null
        val listing = com.nuvio.tv.livetv.model.EpgProgram(r.programStartMs, r.programStopMs, r.title, r.description, episode = r.episode)
        val full = runCatching {
            listing.withRecordingGuideDetails(offset) { liveRepository.recordingProgramDetails(r.channelKey, it) }
        }.getOrNull() ?: return null
        return guideDescriptionText(full.description)?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** An episode found by its name across the show's seasons (for guides that give a name but no numbers). */
    private suspend fun episodeAboutByName(tmdbId: String, name: String): String? {
        fun key(t: String) = t.lowercase(java.util.Locale.ROOT).filter { it.isLetterOrDigit() }
        val wanted = key(name).takeIf { it.length >= 3 } ?: return null
        val seasons = runCatching {
            tmdbApi.getTvDetails(tmdbId.toInt(), com.nuvio.tv.BuildConfig.TMDB_API_KEY).body()?.seasons
        }.getOrNull().orEmpty().mapNotNull { it.seasonNumber }.filter { it >= 0 }
        if (seasons.isEmpty()) return null
        val episodes = runCatching { tmdbMetadataService.fetchEpisodeEnrichment(tmdbId, seasons) }.getOrNull() ?: return null
        return episodes.values.firstOrNull { e -> e.title?.let { key(it) == wanted } == true }?.overview?.takeIf { it.isNotBlank() }
    }

    // ---- Fix match

    /** Shows and movies for the Fix match search. */
    suspend fun searchMatches(text: String, series: Boolean?, year: Int?) = matchFixes.search(text, series, year)

    /** The pick for this show's name, if one is set. */
    fun fixFor(title: String) = matchFixes.fixes.value[com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title)]

    /** Every recording named [title] (and future ones) uses [picked]; null goes back to automatic. */
    fun setMatch(title: String, picked: com.nuvio.tv.livetv.data.TitleMatchFixes.Candidate?) {
        viewModelScope.launch {
            val hit = picked?.let { matchFixes.toHit(it) }
            matchFixes.set(com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title), hit, picked?.tmdbId)
            // The collector below redraws the cards (here and when a pick comes in from another TV).
        }
    }

    init {
        // A pick changed (here, or synced from another TV): look those shows up again.
        viewModelScope.launch {
            var before = matchFixes.fixes.value
            matchFixes.fixes.collect { now ->
                val changed = (before.keys + now.keys).filter { k -> k.startsWith("rec:") && before[k]?.meta != now[k]?.meta }.toSet()
                before = now
                if (changed.isNotEmpty()) redo(changed)
            }
        }
    }

    private fun redo(keys: Set<String>) {
        fun hit(title: String) = com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title) in keys
        val recs = lastRecordings.filter { hit(it.title) }
        invalidateRecordingArt(recs)
        val titles = lastTitles.filter { hit(it.title) }
        titles.forEach { triedTitles.remove(posterKey(it.title)) }
        _titlePosters.value = _titlePosters.value - titles.map { posterKey(it.title) }.toSet()
        if (recs.isNotEmpty()) { loadPosters(lastRecordings); loadArt(lastRecordings); loadAbout(lastRecordings); loadEpisodeNames(lastRecordings) }
        if (titles.isNotEmpty()) loadTitlePosters(lastTitles)
        val artTitles = lastArtTitles.filter { hit(it.title) }
        if (artTitles.isNotEmpty()) {
            artTitles.forEach { triedTitleArt.remove(posterKey(it.title)) }
            _titleArt.value = _titleArt.value - artTitles.map { posterKey(it.title) }.toSet()
            loadTitleArt(lastArtTitles)
        }
    }

    private fun currentTitle(rec: LiveTvRecording) = lastRecordings.any {
        it.id == rec.id && it.dir == rec.dir && it.title == rec.title
    }

    private fun invalidateRecordingArt(recs: List<LiveTvRecording>) {
        if (recs.isEmpty()) return
        recs.forEach { r ->
            tried.remove(r.id); triedArt.remove(r.id); triedAbout.remove(r.id); triedNames.remove(r.id)
            runCatching { artPrefs.edit().remove(r.id).apply() }
            runCatching { aboutPrefs.edit().remove(r.id).apply() }
            runCatching { namePrefs.edit().remove(r.id).apply() }
        }
        _posters.value = _posters.value - recs.map { it.id }.toSet()
        _art.value = _art.value - recs.map { it.id }.toSet()
        _about.value = _about.value - recs.map { it.id }.toSet()
        _episodeNames.value = _episodeNames.value - recs.map { it.id }.toSet()
    }

    fun playUrl(rec: LiveTvRecording): String = recorder.playUrl(rec)
    /** Where you left off (ms), if partly watched. */
    fun resume(rec: LiveTvRecording): Long? = RecordingResume.load(recorder.appContext, RecordingResume.contentIdFor(rec.id))?.first
    fun stop(rec: LiveTvRecording) = recorder.stop(rec.id)
    fun delete(rec: LiveTvRecording) {
        recorder.delete(rec.id)
        RecordingGames.forget(recorder.appContext, rec.id)
        runCatching { artPrefs.edit().remove(rec.id).apply() }
        runCatching { aboutPrefs.edit().remove(rec.id).apply() }
    }

    fun requestCommercialScan(rec: LiveTvRecording) {
        viewModelScope.launch(Dispatchers.IO) { recorder.requestCommercialScan(rec.id) }
    }

    fun setKeepForever(rec: LiveTvRecording, keep: Boolean) = recorder.setKeepForever(rec.id, keep)
    suspend fun rename(rec: LiveTvRecording, title: String): String? = recorder.rename(rec, title)
    suspend fun refreshRecordingTitles() = recorder.refreshRecordingTitles()
    fun isWatched(rec: LiveTvRecording): Boolean = RecordingResume.isWatched(recorder.appContext, rec.id)
    fun markWatched(recs: List<LiveTvRecording>) = recs.forEach { RecordingResume.markWatched(recorder.appContext, it.id) }
    fun markUnwatched(recs: List<LiveTvRecording>) = recs.forEach { RecordingResume.clear(recorder.appContext, it.id) }
    fun moveTo(recs: List<LiveTvRecording>, target: RecordingStorage.Choice) = recorder.moveTo(recs.map { it.id }, target)
    fun stopMove() = recorder.stopMove()
}

/**
 * Recordings: what's recording now in a thin strip across the top, then three tabs: Recorded
 * (posters, shows with several episodes in folders), Scheduled (by day; Left/Right jump a day) and
 * Series. OK plays (full screen in Live TV's player, with its seek bar); the menu button or a long press
 * offers Resume / Play from Beginning, Stop and Delete. Same background as the guide (the
 * theme's glow at the top), not plain black.
 */
@Composable
fun RecordingsScreen(
    onPlay: (url: String, title: String, poster: String?, recordingId: String, fromStart: Boolean) -> Unit,
    /** The gear by the title: Recordings settings (where they're saved, the network folder…). */
    onOpenSettings: () -> Unit = {},
    /** Leaves the page: Back from a show's folder that a Home row card opened goes back to Home. */
    onLeave: (() -> Unit)? = null,
    viewModel: RecordingsViewModel = hiltViewModel()
) {
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val lockedCount by viewModel.lockedCount.collectAsStateWithLifecycle()
    var askPin by remember { mutableStateOf(false) }
    val schedules by viewModel.schedules.collectAsStateWithLifecycle()
    val seriesRules by viewModel.series.collectAsStateWithLifecycle()
    val keywordRuleIds = remember(seriesRules) { seriesRules.filter { it.matchKeyword }.map { it.id }.toSet() }
    val repeatRules by viewModel.repeats.collectAsStateWithLifecycle()
    val posters by viewModel.posters.collectAsStateWithLifecycle()
    val art by viewModel.art.collectAsStateWithLifecycle()
    val about by viewModel.about.collectAsStateWithLifecycle()
    val episodeNames by viewModel.episodeNames.collectAsStateWithLifecycle()
    var scheduleMenu by remember { mutableStateOf<RecordingSchedule?>(null) }
    // Back from the player: read where you got to again (the progress bars).
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumeTick++ }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    // The clock, for "recording until" bars (moves on every few seconds).
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { kotlinx.coroutines.delay(5_000); nowMs = System.currentTimeMillis() }
    }
    var seriesMenu by remember { mutableStateOf<SeriesRule?>(null) }
    var seriesKeepMenu by remember { mutableStateOf<SeriesRule?>(null) }
    // A series' Backup Channels (by id, so ticking a copy shows at once).
    var seriesBackupMenu by remember { mutableStateOf<String?>(null) }
    // A series' own extra time: which one is being picked ("pre" / "post").
    var seriesPadMenu by remember { mutableStateOf<Pair<SeriesRule, String>?>(null) }
    val liveSettings by viewModel.look.collectAsStateWithLifecycle()
    val recContext = androidx.compose.ui.platform.LocalContext.current
    fun minLabel(m: Int): String = if (m <= 0) recContext.getString(R.string.iptv_recording_optimization_off)
        else recContext.getString(R.string.iptv_manual_recording_length_min, m)
    fun padLine(r: SeriesRule): String? = if (!r.hasOwnTimes) null else listOfNotNull(
        r.preMin.takeIf { it >= 0 }?.let { if (it == 0) recContext.getString(R.string.iptv_rec_pad_no_early) else recContext.getString(R.string.iptv_rec_pad_before, it) },
        r.postMin.takeIf { it >= 0 }?.let { if (it == 0) recContext.getString(R.string.iptv_rec_pad_no_extra) else recContext.getString(R.string.iptv_rec_pad_after, it) }
    ).joinToString(" · ")
    var repeatMenu by remember { mutableStateOf<RepeatRule?>(null) }
    // Which playlist each recording uses: shown on the cards when there's more than one (handy
    // with a one-connection login: don't watch that playlist while it records).
    val playlistNames by viewModel.playlistNames.collectAsStateWithLifecycle()
    fun playlistOf(sourceId: String): String? = playlistNames[sourceId]
    val showPlaylist = playlistNames.size > 1
    fun withPlaylist(channelName: String, sourceId: String): String =
        if (showPlaylist) listOfNotNull(channelName, playlistOf(sourceId)).joinToString(" · ") else channelName
    LaunchedEffect(recordings) { viewModel.loadPosters(recordings); viewModel.loadArt(recordings); viewModel.loadAbout(recordings); viewModel.loadEpisodeNames(recordings) }
    var menuFor by remember { mutableStateOf<LiveTvRecording?>(null) }
    var renameFor by remember { mutableStateOf<LiveTvRecording?>(null) }
    LaunchedEffect(Unit) { viewModel.refreshRecordingTitles() }
    // Fix match: the show's name, and whether it's surely a show (null = don't know).
    var fixMatchFor by remember { mutableStateOf<Pair<String, Boolean?>?>(null) }
    var confirmDelete by remember { mutableStateOf<LiveTvRecording?>(null) }
    var infoFor by remember { mutableStateOf<LiveTvRecording?>(null) }
    // New Recording: picking the channel, then the time.
    var pickingChannel by remember { mutableStateOf(false) }
    var manualFor by remember { mutableStateOf<com.nuvio.tv.livetv.model.LiveChannel?>(null) }
    val pickerChannels by viewModel.pickerChannels.collectAsStateWithLifecycle()
    val displayChannels by viewModel.displayChannels.collectAsStateWithLifecycle()
    val logoByKey = remember(displayChannels) { displayChannels.associate { it.key to it.logo } }
    val use24h by viewModel.use24h.collectAsStateWithLifecycle()
    val newButton = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    val colors = NuvioTheme.colors
    val look by viewModel.look.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    // The Modern Interface (Settings > Live TV > Look): the approved Recordings board.
    val modern = com.nuvio.tv.livetv.ui.ModernLook.on

    val now = recordings.filter { it.isRecording }
    val done = recordings.filter { !it.isRecording }
    val entries = remember(done, posters) { groupRecorded(done, posters) }
    // A folder that's open, a move being chosen, and a whole folder being deleted.
    // Kept while a recording plays (Recordings leaves the screen), so Back returns to the folder.
    var openShowKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // A show's folder picked on a Home row card: open on it (also when the page comes back as it was).
    // The folder a Home card opened: Back from it returns to Home, not to the Recordings list.
    var launchedShowKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { RecordingsLaunch.takeShow()?.let { openShowKey = it; launchedShowKey = it } }
    val openShow = entries.firstOrNull { it.key == openShowKey } as? RecordedShow
    LaunchedEffect(openShow == null) {
        if (openShow == null) {
            // (Opened from Home: give the list a moment to be read before giving up on the folder.)
            if (openShowKey != null) kotlinx.coroutines.delay(1_500)
            openShowKey = null
            // Back from a folder: the highlight returns to the top of the Recorded tab.
            kotlinx.coroutines.delay(120)
            runCatching { first.requestFocus() }
        }
    }
    // The open folder's page, to hand it the highlight back.
    val folderFocus = remember { FocusRequester() }
    var movePick by remember { mutableStateOf<List<LiveTvRecording>?>(null) }
    var confirmDeleteShow by remember { mutableStateOf<RecordedShow?>(null) }
    val moving by viewModel.move.collectAsStateWithLifecycle()
    val optimization by viewModel.optimization.collectAsStateWithLifecycle()
    var showOptimization by remember(optimization) { mutableStateOf(true) }
    LaunchedEffect(optimization) {
        val shown = optimization
        if (shown?.cancellable == false) { kotlinx.coroutines.delay(10_000); showOptimization = false; viewModel.recorder.dismissOptimization(shown) }
    }
    val playNow: (LiveTvRecording) -> Unit = { rec ->
        // Nothing saved yet (it's still connecting): say so instead of an error.
        if (rec.durationSec <= 0) LiveTvNotice.show(
            rec.problem?.let { recContext.getString(R.string.iptv_rec_nothing_yet_problem, rec.title, it) }
                ?: recContext.getString(R.string.iptv_rec_nothing_yet_wait, rec.title)
        )
        else onPlay(viewModel.playUrl(rec), rec.title, posters[rec.id], rec.id, false)
    }
    // The tabs: Recorded first. Until one is picked, it opens on the first one that has anything.
    var pickedTab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(-1) }
    val hasSeries = seriesRules.isNotEmpty() || repeatRules.isNotEmpty()
    val tab = if (pickedTab >= 0) pickedTab else when {
        done.isNotEmpty() -> TAB_RECORDED
        schedules.isNotEmpty() -> TAB_SCHEDULED
        hasSeries -> TAB_SERIES
        else -> TAB_RECORDED
    }
    val tabHasItems = when (tab) {
        TAB_RECORDED -> entries.isNotEmpty()
        TAB_SCHEDULED -> schedules.isNotEmpty()
        else -> hasSeries
    }
    val tabReqs = remember { List(3) { FocusRequester() } }
    // Watch on the Recording now strip (Up from the list lands there).
    // Posters for the shows set to record (the recordings' own are looked up above).
    val titlePosters by viewModel.titlePosters.collectAsStateWithLifecycle()
    val scheduledGames by viewModel.scheduledGames.collectAsStateWithLifecycle()
    LaunchedEffect(schedules) { viewModel.loadScheduledGames(schedules) }
    LaunchedEffect(schedules, seriesRules, repeatRules) {
        viewModel.loadTitlePosters(
            schedules.map { RecordingsViewModel.TitleAsk(it.title, it.channel.name, !it.episode.isNullOrBlank()) } +
                seriesRules.filterNot { it.matchKeyword }.map { RecordingsViewModel.TitleAsk(it.title, it.channel.name, series = true) } +
                repeatRules.map { RecordingsViewModel.TitleAsk(it.title, it.channel.name) }
        )
    }
    fun posterOf(rec: LiveTvRecording): String? = posters[rec.id] ?: titlePosters[posterKey(rec.title)]
    // Backdrops and descriptions for the Modern Series rules tab's cards (board 49).
    val titleArt by viewModel.titleArt.collectAsStateWithLifecycle()
    if (modern) LaunchedEffect(seriesRules, repeatRules) {
        viewModel.loadTitleArt(
            seriesRules.filterNot { it.matchKeyword }.map { RecordingsViewModel.TitleAsk(it.title, it.channel.name, series = true) } +
                repeatRules.map { RecordingsViewModel.TitleAsk(it.title, it.channel.name) }
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.nuvio.tv.livetv.ui.LocalGuideDarkness provides look.guideInfoBackground
    ) {
    ModernWrap(modern) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            // The same background as the guide and Sports (Settings → Live TV → Guide & Sports Background).
            .then(if (modern) Modifier.muiScreenBackground() else Modifier.guideBackdrop(look.guideBackdrop))
    ) {
        // The guide's background: the theme's glow behind the top of the screen.
        if (!modern) com.nuvio.tv.livetv.ui.ThemeGlow(look.guideBackdrop, Modifier.fillMaxWidth().height(260.dp))
        Column(
            modifier = Modifier
                .fillMaxSize()
                // While a folder is open on top, nothing underneath can take the highlight: the
                // highlight can't move in here, and a key pressed while it's somehow in here
                // (it's hidden under the folder) sends it back to the folder instead.
                .focusProperties { enter = { if (openShowKey != null) androidx.compose.ui.focus.FocusRequester.Cancel else androidx.compose.ui.focus.FocusRequester.Default } }
                .focusGroup()
                .onPreviewKeyEvent { e ->
                    if (openShowKey == null) false
                    else {
                        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) runCatching { folderFocus.requestFocus() }
                        true
                    }
                }
                .then(if (modern) Modifier.muiPageFrame() else Modifier.padding(start = 56.dp, end = 48.dp, top = 32.dp))
        ) {
            // Up and Down take the page's rows one at a time: the top bar, Locked, each Recording now strip, the list
            // (the strip's Watch / Stop are at the far right, so the highlight used to jump over them).
            val steps = com.nuvio.tv.livetv.mui.rememberMuiSteps()
            if (modern) Box(Modifier.muiStep(steps, 0)) { com.nuvio.tv.livetv.record.MuiRecordingsHeader(
                tab = tab,
                doneCount = done.size,
                scheduledCount = schedules.size,
                seriesCount = seriesRules.size + repeatRules.size,
                freeText = storage.freeBytes.takeIf { it != Long.MAX_VALUE }?.let { androidx.compose.ui.res.stringResource(R.string.iptv_place_free, sizeLabel(it)) },
                tabReqs = tabReqs,
                newRequester = newButton,
                onTab = { pickedTab = it },
                onSettings = onOpenSettings,
                onNew = { pickingChannel = true },
            ) } else Row(verticalAlignment = Alignment.Bottom) {
                // Recordings settings; Up or Left from the page reaches it, the page keeps the first highlight.
                RecordingsGearButton(onClick = onOpenSettings)
                Spacer(Modifier.width(14.dp))
                LiveText(androidx.compose.ui.res.stringResource(R.string.home_rows_recordings_title), size = 30.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                val free = storage.freeBytes
                if (free != Long.MAX_VALUE) LiveText(
                    androidx.compose.ui.res.stringResource(R.string.iptv_place_free, sizeLabel(free)),
                    size = 15.sp,
                    color = colors.TextSecondary
                )
                Spacer(Modifier.width(18.dp))
                // Schedule by time or set a keyword rule for a channel.
                PillButton(
                    androidx.compose.ui.res.stringResource(R.string.iptv_rec_new_button),
                    primary = false,
                    modifier = Modifier.focusRequester(newButton),
                    onFocus = {},
                    onClick = { pickingChannel = true },
                    onMenu = { pickingChannel = true }
                )
            }
            Spacer(Modifier.height(if (modern) 18.dp else 20.dp))
            val hasLocked = lockedCount > 0 && com.nuvio.tv.livetv.parental.ParentalControls.enabled(liveSettings)
            if (hasLocked) {
                Box(Modifier.muiStep(steps, 1)) {
                    PillButton(
                        androidx.compose.ui.res.stringResource(R.string.iptv_guide_locked) + " ($lockedCount) · " +
                            androidx.compose.ui.res.stringResource(R.string.profile_pin_unlock_action),
                        primary = false,
                        onFocus = {},
                        onClick = { askPin = true },
                        onMenu = { askPin = true }
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
            if (recordings.isEmpty() && schedules.isEmpty() && seriesRules.isEmpty() && repeatRules.isEmpty()) {
                // Locked recordings are still recordings: the button above is all there is to say.
                if (!hasLocked) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LiveText(androidx.compose.ui.res.stringResource(R.string.iptv_rec_empty_title), size = 20.sp, weight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        LiveText(
                            androidx.compose.ui.res.stringResource(R.string.iptv_rec_empty_hint),
                            size = 14.sp, color = colors.TextSecondary, maxLines = 3
                        )
                    }
                }
                return@Column
            }

            // ---- Recording now: a thin strip each, above the tabs.
            if (now.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    now.take(2).forEachIndexed { i, rec ->
                        if (modern) Box(Modifier.muiStep(steps, 2 + i)) { MuiRecordingNow(
                            rec = rec,
                            nowMs = nowMs,
                            onWatch = { playNow(rec) },
                            onStop = { viewModel.stop(rec) },
                            onMenu = { menuFor = rec },
                        ) } else RecordingNowCard(
                            rec = rec,
                            nowMs = nowMs,
                            onWatch = { playNow(rec) },
                            onStop = { viewModel.stop(rec) },
                            onMenu = { menuFor = rec }
                        )
                    }
                    if (now.size > 2) {
                        LiveText(androidx.compose.ui.res.stringResource(R.string.iptv_rec_more_recording_now, now.size - 2), size = 13.sp, color = colors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // ---- Recorded · Scheduled · Series. Coming in from above or below lands on the tab you're on.
            if (!modern) Row(
                modifier = Modifier
                    .focusProperties { enter = { tabReqs[tab] } }
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RecordingsTab(androidx.compose.ui.res.stringResource(R.string.iptv_rec_tab_recorded), done.size, tab == TAB_RECORDED, Modifier.focusRequester(tabReqs[TAB_RECORDED])) { pickedTab = TAB_RECORDED }
                RecordingsTab(androidx.compose.ui.res.stringResource(R.string.iptv_rec_tab_scheduled), schedules.size, tab == TAB_SCHEDULED, Modifier.focusRequester(tabReqs[TAB_SCHEDULED])) { pickedTab = TAB_SCHEDULED }
                RecordingsTab(androidx.compose.ui.res.stringResource(R.string.iptv_rec_tab_series), seriesRules.size + repeatRules.size, tab == TAB_SERIES, Modifier.focusRequester(tabReqs[TAB_SERIES])) { pickedTab = TAB_SERIES }
            }
            if (!modern) Spacer(Modifier.height(18.dp))

            Box(Modifier.fillMaxWidth().weight(1f).then(if (modern) Modifier.muiStep(steps, 4, free = true) else Modifier)) {
                when (tab) {
                    TAB_RECORDED -> {
                        if (done.isEmpty()) {
                            if (!hasLocked) EmptyNote(androidx.compose.ui.res.stringResource(R.string.iptv_rec_empty_recorded))
                        } else if (modern) MuiRecordedTab(
                            entries = entries,
                            posters = posters,
                            titlePosters = titlePosters,
                            episodeNames = episodeNames,
                            about = about,
                            resumeTick = resumeTick,
                            isWatched = { viewModel.isWatched(it) },
                            resumeOf = { viewModel.resume(it) },
                            seriesRuleFor = { title -> seriesRules.firstOrNull { !it.matchKeyword && posterKey(it.title) == posterKey(title) } },
                            firstRequester = first,
                            onPlay = { rec ->
                                if (rec.status != RecordingStatus.FAILED) playNow(rec) else menuFor = rec
                            },
                            onMenu = { menuFor = it },
                            onOpenFolder = { openShowKey = it },
                            onSeriesOptions = { seriesMenu = it },
                            art = art,
                            onPlayFromStart = { rec -> onPlay(viewModel.playUrl(rec), rec.title, posters[rec.id], rec.id, true) },
                            onMove = if (storage.choices.size > 1) ({ recs -> movePick = recs }) else null,
                            onDelete = { confirmDelete = it },
                            onDeleteAll = { confirmDeleteShow = it },
                            onSeriesBackups = { seriesBackupMenu = it.id },
                            nextOf = { title ->
                                val ruleId = seriesRules.firstOrNull { !it.matchKeyword && posterKey(it.title) == posterKey(title) }?.id
                                if (ruleId == null) null else schedules.filter { it.seriesId == ruleId && it.startMs > System.currentTimeMillis() }.minOfOrNull { it.startMs }
                            },
                        )
                        else LazyVerticalGrid(
                            columns = GridCells.Fixed(POSTER_COLUMNS),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)
                        ) {
                            gridItems(entries, key = { it.key }) { entry ->
                                val isFirst = entry.key == entries.firstOrNull()?.key
                                when (entry) {
                                    is RecordedShow -> {
                                        val counts = remember(entry, resumeTick) {
                                            val st = entry.episodes.map { viewModel.isWatched(it) to viewModel.resume(it) }
                                            st.count { it.first } to st.count { !it.first && it.second == null }
                                        }
                                        RecordedFolderCard(
                                            show = entry,
                                            poster = entry.episodes.firstNotNullOfOrNull { posters[it.id] } ?: titlePosters[posterKey(entry.title)],
                                            watched = counts.first,
                                            fresh = counts.second,
                                            modifier = if (isFirst) Modifier.focusRequester(first) else Modifier,
                                            onClick = { openShowKey = entry.key },
                                            onMenu = { openShowKey = entry.key }
                                        )
                                    }
                                    is SingleRecording -> {
                                        val rec = entry.rec
                                        RecordedCard(
                                            rec = rec,
                                            poster = posterOf(rec),
                                            watched = resumeTick.let { viewModel.isWatched(rec) },
                                            resumeFraction = resumeTick.let { viewModel.resume(rec) }?.let { ms ->
                                                if (rec.durationSec > 0) (ms / 1000.0 / rec.durationSec).toFloat().coerceIn(0f, 1f) else null
                                            },
                                            modifier = if (isFirst) Modifier.focusRequester(first) else Modifier,
                                            onClick = {
                                                if (rec.status != RecordingStatus.FAILED) onPlay(viewModel.playUrl(rec), rec.title, posters[rec.id], rec.id, false)
                                                else menuFor = rec
                                            },
                                            onMenu = { menuFor = rec }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    TAB_SCHEDULED -> {
                        if (schedules.isEmpty()) EmptyNote(androidx.compose.ui.res.stringResource(R.string.iptv_rec_empty_scheduled))
                        else ScheduledByDay(
                            schedules = schedules,
                            posterOf = { scheduledGames[it.id] ?: titlePosters[posterKey(it.title)] },
                            channelLine = { withPlaylist(it.channel.name, it.channel.sourceId) },
                            noteOf = {
                                when {
                                    it.useCatchup -> viewModel.catchupNote(it)
                                    it.seriesId in keywordRuleIds && it.nextTryMs > 0L ->
                                        recContext.getString(R.string.iptv_keyword_recording_waiting)
                                    else -> null
                                }
                            },
                            badgeOf = {
                                when {
                                    it.seriesId in keywordRuleIds -> recContext.getString(R.string.iptv_keyword_recording_badge)
                                    it.seriesId != null -> recContext.getString(R.string.iptv_rec_tab_series)
                                    else -> null
                                }
                            },
                            use24h = use24h,
                            firstModifier = Modifier.focusRequester(first),
                            onClick = { scheduleMenu = it }
                        )
                    }
                    else -> {
                        if (!hasSeries) EmptyNote(androidx.compose.ui.res.stringResource(R.string.iptv_rec_empty_series))
                        else if (modern) MuiSeriesTab(
                            entries = seriesRules.map { MuiRuleEntry.Series(it) } + repeatRules.map { MuiRuleEntry.Repeat(it) },
                            titlePosters = titlePosters,
                            titleArt = titleArt,
                            schedules = schedules,
                            logoOf = { c -> if (logoByKey.containsKey(c.key)) logoByKey[c.key] else c.logo },
                            use24h = use24h,
                            firstRequester = first,
                            lineOf = { e ->
                                when (e) {
                                    is MuiRuleEntry.Series -> (when {
                                        e.rule.matchKeyword -> recContext.getString(R.string.iptv_keyword_recording_rule)
                                        e.rule.newOnly -> recContext.getString(R.string.iptv_rec_new_episodes)
                                        else -> recContext.getString(R.string.iptv_rec_all_episodes)
                                    }) + " · " + (if (e.rule.keepLast > 0) recContext.getString(R.string.iptv_rec_keep_last, e.rule.keepLast) else recContext.getString(R.string.iptv_rec_keep_all))
                                    is MuiRuleEntry.Repeat -> RepeatRule.daysLabel(recContext, e.rule.days) + " " + repeatTime(e.rule.minuteOfDay, use24h)
                                }
                            },
                            extraOf = { r ->
                                val pre = if (r.preMin >= 0) r.preMin else liveSettings.recordPreMinutes
                                val post = if (r.postMin >= 0) r.postMin else liveSettings.recordPostMinutes
                                listOf(
                                    if (pre == 0) recContext.getString(R.string.iptv_rec_pad_no_early) else recContext.getString(R.string.iptv_rec_pad_before, pre),
                                    if (post == 0) recContext.getString(R.string.iptv_rec_pad_no_extra) else recContext.getString(R.string.iptv_rec_pad_after, post),
                                ).joinToString(" · ")
                            },
                            recordedCount = { title -> done.count { posterKey(it.title) == posterKey(title) } },
                            backupCount = { r -> viewModel.scheduler.backupCopies(r).count { it.usable && !it.skipped } },
                            onRecorded = { title ->
                                val show = entries.firstOrNull { it is RecordedShow && posterKey(it.title) == posterKey(title) }
                                pickedTab = TAB_RECORDED
                                if (show != null) openShowKey = show.key
                            },
                            onOptions = { e ->
                                when (e) {
                                    is MuiRuleEntry.Series -> seriesMenu = e.rule
                                    is MuiRuleEntry.Repeat -> repeatMenu = e.rule
                                }
                            },
                            onStop = { e ->
                                when (e) {
                                    is MuiRuleEntry.Series -> viewModel.scheduler.removeSeries(e.rule.id)
                                    is MuiRuleEntry.Repeat -> viewModel.scheduler.removeRepeat(e.rule.id)
                                }
                            },
                            onBackups = { seriesBackupMenu = it.id },
                            onSchedule = { scheduleMenu = it },
                        )
                        else LazyVerticalGrid(
                            columns = GridCells.Fixed(POSTER_COLUMNS),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)
                        ) {
                            gridItems(seriesRules, key = { it.id }) { r ->
                                SeriesPosterCard(
                                    title = r.title,
                                    poster = if (r.matchKeyword) null else titlePosters[posterKey(r.title)],
                                    channelLogo = r.channel.logo,
                                    line = (when {
                                        r.matchKeyword -> recContext.getString(R.string.iptv_keyword_recording_rule)
                                        r.newOnly -> recContext.getString(R.string.iptv_rec_new_episodes)
                                        else -> recContext.getString(R.string.iptv_rec_all_episodes)
                                    }) + " · " +
                                        (if (r.keepLast > 0) recContext.getString(R.string.iptv_rec_keep_last, r.keepLast) else recContext.getString(R.string.iptv_rec_keep_all)) +
                                        (padLine(r)?.let { " · $it" } ?: ""),
                                    channel = withPlaylist(r.channel.name, r.channel.sourceId),
                                    modifier = if (r.id == seriesRules.first().id) Modifier.focusRequester(first) else Modifier,
                                    onClick = { seriesMenu = r }
                                )
                            }
                            // Repeating recordings set by hand (Schedule a Recording → Repeat).
                            gridItems(repeatRules, key = { it.id }) { r ->
                                SeriesPosterCard(
                                    title = r.title,
                                    poster = titlePosters[posterKey(r.title)],
                                    channelLogo = r.channel.logo,
                                    line = RepeatRule.daysLabel(androidx.compose.ui.platform.LocalContext.current, r.days) + " " + repeatTime(r.minuteOfDay, use24h),
                                    channel = withPlaylist(r.channel.name, r.channel.sourceId),
                                    modifier = if (seriesRules.isEmpty() && r.id == repeatRules.first().id) Modifier.focusRequester(first) else Modifier,
                                    onClick = { repeatMenu = r }
                                )
                            }
                        }
                    }
                }
            }
        }
        // An open folder: the show's page, over the tabs.
        openShow?.let { show ->
            RecordedShowPage(
                show = show,
                art = art,
                about = about,
                episodeNames = episodeNames,
                resumeTick = resumeTick,
                resumeOf = { viewModel.resume(it) },
                isWatched = { viewModel.isWatched(it) },
                onPlay = { playNow(it) },
                onMenu = { menuFor = it },
                onMarkAllWatched = { viewModel.markWatched(show.episodes); resumeTick++ },
                onMoveAll = if (storage.choices.size > 1) ({ movePick = show.episodes }) else null,
                onDeleteAll = { confirmDeleteShow = show },
                onClose = {
                    val leave = onLeave
                    if (leave != null && openShowKey != null && openShowKey == launchedShowKey) {
                        launchedShowKey = null
                        leave()
                    } else openShowKey = null
                },
                backdrop = look.guideBackdrop,
                pageFocus = folderFocus
            )
        }
        if (moving == null && showOptimization) optimization?.let { state ->
            Column(
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 28.dp).width(360.dp)
                    .clip(RoundedCornerShape(liveCorner())).background(com.nuvio.tv.livetv.ui.guideSurface())
                    .border(1.dp, com.nuvio.tv.livetv.ui.GuideGlassEdge, RoundedCornerShape(liveCorner())).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LiveText(androidx.compose.ui.platform.LocalContext.current.getString(R.string.iptv_recording_optimization_heading), size = 14.sp, weight = FontWeight.Bold)
                LiveText(state.title, size = 13.sp, color = colors.TextSecondary)
                LiveText(state.message + (state.progress?.let { " · $it%" } ?: ""), size = 12.sp, color = colors.TextTertiary)
                state.progress?.let { ProgressLine(it / 100f, colors.Secondary, Modifier.fillMaxWidth()) }
                if (state.cancellable) LiveText(androidx.compose.ui.res.stringResource(R.string.iptv_rec_optimization_cancel_hint), size = 12.sp, color = colors.TextTertiary)
            }
        }
        // A move between drives: what's moving and how far along.
        moving?.let { m ->
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 48.dp, bottom = 28.dp)
                    .width(340.dp)
                    .clip(RoundedCornerShape(liveCorner()))
                    .background(com.nuvio.tv.livetv.ui.guideSurface())
                    .border(1.dp, com.nuvio.tv.livetv.ui.GuideGlassEdge, RoundedCornerShape(liveCorner()))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LiveText(
                    (if (m.stopping) androidx.compose.ui.res.stringResource(R.string.iptv_od_moving_stopping) else androidx.compose.ui.res.stringResource(R.string.iptv_rec_moving_title)) +
                        if (m.count > 1) androidx.compose.ui.res.stringResource(R.string.iptv_rec_moving_count, m.index, m.count) else "",
                    size = 14.sp, weight = FontWeight.Bold
                )
                LiveText(m.title, size = 13.sp, color = colors.TextSecondary)
                ProgressLine(if (m.totalBytes > 0) m.doneBytes.toFloat() / m.totalBytes else 0f, colors.Secondary, Modifier.fillMaxWidth())
                LiveText(androidx.compose.ui.res.stringResource(R.string.iptv_rec_size_of, sizeLabel(m.doneBytes), sizeLabel(m.totalBytes)), size = 12.sp, color = colors.TextTertiary)
                LiveText(
                    if (m.stopping) (if (m.network) androidx.compose.ui.res.stringResource(R.string.iptv_rec_moving_stops_when_done) else androidx.compose.ui.res.stringResource(R.string.iptv_rec_moving_stopping_ellipsis))
                    else androidx.compose.ui.res.stringResource(R.string.iptv_rec_moving_stop_hint),
                    size = 12.sp, color = colors.TextTertiary
                )
            }
        }
    }
    }
    }
    val anything = recordings.isNotEmpty() || schedules.isNotEmpty() || seriesRules.isNotEmpty() || repeatRules.isNotEmpty()
    LaunchedEffect(anything) {
        kotlinx.coroutines.delay(120)
        // A folder open (back from watching one of its episodes): the folder keeps the highlight.
        if (openShowKey != null) return@LaunchedEffect
        // The top of the tab that's open; its tab when it's empty; nothing yet: New Recording.
        runCatching {
            when {
                !anything -> newButton.requestFocus()
                tabHasItems -> first.requestFocus()
                else -> tabReqs[tab].requestFocus()
            }
        }
    }
    scheduleMenu?.let { s ->
        RecordingActionDialog(
            title = s.title,
            detail = s.channel.name + " · " + dateLabel(recContext, s.startMs) +
                (playlistOf(s.channel.sourceId)?.let { "\n" + recContext.getString(R.string.iptv_rec_from_playlist, it) } ?: ""),
            actions = listOf(
                androidx.compose.ui.res.stringResource(R.string.iptv_rec_cancel_recording) to { scheduleMenu = null; viewModel.scheduler.cancel(s.id) },
                androidx.compose.ui.res.stringResource(R.string.iptv_od_fix_match) to { scheduleMenu = null; fixMatchFor = s.title to (if (s.episode.isNullOrBlank()) null else true) },
                androidx.compose.ui.res.stringResource(R.string.action_close) to { scheduleMenu = null }
            ),
            onDismiss = { scheduleMenu = null }
        )
    }
    // A series: stop it, or choose how many episodes to keep (its own list, so Stop is never
    // pushed off the bottom by the keep choices).
    seriesMenu?.let { r ->
        val ruleDetail = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_rule_detail, r.channel.name)
            else recContext.getString(if (r.newOnly) R.string.iptv_rec_series_detail_new else R.string.iptv_rec_series_detail_all, r.channel.name)
        val stopLabel = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_stop) else recContext.getString(R.string.iptv_rec_stop_series)
        val keepLabel = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_keep) else recContext.getString(R.string.iptv_rec_episodes_to_keep)
        // Backup channels: the same channel in other playlists, for when catch-up fails here.
        var backupCopies by remember(r.id) { mutableStateOf<List<SeriesBackupCopy>?>(null) }
        LaunchedEffect(r) { if (!r.matchKeyword) backupCopies = runCatching { viewModel.scheduler.backupCopies(r) }.getOrNull() }
        val usableBackups = backupCopies.orEmpty().filter { it.usable && !it.skipped }
        val backupState = when {
            r.backupsOff -> recContext.getString(R.string.iptv_series_backup_off)
            backupCopies == null -> recContext.getString(R.string.iptv_series_backup_automatic)
            usableBackups.isEmpty() -> recContext.getString(R.string.iptv_series_backup_none)
            else -> recContext.getString(R.string.iptv_series_backup_automatic_count, usableBackups.size)
        }
        val backupLine = when {
            r.matchKeyword -> null
            r.backupsOff -> recContext.getString(R.string.iptv_series_backup_detail_off)
            usableBackups.isNotEmpty() -> recContext.getString(R.string.iptv_series_backup_detail, usableBackups.first().playlistName)
            else -> null
        }
        RecordingActionDialog(
            title = r.title,
            detail = (playlistOf(r.channel.sourceId)?.let { recContext.getString(R.string.iptv_rec_from_playlist, it) + "\n" } ?: "") + ruleDetail +
                (backupLine?.let { "\n$it" } ?: ""),
            actions = buildList {
                add(stopLabel to { seriesMenu = null; viewModel.scheduler.removeSeries(r.id) })
                if (!r.matchKeyword) add(recContext.getString(if (r.newOnly) R.string.iptv_rec_record_new_only else R.string.iptv_rec_record_all) to {
                    seriesMenu = null; viewModel.scheduler.setNewOnly(r.id, !r.newOnly)
                })
                add((if (r.keepLast == 0) recContext.getString(R.string.iptv_rec_keep_label_all, keepLabel)
                    else recContext.getString(R.string.iptv_rec_keep_label_last, keepLabel, r.keepLast)) to { seriesMenu = null; seriesKeepMenu = r })
                add(recContext.getString(R.string.iptv_rec_start_early_label,
                    if (r.preMin < 0) recContext.getString(R.string.iptv_rec_default_value, minLabel(liveSettings.recordPreMinutes)) else minLabel(r.preMin)) to {
                    seriesMenu = null; seriesPadMenu = r to "pre"
                })
                add(recContext.getString(R.string.iptv_rec_keep_after_label,
                    if (r.postMin < 0) recContext.getString(R.string.iptv_rec_default_value, minLabel(liveSettings.recordPostMinutes)) else minLabel(r.postMin)) to {
                    seriesMenu = null; seriesPadMenu = r to "post"
                })
                if (!r.matchKeyword) add(recContext.getString(R.string.iptv_series_backup_row, backupState) to {
                    seriesMenu = null; seriesBackupMenu = r.id
                })
                if (!r.matchKeyword) add(recContext.getString(R.string.iptv_od_fix_match) to { seriesMenu = null; fixMatchFor = r.title to true })
                add(recContext.getString(R.string.action_close) to { seriesMenu = null })
            },
            onDismiss = { seriesMenu = null }
        )
    }
    repeatMenu?.let { r ->
        RecordingActionDialog(
            title = r.title,
            detail = (playlistOf(r.channel.sourceId)?.let { recContext.getString(R.string.iptv_rec_from_playlist, it) + "\n" } ?: "") +
                recContext.getString(R.string.iptv_rec_repeat_detail, r.channel.name, RepeatRule.daysLabel(recContext, r.days), repeatTime(r.minuteOfDay, use24h)),
            actions = listOf(
                recContext.getString(R.string.iptv_rec_stop_repeating) to { repeatMenu = null; viewModel.scheduler.removeRepeat(r.id) },
                recContext.getString(R.string.action_close) to { repeatMenu = null }
            ),
            onDismiss = { repeatMenu = null }
        )
    }
    val backupRule = seriesBackupMenu?.let { id -> seriesRules.firstOrNull { it.id == id } }
    if (seriesBackupMenu != null && backupRule == null) LaunchedEffect(seriesBackupMenu) { seriesBackupMenu = null }
    backupRule?.let { r ->
        val id = r.id
        var copies by remember(id) { mutableStateOf<List<SeriesBackupCopy>?>(null) }
        // Again after each tick, so the list shows what's used now.
        LaunchedEffect(r) { copies = runCatching { viewModel.scheduler.backupCopies(r) }.getOrDefault(emptyList()) }
        val check = "  ✓"
        RecordingActionDialog(
            title = recContext.getString(R.string.iptv_series_backup_title),
            detail = recContext.getString(R.string.iptv_series_backup_help, r.title, playlistOf(r.channel.sourceId) ?: r.channel.name),
            actions = buildList {
                add((recContext.getString(R.string.iptv_series_backup_automatic) + if (!r.backupsOff) check else "") to {
                    viewModel.scheduler.setBackupsOff(r.id, false)
                })
                add((recContext.getString(R.string.iptv_series_backup_off) + if (r.backupsOff) check else "") to {
                    viewModel.scheduler.setBackupsOff(r.id, true)
                })
                val list = copies
                if (list != null && list.isEmpty()) {
                    add(recContext.getString(R.string.iptv_series_backup_none_found) to {})
                }
                var n = 0
                list.orEmpty().forEach { c ->
                    val name = c.channel.name + " · " + c.playlistName
                    if (c.usable) {
                        n++
                        val used = !r.backupsOff && !c.skipped
                        add(("$n. $name" + if (used) check else "") to {
                            viewModel.scheduler.setBackupUsed(r.id, com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(c.channel.key), !used)
                        })
                    } else {
                        add(recContext.getString(R.string.iptv_series_backup_no_catchup, name) to {
                            LiveTvNotice.show(recContext.getString(R.string.iptv_series_backup_no_catchup_notice))
                        })
                    }
                }
                add(recContext.getString(R.string.iptv_series_backup_close) to { seriesBackupMenu = null })
            },
            onDismiss = { seriesBackupMenu = null }
        )
    }
    seriesPadMenu?.let { (r, which) ->
        val pre = which == "pre"
        val current = if (pre) r.preMin else r.postMin
        val default = if (pre) liveSettings.recordPreMinutes else liveSettings.recordPostMinutes
        val choices = if (pre) listOf(0, 1, 2, 5, 10, 15, 30) else listOf(0, 2, 5, 10, 15, 20, 30, 45, 60)
        RecordingActionDialog(
            title = recContext.getString(if (pre) R.string.iptv_rec_start_early else R.string.iptv_rec_keep_after),
            detail = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_padding_help)
                else recContext.getString(if (pre) R.string.iptv_rec_pad_detail_pre else R.string.iptv_rec_pad_detail_post, r.title),
            actions = (listOf(-1) + choices).map { m ->
                val label = (if (m < 0) recContext.getString(R.string.iptv_rec_default_value, minLabel(default)) else minLabel(m)) + if (current == m) "  ✓" else ""
                label to {
                    seriesPadMenu = null
                    if (pre) viewModel.scheduler.setPadding(r.id, m, r.postMin) else viewModel.scheduler.setPadding(r.id, r.preMin, m)
                }
            },
            onDismiss = { seriesPadMenu = null }
        )
    }
    seriesKeepMenu?.let { r ->
        RecordingActionDialog(
            title = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_keep) else recContext.getString(R.string.iptv_rec_episodes_to_keep),
            detail = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_retention_help)
                else recContext.getString(R.string.iptv_rec_keep_detail, r.title),
            actions = listOf(0, 1, 3, 5, 10).map { n ->
                val label = (when {
                    n != 0 -> recContext.getString(R.string.iptv_rec_keep_the_last, n)
                    r.matchKeyword -> recContext.getString(R.string.iptv_keyword_recording_keep_all)
                    else -> recContext.getString(R.string.iptv_rec_keep_all_episodes)
                }) + if (r.keepLast == n) "  ✓" else ""
                label to { seriesKeepMenu = null; viewModel.scheduler.setKeep(r.id, n) }
            },
            onDismiss = { seriesKeepMenu = null }
        )
    }

    menuFor?.let { rec ->
        val scanLabel = androidx.compose.ui.res.stringResource(R.string.iptv_dvr_scan_action)
        val renameLabel = androidx.compose.ui.res.stringResource(R.string.iptv_rec_rename)
        val actions = buildList<Pair<String, () -> Unit>> {
            if (optimization?.id == rec.id && optimization?.cancellable == true) add(
                androidx.compose.ui.platform.LocalContext.current.getString(R.string.iptv_recording_optimization_cancel) to {
                    menuFor = null; viewModel.recorder.cancelOptimization(rec.id)
                }
            )
            if (rec.status != RecordingStatus.FAILED) {
                val resumeAt = viewModel.resume(rec)
                add(recContext.getString(if (resumeAt != null) R.string.detail_btn_resume else R.string.iptv_od_play) to { menuFor = null; onPlay(viewModel.playUrl(rec), rec.title, posters[rec.id], rec.id, false) })
                if (resumeAt != null) add(recContext.getString(R.string.iptv_rec_play_from_beginning) to { menuFor = null; onPlay(viewModel.playUrl(rec), rec.title, posters[rec.id], rec.id, true) })
            }
            // Another TV's recording is stopped on that TV.
            if (rec.isRecording && !rec.fromOtherTv) add(recContext.getString(R.string.iptv_rec_stop_recording) to { menuFor = null; viewModel.stop(rec) })
            if (!rec.isRecording && rec.status != RecordingStatus.FAILED) {
                if (viewModel.isWatched(rec)) add(recContext.getString(R.string.iptv_rec_mark_unwatched) to { menuFor = null; viewModel.markUnwatched(listOf(rec)); resumeTick++ })
                else add(recContext.getString(R.string.iptv_rec_mark_watched) to { menuFor = null; viewModel.markWatched(listOf(rec)); resumeTick++ })
                if (storage.choices.size > 1) add(recContext.getString(R.string.iptv_rec_move_to) to { menuFor = null; movePick = listOf(rec) })
                // Never removed by "Delete recordings after" (Settings › Live TV › Recordings).
                if (!rec.fromOtherTv) add((recContext.getString(R.string.iptv_rec_keep_forever) + if (rec.keepForever) "  ✓" else "") to {
                    menuFor = null; viewModel.setKeepForever(rec, !rec.keepForever)
                })
            }
            add(recContext.getString(R.string.iptv_rec_information) to { menuFor = null; infoFor = rec })
            if (liveSettings.detectCommercials && !rec.fromOtherTv && rec.status == RecordingStatus.DONE && !rec.commercialScanPending)
                add(scanLabel to { menuFor = null; viewModel.requestCommercialScan(rec) })
            if (!rec.isRecording) add(renameLabel to { menuFor = null; renameFor = rec })
            // Wrong poster or artwork (a film instead of the show, the US version of a UK show):
            // pick the right one; it's used for every recording of this show.
            if (!com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(rec.channelName, rec.title))
                add(recContext.getString(R.string.iptv_od_fix_match) to { menuFor = null; fixMatchFor = rec.title to (if (rec.episode.isNullOrBlank()) null else true) })
            add(recContext.getString(R.string.action_delete) to { menuFor = null; confirmDelete = rec })
        }
        RecordingActionDialog(title = rec.title, detail = rec.problem, actions = actions, onDismiss = { menuFor = null })
    }
    fixMatchFor?.let { (title, series) ->
        val fix = viewModel.fixFor(title)
        com.nuvio.tv.livetv.ui.FixMatchDialog(
            title = title,
            initialQuery = fix?.meta?.name ?: com.nuvio.tv.livetv.ui.LiveTvSearchBridge.cleanTitle(title).ifBlank { title },
            initialSeries = series,
            scopeNote = recContext.getString(R.string.iptv_rec_fix_match_scope),
            hasFix = fix != null,
            current = com.nuvio.tv.livetv.data.TitleMatchFixes.currentOf(fix),
            search = { q, kind, year -> viewModel.searchMatches(q, kind, year) },
            onPick = { c -> fixMatchFor = null; viewModel.setMatch(title, c) },
            onReset = { fixMatchFor = null; viewModel.setMatch(title, null) },
            onDismiss = { fixMatchFor = null }
        )
    }

    renameFor?.let { rec ->
        RecordingRenameDialog(rec, onDismiss = { renameFor = null }, onSave = { viewModel.rename(rec, it) })
    }
    // Move To while a move is going on: stop it, or let it carry on.
    if (movePick != null && moving != null) {
        val m = moving!!
        RecordingActionDialog(
            title = recContext.getString(R.string.iptv_rec_moving_title),
            detail = (if (m.count > 1) recContext.getString(R.string.iptv_rec_moving_detail_count, m.title, m.index, m.count, sizeLabel(m.doneBytes), sizeLabel(m.totalBytes))
                else recContext.getString(R.string.iptv_rec_moving_detail, m.title, sizeLabel(m.doneBytes), sizeLabel(m.totalBytes))) +
                if (m.network) recContext.getString(R.string.iptv_rec_moving_detail_network) else "",
            actions = (if (m.stopping) emptyList<Pair<String, () -> Unit>>() else listOf(recContext.getString(R.string.iptv_od_moving_stop) to { movePick = null; viewModel.stopMove() })) +
                listOf(recContext.getString(R.string.iptv_od_moving_keep) to { movePick = null }),
            onDismiss = { movePick = null }
        )
    } else movePick?.let { recs ->
        val here = recs.mapNotNull { storage.idOf(it) }.distinct()
        val current = storage.currentId
        // Each drive once: a drive moves recordings into the folder chosen for it (Save Recordings To).
        val allPlaces = storage.places
        fun placeName(p: RecordingStorage.Place, c: RecordingStorage.Choice): String =
            RecordingStorage.folderName(c)?.let { p.label + " › " + it } ?: p.label
        val nowOn = here.singleOrNull()?.let { id ->
            allPlaces.firstNotNullOfOrNull { p -> p.all.firstOrNull { it.id == id }?.let { placeName(p, it) } }
        }
        val places = allPlaces.filter { p -> val c = p.choice; c != null && recs.any { storage.idOf(it) != c.id } }
        RecordingActionDialog(
            title = if (recs.size == 1) recContext.getString(R.string.iptv_rec_move_title_one, recs.first().title)
                else recContext.getString(R.string.iptv_rec_move_title_many, recs.size),
            detail = listOfNotNull(
                nowOn?.let { recContext.getString(R.string.iptv_move_now_on, it) },
                recContext.getString(R.string.iptv_rec_move_detail)
            ).joinToString(" "),
            actions = places.map { p ->
                val c = p.choice!!
                val parts = ArrayList<String>()
                parts += p.label
                if (!(c.isNetwork && c.totalBytes <= 0)) parts += recContext.getString(R.string.iptv_place_free, RecordingStorage.sizeLabel(c.freeBytes))
                if (p.isDrive) parts += RecordingStorage.folderName(c)?.let { recContext.getString(R.string.iptv_move_into_folder, it) }
                    ?: if (c.isFolder) recContext.getString(R.string.iptv_move_into_folder, recContext.getString(R.string.iptv_place_top_of_drive).lowercase()) else recContext.getString(R.string.iptv_move_into_app_folder)
                if (c.id == current) parts += recContext.getString(R.string.iptv_move_new_ones_go_here)
                parts.joinToString(" · ") to { movePick = null; viewModel.moveTo(recs, c) }
            } + listOf(recContext.getString(R.string.action_cancel) to { movePick = null }),
            onDismiss = { movePick = null }
        )
    }
    confirmDeleteShow?.let { show ->
        RecordingActionDialog(
            title = recContext.getString(R.string.iptv_rec_delete_all_title, show.title),
            detail = recContext.getString(R.string.iptv_rec_delete_all_detail, show.episodes.size),
            actions = listOf(
                recContext.getString(R.string.action_cancel) to { confirmDeleteShow = null },
                recContext.getString(R.string.iptv_rec_delete_all) to { confirmDeleteShow = null; show.episodes.forEach { viewModel.delete(it) } }
            ),
            onDismiss = { confirmDeleteShow = null }
        )
    }
    if (askPin) {
        var wrongPins by remember { mutableStateOf(0) }
        val pageName = androidx.compose.ui.res.stringResource(R.string.home_rows_recordings_title)
        com.nuvio.tv.livetv.mui.MuiPinDialog(
            title = androidx.compose.ui.res.stringResource(R.string.iptv_guide_pin_locked_title, pageName),
            confirmLabel = androidx.compose.ui.res.stringResource(R.string.profile_pin_unlock_action),
            wrongCount = wrongPins,
            onDone = { pin ->
                if (com.nuvio.tv.livetv.parental.ParentalControls.unlockRecordings(pin, liveSettings)) askPin = false else wrongPins++
            },
            onClose = { askPin = false },
        )
    }
    if (pickingChannel) ManualRecordingChannelPicker(
        channels = pickerChannels,
        onPick = { ch -> pickingChannel = false; manualFor = ch },
        onDismiss = { pickingChannel = false }
    )
    manualFor?.let { ch ->
        ManualRecordingDialog(
            channel = ch,
            use24h = use24h,
            onSchedule = { title, start, stop, days -> manualFor = null; viewModel.scheduleManual(ch, title, start, stop, days) },
            onKeyword = { keyword ->
                viewModel.scheduler.addKeyword(ch, keyword).also { if (it == KeywordRecordingResult.ADDED) pickedTab = TAB_SERIES }
            },
            onDismiss = { manualFor = null }
        )
    }
    infoFor?.let { picked ->
        // Live: a recording still going keeps its size and length up to date.
        val rec = recordings.firstOrNull { it.id == picked.id } ?: picked
        RecordingInfoDialog(rec, savedOnLabel(recContext, storage, rec.dir), playlistOf(rec.channelKey.substringBefore('|')), about = recordingAbout(rec, about), onDismiss = { infoFor = null })
    }
    confirmDelete?.let { rec ->
        RecordingActionDialog(
            title = recContext.getString(R.string.iptv_rec_delete_title, rec.title),
            detail = recContext.getString(if (rec.isRecording) R.string.iptv_rec_delete_detail_recording else R.string.iptv_rec_delete_detail),
            actions = listOf(
                recContext.getString(R.string.action_cancel) to { confirmDelete = null },
                recContext.getString(R.string.action_delete) to { confirmDelete = null; viewModel.delete(rec) }
            ),
            onDismiss = { confirmDelete = null }
        )
    }
}

@Composable
internal fun SectionTitle(text: String, color: Color = NuvioTheme.colors.TextSecondary) {
    LiveText(
        text.uppercase(),
        size = 13.sp,
        weight = FontWeight.Bold,
        color = color,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}

@Composable
private fun EmptyNote(text: String) {
    LiveText(text, size = 14.sp, color = NuvioTheme.colors.TextTertiary, modifier = Modifier.padding(top = 4.dp))
}

/** A card's look: the guide's tile color, the theme's focus color and ring when highlighted. */
@Composable
internal fun cardColors(focused: Boolean): Pair<Color, Color> {
    val colors = NuvioTheme.colors
    return (if (focused) colors.FocusBackground else com.nuvio.tv.livetv.ui.guideSurface()) to
        (if (focused) colors.FocusRing else com.nuvio.tv.livetv.ui.GuideGlassEdge)
}

/**
 * A recording's picture, like Nuvio's landscape cards: the show's backdrop with its title logo
 * over the bottom (or the title in text when there's no logo). With no backdrop found, the
 * channel's logo on the tile color, with the title under it.
 */
@Composable
internal fun ArtThumb(
    art: RecordingArt?,
    channelLogo: String?,
    title: String,
    modifier: Modifier,
    /** Smaller title and logo (the Recording Now card). */
    compact: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(liveCorner()))
            .background(com.nuvio.tv.livetv.ui.guideSurfaceVariant())
    ) {
        if (art?.backdrop != null) {
            AsyncImage(
                model = art.backdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Darker toward the bottom, so the logo and the progress bar stand out.
            Box(
                Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.8f)
                    )
                )
            )
            if (art.logo != null) {
                AsyncImage(
                    model = art.logo,
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 12.dp, end = 12.dp, bottom = if (compact) 10.dp else 16.dp)
                        .fillMaxWidth(if (compact) 0.75f else 0.6f)
                        .fillMaxHeight(0.36f)
                )
            } else {
                LiveText(
                    title,
                    size = if (compact) 13.sp else 17.sp,
                    weight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 12.dp, end = 12.dp, bottom = if (compact) 10.dp else 16.dp)
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (channelLogo != null) {
                    AsyncImage(
                        model = channelLogo,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(0.5f).height(if (compact) 36.dp else 52.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                }
                LiveText(
                    title,
                    size = if (compact) 13.sp else 15.sp,
                    weight = FontWeight.SemiBold,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 2,
                    align = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
        content()
    }
}

@Composable
private fun RecTag() {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(LIVE_RED)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        LiveText("REC", size = 12.sp, weight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
internal fun ProgressLine(fraction: Float, color: Color, modifier: Modifier) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.18f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(color))
    }
}

/** What's recording now, as a thin strip: REC, title, channel and times, how far along, Watch and Stop. */
@Composable
private fun RecordingNowCard(
    rec: LiveTvRecording,
    nowMs: Long,
    onWatch: () -> Unit,
    onStop: () -> Unit,
    onMenu: () -> Unit
) {
    val colors = NuvioTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val shape = RoundedCornerShape(liveCorner())
    var watchFocused by remember { mutableStateOf(false) }
    var stopFocused by remember { mutableStateOf(false) }
    val (bg, ring) = cardColors(watchFocused || stopFocused)
    val use24h = com.nuvio.tv.livetv.mui.Mui.use24h
    val time = remember(use24h) { SimpleDateFormat(if (use24h) "HH:mm" else "h:mm a", Locale.getDefault()) }
    val from = rec.programStartMs.takeIf { it > 0 } ?: rec.startedAtMs
    val to = rec.programStopMs.takeIf { it > 0 } ?: rec.stopAtMs
    val fraction = recordingProgress(rec, nowMs)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(shape)
            .background(bg)
            .border(2.dp, ring, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RecTag()
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LiveText(rec.title + (rec.episode?.let { " · $it" } ?: ""), size = 16.sp, weight = FontWeight.Bold, marquee = watchFocused || stopFocused)
            val status = when {
                rec.durationSec <= 0 -> rec.problem?.let { androidx.compose.ui.res.stringResource(R.string.iptv_rec_starting_problem, it) }
                    ?: androidx.compose.ui.res.stringResource(R.string.iptv_rec_starting)
                else -> androidx.compose.ui.res.stringResource(R.string.iptv_rec_duration_recorded, durationLabel(context, rec.durationSec)) + (rec.problem?.let { " · $it" } ?: "")
            }
            LiveText(
                listOf(rec.channelName, time.format(Date(from)) + " – " + time.format(Date(to)), status).joinToString(" · "),
                size = 13.sp,
                color = colors.TextSecondary
            )
        }
        Spacer(Modifier.width(14.dp))
        ProgressLine(fraction, LIVE_RED, Modifier.width(140.dp))
        Spacer(Modifier.width(16.dp))
        PillButton(androidx.compose.ui.res.stringResource(R.string.iptv_rec_watch), primary = true, onFocus = { watchFocused = it }, onClick = onWatch, onMenu = onMenu)
        Spacer(Modifier.width(10.dp))
        PillButton(androidx.compose.ui.res.stringResource(R.string.iptv_rec_stop), primary = false, onFocus = { stopFocused = it }, onClick = onStop, onMenu = onMenu)
    }
}

@Composable
internal fun PillButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onFocus: (Boolean) -> Unit,
    onClick: () -> Unit,
    onMenu: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(50)
    val bg = when {
        primary -> colors.Secondary
        focused -> colors.FocusBackground
        else -> com.nuvio.tv.livetv.ui.guideSurfaceVariant()
    }
    val fg = if (primary) colors.OnSecondary else colors.TextPrimary
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .background(bg)
            .border(2.dp, if (focused) colors.FocusRing else com.nuvio.tv.livetv.ui.GuideGlassEdge, shape)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onMenu(); true } else false
            }
            .okTapOrHold(onTap = onClick, onHold = onMenu)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onMenu
            )
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        LiveText(label, size = 16.sp, weight = FontWeight.SemiBold, color = fg)
    }
}

/** A round gear button the height of [PillButton], in the same look. */
@Composable
private fun RecordingsGearButton(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val settingsDescription = androidx.compose.ui.res.stringResource(R.string.iptv_rec_settings_cd)
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (focused) colors.FocusBackground else com.nuvio.tv.livetv.ui.guideSurfaceVariant())
            .border(2.dp, if (focused) colors.FocusRing else com.nuvio.tv.livetv.ui.GuideGlassEdge, androidx.compose.foundation.shape.CircleShape)
            .semantics { contentDescription = settingsDescription }
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        androidx.tv.material3.Icon(
            androidx.compose.material.icons.Icons.Default.Settings,
            contentDescription = null,
            tint = colors.TextPrimary,
            modifier = Modifier.size(22.dp)
        )
    }
}

internal const val TAB_RECORDED = 0
internal const val TAB_SCHEDULED = 1
internal const val TAB_SERIES = 2
/** Posters across a row in the Recorded and Series tabs. */
private const val POSTER_COLUMNS = 6

/** The same title written a little differently ("The Chase", "the chase ") finds the same poster. */
internal fun posterKey(title: String): String = title.trim().lowercase(Locale.ROOT).replace(WHITE_SPACE_RUN, " ")

/** Recorded, Scheduled or Series: the one you're on filled in, the highlight its own ring. Highlighting it opens it. */
@Composable
internal fun RecordingsTab(label: String, count: Int, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val accent = colors.Secondary
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(shape)
            .background(
                when {
                    selected -> accent
                    focused -> colors.FocusBackground
                    else -> Color.Transparent
                }
            )
            .border(
                2.dp,
                when {
                    focused -> colors.FocusRing
                    else -> Color.Transparent
                },
                shape
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused && !selected) onSelect()
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onSelect
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiveText(
            label,
            size = 17.sp,
            weight = FontWeight.SemiBold,
            color = when {
                selected -> colors.OnSecondary
                focused -> colors.TextPrimary
                else -> colors.TextSecondary
            }
        )
        if (count > 0) {
            Spacer(Modifier.width(8.dp))
            LiveText("$count", size = 14.sp, color = if (selected) colors.OnSecondary.copy(alpha = 0.8f) else colors.TextTertiary)
        }
    }
}

/**
 * A show's portrait poster, like the guide's. With no poster found, the channel's logo on the
 * tile color with the title under it.
 */
@Composable
internal fun PosterThumb(
    poster: String?,
    channelLogo: String?,
    title: String,
    modifier: Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(liveCorner()))
            .background(com.nuvio.tv.livetv.ui.guideSurfaceVariant())
    ) {
        if (poster != null) {
            AsyncImage(
                model = poster,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // A little darker at the bottom, so the progress bar and labels stand out.
            Box(
                Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.7f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.6f)
                    )
                )
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (channelLogo != null) {
                    AsyncImage(
                        model = channelLogo,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(0.7f).height(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                }
                LiveText(
                    title,
                    size = 14.sp,
                    weight = FontWeight.SemiBold,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 3,
                    align = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
        content()
    }
}

/** A series (or a repeating recording) set to record: its poster, then the title and how it records. */
@Composable
private fun SeriesPosterCard(
    title: String,
    poster: String?,
    channelLogo: String?,
    line: String,
    channel: String,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(liveCorner())
    Column(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onClick(); true } else false
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onClick
            ),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        PosterThumb(
            poster, channelLogo, title,
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .border(2.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
        )
        LiveText(title, size = 14.sp, weight = FontWeight.SemiBold, marquee = focused)
        LiveText(line, size = 12.sp, color = colors.TextSecondary)
        LiveText(channel, size = 12.sp, color = colors.TextTertiary)
    }
}

/**
 * Scheduled: a heading for each day ("Today · Sat 21 Nov"), then that day's shows in time order.
 * Left and Right jump to the previous or next day.
 */
@Composable
private fun ScheduledByDay(
    schedules: List<RecordingSchedule>,
    posterOf: (RecordingSchedule) -> String?,
    channelLine: (RecordingSchedule) -> String,
    noteOf: (RecordingSchedule) -> String?,
    badgeOf: (RecordingSchedule) -> String?,
    use24h: Boolean,
    firstModifier: Modifier,
    onClick: (RecordingSchedule) -> Unit
) {
    val days = remember(schedules) {
        schedules.sortedBy { it.startMs }.groupBy { dayStartOf(it.startMs) }.toList()
    }
    // Where each day's heading sits in the list, and the highlight for its first show.
    val headerIndex = remember(days) {
        var i = 0
        days.map { (_, list) -> i.also { i += 1 + list.size } }
    }
    val dayReqs = remember(days.size) { List(days.size) { FocusRequester() } }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val time = remember(use24h) { SimpleDateFormat(if (use24h) "HH:mm" else "h:mm a", Locale.getDefault()) }
    fun jumpTo(day: Int) {
        if (day !in days.indices) return
        scope.launch {
            runCatching { listState.animateScrollToItem(headerIndex[day]) }
            kotlinx.coroutines.delay(60)
            runCatching { dayReqs[day].requestFocus() }
        }
    }
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)
    ) {
        days.forEachIndexed { d, (dayStart, list) ->
            item(key = "day:$dayStart") {
                LiveText(
                    dayHeading(androidx.compose.ui.platform.LocalContext.current, dayStart),
                    size = 15.sp,
                    weight = FontWeight.Bold,
                    color = NuvioTheme.colors.TextSecondary,
                    modifier = Modifier.padding(top = if (d == 0) 0.dp else 14.dp, bottom = 2.dp)
                )
            }
            items(list, key = { it.id }) { s ->
                val isFirstOfDay = s.id == list.first().id
                ScheduleRow(
                    s = s,
                    poster = posterOf(s),
                    times = time.format(Date(s.startMs)) + " – " + time.format(Date(s.stopMs)),
                    channel = channelLine(s),
                    note = noteOf(s),
                    ruleBadge = badgeOf(s),
                    modifier = Modifier
                        .then(if (isFirstOfDay) Modifier.focusRequester(dayReqs[d]) else Modifier)
                        .then(if (d == 0 && isFirstOfDay) firstModifier else Modifier)
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionRight -> { jumpTo(d + 1); true }
                                Key.DirectionLeft -> { jumpTo(d - 1); true }
                                else -> false
                            }
                        },
                    onClick = { onClick(s) }
                )
            }
        }
    }
}

/** One show set to record: poster, title, time, channel, and rule badge when applicable. */
@Composable
private fun ScheduleRow(
    s: RecordingSchedule,
    poster: String?,
    times: String,
    channel: String,
    note: String?,
    ruleBadge: String?,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(liveCorner())
    val (bg, ring) = cardColors(focused)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(2.dp, ring, shape)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onClick(); true } else false
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PosterThumb(poster, s.channel.logo, "", Modifier.width(44.dp).aspectRatio(2f / 3f))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LiveText(s.title + (s.episode?.let { "  ·  $it" } ?: ""), size = 16.sp, weight = FontWeight.SemiBold, marquee = focused)
            LiveText("$times · $channel", size = 13.sp, color = colors.TextSecondary)
            note?.let { LiveText(it, size = 12.sp, color = colors.TextTertiary) }
        }
        if (ruleBadge != null) {
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(colors.Secondary.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) { LiveText(ruleBadge, size = 12.sp, weight = FontWeight.SemiBold, color = colors.TextSecondary) }
        }
    }
}

/** Midnight (local time) of the day [ms] falls on. */
private fun dayStartOf(ms: Long): Long = java.util.Calendar.getInstance().apply {
    timeInMillis = ms
    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
}.timeInMillis

/** "Today · Sat 21 Nov", "Tomorrow · Sun 22 Nov", else "Friday 27 Nov". */
private fun dayHeading(context: android.content.Context, dayStart: Long): String {
    val noon = dayStart + 12 * 3_600_000L
    val date = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(noon))
    return when (dayOffset(noon)) {
        0L -> context.getString(R.string.iptv_rec_day_today, date)
        1L -> context.getString(R.string.iptv_rec_day_tomorrow, date)
        else -> SimpleDateFormat("EEEE d MMM", Locale.getDefault()).format(Date(noon))
    }
}

/** A finished recording: its poster with how much you've watched, then title, day and length. */
@Composable
internal fun RecordedCard(
    rec: LiveTvRecording,
    poster: String?,
    resumeFraction: Float?,
    modifier: Modifier,
    /** Watched to the end (or marked watched): a tick on the picture, as in a show's folder. */
    watched: Boolean = false,
    onClick: () -> Unit,
    onMenu: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val shape = RoundedCornerShape(liveCorner())
    val failed = rec.status == RecordingStatus.FAILED
    Column(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onMenu(); true } else false
            }
            .okTapOrHold(onTap = onClick, onHold = onMenu)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onMenu
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PosterThumb(
            poster, rec.channelLogo, rec.title,
            Modifier
                // The same room a show folder leaves for its stacked edge, so posters line up.
                .padding(top = 10.dp)
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .border(2.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
        ) {
            resumeFraction?.let { f ->
                ProgressLine(
                    f, colors.Secondary,
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp)
                )
            }
            if (watched) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(50))
                        .background(colors.Secondary).padding(horizontal = 8.dp, vertical = 2.dp)
                ) { LiveText("✓", size = 13.sp, weight = FontWeight.Bold, color = colors.Background) }
            }
        }
        LiveText(
            rec.title + (rec.episode?.let { " · $it" } ?: ""),
            size = 14.sp,
            weight = FontWeight.SemiBold,
            color = if (focused) colors.TextPrimary else colors.TextPrimary.copy(alpha = 0.9f),
            marquee = focused
        )
        LiveText(
            if (failed) rec.problem ?: androidx.compose.ui.res.stringResource(R.string.iptv_rec_couldnt_record)
            else listOfNotNull(
                shortDayLabel(context, rec.programStartMs.takeIf { it > 0 } ?: rec.startedAtMs),
                // Started but not finished: how much is left, instead of the full length.
                resumeFraction?.takeIf { rec.durationSec > 0 && !watched }
                    ?.let { f -> context.getString(R.string.iptv_rec_minutes_left, (((1f - f) * rec.durationSec) / 60f).toInt().coerceAtLeast(1)) }
                    ?: durationLabel(context, rec.durationSec).takeIf { rec.durationSec > 0 }
            ).joinToString(" · ") + (rec.problem?.let { " · $it" } ?: ""),
            size = 12.sp,
            color = if (failed) colors.Error else colors.TextSecondary
        )
        CommercialStatusLine(rec)
    }
}

@Composable
internal fun RecordingActionDialog(
    title: String,
    detail: String?,
    actions: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    // The same dark glass menu as the guide's.
    com.nuvio.tv.livetv.ui.LiveDialog(onDismiss = onDismiss, width = 480.dp) {
        LiveText(title, size = 20.sp, weight = FontWeight.Bold, maxLines = 2)
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            LiveText(detail, size = 13.sp, color = NuvioTheme.colors.TextSecondary, maxLines = 6)
        }
        Spacer(Modifier.height(14.dp))
        // Scrolls when the choices don't all fit (the last ones used to sit off the bottom of
        // the screen, out of reach).
        Column(
            modifier = Modifier
                .heightIn(max = 340.dp)
                .verticalScroll(androidx.compose.foundation.rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            actions.forEachIndexed { i, (label, action) ->
                com.nuvio.tv.livetv.ui.MenuItem(label, if (i == 0) Modifier.focusRequester(first) else Modifier, action)
            }
        }
    }
}

/** Hold OK → Information: what a recording is, how big it is and where it's kept. */
@Composable
private fun RecordingInfoDialog(rec: LiveTvRecording, savedOn: String, playlist: String?, about: String?, onDismiss: () -> Unit) {
    val commercials = commercialStatusLabel(rec)
    val commercialsTitle = androidx.compose.ui.res.stringResource(R.string.iptv_dvr_status_title)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    val day = SimpleDateFormat("EEE d MMM", Locale.getDefault())
    val time = SimpleDateFormat(if (com.nuvio.tv.livetv.mui.Mui.use24h) "HH:mm" else "h:mm a", Locale.getDefault())
    val aired = if (rec.programStartMs > 0 && rec.programStopMs > rec.programStartMs)
        day.format(Date(rec.programStartMs)) + ", " + time.format(Date(rec.programStartMs)) + " – " + time.format(Date(rec.programStopMs))
    else day.format(Date(rec.startedAtMs)) + ", " + time.format(Date(rec.startedAtMs))
    val context = androidx.compose.ui.platform.LocalContext.current
    fun soFar(value: String) = if (rec.isRecording) context.getString(R.string.iptv_rec_info_so_far, value) else value
    val rows = buildList {
        add(context.getString(R.string.iptv_manual_recording_channel) to rec.channelName)
        playlist?.let { add(context.getString(R.string.iptv_od_playlist) to it) }
        rec.episode?.let { add(context.getString(R.string.iptv_od_episode) to it) }
        add(context.getString(R.string.calendar_aired) to aired)
        add(context.getString(R.string.iptv_manual_recording_length) to if (rec.durationSec > 0) soFar(durationLabel(context, rec.durationSec)) else "—")
        add(context.getString(R.string.iptv_rec_info_size) to if (rec.sizeBytes > 0) soFar(sizeLabel(rec.sizeBytes)) else "—")
        add(context.getString(R.string.iptv_rec_tab_recorded) to context.getString(when {
            rec.isRecording && rec.fromCatchup -> R.string.iptv_rec_catchup_saving_now
            rec.isRecording && rec.fromOtherTv -> R.string.iptv_rec_info_recording_other_tv
            rec.isRecording -> R.string.iptv_rec_info_recording_now
            rec.fromCatchup -> R.string.iptv_rec_info_from_catchup
            rec.fromOtherTv -> R.string.iptv_rec_info_live_other_tv
            else -> R.string.iptv_rec_info_live
        }))
        add(context.getString(R.string.iptv_rec_info_saved_on) to savedOn)
        if (rec.keepForever) add(context.getString(R.string.iptv_rec_info_kept) to context.getString(R.string.iptv_rec_info_forever))
        rec.problem?.let { add(context.getString(R.string.iptv_rec_info_note) to it) }
        commercials?.let { add(commercialsTitle to it) }
    }
    com.nuvio.tv.livetv.ui.LiveDialog(onDismiss = onDismiss, width = 520.dp) {
        LiveText(rec.title, size = 20.sp, weight = FontWeight.Bold, maxLines = 2)
        about?.let {
            Spacer(Modifier.height(8.dp))
            LiveText(it, size = 14.sp, color = NuvioTheme.colors.TextSecondary, maxLines = 6)
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEach { (k, v) ->
                Row(modifier = Modifier.padding(vertical = 3.dp)) {
                    LiveText(k, color = NuvioTheme.colors.TextSecondary, size = 14.sp, modifier = Modifier.width(110.dp))
                    LiveText(v, size = 14.sp, maxLines = 2, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(10.dp))
            com.nuvio.tv.livetv.ui.MenuItem(androidx.compose.ui.res.stringResource(R.string.action_close), Modifier.focusRequester(first), onDismiss)
        }
    }
}

/** "This Device" or the drive's name, for the folder a recording is in. */
private fun savedOnLabel(context: android.content.Context, storage: RecordingsViewModel.Storage, dir: String): String {
    val choice = storage.choiceOf(dir)
    return choice?.label ?: context.getString(
        if (dir.startsWith("/storage/emulated") || dir.startsWith("/data/")) R.string.iptv_storage_this_device else R.string.iptv_rec_drive_not_plugged
    )
}

internal fun dateLabel(context: android.content.Context, ms: Long): String {
    val day = shortDayLabel(context, ms)
    return context.getString(R.string.iptv_rec_date_time, day, SimpleDateFormat(if (com.nuvio.tv.livetv.mui.Mui.use24h) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date(ms)))
}

/**
 * Whole days from today to the day [ms] falls on (0 = today, 1 = tomorrow, -1 = yesterday).
 * Counted between the two local midnights, so it also holds across New Year and clock changes.
 */
internal fun dayOffset(ms: Long, now: Long = System.currentTimeMillis(), zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Long {
    val cal = java.util.Calendar.getInstance(zone)
    fun dayStart(t: Long): Long {
        cal.timeInMillis = t
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
    // A day is 23 or 25 hours long when the clocks change: round to the nearest whole day.
    return Math.floorDiv(dayStart(ms) - dayStart(now) + 12 * 3_600_000L, 86_400_000L)
}

/** "Today", "Tomorrow", "Yesterday", the weekday within a week, else the date. */
internal fun shortDayLabel(context: android.content.Context, ms: Long): String {
    return when (val diff = dayOffset(ms)) {
        0L -> context.getString(R.string.iptv_manual_recording_today)
        1L -> context.getString(R.string.iptv_manual_recording_tomorrow)
        -1L -> context.getString(R.string.calendar_yesterday)
        in -6L..6L -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(ms))
        else -> SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(ms))
    }
}

internal fun durationLabel(context: android.content.Context, sec: Double): String {
    val m = (sec / 60).toInt()
    return if (m >= 60) context.getString(R.string.iptv_manual_recording_length_h_min, m / 60, m % 60)
        else context.getString(R.string.iptv_manual_recording_length_min, m)
}

internal fun sizeLabel(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024))
    else -> "${bytes / 1024} KB"
}

/** "8:30 PM" / "20:30" for a time of day in minutes after midnight. */
private fun repeatTime(minuteOfDay: Int, use24h: Boolean): String {
    val c = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, minuteOfDay / 60); set(java.util.Calendar.MINUTE, minuteOfDay % 60)
    }
    return java.text.SimpleDateFormat(if (use24h) "HH:mm" else "h:mm a", java.util.Locale.getDefault()).format(c.time)
}

/** The Modern Interface draws this page at the design's size (like the guide and Sports); the classic look is left alone. */
@Composable
private fun ModernWrap(on: Boolean, content: @Composable () -> Unit) {
    if (on) com.nuvio.tv.livetv.mui.MuiTheme { com.nuvio.tv.livetv.mui.MuiScale(1280f) { content() } } else content()
}
