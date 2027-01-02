@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player.openings

import android.net.Uri
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.extractor.ExtractorsFactory
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.themeprint.Themeprint
import com.nuvio.tv.ui.screens.player.NuvioMpvSurfaceView
import com.nuvio.tv.ui.screens.player.PlayerRuntimeController
import com.nuvio.tv.ui.screens.player.allChapters
import com.nuvio.tv.ui.screens.player.audiosync.AudioSampleSink
import com.nuvio.tv.ui.screens.player.audiosync.AudioSyncExtractorsFactory
import com.nuvio.tv.ui.screens.player.audiosync.PlaybackAudioTap
import com.nuvio.tv.ui.screens.player.audiosync.PlaybackPcmListener
import com.nuvio.tv.ui.screens.player.audiosync.selectedAudioFormat
import com.nuvio.tv.ui.screens.player.currentPlaybackPositionMs
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Basis
import com.nuvio.tv.ui.screens.player.recomputeMergedSkipIntervals
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface OpeningSoundEntryPoint {
    fun okHttpClient(): OkHttpClient
}

/**
 * Recognizes openings and endings by their music, so that the Skip button fits the very file that plays
 * (Settings, Playback, Skip segments). It hears the copy of what the player has loaded, mostly minutes ahead
 * of the picture; nothing is downloaded for it but the shared database's small files.
 */
internal object OpeningSound {
    /** Set and used by the player on the main thread, asked by its loading and playback threads. */
    @Volatile
    private var active: OpeningSession? = null

    fun isEnabled(settings: PlayerSettings) = settings.skipIntroEnabled && settings.recognizeOpenings && Themeprint.isAvailable

    fun wrapExtractors(factory: ExtractorsFactory): ExtractorsFactory = object : ExtractorsFactory {
        override fun createExtractors() = tapped().createExtractors()

        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>) = tapped().createExtractors(uri, responseHeaders)

        /** A player goes on to another file with the same factory: each file's extractors stay with its session. */
        private fun tapped() = AudioSyncExtractorsFactory(factory, Tap(active))
    }

    private class Tap(private val session: OpeningSession?) : AudioSampleSink {
        private fun current() = session?.takeIf { it === active }

        override fun wantsSamples(format: Format) = current()?.wantsSamples(format) == true

        override fun onSample(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) {
            current()?.onSample(format, timeUs, data, offset, size)
        }

        override fun onDiscontinuity() {
            current()?.onDiscontinuity()
        }

        override fun onLength(bytes: Long) {
            current()?.onLength(bytes)
        }
    }

    /** For what can't be heard as it is loaded: HLS and formats without a second decoder. */
    fun wrapAudioSink(sink: AudioSink): AudioSink = PlaybackAudioTap(sink, object : PlaybackPcmListener {
        override fun wantsPlaybackPcm(mediaTimeUs: Long, durationUs: Long) = active?.wantsPlaybackPcm(mediaTimeUs) == true

        override fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, mediaTimeUs: Long) {
            active?.onPlaybackPcm(mono, frames, sampleRate, mediaTimeUs)
        }
    })

    /** Before the player loads anything. */
    fun start(runtime: PlayerRuntimeController, player: ExoPlayer, settings: PlayerSettings) {
        stop(runtime)
        active = session(runtime, player, settings)?.also { it.start() }
    }

    private fun session(runtime: PlayerRuntimeController, player: ExoPlayer?, settings: PlayerSettings): OpeningSession? {
        if (!isEnabled(settings)) return null
        val show = runtime.contentId?.takeIf { it.isNotBlank() } ?: return null
        // A film is the only episode of its MyAnimeList entry.
        if (runtime.contentType.equals("movie", ignoreCase = true)) return OpeningSession(runtime, player, show, 1, 1, true, settings.shareOpenings)
        val season = runtime.currentSeason?.takeIf { it > 0 } ?: return null
        val episode = runtime.currentEpisode?.takeIf { it > 0 } ?: return null
        return OpeningSession(runtime, player, show, season, episode, false, settings.shareOpenings)
    }

    /** The same for mpv, before it loads the file. Returns where it has to record to for that. */
    fun start(runtime: PlayerRuntimeController, view: NuvioMpvSurfaceView, startsAtBeginning: Boolean): String? {
        stop(runtime)
        val session = session(runtime, null, runtime.mpvOpeningSettings ?: return null) ?: return null
        active = session
        session.start()
        return session.listenTo(view, startsAtBeginning)
    }

    /** mpv plays the file. It has no listeners, so it is asked now and then. */
    fun onMpvPlaying(durationMs: Long) {
        active?.onMpvPlaying(durationMs / 1_000.0)
    }

    /** Before mpv goes there. */
    fun onMpvSeek(positionMs: Long) {
        active?.onMpvSeek(positionMs / 1_000.0)
    }

    /** Another file, or the end of playback. What was heard is kept, and shared if that is turned on. */
    fun stop(runtime: PlayerRuntimeController) {
        active?.stop()
        active = null
        runtime.soundSkipIntervals = emptyList()
        runtime.refusedSkipIntervals = emptyList()
    }

    /** Whether the viewer can say of that time that it doesn't fit. */
    fun canRefuse(interval: SkipInterval?): Boolean = active != null && interval != null && OpeningRules.kind(interval) != null

    /** The viewer said it doesn't fit. Nothing is learned from it, and the listening goes on. */
    fun refuse(interval: SkipInterval) {
        active?.refuse(interval)
    }

    /** The episode that plays next: what the database has for it is here by then. */
    fun prepare(next: Video) {
        active?.prepare(next)
    }

    /** What the player knows of the file's openings and endings has changed. */
    fun onSegments(segments: List<SkipInterval>) {
        active?.onSegments(segments)
    }

    /**
     * Where a skip may go for now. Another season's opening can be longer than here, so while it goes on,
     * only as far as it was heard.
     */
    fun skippableEnd(interval: SkipInterval): Double = active?.skippableEnd(interval) ?: interval.endTime

    /**
     * Whether to skip it automatically at [position]. What isn't certain enough is only offered, and of another
     * season's opening more will have been heard a moment later.
     */
    fun isSkippable(interval: SkipInterval, position: Double): Boolean {
        if (active?.isOnlyOffered(interval) == true) return false
        val end = skippableEnd(interval)
        return end >= interval.endTime || end - position >= OpeningRules.SHORTEST_SKIP
    }
}

