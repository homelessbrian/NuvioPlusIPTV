package com.nuvio.tv.livetv.sports

import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import org.json.JSONArray
import org.json.JSONObject

/** The sports the Sports page sorts everything into (the chips and the Pick Your Teams list). */
enum class Sport(@StringRes val labelRes: Int, val icon: String) {
    AMERICAN_FOOTBALL(R.string.iptv_sports_sport_american_football, "🏈"),
    BASKETBALL(R.string.iptv_sports_sport_basketball, "🏀"),
    HOCKEY(R.string.iptv_sports_sport_hockey, "🏒"),
    BASEBALL(R.string.iptv_sports_sport_baseball, "⚾"),
    FOOTBALL(R.string.iptv_sports_sport_football, "⚽"),
    RUGBY(R.string.iptv_sports_sport_rugby, "🏉"),
    FIGHTING(R.string.iptv_sports_sport_fighting, "🥊"),
    RACING(R.string.iptv_sports_sport_racing, "🏁"),
    GOLF(R.string.iptv_sports_sport_golf, "⛳"),
    TENNIS(R.string.iptv_sports_sport_tennis, "🎾"),
    CRICKET(R.string.iptv_sports_sport_cricket, "🏏"),
    DARTS(R.string.iptv_sports_sport_darts, "🎯"),
    SNOOKER(R.string.iptv_sports_sport_snooker, "🎱"),
    WRESTLING(R.string.iptv_sports_sport_wrestling, "💪"),
    AUSSIE_RULES(R.string.iptv_sports_sport_aussie_rules, "🏉"),
    VOLLEYBALL(R.string.iptv_sports_sport_volleyball, "🏐"),
    LACROSSE(R.string.iptv_sports_sport_lacrosse, "🥍"),
    GAELIC(R.string.iptv_sports_sport_gaelic, "☘️"),
    NETBALL(R.string.iptv_sports_sport_netball, "🤾"),
    HANDBALL(R.string.iptv_sports_sport_handball, "🤾"),
    OTHER(R.string.iptv_sports_sport_other, "🏅");

    /** Home team first with "v" (UK style) instead of away team first with "at" (US style). */
    val homeFirst: Boolean get() = this == FOOTBALL || this == RUGBY || this == CRICKET || this == AUSSIE_RULES || this == HANDBALL

    /** So many scores that a league followed whole only sends final scores as alerts (a followed team sends them all). */
    val leagueAlertsFinalOnly: Boolean get() = this == BASKETBALL || this == HANDBALL || this == NETBALL || this == AUSSIE_RULES
}

/** The score after a goal or play, its two sides in the order the teams are shown ([Sport.homeFirst]). */
internal fun Sport?.scoreText(away: String, home: String): String = if (this?.homeFirst == true) "$home–$away" else "$away–$home"

/** How a league's events look: two teams, or one event with many competitors (a race, a fight card). */
enum class LeagueKind { TEAMS, EVENT }

/**
 * One competition the Sports page knows about.
 *  - [espnPath]: its ESPN feed ("football/nfl"), or null for one found only in your guide.
 *  - [guideWords]: how guides usually name it, to find it in the TV guide.
 *  - [regions]: where it's shown and suggested by default ("US", "UK", "IE", "CA", "AU", "OTHER").
 */
data class League(
    val id: String,
    val sport: Sport,
    val name: String,
    val short: String,
    val espnPath: String? = null,
    val kind: LeagueKind = LeagueKind.TEAMS,
    val guideWords: List<String> = emptyList(),
    val regions: Set<String> = ALL_REGIONS,
    /** Usual length in minutes, for "ends about" times and the time bar. */
    val minutes: Int = 180,
    /** College sports: guides name the school ("Michigan"), not the nickname. */
    val schoolNames: Boolean = false,
    /** Extra ESPN query (college: every game, not only the ranked ones). */
    val espnQuery: String = "",
    /** A sport found only through the TV guide (darts, snooker…): these words in a live show's title. */
    val guideOnly: Boolean = false,
    /** sporting-events.org dataset for event dates (guide-only sports). */
    val fixtureSlug: String? = null,
    /** Badge color for the league tag. */
    val color: Long = 0xFF2A2F3A,
    /**
     * Guide-only shows that are live without saying so (wrestling's weekly shows: guides call
     * them "WWE SmackDown", not "Live: …"). Repeats and highlights are still left out.
     */
    val liveByDefault: Boolean = false,
    /** National teams (England, France, USA…): following one covers all their competitions. */
    val national: Boolean = false,
    /** Women's national teams: their own countries list (ESPN's England women aren't England men). */
    val women: Boolean = false
) {
    /** National leagues that share a countries list: same sport, men's or women's. */
    val nationalGroup: String get() = sport.name + if (women) "|w" else ""

    companion object {
        val ALL_REGIONS = setOf("US", "UK", "IE", "CA", "AU", "OTHER")
    }
}

