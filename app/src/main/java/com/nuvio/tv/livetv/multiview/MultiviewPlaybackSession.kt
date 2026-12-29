package com.nuvio.tv.livetv.multiview

import com.nuvio.tv.livetv.player.PlaylistAnswered
import com.nuvio.tv.livetv.inAppLanguage
import android.os.SystemClock
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.player.LiveStreamFormats
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.stalker.StalkerGateway
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import com.nuvio.vpn.android.VpnPlaybackProtection
import com.nuvio.vpn.android.VpnPlaybackDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Pane presentation contains stable identity and display text, never stream URLs or DRM keys. */
data class MultiviewPaneState(
    val id: Int,
    val channelKey: String? = null,
    val channelName: String? = null,
    val player: Player? = null,
    val isBuffering: Boolean = false,
    val isPlaying: Boolean = false,
    val error: String? = null,
    /** Reconnecting after a drop: the last picture stays up, with only a quiet mark if it takes a while. */
    val isReconnecting: Boolean = false,
    /** A protected (DRM) channel: its picture can only be shown through the TV's video window. */
    val isProtected: Boolean = false,
    /**
     * The picture plays in one of the TV's own video windows (only on boxes known to show several
     * of them, and for protected channels). Otherwise it is drawn with the rest of the screen.
     */
    val inVideoWindow: Boolean = false,
    /** The stream carries HDR; an HDR pane taken full screen uses a video window (see UiPolicy). */
    val isHdr: Boolean = false,
    /**
     * This HDR pane may play in a video window in the grid too: the one trial pane on a box
     * that has not been tried, or a pane on a box that passed its trial. False for every other
     * pane, so normal channels and boxes that failed never change.
     */
    val gridWindow: Boolean = false,
)

data class MultiviewState(
    val layout: MultiviewLayout = MultiviewLayout.TWO,
    val focusedPane: Int = 0,
    val panes: List<MultiviewPaneState> = List(layout.paneCount) { MultiviewPaneState(it) },
    val isForeground: Boolean = false,
    val hasAudioFocus: Boolean = false,
)

/**
 * Screen-owned live playback. An existing live channel can join the session without tuning.
 * Call onForeground/onBackground with the screen lifecycle and release on exit.
 * A background session retains channel choices only, so returning starts fresh at the live edge.
 */
