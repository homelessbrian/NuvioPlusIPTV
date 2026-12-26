package com.nuvio.tv.livetv.player

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.webhook.MediaKind
import com.nuvio.tv.core.webhook.PlaybackEvents
import com.nuvio.tv.core.webhook.PlaybackHooks
import com.nuvio.tv.core.webhook.PlayingItem
import com.nuvio.tv.data.watchstats.WatchStatsRepository
import com.nuvio.tv.data.watchstats.WatchStatsSession
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.ui.LiveTvFullscreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the Live TV player asks of the rest of the app (remember an audio track, switch to a
 * backup channel, carry on a replay that stalled…), set up once for the whole app.
 *
 * Each Live TV screen used to set these itself; the last screen opened took them over, and when
 * it closed they quietly stopped working. Now they're set here and never change. The two that
 * need a screen (switching to a backup channel, carrying on a replay) go to the newest Live TV
 * screen still open.
 */
@Singleton
class LiveTvPlayerHooks @Inject constructor(
    private val playback: LiveTvPlaybackController,
    private val prefs: LiveTvPreferences,
    private val repository: LiveTvRepository,
    private val channelStore: com.nuvio.tv.livetv.data.LiveTvChannelStore,
    private val profileManager: ProfileManager,
    private val watchStats: WatchStatsRepository,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) {
    /** A Live TV screen that can switch to a backup channel and carry on a stalled replay. */
    interface Owner {
        fun onLiveFailure(channelKey: String, canTry: (LiveChannel) -> Boolean): Boolean
        fun onCatchupStalled(): Boolean
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val owners = ArrayList<Owner>()

    // Backup lookup contributed by ghbarker (2026) for Nuvio + IPTV.
    // https://github.com/homelessbrian/NuvioPlusIPTV
    @Volatile private var families: Pair<List<LiveChannel>, com.nuvio.tv.livetv.ui.ChannelFamilies>? = null

    /** The copies of every channel in the loaded playlists, or null until they've been matched. */
    internal fun channelFamilies(): com.nuvio.tv.livetv.ui.ChannelFamilies? =
        families?.takeIf { it.first === repository.guideChannels.value }?.second

    /** A matched channel as the lists show it (renames, numbers, logos). */
    internal fun shown(channel: LiveChannel): LiveChannel =
        channelStore.displayedChannel(channel.key, last = true) ?: channel

    /** Playlist id -> the kind of catch-up link that last worked there (this session only). */
    val catchupForms = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val playlistNoHls: StateFlow<Map<String, Long>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupNoHlsSince } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> the catch-up format picked in its settings ("" = Automatic). */
    private val playlistCatchupFormat: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupFormat } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> the shows HLS catch-up failed on (while TS worked) in this app run. */
    private val hlsFailedShows = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()

    private val dispatcharrIds: StateFlow<Set<String>> = prefs.playlists
        .map { l -> l.filter { it.isDispatcharr }.mapTo(HashSet()) { it.id } }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    fun register(owner: Owner) = synchronized(owners) { owners.remove(owner); owners += owner }

    fun unregister(owner: Owner) = synchronized(owners) { owners.remove(owner) }

    private fun newestOwner(): Owner? = synchronized(owners) { owners.lastOrNull() }

    private fun watchFullscreenActivity() {
        scope.launch {
            watchStats.trackingEnabled.collectLatest { enabled ->
                if (!enabled) return@collectLatest
                val session = WatchStatsSession(watchStats, scope)
                var viewingProfile: Int? = null
                try {
                    combine(playback.state, LiveTvFullscreen.active, profileManager.activeProfileId) { state, full, profileId ->
                        if (!full || state.channelKey == null) viewingProfile = null
                        else if (viewingProfile == null) viewingProfile = profileId
                        val channel = playback.playingChannel
                        val activity = channel?.takeIf {
                            full && viewingProfile == profileId && it.key == state.channelKey && state.catchupTitle == null
                        }?.watchStatsActivity(profileId)
                        session.update(activity, state.isPlaying && !state.isBuffering && state.error == null)
                    }.collect {}
                } finally {
                    session.close()
                }
            }
        }
    }

    // Never send guide previews, catch-up, restricted channels or Multiview panes.
    private fun watchLiveWebhooks() {
        scope.launch {
            PlaybackHooks.liveEnabled.collectLatest { enabled ->
                if (!enabled) return@collectLatest
                val events = PlaybackEvents(PlaybackHooks::enqueue)
                combine(playback.state, LiveTvFullscreen.active, profileManager.activeProfileId) { state, full, profile ->
                    val channel = playback.playingChannel?.takeIf {
                        full && it.key == state.channelKey && state.catchupTitle == null &&
                            it.watchStatsActivity(profile) != null
                    }
                    if (channel == null || state.error != null) {
                        events.stop()
                    } else {
                        events.update(
                            PlaybackHooks.options, PlayingItem(MediaKind.LIVE, channel.key, channel.name),
                            state.isPlaying && !state.isBuffering, state.userPaused && !state.isBuffering
                        )
                    }
                }.collect {}
            }
        }
    }

    init {
        watchLiveWebhooks()
        watchFullscreenActivity()
        playback.onLiveFailure = { key, canTry -> newestOwner()?.onLiveFailure(key, canTry) ?: false }
        playback.dispatcharrSources = { dispatcharrIds.value }
        playback.onCatchupStalled = { newestOwner()?.onCatchupStalled() ?: false }
        // The audio track picked on each channel, remembered and used every time it plays.
        playback.onAudioChosen = { key, audio -> scope.launch { prefs.setChannelAudio(key, audio) } }
        // Same for captions: on or off, as you left them on that channel.
        playback.onCaptionsChosen = { key, captions -> scope.launch { prefs.setChannelCaptions(key, captions) } }
        // A provider whose catch-up only works as TS: ask for TS for a day (saves a failed HLS
        // try, about a second, on every replay), then try HLS again. Only after HLS failed on two
        // different shows: one failure (a hiccup, the provider turning away a second connection
        // while a catch-up recording downloads) used to switch the provider to TS, which some
        // providers send far slower. Never when the playlist's catch-up format is picked.
        playback.onCatchupHlsUnsupported = { sourceId, show ->
            if (playlistCatchupFormat.value[sourceId].isNullOrBlank()) {
                val shows = hlsFailedShows.getOrPut(sourceId) { java.util.Collections.synchronizedSet(HashSet()) }
                shows += show ?: "?"
                if (shows.size < 2) {
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: HLS didn't work for this replay; played as TS (HLS still tried first next time)")
                } else scope.launch {
                    shows.clear()
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: this provider doesn't do HLS replays; using TS for the next day")
                    val now = System.currentTimeMillis()
                    prefs.updatePlaylists { l -> l.map { if (it.id == sourceId) it.copy(catchupNoHlsSince = now) else it } }
                }
            }
        }
        playback.onCatchupLinkWorked = { sourceId, form ->
            // The "other clock" link can play (an earlier show) even when it's wrong: never put it first.
            if ("+clock" !in form) {
                val before = catchupForms.put(sourceId, form)
                if (before != form) {
                    if (form != "hls" && form != "ts") {
                        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: this provider answers the \"$form\" kind of link; trying it first from now on")
                    }
                    prefs.setCatchupLinkForm(sourceId, form)
                }
            }
        }
        // The kinds of link learned in earlier runs, so the first replay after a restart doesn't
        // go through every kind again.
        scope.launch(Dispatchers.IO) {
            // Once, after updating: forget the "HLS doesn't work here" learned before (one failed
            // replay was enough, and it never wore off), so stuck TVs get HLS back.
            prefs.forgetLearnedCatchupHlsOnce()
            val forms = prefs.catchupLinkForms()
            forms.forEach { (sourceId, form) -> catchupForms.putIfAbsent(sourceId, form) }
            val named = forms.filterValues { it != "hls" && it != "ts" }
            if (named.isNotEmpty()) com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Catch-up: link kinds remembered from earlier runs for ${named.size} playlist" + if (named.size == 1) "" else "s"
            )
        }
        playback.onCatchupHlsWorks = { sourceId ->
            hlsFailedShows.remove(sourceId)
            if ((playlistNoHls.value[sourceId] ?: 0L) > 0L) scope.launch {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: HLS replays work on this provider again")
                prefs.updatePlaylists { l -> l.map { if (it.id == sourceId) it.copy(catchupNoHlsSince = 0L) else it } }
            }
        }
        // Match provider names once per playlist snapshot; renames don't change what a channel is.
        scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.channelIndexing) {
            repository.guideChannels.collectLatest { channels ->
                val context = currentCoroutineContext()
                val cache = com.nuvio.tv.livetv.ui.GuideStationCache.fileIn(appContext.cacheDir)
                val matched = com.nuvio.tv.livetv.ui.ChannelFamilies.load(channels, cache) { context.ensureActive() }
                context.ensureActive()
                families = channels to matched
            }
        }
        scope.launch { prefs.userState.collect { playback.channelAudio = it.channelAudio; playback.channelCaptions = it.channelCaptions } }
        scope.launch {
            prefs.settings.collect {
                playback.autoReconnect = it.autoReconnect
                playback.catchupCache = it.catchupCache
                playback.audioPassthrough = it.audioPassthrough
                playback.bufferSize = it.bufferSize
                playback.adaptiveLiveBufferEnabled = it.adaptiveLiveBufferEnabled
                playback.timeshiftEnabled = it.timeshiftEnabled
                playback.timeshiftMinutes = it.timeshiftMinutes
                playback.rewindAlways = it.timeshiftEnabled && it.rewindAlways
                playback.setBufferStorage(it.recordingStorage)
                playback.captionsByDefault = it.captionsByDefault
            }
        }
    }
}