/** A team (or athlete) as the feeds describe it. */
data class TeamInfo(
    val leagueId: String,
    val id: String,
    val name: String,
    val fullName: String,
    val abbr: String,
    val location: String?,
    val color: Long?,
    val altColor: Long?,
    val logo: String?,
    val record: String? = null
) {
    val key: String get() = "$leagueId:$id"
}

/** One side of a game: who, and the score when there is one. */
data class Side(
    val team: TeamInfo,
    val score: String?,
    val record: String?,
    val winner: Boolean,
    val home: Boolean,
    /** Score per quarter / period / inning / half. */
    val periods: List<String> = emptyList(),
    val collegeRank: Int? = null,
    val onOffense: Boolean = false
) {
    fun rankedName(name: String = team.name): String = collegeRank?.let { "#$it $name" } ?: name
}

enum class GameState { PRE, LIVE, POST, OFF }

/** One line of a race result or leaderboard: "1", "Kyle Larson", "-12" (golf) or null. */
data class Standing(val pos: String, val name: String, val detail: String?)

/** One session of a race weekend ("Practice 1", "Qualifying", "Race"), with its own time. */
data class EventSession(val label: String, val startMs: Long, val minutes: Int, val race: Boolean)

enum class EventSource { ESPN, GUIDE, FIXTURES }

data class SportsEvent(
    val id: String,
    val leagueId: String,
    val startMs: Long,
    /** False for events that come with a date only (no start time). */
    val hasTime: Boolean,
    val state: GameState,
    val title: String,
    val subtitle: String?,
    /** "3rd · 4:12", "72'", "Final", "Halftime"… (the start time is worked out on screen). */
    val status: String?,
    val away: Side?,
    val home: Side?,
    val broadcasts: List<String> = emptyList(),
    /** "DET ball · 2nd & 7 at CHI 38". */
    val situation: String? = null,
    val source: EventSource = EventSource.ESPN,
    /** Game progress from the game clock (0..1), when the feed gives it. */
    val progress: Float? = null,
    /** Guide events: the channels showing it (already known). */
    val guideHits: List<Pair<String, EpgProgram>> = emptyList(),
    /** ESPN's own id for the game (for its scoring plays). */
    val espnId: String? = null,
    /** Short note on event cards ("Day 4 of 7", "Main card"). */
    val note: String? = null,
    /** When it ends, when known (shows found in the guide). */
    val endMs: Long? = null,
    /** A name you follow that this show mentions ("Luke Littler"). */
    val word: String? = null,
    /** A race's finishing (or running) order, a golf leaderboard: position, name, detail. */
    val standings: List<Standing> = emptyList(),
    /** A few lines about the event (wrestling shows, from TheSportsDB). */
    val about: String? = null,
    /** A race weekend's sessions, in time order (the event itself is the next or live one). */
    val sessions: List<EventSession> = emptyList(),
    /** A status code for translation at display time. Null displays [status] as stored. */
    val statusCode: String? = null,
    /** A note code for translation at display time. Null displays [note] as stored. */
    val noteCode: String? = null,
    /** The session label for [noteCode] "race_session_live" / "race_next". */
    val noteArg: String? = null,
    /** The round number when the subtitle starts "Round N" (TheSportsDB games). */
    val round: Int? = null,
    /** The week number when the subtitle contains "Week N" (ESPN games). */
    val week: Int? = null,
    /** Loaded from the local scoreboard cache; not a fresh observation in this app session. Never serialized. */
    val restoredScore: Boolean = false,
) {
    val sides: List<Side> get() = listOfNotNull(away, home)
    val hasScore: Boolean get() = (state == GameState.LIVE || state == GameState.POST) && sides.size == 2 && sides.all { !it.score.isNullOrBlank() }

    /** The two sides in the order people say them: "Bears at Lions", "Liverpool v Man City". */
    fun ordered(sport: Sport): List<Side> = if (sport.homeFirst) listOfNotNull(home, away) else listOfNotNull(away, home)
}

/** A channel that's showing (or probably showing) an event, and why we think so. */
data class ChannelMatch(
    val channel: LiveChannel,
    val score: Int,
    /** Why this channel matches: a code, so the wording shown can be translated at display time. */
    val how: MatchReason,
    val program: EpgProgram?,
    val quality: String?,
    val catchup: Boolean,
    /** Original guide title in the saved match list, which omits full programme details. */
    val cachedGuideTitle: String? = null,
    /** Kept, but after every other channel: its guide names only one of the teams, or has moved on to something else. */
    val doubtful: Boolean = false
) {
    val sure: Boolean get() = score >= 80
}

