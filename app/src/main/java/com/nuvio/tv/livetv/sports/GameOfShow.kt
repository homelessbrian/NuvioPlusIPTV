package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgProgram

/**
 * Which game a show in the guide is, for the places that show a game card where a movie or a series has its poster
 * (the guide, the overlay, the play bar, search, Recordings). Only games the Sports pages know of, and only when it's
 * clear which one: no card is better than another game's card.
 */
internal object GameOfShow {
    private const val MIN = 60_000L
    private val GAME_WORDS = listOf("vs", "game", "basketball", "football", "hockey", "baseball", "soccer")

    /**
     * The game [p] on [channelKey] is, or null. [live]: the games on now by channel; [matches]: the channels found for
     * each game. A game no channel was found for still counts when the listing itself names both teams.
     */
    fun find(
        channelKey: String?, p: EpgProgram, known: List<SportsEvent>, matches: Map<String, List<ChannelMatch>>,
        live: Map<String, SportsEvent>, now: Long,
    ): SportsEvent? {
        val key = channelKey?.let(ChannelPlacement::baseKeyOf)
        if (p.isLive(now) && channelKey != null) (live[channelKey] ?: live[key])?.let { return it }
        val near = known.filter { it.hasTime && it.state != GameState.OFF && sameTime(it, p) }
        if (near.isEmpty()) return null
        val found = if (key == null) emptyList() else near.filter { ev ->
            matches[ev.id].orEmpty().any { m ->
                ChannelPlacement.baseKeyOf(m.channel.key) == key && m.sure && !m.doubtful &&
                    (m.how is MatchReason.YourPick || SportsMatcher.couldBeGame(ev, p))
            }
        }
        val text = words(p)
        val named = near.filter { it.sides.size == 2 && names(it, text) }
        // Both signs point at the same game, or only one of them says anything.
        (found.filter { it in named }.ifEmpty { named }).singleOrNull()?.let { return it }
        return if (named.isEmpty()) found.singleOrNull() else null
    }

    /**
     * Whether [p] is [ev]'s airing: it starts from an hour before the game to ten minutes after its start, and is
     * still on once the game is under way. A replay on another day, or the show before the game, isn't.
     */
    fun sameTime(ev: SportsEvent, p: EpgProgram): Boolean =
        p.startMs >= ev.startMs - 60 * MIN && p.startMs <= ev.startMs + 10 * MIN && p.stopMs >= ev.startMs + 45 * MIN

    private fun words(p: EpgProgram): String =
        SportsCatalog.norm(listOfNotNull(p.title, p.englishTitle, p.episode, p.description).joinToString(" "))

    /** Both teams are in the listing's words, and it's a sports listing (the news can name two teams too). */
    private fun names(ev: SportsEvent, text: String): Boolean {
        fun said(word: String) = word.isNotBlank() && SportsCatalog.hasWord(text, SportsCatalog.norm(word).trim())
        val league = SportsCatalog.league(ev.leagueId)
        val leagueSaid = league != null && (league.guideWords + league.short + league.name).any(::said)
        if (!leagueSaid && GAME_WORDS.none(::said)) return false
        return ev.sides.all { s ->
            // "Dallas" alone is a team in several leagues: only when the listing names this one.
            listOfNotNull(s.team.name, s.team.fullName, s.team.location.takeIf { leagueSaid })
                .map { SportsCatalog.norm(it).trim() }.any { it.length >= 3 && SportsCatalog.hasWord(text, it) }
        }
    }
}
