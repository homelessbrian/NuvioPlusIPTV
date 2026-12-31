/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.player.LivePlaybackState

/**
 * The channel really on air, for the PLAYING tags: its picture has been shown, or it's audibly playing, and it
 * hasn't failed since. A channel that's still starting, or that the provider refused, isn't playing yet.
 */
internal fun onAirKey(state: LivePlaybackState): String? = state.channelKey?.takeIf {
    state.catchupTitle == null && state.error == null && (state.hasRenderedVideoFrame || state.isPlaying)
}

/**
 * The game a channel was showing when it won't play: the one you picked on it. Without a pick, of
 * the games on now (or starting within 15 minutes) that list it, the one its name says, and none
 * when that still leaves more than one: a network's channel is listed for every game it carries.
 */
internal fun backupGame(
    key: String,
    events: List<SportsEvent>,
    matches: Map<String, List<ChannelMatch>>,
    picked: String?,
    now: Long,
): SportsEvent? {
    events.firstOrNull { it.id == picked && it.state != GameState.POST }?.let { return it }
    val on = events.mapNotNull { event ->
        val soon = event.state == GameState.PRE && event.startMs - now < 15 * 60_000L
        if (event.state != GameState.LIVE && !soon) return@mapNotNull null
        matches[event.id]?.firstOrNull { it.channel.key == key && (it.sure || it.score >= 150) }?.let { event to it }
    }
    return on.filter { it.second.how == MatchReason.ChannelName }.ifEmpty { on }.singleOrNull()?.first
}

/**
 * The next channel showing [game] after [failedKey]: its other copies (FHD, HD, SD) first, then the
 * other channels sure to be showing it. Never a channel named for another game.
 */
internal fun sameGameBackup(
    game: SportsEvent,
    failedKey: String,
    matches: Map<String, List<ChannelMatch>>,
    canTry: (LiveChannel) -> Boolean,
): LiveChannel? {
    val list = matches[game.id].orEmpty()
    fun named(found: List<ChannelMatch>) = found.filter { it.how == MatchReason.ChannelName }.map { it.channel.key }
    val namedElsewhere = matches.filterKeys { it != game.id }.values.flatMapTo(HashSet(), ::named) - named(list).toSet()
    val copyKey = list.firstOrNull { it.channel.key == failedKey }?.let { SportsMatcher.copyKey(it.channel) }
    val left = list.filter { it.channel.key != failedKey && canTry(it.channel) && it.channel.key !in namedElsewhere }
    val copies = left.filter { copyKey != null && SportsMatcher.copyKey(it.channel) == copyKey }
    val others = left.filter { (it.sure || it.score >= 150) && it !in copies }
    return (copies + others).firstOrNull()?.channel
}

/** A network hint or the nearest kickoff does not establish what the shared player is showing. */
internal fun playingEventId(
    playingKey: String?,
    events: List<SportsEvent>,
    matches: Map<String, List<ChannelMatch>>,
    now: Long,
    picked: String? = SportsLaunch.pickedGame(playingKey),
): String? {
    if (playingKey == null) return null
    var best = 0
    var result: String? = null
    for (event in events) {
        if (event.state != GameState.LIVE) continue
        if (event.id == picked) return event.id
        for (match in matches[event.id].orEmpty()) {
            if (match.channel.key != playingKey || !match.sure) continue
            val listing = match.program
            // Prefer a current listing to a named event feed. Ties between games are ambiguous.
            val rank = when {
                listing != null && (now < listing.startMs || now >= listing.stopMs) -> continue
                listing != null && match.how is MatchReason.Guide -> 2
                match.how == MatchReason.ChannelName || match.how is MatchReason.FromAddon -> 1
                else -> continue
            }
            if (rank > best) {
                best = rank
                result = event.id
            } else if (rank == best && result != event.id) {
                result = null
            }
        }
    }
    return result
}

internal data class SportsWindow(val key: String, val eventId: String?)

/** An explicit Sports tune keeps its controls, even for a league network without a game. */
internal fun resolveSportsWindow(
    key: String?,
    selection: SportsWindow?,
    events: List<SportsEvent>,
    matches: Map<String, List<ChannelMatch>>,
    now: Long,
): SportsWindow? {
    if (key == null) return null
    val chosen = selection?.takeIf { it.key == key }
    val game = playingEventId(key, events, matches, now, chosen?.eventId)
    return if (game != null || chosen != null) SportsWindow(key, game) else null
}

/**
 * The profile and channel Modern Home should keep playing from the Sports window, or null. Home takes
 * it only while the player's live channel is that one, so a highlights video or recording is left out.
 */
internal fun sportsHomeOffer(keep: Boolean, profileId: Int, channelKey: String?): Pair<Int, String>? =
    channelKey?.takeIf { keep }?.let { profileId to it }
