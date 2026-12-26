package com.nuvio.tv.livetv.calendar

import androidx.annotation.StringRes
import com.nuvio.tv.R
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** A show (or movie) whose bell is rung: it's on the Calendar and gets a card on Home when it's out. */
@Immutable
data class CalendarFollow(
    /** Nuvio's id for it (usually the IMDb id, "tt…"). */
    val id: String,
    /** "series" or "movie". */
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val imdbId: String? = null,
    val addonBaseUrl: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    /** [TYPE_AIRING]: a movie in your Live TV guide, on this channel at this time. */
    val channelKey: String? = null,
    val channelName: String? = null,
    val startMs: Long = 0L,
    val stopMs: Long = 0L
) {
    val isAiring: Boolean get() = type == TYPE_AIRING

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("type", type).put("name", name)
        .put("poster", poster ?: "").put("background", background ?: "")
        .put("imdb", imdbId ?: "").put("addon", addonBaseUrl ?: "").put("at", addedAt)
        .put("ch", channelKey ?: "").put("chName", channelName ?: "").put("start", startMs).put("stop", stopMs)

    companion object {
        fun fromJson(o: JSONObject) = CalendarFollow(
            id = o.optString("id"),
            type = o.optString("type", "series"),
            name = o.optString("name"),
            poster = o.optString("poster").ifBlank { null },
            background = o.optString("background").ifBlank { null },
            imdbId = o.optString("imdb").ifBlank { null },
            addonBaseUrl = o.optString("addon").ifBlank { null },
            addedAt = o.optLong("at", 0L),
            channelKey = o.optString("ch").ifBlank { null },
            channelName = o.optString("chName").ifBlank { null },
            startMs = o.optLong("start", 0L),
            stopMs = o.optLong("stop", 0L)
        )

        /** A movie airing in your Live TV guide (its bell puts that airing on the Calendar). */
        const val TYPE_AIRING = "airing"

        fun airingId(channelKey: String, startMs: Long) = "air|$channelKey|$startMs"

        fun decode(raw: String?): List<CalendarFollow> = runCatching {
            if (raw.isNullOrBlank()) return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::fromJson) }.filter { it.id.isNotBlank() }
        }.getOrDefault(emptyList())

        fun encode(list: List<CalendarFollow>): String = JSONArray(list.map { it.toJson() }).toString()
    }
}

/**
 * A show (or movie) on the Calendar's Following tab: one whose bell you rang, or one followed for
 * you (what you're watching, your Library, your Trakt / Simkl / MDBList lists), and why.
 */
@Immutable
data class CalendarFollowing(val follow: CalendarFollow, val reasons: Set<CalendarReason>) {
    val bell: Boolean get() = CalendarReason.BELL in reasons

    /** Why it's followed, for its card ("WATCHING"); null for a bell (the card shows the bell). */
    val why: String?
        get() = when {
            bell -> null
            CalendarReason.WATCHING in reasons -> "WATCHING"
            CalendarReason.LIBRARY in reasons -> "LIBRARY"
            CalendarReason.LISTS in reasons -> "YOUR LISTS"
            else -> null
        }
}

/** A show taken off the Calendar (Hold OK → Hide). */
@Immutable
data class CalendarHidden(val id: String, val name: String) {
    companion object {
        fun decode(raw: String?): List<CalendarHidden> = runCatching {
            if (raw.isNullOrBlank()) return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { CalendarHidden(it.optString("id"), it.optString("name")) }
            }.filter { it.id.isNotBlank() }
        }.getOrDefault(emptyList())

        fun encode(list: List<CalendarHidden>): String =
            JSONArray(list.map { JSONObject().put("id", it.id).put("name", it.name) }).toString()
    }
}

enum class CalendarKind { EPISODE, MOVIE,
    /** A game for a team you follow in Sports. */
    GAME }

/** Tags beside an entry. */
enum class CalendarTag(@StringRes val label: Int) {
    NEW(R.string.iptv_rec_new_badge),
    SERIES_PREMIERE(R.string.iptv_code_series_premiere),
    SEASON_PREMIERE(R.string.iptv_code_season_premiere),
    SEASON_FINALE(R.string.iptv_code_season_finale),
    SERIES_FINALE(R.string.iptv_code_series_finale),
    IN_THEATERS(R.string.iptv_code_in_theaters),
    AT_HOME(R.string.iptv_code_at_home),
    ON_DISC(R.string.iptv_code_on_disc),
    ON_TV(R.string.msp_on_tv)
}

