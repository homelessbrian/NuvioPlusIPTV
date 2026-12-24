package com.nuvio.tv.livetv.sports

import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.BackupOrder

/** Which of a game's channels the game page lists: all of them, your playlists' or your add-ons'. */
internal enum class GameSourceFilter(@StringRes val label: Int) {
    ALL(R.string.iptv_sports_source_filter_all),
    IPTV(R.string.iptv_sports_source_filter_iptv),
    ADDONS(R.string.iptv_sports_source_filter_addons),
}

/** Both a playlist channel and an add-on stream: only then is there anything to choose between. */
internal fun List<ChannelMatch>.hasMixedSources(): Boolean =
    any { BackupOrder.isAddon(it.channel) } && any { !BackupOrder.isAddon(it.channel) }

/** The [selected] choice, or everything once only one kind is left (the choice itself is off the page then). */
internal fun List<ChannelMatch>.effectiveSourceFilter(selected: GameSourceFilter): GameSourceFilter =
    if (hasMixedSources()) selected else GameSourceFilter.ALL

internal fun List<ChannelMatch>.filterBySource(filter: GameSourceFilter): List<ChannelMatch> = when (filter) {
    GameSourceFilter.ALL -> this
    GameSourceFilter.IPTV -> filter { !BackupOrder.isAddon(it.channel) }
    GameSourceFilter.ADDONS -> filter { BackupOrder.isAddon(it.channel) }
}

/**
 * The open game's choice. Full screen is another screen, so the game page is built again on the way back:
 * the same game keeps its choice, another game (or another profile) starts from everything.
 */
internal object GameSourceChoice {
    private var gameId: String? = null
    private var profileId = 0
    private var filter = GameSourceFilter.ALL

    fun open(id: String, profile: Int): GameSourceFilter {
        if (gameId != id || profileId != profile) set(id, GameSourceFilter.ALL, profile)
        return filter
    }

    fun set(id: String, choice: GameSourceFilter, profile: Int) {
        gameId = id
        profileId = profile
        filter = choice
    }
}
