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
import com.nuvio.tv.openings.SoundPrints
import com.nuvio.tv.ui.screens.player.NuvioMpvSurfaceView
import com.nuvio.tv.ui.screens.player.PlayerRuntimeController
import com.nuvio.tv.ui.screens.player.audiosync.AudioSampleSink
import com.nuvio.tv.ui.screens.player.audiosync.AudioSyncExtractorsFactory
import com.nuvio.tv.ui.screens.player.audiosync.PlaybackAudioTap
import com.nuvio.tv.ui.screens.player.audiosync.PlaybackPcmListener
import com.nuvio.tv.ui.screens.player.audiosync.selectedAudioFormat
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

    fun isEnabled(settings: PlayerSettings) = settings.skipIntroEnabled && settings.recognizeOpenings && SoundPrints.isAvailable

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
        val show = runtime.contentId?.takeIf { it.isNotBlank() } ?: return
        val season = runtime.currentSeason?.takeIf { it > 0 } ?: return
        val episode = runtime.currentEpisode?.takeIf { it > 0 } ?: return
        if (!isEnabled(settings)) return
        active = OpeningSession(runtime, player, show, season, episode, settings.shareOpenings).also { it.start() }
    }

    /** The same for mpv, before it loads the file. Returns where it has to record to for that. */
    fun start(runtime: PlayerRuntimeController, view: NuvioMpvSurfaceView, startsAtBeginning: Boolean): String? {
        stop(runtime)
        val settings = runtime.mpvOpeningSettings ?: return null
        val show = runtime.contentId?.takeIf { it.isNotBlank() } ?: return null
        val season = runtime.currentSeason?.takeIf { it > 0 } ?: return null
        val episode = runtime.currentEpisode?.takeIf { it > 0 } ?: return null
        if (!isEnabled(settings)) return null
        val session = OpeningSession(runtime, null, show, season, episode, settings.shareOpenings)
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

    /** Whether an automatic skip is worth it already: a moment later more of that opening will have been heard. */
    fun isSkippable(interval: SkipInterval, position: Double): Boolean {
        val end = skippableEnd(interval)
        return end >= interval.endTime || end - position >= OpeningRules.SHORTEST_SKIP
    }
}

/** What is kept on the device, one for the app. Its files are read and written one after another. */
private class OpeningLibrary(private val cache: File, private val own: File, private val client: OkHttpClient) {
    val sounds = OpeningSoundStore(File(cache, "sounds"))
    val database = OpeningDatabase(File(cache, "database"), client)
    val files = OpeningFiles(File(own, "files"))
    private val sharing = Mutex()
    private val waiting = File(own, "sharing")

