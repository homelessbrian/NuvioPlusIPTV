package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.parental.ParentalControls

/**
 * The recordings that can be listed and played now: a locked group's channel keeps its recordings
 * out until the PIN is entered, as in the guide. A recording whose playlist has no channels read
 * yet waits for them. [playlistIds] are the saved playlists (null: not read yet).
 */
internal fun openRecordings(
    recordings: List<LiveTvRecording>,
    channels: List<LiveChannel>,
    playlistIds: Set<String>?,
    settings: LiveTvSettings,
    lockedGroups: Set<String>
): List<LiveTvRecording> {
    if (!ParentalControls.enabled(settings) || recordings.isEmpty()) return recordings
    val keys = recordings.mapTo(HashSet()) { it.channelKey }
    val byKey = HashMap<String, LiveChannel>()
    val readPlaylists = HashSet<String>()
    for (channel in channels) {
        readPlaylists += channel.sourceId
        if (channel.key in keys) byKey[channel.key] = channel
    }
    return recordings.filter { recording ->
        val channel = byKey[recording.channelKey]
        if (channel != null) {
            !ParentalControls.isLocked(channel.groupId, channel.group, settings, lockedGroups)
        } else {
            val playlist = recording.channelKey.substringBefore('|')
            playlist in readPlaylists || (playlistIds != null && playlist !in playlistIds)
        }
    }
}
