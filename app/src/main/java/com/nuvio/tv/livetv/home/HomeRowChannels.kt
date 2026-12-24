package com.nuvio.tv.livetv.home

import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.livetv.record.LiveTvRecording
import com.nuvio.tv.livetv.ui.LiveTvViewModel.HomeRowEntry
import com.nuvio.tv.livetv.ui.buildUi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn

internal fun homeRowGroup(s: LiveTvSettings): String = when (s.homeRowSource) {
    "favorites", "" -> ChannelGroup.FAVORITES
    "recent" -> ChannelGroup.RECENT
    else -> s.homeRowSource
}

/**
 * A recording holding a connection of [channel]'s provider on another channel. A copy of a channel
 * in one of your own groups is that channel, not another one.
 */
internal fun recordingElsewhere(
    recordings: List<LiveTvRecording>, channel: LiveChannel, channels: List<LiveChannel>,
): LiveTvRecording? {
    val playing = ChannelPlacement.baseKeyOf(channel.key)
    return recordings.firstOrNull { rec ->
        val recorded = ChannelPlacement.baseKeyOf(rec.channelKey)
        rec.isRecording && recorded != playing &&
            channels.firstOrNull { it.key == recorded }?.sourceId == channel.sourceId
    }
}

/** Keep the copy on the card while reading from the same guide key used to load its listings. */
internal fun homeRowEntries(
    channels: List<LiveChannel>,
    programs: Map<String, List<EpgProgram>>,
    nowMs: Long,
    offsetMinutes: Int,
    hidePlaceholders: Boolean,
    sort: String,
    guideKeyFor: (String) -> String,
): List<HomeRowEntry> {
    val shift = offsetMinutes * 60_000L
    val at = nowMs - shift
    fun shifted(program: EpgProgram?) = if (program == null || shift == 0L) program
        else program.copy(startMs = program.startMs + shift, stopMs = program.stopMs + shift)

    val entries = channels.mapNotNull { channel ->
        val listings = programs[guideKeyFor(channel.key)].orEmpty()
        val current = listings.firstOrNull { at >= it.startMs && at < it.stopMs }
        if (hidePlaceholders && (current == null || LiveTvRepository.isPlaceholderTitle(current.title))) {
            return@mapNotNull null
        }
        val next = listings.firstOrNull { it.startMs >= (current?.stopMs ?: at) }
        HomeRowEntry(channel, shifted(current), shifted(next))
    }
    return when (sort) {
        "number" -> entries.sortedBy { it.channel.number }
        "ending" -> entries.sortedBy { it.now?.stopMs ?: Long.MAX_VALUE }
        else -> entries
    }
}

private class HomeRowInputs(
    val channels: List<LiveChannel>,
    val user: LiveUserState,
    val settings: LiveTvSettings,
    val unlocked: Set<String>
)

/** One background selection for both cards and prefetch, reusing the guide's exact-group rules. */
internal fun homeRowChannelSelections(
    channels: Flow<List<LiveChannel>>,
    user: Flow<LiveUserState>,
    settings: Flow<LiveTvSettings>,
    scope: CoroutineScope,
    dispatcher: CoroutineDispatcher = Dispatchers.Default
): SharedFlow<Pair<List<LiveChannel>, LiveTvSettings>> =
    combine(channels, user, settings, ParentalControls.unlocked) { c, u, s, unlocked ->
        // buildUi reads this too: a shared selection must not retain a pre-unlock result.
        HomeRowInputs(c, rowUser(u), s, unlocked)
    }.distinctUntilChanged { a, b ->
        a.channels === b.channels && a.unlocked == b.unlocked &&
            a.user == b.user && sameRowSettings(a.settings, b.settings)
    }.map { input ->
        val s = input.settings
        val list = if (!s.homeRowEnabled || input.channels.isEmpty()) emptyList()
            else buildUi(input.channels, input.user, s, homeRowGroup(s), "", true, exactGroup = true).channels
        list to s
    }.flowOn(dispatcher).distinctUntilChanged()
        // Keep one result, rather than a queue of playlist-sized snapshots for a slow collector.
        .buffer(0).shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

// Keep in step with buildUi's saved-state reads (including its group preparation).
// Retain only these collections, not older audio/quality/reminder maps from skipped saves.
internal fun rowUser(u: LiveUserState): LiveUserState = LiveUserState(
    hiddenChannels = u.hiddenChannels, hiddenGroups = u.hiddenGroups, hiddenPlaylists = u.hiddenPlaylists,
    favorites = u.favorites, recent = u.recent, lockedGroups = u.lockedGroups,
    customGroups = u.customGroups, channelOrder = u.channelOrder, ownOrderLists = u.ownOrderLists,
    channelCopies = u.channelCopies, groupOrder = u.groupOrder,
    // A copy spot's own rename/number/logo, applied when its row is built.
    channelNames = u.channelNames, channelNumbers = u.channelNumbers, channelLogos = u.channelLogos
)

// buildUi / parental reads, plus every setting consumed by homeRow or its prefetcher.
// Presentation-only row settings (title, compact cards, etc.) are observed by Home separately.
private fun sameRowSettings(a: LiveTvSettings, b: LiveTvSettings): Boolean =
    a.homeRowEnabled == b.homeRowEnabled && a.homeRowSource == b.homeRowSource &&
        a.channelSort == b.channelSort && a.sequentialNumbers == b.sequentialNumbers &&
        a.showFavoritesGroup == b.showFavoritesGroup && a.showRecentGroup == b.showRecentGroup &&
        a.showAllChannelsGroup == b.showAllChannelsGroup && a.groupSort == b.groupSort &&
        a.groupPlaylistHeadings == b.groupPlaylistHeadings && a.parentalPin == b.parentalPin &&
        a.lockAdultContent == b.lockAdultContent && a.epgOffsetMinutes == b.epgOffsetMinutes &&
        a.homeRowHidePlaceholders == b.homeRowHidePlaceholders && a.homeRowSort == b.homeRowSort &&
        a.homeRowLimit == b.homeRowLimit

/** Membership and ending order require all pairs. Ordinary carousels can page. */
internal fun homeGuideKeys(channels: List<LiveChannel>, hidePlaceholders: Boolean, sort: String): List<String> =
    (if (hidePlaceholders || sort == "ending") channels else channels.take(200)).map { it.key }

@androidx.compose.runtime.Composable
internal fun HomeGuideWindow(
    state: androidx.compose.foundation.lazy.LazyListState,
    entries: List<HomeRowEntry>,
    now: Long,
    load: (List<String>) -> Unit
) {
    if (entries.size <= 200) return
    // Reading only an eight-card block and margins keeps the effect key small, even
    // when the user's row is the entire playlist. Also refresh at programme boundaries.
    val block = androidx.compose.runtime.remember(state) {
        androidx.compose.runtime.derivedStateOf { state.firstVisibleItemIndex / 8 }
    }
    val from = (block.value * 8 - 8).coerceIn(0, entries.size)
    val keys = entries.subList(from, minOf(from + 32, entries.size)).map { it.channel.key }
    androidx.compose.runtime.LaunchedEffect(keys, now) { load(keys) }
}