/** A channel in your Live TV guide showing this episode. */
@Immutable
data class CalendarGuideHit(
    val channelKey: String,
    val channelName: String,
    val channelLogo: String?,
    val startMs: Long,
    val stopMs: Long,
    val title: String,
    /** The playlist it's from. */
    val playlist: String? = null,
    val catchup: Boolean = false,
    /** Airs well after the episode's first airing (a West Coast feed). */
    val later: Boolean = false,
    val favorite: Boolean = false,
    /** The channel you set for this show yourself. */
    val mine: Boolean = false,
    /** The channel's group in your playlist ("US | Entertainment"): tells same-named channels apart. */
    val group: String? = null,
    /** The guide's episode number says it's this very episode (not a rerun). */
    val confirmed: Boolean = false
)

/** A team in a game on the Calendar. */
@Immutable
data class CalendarTeam(
    val name: String,
    /** Short name ("NYY"). */
    val abbr: String?,
    val logo: String?,
    /** The team's colour (0xAARRGGBB), when Sports knows it. */
    val color: Long? = null,
    val score: String? = null
)

/**
 * A Live TV plan made on the Calendar, for an episode that isn't in your guide yet:
 *  - [RECORD] / [REMIND]: that episode, set the moment it shows up in your guide;
 *  - [SERIES]: every new episode of the show, recorded as each one shows up in your guide
 *    (only new ones: repeats and old episodes aren't).
 */
@Immutable
data class CalendarPlan(
    /** The episode's Calendar key ("ep|tt…|2|5"), or "series|<show id>". */
    val id: String,
    val kind: String,
    val contentId: String,
    val title: String,
    val network: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val airMs: Long? = null,
    /** SERIES: the airings it has set to record ("channelKey|startMs"). */
    val done: List<String> = emptyList(),
    val addedAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind).put("content", contentId).put("title", title).put("net", network ?: "")
        .put("s", season ?: -1).put("e", episode ?: -1).put("air", airMs ?: 0L).put("done", JSONArray(done)).put("at", addedAt)

    companion object {
        const val RECORD = "record"
        const val REMIND = "remind"
        const val SERIES = "series"

        fun seriesId(contentId: String) = "series|$contentId"

        fun fromJson(o: JSONObject) = CalendarPlan(
            id = o.optString("id"),
            kind = o.optString("kind"),
            contentId = o.optString("content"),
            title = o.optString("title"),
            network = o.optString("net").ifBlank { null },
            season = o.optInt("s", -1).takeIf { it >= 0 },
            episode = o.optInt("e", -1).takeIf { it >= 0 },
            airMs = o.optLong("air", 0L).takeIf { it > 0 },
            done = o.optJSONArray("done")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty(),
            addedAt = o.optLong("at", 0L)
        )

        fun decode(raw: String?): List<CalendarPlan> = runCatching {
            if (raw.isNullOrBlank()) return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::fromJson) }.filter { it.id.isNotBlank() }
        }.getOrDefault(emptyList())

        fun encode(list: List<CalendarPlan>): String = JSONArray(list.map { it.toJson() }).toString()
    }
}

/** Where an entry stands with Live TV, for its badges and menu. */
@Immutable
data class CalendarLiveStatus(
    /** Set to record (on one of its channels). */
    val recording: Boolean = false,
    /** Every new episode of the show is being recorded (the Calendar's plan, or a series recording in the guide). */
    val series: Boolean = false,
    /** A reminder is set for it. */
    val reminder: Boolean = false,
    /** To record / remind the moment it shows up in your guide. */
    val waitRecord: Boolean = false,
    val waitRemind: Boolean = false,
    /** A finished recording of it (its id). */
    val recordedId: String? = null
)

/** Why an entry is on your Calendar. */
enum class CalendarReason { BELL, LIBRARY, WATCHING, AIRING_TODAY, TEAM,
    /** Nuvio's own Calendar follows it (your Trakt / Simkl / MDBList lists, Continue Watching). */
    LISTS }

