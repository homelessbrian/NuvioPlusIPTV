package com.nuvio.tv.livetv.player

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import android.util.Log
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.stalker.StalkerStreamRef
import com.nuvio.tv.livetv.stalker.StalkerGateway
import com.nuvio.tv.livetv.stalker.StalkerMediaPolicy
import com.nuvio.tv.livetv.stalker.StalkerPlayback
import com.nuvio.tv.livetv.stalker.StalkerMimeProbe
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class LivePlaybackState(
    val channelKey: String? = null,
    val isBuffering: Boolean = false,
    val isPlaying: Boolean = false,
    val error: String? = null,
    val reconnectAttempt: Int = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    /** The stream's pixel-shape flag (1 = square pixels). */
    val pixelRatio: Float = 1f,
    /** Non-null while an archive (catch-up) program is playing instead of the live stream. */
    val catchupTitle: String? = null,
    /**
     * You paused it (play/pause), as opposed to it just not playing yet: between channels and
     * while reconnecting it isn't playing either, and that must not count as paused.
     */
    val userPaused: Boolean = false,
    /** First-frame evidence for observers; reset with the rest of the state on channel changes. */
    val hasRenderedVideoFrame: Boolean = false
) {
    /** [key] is playing as it airs: not one of its past shows. */
    fun playsLive(key: String): Boolean = channelKey == key && catchupTitle == null
}

data class LiveTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean,
    /** Closed captions inside the video: which kind ([LiveCaptions.CC1]…), or null for subtitles. */
    val kind: String? = null,
    /** The track's language code ("en", "es"…), if it says. */
    val language: String? = null,
    /** Audio channels (2 stereo, 6 for 5.1), 0 if unknown. */
    val channels: Int = 0
)

/**
 * One ExoPlayer shared by the guide preview window and the full-screen player, so going
 * full screen (and back) never re-buffers the stream — just like TiviMate.
 */
