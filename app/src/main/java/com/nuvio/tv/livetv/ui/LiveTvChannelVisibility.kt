package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.parental.ParentalControls
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Shared guide/picker policy, including the guide's separate pool for custom-group copies. */
internal data class LiveTvChannelVisibility(
    val notHidden: List<LiveChannel>,
    val shown: List<LiveChannel>,
    val lockedIds: Set<String>,
    val visible: List<LiveChannel>,
)

internal fun liveTvChannelVisibility(
    channels: List<LiveChannel>,
    user: LiveUserState,
    settings: LiveTvSettings,
): LiveTvChannelVisibility {
    // A hidden playlist group can still supply custom groups, but never the all-channels picker.
    // A playlist this profile doesn't show supplies nothing at all, custom groups included.
    // Nothing hidden or locked (the usual case): the same list is passed on, not copied again.
    val notHidden = channels.filterOrSame { it.key !in user.hiddenChannels && !user.hidesPlaylistOf(it) }
    val shown = if (user.hiddenGroups.isEmpty()) notHidden else notHidden.filterOrSame { it.groupId !in user.hiddenGroups }
    val lockedIds = HashSet<String>()
    val seenGroups = HashSet<String>()
    // Hidden channels count too: a locked group stays locked when every channel in it is hidden,
    // or copies of them in other groups would open without the PIN.
    channels.forEach { channel ->
        if (seenGroups.add(channel.groupId) && ParentalControls.isLocked(channel.groupId, channel.group, settings, user.lockedGroups)) {
            lockedIds += channel.groupId
        }
    }
    user.customGroups.forEach { group ->
        if (ParentalControls.isLocked(group.id, group.name, settings, user.lockedGroups)) lockedIds += group.id
    }
    val visible = if (lockedIds.isEmpty()) shown else shown.filterOrSame { it.groupId !in lockedIds }
    return LiveTvChannelVisibility(notHidden, shown, lockedIds, visible)
}

/**
 * Whether a group of yours, locked only for its name, needs a lock of its own to stay locked as [newName].
 * (A playlist group is still known by the playlist's own name.)
 */
internal fun renameNeedsOwnLock(groupId: String, newName: String?, settings: LiveTvSettings, user: LiveUserState): Boolean {
    if (newName.isNullOrBlank() || !groupId.startsWith(ChannelGroup.CUSTOM_PREFIX)) return false
    val name = user.customGroups.firstOrNull { it.id == groupId }?.name ?: return false
    // needsPin, not isLocked: a group opened with the PIN still needs its lock kept.
    return ParentalControls.needsPin(groupId, name, settings, user.lockedGroups) &&
        !ParentalControls.needsPin(groupId, newName, settings, user.lockedGroups)
}

/** Whether [channel]'s playlist group, or the group of yours this copy of it sits in, needs the PIN right now. */
internal fun channelNeedsPin(channel: LiveChannel, settings: LiveTvSettings, user: LiveUserState): Boolean {
    fun locked(id: String, name: String) =
        com.nuvio.tv.livetv.parental.ParentalControls.isLocked(id, name, settings, user.lockedGroups)
    if (locked(channel.groupId, channel.group)) return true
    val spot = ChannelPlacement.groupOf(channel.key) ?: return false
    return locked(spot, user.customGroups.firstOrNull { it.id == spot }?.name.orEmpty())
}

/**
 * Whether the list saved from last time may still be shown as it is (all of it, or none). Favorites
 * and your own groups keep their channels when the channel's playlist group is hidden, so a hidden
 * group only counts against a row that isn't in that list any more. Hidden channels, hidden playlists
 * and a parental PIN always count.
 */
internal fun openingRowsAllowed(
    selectedGroupId: String,
    rows: List<LiveChannel>,
    user: LiveUserState,
    settings: LiveTvSettings,
): Boolean {
    if (settings.parentalPin.isNotEmpty() || selectedGroupId in user.hiddenGroups) return false
    val own: Set<String> = when {
        selectedGroupId == ChannelGroup.FAVORITES -> user.favorites.toHashSet()
        selectedGroupId.startsWith(ChannelGroup.CUSTOM_PREFIX) ->
            user.customGroups.firstOrNull { it.id == selectedGroupId }?.channelKeys?.toHashSet() ?: return false
        else -> emptySet()
    }
    return rows.all { row ->
        row.key !in user.hiddenChannels &&
            // Hiding a channel also takes its copies out of Favorites, but not out of your own groups.
            (selectedGroupId != ChannelGroup.FAVORITES || ChannelPlacement.baseKeyOf(row.key) !in user.hiddenChannels) &&
            !user.hidesPlaylistOf(row) && (row.groupId !in user.hiddenGroups || row.key in own)
    }
}

/** [filter], but the list itself when every item passes (no copy of a huge channel list). */
internal inline fun <T> List<T>.filterOrSame(keep: (T) -> Boolean): List<T> {
    val firstOut = indexOfFirst { !keep(it) }
    if (firstOut < 0) return this
    val out = ArrayList<T>(size - 1)
    for (i in 0 until firstOut) out += this[i]
    for (i in firstOut + 1 until size) this[i].let { if (keep(it)) out += it }
    return out
}

internal fun sortLiveTvChannels(channels: List<LiveChannel>, sort: ChannelSort): List<LiveChannel> = when (sort) {
    ChannelSort.PLAYLIST -> channels
    ChannelSort.NUMBER -> channels.sortedBy { it.number }
    ChannelSort.NAME -> ChannelNameSort.sort(channels)
}

/** Exactly the guide's allVisibleChannels policy without building groups, programs or timers. */
internal fun allowedLiveTvChannels(
    channels: List<LiveChannel>,
    user: LiveUserState,
    settings: LiveTvSettings,
): List<LiveChannel> = sortLiveTvChannels(liveTvChannelVisibility(channels, user, settings).visible, settings.channelSort)

internal fun allowedLiveTvChannelsFlow(
    channels: Flow<List<LiveChannel>>,
    user: Flow<LiveUserState>,
    settings: Flow<LiveTvSettings>,
    unlocked: Flow<Set<String>> = ParentalControls.unlocked,
): Flow<List<LiveChannel>> = combine(
    channels,
    user.distinctUntilChanged { previous, next ->
        previous.hiddenChannels == next.hiddenChannels && previous.hiddenGroups == next.hiddenGroups &&
            previous.hiddenPlaylists == next.hiddenPlaylists &&
            previous.lockedGroups == next.lockedGroups && previous.customGroups == next.customGroups
    },
    settings.distinctUntilChanged { previous, next ->
        previous.channelSort == next.channelSort && previous.parentalPin == next.parentalPin &&
            previous.lockAdultContent == next.lockAdultContent
    },
    unlocked,
) { currentChannels, currentUser, currentSettings, _ ->
    allowedLiveTvChannels(currentChannels, currentUser, currentSettings)
}