/** The [ChannelMatch.doubtful] channels after the rest, whatever put them in this order. The same list when nothing moves. */
internal fun List<ChannelMatch>.doubtfulLast(): List<ChannelMatch> {
    val first = indexOfFirst { it.doubtful }
    if (first < 0 || (first until size).all { this[it].doubtful }) return this
    return filterNot { it.doubtful } + filter { it.doubtful }
}

/** Marks the channels in [movedOn] (by game) as doubtful, and puts them after the game's others. */
internal fun Map<String, List<ChannelMatch>>.withMovedOn(movedOn: Map<String, Set<String>>): Map<String, List<ChannelMatch>> {
    if (movedOn.isEmpty()) return this
    return mapValues { (id, list) ->
        val keys = movedOn[id] ?: return@mapValues list
        list.map { if (it.channel.key in keys && !it.doubtful) it.copy(doubtful = true) else it }.doubtfulLast()
    }
}

/** What kind of replay or highlight a video is (shared by add-on lists and official videos). */
enum class VideoKind(val englishLabel: String) {
    FULL_GAME("Full game"),
    REPLAY("Replay"),
    CONDENSED("Condensed"),
    CONDENSED_GAME("Condensed game"),
    RECAP("Recap"),
    HIGHLIGHTS("Highlights"),
    PLAY("Play");

    companion object {
        fun fromEnglishLabel(label: String): VideoKind? = entries.firstOrNull { it.englishLabel == label }
    }
}

/**
 * Why a channel matches a game, as a code — never translated text. The English wording is
 * only ever produced from it ([englishText], for diagnostics and old saved records) or
 * resolved to the current language where it is shown ([MatchReason.text]).
 */
sealed class MatchReason {
    /** Found in the guide: the show's title. */
    data class Guide(val title: String) : MatchReason()

    /** The channel's own name says it's the game. */
    object ChannelName : MatchReason()

    /** The network ESPN lists for the game. */
    data class ListedByEspn(val network: String) : MatchReason()

    /** A channel you picked for a network, league or team: what you picked it for. */
    data class YourChannel(val label: String) : MatchReason()

    /** A channel you picked for this game. */
    object YourPick : MatchReason()

    /** A channel straight from its league tile (not tied to a game). */
    object LeagueNetwork : MatchReason()

    /** A live stream from an add-on: the add-on's name. */
    data class FromAddon(val addon: String) : MatchReason()

    /** A replay or highlight: its kind, where it's from, and its length when known. */
    data class Video(val kind: VideoKind, val from: String, val clock: String?) : MatchReason()

    /** A reason from an old saved record that no code covers: shown as it was saved. */
    data class Legacy(val text: String) : MatchReason()

    /** The English wording, for diagnostics and old saved records. */
    fun englishText(): String = when (this) {
        is Guide -> "Guide: $title"
        ChannelName -> "Channel name"
        is ListedByEspn -> "$network listed by ESPN"
        is YourChannel -> "Your channel for $label"
        YourPick -> "Your pick"
        LeagueNetwork -> "League network"
        is FromAddon -> "From $addon"
        is Video -> listOfNotNull(kind.englishLabel, from, clock).joinToString(" · ")
        is Legacy -> text
    }

    /** The guide title that supports this match, when it has one. */
    fun guideEvidenceTitle(program: EpgProgram?): String? = when (this) {
        is Guide -> title
        is ListedByEspn -> program?.title
        else -> null
    }

    /** One line for saved records (matches.json, slot cache). Old English text still reads back. */
    fun encode(): String = when (this) {
        is Guide -> "g\u0001" + codeEsc(title)
        ChannelName -> "n"
        is ListedByEspn -> "e\u0001" + codeEsc(network)
        is YourChannel -> "y\u0001" + codeEsc(label)
        YourPick -> "p"
        LeagueNetwork -> "l"
        is FromAddon -> "f\u0001" + codeEsc(addon)
        is Video -> "v\u0001" + kind.name + "\u0001" + codeEsc(from) + "\u0001" + codeEsc(clock ?: "")
        is Legacy -> "x\u0001" + codeEsc(text)
    }