    /** The last episode being written: the next one waits for it, to be compared with it. */
    @Volatile
    var saving: Job = Job().apply { complete() }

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
    private val isSharing: Boolean,
) : Player.Listener {
    private val library = OpeningLibrary.of(runtime)
    private val scope = runtime.scope + SupervisorJob(runtime.scope.coroutineContext[Job])

    // By the time it stops the player can be at another episode.
    private val videoId = runtime.currentVideoId
    private val title = runtime.contentName ?: runtime.title
    private val seasons = runtime.metaVideos.mapNotNull { it.season }.distinct()
    private var size: Long? = null
    private var nameHash: String? = null
    private var language: String? = null
    private var duration = 0.0

    private var segments: List<SkipInterval> = emptyList()

    /** The player is at this file: its length is known. */
    @Volatile private var isLookedUp = false

    /** The episode in the database, null when it can't have it. */
    private val place = CompletableDeferred<OpeningEpisode?>()

    private val opening = OpeningEar(episode, ::postFound, ::postHeard)
    @Volatile private var ending: OpeningEar? = null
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

    private var mpv: MpvSound? = null

    fun start() {
        val previous = library.saving
        player?.addListener(this)
        updateListening()
        scope.launch {
            val stored = withContext(Dispatchers.IO) {
                withTimeoutOrNull(SAVING_MS) { previous.join() }
                if (!isSharing) library.forgetShared()
                library.sounds.load(show, season)
            }
            // This episode's own earlier sound helps too, once it knows the opening. What it told together with
            // another one, that one tells as well.
            opening.add(stored.filter { it.episode != episode || it.opening != null && it.sameIn == null })
            addShared()
        }
        scope.launch {
            place.complete(withContext(Dispatchers.IO) { runCatching { databaseEpisode() }.getOrNull() })
        }
    }

    /** The database's openings, and if nobody knows this season's, those the show had in the others. */
    private suspend fun addShared() {
        // Most openings measured on this file are known by then, and those need nothing more. Others are
        // checked: the song may be somewhere else here.
        delay(2_000)
        if (OpeningRules.marked(segments)?.let(OpeningRules::isSure) == true) return
        val place = place.await()
        val database = library.database
        if (place != null) {
            val (songs, sounds) = withContext(Dispatchers.IO) {
                place.malId?.let { database.songs(it) }?.openings(place.episode).orEmpty() to database.sounds(place.show, place.season)
            }
            opening.add(songs, areReady = true)
            opening.add(sounds)
        }
        if (opening.ask { it.knowsSeason }) return
        val others = OpeningRules.otherSeasons(season, seasons)
        opening.add(withContext(Dispatchers.IO) {
            // An anime's seasons have entries of their own in the database.
            library.sounds.load(show, others) + if (place == null || place.malId != null) emptyList() else database.sounds(place.show, others)
        })
    }

    /** By the anime's number at MyAnimeList, else by the show's own IMDb id. */
    private suspend fun databaseEpisode(): OpeningEpisode? {
        val ids = listOfNotNull(videoId, "$show:$season:$episode")
        for (id in ids) {
            val parts = id.trim().lowercase().split(':')
            val number = (if (parts.size == 3) parts[2].toIntOrNull() else null) ?: continue
            val malId = when (parts[0]) {
                "mal" -> parts[1].toIntOrNull()
                "anilist", "kitsu", "anidb" -> library.database.malId(parts[0], parts[1])
                else -> null
            } ?: continue
            return OpeningEpisode.ofAnime(malId, number)
        }
        val imdb = imdbId() ?: return null
        runtime.skipIntroRepository.malEpisode(imdb, season, episode)?.let { (malId, number) -> return OpeningEpisode.ofAnime(malId, number) }
        return OpeningEpisode.ofShow(imdb, season, episode)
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
        val directory = File(runtime.context.cacheDir, "openings")
        return MpvSound(directory, recorder, scope, startsAtBeginning, sink) { from -> ears.any { it.wantsFrom(from) } }.also { mpv = it }.path
    }

    fun onMpvPlaying(seconds: Double) {
        runtime.uiState.value.run { audioTracks.getOrNull(selectedAudioTrackIndex) }?.language?.let { language = it }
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
        if (isOther) onDiscontinuity()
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
        size = runtime.currentVideoSize?.takeIf { it > 0 }
        nameHash = SharedOpenings.nameHash(runtime.currentFilename)
        updateListening()
        scope.launch { addEndings() }
        if (size == null && nameHash == null) return
        scope.launch {
            val own = withContext(Dispatchers.IO) { library.files.of(show).file(season, episode, size, seconds, nameHash) }
            showTold(own, OpeningRules.KEPT)
            if (own?.opening != null && own.ending != null) return@launch
            val place = place.await() ?: return@launch
            fun SharedOpenings.ofThisFile() = file(place.season, place.episode, size, seconds, nameHash)
            for (kind in SharedOpenings.Kind.entries) {
                val file = withContext(Dispatchers.IO) { library.database.shared(place.show, kind) { it.ofThisFile() != null } }?.ofThisFile()
                showTold(file, kind.provider)
            }
        }
    }

    private fun showTold(file: SharedOpenings.File?, provider: String) {
        OpeningRules.told(file?.opening, isOpening = true, duration, provider)?.let(::show)
        OpeningRules.told(file?.ending, isOpening = false, duration, provider)?.let(::show)
    }

    private fun show(found: SkipInterval) {
        runtime.soundSkipIntervals = OpeningRules.adding(found, runtime.soundSkipIntervals)
        runtime.recomputeMergedSkipIntervals()
    }

    /** An ending is listened to only with the anime's songs to compare it with. */
    private suspend fun addEndings() {
        val place = place.await() ?: return
        val malId = place.malId ?: return
        val songs = withContext(Dispatchers.IO) { library.database.songs(malId) }?.endings(place.episode).orEmpty()
        if (songs.isEmpty()) return
        ending = OpeningEar(episode, ::postFound, ::postHeard).also { it.add(songs) }
        updateListening()
    }

    // Samples

    private val ears get() = listOfNotNull(opening, ending)

    fun wantsSamples(format: Format): Boolean {
        if (ears.all { it.isFinished }) return false
        val playing = selected ?: provisional ?: format.also { provisional = it }
        return isSame(format, playing)
    }

    fun onSample(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) {
        ears.firstOrNull { it.wants(timeUs) }?.offer(format, timeUs, data, offset, size)
    }

    fun onDiscontinuity() = ears.forEach { it.onDiscontinuity() }

    fun wantsPlaybackPcm(timeUs: Long) = isLookedUp && ears.any { it.wants(timeUs) && it.needsPlayback(selected) }

    fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, timeUs: Long) {
        ears.firstOrNull { it.wants(timeUs) }?.offer(mono, frames, sampleRate, timeUs)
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
        opening.listen(0.0..min(OpeningRules.listeningEnd(marked), openingEnd ?: Double.MAX_VALUE))
        val stretch = OpeningRules.endingStretch(duration)?.takeUnless { OpeningRules.hasMarkedEnding(segments) }
        ending?.listen(stretch ?: NOTHING)
    }

    /** Called on the ears' threads. */
    private fun postFound(ear: OpeningEar, found: HeardOpening, basis: Basis) {
        scope.launch { if (!ear.isFinished) if (ear === opening) foundOpening(found, basis) else foundEnding(found) }
    }

    private fun postHeard(ear: OpeningEar) {
        scope.launch { if (!ear.isFinished && ear.hasHeardAll) if (ear === opening) finishOpening() else ear.finish() }
    }

    private fun foundEnding(heard: HeardOpening) {
        val found = OpeningRules.ending(heard, duration)
        if (found == null) {
            // The song plays somewhere in the story, and it may still come.
            ending?.forget()
            return
        }
        show(found)
        keep(found)
        ending?.finish()
    }

    private fun foundOpening(heard: HeardOpening, basis: Basis) {
        // A sound two episodes share can be a scene played again: it has to agree with a time somebody told.
        val agrees = OpeningRules.marked(segments)?.let { heard.isSamePlace(HeardOpening(it.startTime, it.endTime)) }
        if (basis == Basis.REPEATED && agrees == false) return
        isAgreed = agrees == true
        isOpen = basis in setOf(Basis.REPEATED, Basis.PAIRED, Basis.GUESSED) && !isAgreed
        isInherited = basis == Basis.INHERITED
        val start = max(0.0, heard.start)
        val found = SkipInterval(start, heard.end, "intro", if (basis <= Basis.UNSURE) OpeningRules.UNSURE else OpeningRules.SOUND)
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

    /** The next time this file plays, what was found is there from the start. */
    private fun keep(found: SkipInterval) {
        if (duration < 60 || size == null && nameHash == null) return
        val times = HeardOpening(found.startTime, min(found.endTime, duration))
        val file = SharedOpenings.File(season, episode, size, duration, nameHash?.let(::listOf))
        val filled = if (OpeningRules.isOpening(found)) file.copy(opening = times) else file.copy(ending = times)
        OpeningLibrary.work.launch(files) { library.files.keep(filled, show) }
    }

    // The end

    fun stop() {
        player?.removeListener(this)
        mpv?.stop()
        finishOpening()
        ending?.finish()
        share()
        scope.cancel()
    }

    /** Stops listening, and keeps how the beginning sounded for the season's other episodes. */
    private fun finishOpening() {
        if (opening.isFinished) return
        val marked = OpeningRules.marked(segments)
        val isSure = marked?.let(OpeningRules::isSure) == true
        val isAgreed = isAgreed
        val saved = Job()
        library.saving = saved
        opening.finish { listener -> save(listener, marked?.let { HeardOpening(it.startTime, it.endTime) }, isSure, isAgreed, saved) }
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
        if (!isSharing || duration < 60 || !place.isCompleted) return
        val opening = OpeningContribution.times(segments.firstOrNull(OpeningRules::isOpening), duration)
        val ending = OpeningContribution.times(segments.firstOrNull(OpeningRules::isEnding), duration)
        val saved = library.saving
        OpeningLibrary.work.launch {
            withTimeoutOrNull(SAVING_MS) { saved.join() }
            val place = place.await() ?: return@launch
            val stored = library.sounds.load(show, season)
            val heard = stored.firstOrNull { it.episode == episode }
            // An anime's own song is ready made, but a dub can have another one.
            val hasSong = place.malId?.let { library.database.songs(it) }?.openings(place.episode).orEmpty().isNotEmpty()
            val learned = heard?.takeIf { opening != null && it.hasSureOpening && (!hasSong || it.isNewSong) }?.let(OpeningContribution::learned)
            val finding = OpeningContribution(
                app = "Nuvio + IPTV ${BuildConfig.VERSION_NAME}", show = place.show, season = place.season, episode = place.episode,
                ids = ids(place), title = title, size = size, duration = duration, nameHash = nameHash,
                audioLanguage = language, opening = opening, ending = ending, learned = learned,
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
        /** How long the next episode waits for the last one to be written. */
        const val SAVING_MS = 5_000L
        val NOTHING = 0.0..-1.0

        /** One after another. */
        val files = Dispatchers.IO.limitedParallelism(1)
    }
}