@OptIn(UnstableApi::class)
@MainThread
class MultiviewPlaybackSession(
    context: Context,
    private val live: LiveTvPlaybackController,
    initialLayout: MultiviewLayout = MultiviewLayout.TWO,
    private val mayPlayChannel: (LiveChannel) -> Boolean = { true },
    /** The Live TV "Auto-reconnect" setting: a pane whose stream drops reconnects on its own. */
    autoReconnect: () -> Boolean = { true },
    /**
     * Another channel for a pane whose stream keeps failing: a copy of the same channel from
     * another playlist, or another stream of the same game. [tried] holds keys already tried.
     */
    private val findBackup: (paneId: Int, failed: LiveChannel, tried: Set<String>) -> LiveChannel? = { _, _, _ -> null },
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var released = false
    private val _state = MutableStateFlow(MultiviewState(layout = initialLayout))
    val state: StateFlow<MultiviewState> = _state.asStateFlow()

    /** Backups switched to on their own: they load quietly (no "Loading…") over the last picture. */
    private val quietUntilPlaying = HashSet<String>()

    /** Channel key -> the channels already tried before switching to it (a run of backups). */
    private val backupTried = HashMap<String, Set<String>>()
    private val playbackDiagnostics = MultiviewPlaybackDiagnostics(LiveTvLoadReport::add)

    /**
     * How this box did when an HDR pane tried a video window in the grid: true passed, false
     * failed, null not tried yet (remembered between visits; see MultiviewHdrWindowMemory).
     */
    private var hdrVerdict: Boolean? = MultiviewHdrWindowMemory.verdict(appContext)

    // The one pane on trial right now, and the frames it had shown when the trial started.
    private var trialPaneId: Int? = null
    private var trialCounters: androidx.media3.exoplayer.DecoderCounters? = null
    private var trialStartShown = 0
    private var trialStartSkipped = 0
    private var trialLastShown = 0
    private var trialLastSkipped = 0
    private var trialPlayedMs = 0L
    private var trialTickPosted = false
    private val trialTick = object : Runnable {
        override fun run() {
            trialTickPosted = false
            if (released) return
            checkTrial()
            if (trialPaneId != null && !trialTickPosted) {
                trialTickPosted = true
                mainHandler.postDelayed(this, TRIAL_TICK_MS)
            }
        }
    }

    private var opening: LivePane? = null

    // Pin the existing player across route disposal. The normal allowed-channel checks must
    // still succeed before it is visible or audible. Never hold an unclaimed stream indefinitely.
    internal fun offerLivePlayer(key: String?) = onMain {
        if (key != null && live.canShareLivePlayer(key)) {
            opening = LivePane(live, live.attach(), ::publishState)
            mainHandler.postDelayed({ discardOpening() }, 2_500L)
        } else live.releaseNow()
    }

    private fun discardOpening() {
        opening?.release()
        opening = null
    }

    private val core = MultiviewSessionCore(
        initialLayout = initialLayout,
        totalBufferBytes = MultiviewBufferBudget.totalBytes(MemoryBudget.heapMb),
        audioFocus = AndroidMultiviewAudioFocus(appContext),
        createPlayer = { _, bufferBytes, changed ->
            AndroidMultiviewPanePlayer(appContext, live, bufferBytes, changed, autoReconnect, ::switchToBackup, playbackDiagnostics)
        },
        reusePlayer = { id, channel ->
            val candidate = opening
            if (id != 0 || candidate == null) null
            else if (candidate.matches(channel)) {
                opening = null
                candidate
            } else {
                discardOpening()
                null
            }
        },
        onChanged = ::publishState,
        mayPlayChannel = mayPlayChannel,
        onSetupFailed = ::reportSetupFailure,
        setupErrorText = { appContext.inAppLanguage().getString(R.string.iptv_multiview_couldnt_start) },
    )

    /**
     * A pane that failed before its stream started used to show "Stream unavailable" with nothing
     * in the report. Says what failed and where; only our own messages are written out, never a
     * provider's, and the link is masked.
     */
    private fun reportSetupFailure(paneId: Int, channel: LiveChannel, failure: Exception) {
        fun name(t: Throwable) = t.javaClass.simpleName.ifEmpty { t.javaClass.name }
        val ours = failure is IllegalArgumentException || failure is IllegalStateException
        val where = failure.stackTrace.take(3).joinToString(" < ") {
            "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}"
        }
        val cause = failure.cause?.takeIf { it !== failure }?.let { ", caused by ${name(it)}" }.orEmpty()
        LiveTvLoadReport.add(
            "Multiview: ${channel.name} couldn't start in P${paneId + 1} (${name(failure)}" +
                (if (ours) failure.message?.let { ": $it" }.orEmpty() else "") + cause + ")" +
                (if (where.isNotEmpty()) " at $where" else "") +
                (if (channel.stalkerRef == null) " · ${LiveStreamFormats.redact(channel.url)}" else "")
        )
    }

    // Closing this subscription matters: sessions are short lived, unlike the single player.
    private val vpnSubscription = VpnPlaybackProtection.observeSettings {
        mainHandler.post { if (!released) { discardOpening(); core.restartPlayers() } }
    }

    // The VPN stopped carrying traffic and works again: panes that stalled or gave up start over.
    private val vpnRecovery = VpnPlaybackProtection.observeConnectionRecovered {
        if (released) return@observeConnectionRecovered
        LiveTvLoadReport.add("Multiview: the VPN works again; restarting panes that stopped")
        core.restartStoppedPanes()
    }

    // How hot the box is, while Multiview is open: a box that heats up slows its chip down.
    private val heatWatch = MultiviewBoxHeat.watch(appContext)

    fun setLayout(layout: MultiviewLayout) = onMain { core.setLayout(layout) }
    fun assignChannel(paneId: Int, channel: LiveChannel) = onMain { core.assignChannel(paneId, channel) }
    fun clearPane(paneId: Int) = onMain { core.clearPane(paneId) }
    fun makePrimary(paneId: Int): Boolean {
        checkMainThread()
        return core.makePrimary(paneId)
    }
    fun removePane(paneId: Int) = onMain { core.removePane(paneId) }
    fun focusPane(paneId: Int) = onMain { core.focusPane(paneId) }
    fun retryPane(paneId: Int) = onMain { core.retryPane(paneId) }
    fun validateAllowedChannels(allowed: List<LiveChannel>) = onMain { core.validateAllowedChannels(allowed) }
    fun onForeground() = onMain { core.onForeground() }
    fun onBackground() = onMain { discardOpening(); core.onBackground() }

    internal fun returnPane(): Int? = core.returnPane()

    /** Relinquish audio focus and close the other streams before returning the selected one. */
    internal fun finish(id: Int?) {
        checkMainThread()
        val channel = id?.let(core::channelAt)
        val selected = id?.let(core::takeForSingle) as? VideoPane
        release()
        if (selected != null && (channel == null || !selected.continueSingle(live, channel))) selected.release()
    }

    /** Called by a pane whose stream keeps failing: play a backup there; false when there is none. */
    private fun switchToBackup(player: MultiviewPanePlayer, failed: LiveChannel): Boolean {
        if (released) return false
        val paneId = (0 until core.layout.paneCount).firstOrNull { core.playerAt(it) === player } ?: return false
        val tried = HashSet(backupTried[failed.key].orEmpty()).apply { add(failed.key) }
        var pick: LiveChannel? = null
        repeat(8) {
            if (pick != null) return@repeat
            val next = runCatching { findBackup(paneId, failed, tried) }.getOrNull() ?: return@repeat
            if (next.key in tried) return@repeat
            if (mayPlayChannel(next)) pick = next else tried += next.key
        }
        val backup = pick ?: return false
        backupTried[backup.key] = tried
        quietUntilPlaying += backup.key
        LiveTvLoadReport.add("Multiview: ${failed.name} won't play: switched P${paneId + 1} to ${backup.name} (${backup.group})")
        // Not from inside the failing player's own callback: it is released by the switch.
        mainHandler.post {
            if (released) return@post
            val currentPane = (0 until core.layout.paneCount).firstOrNull { core.playerAt(it) === player } ?: return@post
            if (core.channelAt(currentPane)?.key == failed.key) core.assignChannel(currentPane, backup)
        }
        return true
    }

    fun release() {
        checkMainThread()
        if (released) return
        released = true
        vpnSubscription.close()
        vpnRecovery.close()
        heatWatch.close()
        mainHandler.removeCallbacksAndMessages(null)
        discardOpening()
        core.release()
    }

    private inline fun onMain(action: () -> Unit) {
        checkMainThread()
        if (!released) action()
    }

    private fun checkMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "Multiview playback requires the main thread" }
    }

    private fun publishState() {
        // Which panes could try a video window in the grid: HDR, not already in one, playing
        // without an error, on a box not known to have too few windows. The session picks who
        // actually gets one (one trial at a time, at most two on a proven box), so panes never
        // each guess on their own.
        val eligible = (0 until core.layout.paneCount).filter { id ->
            val channel = core.channelAt(id)
            val playback = core.playbackAt(id)
            channel != null && playback.isHdr && playback.error == null &&
                !MultiviewVideoWindows.inVideoWindow(channel.drm != null) &&
                !MultiviewVideoWindows.fewVideoWindows
        }
        val gridWindows = multiviewHdrGridWindows(
            eligible, proven = hdrVerdict == true, failed = hdrVerdict == false,
        )
        // On a box that has not been tried, the one grid window is the trial pane. If it stops
        // being eligible (channel changed, error), the trial is called off with no verdict.
        val trial = if (hdrVerdict == null) gridWindows.firstOrNull() else null
        if (trial != trialPaneId) {
            trialPaneId = trial
            trialCounters = null
            trialPlayedMs = 0L
            if (trial != null) {
                core.channelAt(trial)?.let { ch ->
                    LiveTvLoadReport.add(
                        "Multiview: trying the TV's video window for ${ch.name} (HDR) in the grid; " +
                            "if the picture goes black or choppy it will switch back on its own"
                    )
                }
                if (!trialTickPosted) {
                    trialTickPosted = true
                    mainHandler.postDelayed(trialTick, TRIAL_TICK_MS)
                }
            }
        }
        _state.value = MultiviewState(
            layout = core.layout,
            focusedPane = core.focusedPane,
            isForeground = core.isForeground,
            hasAudioFocus = core.hasAudioFocus,
            panes = List(core.layout.paneCount) { id ->
                val channel = core.channelAt(id)
                var playback = core.playbackAt(id)
                if (channel != null && channel.key in quietUntilPlaying) {
                    if (playback.isPlaying || playback.error != null) quietUntilPlaying -= channel.key
                    else if (playback.isBuffering) playback = playback.copy(isBuffering = false, isReconnecting = true)
                }
                MultiviewPaneState(
                    id = id,
                    channelKey = channel?.key,
                    channelName = channel?.name,
                    player = (core.playerAt(id) as? VideoPane)?.player,
                    isBuffering = playback.isBuffering,
                    isPlaying = playback.isPlaying,
                    error = playback.error,
                    isReconnecting = playback.isReconnecting,
                    isProtected = channel?.drm != null,
                    inVideoWindow = MultiviewVideoWindows.inVideoWindow(channel?.drm != null),
                    isHdr = playback.isHdr,
                    gridWindow = id in gridWindows,
                )
            },
        )
    }

    /**
     * Watches the trial pane once a second while it plays. Only playing time counts, so a pane
     * still loading (or put away behind a full-screen one) is not judged. A verdict is
     * remembered for this box either way, so the trial happens once, not every visit.
     */
    private fun checkTrial() {
        val paneId = trialPaneId ?: return
        val playback = core.playbackAt(paneId)
        if (!playback.isPlaying || playback.error != null) return
        val player = (core.playerAt(paneId) as? VideoPane)?.player ?: return
        val counters = player.videoDecoderCounters ?: return
        counters.ensureUpdated()
        if (counters !== trialCounters) {
            // First look (or the decoder was remade): start counting from here.
            trialCounters = counters
            trialStartShown = counters.renderedOutputBufferCount
            trialStartSkipped = counters.droppedBufferCount
            trialLastShown = trialStartShown
            trialLastSkipped = trialStartSkipped
            trialPlayedMs = 0L
            return
        }
        // A second with no frames made at all (buffering, or put away behind a full-screen
        // pane) is not playing time and does not count against the trial.
        if (counters.renderedOutputBufferCount == trialLastShown &&
            counters.droppedBufferCount == trialLastSkipped
        ) return
        trialLastShown = counters.renderedOutputBufferCount
        trialLastSkipped = counters.droppedBufferCount
        trialPlayedMs += TRIAL_TICK_MS
        val shown = (counters.renderedOutputBufferCount - trialStartShown).coerceAtLeast(0)
        val skipped = (counters.droppedBufferCount - trialStartSkipped).coerceAtLeast(0)
        val streamRate = player.videoFormat?.frameRate?.takeIf { it > 0f }
        when (multiviewTrialVerdict(shown, skipped, trialPlayedMs, streamRate)) {
            MultiviewTrialVerdict.KEEP_WATCHING -> Unit
            MultiviewTrialVerdict.PASSED -> finishTrial(paneId, passed = true, shown = shown)
            MultiviewTrialVerdict.FAILED_BLACK -> finishTrial(paneId, passed = false, shown = shown, black = true)
            MultiviewTrialVerdict.FAILED_CHOPPY -> finishTrial(paneId, passed = false, shown = shown, black = false)
        }
    }

    /** Ends the trial: remembers the verdict for this box and republishes, which moves the pane. */
    private fun finishTrial(paneId: Int, passed: Boolean, shown: Int, black: Boolean = false) {
        val name = core.channelAt(paneId)?.name ?: "the HDR channel"
        hdrVerdict = passed
        trialPaneId = null
        trialCounters = null
        if (passed) {
            MultiviewHdrWindowMemory.rememberPassed(appContext)
            LiveTvLoadReport.add(
                "Multiview: $name (HDR) plays smoothly in the TV's video window; " +
                    "this box will use video windows for HDR panes in the grid"
            )
        } else {
            MultiviewHdrWindowMemory.rememberFailed(appContext)
            val perSecond = if (trialPlayedMs > 0L) Math.round(shown * 1000f / trialPlayedMs) else 0
            LiveTvLoadReport.add(
                if (black) {
                    "Multiview: $name (HDR) showed no picture in the TV's video window; " +
                        "switched back to drawing with the screen and remembered for this box"
                } else {
                    "Multiview: $name (HDR) was choppy in the TV's video window " +
                        "(showed $perSecond frames a second); switched back to drawing with the " +
                        "screen and remembered for this box"
                }
            )
        }
        publishState()
    }
}