    companion object {
        private fun codeEsc(s: String): String = s.replace("\\", "\\\\").replace("\u0001", "\\u")

        private fun codeUnesc(s: String): String {
            if ('\\' !in s) return s
            val b = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (s[i + 1]) {
                        '\\' -> b.append('\\')
                        'u' -> b.append('\u0001')
                        else -> b.append(s[i + 1])
                    }
                    i += 2
                } else {
                    b.append(c)
                    i++
                }
            }
            return b.toString()
        }

        /** Reads [encode] output, or an old saved record's English reason text. */
        fun decode(s: String): MatchReason {
            if ('\u0001' in s) {
                val parts = s.split('\u0001')
                return when (parts[0]) {
                    "g" -> Guide(codeUnesc(parts.getOrElse(1) { "" }))
                    "n" -> ChannelName
                    "e" -> ListedByEspn(codeUnesc(parts.getOrElse(1) { "" }))
                    "y" -> YourChannel(codeUnesc(parts.getOrElse(1) { "" }))
                    "p" -> YourPick
                    "l" -> LeagueNetwork
                    "f" -> FromAddon(codeUnesc(parts.getOrElse(1) { "" }))
                    "v" -> Video(
                        runCatching { VideoKind.valueOf(parts.getOrElse(1) { "" }) }.getOrNull() ?: VideoKind.REPLAY,
                        codeUnesc(parts.getOrElse(2) { "" }),
                        codeUnesc(parts.getOrElse(3) { "" }).takeIf { it.isNotEmpty() }
                    )
                    "x" -> Legacy(codeUnesc(parts.getOrElse(1) { "" }))
                    else -> fromEnglish(s)
                }
            }
            return fromEnglish(s)
        }

        /** An old saved record's English reason text, read back as the same reason. */
        fun fromEnglish(text: String): MatchReason = when {
            text.startsWith("Guide: ") -> Guide(text.removePrefix("Guide: "))
            text == "Channel name" -> ChannelName
            text.endsWith(" listed by ESPN") -> ListedByEspn(text.removeSuffix(" listed by ESPN"))
            text.startsWith("Your channel for ") -> YourChannel(text.removePrefix("Your channel for "))
            text == "Your pick" -> YourPick
            text == "League network" -> LeagueNetwork
            text.startsWith("From ") -> FromAddon(text.removePrefix("From "))
            else -> parseVideo(text) ?: Legacy(text)
        }

        private fun parseVideo(text: String): Video? {
            val parts = text.split(" · ")
            if (parts.size < 2) return null
            val kind = VideoKind.fromEnglishLabel(parts[0]) ?: return null
            return Video(kind, parts[1], parts.getOrNull(2))
        }
    }
}

// ------------------------------------------------------------------ settings and follows

