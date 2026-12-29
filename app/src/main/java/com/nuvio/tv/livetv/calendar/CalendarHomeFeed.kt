package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.ContinueWatchingSortMode
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.NextUpInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The Calendar on Home, using Nuvio's own Continue Watching cards:
 *  - a "new episode" card in Continue Watching for shows you rang the bell on (OK finds its
 *    sources, like any next episode), and
 *  - your shows' next episodes in the Upcoming row.
 * Shows Continue Watching already has a card for keep Nuvio's own card.
 */
object CalendarHomeFeed {
    private val _version = MutableStateFlow(0)
    /** Changes whenever the cards change (Home puts them in again). */
    val version: StateFlow<Int> = _version

    private val _upcomingRowOn = MutableStateFlow(false)
    /** "Your Shows in the Upcoming Row" is on and the Calendar is in use. */
    val upcomingRowOn: StateFlow<Boolean> = _upcomingRowOn

    /** Known Calendar airing time for one episode, used to keep Home and Details in sync with Calendar. */
    data class CalendarAirInfo(
        val releaseMs: Long,
        val releasedIso: String,
        val airDateLabel: String,
    )

    @Volatile private var released: List<ContinueWatchingItem.NextUp> = emptyList()
    @Volatile private var upcoming: List<ContinueWatchingItem.NextUp> = emptyList()
    @Volatile private var movies: List<ContinueWatchingItem.InProgress> = emptyList()
    @Volatile private var injectedMovies: Set<String> = emptySet()
    @Volatile private var episodeAirByKey: Map<String, CalendarAirInfo> = emptyMap()
    @Volatile private var episodeAirByVideoId: Map<String, CalendarAirInfo> = emptyMap()

    /** Marks the Calendar's movie cards ("Out now" instead of "Resume"). */
    const val SOURCE = "calendar_release"
    @Volatile private var injected: Set<String> = emptySet()

