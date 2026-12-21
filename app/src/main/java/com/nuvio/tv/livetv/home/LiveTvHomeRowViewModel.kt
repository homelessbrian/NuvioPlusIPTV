package com.nuvio.tv.livetv.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.ui.LiveTvSession
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import com.nuvio.tv.livetv.ui.channelInGroup
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Home's Live TV row: only the row's channels and what's on them now and next. Home used to run
 * the guide's whole screen model for this (every group, every channel, backups by name…) for a
 * row of a few cards.
 */
@HiltViewModel
class LiveTvHomeRowViewModel @Inject constructor(
    private val repository: LiveTvRepository,
    private val prefs: LiveTvPreferences,
    private val playback: LiveTvPlaybackController,
    private val session: LiveTvSession,
    channelStore: com.nuvio.tv.livetv.data.LiveTvChannelStore,
    private val recorder: com.nuvio.tv.livetv.record.LiveTvRecorder,
    driveSync: com.nuvio.tv.livetv.sync.LiveTvDriveSync,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    // Created with Home, so the player's settings and memory are in place before anything plays.
    @Suppress("unused") private val hooks: com.nuvio.tv.livetv.player.LiveTvPlayerHooks
) : ViewModel() {

    private val settings: StateFlow<LiveTvSettings> = prefs.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvSettings())
    private val userState: StateFlow<LiveUserState> = prefs.userState
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveUserState())

    val playbackState: StateFlow<LivePlaybackState> = playback.state

    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now: StateFlow<Long> = _now

    /** Shared by the Home cards and the guide prefetcher; unrelated saves skip selection. */
    private val rowChannels = homeRowChannelSelections(
        channelStore.displayChannels, userState, settings, viewModelScope
    )

    internal fun requestCards(keys: List<String>) = repository.loadChannelsNow(keys)

    val homeRow: StateFlow<List<LiveTvViewModel.HomeRowEntry>> = combine(
        rowChannels,
        repository.programs,
        now
    ) { (list, s), progs, nowMs ->
        homeRowEntries(
            list, progs, nowMs, s.epgOffsetMinutes, s.homeRowHidePlaceholders, s.homeRowSort, repository::guideKeyFor
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), emptyList())

    init {
        viewModelScope.launch(Dispatchers.Default) {
            repository.needsHomeGuide.distinctUntilChanged().collectLatest { generation ->
                if (generation == null) return@collectLatest
                _now.value = System.currentTimeMillis()
                repository.loadHomeGuide(rowChannels.replayCache.lastOrNull()?.let { (list, s) ->
                    homeGuideKeys(list, s.homeRowHidePlaceholders, s.homeRowSort)
                }.orEmpty())
            }
        }
        // Google Drive sync (if connected): pick up a newer setup from another TV.
        driveSync.start()
        repository.ensureLoaded(updateCheckDelayMs = 20_000)
        repository.refreshIfStale()
        viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                // Nothing to keep up to date while a movie or episode plays in Nuvio's player.
                com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                _now.value = System.currentTimeMillis()
                // Keep the hours around now loaded from the guide database as time passes.
                repository.loadHomeGuide(rowChannels.replayCache.lastOrNull()?.let { (list, s) ->
                    homeGuideKeys(list, s.homeRowHidePlaceholders, s.homeRowSort)
                }.orEmpty())
                repository.ensureRange(_now.value - 3 * 3_600_000L, _now.value + 12 * 3_600_000L)
                delay(30_000)
            }
        }
        // The row's channels: their listings straight away, if they aren't loaded yet.
        viewModelScope.launch(Dispatchers.Default) {
            rowChannels.map { (list, s) -> homeGuideKeys(list, s.homeRowHidePlaceholders, s.homeRowSort) }
                .distinctUntilChanged()
                .collectLatest { keys -> if (keys.isNotEmpty()) { delay(1_500); repository.loadHomeGuide(keys) } }
        }
    }

    /** Home screen: play [channel] (the guide then opens on the row's group behind it). */
    fun playFromHome(channel: LiveChannel) {
        val groupId = homeRowGroup(settings.value)
        session.currentGroupId.value = groupId
        // Another channel from a provider that's recording: the recording holds a connection.
        recorder.recordings.value.firstOrNull {
            it.isRecording && it.channelKey != channel.key &&
                repository.channels.value.firstOrNull { c -> c.key == it.channelKey }?.sourceId == channel.sourceId
        }?.let { rec ->
            if (playback.playingChannel?.key != channel.key) {
                com.nuvio.tv.livetv.record.LiveTvNotice.showOnce(
                    "rec-connection:${rec.id}",
                    appContext.getString(com.nuvio.tv.R.string.iptv_rec_connection_in_use, rec.title)
                )
            }
        }
        playback.play(channel)
        // Remember the group you watched in, so Live TV reopens there.
        val adult = com.nuvio.tv.livetv.parental.ParentalControls.isAdult(channel.group) ||
            com.nuvio.tv.livetv.parental.ParentalControls.isAdult(channel.name)
        viewModelScope.launch {
            prefs.recordWatched(channel.key, addToRecent = !adult)
            if (channelInGroup(channel, groupId, prefs.userState.first())) prefs.setLastGroup(groupId)
        }
    }

    fun markFullscreenOpened() {
        session.returningFromFullscreen = true
    }
}