data class SportsSettings(
    val showInSidebar: Boolean = true,
    /** "" = from the TV's own country. */
    val region: String = "",
    val hideScores: Boolean = false,
    /** Score Delay: scores, clocks and results show this many seconds late, to match an IPTV stream's delay (0 = off). */
    val scoreDelaySeconds: Int = 30,
    val scoreOnInfoBar: Boolean = true,
    /** The game card in the top right corner while the full info panel is up (OK while watching). */
    val cornerCard: Boolean = true,
    /** The pin button on Live TV's info bar and the pinned scoreboards in the corner. */
    val pinnedScores: Boolean = true,
    /** Allow scoring alerts from other games during full-screen Live TV. */
    val goalPopups: Boolean = true,
    val bestChannelFirst: Boolean = true,
    /** Only set once someone picks a mode, so it syncs only then (the phone starts on Play immediately). */
    val gameAutoplayChoice: SportsAutoplayMode? = null,
    val gameAutoplayChecks: Int = SportsAutoplay.DEFAULT_CHECKS,
    val remindMyTeams: Boolean = true,
    /** Minutes before the start (0 = at the start). */
    val remindMinutes: Int = 15,
    /** When a reminder goes off: switch to the game by itself, about a minute before it starts. */
    val autoSwitch: Boolean = false,
    val scoringAlerts: Boolean = false,
    /** With [scoringAlerts]: also for every game of the leagues you follow whole, not only your teams. */
    val leagueAlerts: Boolean = false,
    /** Leave out games none of your channels show (games of teams you follow always show). */
    val onlyOnMyChannels: Boolean = false,
    /** Channels in groups you've hidden from Live TV still count for games (hidden channels and playlists stay out). */
    val includeHiddenGroups: Boolean = false,
    /** The video window on the Sports page (games play there; off: the full-width layout). */
    val videoWindow: Boolean = true,
    /** Game rows as flat text cards (MuiPlainCard), the quickest to draw. */
    val plainGameRows: Boolean = false,
    /** Moving between games goes in one step instead of sliding. */
    val jumpBetweenCards: Boolean = false,
    /** The betting line on game cards and game pages ("KC -3.5", see [SportsSpreads]). */
    val showSpread: Boolean = false,
    /** The look of the match cards: "split" (the default), "color_fade", "stacked" or "tiles" (see CardStyle). */
    val cardDesign: String = "split",
    /** Leagues taken off the Sports page. */
    val hiddenLeagues: Set<String> = emptySet(),
    /** Your own order of the leagues inside each sport (Edit League List, hold OK): league ids, first first. */
    val leagueOrder: List<String> = emptyList(),
    /** A network as ESPN names it (lowercase) -> the channel you picked for it. */
    val networkChannels: Map<String, String> = emptyMap(),
    /** Event id -> "channelKey|startMs": the channel you picked for that game. */
    val eventChannels: Map<String, String> = emptyMap(),
    /** "eventId|channelKey": channels you said aren't showing that game. */
    val blocked: Set<String> = emptySet(),
    /** A team ("family|team id", see [SportsCatalog.teamFamily]) -> the channel for all its games (a team's own sports network). */
    val teamChannels: Map<String, String> = emptyMap(),
    /** A competition (league id: Formula 1, PGA Tour…) -> the channel that shows all of its events. */
    val leagueChannels: Map<String, String> = emptyMap(),
    /** Channel groups (lowercase names) whose channels go to the top of every game's list. */
    val preferredGroups: Set<String> = emptySet(),
    /** "Channels from" on the game page ("" = all; see [ChannelRegions]). */
    val channelRegion: String = "",
    /** League Networks: a network's id (see [LeagueNetworks]) -> the channel you picked for it. */
    val leagueNetworkChannels: Map<String, String> = emptyMap(),
    /** A finished game's page lists highlights, recaps and single plays (off: replays only). */
    val showHighlights: Boolean = true,
    /** A finished game's page lists condensed games. */
    val showCondensed: Boolean = true,
    /** The person's own TheSportsDB API key (Sports artwork). Empty: the build's key, else the shared demo key. */
    val tsdbKey: String = "",
    /** Automatically check the open game's channels. Each check uses a provider connection. */
    val autoCheckChannels: Boolean = false,
    /** Allow an automatic channel check while another stream is open. */
    val checkChannelsDuringPlayback: Boolean = false
) {
    /** What OK on a live game does on this TV: Off until a mode is picked. */
    val gameAutoplay: SportsAutoplayMode get() = gameAutoplayChoice ?: SportsAutoplayMode.OFF

    fun toJson(): String = JSONObject()
        .put("showInSidebar", showInSidebar)
        .put("region", region)
        .put("hideScores", hideScores)
        .put("scoreDelaySeconds", scoreDelaySeconds)
        .put("scoreOnInfoBar", scoreOnInfoBar)
        .put("cornerCard", cornerCard)
        .put("pinnedScores", pinnedScores)
        .put("goalPopups", goalPopups)
        .put("bestChannelFirst", bestChannelFirst)
        .apply { gameAutoplayChoice?.let { put("gameAutoplay", it.name) } }.put("gameAutoplayChecks", gameAutoplayChecks)
        .put("autoCheckChannels", autoCheckChannels)
        .put("checkChannelsDuringPlayback", checkChannelsDuringPlayback)
        .put("remindMyTeams", remindMyTeams)
        .put("remindMinutes", remindMinutes)
        .put("autoSwitch", autoSwitch)
        .put("scoringAlerts", scoringAlerts)
        .put("leagueAlerts", leagueAlerts)
        .put("onlyMyChannels", onlyOnMyChannels)
        .put("includeHiddenGroups", includeHiddenGroups)
        .put("videoWindow", videoWindow)
        .put("plainGameRows", plainGameRows)
        .put("jumpBetweenCards", jumpBetweenCards)
        .put("showSpread", showSpread)
        .put("cardDesign", cardDesign)
        .put("hiddenLeagues", JSONArray(hiddenLeagues.toList()))
        .put("leagueOrder", JSONArray(leagueOrder))
        .put("networkChannels", JSONObject(networkChannels as Map<*, *>))
        .put("eventChannels", JSONObject(eventChannels as Map<*, *>))
        .put("blocked", JSONArray(blocked.toList()))
        .put("teamChannels", JSONObject(teamChannels as Map<*, *>))
        .put("leagueChannels", JSONObject(leagueChannels as Map<*, *>))
        .put("preferredGroups", JSONArray(preferredGroups.toList()))
        .put("channelRegion", channelRegion)
        .put("leagueNetworkChannels", JSONObject(leagueNetworkChannels as Map<*, *>))
        .put("showHighlights", showHighlights)
        .put("showCondensed", showCondensed)
        .put("tsdbKey", tsdbKey)
        .toString()

    companion object {
        fun fromJson(raw: String?): SportsSettings {
            if (raw.isNullOrBlank()) return SportsSettings()
            return runCatching {
                val o = JSONObject(raw)
                val d = SportsSettings()
                SportsSettings(
                    showInSidebar = o.optBoolean("showInSidebar", d.showInSidebar),
                    region = o.optString("region", ""),
                    hideScores = o.optBoolean("hideScores", d.hideScores),
                    scoreDelaySeconds = o.optInt("scoreDelaySeconds", d.scoreDelaySeconds).coerceAtLeast(0),
                    scoreOnInfoBar = o.optBoolean("scoreOnInfoBar", d.scoreOnInfoBar),
                    cornerCard = o.optBoolean("cornerCard", d.cornerCard),
                    pinnedScores = o.optBoolean("pinnedScores", d.pinnedScores),
                    goalPopups = o.optBoolean("goalPopups", d.goalPopups),
                    bestChannelFirst = o.optBoolean("bestChannelFirst", d.bestChannelFirst),
                    gameAutoplayChoice = SportsAutoplayMode.entries.firstOrNull { it.name == o.optString("gameAutoplay") },
                    gameAutoplayChecks = SportsAutoplay.checkCount(o.optInt("gameAutoplayChecks", d.gameAutoplayChecks)),
                    autoCheckChannels = o.optBoolean("autoCheckChannels", d.autoCheckChannels),
                    checkChannelsDuringPlayback = o.optBoolean("checkChannelsDuringPlayback", d.checkChannelsDuringPlayback),
                    remindMyTeams = o.optBoolean("remindMyTeams", d.remindMyTeams),
                    remindMinutes = o.optInt("remindMinutes", d.remindMinutes),
                    autoSwitch = o.optBoolean("autoSwitch", d.autoSwitch),
                    scoringAlerts = o.optBoolean("scoringAlerts", d.scoringAlerts),
                    leagueAlerts = o.optBoolean("leagueAlerts", d.leagueAlerts),
                    // Saved under a new name: the old one was on for everyone by default, so it starts off.
                    onlyOnMyChannels = o.optBoolean("onlyMyChannels", d.onlyOnMyChannels),
                    includeHiddenGroups = o.optBoolean("includeHiddenGroups", d.includeHiddenGroups),
                    videoWindow = o.optBoolean("videoWindow", d.videoWindow),
                    plainGameRows = o.optBoolean("plainGameRows", d.plainGameRows),
                    jumpBetweenCards = o.optBoolean("jumpBetweenCards", d.jumpBetweenCards),
                    showSpread = o.optBoolean("showSpread", d.showSpread),
                    cardDesign = o.optString("cardDesign", d.cardDesign).ifBlank { d.cardDesign },
                    hiddenLeagues = o.optJSONArray("hiddenLeagues").strings().toSet(),
                    leagueOrder = o.optJSONArray("leagueOrder").strings(),
                    networkChannels = o.optJSONObject("networkChannels").stringMap(),
                    eventChannels = o.optJSONObject("eventChannels").stringMap(),
                    blocked = o.optJSONArray("blocked").strings().toSet(),
                    teamChannels = o.optJSONObject("teamChannels").stringMap(),
                    leagueChannels = o.optJSONObject("leagueChannels").stringMap(),
                    preferredGroups = o.optJSONArray("preferredGroups").strings().toSet(),
                    channelRegion = o.optString("channelRegion", ""),
                    leagueNetworkChannels = o.optJSONObject("leagueNetworkChannels").stringMap(),
                    showHighlights = o.optBoolean("showHighlights", d.showHighlights),
                    showCondensed = o.optBoolean("showCondensed", d.showCondensed),
                    tsdbKey = o.optString("tsdbKey", "")
                )
            }.getOrDefault(SportsSettings())
        }
    }
}