/** How many Multiview panes currently have a video decoder (for the report's decoder lines). */
@OptIn(UnstableApi::class)
/** A pane checks how many frames it showed every few seconds and reports on a minute of playing. */
private const val SMOOTHNESS_SAMPLE_MS = 10_000L
private const val SMOOTHNESS_REPORT_MS = 60_000L

/** How often the HDR grid trial looks at the trial pane's frames (only while a trial runs). */
private const val TRIAL_TICK_MS = 1_000L

private fun decodersOpen(): Int = MultiviewDecoderReport.openPlayers.count { it.videoDecoderCounters != null }

// Single-player continuity across Multi-view contributed by ghbarker (2026) for Nuvio + IPTV.
private interface VideoPane : MultiviewPanePlayer {
    val player: ExoPlayer
    fun continueSingle(live: LiveTvPlaybackController, selected: LiveChannel): Boolean
}

private fun Player.canContinue() = playerError == null &&
    (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING)

// The single player still owns its original source, including any rolling rewind buffer.
// Only the presentation and the authority to grant audio move to the grid.
@OptIn(UnstableApi::class)
private class LivePane(
    private val owner: LiveTvPlaybackController,
    override val player: ExoPlayer,
    private val changed: () -> Unit,
) : VideoPane, Player.Listener {
    private val originalTracks = player.trackSelectionParameters
    private val originalVolume = player.volume
    private var audible: Boolean? = null

    init {
        player.volume = 0f
        owner.setPaneBudget(MultiviewBufferBudget.bytesPerPane(MultiviewBufferBudget.totalBytes(MemoryBudget.heapMb)))
        player.setAudioAttributes(player.audioAttributes, false)
        player.addListener(this)
    }

    fun matches(channel: LiveChannel) = owner.player === player && owner.canShareLivePlayer(channel.key, channel)

    override val playback get() = MultiviewPanePlayback(
        isBuffering = player.playbackState == Player.STATE_BUFFERING,
        isPlaying = player.isPlaying,
        error = owner.state.value.error,
        isHdr = MultiviewDecoderReport.isHdr(player.videoFormat),
    )

    override fun onEvents(player: Player, events: Player.Events) = changed()
    override fun prepare(channel: LiveChannel) = error("Live stream is already prepared")
    override fun setPlaying(playing: Boolean) { player.playWhenReady = playing }
    override fun setAudible(audible: Boolean) {
        if (this.audible == audible) return
        this.audible = audible
        player.volume = 0f
        player.trackSelectionParameters = originalTracks.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !audible)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .setMaxVideoSize(if (audible) 1280 else 960, if (audible) 720 else 540)
            .build()
        if (audible) player.volume = originalVolume
    }

    override fun continueSingle(live: LiveTvPlaybackController, selected: LiveChannel): Boolean {
        if (live !== owner || live.player !== player || !owner.resumeSharedChannel(selected)) return false
        player.removeListener(this)
        player.trackSelectionParameters = originalTracks
        player.setAudioAttributes(player.audioAttributes, true)
        player.volume = originalVolume
        player.play()
        owner.detach()
        return true
    }

    override fun release() {
        player.removeListener(this)
        if (owner.player === player) owner.releaseNow()
        owner.detach()
    }
}