@Immutable
data class CalendarEntry(
    /** Unique per entry. */
    val key: String,
    val kind: CalendarKind,
    /** Nuvio's id for the show or movie (IMDb "tt…" when known). */
    val contentId: String,
    /** "series" or "movie". */
    val type: String,
    val title: String,
    val poster: String?,
    val background: String?,
    val addonBaseUrl: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** The last episode when several come out together (a whole season at once). */
    val lastEpisode: Int? = null,
    val episodeTitle: String? = null,
    val episodeImage: String? = null,
    /** When it airs for you (null: only the day is known): on your guide's channel when it's found there. */
    val airMs: Long? = null,
    /** TV episodes: the time TVmaze gives (its first airing, usually the East Coast). */
    val listedAirMs: Long? = null,
    /** TV episodes: the time to show when it isn't in your guide (West Coast: the delayed airing). */
    val plainAirMs: Long? = null,
    /** The day it airs in your time zone. */
    val day: LocalDate,
    /** The network or streaming service. */
    val network: String? = null,
    /** On a streaming service (no air time). */
    val streaming: Boolean = false,
    val tags: List<CalendarTag> = emptyList(),
    /** Movies: the other release ("In theaters Oct 2"). */
    val note: String? = null,
    val reasons: Set<CalendarReason> = emptySet(),
    /** You've watched it. */
    val watched: Boolean = false,
    /** You haven't reached it yet: its title and picture are hidden. */
    val spoiler: Boolean = false,
    val runtimeMin: Int? = null,
    val guide: CalendarGuideHit? = null,
    /** Every channel in your guide showing it, best first ([guide] is the one used by default). */
    val guideOptions: List<CalendarGuideHit> = emptyList(),
    /** What it's about (the episode's summary, the movie's overview). */
    val description: String? = null,
    /** Games: the Sports page's id for it, the league, and the score or state ("Final · 3–2", "Live · 2nd"). */
    val eventId: String? = null,
    val league: String? = null,
    val score: String? = null,
    val live: Boolean = false,
    /** Games: both teams, in the order they're written (away first for most sports). */
    val teams: List<CalendarTeam> = emptyList()
) {
    val episodeCode: String?
        get() = if (season == null || episode == null) null else buildString {
            append("S$season · E$episode")
            if (lastEpisode != null && lastEpisode > episode) append("–E$lastEpisode")
        }

    /** Nuvio's id for this episode ("tt123:2:5"). */
    val videoId: String?
        get() = if (season != null && episode != null && contentId.startsWith("tt")) "$contentId:$season:$episode" else null

    val followed: Boolean get() = CalendarReason.BELL in reasons
}

/** What the Calendar shows. */
@Immutable
data class CalendarState(
    val entries: List<CalendarEntry> = emptyList(),
    /** Still looking up shows. */
    val loading: Boolean = false,
    /** Shows looked up so far / in all (while loading). */
    val progress: Pair<Int, Int>? = null,
    val updatedAt: Long = 0L,
    /** Shows on the Calendar (bells, Library and what you're watching). */
    val showCount: Int = 0,
    val problem: String? = null
)

/** One show's next episode, for its details page. */
@Immutable
data class CalendarShowInfo(
    val next: CalendarEntry?,
    /** "Ended", "Returning series"… (when there's no next episode). */
    val status: String?,
    /** All upcoming episodes by (season, episode) -> when, for the episode list. */
    val upcoming: Map<Pair<Int, Int>, Long> = emptyMap()
)

/** The side menu's pages that can be moved or taken off (Settings → Menu & Features). */
object SideMenuPages {
    const val HOME = "home"
    const val SEARCH = "search"
    const val LIBRARY = "library"
    const val CALENDAR = "calendar"
    const val LIVE_TV = "livetv"
    const val RECORDINGS = "recordings"
    const val SPORTS = "sports"
    const val ON_DEMAND = "ondemand"
    const val DISCOVER = "discover"
    const val DOWNLOADS = "downloads"
    const val VIDEOS = "videos"
    const val MUSIC = "music"

    val DEFAULT_ORDER = listOf(HOME, DISCOVER, SEARCH, LIBRARY, CALENDAR, LIVE_TV, SPORTS, ON_DEMAND, RECORDINGS, DOWNLOADS, VIDEOS, MUSIC)