/** A team you follow, with enough saved to show it before the feeds have loaded. */
data class FollowedTeam(
    val leagueId: String,
    val teamId: String,
    val name: String,
    val abbr: String,
    val color: Long?,
    val logo: String?
) {
    val key: String get() = "$leagueId:$teamId"
}

/** "Remind me" on a game. */
/** [autoSwitch]: switch to the game when it starts (null: as Sports settings say). */
data class SportsReminder(val eventId: String, val title: String, val startMs: Long, val autoSwitch: Boolean? = null)

/** A single game you asked score alerts for (its scores and the final result), without following its teams. */
data class GameAlertPick(val eventId: String, val leagueId: String, val startMs: Long)

data class SportsFollows(
    val teams: List<FollowedTeam> = emptyList(),
    /** Whole leagues (every game), by league id. */
    val leagues: Set<String> = emptySet(),
    /** Names to look for in the guide ("Luke Littler"). */
    val words: List<String> = emptyList(),
    val reminders: List<SportsReminder> = emptyList(),
    /** True once Pick Your Teams has been seen (it opens by itself the first time otherwise). */
    val setUp: Boolean = false,
    /** True once the card designs have been shown (Sports opens with them once). */
    val cardStyleAsked: Boolean = false,
    /** Leagues with their own button in the Sports top bar (and a row under My Teams), in order. */
    val pins: List<String> = emptyList(),
    /** Leagues taken off the top bar (not added back by themselves when you follow a team there). */
    val unpinned: Set<String> = emptySet(),
    /**
     * The order of My Sports' rows (Arrange My Sports): "t:" + a team's key, "l:" + a league id,
     * "w:" + a name. Rows not in it (followed since) go after, in the order they were followed.
     */
    val order: List<String> = emptyList(),
    /** Single games with score alerts on (Score alerts on the game page). */
    val alertGames: List<GameAlertPick> = emptyList(),
    val excludedGuideTitles: List<String> = emptyList(),
    /** Which event cards a league shows; an absent choice keeps both sources. */
    val listingSources: Map<String, SportsListingSource> = emptyMap()
) {
    val isEmpty: Boolean get() = teams.isEmpty() && leagues.isEmpty() && words.isEmpty() && pins.isEmpty()

    fun listingSource(leagueId: String): SportsListingSource = listingSources[leagueId] ?: SportsListingSource.BOTH

    fun withListingSource(leagueId: String, source: SportsListingSource): SportsFollows = when {
        leagueId.isBlank() -> this
        source == SportsListingSource.BOTH -> copy(listingSources = listingSources - leagueId)
        else -> copy(listingSources = listingSources + (leagueId to source))
    }

    /**
     * Following [teamId]: in its own league, and in every competition it plays in (a football
     * club's id is the same in the Premier League, the Champions League and the cups; a country's
     * in the World Cup, qualifiers and friendlies).
     */
    fun followsTeam(leagueId: String, teamId: String?): Boolean {
        if (teamId == null) return false
        val family = SportsCatalog.teamFamily(leagueId)
        return teams.any { it.teamId == teamId && (it.leagueId == leagueId || SportsCatalog.teamFamily(it.leagueId) == family) }
    }

    /** Followed whole ("Follow every game"). That's saved as the league's pin; [leagues] is the older switch. */
    fun followsWholeLeague(leagueId: String): Boolean = leagueId in pins || leagueId in leagues

    /** Whether Scoring Alerts cover [teamId] in [leagueId]: a team you follow or, with [leagues] ([SportsSettings.leagueAlerts]), every game of the league. */
    fun alertsFor(leagueId: String, teamId: String?, leagues: Boolean): Boolean = (leagues && followsWholeLeague(leagueId)) || followsTeam(leagueId, teamId)

    /**
     * Whether each score of [teamId] in [league] is an alert. A league followed whole in a
     * high-scoring sport ([Sport.leagueAlertsFinalOnly]) only sends final scores; a team you follow sends them all.
     */
    fun everyScoreAlertsFor(league: League, teamId: String?, leagues: Boolean): Boolean =
        followsTeam(league.id, teamId) || (leagues && !league.sport.leagueAlertsFinalOnly && followsWholeLeague(league.id))

    /** The followed team [team] is, if any. */
    fun followedTeam(team: TeamInfo): FollowedTeam? {
        val family = SportsCatalog.teamFamily(team.leagueId)
        return teams.firstOrNull { it.teamId == team.id && (it.leagueId == team.leagueId || SportsCatalog.teamFamily(it.leagueId) == family) }
    }

    internal fun withExcludedGuideTitle(previous: String?, value: String): SportsFollows {
        val title = value.trim()
        val key = SportsGuideTitleExclusions.key(title)
        if (key.isEmpty() || excludedGuideTitles.any { it != previous && SportsGuideTitleExclusions.key(it) == key }) return this
        val titles = if (previous == null) excludedGuideTitles + title else excludedGuideTitles.map { if (it == previous) title else it }
        return copy(excludedGuideTitles = titles)
    }

    internal fun withoutExcludedGuideTitle(title: String) = copy(excludedGuideTitles = excludedGuideTitles - title)

    fun toJson(): String = JSONObject()
        .put("teams", JSONArray().also { a ->
            teams.forEach { t ->
                a.put(JSONObject().put("l", t.leagueId).put("id", t.teamId).put("n", t.name).put("a", t.abbr)
                    .put("c", t.color ?: JSONObject.NULL).put("logo", t.logo ?: ""))
            }
        })
        .put("leagues", JSONArray(leagues.toList()))
        .put("words", JSONArray(words))
        .put("excludedGuideTitles", JSONArray(excludedGuideTitles))
        .put("reminders", JSONArray().also { a ->
            reminders.forEach { r -> a.put(JSONObject().put("e", r.eventId).put("t", r.title).put("s", r.startMs).also { o -> r.autoSwitch?.let { o.put("a", it) } }) }
        })
        .put("setUp", setUp)
        .put("cardStyleAsked", cardStyleAsked)
        .put("pins", JSONArray(pins))
        .put("unpinned", JSONArray(unpinned.toList()))
        .put("order", JSONArray(order))
        .put("alertGames", JSONArray().also { a ->
            alertGames.forEach { g -> a.put(JSONObject().put("e", g.eventId).put("l", g.leagueId).put("s", g.startMs)) }
        })
        .also { o ->
            if (listingSources.isNotEmpty()) o.put("listingSources", JSONObject().also { sources ->
                listingSources.forEach { (id, source) -> if (id.isNotBlank()) sources.put(id, source.name) }
            })
        }
        .toString()

    companion object {
        fun fromJson(raw: String?): SportsFollows {
            if (raw.isNullOrBlank()) return SportsFollows()
            return runCatching {
                val o = JSONObject(raw)
                val teams = o.optJSONArray("teams")?.let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val t = a.optJSONObject(i) ?: return@mapNotNull null
                        FollowedTeam(
                            leagueId = t.optString("l"), teamId = t.optString("id"), name = t.optString("n"),
                            abbr = t.optString("a"),
                            color = if (t.isNull("c")) null else t.optLong("c"),
                            logo = t.optString("logo").ifBlank { null }
                        )
                    }
                }.orEmpty()
                val reminders = o.optJSONArray("reminders")?.let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        val r = a.optJSONObject(i) ?: return@mapNotNull null
                        SportsReminder(r.optString("e"), r.optString("t"), r.optLong("s"), if (r.has("a")) r.optBoolean("a") else null)
                    }
                }.orEmpty()
                SportsFollows(
                    teams = teams,
                    leagues = emptySet(),
                    words = o.optJSONArray("words").strings(),
                    excludedGuideTitles = SportsGuideTitleExclusions.unique(o.optJSONArray("excludedGuideTitles").strings()),
                    reminders = reminders,
                    setUp = o.optBoolean("setUp", false),
                    cardStyleAsked = o.optBoolean("cardStyleAsked", false),
                    // "Every game" leagues (from before there was one Follow) are followed leagues now.
                    pins = (o.optJSONArray("pins").strings() + o.optJSONArray("leagues").strings()).distinct(),
                    unpinned = o.optJSONArray("unpinned").strings().toSet(),
                    order = o.optJSONArray("order").strings(),
                    alertGames = o.optJSONArray("alertGames")?.let { a ->
                        (0 until a.length()).mapNotNull { i ->
                            val g = a.optJSONObject(i) ?: return@mapNotNull null
                            GameAlertPick(g.optString("e").ifBlank { return@mapNotNull null }, g.optString("l"), g.optLong("s"))
                        }
                    }.orEmpty(),
                    listingSources = o.optJSONObject("listingSources")?.let { sources ->
                        sources.keys().asSequence().mapNotNull { id ->
                            val value = sources.opt(id) as? String
                            val source = SportsListingSource.entries.firstOrNull { it.name == value }
                            if (id.isBlank() || source == null) null else id to source
                        }.toMap()
                    }.orEmpty()
                )
            }.getOrDefault(SportsFollows())
        }
    }
}