@OptIn(UnstableApi::class)
private class AndroidMultiviewPanePlayer(
    context: Context,
    private val live: LiveTvPlaybackController,
    bufferBytes: Int,
    private val onChanged: () -> Unit,
    private val autoReconnect: () -> Boolean,
    private val switchToBackup: (MultiviewPanePlayer, LiveChannel) -> Boolean,
    private val diagnostics: MultiviewPlaybackDiagnostics,
) : VideoPane {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var resolveJob: Job? = null
    private var generation = 0L
    private var resolving = false
    private var mediaPolicy: com.nuvio.tv.livetv.stalker.StalkerMediaPolicy? = null
    private var released = false
    private var error: String? = null
    /** Whether the current stream carries HDR, once its format is known. */
    private var isHdr = false
    /** The channel this pane is showing, kept so a dropped stream can be reconnected. */
    private var channel: LiveChannel? = null
    private var wantPlaying = false
    private var reconnectJob: Job? = null
    private var reconnectAttempt = 0
    /** When the stream last started playing; a stream that keeps going a while earns fresh tries. */
    private var playingSince = 0L
    private var reconnecting = false
    /** The link and format this pane is trying (they change when the full-screen player's fallbacks apply). */
    private var streamUrl: String? = null
    private var streamMime: String? = null
    private var hlsFallback: LiveStreamFormats.HlsFallback? = null
    private var formatGuess = 0
    private var diagnosticUrl: String? = null
    private var diagnosticReader: MultiviewPlaybackDiagnostics.Reader? = null
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!released) {
                diagnosticReader?.stateChanged(player.playbackState, player.playWhenReady, player.isPlaying)
                onChanged()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (released) return
            if (isPlaying) {
                hlsFallback?.started(streamUrl, streamMime)
                playingSince = SystemClock.elapsedRealtime()
                if (reconnecting) { reconnecting = false; onChanged() }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (released) return
            diagnosticReader?.failed(error.errorCode)
            val message = MultiviewPlaybackErrors.describe(error, appContext)
            // A failed pane must not retain an adaptive manifest refresh or provider connection.
            player.stop()
            player.clearMediaItems()
            if (tryOtherFormat(error)) return
            if (MultiviewPlaybackErrors.isRetryable(error) && scheduleReconnect(error.errorCodeName)) return
            fail(message, error.errorCodeName)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!released && playbackState == Player.STATE_ENDED) {
                // A live stream never really ends: the provider closed the connection (a network
                // blip, or its connection limit). Reconnect like the main player does.
                player.stop()
                player.clearMediaItems()
                if (scheduleReconnect("stream ended")) return
                fail(appContext.inAppLanguage().getString(R.string.iptv_multiview_stream_lost))
            }
        }
    }

    /**
     * The full-screen player's format fallbacks: a link that doesn't say what it is is tried as
     * HLS, then DASH; an HLS playlist that can't be read moves to the provider's TS link, then is
     * read as plain TS. True when another try was started.
     */
    private fun tryOtherFormat(error: PlaybackException): Boolean {
        val ch = channel ?: return false
        if (ch.stalkerRef != null || com.nuvio.tv.livetv.data.AddonChannels.isRef(ch.url)) return false
        val url = streamUrl ?: ch.url
        val formatError = LiveStreamFormats.isMalformedManifest(error) || LiveStreamFormats.isUnrecognizedFormat(error)
        // A ".ts" link that answered with a playlist: no need to guess.
        val playlist = PlaylistAnswered.causes(error) && hlsFallback?.takePlaylistAnswer(url) == true
        val forgotten = !playlist && formatError && hlsFallback?.dropRemembered(url, streamMime) == true
        val alternate = if (playlist || forgotten) null
            else hlsFallback?.afterFailure(LiveStreamFormats.isMalformedManifest(error), url)
        if (playlist) {
            streamMime = MimeTypes.APPLICATION_M3U8
            LiveTvLoadReport.add("Multiview: ${ch.name}: the link answered with a playlist; reading it as HLS")
        } else if (forgotten) {
            streamMime = null
        } else if (alternate != null) {
            streamUrl = alternate.url
            streamMime = alternate.mimeType
            LiveTvLoadReport.add("Multiview: ${ch.name}: trying another live format (${error.errorCodeName})")
        } else if (LiveStreamFormats.isUnrecognizedFormat(error) && formatGuess < LiveStreamFormats.FORMAT_GUESSES.size) {
            streamMime = LiveStreamFormats.FORMAT_GUESSES[formatGuess++]
            LiveTvLoadReport.add("Multiview: ${ch.name} failed (${error.errorCodeName}); trying it as ${streamMime?.substringAfter('/')}")
        } else return false
        connect(ch)
        player.playWhenReady = wantPlaying && this.error == null
        onChanged()
        return true
    }

    private fun fail(message: String, code: String? = null) {
        reconnectJob?.cancel()
        reconnectJob = null
        reconnecting = false
        // Out of tries on this channel: a backup copy (or another stream of the game) if there is one.
        channel?.let { if (switchToBackup(this, it)) return }
        channel?.let { ch ->
            LiveTvLoadReport.add(
                "Multiview: ${ch.name} couldn't play" + (code?.let { " ($it)" } ?: "") + ": $message" +
                    (if (ch.stalkerRef == null) " · ${LiveStreamFormats.redact(streamUrl ?: ch.url)}" else "")
            )
        }
        error = message
        player.volume = 0f
        player.playWhenReady = false
        onChanged()
    }

    /** Try the channel again after a short wait; false when out of tries (or reconnect is off). */
    private fun scheduleReconnect(reason: String): Boolean {
        val ch = channel ?: return false
        if (!autoReconnect()) return false
        // Playing for a while since the last drop counts as recovered: start the tries over.
        if (playingSince > 0L && SystemClock.elapsedRealtime() - playingSince >= RECOVERED_AFTER_MS) reconnectAttempt = 0
        playingSince = 0L
        if (reconnectAttempt >= MAX_RECONNECTS) {
            LiveTvLoadReport.add("Multiview: ${ch.name} gave up after $MAX_RECONNECTS reconnects ($reason)")
            return false
        }
        val attempt = ++reconnectAttempt
        LiveTvLoadReport.add("Multiview: ${ch.name} dropped ($reason), reconnecting (try $attempt)")
        // Second drop in a row, like the full-screen player: move to a backup copy if there is one.
        if (attempt == 2 && switchToBackup(this, ch)) return true
        val expected = generation
        reconnectJob?.cancel()
        // The last picture stays up meanwhile (not "Loading…"); the pane shows a quiet mark if it drags on.
        reconnecting = true
        onChanged()
        reconnectJob = scope.launch {
            delay((attempt * 2_000L).coerceAtMost(10_000L))
            if (released || expected != generation) return@launch
            connect(ch)
            player.playWhenReady = wantPlaying && error == null
            onChanged()
        }
        return true
    }

    /** Channels whose decoder line is already in the report, so a reconnect doesn't repeat it. */
    private val decoderReported = mutableSetOf<String>()
    /** Channels whose picture size line is already in the report. */
    private val pictureReported = mutableSetOf<String>()
    /** Channels already reported as playing smoothly, so the good news is said once. */
    private val smoothReported = mutableSetOf<String>()

    // How many frames a second the pane really shows, measured only while it is playing.
    private var sampleCounters: androidx.media3.exoplayer.DecoderCounters? = null
    private var sampleShown = 0
    private var sampleSkipped = 0
    private var sampleAt = 0L
    private var sampleWasPlaying = false
    private var shownFrames = 0
    private var skippedFrames = 0
    private var playedMs = 0L

    private fun forgetSmoothness() {
        sampleCounters = null
        sampleWasPlaying = false
        shownFrames = 0
        skippedFrames = 0
        playedMs = 0L
    }

    private fun sampleSmoothness() {
        if (released) return
        val now = SystemClock.elapsedRealtime()
        val counters = player.videoDecoderCounters
        val playing = player.isPlaying
        counters?.ensureUpdated()
        if (counters != null && counters === sampleCounters && playing && sampleWasPlaying) {
            shownFrames += (counters.renderedOutputBufferCount - sampleShown).coerceAtLeast(0)
            skippedFrames += (counters.droppedBufferCount - sampleSkipped).coerceAtLeast(0)
            playedMs += now - sampleAt
        }
        sampleCounters = counters
        sampleShown = counters?.renderedOutputBufferCount ?: 0
        sampleSkipped = counters?.droppedBufferCount ?: 0
        sampleAt = now
        sampleWasPlaying = playing
        if (playedMs >= SMOOTHNESS_REPORT_MS) reportSmoothness()
    }

    /**
     * One line when a pane shows clearly fewer frames than its stream has (the "slide show"
     * look), at most once a minute; a pane that plays fine says so once per channel.
     */
    private fun reportSmoothness() {
        val shown = shownFrames
        val skipped = skippedFrames
        val ms = playedMs
        shownFrames = 0
        skippedFrames = 0
        playedMs = 0L
        val ch = channel ?: return
        if (ms <= 0L) return
        // Nothing drawn at all: the pane was put away behind a full-screen one, not choppy.
        if (shown == 0 && skipped == 0) return
        val format = player.videoFormat
        val perSecond = shown * 1000f / ms
        val streamRate = format?.frameRate?.takeIf { it > 0f }
        val choppy = (streamRate != null && perSecond < streamRate * 0.8f) ||
            (streamRate == null && perSecond < 22f) ||
            skipped > shown / 20
        val detail = "stream ${MultiviewDecoderReport.picture(format)}; $skipped skipped; " +
            "${decodersOpen()} Multiview decoders open; box ${MultiviewBoxHeat.describe(appContext)}"
        if (choppy) {
            smoothReported -= ch.key
            LiveTvLoadReport.add("Multiview: ${ch.name} is choppy: showed ${Math.round(perSecond)} frames a second ($detail)")
        } else if (smoothReported.add(ch.key)) {
            LiveTvLoadReport.add("Multiview: ${ch.name} is smooth: showed ${Math.round(perSecond)} frames a second ($detail)")
        }
    }

    /** Remembers whether the stream is HDR; says so once in the report when it first is. */
    private fun noteHdr(format: androidx.media3.common.Format?) {
        val hdr = MultiviewDecoderReport.isHdr(format)
        if (hdr == isHdr) return
        isHdr = hdr
        if (hdr) channel?.let {
            LiveTvLoadReport.add(
                "Multiview: ${it.name} is HDR (${MultiviewDecoderReport.describe(format)}); " +
                    "taken full screen it plays in the TV's video window so it does not look dark"
            )
        }
        onChanged()
    }

    /**
     * Which video decoder the box gave this pane and the picture's colour format, once per
     * channel, so a pane whose picture looks wrong (e.g. tinted) can be told apart from one that's fine.
     */
    private val decoderReport = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
        override fun onVideoInputFormatChanged(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            format: androidx.media3.common.Format,
            decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
        ) {
            if (released) return
            val ch = channel ?: return
            noteHdr(format)
            if (format.width <= 0 || format.height <= 0) return
            if (!pictureReported.add("${ch.key}|${format.width}x${format.height}|${format.frameRate}")) return
            LiveTvLoadReport.add("Multiview: ${ch.name} picture ${MultiviewDecoderReport.picture(format)}")
        }

        override fun onVideoDecoderInitialized(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            if (released) return
            val ch = channel ?: return
            val f = player.videoFormat
            noteHdr(f)
            val key = "${ch.key}|$decoderName|${f?.sampleMimeType}|${f?.width}x${f?.height}|${f?.colorInfo}"
            if (!decoderReported.add(key)) return
            LiveTvLoadReport.add(
                "Multiview: ${ch.name} video decoder $decoderName (${decodersOpen()} Multiview decoders open); " +
                    MultiviewDecoderReport.describe(f)
            )
        }
    }

    private val buffer = live.newLiveBuffer()
    override val player: ExoPlayer = live.buildPanePlayer(buffer, bufferBytes)
        .apply {
            volume = 0f
            playWhenReady = false
            // Panes never ask the TV to change its refresh rate: with several streams of
            // different frame rates on screen they would each pull it their own way.
            videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                // Prefer modest adaptive variants when four hardware decoders share a TV box.
                .setMaxVideoSize(1280, 720)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setAudioOffloadPreferences(
                    TrackSelectionParameters.AudioOffloadPreferences.Builder()
                        .setAudioOffloadMode(
                            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED,
                        ).build(),
                )
                .build()
            addListener(listener)
            addAnalyticsListener(decoderReport)
            MultiviewVideoWindows.reportOnce()
            MultiviewDecoderReport.openPlayers += this
        }

    init {
        scope.launch {
            while (true) {
                delay(SMOOTHNESS_SAMPLE_MS)
                sampleSmoothness()
                diagnostics.sample()
            }
        }
    }

    override val playback: MultiviewPanePlayback
        get() = MultiviewPanePlayback(
            isBuffering = !released && error == null && !reconnecting && (resolving || player.playbackState == Player.STATE_BUFFERING),
            isPlaying = !released && error == null && player.isPlaying,
            error = error,
            isReconnecting = !released && error == null && reconnecting,
            isHdr = !released && isHdr,
        )

    override fun prepare(channel: LiveChannel) {
        this.channel = channel
        diagnosticReader?.close()
        diagnosticReader = diagnostics.register(::diagnosticSnapshot)
        diagnosticUrl = if (channel.stalkerRef == null) channel.url else null
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectAttempt = 0
        playingSince = 0L
        reconnecting = false
        isHdr = false
        forgetSmoothness()
        hlsFallback = if (channel.stalkerRef == null && !com.nuvio.tv.livetv.data.AddonChannels.isRef(channel.url)) {
            LiveStreamFormats.HlsFallback(channel.key, channel.url)
        } else null
        streamUrl = hlsFallback?.source?.url ?: channel.url
        // What an earlier start learned about this link, in either player.
        streamMime = hlsFallback?.source?.mimeType ?: hlsFallback?.rememberedMime()
        formatGuess = 0
        // Panes that start together (opening Multiview, a layout, the VPN coming back) open their
        // streams a moment apart instead of all rushing to load at once.
        val now = SystemClock.elapsedRealtime()
        val wait = (nextStartAt - now).coerceAtLeast(0L)
        nextStartAt = maxOf(now, nextStartAt) + START_STAGGER_MS
        if (wait == 0L) { connect(channel); return }
        resolveJob?.cancel()
        val expected = ++generation
        resolving = true
        resolveJob = scope.launch {
            delay(wait)
            if (released || expected != generation) return@launch
            connect(channel)
            player.playWhenReady = wantPlaying && error == null
            onChanged()
        }
    }

    private fun connect(channel: LiveChannel) {
        resolveJob?.cancel()
        mediaPolicy?.retire()
        mediaPolicy = null
        val expected = ++generation
        error = null
        val addon = com.nuvio.tv.livetv.data.AddonChannels.isRef(channel.url)
        resolving = channel.stalkerRef != null || addon
        if (addon) {
            // An add-on channel: its link is asked from the add-on (the next one on a reconnect).
            player.stop()
            player.clearMediaItems()
            onChanged()
            val attempt = reconnectAttempt
            resolveJob = scope.launch {
                try {
                    if (attempt > 0 && attempt % 3 == 0) com.nuvio.tv.livetv.data.AddonChannels.forget(channel)
                    val link = com.nuvio.tv.livetv.data.AddonChannels.pick(channel, attempt)
                    if (released || expected != generation) return@launch
                    resolving = false
                    prepareResolved(channel.copy(url = link.url, headers = link.headers))
                    onChanged()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (released || expected != generation) return@launch
                    resolving = false
                    if (!scheduleReconnect("couldn't get the add-on's link")) {
                        fail(com.nuvio.tv.livetv.data.AddonChannels.failureMessage(appContext, failure, channel))
                    }
                }
            }
        } else if (channel.stalkerRef != null) {
            player.stop()
            player.clearMediaItems()
            onChanged()
            resolveJob = scope.launch {
                try {
                    val gateway = EntryPointAccessors.fromApplication(appContext, StalkerPlayerEntryPoint::class.java).stalkerGateway()
                    val stream = gateway.prepare(channel)
                    if (released || expected != generation) { stream.policy.retire(); return@launch }
                    resolving = false
                    mediaPolicy = stream.policy
                    prepareResolved(channel.copy(url = stream.url, headers = stream.headers), stream.policy, stream.mimeType)
                    onChanged()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (released || expected != generation) return@launch
                    resolving = false
                    if (!scheduleReconnect("couldn't open the portal stream")) {
                        fail(StalkerGateway.failureMessageRes(failure).resolve(appContext))
                    }
                }
            }
        } else {
            try {
                prepareResolved(channel.copy(url = streamUrl ?: channel.url), mimeType = streamMime)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // Staggered starts and reconnects run outside the session's synchronous catch.
                // Remove any partially installed source before reporting the failure in this pane.
                resolving = false
                player.stop()
                player.clearMediaItems()
                fail("This TV couldn't start this stream. Try another channel.", failure.javaClass.simpleName)
            }
        }
    }

    private fun prepareResolved(channel: LiveChannel, policy: com.nuvio.tv.livetv.stalker.StalkerMediaPolicy? = null, mimeType: String? = null) {
        diagnosticUrl = channel.url
        resolved = channel
        resolvedMime = mimeType
        response = live.paneHandoff(channel, mimeType)
        val media = LiveTvMediaSourceBuilder(
            trackProgressiveHttp = response?.let { it::wrap },
            drm = channel.drm,
            bufferSize = "small",
            observeCaptions = false,
            strictDrm = true,
            requireHttpSources = true,
            forcedMime = mimeType,
            stalkerPolicy = policy,
            continuousTs = channel.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID &&
                channel.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID,
            detectPlaylistAnswer = policy == null && hlsFallback?.mayBePlaylist(channel.url) == true,
        ).build(channel.url, channel.headers, isLive = true)
        player.setMediaSource(live.withAudioSync(media, channel.key))
        player.prepare()
    }

    override fun setAudible(audible: Boolean) {
        if (released) return
        val enableAudio = audible && error == null
        // Volume first silences an old PCM sink before track reselection releases its decoder.
        player.volume = 0f
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !enableAudio)
            // The pane being watched gets the sharper picture; the others take a smaller version
            // when the stream offers one, which leaves the box's video chip and the connection
            // more room. Streams with only one version (most IPTV channels) are not changed.
            .setMaxVideoSize(if (audible) 1280 else 960, if (audible) 720 else 540)
            .build()
        if (enableAudio) player.volume = 1f
    }

    override fun setPlaying(playing: Boolean) {
        if (released) return
        wantPlaying = playing
        player.playWhenReady = playing && error == null
    }

    private var response: com.nuvio.tv.livetv.player.DirectTsHandoff? = null
    private var resolved: LiveChannel? = null
    private var resolvedMime: String? = null

    override fun continueSingle(live: LiveTvPlaybackController, selected: LiveChannel): Boolean {
        if (selected != channel || live !== this.live) return false
        val playing = resolved ?: return false
        if (released || resolving || reconnecting || error != null || !player.canContinue()) return false
        unlink()
        live.continueFromPane(player, selected, playing, mediaPolicy, resolvedMime, hlsFallback, buffer, response)
        mediaPolicy = null
        return true
    }

    private fun unlink() {
        released = true
        diagnosticReader?.close()
        diagnosticReader = null
        player.removeAnalyticsListener(decoderReport)
        MultiviewDecoderReport.openPlayers -= player
        generation++
        reconnectJob?.cancel()
        scope.cancel()
        player.removeListener(listener)
    }

    override fun release() {
        if (released) return
        unlink()
        mediaPolicy?.retire()
        mediaPolicy = null
        player.volume = 0f
        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()
        player.release()
    }

    private fun diagnosticSnapshot(): MultiviewPlaybackDiagnostics.Snapshot {
        val counters = player.videoDecoderCounters
        counters?.ensureUpdated()
        return MultiviewPlaybackDiagnostics.Snapshot(
            player.playbackState, player.playWhenReady, player.isPlaying, player.totalBufferedDuration,
            counters, counters?.renderedOutputBufferCount, counters?.droppedBufferCount,
            VpnPlaybackDiagnostics.playbackSample(diagnosticUrl.orEmpty()),
        )
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface StalkerPlayerEntryPoint {
    fun stalkerGateway(): StalkerGateway
}

/** The Android request belongs to the whole session; individual panes never request focus. */
private class AndroidMultiviewAudioFocus(context: Context) : MultiviewAudioFocus {
    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private var listener: AudioManager.OnAudioFocusChangeListener? = null
    private var focusRequest: AudioFocusRequest? = null

    override fun request(onFocusChanged: (Boolean) -> Unit): Boolean {
        abandon()
        val nextListener = AudioManager.OnAudioFocusChangeListener { change ->
            // Pause even for ducking; never leave a different pane quietly audible.
            onFocusChanged(change == AudioManager.AUDIOFOCUS_GAIN)
        }
        listener = nextListener
        val result = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build(),
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(nextListener, handler)
                    .build()
                focusRequest = request
                manager.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                manager.requestAudioFocus(nextListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
        }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    override fun abandon() {
        val old = listener ?: return
        listener = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(old)
        }
        focusRequest = null
    }
}

private const val MAX_RECONNECTS = 6
/** Gap between panes that start at the same time. */
private const val START_STAGGER_MS = 350L
/** When the next pane may open its stream (shared by every pane, main thread only). */
private var nextStartAt = 0L
private const val RECOVERED_AFTER_MS = 60_000L

/** Provider failures are deliberately described using codes only, never exception messages. */
internal object MultiviewPlaybackErrors {
    /**
     * Worth reconnecting: dropped connections, timeouts, provider hiccups and connection limits
     * (another stream may free up). Not refused/missing streams, protected channels or decoders.
     */
    fun isRetryable(error: PlaybackException): Boolean {
        var cause: Throwable? = error
        repeat(12) {
            val current = cause ?: return@repeat
            if (current is HttpDataSource.InvalidResponseCodeException) {
                return when (current.responseCode) {
                    401, 403, 404, 410 -> false
                    else -> true
                }
            }
            cause = current.cause
        }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
            PlaybackException.ERROR_CODE_TIMEOUT,
            PlaybackException.ERROR_CODE_UNSPECIFIED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            // The TV took this pane's decoder away for a moment (another pane or app needed it).
            PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> true
            else -> false
        }
    }


    /**
     * User-facing description of a pane failure. With a [Context] the text comes from
     * resources; without one the English wording is returned (the unit test asserts it).
     */
    fun describe(error: PlaybackException, context: Context? = null): String {
        val (resId, english) = describeText(error)
        return context?.getString(resId) ?: english
    }

    /** Maps a failure to its string resource and its English wording. */
    private fun describeText(error: PlaybackException): Pair<Int, String> {
        var cause: Throwable? = error
        repeat(12) {
            val current = cause ?: return@repeat
            if (current is HttpDataSource.InvalidResponseCodeException) {
                return when (current.responseCode) {
                    401, 403 -> R.string.iptv_multiview_provider_refused to "The provider refused this stream. Check the account or try another channel."
                    429, 456, 458, 509 -> R.string.iptv_multiview_provider_limit to "The provider's connection limit was reached. Remove a pane or try again."
                    404 -> R.string.iptv_multiview_stream_not_available to "This stream is unavailable. Try another channel."
                    in 500..599 -> R.string.iptv_multiview_provider_trouble to "The provider is having trouble. Try again later."
                    else -> R.string.iptv_multiview_provider_cant_open to "The provider couldn't open this stream. Try again."
                }
            }
            cause = current.cause
        }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
                R.string.iptv_multiview_cant_decode to "This TV can't decode this stream alongside the others. Remove a pane or choose another channel."
            PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR,
            PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
            PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
            PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
            PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
            PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED,
            PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED ->
                R.string.iptv_multiview_protected_locked to "This protected channel couldn't be unlocked. Try another channel."
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                R.string.iptv_multiview_cant_reach to "Can't reach this stream. Check the connection or try again."
            else -> R.string.iptv_multiview_couldnt_play to "This stream couldn't play. Retry or choose another channel."
        }
    }
}
