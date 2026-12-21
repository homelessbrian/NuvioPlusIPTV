package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Apply only to Live TV presentation and backup indexes. Sports and the EPG need the full list. */
internal fun Flow<List<LiveChannel>>.forLiveTv(playlists: Flow<List<PlaylistSource>>): Flow<List<LiveChannel>> =
    combine(
        this,
        playlists.map { list -> list.filter { it.sportsOnly }.mapTo(mutableSetOf()) { it.id } }
            .distinctUntilChanged()
    ) { channels, sportsOnly ->
        if (sportsOnly.isEmpty()) channels else channels.filterNot { it.sourceId in sportsOnly }
    }

/** Keep in step with the saved overrides read by LiveTvChannelStore's channel transform. */
internal fun Flow<LiveUserState>.displayChannelUserChanges(): Flow<LiveUserState> =
    distinctUntilChanged { a, b ->
        a.channelNames == b.channelNames && a.channelNumbers == b.channelNumbers &&
            a.groupNames == b.groupNames && a.channelLogos == b.channelLogos
    }

/** Other settings are consumed separately by the guide and player. */
internal fun Flow<LiveTvSettings>.displayChannelSettingsChanges(): Flow<LiveTvSettings> =
    distinctUntilChanged { a, b -> a.nameRemovals == b.nameRemovals && a.cleanGroupNames == b.cleanGroupNames &&
            a.cleanChannelNames == b.cleanChannelNames }