internal fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).ifBlank { null } }

internal fun JSONObject?.stringMap(): Map<String, String> =
    if (this == null) emptyMap() else keys().asSequence().associateWith { optString(it) }

/** One of your saved channel links (Settings → Sports → Your Channel Links). */
data class ChannelLink(
    val kind: Kind,
    /** The saved key: network name, "family|team id", league id or game id. */
    val key: String,
    val label: String,
    /** null: that channel isn't in your playlists any more. */
    val channelName: String?
) {
    enum class Kind(@StringRes val headingRes: Int) { NETWORK(R.string.iptv_sports_link_networks), TEAM(R.string.iptv_sports_link_teams), LEAGUE(R.string.iptv_sports_link_leagues), GAME(R.string.iptv_sports_link_games) }

    companion object {
        private val WORDS = setOf("plus", "one", "two", "news", "golf", "the", "and", "of", "sport", "sports", "main", "max", "box", "arena", "now", "play", "live")

        /** A network as saved (lowercase) back into a readable name: "espn plus" -> "ESPN Plus". */
        fun networkLabel(n: String): String = n.split(' ').filter { it.isNotBlank() }.joinToString(" ") { w ->
            when {
                w.any { it.isDigit() } && w.length <= 4 -> w.uppercase()
                w.length <= 4 && w !in WORDS -> w.uppercase()
                else -> w.replaceFirstChar { it.uppercase() }
            }
        }
    }
}
