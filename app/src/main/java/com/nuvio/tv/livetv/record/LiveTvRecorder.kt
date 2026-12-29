package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import android.util.Log
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.model.redactReportText
import com.nuvio.tv.livetv.stalker.StalkerPlayback
import com.nuvio.tv.livetv.stalker.StalkerMediaPolicy
import com.nuvio.tv.livetv.stalker.StalkerMimeProbe
import com.nuvio.stalker.StalkerStreamRef
import com.nuvio.tv.livetv.stalker.StalkerGateway
import com.nuvio.tv.livetv.player.LiveWatching
import com.nuvio.tv.livetv.player.TsSegmenter
import com.nuvio.tv.livetv.parental.ParentalControls
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Records Live TV channels to the device, and keeps the list of recordings.
 *
 * Each recording is a folder of short pieces with a playlist (the same format as an HLS
 * channel), so it can be watched, paused and skipped through while it's still recording. TS
 * channels are cut into pieces as they arrive ([TsSegmenter]); HLS channels' own pieces are
 * saved as they appear. A dropped connection is retried until the stop time, with the gap
 * marked so playback carries on across it.
 *
 * While anything is recording, [LiveTvRecordingService] keeps the app running in the
 * background (and the box awake, with Wi-Fi on).
 */
@Singleton
class LiveTvRecorder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: com.nuvio.tv.livetv.data.LiveTvPreferences,
    private val stalker: StalkerGateway,
    // Read only by [openRecordings]; recording itself never needs the channel list.
    private val repository: dagger.Lazy<LiveTvRepository> = dagger.Lazy { error("No channel list") },
) {
    val appContext: Context get() = context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    /** Held while a recording is registered and while the background service is judged idle. */
    private val serviceLock = Any()
    private val recordingIds = AtomicLong()
    private val stopRequested = ConcurrentHashMap.newKeySet<String>()
    /** Deleted by hand: when their job ends, their folder isn't written again (saving would make it again). */
    private val deletedIds = ConcurrentHashMap.newKeySet<String>()
    /** Ended here because the job didn't stop in time: when the job does end, it just goes quietly. */
    private val forced = ConcurrentHashMap.newKeySet<String>()
    /** Why a recording was stopped by the app (storage ran out, network folder full…), kept for its end. */
    private val stopReasons = ConcurrentHashMap<String, Pair<String, RecordingProblemCode?>>()
    /**
     * Joins each recording into one file per show as it records, copies network folder
     * recordings across, and keeps other TVs' recordings on the network folder in the list.
     */
    private val recordingFiles = RecordingFiles(context, scope, onLibraryChanged = { load() }, onIdle = { stopServiceIfIdle(); optimizationWorker.changed() })
    /** Catch-up downloads going on: recording id -> the provider (playlist) it's from. */
    private val catchupSources = ConcurrentHashMap<String, String>()

    /**
     * A catch-up download from this provider is going on. Most accounts allow one connection at
     * a time, so a second one would make the provider close the first part way through.
     */
    fun catchupBusy(sourceId: String?): Boolean = sourceId != null && sourceId in catchupSources.values

    private val _recordings = MutableStateFlow<List<LiveTvRecording>>(emptyList())
    /** Every recording, newest first. */
    val recordings: StateFlow<List<LiveTvRecording>> = _recordings.asStateFlow()

    /**
     * [recordings] as lists and playback may use them (see [openRecordings]). [recordings] itself
     * is for recording, which carries on whatever is locked.
     */
    val openRecordings: StateFlow<List<LiveTvRecording>> by lazy {
        combine(
            _recordings,
            repository.get().channels,
            prefs.settings,
            prefs.userState.map { it.lockedGroups }.distinctUntilChanged(),
            combine(ParentalControls.unlocked, ParentalControls.recordingsUnlocked) { _, all -> all }
        ) { list, channels, liveSettings, locked, all ->
            openRecordings(list, channels, liveSettings, locked, all)
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())
    }

    // Worked out from the start, so it is ready by the time a list or a player asks for it.
    init { scope.launch { runCatching { openRecordings } } }

    /** Saves each recording's channel group while the channel is there to ask. */
    @Synchronized
    private fun rememberGroups(channels: List<LiveChannel>) {
        // A recording under way gets it when it ends; its own job is writing until then.
        val missing = _recordings.value.filter { it.groupId == null && !it.fromOtherTv && !it.isRecording }
        if (missing.isEmpty() || channels.isEmpty() || _move.value != null) return
        val byKey = channelsOf(missing, channels)
        for (rec in missing) {
            val channel = byKey[rec.channelKey] ?: continue
            if (!File(rec.dir, "info.json").isFile || recordingFiles.isBusy(File(rec.dir))) continue
            val known = rec.copy(groupId = channel.groupId, group = channel.group)
            if (save(known)) update(known)
        }
    }

    /** The Recordings settings (where to save, what to do when space runs low), kept up to date. */
    @Volatile private var settings = com.nuvio.tv.livetv.model.LiveTvSettings()

    private val settingsRead = CompletableDeferred<Unit>()

    /** Something needs the saved recordings now: they're read without waiting for Home. */
    private val libraryWanted = CompletableDeferred<Unit>()
    private val libraryRead = CompletableDeferred<Unit>()

    /**
     * Returns once the saved recordings have been read from every drive (a sleeping one has to
     * spin up first), so nothing is recorded twice or left out because they weren't listed yet.
     */
    suspend fun awaitLibrary() {
        libraryWanted.complete(Unit)
        withTimeoutOrNull(LIBRARY_WAIT_MS) { libraryRead.await() }
    }

    /** Returns once the saved settings (where to record) and recordings have been read. */
    suspend fun awaitSettings() {
        settingsRead.await()
        awaitLibrary()
    }

    private val _move = MutableStateFlow<MoveProgress?>(null)
    val move: StateFlow<MoveProgress?> = _move.asStateFlow()

    private val optimizationWorker = RecordingHevcQueue(context, scope, recordings,
        enabled = { settings.recordingOptimization == "HEVC" },
        busy = { recordingOptimizationBusy(it) },
        commit = { rec, source, output, duration ->
            synchronized(this) {
                check(!recordingOptimizationBusy(rec) && File(rec.dir, RecordingHevcQueue.PENDING).isFile) { context.inAppLanguage().getString(R.string.iptv_rec_optimization_busy) }
                check(_recordings.value.any { it.id == rec.id && it.dir == rec.dir && it.startedAtMs == rec.startedAtMs && it.status == RecordingStatus.DONE }) { context.inAppLanguage().getString(R.string.iptv_rec_optimization_changed) }
                RecordingHevcBundle.commit(File(rec.dir), source, output, duration)
                val current = _recordings.value.firstOrNull { it.id == rec.id && it.dir == rec.dir }
                current?.let { update(it.copy(sizeBytes = dirSize(File(rec.dir)))) }
            }
        })
    internal val optimization: StateFlow<RecordingHevcQueue.State?> get() = optimizationWorker.state
    internal fun cancelOptimization(id: String) = optimizationWorker.cancel(id)
    internal fun dismissOptimization(shown: RecordingHevcQueue.State) = optimizationWorker.dismiss(shown)

    private fun recordingOptimizationBusy(rec: LiveTvRecording): Boolean =
        jobs.isNotEmpty() || forced.isNotEmpty() || _recordings.value.any { it.isRecording } || _move.value != null ||
            RecordingCommercials.scanning.value != null || (settings.detectCommercials && _recordings.value.any(::queuedForScan)) ||
            recordingFiles.isBusy(File(rec.dir)) || !JoinIndex.finished(File(rec.dir)) ||
            com.nuvio.tv.livetv.data.BackgroundWork.nuvioPlaying.value || com.nuvio.tv.livetv.data.BackgroundWork.liveHold.value ||
            LiveWatching.active.value != null || LiveTvRecordingServer.playedRecently(rec.id, PLAYING_GRACE_MS)

    /** Where new recordings go: the chosen drive, or this device if it isn't plugged in. */
    fun currentStorage(): RecordingStorage.Choice = RecordingStorage.resolve(context, settings.recordingStorage)

    init {
        NetworkFolderStore.init(context)
        // The network folder follows Live TV sync (set up once, every TV and phone gets it).
        NetworkFolderStore.bindSync(context, prefs, scope)
        scope.launch {
            runCatching {
                combine(_recordings, repository.get().channels) { _, channels -> channels }.collect { rememberGroups(it) }
            }
        }
        scope.launch {
            settings = runCatching { prefs.currentSettings() }.getOrDefault(settings)
            settingsRead.complete(Unit)
            // Reading the drives can wait for one to spin up: Home is drawn first, unless a
            // recording is starting or the Recordings page is open.
            launch {
                com.nuvio.tv.livetv.startup.AppSettled.awaitHomeIfOpening(HOME_WAIT_MS)
                libraryWanted.complete(Unit)
            }
            libraryWanted.await()
            try { load() } finally { libraryRead.complete(Unit) }
            optimizationWorker.changed()
            clearOld()
            prefs.settings.collect {
                val daysChanged = it.recordingKeepDays != settings.recordingKeepDays
                val detectionDisabled = settings.detectCommercials && !it.detectCommercials
                val optimizationChanged = it.recordingOptimization != settings.recordingOptimization
                settings = it
                if (daysChanged) clearOld()
                if (detectionDisabled) stopServiceIfIdle()
                if (optimizationChanged || detectionDisabled) optimizationWorker.changed()
            }
        }
        // "Delete recordings after": checked when the app opens (above) and then twice a day.
        scope.launch {
            while (true) {
                delay(CLEAR_OLD_EVERY_MS)
                runCatching { clearOld() }
            }
        }
        // Other TVs' recordings on the network folder: now, then every few minutes.
        scope.launch {
            libraryRead.await()
            while (true) {
                runCatching { recordingFiles.syncLibrary() }
                delay(LIBRARY_SYNC_MS)
            }
        }
        // A drive plugged in or taken out: its recordings appear or go from the list.
        runCatching {
            val filter = android.content.IntentFilter().apply {
                addAction(android.content.Intent.ACTION_MEDIA_MOUNTED)
                addAction(android.content.Intent.ACTION_MEDIA_UNMOUNTED)
                addAction(android.content.Intent.ACTION_MEDIA_EJECT)
                addAction(android.content.Intent.ACTION_MEDIA_REMOVED)
                addDataScheme("file")
            }
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context, i: android.content.Intent) { scope.launch { delay(1_500); load() } }
            }
            androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    private val resumeNotes by lazy { RecordingResumeNotes(File(File(context.filesDir, "livetv"), "recording_resume")) }

    /** Recordings cut off when the app last closed. Each one is handed out once. */
    @Synchronized
    fun takeInterrupted(): List<InterruptedRecording> = resumeNotes.ids().filter { it !in jobs.keys }.mapNotNull { id ->
        resumeNotes.read(id).also { resumeNotes.remove(id) }
    }

    /** Keeps the schedule a running catch-up save came from, so it can be set again if cut off. */
    @Synchronized
    fun noteSchedule(id: String, schedule: String) {
        val note = resumeNotes.read(id) ?: return
        resumeNotes.write(note.recording, note.channel, schedule)
    }

    /** The recording running on [channelKey] on this TV, if any. */
    fun activeFor(channelKey: String): LiveTvRecording? =
        _recordings.value.firstOrNull { it.channelKey == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channelKey) && it.isRecording && !it.fromOtherTv }

    /** Checks the network folder for other TVs' recordings now (the Recordings page opened). */
    fun refreshLibrary() {
        libraryWanted.complete(Unit)
        scope.launch { runCatching { recordingFiles.syncLibrary() } }
    }

    fun playlistFile(rec: LiveTvRecording): File = File(rec.dir, "index.m3u8")

    /** A link the player can open (recordings are served to the player on this device only). */
    @Synchronized
    fun playUrl(rec: LiveTvRecording): String {
        optimizationWorker.changed()
        return LiveTvRecordingServer.urlFor(rec.id, File(rec.dir))
    }

    /**
     * Roughly how much room there is where new recordings go (Long.MAX_VALUE: a network folder
     * that hasn't said).
     */
    fun freeBytes(): Long {
        val c = currentStorage()
        if (c.id == NetworkFolderStore.STORAGE_ID) return NetworkFolderStore.cachedSpace(context)?.first ?: Long.MAX_VALUE
        return c.freeBytes
    }

    /** Storage work performed on IO before the player releases its provider connection. */
    class PreparedStorage internal constructor(
        internal val id: String,
        internal val startedAtMs: Long,
        internal val dir: File,
        internal val toNetwork: Boolean,
        internal val hasSpace: Boolean,
    )

    @Synchronized
    internal fun prepareStorage(title: String): PreparedStorage {
        val now = System.currentTimeMillis()
        val storage = currentStorage()
        if (storage.id != settings.recordingStorage) {
            LiveTvNotice.show(
                if (settings.recordingStorage == NetworkFolderStore.STORAGE_ID) context.inAppLanguage().getString(R.string.iptv_rec_saved_this_device_network, title)
                else if (DriveFolders.isFolderId(settings.recordingStorage) && !DriveFolders.hasAccess(context)) context.inAppLanguage().getString(R.string.iptv_rec_saved_this_device_no_access, title)
                else context.inAppLanguage().getString(R.string.iptv_rec_saved_this_device_no_drive, title)
            )
        }
        // Several channels can start in the same millisecond. Keep numeric IDs and also avoid
        // an existing directory if the clock went backwards since a previous app process.
        var id: String
        var dir: File
        do {
            id = "rec" + recordingIds.updateAndGet { previous -> maxOf(now, previous + 1) }
            dir = File(storage.dir, id)
        } while (dir.exists())
        // A USB drive that's been idle for hours can be slow to wake: a few tries, off Main.
        try {
            var tries = 0
            while (!dir.mkdirs() && !dir.exists() && ++tries < 4) Thread.sleep(250)
            if (!dir.isDirectory) throw java.io.IOException(context.inAppLanguage().getString(R.string.iptv_rec_folder_create_failed))
            JoinIndex.start(dir)
            return PreparedStorage(id, now, dir, storage.id == NetworkFolderStore.STORAGE_ID, ensureSpace(dir, protect = id))
        } catch (failure: Exception) {
            dir.deleteRecursively()
            throw failure
        }
    }

    /** Only an uncommitted preparation can be discarded; active recording directories are kept. */
    @Synchronized
    internal fun discardPreparedStorage(prepared: PreparedStorage) {
        if (_recordings.value.none { it.id == prepared.id }) prepared.dir.deleteRecursively()
    }

    /**
     * Starts recording [channel] from [url] until [stopAtMs]. Returns the new recording, or the
     * one already running on that channel.
     */
    @Synchronized
    fun start(
        channel: LiveChannel,
        url: String,
        title: String,
        episode: String?,
        description: String?,
        programStartMs: Long,
        programStopMs: Long,
        stopAtMs: Long,
        /** A catch-up download: it ends by itself (end of file / end of playlist); no reconnecting. */
        finite: Boolean = false,
        /** Other links to try if the first doesn't work (catch-up variants). */
        fallbacks: List<String> = emptyList(),
        /** Called once it's finished (done or failed). */
        onFinished: (LiveTvRecording) -> Unit = {},
        seriesId: String? = null,
        /** The player has just let go of this channel's connection: wait this long before connecting. */
        startDelayMs: Long = 0L,
        /**
         * Catch-up only: the link for the rest of the show, from this far in (ms). A download that
         * gets cut off carries on from there instead of stopping with part of the show.
         */
        resumeFrom: ((doneMs: Long) -> String?)? = null,
        /** Catch-up only: how long the whole download should be (show plus extra time), in seconds. */
        expectedSec: Double? = null,
        stalkerStream: StalkerStreamRef? = channel.stalkerRef,
        preparedStorage: PreparedStorage? = null,
    ): LiveTvRecording {
        if (!finite) activeFor(channel.key)?.let {
            preparedStorage?.let(::discardPreparedStorage)
            return it
        }
        // Scheduled starts come here without preparing first: a folder that can't be made must
        // end as a failed recording, not an error thrown into the scheduler (that closes the app).
        val prepared = preparedStorage ?: try { prepareStorage(title) } catch (e: Exception) {
            val problem = e.message ?: context.inAppLanguage().getString(R.string.iptv_rec_folder_create_failed)
            LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_guide_recording_start_failed, title, problem))
            val failedAt = System.currentTimeMillis()
            val failed = LiveTvRecording(
                id = "rec$failedAt", channelKey = com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channel.key), channelName = channel.name, channelLogo = channel.logo,
                title = title, episode = episode, description = description,
                programStartMs = programStartMs, programStopMs = programStopMs,
                startedAtMs = failedAt, stopAtMs = stopAtMs, dir = "", seriesId = seriesId,
                fromCatchup = finite, expectedSec = expectedSec ?: 0.0
            ).copy(status = RecordingStatus.FAILED, endedAtMs = failedAt, problem = problem,
                problemCode = RecordingProblemCode.STORAGE)
            runCatching { onFinished(failed) }
            // A scheduled start woke the recording service before coming here: nothing is recording, let it go.
            stopServiceIfIdle()
            return failed
        }
        val now = prepared.startedAtMs
        val id = prepared.id
        val dir = prepared.dir
        val toNetwork = prepared.toNetwork
        val rec = LiveTvRecording(
            id = id,
            // Recordings belong to the original channel, whichever spot they were started from.
            channelKey = com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channel.key),
            channelName = channel.name,
            channelLogo = channel.logo,
            title = title,
            episode = episode,
            description = description,
            programStartMs = programStartMs,
            programStopMs = programStopMs,
            startedAtMs = now,
            stopAtMs = stopAtMs,
            dir = dir.absolutePath,
            seriesId = seriesId,
            fromCatchup = finite,
            expectedSec = expectedSec ?: 0.0
        )
        // Not enough room to start: make room (if allowed) or say so.
        if (!prepared.hasSpace) {
            val failed = rec.copy(status = RecordingStatus.FAILED, endedAtMs = now,
                problem = context.inAppLanguage().getString(R.string.iptv_rec_problem_no_space),
                problemCode = RecordingProblemCode.STORAGE)
            save(failed); update(failed)
            LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_not_enough_space_title, title))
            runCatching { onFinished(failed) }
            stopServiceIfIdle()
            return failed
        }
        save(rec)
        update(rec)
        resumeNotes.write(rec, ChannelSnapshot.of(channel))
        if (finite) channel.sourceId?.let { catchupSources[id] = it }
        recordingFiles.track(dir)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            if (toNetwork) launch { checkNetworkFolder(title) }
            // Accounts with one connection can refuse a new one while the old is still closing.
            if (startDelayMs > 0) delay(startDelayMs)
            try {
                // An add-on channel: recorded from the link the add-on gives for it now.
                val addonLink = if (com.nuvio.tv.livetv.data.AddonChannels.isRef(url)) runCatching {
                    com.nuvio.tv.livetv.data.AddonChannels.pick(channel)
                }.onFailure { LiveTvNotice.show(com.nuvio.tv.livetv.data.AddonChannels.failureMessage(context, it, channel)) }.getOrNull() else null
                record(rec, addonLink?.url ?: url, addonLink?.headers ?: channel.headers, finite, fallbacks, onFinished, channel.sourceId, resumeFrom, expectedSec,
                    stalkerStream?.let { ref -> { stalker.prepare(channel.sourceId, ref) } })
            } finally {
                catchupSources.remove(id)
                // Its last pieces are joined (and go across) now, and the file gets its name.
                recordingFiles.track(dir)
            }
        }
        // Listed as under way before the service starts: an idle check in between would stop it again.
        synchronized(serviceLock) {
            jobs[id] = job
            LiveTvRecordingService.start(context)
        }
        job.start()
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording \"$title\" on ${channel.name} until ${java.util.Date(stopAtMs)}")
        return rec
    }

    /**
     * A recording going to the network folder: says if the folder can't be reached (it records
     * here meanwhile and copies across once it's back) or is nearly full.
     */
    private fun checkNetworkFolder(title: String) {
        val folder = NetworkFolderStore.folder(context) ?: return
        runCatching { folder.space() }
            .onSuccess { space ->
                NetworkFolderStore.rememberSpace(context, space)
                if (space != null && space.first < NETWORK_LOW) LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_network_nearly_full, RecordingStorage.sizeLabel(space.first), title))
            }
            .onFailure { e ->
                LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_network_unreachable_records_here, SmbFolder.describe(context, e, folder.config), title))
            }
    }

    /** Stops a recording now (what's recorded is kept). */
    fun stop(id: String) {
        if (_recordings.value.firstOrNull { it.id == id }?.fromOtherTv == true) {
            LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_other_tv_stop_there))
            return
        }
        stopRequested += id
        resumeNotes.remove(id)
        val job = jobs[id]
        job?.cancel()
        // A recording stuck waiting on a dead connection (or one whose job was lost) can ignore
        // the stop: if it is still "recording" a few seconds later, end it here.
        scope.launch {
            delay(4_000)
            val stuck = _recordings.value.firstOrNull { it.id == id }?.isRecording == true
            if (stuck) forceFinish(id)
        }
    }

    private fun forceFinish(id: String) {
        val latest = _recordings.value.firstOrNull { it.id == id } ?: return
        val dir = File(latest.dir)
        val hasPieces = playlistFileOf(dir).exists()
        if (hasPieces) runCatching { ensureEnded(playlistFileOf(dir)) }
        val done = latest.copy(
            commercialScanPending = settings.detectCommercials && hasPieces,
            status = if (hasPieces) RecordingStatus.DONE else RecordingStatus.FAILED,
            endedAtMs = System.currentTimeMillis(),
            sizeBytes = dirSize(dir),
            problem = if (hasPieces) null else context.inAppLanguage().getString(R.string.iptv_rec_problem_stopped_before_anything),
            problemCode = null
        )
        // Only a recording whose work is still running comes back to clear this. One stopped before
        // it began (in its start delay) never does, and a leftover id kept every optimization waiting.
        if (jobs[id]?.isCompleted == false) forced += id
        resumeNotes.remove(id)
        stopReasons.remove(id)
        save(done); update(done)
        optimizationWorker.request(done)
        recordingFiles.track(dir)
        jobs.remove(id)?.cancel()
        catchupSources.remove(id)
        stopRequested.remove(id)
        stopServiceIfIdle()
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording \"${done.title}\" was stuck; ended by hand: ${done.status}")
    }

    /** Deletes a recording (stopping it first if it's still going). */
    @Synchronized
    fun delete(id: String) {
        optimizationWorker.forget(id)
        val target = _recordings.value.firstOrNull { it.id == id }
        if (target?.fromOtherTv == true && target.isRecording) {
            LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_other_tv_delete_when_done))
            return
        }
        if (jobs.containsKey(id)) deletedIds += id
        if (target?.fromOtherTv != true) stop(id)
        RecordingResume.clear(context, id)
        val rec = _recordings.value.firstOrNull { it.id == id }
        _recordings.update { list -> list.filterNot { it.id == id } }
        rec?.let { r -> scope.launch {
            val d = File(r.dir)
            val net = NetworkFolderStore.isNetworkDir(d)
            // What it has on the network folder, read before its folder here goes.
            val remoteFiles = if (net) recordingFiles.remoteFilesOf(d) else emptyList()
            recordingFiles.untrack(d)
            runCatching { d.deleteRecursively() }
            if (net) {
                // A copy that was under way finishes first.
                delay(2_000)
                if (!recordingFiles.deleteRemote(r.id, remoteFiles)) LiveTvNotice.show(
                    context.inAppLanguage().getString(R.string.iptv_rec_deleted_here_network, r.title, r.id)
                )
            }
        } }
        stopServiceIfIdle()
    }

    /** Keeps [id] for good (never removed by "Delete recordings after"), or lets it go again. */
    @Synchronized
    fun setKeepForever(id: String, keep: Boolean) {
        val rec = _recordings.value.firstOrNull { it.id == id && !it.fromOtherTv } ?: return
        val changed = rec.copy(keepForever = keep)
        update(changed)
        scope.launch {
            synchronized(this@LiveTvRecorder) {
                // A rename or another keep choice may have happened while this save waited.
                _recordings.value.firstOrNull { it.id == id && !it.fromOtherTv }?.let { save(it) }
            }
        }
    }

    /** Saves first, then publishes the new label. Never reports a failed disk/network write as saved. */
    suspend fun rename(expected: LiveTvRecording, title: String): String? = withContext(Dispatchers.IO) {
        synchronized(this@LiveTvRecorder) {
            try {
                fun current() = _move.value == null && _recordings.value.any {
                    it.id == expected.id && it.dir == expected.dir && it.startedAtMs == expected.startedAtMs &&
                        it.title == expected.title && it.status == expected.status && !it.isRecording
                }
                val saved = recordingFiles.rename(expected, title, ::current)
                val renamed = JSONObject(saved).getString("title")
                _recordings.update { list -> list.map { r ->
                    if (r.id == expected.id && r.dir == expected.dir && r.startedAtMs == expected.startedAtMs &&
                        r.title == expected.title && !r.isRecording) r.copy(title = renamed) else r
                } }
                null
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { e.message ?: context.inAppLanguage().getString(R.string.iptv_rec_name_save_failed) }
        }
    }

    suspend fun refreshRecordingTitles() = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()[Job]
        val result = runCatching {
            recordingFiles.refreshTitles(publish = { expected, title, commit ->
                synchronized(this@LiveTvRecorder) {
                    commit()
                    _recordings.update { list -> list.map { r ->
                        if (r.id == expected.id && r.dir == expected.dir && r.startedAtMs == expected.startedAtMs &&
                            r.title == expected.title && r.status == expected.status) r.copy(title = title) else r
                    } }
                }
            }) { job?.isActive != false }
        }
        currentCoroutineContext().ensureActive()
        if (result.isFailure) LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_names_refresh_failed))
    }

    /**
     * "Delete recordings after": deletes this TV's finished recordings older than the chosen
     * number of days. Never one that's still recording, kept for good, partly watched, being
     * played, or another TV's on the network folder.
     */
    private fun clearOld() {
        val days = settings.recordingKeepDays
        if (days <= 0) return
        val cutoff = System.currentTimeMillis() - days * DAY_MS
        val old = _recordings.value.filter { r ->
            !r.isRecording && !r.fromOtherTv && !r.keepForever &&
                (r.endedAtMs ?: r.startedAtMs).let { it in 1L until cutoff } &&
                RecordingResume.load(context, RecordingResume.contentIdFor(r.id)) == null &&
                !LiveTvRecordingServer.playedRecently(r.id, PLAYING_GRACE_MS)
        }
        if (old.isEmpty()) return
        old.forEach { delete(it.id) }
        LiveTvNotice.show(
            if (old.size == 1) context.inAppLanguage().getString(R.string.iptv_rec_deleted_old_one, old.first().title, days)
            else context.inAppLanguage().getString(R.string.iptv_rec_deleted_old_many, old.size, days)
        )
    }

    /** How far a move between drives has got (null when nothing is being moved). */
    data class MoveProgress(
        val title: String, val doneBytes: Long, val totalBytes: Long, val index: Int, val count: Int,
        /** Stop Moving was chosen: it stops as soon as it safely can. */
        val stopping: Boolean = false,
        /** To or from the network folder: a stop waits for the recording being moved now. */
        val network: Boolean = false,
    )

    private class MoveStopped : Exception()

    /** Set by [stopMove]; checked between recordings and, on drives, while copying. */
    @Volatile private var stopMoveAsked = false

    /**
     * Stops the move going on. A copy part way through is thrown away (the recording stays where
     * it was); recordings already moved stay moved. To or from the network folder it stops once
     * the recording being moved now is done, so nothing is left half there.
     */
    fun stopMove() {
        val m = _move.value ?: return
        stopMoveAsked = true
        _move.value = m.copy(stopping = true)
    }

    private fun scanIdle(): Boolean = !BackgroundWork.nuvioPlaying.value && LiveWatching.active.value == null &&
        !BackgroundWork.recordingConversionActive.value && _move.value == null && recordings.value.none { it.isRecording && !it.fromOtherTv }

    /** Why a check is paused, in plain words for the app's log. */
    private fun scanBusyReason(): String = when {
        recordings.value.any { it.isRecording && !it.fromOtherTv } -> "a recording is under way"
        LiveWatching.active.value != null -> "live TV is playing"
        else -> "something is playing"
    }

    /** Why a check under way was called off, in plain words for the app's log. */
    private fun scanStopReason(rec: LiveTvRecording): String {
        val now = recordings.value.firstOrNull { it.id == rec.id }
        return when {
            !settings.detectCommercials -> "commercial detection was turned off"
            _move.value != null -> "recordings are being moved"
            now == null -> "the recording left the recordings list"
            !now.commercialScanPending -> "the recording is no longer waiting for a check"
            now.status != RecordingStatus.DONE -> "the recording is no longer marked finished (${now.status.name.lowercase()})"
            now.dir != rec.dir -> "the recording's folder changed"
            now.startedAtMs != rec.startedAtMs -> "the recording's details changed"
            else -> "the app stopped it"
        }
    }

    private fun queuedForScan(rec: LiveTvRecording): Boolean =
        rec.commercialScanPending && rec.status == RecordingStatus.DONE && !rec.fromOtherTv

    init {
        // Something playing or recording here: a commercial check under way pauses where it is
        // (and carries on from there afterwards) rather than starting over.
        val scanBusy = combine(recordings, BackgroundWork.nuvioPlaying, LiveWatching.active,
            BackgroundWork.recordingConversionActive) { list, playing, live, converting ->
            playing || live != null || converting || list.any { it.isRecording && !it.fromOtherTv }
        }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, true)
        scope.launch {
            // A check cut off by the app closing (or being shut down) leaves its scratch behind.
            RecordingCommercialDetector.leftover(context)?.let { (title, done) ->
                LiveTvLoadReport.add("Commercial check: \"$title\" was cut off when the app last closed" +
                    (done?.let { " (at ${(it * 100).toInt()}%)" } ?: "") + "; it starts again from the beginning")
            }
            combine(recordings, prefs.settings.map { it.detectCommercials }.distinctUntilChanged(),
                scanBusy, move) { list, enabled, busy, moving ->
                // A move can take the folder away, so it's the one thing that stops a check.
                if (!enabled || moving != null) null
                else list.firstOrNull { it.id == RecordingCommercials.scanning.value && queuedForScan(it) }
                    ?: if (busy) null else {
                        val pending = list.asReversed().filter(::queuedForScan)
                        pending.firstOrNull { !recordingFiles.isBusy(File(it.dir)) } ?: pending.firstOrNull()
                    }
            }.distinctUntilChanged { a, b -> a?.id == b?.id && a?.dir == b?.dir && a?.startedAtMs == b?.startedAtMs }
                .collectLatest { rec ->
                    if (rec != null) try {
                        scanRecording(rec, scanBusy)
                    } finally {
                        stopServiceIfIdle()
                    }
                }
        }
    }

    private suspend fun scanRecording(rec: LiveTvRecording, busy: StateFlow<Boolean>): Unit = coroutineScope {
        val dir = File(rec.dir)
        // Let joins, uploads and rapid channel changes settle before occupying a decoder.
        delay(1500)
        while (recordingFiles.isBusy(dir)) delay(2000)
        var edl = rec.detectedCommercials
        // -1 until a try finishes: every try failing shows "Couldn't check" on the recording.
        var found = -1
        RecordingCommercials.scanProgress.value = CommercialScanProgress.LearningLogo()
        RecordingCommercials.scanning.value = rec.id
        // Keep the app awake for the check whenever it's going (again, after a pause).
        val began = android.os.SystemClock.elapsedRealtime()
        fun pct() = when (val progress = RecordingCommercials.scanProgress.value) {
            is CommercialScanProgress.LearningLogo -> "logo analysis (${progress.seconds} s checked)"
            CommercialScanProgress.RestartAfterLowMemory -> "restart after low memory"
            is CommercialScanProgress.Scanning -> "${(progress.fraction * 100).toInt()}%"
        }
        fun took() = ((android.os.SystemClock.elapsedRealtime() - began) / 1000).let { if (it >= 60) "${it / 60} min ${it % 60} s" else "$it s" }
        LiveTvLoadReport.add("Commercial check: started \"${rec.title}\" (${(rec.durationSec / 60).toInt()} min, " +
            "${RecordingCommercialDetector.threads(context)} threads)")
        val awake = launch {
            var first = true
            busy.collect { paused ->
                RecordingCommercials.scanPaused.value = paused
                if (!first || paused) LiveTvLoadReport.add(
                    if (paused) "Commercial check: paused at ${pct()} (${scanBusyReason()})"
                    else "Commercial check: carrying on from ${pct()}")
                first = false
                if (!paused) LiveTvRecordingService.start(context, scanning = true)
            }
        }
        try {
            var attempt = 1
            while (attempt <= 3) {
                busy.first { !it }
                try {
                    val durationMs = (rec.durationSec * 1000).toLong()
                    val sidecar = commercialSidecarBreaks(context, dir, durationMs)
                    found = if (sidecar == null) {
                        edl = RecordingCommercialDetector.scan(context, rec, busy) { RecordingCommercials.scanProgress.value = it }
                        RecordingCommercials.playbackBreaks(playlistFile(rec), edl, durationMs).size
                    } else sidecar.size
                    LiveTvLoadReport.add("Commercial check: finished \"${rec.title}\" in ${took()}: " +
                        if (found > 0) "$found commercial break${if (found == 1) "" else "s"}" else "no commercial breaks found")
                    break
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    LiveTvLoadReport.add("Commercial check: stopped at ${pct()} after ${took()} (${scanStopReason(rec)}); it starts again from the beginning")
                    throw cancelled
                } catch (dropped: RecordingCommercialDetector.Dropped) {
                    // Not a failed try: it starts again once nothing is playing.
                    Log.i(TAG, "Commercial scan dropped while paused to free memory")
                    LiveTvLoadReport.add("Commercial check: dropped at ${pct()} because ${RecordingCommercialDetector.plainReason(dropped)}; it starts again from the beginning")
                    RecordingCommercials.scanProgress.value = CommercialScanProgress.RestartAfterLowMemory
                } catch (e: Exception) {
                    Log.w(TAG, "Commercial scan attempt $attempt failed", e)
                    LiveTvLoadReport.add("Commercial check: try $attempt of 3 failed at ${pct()} after ${took()} because " +
                        RecordingCommercialDetector.plainReason(e) +
                        if (attempt < 3) "; trying again from the beginning in ${30 * attempt} s" else "; giving up (shows Couldn't check)")
                    RecordingCommercials.scanProgress.value = CommercialScanProgress.LearningLogo()
                    if (attempt < 3) delay(30_000L * attempt)
                    attempt++
                }
            }
        } finally {
            awake.cancel()
            if (RecordingCommercials.scanning.value == rec.id) {
                RecordingCommercials.scanning.value = null
                RecordingCommercials.scanPaused.value = false
                RecordingCommercials.scanProgress.value = CommercialScanProgress.LearningLogo()
            }
        }
        currentCoroutineContext().ensureActive()
        synchronized(this@LiveTvRecorder) {
            val current = recordings.value.firstOrNull { it.id == rec.id && it.dir == rec.dir &&
                it.startedAtMs == rec.startedAtMs && queuedForScan(it) } ?: return@coroutineScope
            if (_move.value != null) return@coroutineScope
            val completed = current.copy(commercialScanPending = false, detectedCommercials = edl,
                commercialBreakCount = if (found >= 0) found else current.commercialBreakCount,
                commercialScanFailed = found < 0)
            val saved = dir.isDirectory && save(completed)
            update(completed)
            optimizationWorker.changed()
            if (!saved) Log.w(TAG, "Couldn't persist commercial markers for ${rec.id}")
            if (saved && NetworkFolderStore.isNetworkDir(dir)) recordingFiles.track(dir)
        }
    }

    @Synchronized
    fun requestCommercialScan(id: String) {
        val rec = recordings.value.firstOrNull { it.id == id && !it.fromOtherTv && it.status == RecordingStatus.DONE } ?: return
        if (rec.commercialScanPending || !settings.detectCommercials || _move.value != null) return
        val queued = rec.copy(commercialScanPending = true)
        if (save(queued)) { update(queued); optimizationWorker.changed() }
    }

    /** The drive id a recording is on ("" for this device), or null if its drive isn't plugged in. */
    fun storageIdOf(rec: LiveTvRecording): String? =
        RecordingStorage.choices(context)
            .filter { rec.dir.startsWith(it.dir.absolutePath + File.separator) }
            .maxByOrNull { it.dir.absolutePath.length }?.id

    /**
     * Moves finished recordings to [target] (this device or a plugged-in drive): each folder is
     * copied across, checked, and only then removed from where it was. One move at a time.
     * A recording still being recorded is left where it is.
     */
    @Synchronized
    fun moveTo(ids: List<String>, target: RecordingStorage.Choice) {
        if (_move.value != null) { LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_move_already_moving)); return }
        val list = ids.mapNotNull { id -> _recordings.value.firstOrNull { it.id == id } }
            .filter { !it.isRecording && !it.dir.startsWith(target.dir.absolutePath + File.separator) }
        if (list.isEmpty()) { LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_move_nothing, target.label)); return }
        val total = list.sumOf { dirSize(File(it.dir)) }
        val toNetwork = target.id == NetworkFolderStore.STORAGE_ID
        // The network folder's room is asked for below (it can't be read on this screen).
        if (!toNetwork && total + MOVE_MARGIN > target.freeBytes) {
            LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_move_not_enough_room, target.label, RecordingStorage.sizeLabel(total), RecordingStorage.sizeLabel(target.freeBytes)))
            return
        }
        stopMoveAsked = false
        val network = toNetwork || list.any { NetworkFolderStore.isNetworkDir(File(it.dir)) }
        _move.value = MoveProgress(list.first().title, 0, total, 1, list.size, network = network)
        optimizationWorker.changed()
        scope.launch {
            if (toNetwork) {
                val folder = NetworkFolderStore.folder(context)
                val space = runCatching { folder?.space() }
                val problem = when {
                    folder == null -> context.inAppLanguage().getString(R.string.iptv_rec_move_no_network_folder)
                    space.isFailure -> context.inAppLanguage().getString(R.string.iptv_rec_move_network_unreachable, SmbFolder.describe(context, space.exceptionOrNull()!!, folder.config))
                    else -> space.getOrNull()?.let { (free, _) ->
                        if (total + MOVE_MARGIN > free) context.inAppLanguage().getString(R.string.iptv_rec_move_network_not_enough_room, RecordingStorage.sizeLabel(total), RecordingStorage.sizeLabel(free)) else null
                    }
                }
                space.getOrNull()?.let { NetworkFolderStore.rememberSpace(context, it) }
                if (problem != null) { _move.value = null; LiveTvNotice.show(problem); return@launch }
            }
            var done = 0L
            var moved = 0
            var failure: String? = null
            var stopped = false
            try {
                for ((i, rec) in list.withIndex()) {
                    if (stopMoveAsked) { stopped = true; break }
                    val sizeBefore = done
                    val ok = runCatching {
                        moveOne(rec, target) { copied ->
                            _move.value = MoveProgress(rec.title, sizeBefore + copied, total, i + 1, list.size, stopping = stopMoveAsked, network = network)
                        }
                    }.getOrElse {
                        if (it is MoveStopped) { stopped = true; return@getOrElse false }
                        failure = it.message ?: context.inAppLanguage().getString(R.string.iptv_rec_move_something_wrong); false
                    }
                    if (stopped) break
                    if (!ok) { if (failure == null) failure = context.inAppLanguage().getString(R.string.iptv_rec_move_couldnt_move, rec.title); break }
                    moved++
                    done += dirSize(File(_recordings.value.firstOrNull { it.id == rec.id }?.dir ?: rec.dir))
                }
            } finally {
                _move.value = null
                optimizationWorker.changed()
                stopMoveAsked = false
            }
            LiveTvNotice.show(
                when {
                    stopped && moved == 0 -> context.inAppLanguage().getString(R.string.iptv_od_move_stopped_none)
                    stopped -> context.inAppLanguage().getString(R.string.iptv_od_move_stopped, moved, list.size, target.label)
                    failure != null && moved == 0 -> context.inAppLanguage().getString(R.string.iptv_rec_move_failed_none, failure)
                    failure != null -> context.inAppLanguage().getString(R.string.iptv_rec_move_failed_some, moved, list.size, target.label, failure)
                    moved == 1 -> context.inAppLanguage().getString(R.string.iptv_rec_move_done_one, list.first().title, target.label)
                    else -> context.inAppLanguage().getString(R.string.iptv_rec_move_done_many, moved, target.label)
                }
            )
        }
    }

    private fun moveOne(rec: LiveTvRecording, target: RecordingStorage.Choice, onCopied: (Long) -> Unit): Boolean {
        val src = File(rec.dir)
        if (!src.isDirectory) return false
        if (!NetworkFolderStore.isNetworkDir(src)) RecordingHevcBundle.recover(src)
        // Its pieces are still being joined (or copied across) just after it finished.
        if (recordingFiles.isBusy(src)) throw IllegalStateException(context.inAppLanguage().getString(R.string.iptv_rec_move_still_saving, rec.title))
        // To or from the network folder: copied across (or down) and checked, then removed from where it was.
        val fromNetwork = NetworkFolderStore.isNetworkDir(src)
        if (target.id == NetworkFolderStore.STORAGE_ID || fromNetwork) {
            if (fromNetwork && recordingFiles.waitingBytes(src) > 0) throw IllegalStateException(context.inAppLanguage().getString(R.string.iptv_rec_move_still_copying, rec.title))
            val dst = if (target.id == NetworkFolderStore.STORAGE_ID) recordingFiles.moveIn(src, onCopied) else recordingFiles.moveOut(src, target.dir, onCopied)
            update(rec.copy(dir = dst.absolutePath))
            runCatching { src.deleteRecursively() }
            return true
        }
        val root = target.dir.apply { mkdirs() }
        val dst = File(root, src.name)
        if (dst.exists()) throw IllegalStateException(context.inAppLanguage().getString(R.string.iptv_rec_move_already_on, rec.title, target.label))
        // Copied into a hidden folder first (info.json last), so a half-copy is never taken for a recording.
        val tmp = File(root, ".moving-" + src.name)
        tmp.deleteRecursively()
        tmp.mkdirs()
        var copied = 0L
        val files = src.walkTopDown().filter { it.isFile }.toList()
        val ordered = files.filter { it.name != "info.json" } + files.filter { it.name == "info.json" }
        for (f in ordered) {
            val out = File(tmp, f.relativeTo(src).path)
            out.parentFile?.mkdirs()
            f.inputStream().use { input -> java.io.FileOutputStream(out).use { o ->
                val buf = ByteArray(256 * 1024)
                var unsynced = 0L
                while (true) {
                    if (stopMoveAsked) { runCatching { o.close() }; tmp.deleteRecursively(); throw MoveStopped() }
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    copied += n
                    unsynced += n
                    // Written out to the drive every few MB, so the progress shows the drive's real
                    // speed (otherwise Android holds it in memory, the bar races ahead, then sits
                    // at the end of each file while the drive catches up).
                    if (unsynced >= MOVE_SYNC_BYTES) { runCatching { o.fd.sync() }; unsynced = 0 }
                    onCopied(copied)
                }
                if (unsynced > 0) runCatching { o.fd.sync() }
            } }
            if (out.length() != f.length()) { tmp.deleteRecursively(); throw IllegalStateException(context.inAppLanguage().getString(R.string.iptv_rec_move_copy_wrong_size, rec.title)) }
        }
        if (!tmp.renameTo(dst)) { tmp.deleteRecursively(); throw IllegalStateException(context.inAppLanguage().getString(R.string.iptv_rec_move_copy_finish_failed, target.label)) }
        // The copy is complete: the list points at it, then the old one goes.
        val moved = rec.copy(dir = dst.absolutePath)
        update(moved)
        runCatching { src.deleteRecursively() }
        return true
    }

    /** Changes when a running recording stops. */
    fun extend(id: String, stopAtMs: Long) {
        val rec = _recordings.value.firstOrNull { it.id == id } ?: return
        val r = rec.copy(stopAtMs = stopAtMs)
        save(r); update(r)
        synchronized(this) { resumeNotes.read(id)?.let { resumeNotes.write(r, it.channel, it.schedule) } }
    }

    // ------------------------------------------------------------------ recording

    private suspend fun record(
        start: LiveTvRecording,
        firstUrl: String,
        initialHeaders: Map<String, String>,
        finite: Boolean = false,
        fallbacks: List<String> = emptyList(),
        onFinished: (LiveTvRecording) -> Unit = {},
        sourceId: String? = null,
        resumeFrom: ((doneMs: Long) -> String?)? = null,
        expectedSec: Double? = null,
        resolveStream: (suspend () -> StalkerPlayback)? = null,
    ) {
        val links = ArrayDeque((listOf(firstUrl) + fallbacks).distinct())
        /** Why a connection failed, in words, and whether watching may have caused it. */
        fun dropped(what: String): String =
            if (sourceId != null && LiveWatching.sourceId == sourceId)
                context.inAppLanguage().getString(R.string.iptv_rec_problem_while_watching_same_provider, what)
            else what
        var url = links.removeFirst()
        var headers = initialHeaders
        var policy: StalkerMediaPolicy? = null
        var streamMimeType: String? = null
        val dir = File(start.dir)
        var rec = start
        var problem: String? = null
        var problemCode: RecordingProblemCode? = null
        fun looksHls(link: String) = link.lowercase().substringBefore('?').endsWith(".m3u8") || link.contains("m3u8", ignoreCase = true) ||
            com.nuvio.tv.livetv.model.PlaylistSource.asksForHls(link)
        var isHls = false
        // Catch-up saved as HLS: the plain (TS) form to switch to if the HLS one sends nothing,
        // as the player does when watching (some providers' HLS replays never deliver).
        try {
            resolveStream?.invoke()?.let { stream ->
                url = stream.url; headers = stream.headers; policy = stream.policy; streamMimeType = stream.mimeType
            }
            if (streamMimeType == StalkerMimeProbe.DASH) throw java.io.IOException(StalkerMimeProbe.DASH_RECORDING_UNAVAILABLE)
            isHls = streamMimeType == StalkerMimeProbe.HLS || looksHls(url)
            val tsLink = if (finite && isHls) links.firstOrNull { !looksHls(it) } else null
            val triedHls = isHls
            if (isHls) {
                val hlsOutcome = try {
                    recordHls(rec, url, headers, dir, finite, tsLink != null, { dropped(it) }, resolveStream, policy) { d, size -> rec = progress(rec, d, size) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (tsLink == null) throw e
                    HLS_SENT_NOTHING to null
                }
                problem = hlsOutcome.first
                problemCode = hlsOutcome.second
                if (problem == HLS_SENT_NOTHING && tsLink != null && rec.id !in stopRequested) {
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording \"${rec.title}\": the HLS replay sent nothing in ${HLS_GIVE_UP_MS / 1000} s; saving the TS one instead")
                    links.remove(tsLink)
                    url = tsLink
                    isHls = false
                    problem = null
                    problemCode = null
                }
            }
            if (!isHls) {
                val segmenter = TsSegmenter(dir) { _ -> }
                var first = true
                var tries = 0
                // The link turned out to be a playlist: saved as HLS below instead.
                var answeredAsPlaylist = false
                try { while (scope.isActive && rec.id !in stopRequested && System.currentTimeMillis() < currentStop(rec.id)) {
                    val refreshLink = !first && !finite && resolveStream != null
                    if (!first) {
                        if (finite) {
                            // A catch-up download that got cut off carries on from where it got to
                            // (a new link starting there); one that never started gets a few tries.
                            if (++tries > (if (segmenter.totalSec > 0) 10 else 3)) break
                            if (segmenter.totalSec > 0) {
                                url = resumeFrom?.invoke((segmenter.totalSec * 1000).toLong()) ?: break
                            }
                            segmenter.reconnected(); delay(3_000L * tries.coerceAtMost(5))
                        } else {
                            // A live recording reconnects until its end.
                            segmenter.reconnected(); delay(3_000)
                        }
                    }
                    first = false
                    val hadSec = segmenter.totalSec
                    try {
                        if (refreshLink) resolveStream?.invoke()?.let { stream ->
                            if (stream.mimeType == StalkerMimeProbe.DASH || stream.mimeType == StalkerMimeProbe.HLS || looksHls(stream.url))
                                throw IllegalStateException(context.inAppLanguage().getString(R.string.iptv_rec_problem_portal_format_changed))
                            if (policy !== stream.policy) policy?.retire()
                            url = stream.url; headers = stream.headers; policy = stream.policy
                        }
                        val c = com.nuvio.tv.livetv.player.LiveHttp.open(url, headers, 30_000, policy)
                        if (c.responseCode !in 200..299) {
                            problem = dropped(context.inAppLanguage().getString(R.string.iptv_rec_problem_http, c.responseCode))
                            problemCode = null
                            rec = noteProblem(rec, problem)
                            c.disconnect()
                            // Catch-up: try the other link forms.
                            if (finite && links.isNotEmpty()) url = links.removeFirst()
                            continue
                        }
                        // Looked at until something has been saved. A portal's format is already
                        // checked when its link is made.
                        val answer = if (resolveStream == null && segmenter.totalSec == 0.0)
                            com.nuvio.tv.livetv.player.PlaylistSniffer() else null
                        c.inputStream.use { input ->
                            val buf = ByteArray(64 * 1024)
                            var lastSave = 0L
                            // The size so far, counted as it's written: adding up every piece on the
                            // drive every 5 s got slower the longer it recorded (slow on USB drives).
                            var sizeNow = dirSize(dir)
                            var lowChecks = 0
                            // Catch-up to the network folder comes in only as fast as it goes across.
                            val holdForNetwork = finite && NetworkFolderStore.isNetworkDir(dir)
                            var sinceHoldCheck = 0L
                            while (scope.isActive && rec.id !in stopRequested && System.currentTimeMillis() < currentStop(rec.id)) {
                                val n = input.read(buf)
                                if (n < 0) break
                                if (answer?.sees(buf, 0, n) == true) { answeredAsPlaylist = true; break }
                                segmenter.write(buf, 0, n)
                                sizeNow += n
                                if (holdForNetwork) {
                                    sinceHoldCheck += n
                                    if (sinceHoldCheck >= HOLD_CHECK_BYTES) {
                                        sinceHoldCheck = 0
                                        if (!holdForCopy(rec, dir)) break
                                    }
                                }
                                val now = System.currentTimeMillis()
                                if (now - lastSave > 5_000) {
                                    lastSave = now
                                    rec = progress(rec, segmenter.totalSec, sizeNow)
                                    // Low three checks running (15 s), not one odd answer from the drive.
                                    if (ensureSpace(dir, protect = rec.id)) lowChecks = 0
                                    else if (++lowChecks >= 3) {
                                        stopReasons.putIfAbsent(rec.id, context.inAppLanguage().getString(R.string.iptv_rec_problem_storage_ran_out) to RecordingProblemCode.STORAGE)
                                        stopRequested += rec.id
                                    }
                                }
                            }
                        }
                        if (answeredAsPlaylist) { c.disconnect(); break }
                        problem = null
                        problemCode = null
                        if (finite) {
                            // The provider closed the download. That's the end only if the whole
                            // show came in: providers also close one early (another connection
                            // on the account, often the next catch-up download), and that looks
                            // the same. Short: carry on from where it got to, unless a carry-on
                            // link brought nothing new (the provider has no more of it).
                            val got = segmenter.totalSec
                            val short = expectedSec != null && got < expectedSec - SHORT_SLACK_SEC
                            val nothingNew = tries > 0 && got - hadSec < 60.0
                            if (!short || nothingNew || rec.id in stopRequested) break
                            problem = dropped(context.inAppLanguage().getString(R.string.iptv_rec_problem_closed_early)) + context.inAppLanguage().getString(R.string.iptv_rec_problem_carried_on)
                            problemCode = null
                            rec = noteProblem(rec, problem)
                            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                                "Recording \"${rec.title}\": the provider closed the download at ${got.toInt() / 60} of ${(expectedSec ?: 0.0).toInt() / 60} min; carrying on from there"
                            )
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (!dir.exists() || !dir.canWrite()) {
                            // A USB drive waking up (or briefly busy) can look gone for a few
                            // seconds: give it up to 30 s to come back before calling it removed.
                            var back = false
                            for (i in 0 until 10) {
                                delay(3_000)
                                if (dir.exists() && dir.canWrite()) { back = true; break }
                            }
                            if (!back) {
                                // The drive it was recording to was taken out.
                                problem = context.inAppLanguage().getString(R.string.iptv_rec_problem_drive_removed)
                                problemCode = RecordingProblemCode.STORAGE
                                break
                            }
                        }
                        problem = dropped(if (resolveStream != null) context.inAppLanguage().getString(R.string.iptv_rec_problem_stalker_dropped) else context.inAppLanguage().getString(R.string.iptv_rec_problem_connection_dropped, redactReportText(e.message ?: e.javaClass.simpleName))) + context.inAppLanguage().getString(R.string.iptv_rec_problem_reconnected)
                        // A plain connection drop with no link to refresh from is offline; a
                        // Stalker drop is re-resolved, so it carries no code (it may come back).
                        problemCode = if (resolveStream != null) null else RecordingProblemCode.OFFLINE
                        rec = noteProblem(rec, problem, problemCode)
                        Log.w(TAG, "Recording ${rec.id}: ${if (resolveStream != null) "Stalker connection failed" else e.message}")
                    }
                }
                } finally {
                    // A manual stop cancels the coroutine while it reads. Close the buffered
                    // last piece on that path too, before the recording is marked finished.
                    // A playlist: nothing here to publish, the HLS saver writes its own.
                    if (answeredAsPlaylist) segmenter.discard() else {
                        segmenter.finish(ended = true)
                        rec = progress(rec, segmenter.totalSec, dirSize(dir))
                    }
                }
                if (answeredAsPlaylist && rec.id !in stopRequested) {
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording \"${rec.title}\": the link answered with a playlist; saving it as HLS")
                    // Gives up on silence only as the other form of a catch-up that already sent nothing.
                    val outcome = recordHls(rec, url, headers, dir, finite, triedHls, { dropped(it) }, resolveStream, policy) { d, size -> rec = progress(rec, d, size) }
                    problem = outcome.first
                    problemCode = outcome.second
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Stopped by hand: finish below.
        } catch (e: Exception) {
            problem = if (resolveStream != null) StalkerGateway.failureMessage(e) else redactReportText(e.message ?: e.javaClass.simpleName)
            // Classify the raw failure, not the wording above: the Stalker sentence and the
            // exception text are both English at this point, and the code is what the
            // scheduler matches on from now on.
            problemCode = RecordingProblemCode.fromText(e.message)
        } finally {
            policy?.retire()
            run {
                // Already ended by [forceFinish] (and maybe deleted since): nothing more to do.
                if (forced.remove(rec.id)) {
                    stopRequested.remove(rec.id)
                    stopServiceIfIdle()
                    return@run
                }
                val byHand = rec.id in stopRequested
                // Stopped by the app (storage, network folder): that's why, not the last connection hiccup.
                stopReasons.remove(rec.id)?.let { (reason, code) -> problem = reason; problemCode = code }
                if (problem == HLS_SENT_NOTHING) {
                    problem = context.inAppLanguage().getString(R.string.iptv_rec_problem_hls_sent_nothing)
                    problemCode = null
                }
                val latest = _recordings.value.firstOrNull { it.id == rec.id } ?: rec
                val hasPieces = playlistFileOf(dir).exists()
                val incompleteArchive = resolveStream != null && finite && !byHand && expectedSec != null && latest.durationSec < expectedSec - SHORT_SLACK_SEC
                if (hasPieces) ensureEnded(playlistFileOf(dir))
                val finalProblem = if (incompleteArchive) context.inAppLanguage().getString(R.string.iptv_rec_problem_archive_incomplete)
                    else if (hasPieces) problem?.takeIf { latest.durationSec < (latest.stopAtMs - latest.startedAtMs) / 1000.0 * 0.9 }
                    else if (byHand) context.inAppLanguage().getString(R.string.iptv_rec_problem_stopped_before_anything)
                    else (problem ?: context.inAppLanguage().getString(R.string.iptv_rec_problem_nothing_recorded))
                // The code only travels with the problem it was set for: a replaced or
                // dropped problem (archive incomplete, stopped by hand, recorded enough
                // anyway) carries no code, so the scheduler falls back to the words.
                val finalCode = if (finalProblem != null && finalProblem == problem) problemCode else null
                val done = latest.copy(
                    commercialScanPending = settings.detectCommercials && hasPieces && !incompleteArchive,
                    status = if (hasPieces && !incompleteArchive) RecordingStatus.DONE else RecordingStatus.FAILED,
                    endedAtMs = System.currentTimeMillis(),
                    sizeBytes = dirSize(dir),
                    problem = finalProblem,
                    problemCode = finalCode
                )
                // Its final state is written whenever its folder is still there, even if the list
                // lost it while it recorded: skipping that left info.json saying "recording", and the
                // next start treated it as cut off by a crash. A recording deleted by hand stays gone.
                val listed = _recordings.value.any { it.id == done.id }
                val keep = done.id !in deletedIds && File(done.dir).isDirectory
                if (keep) {
                    save(done); update(done); optimizationWorker.request(done)
                    if (!listed) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording \"${done.title}\" had dropped out of the list while it recorded: its final state is saved and it's listed again")
                } else if (listed && done.id !in deletedIds) {
                    // Its folder is gone (the drive was pulled out): nothing to write, but the list must
                    // stop saying "recording", or the channel can't be recorded again until a restart.
                    update(done)
                }
                deletedIds.remove(done.id)
                resumeNotes.remove(rec.id)
                jobs.remove(rec.id)
                optimizationWorker.changed()
                stopRequested.remove(rec.id)
                stopServiceIfIdle()
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording \"${done.title}\" finished: ${done.status}" + (done.problem?.let { " ($it)" } ?: ""))
                // Stopped by hand before anything came in: not a failure to try again later.
                if (!(byHand && done.status == RecordingStatus.FAILED)) runCatching { onFinished(done) }
            }
        }
    }

    private fun currentStop(id: String): Long = _recordings.value.firstOrNull { it.id == id }?.stopAtMs ?: 0L

    /** Shows what's going wrong while it's still recording (Recordings shows it under the title). */
    private fun noteProblem(rec: LiveTvRecording, problem: String?, code: RecordingProblemCode? = null): LiveTvRecording {
        val latest = _recordings.value.firstOrNull { it.id == rec.id } ?: rec
        val r = latest.copy(problem = problem, problemCode = code)
        update(r)
        return r
    }

    private fun progress(rec: LiveTvRecording, durationSec: Double, size: Long): LiveTvRecording {
        val latest = _recordings.value.firstOrNull { it.id == rec.id } ?: rec
        val advanced = durationSec > latest.durationSec
        val r = latest.copy(durationSec = durationSec, sizeBytes = size,
            problem = if (advanced) null else latest.problem,
            problemCode = if (advanced) null else latest.problemCode)
        save(r); update(r)
        val dir = File(r.dir)
        if (NetworkFolderStore.isNetworkDir(dir)) {
            recordingFiles.kick()
            // Pieces piling up here because the network folder isn't taking them: stop cleanly.
            recordingFiles.stopReason(dir)?.let { why ->
                if (stopReasons.putIfAbsent(r.id, why to null) == null) {
                    stopRequested += r.id
                    LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_title_reason, r.title, why))
                }
            }
        }
        return r
    }

    /**
     * Catch-up to the network folder: waits (blocking, on the recording's own thread) while the
     * download is too far ahead of the copy, so it comes in no faster than it can go across.
     * False when the recording should stop instead (stopped, out of time, or the folder stuck).
     */
    private fun holdForCopy(rec: LiveTvRecording, dir: File): Boolean {
        var heldSince = 0L
        while (recordingFiles.shouldHold(dir)) {
            if (!scope.isActive || rec.id in stopRequested || System.currentTimeMillis() >= currentStop(rec.id)) return false
            val now = System.currentTimeMillis()
            if (heldSince == 0L) heldSince = now
            recordingFiles.kick()
            if (now - heldSince > 60_000L) recordingFiles.heldStopReason()?.let { why ->
                if (stopReasons.putIfAbsent(rec.id, why to null) == null) {
                    stopRequested += rec.id
                    LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_title_reason, rec.title, why))
                }
                return false
            }
            Thread.sleep(500)
        }
        return true
    }

    /**
     * HLS channel: saves each piece as it appears ([com.nuvio.tv.livetv.player.HlsPieces]): a live
     * channel from its newest pieces (a short lead-in, not its whole look-back window), a catch-up
     * show all of it; a separate sound stream too. Returns a problem and its code, or nulls.
     */
    private suspend fun recordHls(
        rec: LiveTvRecording,
        url: String,
        headers: Map<String, String>,
        dir: File,
        finite: Boolean,
        /** There's another (TS) link to switch to: give up on HLS if it sends nothing in a while. */
        canGiveUp: Boolean,
        dropped: (String) -> String,
        resolveStream: (suspend () -> StalkerPlayback)? = null,
        initialPolicy: StalkerMediaPolicy? = null,
        onProgress: (Double, Long) -> Unit
    ): Pair<String?, RecordingProblemCode?> {
        val began = System.currentTimeMillis()
        var policy = initialPolicy
        val connect: (String, Map<String, String>) -> HttpURLConnection = { address, requestHeaders ->
            com.nuvio.tv.livetv.player.LiveHttp.open(address, requestHeaders, 30_000, policy)
        }
        val hls = com.nuvio.tv.livetv.player.HlsPieces
        // A live channel that can't be reached yet is tried again until the stop time, like a TS
        // one; a catch-up save fails at once and is tried again by the scheduler.
        suspend fun <T> reached(connectOnce: () -> T): T {
            while (true) {
                try {
                    return connectOnce()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (finite || rec.id in stopRequested || System.currentTimeMillis() + RECONNECT_MS >= currentStop(rec.id)) throw e
                    val what = context.inAppLanguage().getString(R.string.iptv_rec_problem_connection_dropped, redactReportText(e.message ?: e.javaClass.simpleName))
                    noteProblem(rec, dropped(what) + context.inAppLanguage().getString(R.string.iptv_rec_problem_reconnected),
                        if (resolveStream != null) null else RecordingProblemCode.OFFLINE)
                    delay(RECONNECT_MS)
                }
            }
        }
        val (firstText, firstUrl) = reached { com.nuvio.tv.livetv.player.LiveHttp.fetch(url, headers, policy) }
        val choice = if (hls.isMaster(firstText)) {
            hls.pick(firstUrl, firstText, null) ?: return context.inAppLanguage().getString(R.string.iptv_rec_problem_stream_unreadable) to null
        } else null
        val videoUrl = choice?.videoUrl ?: firstUrl
        val audioUrl = choice?.audioUrl
        val video = com.nuvio.tv.livetv.player.HlsPieces.Track(videoUrl, dir, if (audioUrl != null) "v" else "", headers, connect)
        video.recordCommercialCues = true
        val audio = audioUrl?.let { com.nuvio.tv.livetv.player.HlsPieces.Track(it, dir, "a", headers, connect) }
        fun nothingYet() = canGiveUp && video.saved.isEmpty() && System.currentTimeMillis() - began > HLS_GIVE_UP_MS
        // As for TS: low on space three checks running (15 s) stops the recording. Checked from
        // here because a catch-up show saves all its pieces in one pass of the loop below.
        var spaceCheckedAt = began
        var lowChecks = 0
        fun checkSpace() {
            val now = System.currentTimeMillis()
            if (now - spaceCheckedAt < 5_000) return
            spaceCheckedAt = now
            if (ensureSpace(dir, protect = rec.id)) lowChecks = 0
            else if (++lowChecks >= 3) {
                stopReasons.putIfAbsent(rec.id, context.inAppLanguage().getString(R.string.iptv_rec_problem_storage_ran_out) to RecordingProblemCode.STORAGE)
                stopRequested += rec.id
            }
        }
        // A stop (or an HLS replay that's sent nothing) cuts a piece part way instead of waiting
        // for it: some providers send a whole show as one long piece, at viewing speed.
        listOfNotNull(video, audio).forEach { t ->
            t.stopNow = { checkSpace(); rec.id in stopRequested || nothingYet() }
            t.keepCut = { rec.id in stopRequested }
        }
        val playlist = playlistFileOf(dir)
        val videoFile = if (audio != null) File(dir, "video.m3u8") else playlist
        val audioFile = File(dir, "audio.m3u8")
        var vm = if (choice == null) hls.parseMedia(firstText, recordCommercialCues = true) else reached { video.fetch() }
        var am = audio?.let { track -> reached { track.fetch() } }
        if (vm.encrypted || am?.encrypted == true) return context.inAppLanguage().getString(R.string.iptv_rec_problem_encrypted) to null
        var masterWritten = false
        var masterHasAudio = false
        fun writePlaylists(ended: Boolean) {
            if (audio == null) { video.write(playlist, ended); return }
            // The picture plays on its own: a channel whose sound track is late or broken still
            // gets a playable recording (before, nothing was written until both had a piece, and
            // Watch said it couldn't be played for the whole recording). The sound is added to
            // the master as soon as it has a piece.
            if (video.saved.isEmpty()) return
            val hasAudio = audio.saved.isNotEmpty()
            if (hasAudio) audio.write(audioFile, ended)
            video.write(videoFile, ended)
            if (!masterWritten || masterHasAudio != hasAudio) {
                if (hasAudio) hls.writeMaster(playlist, choice!!, videoFile.name, audioFile.name)
                else hls.writeVideoMaster(playlist, choice!!, videoFile.name)
                masterWritten = true
                masterHasAudio = hasAudio
            }
        }
        // Catch-up to the network folder: before each piece, wait while too much is still to go
        // across (the pieces saved so far are listed first, so they can be sent meanwhile).
        if (finite && NetworkFolderStore.isNetworkDir(dir)) listOfNotNull(video, audio).forEach { t ->
            t.beforePiece = { if (recordingFiles.shouldHold(dir)) { writePlaylists(ended = false); holdForCopy(rec, dir) } }
        }
        var problem: String? = null
        var problemCode: RecordingProblemCode? = null
        var lastProgressAt = System.currentTimeMillis()
        var lastProgressSec = 0.0
        suspend fun refreshPortalPlaylist() {
            val fresh = resolveStream?.invoke() ?: return
            if (fresh.mimeType == StalkerMimeProbe.DASH) throw java.io.IOException(StalkerMimeProbe.DASH_RECORDING_UNAVAILABLE)
            if (policy !== fresh.policy) policy?.retire()
            policy = fresh.policy
            val (text, servedAt) = com.nuvio.tv.livetv.player.LiveHttp.fetch(fresh.url, fresh.headers, policy)
            val refreshed = if (hls.isMaster(text)) hls.pick(servedAt, text, null) else null
            if ((refreshed?.audioUrl != null) != (audio != null)) throw IllegalStateException(context.inAppLanguage().getString(R.string.iptv_rec_problem_portal_audio_changed))
            video.url = refreshed?.videoUrl ?: servedAt
            audio?.url = refreshed?.audioUrl ?: audio?.url.orEmpty()
            vm = if (refreshed == null) hls.parseMedia(text, recordCommercialCues = true) else video.fetch()
            am = audio?.fetch()
            if (vm.encrypted || am?.encrypted == true) throw IllegalStateException(context.inAppLanguage().getString(R.string.iptv_rec_problem_encrypted_portal))
            lastProgressAt = System.currentTimeMillis()
        }
        // The size so far: the whole folder is added up at most once a minute (every few seconds
        // got slow on USB drives as a long recording's pieces piled up).
        var sizeAt = 0L
        var sizeKnown = 0L
        fun sizeSoFar(): Long {
            val t = System.currentTimeMillis()
            if (t - sizeAt >= 60_000L) { sizeAt = t; sizeKnown = dirSize(dir) }
            return sizeKnown
        }
        while (scope.isActive && rec.id !in stopRequested && System.currentTimeMillis() < currentStop(rec.id)) {
            if (nothingYet()) return HLS_SENT_NOTHING to null
            // A live channel starts with a short lead-in before now; a catch-up show from its start.
            // A catch-up show's list has every piece at once: each piece gets a few tries, and the
            // saved part shows (and plays) as it comes in instead of only at the end.
            val tries = if (finite) 3 else 1
            var shownAt = System.currentTimeMillis()
            val shown: (() -> Unit)? = if (!finite) null else ({
                val t = System.currentTimeMillis()
                if (t - shownAt > 5_000) {
                    shownAt = t
                    writePlaylists(ended = false)
                    onProgress(video.totalSec, sizeSoFar())
                }
            })
            video.saveNew(vm, tries, shown) { m -> if (finite) 0 else hls.startIndex(m.pieces, LIVE_LEAD_MS) }
            if (audio != null && am != null) audio.saveNew(am!!, tries, shown) { a -> if (finite) 0 else hls.matchingStart(a.pieces, video) }
            writePlaylists(ended = false)
            onProgress(video.totalSec, sizeSoFar())
            if (video.totalSec > lastProgressSec) { lastProgressSec = video.totalSec; lastProgressAt = System.currentTimeMillis() }
            else if (resolveStream != null && !finite && System.currentTimeMillis() - lastProgressAt > 20_000L) refreshPortalPlaylist()
            // A finished playlist (a catch-up show): everything's saved.
            if (finite && vm.ended) break
            delay((vm.target * 1000L / 2).coerceIn(1_000L, 6_000L))
            try {
                vm = video.fetch()
                if (audio != null) am = audio.fetch()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = dropped(if (resolveStream != null) context.inAppLanguage().getString(R.string.iptv_rec_problem_stalker_dropped) else context.inAppLanguage().getString(R.string.iptv_rec_problem_connection_dropped, redactReportText(e.message ?: e.javaClass.simpleName))) + context.inAppLanguage().getString(R.string.iptv_rec_problem_reconnected)
                // As in the TS loop: a plain drop with no link to refresh from is offline.
                problemCode = if (resolveStream != null) null else RecordingProblemCode.OFFLINE
                // A live channel's list moves on while it's away, so it starts again at the newest
                // pieces. A catch-up show's list is the same one: carry on from the last piece
                // saved (starting over saved the start of the show twice).
                if (!finite) { video.restart(); audio?.restart() } else { video.markGap(); audio?.markGap() }
                delay(3_000)
                if (resolveStream != null) refreshPortalPlaylist()
            }
        }
        if (nothingYet()) return HLS_SENT_NOTHING to null
        // The folder can be gone by now (the recording deleted while it was stopping).
        if (dir.exists()) writePlaylists(ended = true)
        return problem to problemCode
    }

    // ------------------------------------------------------------------ list and files

    private fun playlistFileOf(dir: File) = File(dir, "index.m3u8")

    /** Adds the "finished" mark to a playlist if it hasn't got one. */
    private fun ensureEnded(playlist: File) = runCatching {
        // Picture and sound saved separately: the end mark goes in each of their playlists.
        com.nuvio.tv.livetv.player.HlsPieces.mediaPlaylists(playlist).forEach { f ->
            val text = f.readText()
            if (!text.contains("#EXT-X-ENDLIST")) f.appendText("#EXT-X-ENDLIST\n")
        }
    }

    /** A recording's size: its files here, plus (network recordings) what's on the network folder. */
    private fun dirSize(dir: File): Long =
        runCatching { dir.listFiles()?.sumOf { it.length() } ?: 0L }.getOrDefault(0L) +
            (if (NetworkFolderStore.isNetworkDir(dir)) NetworkMarker.bytes(dir) else 0L)

    private fun save(rec: LiveTvRecording): Boolean {
        // Deleted while its job was still ending: writing it would make its folder again.
        if (rec.id in deletedIds) return false
        return runCatching {
            val dir = File(rec.dir).apply { mkdirs() }
            val tmp = File(dir, "info.json.tmp")
            tmp.writeText(rec.toJson().toString())
            val f = File(dir, "info.json")
            if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
        }.isSuccess
    }

    private fun update(rec: LiveTvRecording) {
        if (rec.id in deletedIds) return
        _recordings.update { list -> (list.filterNot { it.id == rec.id } + rec).sortedByDescending { it.startedAtMs } }
    }

    /**
     * Makes sure there's room to keep recording in [dir]: below 500 MB free, either deletes the
     * oldest finished recordings on that drive (if set to) or says no. [protect]: never deleted.
     */
    private fun ensureSpace(dir: File, protect: String): Boolean {
        // A USB drive that's asleep or busy can answer "0 free" for a moment (and a folder that
        // couldn't be made yet always does): that's "can't tell", not "full", so it doesn't stop
        // or refuse a recording. Only a drive that really says how big it is counts as full.
        fun free(): Long {
            var f: File? = dir
            while (f != null && !f.exists()) f = f.parentFile
            val at = f ?: return Long.MAX_VALUE
            val total = runCatching { at.totalSpace }.getOrDefault(0L)
            if (total <= 0L) return Long.MAX_VALUE
            return runCatching { at.usableSpace }.getOrDefault(Long.MAX_VALUE)
        }
        // A network recording only keeps its newest pieces here: a little room is enough, and
        // nothing here is deleted to make room (its "Space to use on this device" limit applies).
        if (NetworkFolderStore.isNetworkDir(dir)) return free() >= NETWORK_MIN_FREE
        if (free() >= MIN_FREE) return true
        if (settings.recordingSpaceRule != "DELETE_OLDEST") return false
        val drive = dir.parentFile?.absolutePath ?: return false
        val oldest = _recordings.value
            .filter { !it.isRecording && it.id != protect && File(it.dir).parentFile?.absolutePath == drive && !NetworkFolderStore.isNetworkDir(File(it.dir)) }
            // Never one kept for good or being watched.
            .filter { !it.keepForever && !LiveTvRecordingServer.playedRecently(it.id, PLAYING_GRACE_MS) }
            .sortedBy { it.startedAtMs }
        for (r in oldest) {
            if (free() >= MIN_FREE) break
            LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_storage_low_deleted_oldest, r.title))
            RecordingResume.clear(context, r.id)
            _recordings.update { list -> list.filterNot { it.id == r.id } }
            runCatching { File(r.dir).deleteRecursively() }
        }
        return free() >= MIN_FREE
    }

    private fun load() {
        // Wakes the drives before the lock is taken, so nothing else waits on it meanwhile.
        runCatching { RecordingStorage.choices(context).forEach { it.dir.list() } }
        readLibrary()
    }

    /** Reads the recordings folders on every drive. Ones that were still recording when the app closed are finished off. */
    @Synchronized
    private fun readLibrary() {
        val out = ArrayList<LiveTvRecording>()
        val folders = RecordingStorage.choices(context).map { it.dir } +
            File(context.filesDir, "recordings") +
            // Network recordings stay listed even if the folder's set-up was removed.
            NetworkFolderStore.root(context)
        folders.distinctBy { it.absolutePath }.flatMap { root -> root.listFiles()?.filter { it.isDirectory }.orEmpty() }.forEach { d ->
            if (!NetworkFolderStore.isNetworkDir(d)) runCatching { RecordingHevcBundle.recover(d) }
                .onFailure { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording optimization cleanup is pending (${it.javaClass.simpleName})") }
            val info = File(d, "info.json")
            val read = runCatching { LiveTvRecording.fromJson(JSONObject(info.readText()), d.absolutePath, context.inAppLanguage().getString(R.string.iptv_gear_recording)) }.getOrNull() ?: return@forEach
            // Another TV's recording on the network folder: shown as it is there, never changed here.
            if (NetworkFolderStore.isNetworkDir(d) && NetworkMarker.isMirror(d)) {
                // That TV stopped sending it part way (closed, asleep, off the network): ended here,
                // so it can be watched as far as it got or deleted, instead of "recording" for good.
                out += if (read.isRecording && recordingFiles.mirrorStalled(d)) read.copy(
                    fromOtherTv = true, status = RecordingStatus.DONE,
                    endedAtMs = NetworkMarker.mirrorChangedAt(d).takeIf { it > 0 } ?: d.lastModified(),
                    problem = context.inAppLanguage().getString(R.string.iptv_rec_problem_other_tv_stopped),
                    problemCode = null
                ) else read.copy(fromOtherTv = true)
                return@forEach
            }
            val rec = read
            if (!jobs.containsKey(rec.id) && recordingFiles.needsWork(d)) recordingFiles.track(d)
            if (rec.isRecording && !jobs.containsKey(rec.id)) {
                val playlist = playlistFileOf(d)
                val fixed = if (playlist.exists()) {
                    ensureEnded(playlist)
                    rec.copy(status = RecordingStatus.DONE, commercialScanPending = settings.detectCommercials, endedAtMs = d.lastModified(), sizeBytes = dirSize(d),
                        problem = context.inAppLanguage().getString(R.string.iptv_rec_problem_app_closed_early), problemCode = null)
                } else rec.copy(status = RecordingStatus.FAILED, problem = context.inAppLanguage().getString(R.string.iptv_rec_problem_app_closed_nothing), problemCode = null)
                save(fixed)
                out += fixed
            } else out += rec
        }
        // This TV's recordings under way (another TV's come from the folder as they are now).
        _recordings.update { current ->
            val running = current.filter { it.isRecording && !it.fromOtherTv }
            (out.filterNot { o -> running.any { it.id == o.id } } + running).sortedByDescending { it.startedAtMs }
        }
    }

    fun stopServiceIfIdle() = synchronized(serviceLock) { stopIdleService() }

    private fun stopIdleService() {
        // A recording that's done here can still be going across to the network folder (a fast
        // catch-up download outruns the copy): the service keeps the app awake until it's there.
        if (settings.detectCommercials && scanIdle() && recordingFiles.problem == null &&
            recordings.value.any(::queuedForScan)) {
            LiveTvRecordingService.start(context, scanning = true)
            return
        }
        if (recordingFiles.hasNetworkWork()) return
        if (jobs.isEmpty() || _recordings.value.none { it.isRecording && !it.fromOtherTv }) LiveTvRecordingService.stop(context)
    }

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection =
        com.nuvio.tv.livetv.player.LiveHttp.open(url, headers, 30_000)

    private fun fetchText(url: String, headers: Map<String, String>): String =
        open(url, headers).inputStream.use { it.readBytes().toString(Charsets.UTF_8) }


    private companion object {
        const val TAG = "LiveTvRecorder"
        /** The longest the saved recordings wait for Home when the app opens. */
        const val HOME_WAIT_MS = 8_000L
        /** The longest anything waits for the saved recordings (a drive that never answers). */
        const val LIBRARY_WAIT_MS = 30_000L
        /** Below this much free space, recording stops (or the oldest recordings make room). */
        const val MIN_FREE = 500L * 1024 * 1024
        /** How often other TVs' recordings on the network folder are checked for. */
        const val LIBRARY_SYNC_MS = 3L * 60_000
        const val DAY_MS = 24L * 60 * 60_000
        /** How often "Delete recordings after" checks again while the app stays open. */
        const val CLEAR_OLD_EVERY_MS = 12L * 60 * 60_000
        /** A recording played this recently counts as being watched (not deleted for its age). */
        const val PLAYING_GRACE_MS = 6L * 60 * 60_000
        /** Network recordings: the least free room on this device to start or keep going. */
        const val NETWORK_MIN_FREE = 100L * 1024 * 1024
        /** Below this much free on the network folder, a new recording warns it may stop early. */
        const val NETWORK_LOW = 2L * 1024 * 1024 * 1024
        /** Room to leave free on the drive being moved to. */
        const val MOVE_MARGIN = 200L * 1024 * 1024
        /** How much a move between drives writes before making the drive save it (keeps the progress honest). */
        const val MOVE_SYNC_BYTES = 8L * 1024 * 1024
        /** A live HLS recording starts this far before now (the newest pieces), not at the channel's look-back start. */
        const val LIVE_LEAD_MS = 30_000L
        const val RECONNECT_MS = 3_000L
        /** A catch-up HLS replay that's saved nothing after this long: switch to the TS link. */
        const val HLS_GIVE_UP_MS = 20_000L
        /** A catch-up download this much shorter than asked for was cut off (links go by the minute). */
        const val SHORT_SLACK_SEC = 120.0
        /** A catch-up download to the network folder checks how far ahead of the copy it is this often. */
        const val HOLD_CHECK_BYTES = 4L * 1024 * 1024
        const val HLS_SENT_NOTHING = "The HLS replay sent nothing"
    }
}
