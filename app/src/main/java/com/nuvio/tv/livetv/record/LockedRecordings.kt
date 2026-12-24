package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.parental.ParentalControls

/**
 * The recordings that can be listed and played now. With a PIN set, a locked group's recordings
 * stay out until it is entered. The group is the channel's own; once the channel is gone, the one
 * saved with the recording; with neither, the recording waits for the PIN.
 * [unlocked]: the PIN was entered for recordings.
 */
internal fun openRecordings(
    recordings: List<LiveTvRecording>,
    channels: List<LiveChannel>,
    settings: LiveTvSettings,
    lockedGroups: Set<String>,
    unlocked: Boolean
): List<LiveTvRecording> {
    if (unlocked || !ParentalControls.enabled(settings) || recordings.isEmpty()) return recordings
    val byKey = channelsOf(recordings, channels)
    return recordings.filter { recording ->
        val channel = byKey[recording.channelKey]
        val groupId = channel?.groupId ?: recording.groupId
        val group = channel?.group ?: recording.group
        groupId != null && group != null && !ParentalControls.isLocked(groupId, group, settings, lockedGroups)
    }
}

/** The channels these recordings were made from that are still there, by key. */
internal fun channelsOf(recordings: List<LiveTvRecording>, channels: List<LiveChannel>): Map<String, LiveChannel> {
    val keys = recordings.mapTo(HashSet()) { it.channelKey }
    return channels.asSequence().filter { it.key in keys }.associateBy { it.key }
}