    private var prefs: android.content.SharedPreferences? = null
    private val dismissed = HashSet<String>()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("calendar_home", Context.MODE_PRIVATE)
        prefs = p
        synchronized(dismissed) { dismissed += p.getStringSet("dismissed", emptySet()).orEmpty() }
        synchronized(snoozed) {
            p.getStringSet("snoozed", emptySet()).orEmpty().forEach { v ->
                val until = v.substringAfterLast('@').toLongOrNull() ?: return@forEach
                if (until > System.currentTimeMillis()) snoozed[v.substringBeforeLast('@')] = until
            }
        }
    }

    // "Not today": a new-episode card snoozed until tomorrow morning.
    private val snoozed = HashMap<String, Long>()

    private fun isSnoozed(k: String): Boolean = synchronized(snoozed) {
        val until = snoozed[k] ?: return false
        if (until > System.currentTimeMillis()) true else { snoozed.remove(k); false }
    }

    /** True for the Calendar's new-episode cards (they can be snoozed). */
    fun canSnooze(contentId: String, videoId: String): Boolean =
        isInjected(contentId, videoId) && released.any { it.info.contentId == contentId && it.info.videoId == videoId }

    /** Hides a new-episode card until 6 in the morning tomorrow. */
    fun snooze(contentId: String, season: Int?, episode: Int?) {
        val until = java.time.LocalDate.now().plusDays(1).atTime(6, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        synchronized(snoozed) {
            snoozed[cardKey(profileId, contentId, season, episode)] = until
            prefs?.edit()?.putStringSet("snoozed", snoozed.map { "${it.key}@${it.value}" }.toHashSet())?.apply()
        }
        _version.value++
    }

    fun publish(
        context: Context,
        profile: Int,
        releasedEntries: List<CalendarEntry>,
        upcomingEntries: List<CalendarEntry>,
        movieEntries: List<CalendarEntry> = emptyList(),
        allEpisodes: List<CalendarEntry> = releasedEntries + upcomingEntries,
        upcomingRow: Boolean = false,
    ) {
        _upcomingRowOn.value = upcomingRow
        profileId = profile
        val (byKey, byVideoId) = buildEpisodeAirMaps(allEpisodes)
        episodeAirByKey = byKey
        episodeAirByVideoId = byVideoId
        released = releasedEntries.mapNotNull { toNextUp(context, it, aired = true) }
        upcoming = upcomingEntries.mapNotNull { toNextUp(context, it, aired = false) }
        movies = movieEntries.filter { it.contentId.startsWith("tt") }.map { e ->
            val at = e.day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            ContinueWatchingItem.InProgress(
                progress = com.nuvio.tv.domain.model.WatchProgress(
                    contentId = e.contentId,
                    contentType = "movie",
                    name = e.title,
                    poster = e.poster,
                    backdrop = e.background,
                    logo = null,
                    videoId = e.contentId,
                    season = null,
                    episode = null,
                    episodeTitle = context.inAppLanguage().getString(R.string.iptv_calendar_out_now_home),
                    position = 0L,
                    duration = 0L,
                    lastWatched = at,
                    source = SOURCE
                )
            )
        }
        _version.value++
    }

    fun isInjectedMovie(contentId: String): Boolean = contentId in injectedMovies

    private fun key(contentId: String, season: Int?, episode: Int?) = "$contentId|$season|$episode"

    /** The profile whose cards are showing: one profile's removals don't hide another's. */
    @Volatile private var profileId = 1

    internal fun cardKey(profile: Int, contentId: String, season: Int?, episode: Int?) =
        "$profile/${key(contentId, season, episode)}"

    /** Keys saved without a profile came from before this and still hide the card for everyone. */
    internal fun cardKeys(profile: Int, contentId: String, season: Int?, episode: Int?) =
        listOf(cardKey(profile, contentId, season, episode), key(contentId, season, episode))

    internal fun buildEpisodeAirMaps(
        entries: List<CalendarEntry>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Pair<Map<String, CalendarAirInfo>, Map<String, CalendarAirInfo>> {
        if (entries.isEmpty()) return emptyMap<String, CalendarAirInfo>() to emptyMap()
        val byKey = HashMap<String, CalendarAirInfo>(entries.size * 2)
        val byVideoId = HashMap<String, CalendarAirInfo>(entries.size * 2)
        for (e in entries) {
            val season = e.season ?: continue
            val episode = e.episode ?: continue
            val releaseMs = e.airMs ?: e.day.atStartOfDay(zone).toInstant().toEpochMilli()
            val releasedIso = if (e.airMs != null) Instant.ofEpochMilli(e.airMs).toString() else e.day.toString()
            val label = if (e.airMs != null) {
                DateTimeFormatter.ofPattern("EEE h:mm a").format(Instant.ofEpochMilli(e.airMs).atZone(zone))
            } else DateTimeFormatter.ofPattern("EEE MMM d").format(e.day)
            val info = CalendarAirInfo(releaseMs, releasedIso, label)
            byKey[key(e.contentId, season, episode)] = info
            e.videoId?.takeIf { it.isNotBlank() }?.let { byVideoId[it] = info }
        }
        return byKey to byVideoId
    }

    /** Calendar's known airing time for `(contentId, season, episode)`, or null if Calendar has no entry. */
    fun episodeAirInfo(contentId: String, season: Int?, episode: Int?): CalendarAirInfo? {
        if (season == null || episode == null) return null
        return episodeAirByKey[key(contentId, season, episode)]
    }

    /** Calendar's known airing time for a Stremio episode `videoId` (e.g. `tt1234567:1:8`). */
    fun episodeAirInfoForVideo(videoId: String?, season: Int?, episode: Int?): CalendarAirInfo? {
        if (!videoId.isNullOrBlank()) {
            episodeAirByVideoId[videoId]?.let { return it }
        }
        if (season == null || episode == null || videoId.isNullOrBlank()) return null
        val suffix = ":$season:$episode"
        val showId = if (videoId.endsWith(suffix)) videoId.removeSuffix(suffix) else videoId.substringBefore(':')
        return episodeAirByKey[key(showId, season, episode)]
    }

    internal fun setEpisodeAirMapsForTest(
        byKey: Map<String, CalendarAirInfo>,
        byVideoId: Map<String, CalendarAirInfo> = emptyMap(),
    ) {
        episodeAirByKey = byKey
        episodeAirByVideoId = byVideoId
    }

    private fun toNextUp(context: Context, e: CalendarEntry, aired: Boolean): ContinueWatchingItem.NextUp? {
        val videoId = e.videoId ?: return null
        val season = e.season ?: return null
        val episode = e.episode ?: return null
        val at = e.airMs ?: e.day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val label = if (e.airMs != null) {
            DateTimeFormatter.ofPattern("EEE h:mm a").format(Instant.ofEpochMilli(e.airMs).atZone(ZoneId.systemDefault()))
        } else DateTimeFormatter.ofPattern("EEE MMM d").format(e.day)
        return ContinueWatchingItem.NextUp(
            info = NextUpInfo(
                contentId = e.contentId,
                contentType = "series",
                name = e.title,
                poster = e.poster,
                backdrop = e.background,
                logo = null,
                videoId = videoId,
                season = season,
                episode = episode,
                // Where to watch it on your TV first ("On FX HD now", "On FX HD · 10:00 PM").
                episodeTitle = listOfNotNull(liveNote(context, e, aired), if (e.spoiler) null else e.episodeTitle)
                    .joinToString(" · ").ifBlank { null },
                thumbnail = if (e.spoiler) null else e.episodeImage,
                released = if (e.airMs != null) Instant.ofEpochMilli(at).toString() else e.day.toString(),
                hasAired = aired,
                airDateLabel = label,
                lastWatched = at,
                sortTimestamp = at,
                releaseTimestamp = at,
                isReleaseAlert = aired,
                isNewSeasonRelease = aired && episode == 1,
                fromCalendar = true
            )
        )
    }

    private fun liveNote(context: Context, e: CalendarEntry, aired: Boolean): String? {
        val g = e.guide ?: return null
        val now = System.currentTimeMillis()
        return when {
            now in g.startMs until g.stopMs -> context.inAppLanguage().getString(R.string.iptv_calendar_on_channel_now, g.channelName)
            aired -> null
            g.startMs > now -> context.inAppLanguage().getString(
                R.string.iptv_calendar_on_channel_at, g.channelName,
                DateTimeFormatter.ofPattern("h:mm a").format(Instant.ofEpochMilli(g.startMs).atZone(ZoneId.systemDefault()))
            )
            else -> null
        }
    }

    /**
     * Continue Watching and Upcoming with the Calendar's cards and airing dates applied. Without
     * the Calendar's Upcoming row or the "Separate Upcoming Row" order ([mode]) there is no
     * Upcoming row, and episodes that aren't out yet stay in Continue Watching.
     */
    fun apply(
        main: List<ContinueWatchingItem>,
        upcomingRow: List<ContinueWatchingItem>,
        nowMs: Long = System.currentTimeMillis(),
        mode: ContinueWatchingSortMode = ContinueWatchingSortMode.DEFAULT,
        rowOn: Boolean = upcomingRowOn.value,
    ): Pair<List<ContinueWatchingItem>, List<ContinueWatchingItem>> {
        fun mine(it: ContinueWatchingItem) = (it is ContinueWatchingItem.NextUp && it.info.fromCalendar) ||
            (it is ContinueWatchingItem.InProgress && it.progress.source == SOURCE)
        val rawMain = main.filterNot(::mine)
        val rawUp = upcomingRow.filterNot(::mine)
        val (baseMain, baseUp) = reconcileWithCalendar(
            rawMain, rawUp, nowMs, mode, separate = rowOn || mode == ContinueWatchingSortMode.SPLIT_UPCOMING
        )
        val r = released
        val u = upcoming
        val mv = movies
        if (r.isEmpty() && u.isEmpty() && mv.isEmpty()) {
            injected = emptySet()
            injectedMovies = emptySet()
            return baseMain to baseUp
        }
        val native = (baseMain + baseUp).map {
            when (it) {
                is ContinueWatchingItem.InProgress -> it.progress.contentId
                is ContinueWatchingItem.NextUp -> it.info.contentId
            }
        }.toSet()
        val gone = synchronized(dismissed) { dismissed.toSet() }
        val profile = profileId
        val addMain = r.filter { it.info.contentId !in native && cardKeys(profile, it.info.contentId, it.info.season, it.info.episode).none { k -> k in gone || isSnoozed(k) } }
        // A card removed from the Upcoming row stays away too: the Calendar builds the list again on every load.
        val addUp = u.filter {
            it.info.contentId !in native && it.info.contentId !in addMain.map { a -> a.info.contentId } &&
                cardKeys(profile, it.info.contentId, it.info.season, it.info.episode).none { k -> k in gone }
        }
        val addMovies = mv.filter { it.progress.contentId !in native && cardKeys(profile, it.progress.contentId, null, null).none { k -> k in gone } }
        injected = (addMain + addUp).map { "${it.info.contentId}|${it.info.videoId}" }.toSet()
        injectedMovies = addMovies.map { it.progress.contentId }.toSet()
        // New episodes go in by when they came out, among the rest of Continue Watching.
        val outMain = baseMain.toMutableList()
        for (item in addMain.sortedByDescending { it.info.sortTimestamp }) {
            val i = outMain.indexOfFirst { stamp(it) < item.info.sortTimestamp }
            if (i < 0) outMain += item else outMain.add(i, item)
        }
        for (item in addMovies.sortedByDescending { it.progress.lastWatched }) {
            val i = outMain.indexOfFirst { stamp(it) < item.progress.lastWatched }
            if (i < 0) outMain += item else outMain.add(i, item)
        }
        val outUp = (baseUp + addUp).sortedBy { (it as? ContinueWatchingItem.NextUp)?.info?.releaseTimestamp ?: Long.MAX_VALUE }
        return outMain to outUp
    }

    /**
     * When Calendar knows the airing time of a native NextUp episode, prefer it over the
     * metadata addon's date so Home doesn't show tomorrow's episode as available today or
     * disagree with Calendar's countdown.
     */
    private fun reconcileWithCalendar(
        main: List<ContinueWatchingItem>,
        upcomingRow: List<ContinueWatchingItem>,
        nowMs: Long,
        mode: ContinueWatchingSortMode,
        separate: Boolean,
    ): Pair<List<ContinueWatchingItem>, List<ContinueWatchingItem>> {
        if (episodeAirByKey.isEmpty() && episodeAirByVideoId.isEmpty() && (separate || upcomingRow.isEmpty())) {
            return main to upcomingRow
        }
        val outMain = ArrayList<ContinueWatchingItem>(main.size)
        val outUp = ArrayList<ContinueWatchingItem>(upcomingRow.size)
        fun updateNextUp(item: ContinueWatchingItem.NextUp): Pair<ContinueWatchingItem.NextUp, Boolean> {
            val info = item.info
            val cal = episodeAirInfo(info.contentId, info.season, info.episode)
                ?: episodeAirInfoForVideo(info.videoId, info.season, info.episode)
                ?: return item to info.hasAired
            val airedNow = cal.releaseMs <= nowMs
            val updated = item.copy(
                info = info.copy(
                    released = cal.releasedIso,
                    hasAired = airedNow,
                    airDateLabel = if (airedNow) null else cal.airDateLabel,
                    releaseTimestamp = cal.releaseMs,
                    sortTimestamp = if (airedNow) info.sortTimestamp else info.lastWatched,
                    isReleaseAlert = if (airedNow) info.isReleaseAlert else false,
                    isNewSeasonRelease = if (airedNow) info.isNewSeasonRelease else false,
                )
            )
            return updated to airedNow
        }
        if (!separate) {
            // Cards that weren't placed as "not out yet" in Continue Watching get their place now.
            val toPlace = ArrayList<ContinueWatchingItem>()
            for (item in main) {
                if (item is ContinueWatchingItem.NextUp) {
                    val (updated, airedNow) = updateNextUp(item)
                    if (item.info.hasAired && !airedNow) toPlace += updated else outMain += updated
                } else {
                    outMain += item
                }
            }
            upcomingRow.mapTo(toPlace) { if (it is ContinueWatchingItem.NextUp) updateNextUp(it).first else it }
            for (item in toPlace) {
                val last = mode == ContinueWatchingSortMode.STREAMING_STYLE &&
                    item is ContinueWatchingItem.NextUp && !item.info.hasAired
                val i = if (last) -1 else outMain.indexOfFirst { stamp(it) < stamp(item) }
                if (i < 0) outMain += item else outMain.add(i, item)
            }
            return outMain to outUp
        }
        for (item in main) {
            if (item is ContinueWatchingItem.NextUp) {
                val (updated, airedNow) = updateNextUp(item)
                if (airedNow) outMain += updated else outUp += updated
            } else {
                outMain += item
            }
        }
        for (item in upcomingRow) {
            if (item is ContinueWatchingItem.NextUp) {
                val (updated, airedNow) = updateNextUp(item)
                if (airedNow) outMain += updated else outUp += updated
            } else {
                outUp += item
            }
        }
        return outMain to outUp
    }

    /**
     * What Home shows with "Show Unaired Next Up Episodes" off: Nuvio's own cards for episodes that
     * aren't out yet are left out, except the coming week's while the Calendar's Upcoming row is on.
     * They stay in Home's own lists, so they show by themselves once they air.
     */
    fun withoutUnaired(
        items: List<ContinueWatchingItem>,
        rowOn: Boolean,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ContinueWatchingItem> {
        fun hidden(item: ContinueWatchingItem): Boolean {
            if (item !is ContinueWatchingItem.NextUp || item.info.hasAired || item.info.fromCalendar) return false
            if (!rowOn) return true
            val at = item.info.releaseTimestamp ?: return true
            return Instant.ofEpochMilli(at).atZone(zone).toLocalDate().isAfter(today.plusDays(7))
        }
        return if (items.any(::hidden)) items.filterNot(::hidden) else items
    }

    private fun stamp(item: ContinueWatchingItem): Long = when (item) {
        is ContinueWatchingItem.InProgress -> item.progress.lastWatched
        is ContinueWatchingItem.NextUp -> item.info.sortTimestamp
    }

    /** Whether a card is the Calendar's (Home doesn't keep those in its saved copy). */
    fun isInjected(contentId: String, videoId: String): Boolean = "$contentId|$videoId" in injected

    /** Removed from Continue Watching: true when it was the Calendar's card (it stays away). */
    fun dismiss(contentId: String, season: Int?, episode: Int?): Boolean {
        if (contentId in injectedMovies) {
            synchronized(dismissed) {
                dismissed += cardKey(profileId, contentId, null, null)
                prefs?.edit()?.putStringSet("dismissed", HashSet(dismissed))?.apply()
            }
            movies = movies.filter { it.progress.contentId != contentId }
            _version.value++
            return true
        }
        val mine = released.any { it.info.contentId == contentId && (season == null || it.info.season == season) } ||
            upcoming.any { it.info.contentId == contentId }
        if (!mine) return false
        if (injected.none { it.startsWith("$contentId|") }) return false
        val k = cardKey(profileId, contentId, season ?: released.firstOrNull { it.info.contentId == contentId }?.info?.season,
            episode ?: released.firstOrNull { it.info.contentId == contentId }?.info?.episode)
        synchronized(dismissed) {
            dismissed += k
            // Only the last couple of hundred are kept.
            while (dismissed.size > 300) dismissed.remove(dismissed.first())
            prefs?.edit()?.putStringSet("dismissed", HashSet(dismissed))?.apply()
        }
        upcoming = upcoming.filter { it.info.contentId != contentId }
        _version.value++
        return true
    }
}