/** What is kept on the device, one for the app. Its files are read and written one after another. */
private class OpeningLibrary(private val cache: File, private val own: File, private val client: OkHttpClient) {
    val sounds = OpeningSoundStore(File(cache, "sounds"))
    val database = OpeningDatabase(File(cache, "database"), client)
    val animeThemes = AnimeThemes(File(cache, "animethemes"), client)
    val files = OpeningFiles(File(own, "files"))
    private val sharing = Mutex()
    private val waiting = File(own, "sharing")

    /** The last episode being written: the next one waits for it, to be compared with it. */
    @Volatile
    var saving: Job = Job().apply { complete() }

    /** An episode is going to be written: whoever waits for [saving] waits until this is completed as well. */
    fun startSaving(): CompletableJob {
        val before = saving
        return Job().also { mine ->
            saving = work.launch {
                withTimeoutOrNull(SAVING_MS) { before.join() }
                withTimeoutOrNull(SAVING_MS) { mine.join() }
            }
        }
    }

    suspend fun <T> share(block: suspend (OpeningOutbox) -> T): T = sharing.withLock { block(OpeningOutbox(waiting)) }

    suspend fun send(outbox: OpeningOutbox) = outbox.flush { OpeningDatabase.send(client, it, sender()) }

    /** What the database lacks by now, whoever told the rest. */
    suspend fun news(finding: OpeningContribution): OpeningContribution? =
        finding.adding(database.shared(finding.show, SharedOpenings.Kind.ANONYMOUS), database.shared(finding.show, SharedOpenings.Kind.ACCOUNTS))

    /** Sharing is off: what waits is thrown away, and so is the number it would have been sent with. */
    suspend fun forgetShared() = sharing.withLock { waiting.deleteRecursively() }

    /**
     * A random number, made for this alone. The inbox can take back everything one sender made up; the number
     * isn't published and tells nothing about the viewer or the device.
     */
    private fun sender(): String {
        val file = File(waiting, "sender")
        runCatching { UUID.fromString(file.readText()).toString() }.getOrNull()?.let { return it }
        return UUID.randomUUID().toString().also(file::replaceText)
    }

    companion object {
        /** How long the next episode waits for the last one to be written. */
        const val SAVING_MS = 5_000L

        /** Goes on when the player is gone. */
        val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var one: OpeningLibrary? = null

        fun of(runtime: PlayerRuntimeController): OpeningLibrary = one ?: synchronized(this) {
            one ?: run {
                val context = runtime.context.applicationContext
                val client = EntryPointAccessors.fromApplication(context, OpeningSoundEntryPoint::class.java).okHttpClient()
                OpeningLibrary(File(context.cacheDir, "openings"), File(context.noBackupFilesDir, "openings"), client).also { one = it }
            }
        }
    }
}