    val NAMES = mapOf(
        HOME to "Home", SEARCH to "Search", LIBRARY to "Library", CALENDAR to "Calendar", LIVE_TV to "Live TV",
        SPORTS to "Sports", ON_DEMAND to "On Demand", DISCOVER to "Discover", RECORDINGS to "Recordings",
        DOWNLOADS to "Downloads", VIDEOS to "NuTube", MUSIC to "Music"
    )

    /** The order as saved, with any page it doesn't mention in its usual place. */
    fun order(saved: String): List<String> {
        val mine = saved.split(',').map { it.trim() }.filter { it in DEFAULT_ORDER }.distinct()
        if (mine.isEmpty()) return DEFAULT_ORDER
        val out = mine.toMutableList()
        DEFAULT_ORDER.forEachIndexed { i, id ->
            if (id !in out) {
                // After the page that comes before it usually.
                val before = DEFAULT_ORDER.take(i).lastOrNull { it in out }
                out.add(if (before == null) 0 else out.indexOf(before) + 1, id)
            }
        }
        return out
    }

    fun hidden(saved: String): Set<String> = saved.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** Live TV's own pages (a thin line goes above the first of them). */
    val LIVE_FAMILY = setOf(LIVE_TV, SPORTS, ON_DEMAND, RECORDINGS)
}

/** The time TVmaze gives for [this] (its first airing), used to find it in the guide. */
val CalendarEntry.sourceAirMs: Long? get() = listedAirMs ?: airMs

/** The time to show when [this] isn't in the guide. */
val CalendarEntry.noGuideAirMs: Long? get() = plainAirMs ?: airMs

/**
 * US networks air prime time at the same clock time on the East and West Coasts (the West gets
 * a delayed feed), but TVmaze gives the East Coast moment. On a box set to Pacific (or Alaska /
 * Hawaii) time, a show listed for 8 pm Eastern is shown at 8 pm local; on Mountain time at 7 pm
 * ("8/7c"). Central and Eastern are left as they are (8 pm Eastern is 7 pm Central).
 */
object CalendarAirTimes {
    private val eastern: java.time.ZoneId = java.time.ZoneId.of("America/New_York")

    /** Hours to take off the listed clock time on this box (0 = Pacific or further west), or null: no change. */
    fun westShiftHours(): Int? {
        val zone = java.time.ZoneId.systemDefault()
        // Many boxes are set to a plain offset ("GMT-08:00") or an old name ("PST8PDT") instead of a city.
        val id = zone.id
        val american = id.startsWith("America/") || id.startsWith("US/") || id.startsWith("Canada/") ||
            id.startsWith("Pacific/Honolulu") || id in setOf("PST8PDT", "MST7MDT", "MST", "PST", "HST", "SystemV/PST8", "SystemV/MST7") ||
            zone is java.time.ZoneOffset || id.startsWith("GMT") || id.startsWith("UTC") || id.startsWith("Etc/GMT")
        if (!american) return null
        val std = zone.rules.getStandardOffset(java.time.Instant.now()).totalSeconds / 3600
        return when {
            std in -11..-8 -> 0
            std == -7 -> 1
            else -> null
        }
    }

    /** True when the box is on Mountain, Pacific, Alaska or Hawaii time. */
    fun westOfCentral(): Boolean = westShiftHours() != null

    /**
     * The time [listedMs] airs here: the same clock time (less [westShiftHours]) when the show is on
     * an East Coast network ([networkZone], or, when that isn't known, a listed time that matches
     * the schedule's [scheduleTime] in Eastern time). Otherwise [listedMs] as it is.
     */
    fun local(listedMs: Long?, networkZone: String?, scheduleTime: String?, streaming: Boolean): Long? {
        if (listedMs == null || streaming) return listedMs
        val shift = westShiftHours() ?: return listedMs
        val east = java.time.Instant.ofEpochMilli(listedMs).atZone(eastern)
        val isEast = if (networkZone != null) {
            networkZone.startsWith("America/") && runCatching {
                java.time.ZoneId.of(networkZone).rules.getOffset(east.toInstant()) == east.offset
            }.getOrDefault(false)
        } else {
            scheduleTime != null && runCatching { java.time.LocalTime.parse(scheduleTime) == east.toLocalTime().withSecond(0).withNano(0) }.getOrDefault(false)
        }
        if (!isEast) return listedMs
        return east.toLocalDateTime().minusHours(shift.toLong()).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
}