@OptIn(UnstableApi::class)
@Singleton
class LiveTvPlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val stalker: StalkerGateway,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var adaptiveBuffer = newLiveBuffer()
    internal fun newLiveBuffer() = AdaptiveLiveBuffer(scope, ::isAdaptiveRemoteLiveSource) {
        currentChannel?.let { tryChannelBackup(it, "could not rebuild its live buffer") }
    }

    init { ChannelAudioSync.init(context) }

    /**
     * The playing channel's audio sync (see [ChannelAudioSync]), read as the sound is played so a
     * change applies at once. Channels with none set cost nothing.
     */
    internal fun withAudioSync(
        source: androidx.media3.exoplayer.source.MediaSource,
        paneKey: String? = null,
    ): androidx.media3.exoplayer.source.MediaSource =
        // AudioDelayMediaSource moves the sound earlier by what it's given (it makes up for a
        // Bluetooth headset's lag in movies); our value is "sound later", so it goes in negative.
        com.nuvio.tv.ui.screens.player.AudioDelayMediaSource(source) { -ChannelAudioSync.ms(paneKey ?: currentChannel?.key) * 1000L }

    var adaptiveLiveBufferEnabled: Boolean = false
        set(value) { field = value; adaptiveBuffer.enabled = value && adaptiveBuffer.paneBytes == 0 }

    private var _player: ExoPlayer? = null
    val player: ExoPlayer? get() = _player

    private val _state = MutableStateFlow(LivePlaybackState())
    val state: StateFlow<LivePlaybackState> = _state.asStateFlow()

    private var currentChannel: LiveChannel? = null
    private var stalkerResolveJob: Job? = null
    /** The add-on channel playing (as listed, its link a placeholder): reconnects ask the add-on again. */
    private var activeAddonChannel: LiveChannel? = null
    private var stalkerGeneration = 0L
    private var activeStalkerRef: StalkerStreamRef? = null
    private var stalkerMediaPolicy: StalkerMediaPolicy? = null
    private var stalkerMimeType: String? = null

    // ---------------------------------------------------------------- pause and rewind

    private val timeshift = LiveTvTimeshift(context).also {
        // Nothing is recording when the app starts: whatever's left from last time (the app
        // closed or the box switched off while paused) goes.
        it.cleanLeftovers(listOf(java.io.File(context.cacheDir, "timeshift"), it.baseDir))
    }
    /**
     * Catch-up replays (TS) saved to the device while they play, and played from there: skipping
     * back is instant, and so is skipping ahead as far as the replay has come in. Before, every
     * skip asked the provider for the replay again from the new point. HLS replays can already
     * skip within themselves and are played as before.
     */
    private val replayCache = LiveTvTimeshift(context)
    /** Settings: save catch-up replays while they play (see [replayCache]). */
    var catchupCache: Boolean = true
    @Volatile private var replayLocal = false
    private var replayJob: Job? = null

    private fun stopReplayCache() {
        replayJob?.cancel()
        replayJob = null
        replayLocal = false
        if (replayCache.session != null) replayCache.stop()
    }

    /** Starts saving the catch-up at [url] and plays it from the device once the first part is in. */
    private fun startReplayCache(channel: LiveChannel, url: String): Boolean {
        val p = _player ?: return false
        replayCache.baseDir = timeshift.baseDir
        if (!replayCache.hasRoomFor(120)) return false
        val session = replayCache.start(url, channel.headers, keepMinutes = null, reconnect = false, label = "Catch-up save", refreshStream = bufferResolver(channel), policy = stalkerMediaPolicy, mimeType = stalkerMimeType) ?: return false
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: saving the replay while it plays, for instant skipping")
        p.stop()
        replayJob?.cancel()
        replayJob = scope.launch {
            val f = java.io.File(session.playUri.path ?: "")
            var waited = 0
            while (waited < 15_000 && !(f.exists() && f.length() > 0)) { delay(200); waited += 200 }
            if (replayCache.session != session || currentUrl != url) return@launch
            archiveStartPending = true
            if (!f.exists() || f.length() == 0L) {
                // Nothing came in to save: play it straight from the provider, as before (any
                // other links for this replay are tried from there if it fails).
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: nothing came in to save; playing it directly")
                replayCache.stop()
                p.setMediaSource(buildMediaSource(url, channel.headers, isLive = false))
            } else {
                replayLocal = true
                p.setMediaSource(localRecordingSource(session.playUri), 0L)
            }
            p.prepare()
            p.playWhenReady = true
        }
        return true
    }
    var timeshiftEnabled: Boolean = true
    var timeshiftMinutes: Int = 10
    /** Rewind anytime: full-screen channels play through a rolling buffer (see [startAlwaysBuffer]). */
    var rewindAlways: Boolean = false
    @Volatile private var bufferStorageId: String? = null

    /**
     * The buffer goes on the drive set for recordings (a USB drive has far more room). Looked up
     * off the main thread: a drive that's asleep takes seconds to answer, and the app opens
     * meanwhile. Until it answers, the buffer uses this device.
     */
    fun setBufferStorage(id: String) {
        if (id == bufferStorageId) return
        val first = bufferStorageId == null
        bufferStorageId = id
        scope.launch {
            val dir = withContext(Dispatchers.IO) {
                runCatching { com.nuvio.tv.livetv.record.RecordingStorage.resolve(context, id).timeshiftDir }.getOrNull()
            } ?: return@launch
            // Another place was chosen while this one was being looked up.
            if (bufferStorageId == id) useBufferDir(dir, first)
        }
    }

    private fun useBufferDir(dir: java.io.File, first: Boolean) {
        val old = timeshift.baseDir
        timeshift.baseDir = dir
        // The drive's own leftovers on first use this session (nothing is recording yet), and
        // the old place's when the setting changes.
        timeshift.cleanLeftovers(listOf(timeshift.baseDir), olderThanMs = if (first) 60_000L else 15 * 60_000L)
        if (old != timeshift.baseDir) timeshift.cleanLeftovers(listOf(old), olderThanMs = 15 * 60_000L)
    }

    /** The current buffer was started by Rewind Anytime (not by pausing). */
    @Volatile private var alwaysBuffer = false
    @Volatile private var bufferStartedAt = 0L
    /** A channel whose buffer kept failing: played directly until another channel is picked. */
    @Volatile private var bufferFailedKey: String? = null
    private val tuneReport = FastTuneReport()
    private var tuneMediaId: String? = null
    /** Non-null only while the player is reading the shared TS input rather than its saved pieces. */
    private var fastLive: LiveTvTimeshift.Session? = null
    private var fastPausePosition: Long? = null
    private var fastWasPaused = false
    private var historyMonitor: Job? = null
    private var pendingProviderTune: Job? = null
    private var directResponse: DirectTsHandoff? = null
    private var directRelease: Job? = null

    private fun retireDirectResponse() {
        val tracked = directResponse ?: return
        directResponse = null
        val prior = directRelease
        val latest = tracked.retire()
        directRelease = when {
            prior?.isActive != true -> latest
            latest == null -> prior
            else -> scope.launch { prior.join(); latest.join() }
        }
    }

    private fun fastTsCandidate(channel: LiveChannel, url: String, mime: String?): Boolean =
        channel.drm == null &&
            channel.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID &&
            channel.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID &&
            (url.startsWith("http://", true) || url.startsWith("https://", true)) &&
            !LiveStreamFormats.isHls(url) &&
            !url.substringBefore('?').endsWith(".mpd", true) &&
            when (mime) {
                MimeTypes.VIDEO_MP2T -> true
                null -> url.substringBefore('?').endsWith(".ts", true) ||
                    url.substringAfter('?', "").substringBefore('#').split('&').any { it.equals("output=ts", true) }
                else -> false
            }

    private fun shouldBuffer(channel: LiveChannel, catchupTitle: String?, fastTs: Boolean, startFullscreen: Boolean): Boolean =
        rewindAlways && timeshiftEnabled && catchupTitle == null && channel.drm == null &&
            stalkerMimeType != StalkerMimeProbe.DASH &&
            (fastTs || startFullscreen || com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.value) &&
            channel.key != bufferFailedKey && (fastTs || timeshift.minutesThatFit(timeshiftMinutes) >= 1)

    /**
     * Rewind anytime: the channel is recorded from the moment it starts, and you watch from the
     * recording a few seconds behind live, so you can skip back at any time (up to the buffer
     * length) without having paused. One connection to the provider, as always.
     */
    private fun startAlwaysBuffer(channel: LiveChannel, url: String, fastTs: Boolean, handoff: Boolean): Boolean {
        val p = _player ?: return false
        // Short on space: a shorter buffer rather than none.
        val minutes = if (fastTs && !timeshift.answersWithPlaylist(url)) timeshiftMinutes else timeshift.minutesThatFit(timeshiftMinutes).coerceAtLeast(1)
        if (minutes < timeshiftMinutes) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Rewind buffer: room for $minutes of $timeshiftMinutes min; using $minutes")
        var started: LiveTvTimeshift.Session? = null
        val onPlaylist: (() -> Unit)? = if (stalkerMediaPolicy == null && hlsFallback?.mayBePlaylist(url) == true) {
            { scope.launch { playlistInBuffer(channel, url, started) } }
        } else null
        // A ".ts" link known to be HLS is still asked as TS: the buffer goes by the answer, and
        // reading a stream that has turned back into TS as a playlist would never end.
        val bufferMime = forcedMime?.takeUnless { it == MimeTypes.APPLICATION_M3U8 && LiveStreamFormats.isTsLink(url) }
        val session = timeshift.start(url, channel.headers, minutes, refreshStream = bufferResolver(channel),
            policy = stalkerMediaPolicy, mimeType = bufferMime ?: stalkerMimeType, fastTs = fastTs, fastTsHandoff = handoff,
            onPlaylist = onPlaylist) ?: return false
        started = session
        alwaysBuffer = true
        bufferStartedAt = System.currentTimeMillis()
        shiftPrepared = false
        _shiftStartedAt.value = session.startedAtMs
        shiftJob?.cancel()
        session.liveTs?.let { factory ->
            fastLive = session
            val id = tuneMediaId
            val item = MediaItem.Builder().setUri("rewind://live/stream.ts")
                .setMediaId(requireNotNull(id)).setMimeType(MimeTypes.VIDEO_MP2T).build()
            adaptiveBuffer.sourceChanged()
            val source = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(
                factory, com.nuvio.tv.livetv.multiview.liveTsExtractors()
            ).createMediaSource(item).let(::withAudioSync)
            p.setMediaSource(source)
            p.prepare()
            p.playWhenReady = true
            historyMonitor = scope.launch {
                while (timeshift.session === session && timeshift.historyAvailable && timeshift.isRecording) {
                    if (hasFastHistory()) { tuneReport.historyReady(id); break }
                    delay(200)
                }
            }
            return true
        }
        shiftJob = scope.launch {
            var waited = 0
            val f = java.io.File(session.playUri.path ?: "")
            // TS publishes a short first piece before the next six-second piece is ready.
            // Start with the intended live offset already saved, rather than play that short
            // piece and run out. HLS already saves its own lead-in before publishing a playlist.
            fun ready() = f.exists() && f.length() > 0 &&
                (session.kind != LiveTvTimeshift.Kind.TS || timeshift.savedMs >= LOCAL_LIVE_OFFSET_MS)
            while (waited < 15_000 && !ready()) { delay(200); waited += 200 }
            if (timeshift.session !== session || _player !== p) return@launch
            if (!ready()) { bufferFailed(); return@launch }
            p.setMediaSource(localRecordingSource(session.playUri))
            p.prepare()
            p.playWhenReady = true
            shiftPrepared = true
        }
        return true
    }

    /** The rewind buffer asked for a ".ts" link and got a playlist. */
    private fun playlistInBuffer(channel: LiveChannel, url: String, session: LiveTvTimeshift.Session?) {
        if (currentChannel?.key != channel.key || currentUrl != url) return
        // Remembered, so the next direct start goes straight to HLS without asking twice.
        hlsFallback?.started(url, MimeTypes.APPLICATION_M3U8)
        // The shared live view ended: start a buffer that saves it as HLS. Others carry on by themselves.
        if (session != null && timeshift.session === session && session.restartForPlaylist) bufferFailed()
    }

    /** The buffer couldn't keep up (or the stream won't record): play this channel directly. */
    private fun bufferFailed() {
        val ch = currentChannel ?: return
        // The shared start got a playlist: the next buffer saves it as HLS, so don't rule it out.
        if (timeshift.session?.restartForPlaylist != true) {
            bufferFailedKey = ch.key
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Rewind buffer failed on ${ch.name}; playing it directly")
        }
        goLiveFresh()
    }

    /** Drops the buffer and plays the channel again from now (a new buffer, if it's on). */
    private fun goLiveFresh() {
        val ch = currentChannel ?: return
        val url = currentUrl
        stopShift()
        currentUrl = null
        keepingAddon { play(ch, overrideUrl = url.takeIf { it != ch.url }) }
    }

    /**
     * Plays the channel already on again with the link it has. An add-on channel stays one, so a
     * later retry still asks its add-on for a new link instead of repeating an expired one.
     */
    private inline fun keepingAddon(replay: () -> Unit) {
        val addon = activeAddonChannel?.takeIf { it.key == currentChannel?.key }
        replay()
        if (addon != null && currentChannel?.key == addon.key) activeAddonChannel = addon
    }

    /** Going full screen with Rewind Anytime on: switch the channel over to the buffer. */
    private fun watchFullscreen() {
        scope.launch {
            com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collect { full ->
                val ch = currentChannel ?: return@collect
                if (!full || !rewindAlways || fastLive != null || _shiftStartedAt.value != null || _recordingPlayback.value != null) return@collect
                // The in-flight tune will see the fullscreen intent when it opens the source.
                // Retiring the previous stream can leave its channel and URL here until then.
                if (_state.value.catchupTitle != null || _player == null || currentUrl == null ||
                    pendingProviderTune?.isActive == true) return@collect
                goLiveFresh()
            }
        }
    }

    /**
     * Left / Right should skip in the buffer: always after a pause; with Rewind Anytime, once
     * you're more than a few seconds behind live (otherwise they keep their usual jobs).
     */
    fun shiftIsBehind(): Boolean {
        if (_ownTimeline.value) {
            val p = _player ?: return false
            if (_state.value.userPaused || !p.isCurrentMediaItemDynamic) return true
            val offset = p.currentLiveOffset
            if (offset == C.TIME_UNSET) return false
            // Past how far behind live it normally plays (so one skip back already counts).
            val target = runCatching {
                p.currentTimeline.getWindow(p.currentMediaItemIndex, androidx.media3.common.Timeline.Window()).liveConfiguration?.targetOffsetMs
            }.getOrNull()?.takeIf { it != C.TIME_UNSET } ?: 10_000L
            return offset > target + OWN_BEHIND_MS
        }
        if (_shiftStartedAt.value == null) return false
        if (!alwaysBuffer || _state.value.userPaused) return true
        val pos = shiftPositionWallMs() ?: return false
        return System.currentTimeMillis() - pos > 20_000
    }

    /**
     * Changing channel now would lose your place: live TV is paused, or playing more than 20
     * seconds behind live, on the pause buffer (or an add-on game's own rewind window). False at live.
     */
    fun losesPausedSpot(): Boolean {
        if (_recordingPlayback.value != null || _state.value.catchupTitle != null) return false
        if (_ownTimeline.value) return _player?.isCurrentMediaItemDynamic == true && shiftIsBehind()
        if (_shiftStartedAt.value == null) return false
        if (_state.value.userPaused) return true
        val position = shiftPositionWallMs() ?: return false
        return System.currentTimeMillis() - position > 20_000
    }

    @Volatile private var shiftReloads = 0

    /** Plays the buffer again from [positionMs] (after it ran dry or a read error). */
    private fun reloadShiftAt(positionMs: Long, why: String) {
        val p = _player ?: return
        val session = timeshift.session ?: return
        val absolutePosition = timeshift.trimmedMs + positionMs
        shiftReloads++
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: $why; picking up again")
        shiftJob?.cancel()
        shiftJob = scope.launch {
            delay(1_500)
            if (timeshift.session != session) return@launch
            // Never below what's actually still in the buffer (older parts may have been
            // trimmed since): a position earlier than that would just fail the same way again.
            // The player counts from the first part still in the buffer, so take off what has been
            // trimmed by now. (Comparing the two as they stood asked for a place past the newest part
            // once more had been trimmed than the buffer holds.)
            val startAt = (absolutePosition - timeshift.trimmedMs).coerceAtLeast(0L)
            shiftStartPending = startAt == 0L
            p.setMediaSource(localRecordingSource(session.playUri), startAt)
            p.prepare()
            p.playWhenReady = true
            shiftPrepared = true
        }
    }

    /** The earliest point the buffer still has (wall clock), while playing from it. */
    fun shiftEarliestWallMs(): Long? = _shiftStartedAt.value?.let { it + timeshift.trimmedMs }

    private val _shiftStartedAt = MutableStateFlow<Long?>(null)
    /** Non-null while playing from a pause-and-rewind recording: when the recording started. */
    val shiftStartedAt: StateFlow<Long?> = _shiftStartedAt.asStateFlow()
    private var shiftPrepared = false
    /** Pause buffer: a start position of 0 that still has to be applied once the buffer's real timeline is in (see onTimelineChanged). */
    @Volatile private var shiftStartPending = false
    private var shiftJob: Job? = null

    /** Wall-clock time of what's on screen while playing a recording, or null. */
    fun shiftPositionWallMs(): Long? {
        val start = _shiftStartedAt.value ?: return null
        val p = _player ?: return start
        if (fastLive != null) return start + (fastPausePosition ?: p.currentPosition.coerceAtLeast(0L))
        return start + timeshift.trimmedMs + if (shiftPrepared) p.currentPosition.coerceAtLeast(0) else 0L
    }

    /** Seek thumbnails: the rewind buffer's list of pieces on this box, while playing from it. */
    val shiftPlaylistFile: java.io.File?
        get() {
            if (_shiftStartedAt.value == null || !shiftCanSeek()) return null
            return timeshift.session?.playUri?.path?.let { java.io.File(it) }?.takeIf { it.exists() }
        }

    /** Skipping back and forward works on every recording (TS ones are saved in pieces too now). */
    fun shiftCanSeek(): Boolean = if (fastLive != null) hasFastHistory()
        else (timeshift.session != null && shiftPrepared) || _recordingPlayback.value != null || _ownTimeline.value

    private fun hasFastHistory(): Boolean =
        timeshift.historyAvailable && timeshift.savedMs - timeshift.trimmedMs >= LOCAL_LIVE_OFFSET_MS

    /** Switch only in response to seeking or resuming a pause the forward reader can no longer serve. */
    private fun playFastHistory(session: LiveTvTimeshift.Session, positionMs: Long, play: Boolean) {
        val p = _player ?: return
        if (fastLive !== session || timeshift.session !== session) return
        val trimmed = timeshift.trimmedMs
        val position = positionMs.coerceIn(trimmed, timeshift.savedMs.coerceAtLeast(trimmed)) - trimmed
        timeshift.setLivePaused(true)
        fastLive = null
        fastPausePosition = null
        shiftStartPending = position == 0L
        shiftPrepared = true
        p.setMediaSource(localRecordingSource(session.playUri), position)
        p.prepare()
        p.playWhenReady = play
    }

    private fun pauseFastLive(p: ExoPlayer) {
        shiftJob?.cancel()
        fastWasPaused = true
        if (fastPausePosition == null) fastPausePosition = p.currentPosition.coerceAtLeast(0L)
        p.pause()
        _state.value = _state.value.copy(userPaused = true, isBuffering = false)
        timeshift.setLivePaused(true)
    }

    private fun resumeFastLive(session: LiveTvTimeshift.Session, p: ExoPlayer) {
        val position = fastPausePosition ?: p.currentPosition.coerceAtLeast(0L)
        if (timeshift.liveReaderViable && p.playerError == null && p.playbackState != Player.STATE_ENDED) {
            timeshift.setLivePaused(false)
            fastPausePosition = null
            p.play()
            return
        }
        shiftJob?.cancel()
        shiftJob = scope.launch {
            _state.value = _state.value.copy(isBuffering = true)
            var waited = 0
            fun canResume() = hasFastHistory() && timeshift.savedMs >= position + HISTORY_RESUME_LEAD_MS
            while (timeshift.historyAvailable && timeshift.isRecording && !canResume() && waited < 15_000) {
                delay(200); waited += 200
            }
            if (_player !== p || timeshift.session !== session || fastLive !== session) return@launch
            if (canResume()) playFastHistory(session, position, true)
            else bufferFailed()
        }
    }

    /** Analytics events carry the originating media timeline even when a newer tune uses the same player. */
    private fun onFastSourceEnded(id: String?) {
        val session = fastLive ?: return
        if (id == null || tuneMediaId != id || fastPausePosition != null) return
        scope.launch {
            // Leave the player's callback batch before preparing a replacement source.
            kotlinx.coroutines.yield()
            if (fastLive === session && timeshift.session === session && tuneMediaId == id && fastPausePosition == null) {
                val p = _player ?: return@launch
                if (fastWasPaused && timeshift.historyAvailable) {
                    fastPausePosition = p.currentPosition.coerceAtLeast(0L)
                    resumeFastLive(session, p)
                } else bufferFailed()
            }
        }
    }

    // ---------------------------------------------------------------- a sports addon game's own timeline

    private val _ownTimeline = MutableStateFlow(false)
    /**
     * True while a sports addon game is playing whose stream can be paused and skipped through
     * by itself (a replay, or a live stream with its own rewind window). Pause and skipping then
     * work on the stream itself, as in Nuvio's own player, instead of the pause buffer.
     */
    val ownTimeline: StateFlow<Boolean> = _ownTimeline.asStateFlow()

    /** Where the stream is, how long its timeline is, and whether it's live (still growing). */
    data class OwnTimeline(val positionMs: Long, val durationMs: Long, val live: Boolean)

    fun ownTimelineNow(): OwnTimeline? {
        if (!_ownTimeline.value) return null
        val p = _player ?: return null
        val d = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return null
        return OwnTimeline(p.currentPosition.coerceIn(0L, d), d, p.isCurrentMediaItemDynamic)
    }

    /** The stream playing now has shown itself as live at some point (a live game, not a replay). */
    @Volatile private var sawLive = false

    private val _videoFinished = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** A replay or highlight from Sports played to its end (full screen goes back where it was opened). */
    val videoFinished: kotlinx.coroutines.flow.SharedFlow<Unit> = _videoFinished

    /**
     * True when what just ended is a sports addon replay or an official highlight that played
     * through: a fixed length, and never live. A live game that drops (even one whose provider
     * closes its list) keeps retrying as before.
     */
    /** A sports addon replay or official highlight (a fixed-length video, never live) is playing. */
    private fun playingClip(): Boolean {
        val p = _player ?: return false
        val ch = currentChannel ?: return false
        if (ch.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID &&
            ch.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID) return false
        if (ch.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) return true
        return !sawLive && !p.isCurrentMediaItemDynamic
    }

    /** The clip [setPictureHidden] paused, by channel key (it plays on when the picture is back). */
    @Volatile private var pausedWhileHidden: String? = null

    /**
     * The Sports page's video window has nowhere to go (Follow Teams & Leagues and the like): a
     * replay or highlight waits paused until it's back, rather than playing on unseen (some boxes
     * lost their picture altogether doing that). A live channel keeps playing; only its picture stops.
     */
    fun setPictureHidden(hidden: Boolean) {
        val p = _player ?: return
        if (hidden) {
            if (playingClip() && p.playWhenReady) {
                pausedWhileHidden = currentChannel?.key
                p.playWhenReady = false
            }
        } else {
            val key = pausedWhileHidden ?: return
            pausedWhileHidden = null
            if (currentChannel?.key == key) p.playWhenReady = true
        }
    }

    private fun clipFinished(): Boolean {
        val p = _player ?: return false
        val ch = currentChannel ?: return false
        // Official highlights and condensed games (ESPN, NHL, MLB, YouTube) are never live.
        if (ch.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) return true
        if (ch.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID) return false
        if (sawLive || p.isCurrentMediaItemDynamic) return false
        val d = p.duration
        return d != C.TIME_UNSET && d > 0
    }

    /** An official highlight failed in its last few seconds: it has finished, not dropped. */
    private fun clipFailedAtEnd(): Boolean {
        val p = _player ?: return false
        if (currentChannel?.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) return false
        val d = p.duration
        return d != C.TIME_UNSET && d > 0 && p.currentPosition >= d - 3_000L
    }

    private fun finishClip() {
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Video ${currentChannel?.name} finished")
        _videoFinished.tryEmit(Unit)
        stop()
    }

    private fun updateOwnTimeline() {
        val p = _player
        val ch = currentChannel
        // The stand-in timeline the player shows before the stream answers always says "live";
        // only the real one counts (it made every replay and highlight look live, so they
        // reconnected at the end instead of finishing).
        if (p != null && p.isCurrentMediaItemDynamic && !currentWindowIsPlaceholder(p)) sawLive = true
        _ownTimeline.value = p != null &&
            (ch?.sourceId == com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID ||
                ch?.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) &&
            _state.value.catchupTitle == null && _shiftStartedAt.value == null && _recordingPlayback.value == null &&
            p.isCurrentMediaItemSeekable && p.duration != C.TIME_UNSET &&
            // Live: only with a real rewind window (a short one would run out while paused, so
            // those keep the pause buffer). A replay: a minute or more. Modern Interface: a highlight of any
            // real length, so a Short (under a minute) gets its own timeline too, with a working scrubber and pause.
            p.duration >= (if (p.isCurrentMediaItemDynamic) OWN_LIVE_WINDOW_MS
                else if (com.nuvio.tv.livetv.ui.ModernLook.on) OWN_SHORT_MIN_MS else OWN_MIN_MS)
    }

    private fun currentWindowIsPlaceholder(p: ExoPlayer): Boolean {
        val t = p.currentTimeline
        if (t.isEmpty) return true
        val i = p.currentMediaItemIndex.coerceIn(0, t.windowCount - 1)
        return t.getWindow(i, androidx.media3.common.Timeline.Window()).isPlaceholder
    }

    // ---------------------------------------------------------------- watching while recording

    private val _recordingPlayback = MutableStateFlow<java.io.File?>(null)
    /**
     * Non-null while the channel is playing from its own recording (Record while watching): the
     * recording uses the provider connection, and you watch from it, so one connection does
     * both. Pause and skipping back work as in any recording.
     */
    val recordingPlayback: StateFlow<java.io.File?> = _recordingPlayback.asStateFlow()
    /** True from pressing Record on the channel being watched until its recording starts playing. */
    private val _recordingStarting = MutableStateFlow(false)
    val recordingStarting: StateFlow<Boolean> = _recordingStarting.asStateFlow()

    /** Lets go of the provider connection, so a recording of this channel can use it. */
    suspend fun handOverForRecording() {
        val p = _player ?: return
        pendingProviderTune?.cancel()
        if (fastLive != null || _shiftStartedAt.value != null) stopShift()
        reconnectJob?.cancel()
        retireDirectResponse()
        p.stop()
        timeshift.pendingLiveRelease()?.join()
        directRelease?.join()
    }

    /** The live link the player is using for [channel] (its own link if something else is on). */
    fun liveUrlFor(channel: LiveChannel): String =
        currentUrl?.takeIf { currentChannel?.key == channel.key && _state.value.catchupTitle == null } ?: channel.url

    /** The recording playing as a show of its own ([playSavedRecording]), or null. */
    @Volatile var savedRecordingId: String? = null
        private set
    /** That recording's playlist of pieces on this box (for its seek thumbnails), or null. */
    @Volatile var savedRecordingPlaylist: java.io.File? = null
        private set

    /**
     * Plays a recording from Recordings like a replay that's all on this box: the catch-up seek
     * bar (Up to seek, 30 s skips), starting [startAtMs] in. Nothing is asked of the provider.
     */
    fun playSavedRecording(channel: LiveChannel, playlist: java.io.File, title: String, recordingId: String, startAtMs: Long) {
        play(channel, overrideUrl = android.net.Uri.fromFile(playlist).toString(), catchupTitle = title, sourceLater = true)
        val p = _player ?: return
        recordingReloads = 0
        recordingWatchFrom = -1L
        savedRecordingId = recordingId
        savedRecordingPlaylist = playlist
        replayLocal = true
        archiveStartPending = false
        leadSeekMs = 0L
        fallbackUrls.clear()
        p.setMediaSource(localRecordingSource(android.net.Uri.fromFile(playlist), 0L))
        p.prepare()
        p.playWhenReady = true
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording \"$title\": playing in the Live TV player" + if (startAtMs > 0) " from ${startAtMs / 1000} s" else "")
        shiftJob?.cancel()
        shiftJob = scope.launch {
            // Once its list is read, go to the spot asked for: one still being recorded opens at
            // its newest piece, like a live channel, even when asked for the start.
            var waited = 0
            while (waited < 8_000 && p.playbackState != Player.STATE_READY) { delay(100); waited += 100 }
            if (savedRecordingId == recordingId && kotlin.math.abs(p.currentPosition - startAtMs) > 3_000) p.seekTo(startAtMs)
        }
    }

    /** A commercial seek must follow the initial or recovered resume seek for this recording. */
    suspend fun awaitRecordingPosition(id: String): Boolean {
        if (savedRecordingId != id) return false
        shiftJob?.join()
        return savedRecordingId == id
    }

    /** Reloads of the recording playing ([playSavedRecording]) since it last played smoothly. */
    private var recordingReloads = 0
    /** Where the recording was at the last stall check, and since when it hasn't moved (-1: not watching). */
    private var recordingWatchFrom = -1L
    private var recordingStillSince = 0L
    private var recordingSmoothSince = 0L

    /**
     * Opens the recording playing here again at [atMs] (after an error or a freeze, a VPN change
     * or Reload): through the same source as [playSavedRecording], never as a plain file.
     */
    private fun reloadSavedRecording(atMs: Long) {
        val p = _player ?: return
        val playlist = savedRecordingPlaylist ?: return
        val id = savedRecordingId ?: return
        reconnectJob?.cancel()
        _state.value = _state.value.copy(error = null, isBuffering = true)
        recordingWatchFrom = -1L
        recordingSmoothSince = 0L
        p.stop()
        p.setMediaSource(localRecordingSource(android.net.Uri.fromFile(playlist), 0L))
        p.prepare()
        p.playWhenReady = true
        shiftJob?.cancel()
        shiftJob = scope.launch {
            var waited = 0
            while (waited < 8_000 && p.playbackState != Player.STATE_READY) { delay(100); waited += 100 }
            if (savedRecordingId == id && atMs > 0 && kotlin.math.abs(p.currentPosition - atMs) > 3_000) p.seekTo(atMs)
        }
    }

    /** A recording that errored or froze: open it again from the same spot, a few times, before giving up. */
    private fun recoverSavedRecording(why: String) {
        val p = _player ?: return
        val at = p.currentPosition.coerceAtLeast(0L)
        if (recordingReloads >= MAX_RECORDING_RELOADS) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording: $why; still not playing after $recordingReloads reloads")
            recordingWatchFrom = -1L
            p.stop()
            _state.value = _state.value.copy(error = context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_recording_stopped), isBuffering = false)
            return
        }
        recordingReloads++
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording: $why; opening it again from ${at / 1000} s (try $recordingReloads)")
        _state.value = _state.value.copy(error = null, isBuffering = true)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(recordingReloads * 1_000L)
            if (savedRecordingId != null) reloadSavedRecording(at)
        }
    }

    /** The recording playing here: a freeze (no progress while it should play) reloads it. */
    private fun checkRecordingStall(p: ExoPlayer, now: Long) {
        if (!p.playWhenReady || pausedForBackground || _state.value.error != null ||
            p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED ||
            reconnectJob?.isActive == true
        ) { recordingWatchFrom = -1L; recordingSmoothSince = 0L; return }
        val pos = p.currentPosition
        if (recordingWatchFrom < 0 || pos != recordingWatchFrom) {
            recordingWatchFrom = pos
            recordingStillSince = now
            if (p.isPlaying) {
                if (recordingSmoothSince == 0L) recordingSmoothSince = now
                // A minute of smooth playing: any later trouble gets the full number of tries again.
                if (now - recordingSmoothSince > 60_000L) recordingReloads = 0
            }
            return
        }
        recordingSmoothSince = 0L
        if (now - recordingStillSince < RECORDING_STALL_MS) return
        recordingWatchFrom = -1L
        recoverSavedRecording("froze at ${pos / 1000} s")
    }

    /** Plays [playlist] (a recording that's still being made), a few seconds behind live. */
    fun playFromRecording(playlist: java.io.File, fromStart: Boolean = false) {
        val p = _player ?: return
        _recordingPlayback.value = playlist
        shiftJob?.cancel()
        if (appInBackground) {
            _recordingStarting.value = false
            resumeAfterBackground = { playFromRecording(playlist, fromStart) }
            return
        }
        _recordingStarting.value = true
        shiftJob = scope.launch {
          try {
            var waited = 0
            // Wait until about 15 s are saved: playing right behind the newest piece stalls
            // whenever a piece comes in late (the freezes while watching a channel you record).
            fun savedSec(): Double = HlsPieces.savedSec(playlist)
            while (waited < 20_000 && !(playlist.exists() && playlist.length() > 0)) { delay(250); waited += 250 }
            while (!fromStart && waited < 20_000 && savedSec() < 15.0) { delay(250); waited += 250 }
            if (_recordingPlayback.value != playlist) return@launch
            if (!playlist.exists()) {
                // Nothing came in: back to the live stream.
                _recordingPlayback.value = null
                currentUrl = null
                resumeAfterRecordingFailure()
                return@launch
            }
            if (appInBackground) {
                resumeAfterBackground = { playFromRecording(playlist, fromStart) }
                return@launch
            }
            p.setMediaSource(localRecordingSource(android.net.Uri.fromFile(playlist), 15_000))
            p.prepare()
            p.playWhenReady = true
            if (fromStart) {
                // A growing playlist opens near its newest piece: once it's ready, go back to the start.
                var ready = 0
                while (ready < 8_000 && p.playbackState != androidx.media3.common.Player.STATE_READY) { delay(100); ready += 100 }
                if (_recordingPlayback.value == playlist) p.seekTo(0L)
            }
          } finally {
            _recordingStarting.value = false
          }
        }
    }

    /** A failed commit must not restart sound after the app was backgrounded during IO. */
    fun resumeAfterRecordingFailure() {
        if (appInBackground) resumeAfterBackground = { retry() } else retry()
    }

    /** Watching a recording that ended (or failed): carry on with the channel live. */
    private fun recordingPlaybackEnded() {
        _recordingPlayback.value = null
        val ch = currentChannel ?: return
        currentUrl = null
        keepingAddon { play(ch) }
    }

    /**
     * Pause on a live channel without catch-up: record it from here (pause and rewind live TV),
     * so play carries on from this moment. Falls back to a plain pause if recording isn't
     * possible (turned off, not enough storage, encrypted stream).
     */
    fun pauseLive() {
        val p = _player ?: return
        if (fastLive != null) { pauseFastLive(p); return }
        if (_recordingPlayback.value != null) { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: paused a saved recording"); p.pause(); return }
        val ch = currentChannel
        if (_shiftStartedAt.value != null) { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: paused again inside the buffer"); p.pause(); return }
        // Short on space: a shorter buffer rather than none (0: not even a minute fits).
        val fitMinutes = if (timeshiftEnabled) timeshift.minutesThatFit(timeshiftMinutes) else 0
        if (ch == null || _state.value.catchupTitle != null || stalkerMimeType == StalkerMimeProbe.DASH || !timeshiftEnabled || fitMinutes < 1) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: plain pause, no recording (channel=${ch != null}, catchup=${_state.value.catchupTitle != null}, setting on=$timeshiftEnabled, room for ${fitMinutes} min)")
            if (ch != null && _state.value.catchupTitle == null && timeshiftEnabled && fitMinutes < 1) noRoomNotice()
            plainPausedLive = _state.value.catchupTitle == null
            p.pause(); return
        }
        if (fitMinutes < timeshiftMinutes) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: room for $fitMinutes of $timeshiftMinutes min; using $fitMinutes")
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: pausing; recording started")
        val url = currentUrl ?: ch.url
        p.pause()
        // HLS: save from where you paused (how far behind live the player was), in the language
        // you're listening to if the sound comes separately.
        val behindLive = runCatching { p.currentLiveOffset }.getOrNull()?.takeIf { it != C.TIME_UNSET && it > 0 }
        val audioLanguage = runCatching {
            p.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } }
        }.getOrNull()
        // HLS: saved in the quality being watched, so it keeps up as well as playing did.
        val watching = runCatching { p.videoFormat }.getOrNull()?.let { f ->
            HlsPieces.Watching(bitrate = f.bitrate.coerceAtLeast(0), height = f.height.coerceAtLeast(0))
        }?.takeIf { it.bitrate > 0 || it.height > 0 }
        p.stop() // hand the provider connection over to the recording
        val session = timeshift.start(url, ch.headers, fitMinutes, leadMs = behindLive, audioLanguage = audioLanguage, watching = watching, refreshStream = bufferResolver(ch), policy = stalkerMediaPolicy, mimeType = stalkerMimeType)
        if (session == null) {
            // Couldn't record: back to the live stream, paused.
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: couldn't start recording (no room, or provider refused); paused live instead")
            p.setMediaSource(buildMediaSource(url, ch.headers, isLive = true)); p.prepare(); p.playWhenReady = false
            plainPausedLive = true
            return
        }
        shiftPrepared = false
        _shiftStartedAt.value = session.startedAtMs
        reconnectJob?.cancel()
    }

    /** Live paused without the pause buffer (no room, setting off, couldn't record). */
    @Volatile private var plainPausedLive = false
    @Volatile private var noRoomNoticeAt = 0L

    /** Says (at most every 10 minutes) why pausing couldn't save the channel. */
    private fun noRoomNotice() {
        val now = System.currentTimeMillis()
        if (now - noRoomNoticeAt < 10 * 60_000L) return
        noRoomNoticeAt = now
        com.nuvio.tv.livetv.record.LiveTvNotice.show(context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_pause_buffer_no_room))
    }

    /**
     * Play after a plain pause on a live channel. Many channels only keep the last minute or so:
     * if the paused spot is gone, go straight back to live and say so, rather than loading a
     * spot that no longer exists until it gives up.
     */
    private fun resumePlain(p: ExoPlayer) {
        val wasPlain = plainPausedLive
        plainPausedLive = false
        if (wasPlain && _state.value.catchupTitle == null && runCatching { p.isCurrentMediaItemLive && p.currentPosition < 0 }.getOrDefault(false)) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause: the channel no longer has the paused spot (it keeps ${p.duration.takeIf { it > 0 }?.div(1000) ?: -1}s); back to live")
            com.nuvio.tv.livetv.record.LiveTvNotice.show(context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_pause_spot_gone))
            p.seekToDefaultPosition()
        }
        p.play()
    }

    /** Play from the recording (first time: once there's something recorded to play). */
    private fun resumeShift() {
        val p = _player ?: return
        val session = timeshift.session
        if (session == null) { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: play pressed but there is no recording session"); return }
        if (shiftPrepared) { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: play pressed (playing from the buffer)"); p.play(); return }
        shiftJob?.cancel()
        shiftJob = scope.launch {
            // Wait until the first part is saved (a few seconds). Never left stuck: if the
            // channel couldn't be recorded (the provider refused, the recording stopped), it goes
            // back to live and says so, instead of staying paused.
            _state.value = _state.value.copy(isBuffering = true)
            var waited = 0
            val f = java.io.File(session.playUri.path ?: "")
            // Up to 25 s: a provider that allows one connection can take a while to let go of
            // the one the player had, and the recording keeps trying meanwhile.
            while (waited < 25_000) {
                if (f.exists() && f.length() > 0) break
                if (!timeshift.isRecording && waited > 2_000) break
                delay(250); waited += 250
            }
            if (!(f.exists() && f.length() > 0)) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: nothing recorded after ${waited / 1000}s; back to live")
                com.nuvio.tv.livetv.record.LiveTvNotice.show(context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_pause_couldnt_record))
                goLive()
                return@launch
            }
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: first piece saved after ${waited / 1000.0}s; playing from the pause point")
            // Both kinds are a local playlist of pieces now (TS streams are cut up as recorded).
            val source = localRecordingSource(session.playUri)
            // Start where you paused: the recording began the instant you paused, so its very
            // start (0) is where you paused, near enough. The start position is given with the
            // source itself (a seek to 0 made after the player has already read the playlist
            // would be ignored, and a growing playlist would otherwise start near its end) —
            // and it has to be 0 exactly: an offset guessed from the provider's own look-back
            // window could land outside what the player considers the valid live window and
            // get rejected, which is what made resuming slow and land back near live instead of
            // where you paused.
            // A start of 0 given with the source is read as "no start given" and a growing
            // playlist then begins at its newest end (live). So it's set again as a real seek
            // as soon as the stream's own timeline arrives (onTimelineChanged).
            shiftStartPending = true
            p.setMediaSource(source, 0L)
            p.prepare()
            p.playWhenReady = true
            shiftPrepared = true
        }
    }

    /**
     * A local recording (a playlist of pieces) to play. Played at normal speed throughout: as a
     * growing "live" playlist the player would otherwise speed up a little to catch up with the
     * end of it, creeping towards live.
     */
    internal fun localRecordingSource(uri: android.net.Uri, offsetMs: Long = LOCAL_LIVE_OFFSET_MS): androidx.media3.exoplayer.source.MediaSource {
        adaptiveBuffer.sourceChanged()
        val playUri = com.nuvio.tv.livetv.record.NetworkFolderStore.playUriFor(uri) ?: uri
        val generatedTs = uri.scheme == "file" && playUri == uri &&
            listOfNotNull(timeshift.session, replayCache.session).any {
                it.kind == LiveTvTimeshift.Kind.TS && it.playUri == uri
            }
        val item = MediaItem.Builder()
            // A network folder recording's pieces leave this box once copied: played through the
            // recordings server, which fetches those from the network folder.
            .setUri(playUri)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .setLiveConfiguration(
                // "Live" here means a few seconds behind the newest piece (not 3 target lengths).
                MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f)
                    .setTargetOffsetMs(offsetMs).build()
            )
            .build()
        // Closed captions are inside the recorded video too: look for them as for the live stream
        // (without this, full screen with Rewind Anytime lost the captions).
        return androidx.media3.exoplayer.hls.HlsMediaSource.Factory(androidx.media3.datasource.DefaultDataSource.Factory(context))
            .apply { if (generatedTs) setPlaylistTrackerFactory(LocalTsPlaylistTracker.FACTORY) }
            .setExtractorFactory(
                LiveCaptions.Hls(
                    androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory(
                        androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES,
                        /* exposeCea608WhenMissingDeclarations = */ true
                    )
                )
            )
            .createMediaSource(item)
            .let(::withAudioSync)
    }

    /** Skip back or forward in the recording. */
    fun shiftSeekBy(deltaMs: Long) {
        val p = _player ?: return
        if (!shiftCanSeek()) return
        fastLive?.let { session ->
            val position = fastPausePosition ?: p.currentPosition
            if (deltaMs < 0 || fastPausePosition != null) {
                shiftJob?.cancel()
                playFastHistory(session, (position + deltaMs).coerceAtMost(timeshift.savedMs - HISTORY_RESUME_LEAD_MS), p.playWhenReady)
            }
            return
        }
        val max = if (p.duration > 0) p.duration - 3_000 else p.currentPosition
        p.seekTo((p.currentPosition + deltaMs).coerceIn(0L, max.coerceAtLeast(0L)))
    }

    /** Go live: drop the recording and play the channel live again. */
    fun goLive() {
        fastLive?.let { session ->
            val p = _player ?: return
            val livePosition = (timeshift.savedMs - LOCAL_LIVE_OFFSET_MS).coerceAtLeast(0L)
            if (fastWasPaused && hasFastHistory() && livePosition > (fastPausePosition ?: p.currentPosition)) {
                shiftJob?.cancel()
                playFastHistory(session, livePosition, true)
            } else if (fastPausePosition != null || p.playerError != null) resumeFastLive(session, p)
            else p.play()
            return
        }
        // A sports addon game's own rewind window: back to its newest part.
        if (_ownTimeline.value) { _player?.seekToDefaultPosition(); _player?.play(); return }
        // Rewind anytime: back to the newest part of the buffer (it keeps your rewind history).
        if (alwaysBuffer && _shiftStartedAt.value != null && shiftPrepared) {
            _player?.seekToDefaultPosition(); _player?.play(); return
        }
        // Watching from a recording of this channel: jump to its newest part (live, a few
        // seconds behind), keeping the one connection the recording uses.
        if (_recordingPlayback.value != null) { _player?.seekToDefaultPosition(); _player?.play(); return }
        val ch = currentChannel
        val url = currentUrl
        stopShift()
        if (ch != null) {
            currentUrl = null
            keepingAddon { play(ch, overrideUrl = url.takeIf { it != ch.url }) }
        }
    }

    private fun stopShift() {
        historyMonitor?.cancel()
        historyMonitor = null
        fastLive = null
        fastPausePosition = null
        fastWasPaused = false
        alwaysBuffer = false
        shiftStartPending = false
        shiftReloads = 0
        shiftJob?.cancel()
        shiftJob = null
        if (_shiftStartedAt.value != null || timeshift.session != null) timeshift.stop()
        _shiftStartedAt.value = null
        shiftPrepared = false
    }

    /** The channel the player is on (as it was when playback started). */
    val playingChannel: LiveChannel? get() = currentChannel
    /** Source identity before resolving any temporary link, when playing a live channel. */
    internal val sportsProbeChannel: LiveChannel?
        get() {
            if (_state.value.catchupTitle != null || savedRecordingId != null || savedRecordingPlaylist != null ||
                _recordingPlayback.value != null || replayLocal) return null
            val channel = currentChannel ?: return null
            if (channel.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) return null
            return activeAddonChannel?.takeIf { it.key == channel.key } ?: channel
        }
    private var currentUrl: String? = null
    /** The link playing now (a backup or catch-up link when one is in use), or null. */
    val playingUrl: String? get() = currentUrl
    /** Profile and channel offered by the Guide or the Sports window for the next trip to Modern Home. */
    internal var guidePreview: Pair<Int, String>? = null
    private var attachCount = 0
    private var releaseJob: Job? = null
    private var reconnectJob: Job? = null
    var autoReconnect: Boolean = true

    /**
     * Audio passthrough. Off: Dolby / DTS audio is decoded by the app and sent as plain PCM,
     * which is far more robust with Alexa Home Theater / Echo speakers on Fire TV. Changing it
     * rebuilds the player (and carries on with the same channel).
     */
    /**
     * The video's frame rate as measured from the frames themselves (for Match Frame Rate).
     * Many live streams don't state their frame rate, so the player's own value is often
     * missing and the display was never switched.
     */
    private val frameRateEstimator = LiveFrameRateEstimator()
    val measuredFps: Float get() = frameRateEstimator.framesPerSecond
    fun frameRateDiagnostics(): String = frameRateEstimator.diagnostics()
    private val frameListener = androidx.media3.exoplayer.video.VideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
        frameRateEstimator.onFrame(presentationTimeUs)
    }

    /** A new channel: measure its frame rate afresh. */
    private fun resetFrameRate() {
        frameRateEstimator.reset()
    }

    /** Live TV buffer size ("none", "small", "normal", "large", "xlarge"); changing it rebuilds the player. */
    var bufferSize: String = "normal"
        set(value) {
            if (field == value) return
            field = value
            val p = _player ?: return
            val ch = currentChannel
            val url = currentUrl
            val title = _state.value.catchupTitle
            val providerRef = activeStalkerRef
            val addon = activeAddonChannel
            val wasPlaying = p.playWhenReady
            release()
            if (ch != null && wasPlaying) {
                play(ch, overrideUrl = url.takeIf { it != ch.url }, catchupTitle = title, stalkerStream = providerRef)
                activeAddonChannel = addon?.takeIf { it.key == ch.key }
            }
        }

    var audioPassthrough: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            val p = _player ?: return
            val ch = currentChannel
            val url = currentUrl
            val title = _state.value.catchupTitle
            val providerRef = activeStalkerRef
            val addon = activeAddonChannel
            val wasPlaying = p.playWhenReady
            release()
            if (ch != null && wasPlaying) {
                play(ch, overrideUrl = url.takeIf { it != ch.url }, catchupTitle = title, stalkerStream = providerRef)
                activeAddonChannel = addon?.takeIf { it.key == ch.key }
            }
        }

    @Volatile private var watchingFullscreen = false

    fun attach(): ExoPlayer {
        releaseJob?.cancel()
        attachCount++
        if (!watchingFullscreen) { watchingFullscreen = true; watchFullscreen() }
        return _player ?: buildPlayer().also { _player = it; adaptiveBuffer.attach(it); installMediaSession(it) }
    }

    // Live player handoff contributed by ghbarker (2026) for Nuvio + IPTV.
    /** Only a live, unchanged provider request can be shared with a validated pane. */
    internal fun canShareLivePlayer(key: String, requested: LiveChannel? = null): Boolean {
        val ch = activeAddonChannel ?: currentChannel ?: return false
        val p = _player ?: return false
        if (ChannelPlacement.baseKeyOf(ch.key) != key || savedRecordingId != null ||
            _recordingPlayback.value != null || _state.value.catchupTitle != null || _state.value.error != null ||
            pendingProviderTune?.isActive == true || currentUrl == null || p.playerError != null ||
            (p.playbackState != Player.STATE_READY && p.playbackState != Player.STATE_BUFFERING)
        ) return false
        return requested == null || (ch.sourceId == requested.sourceId && ch.url == requested.url &&
            ch.drm == requested.drm && ch.stalkerRef == requested.stalkerRef &&
            (ch.stalkerRef != null || ch.headers == requested.headers))
    }

    /** A custom group can have its own display key. The Guide will ask for the base key. */
    internal fun resumeSharedChannel(channel: LiveChannel): Boolean {
        if (!canShareLivePlayer(channel.key, channel)) return false
        if (currentChannel?.key != channel.key) {
            currentChannel = currentChannel?.copy(key = channel.key)
            activeAddonChannel = activeAddonChannel?.copy(key = channel.key)
            _state.value = _state.value.copy(channelKey = channel.key)
        }
        setPaneBudget(0)
        return true
    }

    internal fun setPaneBudget(bytes: Int) {
        adaptiveBuffer.paneBytes = bytes
        adaptiveBuffer.enabled = bytes == 0 && adaptiveLiveBufferEnabled
    }

    internal fun paneHandoff(channel: LiveChannel, mime: String?): DirectTsHandoff? =
        if (com.nuvio.tv.BuildConfig.FAST_TS_REWIND && fastTsCandidate(channel, channel.url, mime))
            DirectTsHandoff(scope) else null

    /** A pane created in the grid is already decoding. Install the single-screen observers
     * and the actual resolved source before the Guide receives its normal channel handoff. */
    internal fun continueFromPane(
        p: ExoPlayer, source: LiveChannel, resolved: LiveChannel, policy: StalkerMediaPolicy?,
        mime: String?, fallback: LiveStreamFormats.HlsFallback?, buffer: AdaptiveLiveBuffer,
        response: DirectTsHandoff?,
    ) {
        releaseNow()
        releaseJob?.cancel()
        _player = p
        currentChannel = source.copy(headers = resolved.headers)
        currentUrl = resolved.url
        directResponse = response
        sawLive = p.isCurrentMediaItemLive
        LiveWatching.sourceId = source.sourceId
        activeStalkerRef = source.stalkerRef
        stalkerMediaPolicy = policy
        stalkerMimeType = mime.takeIf { policy != null }
        activeAddonChannel = source.takeIf { com.nuvio.tv.livetv.data.AddonChannels.isRef(it.url) }
        hlsFallback = fallback
        forcedMime = mime
        formatGuess = 0
        triedBackups.clear()
        triedBackupUrls.clear()
        recentStalls.clear()
        stablePlaybackSince = 0L
        fallbackUrls.clear()
        decoderFallback.reset()
        neverStartedCount = 0
        audioHandled = false
        audioPrefPending = true
        captionsHandled = false
        resetFrameRate()
        LiveCaptions.reset()
        captionWatch?.cancel()
        _state.value = LivePlaybackState(
            channelKey = source.key, isPlaying = p.isPlaying, isBuffering = p.playbackState == Player.STATE_BUFFERING,
            videoWidth = p.videoSize.width, videoHeight = p.videoSize.height, pixelRatio = p.videoSize.pixelWidthHeightRatio,
        )
        adaptiveBuffer = buffer
        setPaneBudget(0)
        adaptiveBuffer.attach(p)
        p.setAudioAttributes(p.audioAttributes, true)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearVideoSizeConstraints()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .build()
        p.volume = 1f
        p.bindLivePlayer()
        installMediaSession(p)
        startStallWatch()
        // Reuse the ordinary cancellation-safe route grace period if navigation is interrupted.
        attach()
        detach()
    }

    /** Releases the player shortly after the last screen detaches (lets route changes hand it over). */
    fun detach() {
        attachCount = (attachCount - 1).coerceAtLeast(0)
        if (attachCount == 0) {
            releaseJob?.cancel()
            releaseJob = scope.launch {
                delay(600)
                if (attachCount == 0) release()
            }
        }
    }

    /** Other links to try, in turn, if the current one can't be played (catch-up variants). */
    private val fallbackUrls = ArrayDeque<String>()
    /** The catch-up now playing has actually started (pictures moving), at least once. */
    @Volatile private var archiveStarted = false

    fun play(
        channel: LiveChannel,
        overrideUrl: String? = null,
        catchupTitle: String? = null,
        fallback: String? = null,
        fallbacks: List<String> = emptyList(),
        catchupStartMs: Long? = null,
        catchupLeadMs: Long = 0L,
        catchupPrimaryUrl: String? = null,
        catchupExpectWallMs: Long? = null,
        stalkerStream: StalkerStreamRef? = null,
        reconnectAttempt: Int = 0,
        /** The caller sets the player's source itself right after (a recording from Recordings). */
        sourceLater: Boolean = false,
        startFullscreen: Boolean = false,
    ) {
        pendingProviderTune?.cancel()
        pendingProviderTune = null
        if (catchupTitle == null && !sourceLater && (currentChannel?.key != channel.key ||
                currentUrl != (overrideUrl ?: channel.url))) {
            com.nuvio.tv.livetv.data.BackgroundWork.protectLiveTune()
        }
        if (currentChannel?.key != channel.key) {
            if (!switchingToBackup) {
                triedBackups.clear()
                triedBackupUrls.clear()
            }
            adaptiveBuffer.sourceChanged(newChannel = true)
        }
        if (stalkerStream == null && overrideUrl == null && catchupTitle == null && channel.stalkerRef != null &&
            currentChannel?.key == channel.key && activeStalkerRef == channel.stalkerRef && _state.value.error == null &&
            (stalkerResolveJob?.isActive == true || _player?.playbackState?.let { it != Player.STATE_IDLE } == true)
        ) {
            if (stalkerResolveJob?.isActive != true && _player?.isPlaying == false) _player?.play()
            return
        }
        // An add-on channel: its link is asked from the add-on first (the next one on a retry).
        if (com.nuvio.tv.livetv.data.AddonChannels.isRef(channel.url) && overrideUrl == null && catchupTitle == null && stalkerStream == null) {
            if (currentChannel?.key == channel.key && activeAddonChannel?.key == channel.key && _state.value.error == null &&
                reconnectAttempt == 0 &&
                (stalkerResolveJob?.isActive == true || _player?.playbackState?.let { it != Player.STATE_IDLE } == true)
            ) {
                if (stalkerResolveJob?.isActive != true && _player?.isPlaying == false) _player?.play()
                return
            }
            playAddon(channel, fallback, fallbacks, reconnectAttempt, sourceLater, startFullscreen)
            return
        }
        activeAddonChannel = null
        val previousChannelKey = currentChannel?.key
        val ref = stalkerStream ?: when {
            catchupTitle == null && overrideUrl?.startsWith("file:") != true && overrideUrl?.contains("127.0.0.1") != true -> channel.stalkerRef
            catchupTitle != null && channel.key == currentChannel?.key && overrideUrl == currentUrl -> activeStalkerRef
            else -> null
        }
        stalkerResolveJob?.cancel()
        val generation = ++stalkerGeneration
        activeStalkerRef = ref
        stalkerMediaPolicy?.retire()
        stalkerMediaPolicy = null
        stalkerMimeType = null
        if (ref == null) {
            playResolved(channel, overrideUrl, catchupTitle, fallback, fallbacks, catchupStartMs,
                catchupLeadMs, catchupPrimaryUrl, catchupExpectWallMs, sourceLater = sourceLater,
                startFullscreen = startFullscreen)
            return
        }
        // Let go of the previous provider connection while the new temporary link is obtained.
        reconnectJob?.cancel()
        stopReplayCache()
        stopShift()
        _player?.stop()
        currentChannel = channel
        currentUrl = null
        _state.value = LivePlaybackState(channelKey = channel.key, isBuffering = true, catchupTitle = catchupTitle)
            .copy(reconnectAttempt = reconnectAttempt)
        stalkerResolveJob = scope.launch {
            try {
                val resolved = stalker.prepare(channel.sourceId, ref)
                // Left the app while the link was being made: start it on the way back.
                awaitForeground()
                if (generation != stalkerGeneration) { resolved.policy.retire(); return@launch }
                stalkerMediaPolicy = resolved.policy
                stalkerMimeType = resolved.mimeType
                playResolved(channel.copy(headers = resolved.headers), resolved.url, catchupTitle,
                    fallback = fallback, fallbacks = fallbacks,
                    catchupStartMs = catchupStartMs, catchupLeadMs = catchupLeadMs,
                    catchupPrimaryUrl = catchupPrimaryUrl, catchupExpectWallMs = catchupExpectWallMs,
                    previousChannelKey = previousChannelKey, reconnectAttempt = reconnectAttempt,
                    startFullscreen = startFullscreen)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation != stalkerGeneration) return@launch
                scheduleReconnect(StalkerGateway.failureMessageRes(failure).resolve(context))
            }
        }
    }

    private fun playAddon(
        channel: LiveChannel,
        fallback: String?,
        fallbacks: List<String>,
        reconnectAttempt: Int,
        sourceLater: Boolean,
        startFullscreen: Boolean = false,
    ) {
        val previousChannelKey = currentChannel?.key
        stalkerResolveJob?.cancel()
        val generation = ++stalkerGeneration
        activeStalkerRef = null
        stalkerMediaPolicy?.retire()
        stalkerMediaPolicy = null
        stalkerMimeType = null
        activeAddonChannel = channel
        reconnectJob?.cancel()
        stopReplayCache()
        stopShift()
        _player?.stop()
        currentChannel = channel
        currentUrl = null
        _state.value = LivePlaybackState(channelKey = channel.key, isBuffering = true).copy(reconnectAttempt = reconnectAttempt)
        stalkerResolveJob = scope.launch {
            try {
                // Every link tried once: ask the add-on again (links from some add-ons expire).
                if (reconnectAttempt > 0 && reconnectAttempt % 3 == 0) com.nuvio.tv.livetv.data.AddonChannels.forget(channel)
                val link = com.nuvio.tv.livetv.data.AddonChannels.pick(channel, reconnectAttempt)
                awaitForeground()
                if (generation != stalkerGeneration) return@launch
                playResolved(channel.copy(url = link.url, headers = link.headers), fallback = fallback, fallbacks = fallbacks,
                    previousChannelKey = previousChannelKey, reconnectAttempt = reconnectAttempt,
                    sourceLater = sourceLater, startFullscreen = startFullscreen)
                // playResolved keeps the channel it was given (with the real link); this one stays the add-on's.
                activeAddonChannel = channel
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation != stalkerGeneration) return@launch
                scheduleReconnect(com.nuvio.tv.livetv.data.AddonChannels.failureMessage(context, failure, channel))
            }
        }
    }

    private fun playResolved(
        channel: LiveChannel,
        overrideUrl: String? = null,
        catchupTitle: String? = null,
        fallback: String? = null,
        fallbacks: List<String> = emptyList(),
        /** Catch-up: the real time the replay should start at (the show's start). */
        catchupStartMs: Long? = null,
        /** Catch-up: how far the replay begins before [catchupStartMs] (whole-minute links); skipped once it's in. */
        catchupLeadMs: Long = 0L,
        /** Catch-up: the link the app built first (the others are other kinds of the same request). */
        catchupPrimaryUrl: String? = null,
        /** Catch-up: the real time the link asks for, to check against the stream's own clock (null: don't check). */
        catchupExpectWallMs: Long? = null,
        previousChannelKey: String? = currentChannel?.key,
        reconnectAttempt: Int = 0,
        sourceLater: Boolean = false,
        retainUntrackedGrace: Boolean = false,
        startFullscreen: Boolean = false,
    ) {
        val originalUrl = overrideUrl ?: channel.url
        val nextHlsFallback = if (catchupTitle == null && !sourceLater) {
            hlsFallback?.takeIf {
                it.matches(channel.key, originalUrl) && currentUrl == it.source.url && _state.value.error == null &&
                    _player?.playbackState?.let { state -> state == Player.STATE_READY || state == Player.STATE_BUFFERING } == true
            } ?: LiveStreamFormats.HlsFallback(channel.key, originalUrl, useRemembered = overrideUrl == null,
                // A portal or add-on names the format itself, or hands out a new link each time.
                playlist = channel.sourceId.takeIf { stalkerMediaPolicy == null && activeAddonChannel == null })
        } else null
        val requestedUrl = nextHlsFallback?.source?.url ?: originalUrl
        // Fullscreen can claim the active preview without replacing its decoder or its upstream response.
        if (rewindAlways && timeshiftEnabled && timeshift.session?.liveTs != null && currentChannel?.key == channel.key && currentUrl == requestedUrl &&
            catchupTitle == null && !sourceLater && reconnectAttempt == 0 && _state.value.error == null &&
            _player?.playbackState?.let { it != Player.STATE_IDLE && it != Player.STATE_ENDED } == true
        ) return
        val sameSource = currentChannel?.key == channel.key && currentUrl == requestedUrl
        // A ".ts" link that played as HLS before. Known before the fast TS start and the rewind
        // buffer are chosen: neither can read HLS from such a link.
        val knownTsMime = nextHlsFallback?.takeIf {
            !sameSource && stalkerMediaPolicy == null && LiveStreamFormats.isTsLink(requestedUrl)
        }?.rememberedMime()
        val nextMime = when {
            nextHlsFallback?.source?.forceTs == true -> MimeTypes.VIDEO_MP2T
            sameSource -> forcedMime ?: stalkerMimeType
            else -> stalkerMimeType ?: knownTsMime
        }
        val fastTs = com.nuvio.tv.BuildConfig.FAST_TS_REWIND && !sourceLater &&
            catchupTitle == null && fastTsCandidate(channel, requestedUrl, nextMime)
        val trackedHandoff = fastTs && rewindAlways && timeshiftEnabled && channel.key != bufferFailedKey && directResponse != null
        val directHandoff = retainUntrackedGrace || (!trackedHandoff && currentChannel?.sourceId == channel.sourceId &&
            _shiftStartedAt.value == null && _recordingPlayback.value == null && _player?.playbackState?.let { it != Player.STATE_IDLE } == true)
        if (trackedHandoff) {
            retireDirectResponse()
            _player?.stop()
        }
        if (timeshift.session?.liveTs != null) {
            _player?.stop()
            stopShift()
        }
        val retiring = timeshift.pendingLiveRelease()?.takeIf { it.isActive } ?: directRelease
        // A promoted pane already has its own response. Waiting for P1 to disconnect would
        // stop this player before the same-source check below, then reopen its stream.
        val continuing = sameSource && catchupTitle == null && reconnectAttempt == 0 &&
            _state.value.error == null && _player?.playbackState?.let {
                it == Player.STATE_READY || it == Player.STATE_BUFFERING
            } == true
        if (!sourceLater && !continuing && retiring?.isActive == true) {
            // An HTTP disconnect can block. The player stays responsive while its previous
            // provider socket closes. The next tune, Stop or release cancels this request.
            _state.value = LivePlaybackState(channelKey = channel.key, isBuffering = true, catchupTitle = catchupTitle)
            reconnectJob?.cancel()
            _player?.stop()
            val generation = stalkerGeneration
            pendingProviderTune = scope.launch {
                retiring.join()
                if (generation != stalkerGeneration || appInBackground) return@launch
                pendingProviderTune = null
                playResolved(channel, overrideUrl, catchupTitle, fallback, fallbacks, catchupStartMs,
                    catchupLeadMs, catchupPrimaryUrl, catchupExpectWallMs, previousChannelKey,
                    reconnectAttempt, sourceLater, directHandoff, startFullscreen)
            }
            return
        }
        // Something chosen to play (back from the background through a launcher row, say):
        // that wins over picking up what was on before.
        resumeAfterBackground = null
        if (previousChannelKey != channel.key) recentStalls.clear()
        shiftStartPending = false
        plainPausedLive = false
        savedRecordingId = null
        savedRecordingPlaylist = null
        _ownTimeline.value = false
        if (fastLive != null || _shiftStartedAt.value != null) stopShift()
        if (_recordingPlayback.value != null) { _recordingPlayback.value = null; shiftJob?.cancel() }
        archiveStartWallMs = if (catchupTitle != null) catchupStartMs else null
        archiveWallMapped = false
        archiveExpectWallMs = if (catchupTitle != null) catchupExpectWallMs else null
        wrongShowSkips = 0
        wallCheckedFor = null
        if (previousChannelKey != channel.key) {
            // A new channel starts on the hardware decoder again.
            decoderFallback.reset()
            neverStartedCount = 0
            sawLive = false
            audioHandled = false
            audioPrefPending = true
            captionsHandled = false
            resetFrameRate()
            LiveCaptions.reset()
            captionWatch?.cancel()
        }
        hlsFallback = nextHlsFallback
        val url = requestedUrl
        if (previousChannelKey != channel.key || currentUrl != url) {
            forcedMime = stalkerMimeType ?: knownTsMime
            if (knownTsMime != null) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${channel.name}: reading it as HLS, as before")
            formatGuess = 0
            // A new stream (catch-up, another link): ask for the saved audio language again.
            audioPrefPending = true
        }
        if (nextHlsFallback?.source?.forceTs == true) forcedMime = MimeTypes.VIDEO_MP2T
        fallbackUrls.clear()
        hlsCatchupFailedOn = null
        archiveStarted = false
        fallback?.let { fallbackUrls += it }
        fallbacks.forEach { if (it !in fallbackUrls) fallbackUrls += it }
        if (catchupTitle != null) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up \"$catchupTitle\" on ${channel.name}: ${redact(url)}")
        startStallWatch()
        val p = _player ?: attach().also { attachCount-- }
        // Captions follow the setting until you change them yourself on this channel. Without
        // this the player switched on captions a stream marks as "default" (ARD, ZDF…) a couple
        // of seconds in, even with captions off in Settings.
        // Audio picked before on this channel: ask for that language from the start (catch-up
        // and reconnects included); without one, the stream's own default as before.
        if (audioPrefPending) {
            audioPrefPending = false
            val lang = channelAudio[ChannelPlacement.baseKeyOf(channel.key)]?.split('|')?.getOrNull(0)?.ifBlank { null }
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .setPreferredAudioLanguage(lang)
                .build()
        }
        if (!captionsHandled) {
            // A choice you made on this channel (on or off) wins over the setting.
            val textOff = channelCaptions[ChannelPlacement.baseKeyOf(channel.key)]?.let { it.startsWith("off") } ?: !captionsByDefault
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, textOff)
                .build()
        }
        if (currentChannel?.key == channel.key && currentUrl == url && _state.value.error == null &&
            p.playbackState != Player.STATE_IDLE
        ) {
            if (!p.isPlaying) p.play()
            return
        }
        reconnectJob?.cancel()
        leadSeekMs = if (catchupTitle != null) catchupLeadMs.coerceAtLeast(0) else 0L
        leadSeekUntil = 0L
        catchupPrimary = if (catchupTitle != null) (catchupPrimaryUrl ?: overrideUrl) else null
        catchupAskedAt = android.os.SystemClock.elapsedRealtime()
        catchupLinkReported = false
        stopReplayCache()
        currentChannel = channel
        LiveWatching.sourceId = channel.sourceId
        currentUrl = url
        _state.value = LivePlaybackState(channelKey = channel.key, isBuffering = true, catchupTitle = catchupTitle)
            .copy(reconnectAttempt = reconnectAttempt)
        if (catchupTitle == null) markStarting(channel.key)
        if (bufferFailedKey != null && bufferFailedKey != channel.key) bufferFailedKey = null
        // Rewind anytime (full screen): play through the rolling buffer instead.
        val buffer = shouldBuffer(channel, catchupTitle, fastTs, startFullscreen)
        tuneReport.clear()
        tuneMediaId = if (fastTs) tuneReport.start(if (buffer) "shared" else "direct") else null
        if (buffer) {
            retireDirectResponse()
            p.stop()
            if (startAlwaysBuffer(channel, url, fastTs, directHandoff)) { p.playWhenReady = true; return }
        }
        // A TS catch-up replay: saved while it plays, for instant skipping.
        if (catchupTitle != null && catchupCache && channel.drm == null &&
            stalkerMimeType != StalkerMimeProbe.HLS && stalkerMimeType != StalkerMimeProbe.DASH &&
            !url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) && startReplayCache(channel, url)
        ) return
        // A recording from Recordings: its own source comes next. Starting it here as a plain
        // file first could fail on a recording joined into one file (its pieces aren't there).
        if (sourceLater) return
        archiveStartPending = catchupTitle != null
        // A link with no ending that played as HLS before is read that way at once. Only when
        // opened directly: the rewind buffer above makes its own choice.
        if (forcedMime == null && stalkerMediaPolicy == null) {
            forcedMime = nextHlsFallback?.rememberedMime()
            if (forcedMime != null) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${channel.name}: reading it as HLS, as before")
        }
        p.setMediaSource(buildMediaSource(url, channel.headers, isLive = catchupTitle == null))
        p.prepare()
        p.playWhenReady = true
    }

    /**
     * Catch-up just started: begin at the start of what we asked for. Some providers send a
     * show that's still airing as a growing "live" stream, and the player starts those at the
     * live edge (so "Watch from start" landed near now, and you had to rewind by hand).
     */
    @Volatile private var archiveStartPending = false

    /** The real time the replay should start at, when known. */
    @Volatile private var archiveStartWallMs: Long? = null

    /** The time the catch-up link asked for, to compare with the stream's own clock; null = no check. */
    @Volatile private var archiveExpectWallMs: Long? = null
    private var wrongShowSkips = 0
    private var wallCheckedFor: String? = null

    /**
     * Some providers answer a catch-up link written in the wrong clock with a different show
     * (hours earlier or later), and nothing says so. When the stream carries its own clock and
     * it doesn't cover the time asked for, the link is dropped and the next one with a
     * different time is tried. With no other time to try, the replay carries on as before.
     */
    private fun checkCatchupClock(timeline: androidx.media3.common.Timeline) {
        val expect = archiveExpectWallMs ?: return
        val url = currentUrl ?: return
        if (_state.value.catchupTitle == null || wallCheckedFor == url || timeline.isEmpty) return
        val p = _player ?: return
        val w = timeline.getWindow(p.currentMediaItemIndex.coerceIn(0, timeline.windowCount - 1), androidx.media3.common.Timeline.Window())
        if (w.isPlaceholder || w.windowStartTimeMs == C.TIME_UNSET) return
        wallCheckedFor = url
        val from = w.windowStartTimeMs
        val to = if (w.durationMs != C.TIME_UNSET && w.durationMs > 0) from + w.durationMs else System.currentTimeMillis()
        if (expect >= from - WRONG_SHOW_SLACK_MS && expect <= to + WRONG_SHOW_SLACK_MS) return
        val minutesOff = (from - expect) / 60_000
        val stamp = com.nuvio.tv.livetv.data.CatchupUrlBuilder.askedStamp(url)
        val other = fallbackUrls.filter { com.nuvio.tv.livetv.data.CatchupUrlBuilder.askedStamp(it) != stamp }
        val ch = currentChannel
        if (ch == null || wrongShowSkips >= 2 || other.isEmpty()) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Catch-up: the stream's clock is $minutesOff min away from the show asked for; no other time to try, playing it"
            )
            return
        }
        wrongShowSkips++
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Catch-up: the provider sent a show $minutesOff min away from the one asked for; trying ${redact(other.first())}"
        )
        scope.launch {
            if (currentUrl != url) return@launch
            val pl = _player ?: return@launch
            fallbackUrls.clear()
            fallbackUrls.addAll(other)
            val fb = fallbackUrls.removeFirst()
            pl.stop()
            currentUrl = fb
            if (saveFallback(ch, fb)) return@launch
            archiveStartPending = true
            pl.setMediaSource(buildMediaSource(fb, ch.headers, isLive = false))
            pl.prepare()
            pl.playWhenReady = true
        }
    }

    /**
     * The provider sent its live stream with a long rewind window instead of the show itself:
     * positions are then worked out from the stream's own clock (see [archiveOffsetMs]).
     */
    @Volatile var archiveWallMapped = false
        private set

    /** The stream's clock time at the current position, when the stream carries one. */
    private fun streamWallMs(p: ExoPlayer): Long? {
        val tl = p.currentTimeline
        if (tl.isEmpty) return null
        val w = tl.getWindow(p.currentMediaItemIndex.coerceIn(0, tl.windowCount - 1), androidx.media3.common.Timeline.Window())
        if (w.isPlaceholder || w.windowStartTimeMs == C.TIME_UNSET) return null
        return w.windowStartTimeMs + p.currentPosition
    }

    /**
     * Time into the show that started at [programStartMs], for a replay that came as the live
     * stream's rewind window. Null for ordinary replays (there the position is the time).
     */
    fun archiveOffsetMs(programStartMs: Long): Long? {
        if (!archiveWallMapped) return null
        val p = _player ?: return null
        return streamWallMs(p)?.let { it - programStartMs }
    }

    /** Seeks such a replay to [offsetMs] into the show; false if it can't be done in the stream. */
    fun seekArchiveTo(programStartMs: Long, offsetMs: Long): Boolean {
        if (!archiveWallMapped) return false
        val p = _player ?: return false
        val wall = streamWallMs(p) ?: return false
        val target = p.currentPosition + (programStartMs + offsetMs - wall)
        if (target < 0) return false
        p.seekTo(target)
        return true
    }

    /** Plain words for playback errors, with the provider's HTTP status when there is one. */
    private fun describe(error: PlaybackException): String {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                return when (cause.responseCode) {
                    401, 403 -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_http_refused, cause.responseCode)
                    404 -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_http_not_found)
                    429, 456, 458, 509 -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_http_too_many, cause.responseCode)
                    in 500..599 -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_http_server, cause.responseCode)
                    else -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_http_other, cause.responseCode)
                }
            }
            cause = cause.cause
        }
        // Plain words on screen, saying whose end it is ("Parsing manifest malformed" made people
        // think the app was broken). The exact error still goes in the Start-Up Report.
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
                context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_bad_stream)
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_no_connection)
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_no_stream)
            PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR,
            PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
            PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
            PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
            PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
            PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED,
            PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED ->
                context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_protected)
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
                context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_cant_play)
            else -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_err_not_playing)
        }
    }

    // ---------------------------------------------------------------- sleep timer

    private val _sleepAtMs = MutableStateFlow<Long?>(null)
    /** When the sleep timer stops Live TV (null = off). Runs wherever you are in the app. */
    val sleepAtMs: StateFlow<Long?> = _sleepAtMs.asStateFlow()
    private val _sleepFired = MutableStateFlow(0)
    /** Goes up each time the sleep timer stops playback (full screen closes itself). */
    val sleepFired: StateFlow<Int> = _sleepFired.asStateFlow()
    private var sleepJob: Job? = null

    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        if (minutes == null) { _sleepAtMs.value = null; return }
        val at = System.currentTimeMillis() + minutes * 60_000L
        _sleepAtMs.value = at
        sleepJob = scope.launch {
            // In short steps: one long wait doesn't count the time the TV is in standby.
            while (System.currentTimeMillis() < at) delay((at - System.currentTimeMillis()).coerceIn(1L, SLEEP_CHECK_MS))
            sleepNow()
        }
    }

    private fun sleepNow() {
        _sleepAtMs.value = null
        stop()
        _sleepFired.value++
    }

    fun stop() {
        retireDirectResponse()
        pendingProviderTune?.cancel()
        pendingProviderTune = null
        tuneReport.clear()
        tuneMediaId = null
        adaptiveBuffer.sourceChanged(newChannel = true)
        stalkerMediaPolicy?.retire()
        stalkerMediaPolicy = null
        stalkerMimeType = null
        stalkerResolveJob?.cancel()
        stalkerGeneration++
        activeStalkerRef = null
        activeAddonChannel = null
        savedRecordingId = null
        savedRecordingPlaylist = null
        clearStarting()
        reconnectJob?.cancel()
        stopReplayCache()
        // A pause buffer lets go of its provider connection too (a recording you're watching
        // from carries on; only watching it stops).
        if (_shiftStartedAt.value != null || timeshift.session != null) stopShift()
        if (_recordingPlayback.value != null) { _recordingPlayback.value = null; shiftJob?.cancel() }
        _player?.stop()
        _player?.clearMediaItems()
        // Stopped while the app is away (the sleep timer): coming back doesn't start it again.
        resumeAfterBackground = null
        pausedForBackground = false
        guidePreview = null
        currentChannel = null
        LiveWatching.sourceId = null
        currentUrl = null
        _ownTimeline.value = false
        sawLive = false
        _state.value = LivePlaybackState()
    }

    // ---------------------------------------------------------------- stall watchdog

    /**
     * Some streams stop sending pictures without ever reporting an error (the provider keeps
     * the connection open, or a live HLS list stops updating), leaving "Loading…" on screen
     * forever. If playback makes no progress for [STALL_MS], reload the stream, the same as
     * switching away and back.
     */
    private var stallJob: Job? = null
    private var lastPosition = -1L
    private var lastProgressAt = 0L
    /** How much was loaded at the last check (to tell "slow to start" from "nothing coming in"). */
    private var lastBuffered = -1L

    private fun startStallWatch() {
        lastProgressAt = android.os.SystemClock.elapsedRealtime()
        lastPosition = -1L
        lastBuffered = -1L
        if (stallJob?.isActive == true) return
        stallJob = scope.launch {
            while (true) {
                delay(2_000)
                checkStall()
            }
        }
    }

    private fun checkStall() {
        val p = _player ?: return
        if (savedRecordingId != null) {
            lastProgressAt = android.os.SystemClock.elapsedRealtime()
            checkRecordingStall(p, lastProgressAt)
            return
        }
        if (fastLive == null && timeshift.session?.liveTs != null && !timeshift.historyAvailable && p.playWhenReady) {
            bufferFailed()
            return
        }
        if (fastLive != null && !timeshift.historyAvailable) _shiftStartedAt.value = null
        if ((_shiftStartedAt.value != null && fastLive == null) || _recordingPlayback.value != null) {
            lastProgressAt = android.os.SystemClock.elapsedRealtime(); return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val ch = currentChannel
        // Paused, in the background, nothing playing, or already showing an error: not a stall.
        if (ch == null || !p.playWhenReady || pausedForBackground || _state.value.error != null ||
            p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED
        ) {
            stablePlaybackSince = 0L
            lastProgressAt = now
            lastPosition = p.currentPosition
            return
        }
        val pos = p.currentPosition
        val moving = p.playbackState == Player.STATE_READY && p.isPlaying && pos != lastPosition
        lastPosition = pos
        // Still loading, with more of the stream arriving since the last check.
        val buffered = p.bufferedPosition
        val stillLoading = p.playbackState == Player.STATE_BUFFERING && lastBuffered >= 0 && buffered > lastBuffered
        lastBuffered = buffered
        if (moving) {
            if (stablePlaybackSince == 0L) stablePlaybackSince = now
            if (now - stablePlaybackSince >= stablePlaybackRequiredMs && _state.value.reconnectAttempt != 0) {
                _state.value = _state.value.copy(reconnectAttempt = 0)
            }
            lastProgressAt = now
            if (_state.value.catchupTitle != null) { archiveStarted = true; catchupRestarts = 0 }
            return
        }
        stablePlaybackSince = 0L
        // A Dispatcharr channel that's slow to load but still coming in gets extra time before
        // it's reloaded: a reload drops the connection, and Dispatcharr can then move to the
        // channel's next, lower-quality stream. Other channels reload on time, as before.
        if (stillLoading && slowStarter() && now - lastProgressAt < STALL_MS + SLOW_START_EXTRA_MS) return
        if (now - lastProgressAt < STALL_MS || !autoReconnect) return
        lastProgressAt = now
        if (fastLive != null) { bufferFailed(); return }
        val archive = _state.value.catchupTitle != null
        // A catch-up that never started (stuck on "Loading…" with no error): some panels answer
        // a form of catch-up link they don't really support with an empty stream instead of an
        // error, so the other link forms were never tried. Move on to the next one; when none
        // are left, say so instead of loading forever.
        if (archive && !archiveStarted) {
            val fb = fallbackUrls.removeFirstOrNull()
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Catch-up didn't start on ${ch.name} (nothing came in)" + (fb?.let { "; trying ${redact(it)}" } ?: "")
            )
            p.stop()
            if (fb != null) {
                val wasHls = currentUrl?.substringBefore('?')?.let { it.contains("/timeshift/") && it.endsWith(".m3u8", true) } == true
                val toTs = fb.substringBefore('?').let { it.contains("/timeshift/") && it.endsWith(".ts", true) }
                hlsCatchupFailedOn = if (wasHls && toTs) ch.sourceId else null
                currentUrl = fb
                // A TS replay: saved while it plays, like one that started as TS.
                if (saveFallback(ch, fb)) return
                archiveStartPending = true
                p.setMediaSource(buildMediaSource(fb, ch.headers, isLive = false))
                p.prepare()
                p.playWhenReady = true
            } else {
                scheduleReconnect(context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_catchup_no_show))
            }
            return
        }
        // A replay played straight from the provider froze (often after a skip inside it, which
        // some providers can't do): reloading the same link just froze again every 16 s. Ask the
        // provider for the replay again from where it stopped; after 3 tries in a row, say so.
        // The saved copy of a replay counts too: it ends where the provider's replay ended (the
        // moment it was asked for), and reloading the provider link then restarted the show from
        // its start. Recordings from Recordings are not replays asked of the provider.
        if (archive && (!replayLocal || savedRecordingId == null) && onCatchupStalled != null) {
            if (catchupRestarts >= 3) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up on ${ch.name} kept freezing; stopped after 3 tries")
                catchupRestarts = 0
                p.stop()
                _state.value = _state.value.copy(error = context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_catchup_provider_stopped), isBuffering = false)
                return
            }
            catchupRestarts++
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up on ${ch.name} froze; asking the provider again from this point (try $catchupRestarts)")
            // Stopped first, so asking again for the same link (a freeze in the replay's first
            // minute) really reloads it; the position is kept.
            p.stop()
            if (onCatchupStalled?.invoke() == true) return
        }
        Log.w(TAG, "Stream stalled on ${ch.name}; reloading")
        val tuneStarted = _state.value.hasRenderedVideoFrame || videoTrackAbsent(p)
        if (!archive && !tuneStarted) neverStartedCount++
        // After two stalls, try another feed. Sports can look for the same game first.
        // Dispatcharr gets to handle post-start stalls within its own stream pool.
        if (!archive && tuneStarted) {
            recentStalls.addLast(now)
            while (recentStalls.isNotEmpty() && now - recentStalls.first() > FREEZE_WINDOW_MS) recentStalls.removeFirst()
        }
        if (!archive && ((!tuneStarted && neverStartedCount >= 2) || (tuneStarted && recentStalls.size >= 2)) &&
            tryChannelBackup(
                ch,
                if (!tuneStarted) "never started" else "kept freezing",
                allowStationBackup = !tuneStarted || (!slowStarter() && !playingClip()),
            )
        ) return
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Channel ${ch.name} " + (if (!tuneStarted) "never started (nothing came in for ${STALL_MS / 1000}s)" else "stalled") +
                "; reloading · ${redact(currentUrl ?: ch.url)}"
        )
        val url = currentUrl ?: ch.url
        val resumeAt = if (archive) pos else ownReplayResumeAt(p)
        if (activeStalkerRef != null) {
            restartStalker(resumeAt)
            return
        }
        p.stop()
        archiveStartPending = false
        p.setMediaSource(buildMediaSource(url, ch.headers, isLive = !archive))
        p.prepare()
        if (resumeAt > 0) p.seekTo(resumeAt)
        p.playWhenReady = true
    }

    /** Catch-up moved on to the next show: update the title shown. */
    fun setCatchupTitle(title: String) {
        if (_state.value.catchupTitle != null) _state.value = _state.value.copy(catchupTitle = title)
    }

    private fun restartStalker(positionMs: Long = 0L) {
        val channel = currentChannel ?: return
        val ref = activeStalkerRef ?: return
        play(channel, catchupTitle = _state.value.catchupTitle, catchupStartMs = archiveStartWallMs,
            catchupLeadMs = positionMs.coerceAtLeast(0L), stalkerStream = ref,
            reconnectAttempt = _state.value.reconnectAttempt)
    }

    private fun bufferResolver(channel: LiveChannel): (suspend () -> StalkerPlayback)? =
        (activeStalkerRef ?: channel.stalkerRef)?.let { ref -> { stalker.prepare(channel.sourceId, ref) } }

    fun retry() {
        if (savedRecordingId != null) {
            recordingReloads = 0
            reloadSavedRecording(_player?.currentPosition?.coerceAtLeast(0L) ?: 0L)
            return
        }
        val ch = currentChannel ?: return
        if (activeStalkerRef != null) { restartStalker(); return }
        val addon = activeAddonChannel?.takeIf { it.key == ch.key && _state.value.catchupTitle == null }
        if (addon != null) {
            com.nuvio.tv.livetv.data.AddonChannels.forget(addon)
            playAddon(addon, fallback = null, fallbacks = emptyList(), reconnectAttempt = 0, sourceLater = false)
            return
        }
        val url = currentUrl
        currentUrl = null
        play(ch, url, _state.value.catchupTitle)
    }

    private var pausedForBackground = false
    private var appInBackground = false

    /** A link that arrives while the app is away must not start playing behind the launcher. */
    private suspend fun awaitForeground() {
        while (appInBackground) delay(500)
    }

    private var backgroundJob: Job? = null
    /** Set when the channel's connection was let go in the background: how to pick it up again. */
    private var resumeAfterBackground: (() -> Unit)? = null

    /**
     * The app left the screen (Home button, another app): stop the sound straight away, and
     * a few seconds later let go of the provider connection (and any pause buffer), so the line
     * is free for another device. A quick overlay (a voice search, a system message) doesn't
     * drop the channel; going to the launcher does. Scheduled recordings carry on.
     */
    fun onAppBackground() {
        appInBackground = true
        adaptiveBuffer.setForeground(false)
        val p = _player ?: return
        if (p.playWhenReady) {
            pausedForBackground = true
            p.pause()
        }
        backgroundJob?.cancel()
        backgroundJob = scope.launch {
            delay(5_000)
            disconnectForBackground()
        }
    }

    private fun disconnectForBackground() {
        val p = _player ?: return
        val ch = currentChannel ?: return
        // A recording on this device: nothing to let go of.
        if (_recordingPlayback.value != null || savedRecordingId != null) return
        if (resumeAfterBackground != null) return
        val wasPlaying = pausedForBackground
        val url = currentUrl
        val title = _state.value.catchupTitle
        val start = archiveStartWallMs
        val pos = p.currentPosition
        val clip = playingClip()
        val addon = activeAddonChannel?.takeIf { it.key == ch.key && title == null }
        val stoppedVideoMime = p.videoFormat?.sampleMimeType
        resumeAfterBackground = {
            if (decoderFallback.retryAfterBackgroundStop(ch.key, stoppedVideoMime)) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Resuming after background stop: retrying the recovered video decoder")
            }
            if (title != null) {
                // Catch-up: the same replay, back where you were.
                play(ch, url, title, catchupStartMs = start)
                scope.launch {
                    var waited = 0
                    while (waited < 15_000 && _player?.playbackState != Player.STATE_READY) { delay(200); waited += 200 }
                    _player?.let { pl -> if (pos > 0) pl.seekTo(pos); if (!wasPlaying) pl.pause() }
                }
            } else {
                currentUrl = null
                if (addon != null) {
                    // Its link may have expired while you were away: ask the add-on again.
                    com.nuvio.tv.livetv.data.AddonChannels.forget(addon)
                    play(addon)
                } else play(ch, overrideUrl = url.takeIf { it != ch.url })
                // A replay or highlight: back where it was, and still paused if it was.
                if (clip) {
                    if (!wasPlaying) _player?.playWhenReady = false
                    scope.launch {
                        var waited = 0
                        while (waited < 15_000 && _player?.playbackState != Player.STATE_READY) { delay(200); waited += 200 }
                        _player?.let { pl -> if (pos > 0) pl.seekTo(pos); if (!wasPlaying) pl.pause() }
                    }
                }
            }
        }
        stopShift()
        stopReplayCache()
        reconnectJob?.cancel()
        stallJob?.cancel()
        stallJob = null
        p.stop()
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("App in the background: ${ch.name} stopped, so the line is free for another device")
    }

    /** Back in the app: carry on, jumping to the live edge for live channels. */
    fun onAppForeground() {
        appInBackground = false
        adaptiveBuffer.setForeground(true)
        backgroundJob?.cancel()
        backgroundJob = null
        // The sleep time passed while the TV was away: stop now rather than play on until noticed.
        _sleepAtMs.value?.let { if (System.currentTimeMillis() >= it) { sleepJob?.cancel(); sleepNow() } }
        resumeAfterBackground?.let { r ->
            resumeAfterBackground = null
            pausedForBackground = false
            r()
            return
        }
        if (!pausedForBackground) return
        pausedForBackground = false
        val p = _player ?: return
        // A running recording or the pause buffer also looks live, but has a place to keep.
        if (_state.value.catchupTitle == null && _recordingPlayback.value == null && _shiftStartedAt.value == null &&
            p.isCurrentMediaItemLive
        ) p.seekToDefaultPosition()
        p.play()
    }

    fun togglePause() {
        val p = _player ?: return
        fastLive?.let { session ->
            if ((p.playWhenReady && fastPausePosition == null) || shiftJob?.isActive == true) pauseFastLive(p)
            else resumeFastLive(session, p)
            return
        }
        when {
            _shiftStartedAt.value != null -> if (p.isPlaying) p.pause() else resumeShift()
            _recordingPlayback.value != null -> if (p.isPlaying) p.pause() else p.play()
            // A sports addon game: the stream itself pauses (no pause buffer needed).
            _ownTimeline.value -> p.playWhenReady = !p.playWhenReady
            p.isPlaying && _state.value.catchupTitle == null -> pauseLive()
            p.isPlaying -> p.pause()
            else -> resumePlain(p)
        }
    }

    /** Explicit remote Play/Pause follows intent even while the decoder is buffering. */
    fun setPaused(paused: Boolean) {
        val p = _player ?: return
        // Rewind anytime's live feed has its own pause and resume, as in [togglePause].
        fastLive?.let { session ->
            if (!paused) {
                if (!p.playWhenReady || fastPausePosition != null) resumeFastLive(session, p)
            } else if (p.playWhenReady || shiftJob?.isActive == true) pauseFastLive(p)
            return
        }
        if (p.playWhenReady == !paused) return
        if (paused) {
            if (_shiftStartedAt.value != null || _recordingPlayback.value != null ||
                _ownTimeline.value || _state.value.catchupTitle != null) p.pause()
            else pauseLive()
        } else {
            if (_shiftStartedAt.value != null) resumeShift() else resumePlain(p)
        }
    }

    fun seekBy(ms: Long) {
        val p = _player ?: return
        p.seekTo((p.currentPosition + ms).coerceAtLeast(0))
    }

    /** Jump to an absolute spot in a video / own-timeline stream (the scrub bar). */
    fun seekToMs(positionMs: Long) {
        val p = _player ?: return
        val d = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: Long.MAX_VALUE
        p.seekTo(positionMs.coerceIn(0L, d))
    }

    /** Captions are showing (a text track is selected and text isn't switched off). */
    fun captionsOn(): Boolean {
        val p = _player ?: return false
        if (C.TRACK_TYPE_TEXT in p.trackSelectionParameters.disabledTrackTypes) return false
        return tracksOf(C.TRACK_TYPE_TEXT).any { it.selected }
    }

    /** Settings: captions on automatically when a channel has them. */
    var captionsByDefault: Boolean = false
    /** Captions were already switched on (or you chose) for the channel now playing. */
    private var captionsHandled = false

    /** Saved caption choices: channel key -> "off" / "on|cc" / "on|sub|label" (kept up to date by Live TV). */
    var channelCaptions: Map<String, String> = emptyMap()
    /** Called when you switch captions on or off, to remember it for that channel. */
    var onCaptionsChosen: ((channelKey: String, captions: String) -> Unit)? = null

    private fun saveCaptionChoice(option: LiveTrackOption?) {
        // A stream choice, shared by every spot the channel appears in: kept on the original.
        val key = currentChannel?.key?.let { ChannelPlacement.baseKeyOf(it) } ?: return
        val saved = when {
            option == null -> "off"
            option.kind != null -> "on|cc"
            else -> "on|sub|" + option.label
        }
        channelCaptions = channelCaptions + (key to saved)
        onCaptionsChosen?.invoke(key, saved)
    }

    /** Puts the saved choice back once the channel's tracks are known (see [saveCaptionChoice]). */
    private fun applySavedCaptions(saved: String) {
        if (saved.startsWith("off")) {
            if (captionsOn()) selectTrack(C.TRACK_TYPE_TEXT, null)
            return
        }
        val all = tracksOf(C.TRACK_TYPE_TEXT)
        val wantsCc = saved.startsWith("on|cc")
        val label = saved.removePrefix("on|sub|")
        val now = if (captionsOn()) all.firstOrNull { it.selected } else null
        // Already showing the right kind (the other copy of the captions counts too).
        if (now != null && (if (wantsCc) now.kind != null else now.kind == null && now.label == label)) return
        val pick = if (wantsCc) primaryCaption(all) else all.firstOrNull { it.kind == null && it.label == label }
        if (pick == null) return
        selectTrack(C.TRACK_TYPE_TEXT, pick)
        if (pick.kind != null) watchCaptions()
    }

    /** One press: captions off if on; otherwise on, with the first available track. */
    fun toggleCaptions(): Boolean {
        captionsHandled = true // your choice for this channel stands
        captionWatch?.cancel()
        return if (captionsOn()) { selectTrack(C.TRACK_TYPE_TEXT, null); saveCaptionChoice(null); false }
        else {
            val all = tracksOf(C.TRACK_TYPE_TEXT)
            val pick = subtitleTracks().firstOrNull()
            // For the report: what the stream offers and what has been seen carrying text.
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Captions: " + (pick?.let { "turned on \"${it.label}\"" } ?: "nothing to turn on") +
                    "; caption tracks in the stream: " + (all.joinToString(", ") { it.kind ?: (it.label) }.ifBlank { "none" }) +
                    "; seen with text: " + (LiveCaptions.found.value.joinToString(", ").ifBlank { if (LiveCaptions.watching()) "none yet" else "not checked" })
            )
            pick ?: return false
            selectTrack(C.TRACK_TYPE_TEXT, pick)
            saveCaptionChoice(pick)
            if (pick.kind != null) watchCaptions()
            true
        }
    }

    /** Picked in the Subtitles menu: that track stays, no switching to the other copy. */
    fun pickSubtitle(option: LiveTrackOption?) {
        captionsHandled = true
        captionWatch?.cancel()
        selectTrack(C.TRACK_TYPE_TEXT, option)
        saveCaptionChoice(option)
    }

    private var captionWatch: Job? = null

    /**
     * Captions switched on: if the copy picked shows nothing for 10 s while the other copy of the
     * same captions (the old kind or the digital kind) is carrying text, switch to that one.
     */
    private fun watchCaptions() {
        captionWatch?.cancel()
        captionWatch = scope.launch {
            repeat(12) { step ->
                delay(5_000)
                if (!captionsOn()) return@launch
                val all = tracksOf(C.TRACK_TYPE_TEXT)
                val kind = all.firstOrNull { it.selected }?.kind ?: return@launch
                val found = LiveCaptions.found.value
                if (kind in found) return@launch // working
                if (step < 1) return@repeat
                val other = all.firstOrNull {
                    it.kind != null && it.kind != kind &&
                        it.kind in setOf(LiveCaptions.CC1, LiveCaptions.DIGITAL) && it.kind in found
                }
                if (other != null) {
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Captions: nothing on ${kind.uppercase()}, switched to ${other.kind?.uppercase()}")
                    selectTrack(C.TRACK_TYPE_TEXT, other)
                    return@launch
                }
            }
        }
    }

    /**
     * The closed-captions track to offer first: CC1, or the digital copy when only that one has
     * text. Null when the channel has no captions inside the video.
     */
    private fun primaryCaption(all: List<LiveTrackOption>): LiveTrackOption? {
        val cea = all.filter { it.kind != null }
        if (cea.isEmpty()) return null
        val found = LiveCaptions.found.value
        return cea.firstOrNull { it.kind == LiveCaptions.CC1 && (found.isEmpty() || LiveCaptions.CC1 in found) }
            ?: cea.firstOrNull { it.kind == LiveCaptions.DIGITAL && LiveCaptions.DIGITAL in found }
            ?: cea.firstOrNull { it.kind in found }
            ?: cea.firstOrNull { it.kind == LiveCaptions.CC1 }
            ?: cea.first()
    }

    /** Other caption tracks this channel really carries (the CC menu's "More caption tracks"). */
    fun moreCaptionTracks(): List<LiveTrackOption> {
        val all = tracksOf(C.TRACK_TYPE_TEXT)
        val primary = primaryCaption(all)
        val found = LiveCaptions.found.value
        return all.filter { it.kind != null && it != primary && (it.kind in found || it.selected) }
    }

    /** For an empty Subtitles menu: why. */
    fun captionsNote(): String? = when {
        subtitleTracks().isNotEmpty() || moreCaptionTracks().isNotEmpty() -> null
        else -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_no_captions)
    }

    /** Stream Info: which captions the channel carries. */
    fun captionsInfo(): String {
        val found = LiveCaptions.found.value
        if (found.isNotEmpty()) return LiveCaptions.summaryRes(found).joinToString(", ") { context.getString(it) }
        val subs = tracksOf(C.TRACK_TYPE_TEXT).filter { it.kind == null }
        if (subs.isNotEmpty()) return subs.joinToString(", ") { it.label }
        return when {
            LiveCaptions.noneFound() -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_captions_none_found)
            LiveCaptions.watching() -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_captions_checking)
            tracksOf(C.TRACK_TYPE_TEXT).isEmpty() -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_captions_none)
            else -> context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_captions_not_checked)
        }
    }

    /**
     * The sound of what's playing for the info bar badge: the kind when it's surround from Dolby
     * or DTS, and the channels ("DD+ 5.1", "DOLBY 5.1", "ATMOS", "DTS 5.1", "5.1", "STEREO").
     */
    fun audioBadge(): String? {
        val f = _player?.audioFormat ?: return null
        val chans = when (val c = f.channelCount) {
            1 -> "MONO"
            2 -> "STEREO"
            6 -> "5.1"
            8 -> "7.1"
            in 3..16 -> "${c}CH"
            else -> null
        }
        val mime = f.sampleMimeType.orEmpty()
        val codecs = f.codecs.orEmpty().lowercase()
        val kind = when {
            mime == MimeTypes.AUDIO_E_AC3_JOC || codecs.contains("joc") -> return "ATMOS"
            mime == MimeTypes.AUDIO_E_AC3 -> "DD+"
            mime == MimeTypes.AUDIO_AC3 -> "DOLBY"
            mime == MimeTypes.AUDIO_AC4 -> "AC-4"
            mime.startsWith("audio/vnd.dts") -> "DTS"
            else -> null
        }
        return when {
            kind != null && chans != null && chans != "STEREO" && chans != "MONO" -> "$kind $chans"
            kind != null && chans == null -> kind
            else -> chans
        }
    }

    /** The audio track playing, short ("English 5.1"), for the panel. */
    fun audioLabel(): String = tracksOf(C.TRACK_TYPE_AUDIO).firstOrNull { it.selected }?.label?.take(18) ?: context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_audio_fallback)

    fun audioTracks(): List<LiveTrackOption> = tracksOf(C.TRACK_TYPE_AUDIO)

    /** The video's available resolutions (one entry per height, highest first), for the Quality menu. */
    fun videoTracks(): List<LiveTrackOption> {
        val p = _player ?: return emptyList()
        val byHeight = linkedMapOf<Int, LiveTrackOption>()
        p.currentTracks.groups.forEachIndexed { gi, group ->
            if (group.type != C.TRACK_TYPE_VIDEO) return@forEachIndexed
            for (ti in 0 until group.length) {
                if (!group.isTrackSupported(ti)) continue
                val h = group.getTrackFormat(ti).height
                if (h <= 0) continue
                val existing = byHeight[h]
                if (existing == null || group.isTrackSelected(ti)) {
                    byHeight[h] = LiveTrackOption(gi, ti, "${h}p", group.isTrackSelected(ti))
                }
            }
        }
        return byHeight.entries.sortedByDescending { it.key }.map { it.value }
    }

    /** True when no video resolution is pinned: the player adapts on its own (the Quality menu's Auto). */
    fun isVideoQualityAuto(): Boolean {
        val p = _player ?: return true
        val overrides = p.trackSelectionParameters.overrides
        return p.currentTracks.groups.none { group ->
            group.type == C.TRACK_TYPE_VIDEO && overrides.containsKey(group.mediaTrackGroup)
        }
    }

    /** Picked in the Quality menu: that resolution stays; null is Auto (the player adapts on its own). */
    fun pickVideoQuality(option: LiveTrackOption?) {
        val p = _player ?: return
        val builder = p.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        } else {
            val group = p.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        }
        p.trackSelectionParameters = builder.build()
    }

    /** The picture qualities the playing YouTube video was published in (one per height), or empty. */
    fun videoQualityOptions(): List<com.nuvio.tv.data.trailer.YouTubeVideoQuality> {
        val url = currentUrl ?: return emptyList()
        if (currentChannel?.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) return emptyList()
        return com.nuvio.tv.livetv.sports.SportsVideos.videoQualities(url)
    }

    /**
     * Switch the playing YouTube video to another published height, keeping the same
     * sound file and picking up where it left off.
     */
    fun switchVideoQuality(quality: com.nuvio.tv.data.trailer.YouTubeVideoQuality) {
        val p = _player ?: return
        val ch = currentChannel ?: return
        val oldUrl = currentUrl ?: return
        if (quality.url == oldUrl) return
        // The sound file goes with the new picture file, or the switch plays silent.
        com.nuvio.tv.livetv.sports.SportsVideos.soundFor(oldUrl)?.let { sound ->
            com.nuvio.tv.livetv.sports.SportsVideos.setSound(quality.url, sound)
        }
        val position = p.currentPosition.coerceAtLeast(0L)
        currentUrl = quality.url
        p.setMediaSource(buildMediaSource(quality.url, ch.headers, isLive = _state.value.catchupTitle == null))
        p.prepare()
        p.seekTo(position)
        p.playWhenReady = true
    }

    /** Saved audio choices: channel key -> "language|label|channels" (kept up to date by Live TV). */
    var channelAudio: Map<String, String> = emptyMap()
    /** Called when you pick an audio track, to remember it for that channel. */
    var onAudioChosen: ((channelKey: String, audio: String) -> Unit)? = null
    private var audioHandled = false
    private var audioPrefPending = true

    /** Picked in the Audio menu: plays it, and it's used every time this channel plays. */
    fun pickAudio(option: LiveTrackOption) {
        audioHandled = true
        selectTrack(C.TRACK_TYPE_AUDIO, option)
        // A stream choice, shared by every spot the channel appears in: kept on the original.
        val key = currentChannel?.key?.let { ChannelPlacement.baseKeyOf(it) } ?: return
        // Its place in the list too: streams often have several tracks with the same name and no
        // language ("AAC 2ch" twice), and the name alone picked the first of them every time.
        val position = tracksOf(C.TRACK_TYPE_AUDIO).indexOfFirst { it.groupIndex == option.groupIndex && it.trackIndex == option.trackIndex }
        val saved = listOf(option.language.orEmpty(), option.label, option.channels.toString(), position.toString()).joinToString("|")
        channelAudio = channelAudio + (key to saved)
        _player?.let { p ->
            // Later streams on this channel (catch-up, a reconnect) start in this language too.
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage(option.language)
                .build()
        }
        onAudioChosen?.invoke(key, saved)
    }

    /**
     * The saved audio choice, once this channel's tracks are known. The language is already
     * asked for; this also picks the same track among several in that language (stereo or 5.1,
     * main or audio description), by its label and number of channels.
     */
    private fun applySavedAudio() {
        val key = currentChannel?.key ?: return
        val options = tracksOf(C.TRACK_TYPE_AUDIO)
        if (options.isEmpty()) return
        // Checked every time the tracks change, not just once per channel: a reconnect or a
        // catch-up brings new tracks, and the player went back to the stream's default audio.
        audioHandled = true
        val parts = channelAudio[ChannelPlacement.baseKeyOf(key)]?.split('|') ?: return
        val lang = parts.getOrNull(0).orEmpty()
        val label = parts.getOrNull(1).orEmpty()
        val chans = parts.getOrNull(2)?.toIntOrNull() ?: 0
        val position = parts.getOrNull(3)?.toIntOrNull() ?: -1
        fun sameLang(o: LiveTrackOption) = lang.isNotBlank() && o.language != null &&
            java.util.Locale.forLanguageTag(o.language).language == java.util.Locale.forLanguageTag(lang).language
        val sameName = options.filter { it.label == label }
        val pick = when {
            sameName.size == 1 -> sameName[0]
            // Several with that name: the one in the same place as before.
            sameName.size > 1 -> options.getOrNull(position)?.takeIf { it.label == label } ?: sameName[0]
            else -> options.firstOrNull { sameLang(it) && it.channels == chans }
                ?: options.firstOrNull { sameLang(it) }
                ?: options.getOrNull(position)?.takeIf { lang.isBlank() && (chans == 0 || it.channels == chans) }
        } ?: return
        if (!pick.selected) selectTrack(C.TRACK_TYPE_AUDIO, pick)
    }
    /**
     * The Subtitles menu: ordinary subtitle tracks, plus one closed-captions entry (the others
     * are under "More caption tracks"). No captions entry once 20 s of watching found none.
     */
    fun subtitleTracks(): List<LiveTrackOption> {
        val all = tracksOf(C.TRACK_TYPE_TEXT)
        val primary = primaryCaption(all)
        // Closed captions stay on offer even when none have been seen yet (some streams carry
        // them in ways the check misses): just labelled so.
        val shown = primary?.let { if (LiveCaptions.noneFound() && !it.selected) it.copy(label = context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_captions_none_seen, it.label)) else it }
        val subs = all.filter { it.kind == null }
        return when {
            shown == null -> subs
            // Captions seen carrying text (or switched on): first, for the CC button.
            LiveCaptions.found.value.isNotEmpty() || shown.selected -> listOf(shown) + subs
            // None seen yet: after the stream's own subtitles, still there to pick.
            else -> subs + shown
        }
    }

    fun selectTrack(type: Int, option: LiveTrackOption?) {
        val p = _player ?: return
        val builder = p.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.setTrackTypeDisabled(type, true)
        } else {
            val group = p.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setTrackTypeDisabled(type, false)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        }
        p.trackSelectionParameters = builder.build()
    }

    private fun tracksOf(type: Int): List<LiveTrackOption> {
        val p = _player ?: return emptyList()
        val out = mutableListOf<LiveTrackOption>()
        p.currentTracks.groups.forEachIndexed { gi, group: Tracks.Group ->
            if (group.type != type) return@forEachIndexed
            for (ti in 0 until group.length) {
                if (!group.isTrackSupported(ti)) continue
                val f = group.getTrackFormat(ti)
                val kind = LiveCaptions.kindOf(f)
                val captions = kind?.let { context.getString(LiveCaptions.labelRes(it)) }
                val parts = listOfNotNull(
                    captions ?: f.label,
                    f.language?.let { java.util.Locale.forLanguageTag(it).displayLanguage.ifBlank { it } },
                    f.sampleMimeType?.takeIf { captions == null }?.substringAfter('/')?.uppercase(),
                    if (f.channelCount > 0) "${f.channelCount}ch" else null
                )
                out += LiveTrackOption(
                    gi, ti, parts.distinct().joinToString(" · ").ifBlank { context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_track_number, out.size + 1) }, group.isTrackSelected(ti), kind,
                    language = f.language, channels = f.channelCount.coerceAtLeast(0)
                )
            }
        }
        return out
    }

    /**
     * How much the player may download ahead, in bytes, from how much memory the app really gets.
     * Uses the same figure as the image cache and the main player ([MemoryBudget.heapMb]): on a
     * 1 GB box that reports a 512 MB "large" heap it can't back, that is half the reported heap,
     * so the download-ahead is about 75 MB there instead of about 150 MB.
     */
    private fun playerBufferPolicy() = LiveTvBufferPolicy.forDevice(
        MemoryBudget.heapMb,
        com.nuvio.tv.ui.screens.player.NuvioExoPlayerPerformanceHelper.getDevicePhysicalRamBytes(context)
    )

    private val decoderFallback = LiveTvDecoderFallback()

    /** The sink and load control are fixed when ExoPlayer is created. Give each pane
     * its own buffer state so it can regain the full TV policy without a second tune. */
    internal fun buildPanePlayer(buffer: AdaptiveLiveBuffer, bytes: Int): ExoPlayer {
        buffer.paneBytes = bytes
        return buildPlayer(buffer)
    }

    private fun buildPlayer(buffer: AdaptiveLiveBuffer = adaptiveBuffer): ExoPlayer {
        val pane = buffer.paneBytes > 0
        val passthrough = !pane && audioPassthrough
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildVideoRenderers(
                context: android.content.Context,
                extensionRendererMode: Int,
                mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                enableDecoderFallback: Boolean,
                eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long,
                out: ArrayList<androidx.media3.exoplayer.Renderer>
            ) {
                val first = out.size
                super.buildVideoRenderers(context, extensionRendererMode, mediaCodecSelector,
                    enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs, out)
                // Preserve extension ordering and replace only the standard video renderer.
                val index = (first until out.size).firstOrNull {
                    out[it].javaClass == androidx.media3.exoplayer.video.MediaCodecVideoRenderer::class.java
                } ?: return
                // Keep this builder in sync with the Live TV factory defaults.
                out[index] = LiveCadenceVideoRenderer(
                    androidx.media3.exoplayer.video.MediaCodecVideoRenderer.Builder(context)
                        .setCodecAdapterFactory(codecAdapterFactory)
                        .setMediaCodecSelector(mediaCodecSelector)
                        .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                        .setEnableDecoderFallback(enableDecoderFallback)
                        .setEventHandler(eventHandler)
                        .setEventListener(eventListener)
                        .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
                )
            }

            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): androidx.media3.exoplayer.audio.AudioSink? {
                // Without a Context, the sink keeps these PCM-only capabilities. Builder(context)
                // replaces them with the device's HDMI capabilities, allowing passthrough again.
                @Suppress("DEPRECATION")
                val sink = if (passthrough) super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
                else androidx.media3.exoplayer.audio.DefaultAudioSink.Builder()
                    .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
                return sink?.let { buffer.wrapAudioSink(it, enableAudioTrackPlaybackParams) }
            }

            // Amlogic: H.264 channels that don't announce a frame rate get the one their video
            // declares, handed to the decoder (see LiveH264Cadence). Other boxes: as before.
            override fun getCodecAdapterFactory(): androidx.media3.exoplayer.mediacodec.MediaCodecAdapter.Factory {
                val base = super.getCodecAdapterFactory()
                if (!com.nuvio.tv.livetv.multiview.MultiviewVideoWindows.isAmlogic) return base
                return androidx.media3.exoplayer.mediacodec.MediaCodecAdapter.Factory { configuration ->
                    configuration.mediaFormat?.let { LiveH264Cadence.apply(it) }
                    base.createAdapter(configuration)
                }
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            .apply {
                if (pane && com.nuvio.tv.livetv.multiview.MultiviewVideoWindows.feedFrameByFrame)
                    forceDisableMediaCodecAsynchronousQueueing()
            }
            // Asked each time a decoder opens: software only for a channel whose hardware
            // decoder failed (see onPlayerError), hardware as normal everywhere else.
            .setMediaCodecSelector { mime, secure, tunneling ->
                val all = androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                if (!decoderFallback.usesSoftware(currentChannel?.key, mime) ||
                    !androidx.media3.common.MimeTypes.isVideo(mime)
                ) all else all.filter { it.softwareOnly }.ifEmpty { all }
            }
        // Buffer size setting: how much is downloaded ahead. Bigger rides out a shaky connection or
        // a slow provider; smaller starts channels a little faster.
        val (minMs, maxMs, startMs, rebufferMs) = when (bufferSize) {
            // None: as little as the player can play with (a second or two ahead): closest to
            // live and the quickest channel changes, but any hiccup in the stream shows as a pause.
            "none" -> listOf(1_500, 4_000, 250, 500)
            "small" -> listOf(10_000, 30_000, 1_000, 2_000)
            "large" -> listOf(40_000, 90_000, 3_000, 6_000)
            "xlarge" -> listOf(60_000, 150_000, 5_000, 10_000)
            else -> listOf(25_000, 60_000, 2_000, 4_000)
        }
        val bufferPolicy = playerBufferPolicy()
        val targetBufferBytes = bufferPolicy.targetBytes
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(minMs, maxMs, startMs, rebufferMs)
            .setPrioritizeTimeOverSizeThresholds(bufferPolicy.prioritizeTime)
            // The download-ahead lives in the app's memory. The player's own cap (about 130 MB
            // for video) is more than half of what a cheap stick gives an app, which made the
            // whole app stutter as memory ran short. Capped to about 30% of the memory the app can
            // really use (see playerBufferPolicy):
            // the same on boxes with plenty, smaller on low-memory ones. On small heaps the
            // byte target also stops loading before the duration minimum on 1-2 GiB devices:
            // high-bitrate video
            // must not consume the UI/decoder's memory to satisfy a large buffer setting.
            .setTargetBufferBytes(targetBufferBytes)
            .build()
        return ExoPlayer.Builder(context, renderers)
            // Full-screen MatchFrameRate owns display switching. Previews and the Off setting
            // must not leave Media3's automatic Surface frame-rate hints active.
            .setVideoChangeFrameRateStrategy(androidx.media3.common.C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
            // On low-memory TVs, also stops downloading further ahead while memory is nearly full.
            .setLoadControl(buffer.wrapLoadControl(loadControl, targetBufferBytes))
            // Take part in Android's audio focus like other media apps: when something else starts
            // playing sound (another app, a launcher's video wallpaper with sound…), Live TV pauses.
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ !pane
            )
            .build()
            .also { if (!pane) it.bindLivePlayer() }
    }

    private fun ExoPlayer.bindLivePlayer() {
        if (com.nuvio.tv.livetv.multiview.MultiviewVideoWindows.isAmlogic) {
            addAnalyticsListener(Mpeg2Report(context))
        }
        playWhenReady = true
        addListener(listener)
        // Choppy video ("slide show"): how many frames the box couldn't show in time,
        // in the start-up report, so we can see when it starts and what was going on.
        setVideoFrameMetadataListener(frameListener)
        addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            private var droppedTotal = 0L
            private var lastReportAt = 0L
            private fun eventId(event: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime): String? {
                if (tuneMediaId == null || event.windowIndex !in 0 until event.timeline.windowCount) return null
                return event.timeline.getWindow(event.windowIndex, androidx.media3.common.Timeline.Window()).mediaItem.mediaId
            }
            override fun onRenderedFirstFrame(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                output: Any, renderTimeMs: Long,
            ) {
                tuneReport.firstFrame(eventId(eventTime))
            }
            override fun onPlaybackStateChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                state: Int,
            ) {
                if (state == Player.STATE_BUFFERING && fastPausePosition == null) tuneReport.buffering(eventId(eventTime))
                if (state == Player.STATE_ENDED) onFastSourceEnded(eventId(eventTime))
            }
            override fun onPlayerError(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                error: PlaybackException,
            ) {
                onFastSourceEnded(eventId(eventTime))
            }
            override fun onDroppedVideoFrames(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long
            ) {
                droppedTotal += droppedFrames
                val now = System.currentTimeMillis()
                if (droppedFrames >= 10 && now - lastReportAt > 30_000) {
                    lastReportAt = now
                    val rt = Runtime.getRuntime()
                    val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                        "Video dropped $droppedFrames frames in ${elapsedMs / 1000}s ($droppedTotal so far; app memory ${usedMb} of ${rt.maxMemory() / (1024 * 1024)} MB)"
                    )
                }
            }
        })
    }

    // ---------------------------------------------------------------- picture watchdog

    /**
     * Moving the picture between the guide preview and full screen gives the player a new
     * screen to draw on. On some TV chips the video then freezes (sound keeps going) or never
     * starts. After each move, if no picture appears within a couple of seconds, quietly
     * restart the stream on the new screen (what "Reload stream" did by hand).
     */
    @Volatile private var awaitingFrame = false
    private var frameJob: Job? = null

    fun onSurfaceAttached() {
        val p = _player ?: return
        awaitingFrame = true
        frameJob?.cancel()
        frameJob = scope.launch {
            // Sound playing but no picture: frozen video. A channel that's simply still loading
            // gets longer before we step in (it may just be slow to start).
            delay(FRAME_TIMEOUT_MS)
            // Dispatcharr, 4K/HDR: the picture takes longer to appear after the sound.
            if (stuck(p, requireReady = true) && slowStarter() && (p.videoFormat?.height ?: 0) > 1080) delay(BIG_PICTURE_EXTRA_MS)
            if (!stuck(p, requireReady = true)) {
                val bufferedBefore = p.bufferedPosition
                delay(LOADING_AFTER_MOVE_MS - FRAME_TIMEOUT_MS)
                if (!stuck(p, requireReady = false)) return@launch
                // Dispatcharr, still loading but the stream keeps coming in: just slow to start
                // (it buffers first), not stuck. Restarting would drop the connection, and
                // Dispatcharr may then hand over the channel's next, lower-quality stream. The
                // stall check still steps in if it never gets going. Everything else restarts
                // straight away, as before.
                if (slowStarter() && p.playbackState == Player.STATE_BUFFERING && p.bufferedPosition > bufferedBefore) return@launch
            }
            Log.w(TAG, "No picture after moving the video; restarting the stream")
            restartOnNewScreen(p)
        }
    }

    /** Starts the stream again on the screen it's now on (what channel up/down did by hand). */
    private fun restartOnNewScreen(p: ExoPlayer) {
        motionJob?.cancel()
        if (fastLive != null) { bufferFailed(); return }
        val archive = _state.value.catchupTitle != null
        val pos = p.currentPosition
        // A replay or highlight carries on where it was, as catch-up does.
        val ownAt = ownReplayResumeAt(p)
        p.stop()
        archiveStartPending = false
        p.prepare()
        if (archive && pos > 0) p.seekTo(pos) else if (ownAt != C_TIME_UNSET && ownAt > 0) p.seekTo(ownAt)
        p.playWhenReady = true
    }

    private var motionJob: Job? = null

    /**
     * The first picture after a move isn't enough: on some TV chips one frame reaches the new
     * screen and then the picture stops while the sound goes on (Sports window to full screen).
     * For a few seconds, check the picture keeps changing; if it stays still for several checks
     * in a row while the sound plays, restart the stream on this screen. Once per move.
     */
    private fun checkPictureKeepsMoving(p: ExoPlayer) {
        motionJob?.cancel()
        val key = currentChannel?.key ?: return
        motionJob = scope.launch {
            delay(MOTION_SETTLE_MS)
            // MPEG-2 on Amlogic: only count frames. Copying the screen there is suspected of
            // corrupting interlaced video and restarting the box (Discord #226).
            val framesOnly = p.videoFormat?.sampleMimeType == MimeTypes.VIDEO_MPEG2 &&
                com.nuvio.tv.livetv.multiview.MultiviewVideoWindows.isAmlogic
            if (framesOnly) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Picture check: counting frames only, no screen copies (MPEG-2 on Amlogic)")
            var lastFrames = -1
            var lastPicture: IntArray? = null
            var still = 0
            repeat(MOTION_CHECKS) {
                if (currentChannel?.key != key || _player !== p || !p.isPlaying ||
                    p.playbackState != Player.STATE_READY || _state.value.error != null) return@launch
                // Frames the decoder put on screen, and a tiny copy of what the screen shows.
                val frames = p.videoDecoderCounters?.let { c -> c.ensureUpdated(); c.renderedOutputBufferCount } ?: -1
                val picture = if (framesOnly) null else LivePictureCheck.sample(p)
                val noNewFrames = frames >= 0 && lastFrames >= 0 && frames == lastFrames
                val samePicture = picture != null && lastPicture != null && picture.contentEquals(lastPicture)
                still = if (noNewFrames || samePicture) still + 1 else 0
                if (still >= MOTION_STILL_CHECKS) {
                    Log.w(TAG, "Picture stopped after moving the video; restarting the stream")
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Picture froze after moving ${currentChannel?.name}; restarted")
                    restartOnNewScreen(p)
                    return@launch
                }
                lastFrames = frames
                lastPicture = picture
                delay(MOTION_INTERVAL_MS)
            }
        }
    }

    private fun stuck(p: ExoPlayer, requireReady: Boolean): Boolean {
        if (!awaitingFrame || !p.playWhenReady || currentChannel == null || _state.value.error != null) return false
        // Radio and other sound-only channels never draw a picture: nothing to wait for.
        if (videoTrackAbsent(p)) return false
        return if (requireReady) p.playbackState == Player.STATE_READY && p.isPlaying
        else p.playbackState == Player.STATE_BUFFERING || p.playbackState == Player.STATE_READY
    }

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _state.value = _state.value.copy(userPaused = !playWhenReady)
        }

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            applySavedAudio()
            // "Captions on by default": once the channel's caption tracks are known, switch them
            // on (once per channel, and not if you've turned them off yourself).
            if (tracks.groups.none { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }) return
            // What you chose on this channel last time (or earlier in this watch) comes first.
            // Checked on every track change, not once: a reconnect or the full-screen switch
            // to the rewind buffer brings new tracks and the choice would otherwise be lost.
            val saved = currentChannel?.key?.let { channelCaptions[ChannelPlacement.baseKeyOf(it)] }
            if (saved != null) { captionsHandled = true; applySavedCaptions(saved); return }
            if (!captionsByDefault) return
            captionsHandled = true
            if (!captionsOn()) subtitleTracks().firstOrNull()?.let {
                selectTrack(C.TRACK_TYPE_TEXT, it)
                if (it.kind != null) watchCaptions()
            }
        }

        override fun onRenderedFirstFrame() {
            // Just moved to a new screen: make sure the picture keeps going, not just this frame.
            if (awaitingFrame) _player?.let { checkPictureKeepsMoving(it) }
            awaitingFrame = false
            if (_state.value.channelKey != null) _state.value = _state.value.copy(hasRenderedVideoFrame = true)
            // Playing fine for a while: no longer counts as "the app closed while this was starting".
            currentChannel?.key?.let { key ->
                scope.launch {
                    kotlinx.coroutines.delay(15_000)
                    if (currentChannel?.key == key) clearStarting()
                }
            }
            // HLS catch-up failed and the TS link plays: remember it for this provider.
            hlsCatchupFailedOn?.let { source ->
                hlsCatchupFailedOn = null
                onCatchupHlsUnsupported?.invoke(source, _state.value.catchupTitle)
            }
            // Catch-up playing: remember which kind of link this provider answers, and say how
            // long it took (Start-Up Report), once per replay.
            if (_state.value.catchupTitle != null && !catchupLinkReported) {
                catchupLinkReported = true
                val playing = currentUrl
                val primary = catchupPrimary
                val secs = (android.os.SystemClock.elapsedRealtime() - catchupAskedAt) / 100 / 10.0
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: picture after $secs s" + if (replayLocal) " (saved while it plays)" else "")
                val source = currentChannel?.sourceId
                if (playing != null && primary != null && source != null && com.nuvio.tv.livetv.data.CatchupUrlBuilder.wholeMinutes(primary)) {
                    onCatchupLinkWorked?.invoke(source, com.nuvio.tv.livetv.data.CatchupUrlBuilder.linkForm(playing, primary))
                }
            }
            // HLS catch-up playing: this provider does offer it.
            val url = currentUrl?.substringBefore('?')
            if (_state.value.catchupTitle != null && url != null && url.contains("/timeshift/") && url.endsWith(".m3u8", true)) {
                currentChannel?.sourceId?.let { onCatchupHlsWorks?.invoke(it) }
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            updateOwnTimeline()
            checkCatchupClock(timeline)
            if (shiftStartPending && !timeline.isEmpty) {
                val pl = _player
                if (pl != null) {
                    val w = timeline.getWindow(pl.currentMediaItemIndex.coerceIn(0, timeline.windowCount - 1), androidx.media3.common.Timeline.Window())
                    if (!w.isPlaceholder) {
                        shiftStartPending = false
                        pl.seekTo(0L)
                        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: timeline in (buffer holds ${if (w.durationMs != C.TIME_UNSET) w.durationMs / 1000 else -1} s); started at the pause point (was at ${pl.currentPosition / 1000} s)")
                    }
                }
            }
            if (!archiveStartPending && leadSeekMs > 0 && !timeline.isEmpty) {
                _player?.let { pl ->
                    val w = timeline.getWindow(pl.currentMediaItemIndex.coerceIn(0, timeline.windowCount - 1), androidx.media3.common.Timeline.Window())
                    if (!w.isPlaceholder) tryLeadSeek(pl, w)
                }
            }
            if (!archiveStartPending || timeline.isEmpty) return
            val p = _player ?: return
            val window = timeline.getWindow(p.currentMediaItemIndex.coerceIn(0, timeline.windowCount - 1), androidx.media3.common.Timeline.Window())
            // The first timeline is only a stand-in until the stream answers. A seek to 0 made
            // then is ignored by the player (it reads 0 as "no seek" and starts live streams at
            // the live edge), which is why "Watch from start" still began at now on some
            // providers. Wait for the real one.
            if (window.isPlaceholder) return
            archiveStartPending = false
            if (_state.value.catchupTitle == null) return
            if (!(window.isDynamic || window.isLive())) { tryLeadSeek(p, window); return }
            // A replay sent as a growing live stream: the player would start it at the live
            // edge. When the stream carries its own clock and reaches back before the show
            // (the provider sent its live stream with a long rewind window instead of just the
            // show), go to the show's start by the clock; otherwise to the start of the window.
            val startWall = archiveStartWallMs
            val windowStart = window.windowStartTimeMs
            if (startWall != null && windowStart != C.TIME_UNSET && startWall - windowStart > 120_000) {
                val length = window.durationMs.takeIf { it != C.TIME_UNSET && it > 0 } ?: Long.MAX_VALUE
                val target = (startWall - windowStart).coerceAtMost(length)
                archiveWallMapped = true
                // Positions go by the stream's clock here, which already lands on the exact time.
                leadSeekMs = 0L
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up came as the live stream with rewind; jumping back ${target / 60_000} min into it to the show's start")
                p.seekTo(target)
            } else {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up came as a live stream; starting from the beginning")
                p.seekTo(0L)
                tryLeadSeek(p, window)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (pendingProviderTune?.isActive == true) return
            _state.value = _state.value.copy(
                isBuffering = playbackState == Player.STATE_BUFFERING,
                error = if (playbackState == Player.STATE_READY) null else _state.value.error
            )
            // The scrubber needs the video's own timeline (position and length). The timeline
            // change that carries the length can arrive before the player knows it, so a video
            // stayed without a scrubber. Once the player is ready the length is known: check again.
            if (playbackState == Player.STATE_READY && com.nuvio.tv.livetv.ui.ModernLook.on) updateOwnTimeline()
            if (playbackState == Player.STATE_ENDED && fastLive != null) {
                // The analytics callback identifies the exact session that ended.
                return
            }
            if (playbackState == Player.STATE_ENDED && _shiftStartedAt.value != null && timeshift.isRecording) {
                // Caught up with the end of what's recorded while it's still recording: carry on
                // from here (the newest pieces come in), rather than dropping back to live.
                reloadShiftAt(_player?.currentPosition ?: 0L, "reached the end of the buffer")
                return
            }
            if (playbackState == Player.STATE_ENDED && _shiftStartedAt.value != null && !alwaysBuffer) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: playback ended (recording stopped); back to live")
                if (timeshift.endedByProblem) com.nuvio.tv.livetv.record.LiveTvNotice.show(context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_pause_buffer_channel_stopped))
                goLive()
                return
            }
            if (playbackState == Player.STATE_ENDED && _shiftStartedAt.value != null && alwaysBuffer) {
                // The buffer stopped coming in (the stream dropped): start over, or play directly
                // if it fails straight away.
                if (System.currentTimeMillis() - bufferStartedAt < 20_000) bufferFailed() else goLiveFresh()
                return
            }
            if (playbackState == Player.STATE_ENDED && _recordingPlayback.value != null) {
                // The recording you were watching from finished: on with the channel live.
                recordingPlaybackEnded()
                return
            }
            if (playbackState == Player.STATE_ENDED && _state.value.catchupTitle == null) {
                // A replay or highlight from Sports that played to its end: done, not a dropout.
                if (clipFinished()) {
                    finishClip()
                    return
                }
                // A live stream should never end; treat it as a dropped connection.
                scheduleReconnect(context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_stream_ended))
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying && _shiftStartedAt.value == null && _state.value.catchupTitle == null) {
                hlsFallback?.started(currentUrl, forcedMime)
            }
            _state.value = _state.value.copy(isPlaying = isPlaying)
        }

        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
            _state.value = _state.value.copy(
                videoWidth = videoSize.width, videoHeight = videoSize.height,
                pixelRatio = videoSize.pixelWidthHeightRatio
            )
        }

        override fun onPlayerError(error: PlaybackException) {
            if (pendingProviderTune?.isActive == true) return
            if (fastLive != null) {
                // Handle this from the generation-tagged analytics callback.
                return
            }
            // A recording that failed: back to live rather than reconnecting to nowhere.
            if (_shiftStartedAt.value != null && timeshift.isRecording && shiftReloads < 5) {
                // A hiccup reading the buffer (it's still recording): pick up where it was.
                Log.w(TAG, "Buffer playback error; reloading", error)
                reloadShiftAt(_player?.currentPosition ?: 0L, error.errorCodeName)
                return
            }
            if (_shiftStartedAt.value != null && alwaysBuffer) {
                Log.w(TAG, "Buffer playback failed", error)
                if (System.currentTimeMillis() - bufferStartedAt < 20_000) bufferFailed() else goLiveFresh()
                return
            }
            if (_shiftStartedAt.value != null) {
                Log.w(TAG, "Recording playback failed", error)
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: playback error ${error.errorCodeName} (recording=${timeshift.isRecording}, reloads=$shiftReloads); back to live")
                goLive(); return
            }
            if (_recordingPlayback.value != null) { Log.w(TAG, "Playing from the recording failed", error); recordingPlaybackEnded(); return }
            // A recording from Recordings: there's nothing else to try, so say so.
            if (savedRecordingId != null) {
                Log.w(TAG, "Recording playback error", error)
                recoverSavedRecording("playback error ${error.errorCodeName}")
                return
            }
            // The saved catch-up couldn't be played: play the replay straight from the provider.
            if (replayLocal) {
                val ch0 = currentChannel
                val url0 = currentUrl
                stopReplayCache()
                if (ch0 != null && url0 != null) {
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: the saved copy didn't play (${error.errorCodeName}); playing it directly")
                    archiveStartPending = true
                    _player?.let { pl ->
                        pl.setMediaSource(buildMediaSource(url0, ch0.headers, isLive = false))
                        pl.prepare()
                        pl.playWhenReady = true
                    }
                    return
                }
            }
            // A replay that had been playing lost its connection: ask for it again from where it
            // stopped, as for a freeze, rather than reload a link from its beginning.
            if (_state.value.catchupTitle != null && archiveStarted && autoReconnect && catchupRestarts < 3 &&
                error.errorCode in IO_ERRORS
            ) {
                catchupRestarts++
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up lost its connection (${error.errorCodeName}); asking again from this point (try $catchupRestarts)")
                if (onCatchupStalled?.invoke() == true) return
            }
            val p = _player
            // The provider doesn't offer this as HLS: switch to the TS link once.
            val ch = currentChannel
            val fb = fallbackUrls.removeFirstOrNull()
            if (fb != null && ch != null && p != null) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up failed (${error.errorCodeName}); trying ${redact(fb)}")
                val wasHls = currentUrl?.substringBefore('?')?.let { it.contains("/timeshift/") && it.endsWith(".m3u8", true) } == true
                val toTs = fb.substringBefore('?').let { it.contains("/timeshift/") && it.endsWith(".ts", true) }
                hlsCatchupFailedOn = if (wasHls && toTs) ch.sourceId else null
                currentUrl = fb
                if (_state.value.catchupTitle != null && saveFallback(ch, fb)) return
                archiveStartPending = _state.value.catchupTitle != null
                p.setMediaSource(buildMediaSource(fb, ch.headers, isLive = _state.value.catchupTitle == null))
                p.prepare()
                p.playWhenReady = true
                return
            }
            if (ch != null && p != null && _state.value.catchupTitle == null &&
                error.errorCode != PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
            ) {
                // A ".ts" link that answered with a playlist: no need to guess.
                val asked = currentUrl
                if (asked != null && PlaylistAnswered.causes(error) && hlsFallback?.takePlaylistAnswer(asked) == true) {
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${ch.name}: the link answered with a playlist; reading it as HLS")
                    forcedMime = MimeTypes.APPLICATION_M3U8
                    p.setMediaSource(buildMediaSource(asked, ch.headers, isLive = true))
                    p.prepare()
                    p.playWhenReady = true
                    return
                }
                // The format remembered from an earlier start no longer fits: start over without it.
                val formatError = LiveStreamFormats.isMalformedManifest(error) || isUnrecognizedFormat(error)
                val remembered = currentUrl
                if (remembered != null && formatError && hlsFallback?.dropRemembered(remembered, forcedMime) == true) {
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                        "Channel ${ch.name}: the format used before didn't play (${error.errorCodeName}); trying again"
                    )
                    forcedMime = stalkerMimeType
                    p.setMediaSource(buildMediaSource(remembered, ch.headers, isLive = true))
                    p.prepare()
                    p.playWhenReady = true
                    return
                }
                val alternate = hlsFallback?.afterFailure(LiveStreamFormats.isMalformedManifest(error), currentUrl)
                if (alternate != null) {
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                        "Channel ${ch.name}: trying another live format (${error.errorCodeName})"
                    )
                    currentUrl = alternate.url
                    forcedMime = alternate.mimeType ?: stalkerMimeType?.takeIf { alternate.url == ch.url }
                    p.setMediaSource(buildMediaSource(alternate.url, ch.headers, isLive = true))
                    p.prepare()
                    p.playWhenReady = true
                    return
                }
            }
            // "Container unsupported": the link didn't say what kind of stream it is and it was
            // read as a plain video file. Try it as HLS, then as DASH, before giving up.
            if (ch != null && p != null && isUnrecognizedFormat(error) && formatGuess < FORMAT_GUESSES.size) {
                forcedMime = FORMAT_GUESSES[formatGuess++]
                Log.w(TAG, "Unrecognized stream format for ${ch.name}; trying $forcedMime")
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                    (if (_state.value.catchupTitle != null) "Catch-up" else "Channel ${ch.name}") +
                        " failed (${error.errorCodeName}); trying it as ${forcedMime?.substringAfter('/')}"
                )
                val url = currentUrl ?: ch.url
                p.setMediaSource(buildMediaSource(url, ch.headers, isLive = _state.value.catchupTitle == null))
                p.prepare()
                p.playWhenReady = true
                return
            }
            // The TV's hardware video decoder failed on this channel: play it once more on
            // Android's software decoder before showing an error (a decoder taken away for a
            // moment just reconnects as usual).
            val failedMime = (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat?.sampleMimeType
                ?: p?.videoFormat?.sampleMimeType
            val transientDecoderFailure = error.errorCode in TRANSIENT_VIDEO_DECODER_ERRORS &&
                generateSequence(error.cause) { it.cause }.take(8).any {
                    it is android.media.MediaCodec.CodecException && (it.isTransient || it.isRecoverable)
                }
            if (ch != null && p != null && error.errorCode in VIDEO_DECODER_ERRORS &&
                decoderFallback.fallBack(ch.key, failedMime, transientDecoderFailure)
            ) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${ch.name}: video decoder failed (${error.errorCodeName}); trying the software decoder")
                val url = currentUrl ?: ch.url
                p.setMediaSource(buildMediaSource(url, ch.headers, isLive = _state.value.catchupTitle == null))
                p.prepare()
                p.playWhenReady = true
                return
            }
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && p != null) {
                p.seekToDefaultPosition()
                p.prepare()
                return
            }
            if (_state.value.catchupTitle != null) com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Catch-up failed on ${ch?.name} (${error.errorCodeName}); no other links left to try"
            )
            if (clipFailedAtEnd()) { finishClip(); return }
            scheduleReconnect(describe(error), error)
        }
    }

    /**
     * Catch-up from a whole-minute link: how far into the replay the point asked for is (up to
     * a minute). Skipped as soon as the replay has that much in; if it can't be (a stream with no
     * length, or one that only grows as it plays), the replay simply plays from the minute and
     * the seek bar already shows that time.
     */
    @Volatile private var leadSeekMs = 0L
    /** When to stop waiting for room to skip [leadSeekMs] (0: the replay hasn't answered yet). */
    @Volatile private var leadSeekUntil = 0L
    /** The first link built for the catch-up playing (see [onCatchupLinkWorked]). */
    @Volatile private var catchupPrimary: String? = null
    @Volatile private var catchupAskedAt = 0L
    @Volatile private var catchupLinkReported = false
    /** Called with the playlist id and the kind of catch-up link that played there. */
    var onCatchupLinkWorked: ((String, String) -> Unit)? = null

    /** Catch-up asked again in a row after freezing (see [checkStall]); back to 0 once it plays. */
    @Volatile private var catchupRestarts = 0
    /** A replay from the provider froze: ask for it again from where it stopped (true if done). */
    var onCatchupStalled: (() -> Boolean)? = null

    /**
     * Skips can go inside the replay now playing: one saved on this TV, an HLS replay, or the
     * live stream's rewind window. A TS replay straight from the provider can't: the player then
     * asks the provider for part of the file, which many providers don't handle (it froze).
     */
    fun catchupSeekInStream(): Boolean =
        replayLocal || archiveWallMapped || stalkerMimeType == StalkerMimeProbe.HLS || stalkerMimeType == StalkerMimeProbe.DASH || currentUrl?.substringBefore('?')?.contains("m3u8", ignoreCase = true) == true

    /**
     * Faster Catch-Up Skipping: how much of the replay is saved on this box so far (ms into what
     * was asked for), while it plays from there; null otherwise.
     */
    fun replaySavedMs(): Long? =
        if (replayLocal && savedRecordingId == null && replayCache.session != null) replayCache.savedMs else null

    /** Seek thumbnails: the list of pieces of the catch-up being saved on this box (null if none). */
    val replayPlaylistFile: java.io.File?
        get() = if (replayLocal && savedRecordingId == null) replayCache.session?.playUri?.path?.let { java.io.File(it) } else null

    /** Seek thumbnails: what the provider needs on each stream request (Stalker portals). */
    val thumbnailPolicy: StalkerMediaPolicy? get() = stalkerMediaPolicy

    /** Seek thumbnails: the replay is a streamed (HLS) link that plays straight from the provider. */
    fun catchupIsHls(): Boolean =
        !replayLocal && (stalkerMimeType == StalkerMimeProbe.HLS || currentUrl?.substringBefore('?')?.contains("m3u8", ignoreCase = true) == true)

    /** A TS catch-up link tried after another failed: saved while it plays (false if it can't be). */
    private fun saveFallback(ch: LiveChannel, url: String): Boolean =
        catchupCache && ch.drm == null && !url.substringBefore('?').contains("m3u8", ignoreCase = true) &&
            startReplayCache(ch, url)

    /** You skipped yourself: forget the automatic skip into the replay. */
    fun cancelCatchupLead() {
        leadSeekMs = 0L
    }

    private fun tryLeadSeek(p: ExoPlayer, w: androidx.media3.common.Timeline.Window) {
        val lead = leadSeekMs
        if (lead <= 0L) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (leadSeekUntil == 0L) leadSeekUntil = now + 6_000
        val dur = w.durationMs
        val room = w.isSeekable && dur != C.TIME_UNSET && (if (w.isDynamic) dur >= lead + 3_000 else dur > lead)
        if (room) {
            leadSeekMs = 0L
            p.seekTo(lead)
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: the provider started on the whole minute; skipped the first ${lead / 1000} s to the point asked for")
        } else if (!w.isDynamic || now > leadSeekUntil) {
            leadSeekMs = 0L
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: playing from the whole minute (${lead / 1000} s early; this replay can't skip yet)")
        }
    }

    /** A provider's HLS catch-up just failed and its TS link is being tried (playlist id). */
    @Volatile private var hlsCatchupFailedOn: String? = null
    /** Called with the playlist id (and the show) when that provider's catch-up works as TS but not HLS. */
    var onCatchupHlsUnsupported: ((String, String?) -> Unit)? = null
    /** Called with the playlist id when that provider's catch-up plays as HLS. */
    var onCatchupHlsWorks: ((String) -> Unit)? = null

    private var hlsFallback: LiveStreamFormats.HlsFallback? = null

    // ---- start-up guard: a channel that made the app close while it was starting isn't
    // started by itself again next time (it used to close the app again, over and over).

    private val startGuard by lazy { context.getSharedPreferences("livetv_start_guard", Context.MODE_PRIVATE) }

    /** The channel that was starting when the app last closed unexpectedly (read once, at start-up). */
    val crashedWhileStarting: String? by lazy {
        val key = startGuard.getString("starting", null)
        val at = startGuard.getLong("at", 0L)
        startGuard.edit().clear().apply()
        key?.takeIf { System.currentTimeMillis() - at < 6 * 60 * 60 * 1000L }
    }

    private fun markStarting(key: String) {
        crashedWhileStarting // read the last one before it's replaced
        startGuard.edit().putString("starting", key).putLong("at", System.currentTimeMillis()).apply()
    }

    private fun clearStarting() {
        if (startGuard.contains("starting")) startGuard.edit().remove("starting").remove("at").apply()
    }

    /** Format tried for a link that doesn't say what it is (after "container unsupported"). */
    @Volatile private var forcedMime: String? = null
    @Volatile private var formatGuess = 0

    private fun isUnrecognizedFormat(error: PlaybackException): Boolean = LiveStreamFormats.isUnrecognizedFormat(error)

    /** A link for the start-up report, with the username and password hidden. */
    private fun redact(url: String): String =
        if (currentChannel?.stalkerRef != null || url.startsWith("stalker:")) "[Stalker stream]" else url.replace(Regex("""(/(?:timeshift|live|movie|series)/)[^/]+/[^/]+/"""), "$1***/***/")
            .replace(Regex("""(username|password)=[^&]*"""), "$1=***")
            // Xtream links without "/live": http://host:port/user/pass/123.ts
            .replace(Regex("""^(https?://[^/]+)/(?!\*\*\*)[^/]+/[^/]+/(\d+(?:\.[A-Za-z0-9]+)?(?:\?.*)?)$"""), "$1/***/***/$2")

    /**
     * A live channel needs a backup. Returns true when Live TV switched to another copy.
     */
    var onLiveFailure: ((channelKey: String, canTry: (LiveChannel) -> Boolean) -> Boolean)? = null

    /** Playlist ids served by Dispatcharr (see [com.nuvio.tv.livetv.model.PlaylistSource.isDispatcharr]). */
    var dispatcharrSources: () -> Set<String> = { emptySet() }

    /**
     * The channel playing comes from Dispatcharr, which buffers before sending and moves to a
     * channel's next stream when a viewer reconnects: given longer to start before a reconnect.
     */
    private fun videoTrackAbsent(p: ExoPlayer): Boolean =
        p.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) && !p.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO)

    private fun slowStarter(): Boolean {
        val ch = currentChannel ?: return false
        return ch.sourceId in dispatcharrSources() ||
            com.nuvio.tv.livetv.model.PlaylistSource.isDispatcharrLink(currentUrl ?: ch.url)
    }

    /**
     * Sports: the next channel showing the same live game, when [failedKey] won't play or keeps
     * freezing. The resolver skips channels that have already been tried. Null when it isn't a live game's channel,
     * when none are left, or when "Switch to a backup channel" is off. Asked before [onLiveFailure].
     */
    var gameFailover: ((failedKey: String, canTry: (LiveChannel) -> Boolean) -> LiveChannel?)? = null
    /** Sports: a game's stream from an add-on failed: the same stream with a new link from its add-on, or null. */
    internal var renewGameStream: (suspend (LiveChannel) -> LiveChannel?)? = null
    /** Called after automatic playback has accepted a different channel. */
    internal var onBackupSwitched: ((LiveChannel) -> Unit)? = null
    private val triedBackups = HashSet<String>()
    private val triedBackupUrls = HashSet<String>()
    private var switchingToBackup = false
    /** When the channel playing froze recently (not counting it never starting). */
    private val recentStalls = ArrayDeque<Long>()

    private fun tryChannelBackup(ch: LiveChannel, why: String, allowStationBackup: Boolean = true): Boolean {
        if (switchingToBackup) return false
        val failed = sportsProbeChannel?.takeIf { it.key == ch.key }
        triedBackups += ChannelPlacement.baseKeyOf(ch.key)
        directBackupUrl(ch)?.let(triedBackupUrls::add)
        // Format fallback can replace an HLS URL with a TS URL while retaining the channel key.
        if (currentChannel?.key == ch.key && ch.stalkerRef == null) currentUrl?.let(triedBackupUrls::add)
        val pickedGame = com.nuvio.tv.livetv.sports.SportsLaunch.pickedGame(ch.key)
        val next = runCatching { gameFailover?.invoke(ch.key, ::canTryBackup) }.getOrNull()
        switchingToBackup = true
        try {
            val switched = if (next != null && canTryBackup(next)) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${ch.name} $why: switched to ${next.name} (${next.group}), same game")
                com.nuvio.tv.livetv.record.LiveTvNotice.show(context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_player_channel_switched, ch.name, next.name))
                play(next)
                true
            } else allowStationBackup && onLiveFailure?.invoke(ch.key, ::canTryBackup) == true
            // A channel with the same name stands in for the one you picked a game on.
            val now = currentChannel?.key
            if (switched && next == null && pickedGame != null && now != null) {
                com.nuvio.tv.livetv.sports.SportsLaunch.pickGame(pickedGame, now)
            }
            if (switched && failed != null) onBackupSwitched?.invoke(failed)
            return switched
        } finally {
            switchingToBackup = false
        }
    }

    private fun canTryBackup(channel: LiveChannel): Boolean =
        ChannelPlacement.baseKeyOf(channel.key) !in triedBackups && directBackupUrl(channel) !in triedBackupUrls

    // Stalker resolves a temporary address at tune time; multiple channels can share its placeholder.
    private fun directBackupUrl(channel: LiveChannel): String? = channel.url.takeIf {
        channel.stalkerRef == null && (it.startsWith("https://", true) || it.startsWith("http://", true))
    }
    /** Times the channel playing sat loading with nothing coming in. */
    private var neverStartedCount = 0
    private var stablePlaybackSince = 0L
    private val stablePlaybackRequiredMs = 30_000L

    private fun scheduleReconnect(reason: String, error: PlaybackException? = null) {
        val attempt = _state.value.reconnectAttempt + 1
        // Live channels that won't play: what failed and why, for the Start-Up Report (only
        // catch-up failures were written there, so "it won't play" reports had nothing to go on).
        if (_state.value.catchupTitle == null) {
            val detail = error?.takeIf { currentChannel?.stalkerRef == null }?.let { e ->
                generateSequence(e.cause) { it.cause }.take(4)
                    .map { c -> c.javaClass.simpleName + (c.message?.take(80)?.let { m -> ": $m" } ?: "") }
                    .joinToString(" ← ")
            }.orEmpty()
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Channel ${currentChannel?.name} failed (try $attempt): $reason" +
                    (error?.let { " (${it.errorCodeName})" } ?: "") +
                    (if (detail.isNotBlank()) " [$detail]" else "") +
                    (currentUrl?.let { " · ${redact(it)}" } ?: "")
            )
        }
        _state.value = _state.value.copy(error = reason, isBuffering = false, reconnectAttempt = attempt)
        if (_state.value.catchupTitle == null && attempt == 2) {
            currentChannel?.let { if (tryChannelBackup(it, "failed")) return }
        }
        if (!autoReconnect || attempt > MAX_RECONNECTS) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay((attempt * 2_000L).coerceAtMost(10_000L))
            awaitForeground()
            val ch = currentChannel ?: return@launch
            if (activeStalkerRef != null) {
                restartStalker(if (_state.value.catchupTitle != null) _player?.currentPosition ?: 0L else 0L)
                return@launch
            }
            // An add-on channel: the add-on is asked again, for its next link.
            activeAddonChannel?.takeIf { it.key == ch.key && _state.value.catchupTitle == null }?.let { original ->
                play(original, reconnectAttempt = attempt)
                return@launch
            }
            // A game's stream from a sports add-on: its link may have run out, so the add-on is
            // asked once for a new one before another channel takes over.
            if (attempt == 1 && _state.value.catchupTitle == null && _recordingPlayback.value == null && !replayLocal &&
                ch.sourceId == com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID
            ) {
                val fresh = kotlinx.coroutines.withTimeoutOrNull(RENEW_WAIT_MS) { renewGameStream?.invoke(ch) }
                awaitForeground()
                if (currentChannel?.key != ch.key) return@launch
                if (fresh != null && fresh.url != currentUrl) {
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${ch.name}: trying a new link from its add-on")
                    stopShift()
                    playResolved(fresh, reconnectAttempt = attempt)
                    return@launch
                }
            }
            val url = currentUrl ?: return@launch
            val p = _player ?: return@launch
            val resumeAt = ownReplayResumeAt(p)
            // The previous error is useful during the backoff. Once the retry starts, its own
            // buffering must be subject to the same stall timeout as the first attempt.
            startStallWatch()
            _state.value = _state.value.copy(error = null, isBuffering = true)
            p.setMediaSource(buildMediaSource(url, ch.headers, isLive = _state.value.catchupTitle == null))
            p.prepare()
            if (resumeAt > 0) p.seekTo(resumeAt)
            p.playWhenReady = true
        }
    }

    private fun buildMediaSource(url: String, headers: Map<String, String>, isLive: Boolean): androidx.media3.exoplayer.source.MediaSource {
        adaptiveBuffer.sourceChanged()
        val trackDirect = com.nuvio.tv.BuildConfig.FAST_TS_REWIND && isLive && !replayLocal &&
            savedRecordingId == null && savedRecordingPlaylist == null && _recordingPlayback.value == null &&
            timeshift.session == null && currentChannel?.let { fastTsCandidate(it, url, forcedMime ?: stalkerMimeType) } == true
        if (!trackDirect) retireDirectResponse()
        // A YouTube highlight from Sports: its picture and sound are two files, played together
        // the way trailers are (read in pieces, as YouTube slows down whole-file downloads).
        if (currentChannel?.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) {
            com.nuvio.tv.livetv.sports.SportsVideos.soundFor(url)?.let { sound ->
                val factory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(com.nuvio.tv.data.trailer.YoutubeChunkedDataSourceFactory())
                return androidx.media3.exoplayer.source.MergingMediaSource(
                    factory.createMediaSource(MediaItem.fromUri(url)),
                    factory.createMediaSource(MediaItem.fromUri(sound))
                )
            }
        }
        return com.nuvio.tv.livetv.multiview.LiveTvMediaSourceBuilder(
            drm = currentChannel?.drm,
            mediaId = tuneMediaId,
            trackProgressiveHttp = if (trackDirect) { factory ->
                (directResponse ?: DirectTsHandoff(scope).also { directResponse = it }).wrap(factory)
            } else null,
            forcedMime = forcedMime,
            bufferSize = bufferSize,
            stalkerPolicy = stalkerMediaPolicy,
            continuousTs = isLive && !replayLocal && savedRecordingId == null && savedRecordingPlaylist == null &&
                _recordingPlayback.value == null && _shiftStartedAt.value == null && timeshift.session == null &&
                currentChannel?.let { channel ->
                    channel.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID &&
                        channel.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID
                } == true,
            mediaMetadata = nowPlayingMetadata(),
            detectPlaylistAnswer = isLive && stalkerMediaPolicy == null && hlsFallback?.mayBePlaylist(url) == true,
        ).build(url, headers, isLive).let(::withAudioSync)
    }

    // ---------------------------------------------------------------- now playing (MediaSession)

    /**
     * Tells Android which channel is playing (name, group, logo), like Nuvio's own player does
     * for films and series: Google TV passes it on to Google Home / Cast and other media
     * controls. Lives and dies with the player.
     */
    private var mediaSession: androidx.media3.session.MediaSession? = null

    private fun nowPlayingMetadata(): androidx.media3.common.MediaMetadata? {
        val channel = currentChannel ?: return null
        val logo = channel.logo?.takeIf { it.isNotBlank() }?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
        return androidx.media3.common.MediaMetadata.Builder()
            .setTitle(channel.name)
            .setDisplayTitle(channel.name)
            .setStation(channel.name)
            .setArtist(channel.group.takeIf { it.isNotBlank() })
            .setArtworkUri(logo)
            .setMediaType(androidx.media3.common.MediaMetadata.MEDIA_TYPE_TV_CHANNEL)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .build()
    }

    private fun installMediaSession(player: ExoPlayer) {
        releaseMediaSession()
        if (!player.canAdvertiseSession()) return
        mediaSession = runCatching {
            androidx.media3.session.MediaSession.Builder(context, com.nuvio.tv.ui.screens.player.SafeMediaSessionPlayer(player))
                // Nuvio's own player has the default session; ids must differ within the app.
                .setId("nuvio-livetv")
                .build()
        }.onFailure { Log.w(TAG, "Live TV media session not created", it) }.getOrNull()
    }

    private fun releaseMediaSession() {
        runCatching { mediaSession?.release() }
        mediaSession = null
    }

    private fun isAdaptiveRemoteLiveSource(): Boolean {
        val p = _player ?: return false
        val channel = currentChannel ?: return false
        if (_state.value.catchupTitle != null || savedRecordingId != null || savedRecordingPlaylist != null ||
            _recordingPlayback.value != null || _shiftStartedAt.value != null || timeshift.session != null ||
            replayLocal || alwaysBuffer || p.mediaItemCount != 1 || currentWindowIsPlaceholder(p)) return false
        if (channel.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID ||
            // Addons may reuse a live game's key for its replay. Remembering live playback
            // is not enough: ambiguous links and static replays keep their normal rate.
            (channel.sourceId == com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID &&
                (!sawLive || !p.isCurrentMediaItemLive))) return false
        val scheme = p.currentMediaItem?.localConfiguration?.uri?.scheme
        return scheme.equals("http", true) || scheme.equals("https", true)
    }

    /**
     * Where a replay with its own timeline (an addon replay, a highlight) had got to, so reloading
     * it after a freeze or an error carries on there instead of starting over. Unset otherwise.
     */
    private fun ownReplayResumeAt(p: ExoPlayer): Long =
        if (_ownTimeline.value && !p.isCurrentMediaItemDynamic) p.currentPosition.coerceAtLeast(0L) else C_TIME_UNSET

    /**
     * Lets go of the player (and its hold on the audio output) right away. Called when Nuvio's
     * own player opens, so the two never hold the audio at the same time.
     */
    fun releaseNow() {
        // A provider tune can still be resolving before it creates an ExoPlayer.
        if (_player != null || currentChannel != null || pendingProviderTune?.isActive == true) release()
    }

    private fun release() {
        retireDirectResponse()
        pendingProviderTune?.cancel()
        pendingProviderTune = null
        tuneReport.clear()
        tuneMediaId = null
        adaptiveBuffer.release()
        setPaneBudget(0)
        stalkerMediaPolicy?.retire()
        stalkerMediaPolicy = null
        stalkerMimeType = null
        stalkerResolveJob?.cancel()
        stalkerGeneration++
        activeStalkerRef = null
        activeAddonChannel = null
        backgroundJob?.cancel()
        backgroundJob = null
        resumeAfterBackground = null
        clearStarting()
        stopReplayCache()
        stopShift()
        reconnectJob?.cancel()
        stallJob?.cancel()
        stallJob = null
        _player?.removeListener(listener)
        releaseMediaSession()
        _player?.release()
        _player = null
        guidePreview = null
        currentChannel = null
        hlsFallback = null
        LiveWatching.sourceId = null
        currentUrl = null
        _ownTimeline.value = false
        _state.value = LivePlaybackState()
    }

    init {
        // This controller is application-scoped. Reopen active playback after a scope change
        // so a DefaultHttpDataSource opened before protection was enabled cannot keep reading.
        com.nuvio.vpn.android.VpnPlaybackProtection.observeSettings {
            scope.launch {
                val channel = currentChannel ?: return@launch
                val url = currentUrl ?: return@launch
                val active = _player ?: return@launch
                // A recording from Recordings is on this box (or the recordings server): reopen it the same way.
                if (savedRecordingId != null) {
                    val wasPlaying = active.playWhenReady
                    reloadSavedRecording(active.currentPosition.coerceAtLeast(0L))
                    active.playWhenReady = wasPlaying
                    return@launch
                }
                val resume = active.playWhenReady
                val position = active.currentPosition
                val live = _state.value.catchupTitle == null
                stopReplayCache()
                stopShift()
                retireDirectResponse()
                active.stop()
                val generation = stalkerGeneration
                timeshift.pendingLiveRelease()?.join()
                directRelease?.join()
                if (stalkerGeneration != generation || _player !== active || appInBackground) return@launch
                if (activeStalkerRef != null) { restartStalker(if (live) 0L else position); return@launch }
                active.setMediaSource(buildMediaSource(url, channel.headers, live))
                active.prepare()
                if (!live && position > 0) active.seekTo(position)
                active.playWhenReady = resume
            }
        }
    }

    companion object {
        /** Rewind Anytime starts with this much published TS media, matching its live offset. */
        private const val LOCAL_LIVE_OFFSET_MS = 8_000L
        private const val HISTORY_RESUME_LEAD_MS = 3_000L
        /** A sports addon stream needs at least this much timeline to pause and skip in it by itself. */
        private const val OWN_MIN_MS = 60_000L
        /** Modern Interface only: the shortest highlight (a YouTube Short) that gets its own timeline. */
        private const val OWN_SHORT_MIN_MS = 1_000L
        /** A live sports addon stream with at least this much rewind window is paused and skipped in by itself. */
        private const val OWN_LIVE_WINDOW_MS = 5 * 60_000L
        /** This much further behind live than it normally plays counts as "behind live" in a sports addon game. */
        private const val OWN_BEHIND_MS = 8_000L
        private const val MAX_RECONNECTS = 8
        /** How long a sports add-on gets to give a new link. */
        private const val RENEW_WAIT_MS = 5_000L
        /** How often the sleep timer looks at the clock. */
        private const val SLEEP_CHECK_MS = 15_000L
        /** Media3 keeps its network and read errors in the 2000s. */
        private val IO_ERRORS = 2000..2999
        /** A recording from Recordings: reloads after an error or a freeze before saying it stopped. */
        private const val MAX_RECORDING_RELOADS = 3
        /** A recording from Recordings with no progress for this long while it should play = frozen. */
        private const val RECORDING_STALL_MS = 10_000L
        /** No progress for this long while it should be playing = stalled. */
        private const val STALL_MS = 15_000L
        /** How far a replay's own clock may be from the time asked for before it counts as a different show. */
        private const val WRONG_SHOW_SLACK_MS = 10 * 60_000L
        /** Two freezes within this long: the live feed counts as failing. */
        private const val FREEZE_WINDOW_MS = 3 * 60_000L
        private val FORMAT_GUESSES = LiveStreamFormats.FORMAT_GUESSES
        /** Hardware decoder failures worth one try on a software decoder (not "taken away"). */
        private val VIDEO_DECODER_ERRORS = setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        )
        private val TRANSIENT_VIDEO_DECODER_ERRORS = setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        )
        /** No picture this long after the video moved to a new screen = stuck. */
        private const val FRAME_TIMEOUT_MS = 2_500L
        /** Still loading this long after the video moved to a new screen = stuck. */
        private const val LOADING_AFTER_MOVE_MS = 7_000L
        /** After the first picture on a new screen: wait this long, then check it keeps moving. */
        private const val MOTION_SETTLE_MS = 1_500L
        private const val MOTION_INTERVAL_MS = 1_000L
        private const val MOTION_CHECKS = 7
        /** Still for this many checks in a row (about three seconds) = frozen. */
        private const val MOTION_STILL_CHECKS = 3
        /** Extra wait for a first picture on Dispatcharr 4K/HDR channels after the video moved. */
        private const val BIG_PICTURE_EXTRA_MS = 3_000L
        /** Extra time to start for a Dispatcharr channel that's still coming in (on top of [STALL_MS]). */
        private const val SLOW_START_EXTRA_MS = 15_000L
        private const val C_TIME_UNSET = Long.MIN_VALUE + 1
        private const val TAG = "LiveTvPlayback"
    }
}

/**
 * The playlist Live TV's player is streaming from right now (null when nothing is playing). A
 * recording that drops checks this: many accounts allow one connection at a time, and watching
 * another channel from the same provider is the usual reason a recording gets cut off.
 */
object LiveWatching {
    /** Also tells the app a channel is on (Nuvio's idle slideshow stays away while one is). */
    val active = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    var sourceId: String?
        get() = active.value
        set(value) { active.value = value }
}