/** One episode being listened to. Everything but the samples' way belongs to the main thread. */
private class OpeningSession(
    private val runtime: PlayerRuntimeController,
    /** Null when mpv plays. */
    private val player: ExoPlayer?,
    private val show: String,
    private val season: Int,
    private val episode: Int,
    private val isFilm: Boolean,
    private val isSharing: Boolean,
) : Player.Listener {
    private val library = OpeningLibrary.of(runtime)
    private val scope = runtime.scope + SupervisorJob(runtime.scope.coroutineContext[Job])

    // By the time it stops the player can be at another episode.
    private val videoId = runtime.currentVideoId
    private val title = runtime.contentName ?: runtime.title
    private val seasons = runtime.metaVideos.mapNotNull { it.season }.distinct()
    private var size: Long? = null

    /** The file's own size. An add-on may tell that of the whole pack. */
    @Volatile private var fileLength: Long? = null
    private var nameHash: String? = null
    private var language: String? = null
    private var duration = 0.0

    private var segments: List<SkipInterval> = emptyList()

    /** The player is at this file: its length is known. */
    @Volatile private var isLookedUp = false

    /** The episode in the database, null when it can't have it. */
    private val place = CompletableDeferred<OpeningEpisode?>()

    /** What is known of this very file was shown. */
    private val told = CompletableDeferred<Unit>()

    @Volatile private var opening = newEar()
    @Volatile private var ending: OpeningEar? = null

    /** They bring what the two are compared with. */
    private var listening: Job? = null
    private var listeningForEnding: Job? = null

    /** A film is listened to only with its songs to compare it with. */
    private var hasOpenings = !isFilm
    private var hasEndings = false

    /** Nobody has its song ready made, so it is compared with the season's other episodes, and they learn from it. */
    private var isEndingOfShow = false
    @Volatile private var selected: Format? = null
    @Volatile private var provisional: Format? = null

    /** Where the opening ends. It is heard until then: its end may be elsewhere than in the other episodes. */
    private var openingEnd: Double? = null

    /** Two episodes told the opening, and so did somebody else. */
    private var isAgreed = false

    /** Only two episodes told it so far, or another season whose opening may be longer. */
    private var isOpen = false

    /** Another season told all of it, and this one may play more: nobody else gets it yet. */
    private var isInherited = false

    /** The song is listed for other episodes of the anime: good enough here, but nobody else is told. */
    private var isOpeningOfOthers = false
    private var isEndingOfOthers = false

    /** Only two episodes told the ending so far. They can share a scene near the end too, and the credits come after it. */
    private var isEndingOpen = false

    /** What the viewer said doesn't fit, in this playback. */
    private val refusals = mutableListOf<OpeningContribution.Refusal>()
    private var openingBasis: Basis? = null

    /** How the recap the file's chapters mark sounded. */
    private val recapSound = CompletableDeferred<HeardEpisode?>()

    private var mpv: MpvSound? = null
    private var mpvFileLength: () -> Long? = { null }
    private var mpvTrack = -1

    private fun newEar() = OpeningEar(episode, ::postFound, ::postHeard, ::postNearEnd).also { it.duration = duration }

    fun start() {
        player?.addListener(this)
        updateListening()
        listen()
        // Only some films are anime, and the genres that tell which ones come a little later.
        if (!isFilm) lookUpPlace()
    }

    private fun lookUpPlace() {
        scope.launch {
            place.complete(withContext(Dispatchers.IO) { runCatching { databaseEpisode(videoId, season, episode) }.getOrNull() })
        }
    }

    /** Compares the beginning with what is known of the opening, as that comes in. */
    private fun listen() {
        val ear = opening
        val previous = library.saving
        listening = scope.launch {
            val stored = withContext(Dispatchers.IO) {
                withTimeoutOrNull(OpeningLibrary.SAVING_MS) { previous.join() }
                if (!isSharing) library.forgetShared()
                if (isFilm) emptyList() else library.sounds.load(show, season)
            }
            // This episode's own earlier sound helps too, once it knows the opening. What it told together with
            // another one, that one tells as well.
            ear.add(stored.filter { it.episode != episode || it.opening != null && it.sameIn == null })
            if (isFilm) {
                addSongs(ear)
            } else {
                launch { addRecaps(ear) }
                addShared(ear)
            }
        }
    }

    private suspend fun addSongs(ear: OpeningEar) {
        val songs = place.await()?.let { songs(it, AnimeSongs.OPENING) }.orEmpty()
        if (songs.isEmpty()) return
        hasOpenings = true
        ear.add(songs, areReady = true)
        updateListening()
    }

    /** An anime's ready-made songs. */
    private suspend fun songs(place: OpeningEpisode, type: String): List<HeardEpisode> = withContext(Dispatchers.IO) {
        val songs = place.malId?.let { library.animeThemes.songs(it, place.episode, type, ready = library.database.songs(it)) }
        (if (type == AnimeSongs.OPENING) songs?.openings(place.episode) else songs?.endings(place.episode)).orEmpty()
    }

    /**
     * The recap comes before the opening mostly, so whoever listens for that one hears it too. Another release of
     * the episode tells where it is, unless this very file's is known.
     */
    private suspend fun addRecaps(ear: OpeningEar) {
        val place = place.await() ?: return
        told.await()
        if (segments.any(OpeningRules::isRecap)) return
        ear.listenForRecap(withContext(Dispatchers.IO) { library.database.recaps(place.show, place.season, place.episode) }) { found ->
            scope.launch { OpeningRules.toldRecap(found, duration, OpeningRules.SOUND)?.let(::show) }
        }
    }

    /** The database's openings, and if nobody knows this season's, those the show had in the others. */
    private suspend fun addShared(ear: OpeningEar) {
        // Most openings measured on this file are known by then, and those need nothing more. Others are
        // checked: the song may be somewhere else here.
        delay(2_000)
        if (OpeningRules.marked(segments)?.let(OpeningRules::isSure) == true) return
        val place = place.await()
        val database = library.database
        if (place != null) {
            ear.add(songs(place, AnimeSongs.OPENING), areReady = true)
            ear.add(withContext(Dispatchers.IO) { database.sounds(place.show, place.season) })
        }
        if (ear.ask { it.knowsSeason }) return
        val others = OpeningRules.otherSeasons(season, seasons)
        ear.add(withContext(Dispatchers.IO) {
            // An anime's seasons have entries of their own in the database.
            library.sounds.load(show, others) + if (place == null || place.malId != null) emptyList() else database.sounds(place.show, others)
        })
    }

    /** By the anime's number at MyAnimeList, else by the show's own IMDb id. */
    private suspend fun databaseEpisode(videoId: String?, season: Int, episode: Int): OpeningEpisode? {
        for (id in if (isFilm) listOfNotNull(videoId, show) else listOfNotNull(videoId, "$show:$season:$episode")) {
            val parts = id.trim().lowercase().split(':')
            if (parts.size < 2) continue
            val number = (if (isFilm) 1 else if (parts.size == 3) parts[2].toIntOrNull() else null) ?: continue
            val malId = when (parts[0]) {
                "mal" -> parts[1].toIntOrNull()
                "anilist", "kitsu", "anidb" -> library.database.malId(parts[0], parts[1])
                else -> null
            } ?: continue
            return OpeningEpisode.ofAnime(malId, number)
        }
        val imdb = imdbId() ?: return null
        if (isFilm) {
            if (!OpeningRules.mayBeAnime(runtime.metaGenres)) return null
            return runtime.skipIntroRepository.malFilm(imdb)?.let { OpeningEpisode.ofAnime(it, 1) }
        }
        runtime.skipIntroRepository.malEpisode(imdb, season, episode)?.let { (malId, number) -> return OpeningEpisode.ofAnime(malId, number) }
        return OpeningEpisode.ofShow(imdb, season, episode)
    }

    fun prepare(next: Video) {
        val season = next.season?.takeIf { it > 0 } ?: return
        val episode = next.episode?.takeIf { it > 0 } ?: return
        OpeningLibrary.work.launch {
            runCatching {
                val place = databaseEpisode(next.id, season, episode) ?: return@launch
                SharedOpenings.Kind.entries.forEach { library.database.shared(place.show, it) }
                songs(place, AnimeSongs.OPENING)
            }
        }
    }

    private fun imdbId(): String? = listOfNotNull(show, videoId).map { it.substringBefore(':') }.firstOrNull { it.startsWith("tt") }

    // mpv

    fun listenTo(view: NuvioMpvSurfaceView, startsAtBeginning: Boolean): String? {
        val recorder = object : MpvRecorder {
            override fun recordTo(path: String?) = view.recordTo(path)
            override fun loadedUntil() = view.loadedUntilSec()
            override fun hasLoadedAll() = duration > 0 && (loadedUntil() ?: 0.0) > duration - 1
            override fun position() = view.currentPositionMs() / 1_000.0
        }
        val sink = object : AudioSampleSink {
            override fun wantsSamples(format: Format) = this@OpeningSession.wantsSamples(format)
            override fun onSample(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) =
                this@OpeningSession.onSample(format, timeUs, data, offset, size)

            /** It can be another audio track. */
            override fun onDiscontinuity() {
                provisional = null
                this@OpeningSession.onDiscontinuity()
            }
        }
        mpvFileLength = view::fileLength
        val directory = File(runtime.context.cacheDir, "openings")
        return MpvSound(directory, recorder, scope, startsAtBeginning, sink) { from -> ears.any { it.wantsFrom(from) } }.also { mpv = it }.path
    }

    fun onMpvPlaying(seconds: Double) {
        val state = runtime.uiState.value
        val track = state.selectedAudioTrackIndex
        state.audioTracks.getOrNull(track)?.language?.let { language = it }
        val isOther = mpvTrack >= 0 && track >= 0 && track != mpvTrack
        if (track >= 0) mpvTrack = track
        if (isOther) listenAnew()
        lookUpFile(seconds)
    }

    fun onMpvSeek(seconds: Double) {
        mpv?.onSeek(seconds)
    }

    // Player.Listener

    override fun onTracksChanged(tracks: Tracks) {
        val format = tracks.selectedAudioFormat() ?: return
        language = format.language
        if (selected?.let { isSame(it, format) } == true) return
        val isOther = provisional?.let { !isSame(it, format) } == true || selected != null
        selected = format
        if (isOther) listenAnew()
    }

    /**
     * Another audio track plays: a dub can have a song of its own, so what isn't certain yet is listened to with
     * nothing of the track before.
     */
    private fun listenAnew() {
        onDiscontinuity()
        if (segments.filter(OpeningRules::isOpening).all(OpeningRules::isDoubtful)) listenForOpeningAnew()
        if (ending != null && segments.filter(OpeningRules::isEnding).all(OpeningRules::isDoubtful)) {
            ending?.finish()
            ending = null
            isEndingOfOthers = false
            isEndingOpen = false
            listenForEnding()
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) = onPlayerChanged()

    override fun onTimelineChanged(timeline: Timeline, reason: Int) = onPlayerChanged()

    private fun onPlayerChanged() {
        if (player?.playbackState == Player.STATE_READY) lookUpFile(player.duration / 1_000.0)
    }

    /** This very file may have been played here before, or somebody may have shared its times: then the button is right without listening. */
    private fun lookUpFile(seconds: Double) {
        if (isLookedUp || seconds < 60) return
        isLookedUp = true
        duration = seconds
        ears.forEach { it.duration = seconds }
        size = fileLength ?: mpvFileLength() ?: OpeningRules.fileSize(runtime.currentVideoSize, seconds)
        nameHash = SharedOpenings.nameHash(runtime.currentFilename)
        if (isFilm) lookUpPlace()
        updateListening()
        listenForEnding()
        scope.launch {
            if (size != null || nameHash != null) showWhatIsKnown()
            told.complete(Unit)
        }
    }

    private suspend fun showWhatIsKnown() {
        val own = withContext(Dispatchers.IO) { library.files.of(show).file(season, episode, size, duration, nameHash) }
        takeRefused(own)
        showTold(own, OpeningRules.KEPT)
        val place = place.await() ?: return
        fun SharedOpenings.ofThisFile() = file(place.season, place.episode, size, duration, nameHash)
        val isKnown = own?.opening != null && own.ending != null
        for (kind in SharedOpenings.Kind.entries) {
            val shared = withContext(Dispatchers.IO) { library.database.shared(place.show, kind) { isKnown || it.ofThisFile() != null } }
            showTold(shared?.ofThisFile(), kind.provider)
        }
    }

    private fun showTold(file: SharedOpenings.File?, provider: String) {
        OpeningRules.told(file?.opening, isOpening = true, duration, provider)?.let(::show)
        OpeningRules.told(file?.ending, isOpening = false, duration, provider)?.let(::show)
        OpeningRules.toldRecap(file?.recap, duration, provider)?.let(::show)
    }

    private fun show(found: SkipInterval) {
        runtime.soundSkipIntervals = OpeningRules.adding(found, runtime.soundSkipIntervals)
        runtime.recomputeMergedSkipIntervals()
    }

    /** An ending is compared with the anime's songs, else with how the season's other episodes end. */
    private fun listenForEnding() {
        val previous = library.saving
        listeningForEnding?.cancel()
        listeningForEnding = scope.launch {
            val songs = place.await()?.let { songs(it, AnimeSongs.ENDING) }.orEmpty()
            isEndingOfShow = songs.isEmpty() && !isFilm
            val known = if (!isEndingOfShow) songs else withContext(Dispatchers.IO) {
                withTimeoutOrNull(OpeningLibrary.SAVING_MS) { previous.join() }
                library.sounds.loadEndings(show, season, without = episode)
            }
            hasEndings = known.isNotEmpty()
            if (!hasEndings && !isEndingOfShow) return@launch
            ending = newEar().also { it.add(known) }
            listenWithoutRefused()
            updateListening()
        }
    }

    // Samples

    /** In a short episode both listen to the same part. */
    private val ears get() = listOfNotNull(opening, ending)

    fun wantsSamples(format: Format): Boolean {
        if (ears.all { it.isFinished }) return false
        val playing = selected ?: provisional ?: format.also { provisional = it }
        return isSame(format, playing)
    }

    fun onSample(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) {
        ears.forEach { if (it.wants(timeUs)) it.offer(format, timeUs, data, offset, size) }
    }

    fun onDiscontinuity() = ears.forEach { it.onDiscontinuity() }

    fun onLength(bytes: Long) {
        fileLength = bytes
    }

    fun wantsPlaybackPcm(timeUs: Long) = isLookedUp && ears.any { it.wants(timeUs) && it.needsPlayback(selected) }

    fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, timeUs: Long) {
        ears.forEach { if (it.wants(timeUs) && it.needsPlayback(selected)) it.offer(mono, frames, sampleRate, timeUs) }
    }

    private fun listenForOpeningAnew() {
        listening?.cancel()
        opening.finish()
        opening = newEar()
        openingEnd = null
        isAgreed = false
        isOpen = false
        isInherited = false
        isOpeningOfOthers = false
        updateListening()
        listen()
        listenWithoutRefused()
    }

    private fun isSame(a: Format, b: Format): Boolean {
        if (a === b) return true
        if (a.sampleMimeType != b.sampleMimeType) return false
        val first = a.id?.substringAfterLast(':')
        val second = b.id?.substringAfterLast(':')
        if (!first.isNullOrEmpty() && !second.isNullOrEmpty()) return first == second
        return a.language == b.language && a.channelCount == b.channelCount && a.sampleRate == b.sampleRate
    }

    // Found

    fun onSegments(new: List<SkipInterval>) {
        segments = new
        updateListening()
    }

    /** What there still is to listen for. */
    private fun updateListening() {
        val marked = OpeningRules.marked(segments)
        opening.listen(if (hasOpenings) 0.0..min(OpeningRules.listeningEnd(marked), openingEnd ?: Double.MAX_VALUE) else NOTHING)
        val stretch = when {
            // Without anything to compare it with, it is kept for the next episode.
            !OpeningRules.hasMarkedEnding(segments) -> OpeningRules.endingStretch(duration).takeIf { hasEndings || isEndingOfShow }
            isEndingOfShow -> OpeningRules.measuredEnding(segments, duration)?.let(OpeningRules::learningStretch)
            else -> null
        }
        ending?.listen(stretch ?: NOTHING)
    }

    /** Called on the ears' threads. */
    private fun postFound(ear: OpeningEar, found: HeardOpening, basis: Basis) {
        val isOfOthers = ear.isOfOtherEpisodes
        scope.launch { if (!ear.isFinished) if (ear === opening) foundOpening(found, basis, isOfOthers) else foundEnding(found, basis, isOfOthers) }
    }

    private fun postHeard(ear: OpeningEar) {
        scope.launch { if (!ear.isFinished && ear.hasHeardAll) if (ear === opening) finishOpening() else finishEnding() }
    }

    /** The loader and the decoder may still be at the last seconds. */
    private fun postNearEnd(ear: OpeningEar) {
        scope.launch {
            delay(3_000)
            ear.over()
        }
    }

    private fun foundEnding(heard: HeardOpening, basis: Basis, isOfOthers: Boolean) {
        // Credits that are a little longer here than in the other episode are no scene after them.
        val isLast = isEndingOfShow && duration - heard.end < OpeningRules.SHORTEST_SCENE
        val found = OpeningRules.ending(if (isLast) heard.copy(end = duration) else heard, duration)
        if (found == null || isRefused(found)) {
            // The song plays somewhere in the story, or the viewer said it isn't this, and it may still come.
            ending?.forget()
            return
        }
        isEndingOfOthers = isOfOthers
        isEndingOpen = isEndingOfShow && basis != Basis.KNOWN
        show(found)
        // The rest tells whether it stays so.
        if (isEndingOpen) return
        keep(found)
        finishEnding()
    }

    private fun foundOpening(heard: HeardOpening, basis: Basis, isOfOthers: Boolean) {
        // A sound two episodes share can be a scene played again: it has to agree with a time somebody told.
        val agrees = OpeningRules.marked(segments)?.let { heard.isSamePlace(HeardOpening(it.startTime, it.endTime)) }
        if (basis == Basis.REPEATED && agrees == false) return
        // And an episode that isn't sure knows no better than what was refused.
        if (basis <= Basis.UNSURE && refused(OpeningRules::isOpening).isNotEmpty()) return
        openingBasis = basis
        isAgreed = agrees == true
        isOpen = basis in setOf(Basis.REPEATED, Basis.PAIRED, Basis.GUESSED) && !isAgreed
        isInherited = basis == Basis.INHERITED
        isOpeningOfOthers = isOfOthers
        val start = max(0.0, heard.start)
        val found = SkipInterval(start, heard.end, "intro", if (basis <= Basis.UNSURE) OpeningRules.UNSURE else OpeningRules.SOUND)
        if (isRefused(found)) {
            opening.forget()
            return
        }
        // Something better may still tell it.
        if (basis > Basis.UNSURE) {
            // What two episodes only just told can go on after a middle that isn't the same, and that is known once
            // it is over. This season may also play more than the other one did.
            openingEnd = if (basis == Basis.REPEATED || isInherited) max(heard.end, start + OpeningRules.LONGEST_OPENING) else heard.end
            // Where another season's ends here may be put right the next time.
            if (!isInherited) keep(found)
        }
        show(found)
        updateListening()
        if (opening.hasHeardAll) finishOpening()
    }

    fun skippableEnd(interval: SkipInterval): Double {
        if (interval.provider != OpeningRules.UNSURE || !OpeningRules.isOpening(interval)) return interval.endTime
        return min(interval.endTime, opening.heardEnd ?: interval.endTime)
    }

    /**
     * Two episodes can share a scene too, so until a third one has the opening only the button is offered. The same
     * goes for an ending nobody has the song of.
     */
    fun isOnlyOffered(interval: SkipInterval): Boolean = when (interval.provider) {
        OpeningRules.SOUND, OpeningRules.UNSURE -> if (OpeningRules.isOpening(interval)) isOpen else OpeningRules.isEnding(interval) && isEndingOfShow
        else -> false
    }

    /** The next time this file plays, what was found is there from the start. */
    private fun keep(new: SkipInterval) {
        val found = OpeningRules.aligned(new, runtime.allChapters())
        val times = HeardOpening(found.startTime, min(found.endTime, duration))
        keep { if (OpeningRules.isOpening(found)) copy(opening = times) else copy(ending = times) }
    }

    private fun keep(what: SharedOpenings.File.() -> SharedOpenings.File) {
        if (duration < 60 || size == null && nameHash == null) return
        val file = SharedOpenings.File(season, episode, size, duration, nameHash?.let(::listOf)).what()
        OpeningLibrary.work.launch(files) { library.files.keep(file, show) }
    }

    // What doesn't fit

    private fun refused(isOfKind: (SkipInterval) -> Boolean): List<SkipInterval> = runtime.refusedSkipIntervals.filter(isOfKind)

    private fun isRefused(found: SkipInterval): Boolean =
        listOf(found, OpeningRules.aligned(found, runtime.allChapters())).any { one -> refused { OpeningRules.hasSameTimes(it, one) }.isNotEmpty() }

    fun refuse(wrong: SkipInterval) {
        val kind = OpeningRules.kind(wrong) ?: return
        val isBySound = wrong.provider in setOf(OpeningRules.SOUND, OpeningRules.UNSURE, OpeningRules.KEPT)
        refusals += OpeningContribution.Refusal(
            kind, OpeningContribution.rounded(max(wrong.startTime, 0.0)), OpeningContribution.rounded(wrong.endTime), wrong.provider,
            basis = openingBasis?.name?.lowercase()?.takeIf { isBySound && OpeningRules.isOpening(wrong) },
            at = OpeningContribution.rounded((runtime.currentPlaybackPositionMs() ?: 0) / 1_000.0), engine = if (player == null) "MPV" else "ExoPlayer",
        )
        addRefused(listOf(wrong))
        val before = library.saving
        val saved = library.startSaving()
        OpeningLibrary.work.launch {
            before.join()
            if (OpeningRules.isOpening(wrong)) {
                library.sounds.forget(episode, andPairs = isBySound, show, season)
                library.share { it.drop(show, season, episode.takeUnless { isBySound }) }
            } else if (OpeningRules.isEnding(wrong)) {
                // When its sound told a wrong one, some other episode had taught it, and nobody knows which.
                val endings = OpeningSoundStore.endings(show)
                val wrongOnes = if (isBySound) library.sounds.load(endings, season).map { it.episode } else listOf(episode)
                wrongOnes.forEach { library.sounds.forget(it, andPairs = false, endings, season) }
            }
            saved.complete()
        }
        if (OpeningRules.isOpening(wrong)) {
            keep { copy(wrongOpenings = refused(OpeningRules::isOpening).map { HeardOpening(it.startTime, it.endTime) }.takeLast(MOST_REFUSED)) }
            if (opening.isFinished) listenForOpeningAnew()
        } else if (OpeningRules.isEnding(wrong)) {
            keep { copy(wrongEndings = refused(OpeningRules::isEnding).map { HeardOpening(it.startTime, it.endTime) }.takeLast(MOST_REFUSED)) }
            if (ending?.isFinished == true) listenForEnding()
        }
    }

    /** What was refused when this file played before. */
    private fun takeRefused(own: SharedOpenings.File?) {
        fun all(times: List<HeardOpening>?, type: String) = times.orEmpty().map { SkipInterval(it.start, it.end, type, OpeningRules.KEPT) }
        val before = all(own?.wrongOpenings, "intro") + all(own?.wrongEndings, "outro")
        if (before.isNotEmpty()) addRefused(before)
    }

    private fun addRefused(wrong: List<SkipInterval>) {
        runtime.refusedSkipIntervals += wrong.filterNot { one -> refused { OpeningRules.hasSameTimes(it, one) }.isNotEmpty() }
        runtime.recomputeMergedSkipIntervals()
        listenWithoutRefused()
    }

    /** What was heard so far is looked through again. */
    private fun listenWithoutRefused() {
        fun places(isOfKind: (SkipInterval) -> Boolean) = refused(isOfKind).map { HeardOpening(it.startTime, it.endTime) }
        places(OpeningRules::isOpening).let { if (it.isNotEmpty()) opening.refuse(it) }
        places(OpeningRules::isEnding).let { if (it.isNotEmpty()) ending?.refuse(it) }
    }

    // The end

    fun stop() {
        player?.removeListener(this)
        mpv?.stop()
        finishOpening()
        finishEnding()
        share()
        scope.cancel()
    }

    /** Stops listening, and keeps how the beginning sounded for the season's other episodes. */
    private fun finishOpening() {
        if (opening.isFinished) return
        listening?.cancel()
        // The file's own chapters know best what its recap is. Of one found by the sound, the database has the sound already.
        val recap = OpeningContribution.times(segments.firstOrNull(OpeningRules::isRecap), duration)
            ?.takeIf { it.source != OpeningRules.SOUND }?.let { HeardOpening(it.start, it.end) }
        // A film has no other episodes to teach, and this isn't the season's own song.
        if (isFilm || isOpeningOfOthers) {
            opening.finish { listener -> recapSound.complete(recap?.let { listener.heard().recap(it) }) }
            return
        }
        val marked = OpeningRules.marked(segments)
        val isSure = marked?.let(OpeningRules::isSure) == true
        val isAgreed = isAgreed
        val saved = library.startSaving()
        opening.finish { listener ->
            recapSound.complete(recap?.let { listener.heard().recap(it) })
            save(listener, marked?.let { HeardOpening(it.startTime, it.endTime) }, isSure, isAgreed, saved)
        }
    }

    /**
     * The same for an ending whose song nobody has: it was measured on this file, or another episode told it. While
     * nobody knows it, how the last minutes sounded: the next episode ends like that too.
     */
    private fun finishEnding() {
        val ear = ending?.takeUnless { it.isFinished } ?: return
        if (!isEndingOfShow) return ear.finish()
        val measured = OpeningRules.measuredEnding(segments, duration)
        val saved = library.startSaving()
        ear.finish { listener ->
            val sound = listener.heard()
            val heard = OpeningRules.learned(sound, listener.basis, measured, isSure = true)
            if (if (heard.opening == null) heard.isHeardToEnd else heard.heardOpeningSeconds >= OpeningListener.SHORTEST_PIECE) {
                val isFound = sound.opening != null && heard.opening?.isSamePlace(sound.opening) == true
                library.sounds.save(
                    heard, if (isFound) listener.taught else emptyMap(), if (isFound && heard.isCertain) listener.agreeing else emptySet(),
                    OpeningSoundStore.endings(show), season,
                )
            }
            saved.complete()
        }
    }

    /** On the ear's thread. */
    private fun save(listener: OpeningListener, marked: HeardOpening?, isSure: Boolean, isAgreed: Boolean, saved: CompletableJob) {
        val sound = listener.heard().let { if (isAgreed) it.copy(sameIn = null) else it }
        val taught = listener.taught
        val heard = OpeningRules.learned(sound, listener.basis, marked, isSure)
        // A scene played again teaches the other episode nothing.
        val isOpening = sound.opening != null && heard.opening?.isSamePlace(sound.opening) == true
        val proven = (if (isOpening && heard.isCertain) listener.agreeing else emptySet()).toMutableSet()
        val wrong = mutableListOf<Int>()
        if (isOpening) {
            // An episode that had it from another season was compared past both ends now.
            for (one in library.sounds.load(show, season).filter { it.isInherited }) {
                val there = taught[one.episode] ?: continue
                // Its times were too short, and this episode has the right ones.
                if (one.opening == there) proven += one.episode else wrong += one.episode
            }
        }
        library.sounds.save(heard, if (isOpening) taught else emptyMap(), proven, show, season)
        saved.complete()
        if (!isSharing || proven.isEmpty() && wrong.isEmpty()) return
        OpeningLibrary.work.launch {
            library.share { outbox ->
                wrong.forEach { outbox.drop(show, season, it) }
                outbox.release(show, season, proven).forEach { finding -> library.news(finding)?.let(outbox::add) }
                library.send(outbox)
            }
        }
    }

    /** What this device found out about the file, for everybody else (Settings, off by default). */
    private fun share() {
        if (!isSharing || duration < 60 || !place.isCompleted || isFilm && !hasOpenings && !hasEndings) return
        val opening = OpeningContribution.times(
            segments.firstOrNull(OpeningRules::isOpening)?.takeUnless { isOpeningOfOthers && it.provider == OpeningRules.SOUND }, duration,
        )
        val ending = OpeningContribution.times(
            segments.firstOrNull(OpeningRules::isEnding)?.takeUnless { (isEndingOfOthers || isEndingOpen) && it.provider == OpeningRules.SOUND }, duration,
        )
        val recap = OpeningContribution.times(segments.firstOrNull(OpeningRules::isRecap), duration)
        val refused = refusals.toList()
        // Another viewer's time that doesn't fit, with nothing to put in its place.
        val wrong = listOf("opening" to opening, "ending" to ending, "recap" to recap)
            .filter { (kind, times) -> times == null && refused.any { it.kind == kind && it.source == OpeningRules.ANONYMOUS } }.map { it.first }
        val saved = library.saving
        OpeningLibrary.work.launch {
            withTimeoutOrNull(OpeningLibrary.SAVING_MS) { saved.join() }
            val place = place.await() ?: return@launch
            val stored = library.sounds.load(show, season)
            val heard = stored.firstOrNull { it.episode == episode }
            // An anime's own song is ready made, but a dub can have another one.
            val songs = place.malId?.let { library.animeThemes.known(it, place.episode, ready = library.database.songs(it)) }
            val hasSong = songs?.openings(place.episode).orEmpty().any { !it.isOfOtherEpisodes }
            val learned = heard?.takeIf { opening != null && it.hasSureOpening && (!hasSong || it.isNewSong) }?.let(OpeningContribution::learned)
            val finding = OpeningContribution(
                app = "Nuvio + IPTV ${BuildConfig.VERSION_NAME}", show = place.show, season = place.season, episode = place.episode,
                ids = ids(place), title = title, size = size, duration = duration, nameHash = nameHash,
                audioLanguage = language, opening = opening, ending = ending, recap = recap, learned = learned,
                wrong = wrong.ifEmpty { null }, refused = refused.ifEmpty { null },
                recapSound = withTimeoutOrNull(OpeningLibrary.SAVING_MS) { recapSound.await() },
            )
            // Only two episodes told it so far: it may be a scene or a piece of music they share. And where another
            // season's opening ends in this one, its next episode tells.
            val inherited = heard?.isInherited ?: isInherited
            val waits = opening?.source == OpeningRules.SOUND && (inherited || heard?.let { it.sameIn != null } ?: isOpen)
            library.share { outbox ->
                if (waits) {
                    val pair = if (inherited) listOf(episode) else heard?.sameIn ?: stored.firstNotNullOfOrNull { it.sameIn }
                    if (pair != null) outbox.hold(finding.onlyOpening, show, season, episode, pair)
                }
                val now = if (waits) finding.copy(opening = null, learned = null) else if (heard?.isCertain != true) finding.copy(learned = null) else finding
                library.news(now)?.let(outbox::add)
                library.send(outbox)
            }
        }
    }

    /** The show at every site whose number is known, so that anybody can find it by theirs. */
    private suspend fun ids(place: OpeningEpisode): Map<String, String> = buildMap {
        put("season", "$season")
        put("episode", "$episode")
        imdbId()?.let { put("imdb", it) }
        place.malId?.let { malId ->
            put("mal", "$malId")
            putAll(library.database.idsElsewhere(malId))
        }
    }

    private companion object {
        /** Before the file begins. */
        val NOTHING = -1_000.0..-1_000.0

        /** Of one file. */
        const val MOST_REFUSED = 10

        /** One after another. */
        val files = Dispatchers.IO.limitedParallelism(1)
    }
}
