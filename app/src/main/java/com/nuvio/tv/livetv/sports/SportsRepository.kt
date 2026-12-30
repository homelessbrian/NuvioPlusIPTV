package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.inAppLanguage
import com.nuvio.tv.livetv.ui.filterOrSame
import android.content.Context
import android.util.Log
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.EpgDatabase
import com.nuvio.tv.livetv.data.LiveTvChannelStore
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.data.RoomyBox
import com.nuvio.tv.livetv.data.isSmallLiveTvHeap
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.probe.SportsProbeHistory
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

// Made once: making a pattern is slow, and these were made again on every call.
private val NOT_FILE_SAFE = Regex("[^a-zA-Z0-9]+")

/**
 * Everything behind the Sports page: today's games from ESPN (refreshed every 30 seconds while
 * a game is on and you're looking, much less otherwise), sports found in your guide, and which
 * of your channels show each one. Kept on the device so the page opens straight away.
 */
@Singleton
class SportsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LiveTvPreferences,
    private val liveRepo: LiveTvRepository,
    private val channelStore: LiveTvChannelStore,
    private val guideDb: EpgDatabase,
    private val playback: LiveTvPlaybackController,
    private val addonSource: SportsAddonSource,
    youTube: com.nuvio.tv.data.trailer.InAppYouTubeExtractor,
    private val probeHistory: SportsProbeHistory,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // The guide offset, for comparing what's on now with a game in [rebuildLiveScores].
    private val guideShiftMs: StateFlow<Long> = prefs.settings.map { it.epgOffsetMinutes * MINUTE }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, 0L)
    private val feeds = SportsFeeds()
    // Official highlights and condensed games (ESPN, NHL, MLB, YouTube via TheSportsDB).
    private val videos = SportsVideos({ feeds.dataRaw(it) }, youTube)
    // In the app's cache (see SportsDiskCache); made again if "Clear cache" emptied it meanwhile.
    private val sportsDir = SportsDiskCache.directory(context.filesDir, context.cacheDir)
    private val dir: File get() = sportsDir.apply { mkdirs() }
    // Targeted searches use the shared caches and supply their own cancellation context.
    private val automaticMatchJob = ThreadLocal<kotlinx.coroutines.Job?>()
    // Without the optional guide index, in every build. On a big guide it filled up after about 28 s of
    // work, was thrown away, and was started again at the next search; reading the guide itself takes one.
    private val matcher = SportsMatcher(guideDb, sportsDir, lowRam = MemoryBudget.isLowRamTier, checkpoint = ::matcherStep)
    /** The long part of a search is running (the quick channels before it are not held back). */
    @Volatile private var guideSearch = false
    private val matcherPace = com.nuvio.tv.livetv.data.BackgroundWork.RemotePacer()

    /** Between the matcher's own small steps: stop for a movie, and make room for someone moving around. */
    private fun matcherStep() {
        automaticMatchJob.get()?.ensureActive()
        matchingCheckpoint()
        if (guideSearch) matcherPace.step()
    }

    private fun matchingCheckpoint() {
        if (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value) throw SportsMatchDeferred()
    }

    private fun requiredDuringPlayback(): Set<String> {
        val now = System.currentTimeMillis()
        val f = follows.value
        val current = events.value
        val restored = reminderContext.value
        val requiredEvents = if (restored.isEmpty()) current else object : AbstractList<SportsEvent>() {
            override val size: Int get() = current.size + restored.size
            override fun get(index: Int): SportsEvent =
                if (index < current.size) current[index] else restored[index - current.size]
        }
        return SportsPlaybackPolicy.requiredLeagues(settings.value, f, requiredEvents, SportsLive.pins.value, now)
    }

    private class ScoreRefreshDeferred : RuntimeException(null, null, false, false)

    private fun scoreCheckpoint(leagueId: String) {
        if (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && leagueId !in requiredDuringPlayback()) {
            throw ScoreRefreshDeferred()
        }
    }

    // Sports on/off is chosen per profile (Settings → Menu & Features): the shared settings
    // carry the first profile's choice, and each other profile's own choice sits on top.
    val settings: StateFlow<SportsSettings> = combine(prefs.sportsSettingsJson, prefs.sportsShowInSidebar) { json, flag ->
        SportsSettings.fromJson(json).let { if (flag == null) it else it.copy(showInSidebar = flag) }
    }.stateIn(scope, SharingStarted.Eagerly, SportsSettings())

    private val savedFollows = prefs.sportsMineJson.map { SportsFollows.fromJson(it) }
        .shareIn(scope, SharingStarted.Eagerly, replay = 1)
    val follows: StateFlow<SportsFollows> = savedFollows.stateIn(scope, SharingStarted.Eagerly, SportsFollows())

    /**
     * League Networks: the channels whose names say they're a league's own channel (NFL Network,
     * NBA TV…), by network id. Found by name only, so it's redone only when the channel list
     * changes; channels you've hidden or locked are left out.
     */
    val leagueNetworks: StateFlow<Map<String, List<LiveChannel>>> = combine(
        LeagueNetworks.updates(channelStore.allDisplayChannels).flowOn(Dispatchers.Default),
        prefs.userState,
        prefs.settings,
        prefs.sportsSettingsJson.map { SportsSettings.fromJson(it).includeHiddenGroups }.distinctUntilChanged()
    ) { found, user, live, includeHidden ->
        found.mapValues { (_, list) ->
            list.filter { ch ->
                ch.key !in user.hiddenChannels && (includeHidden || ch.groupId !in user.hiddenGroups) && !user.hidesPlaylistOf(ch) &&
                    !ParentalControls.isLocked(ch.groupId, ch.group, live, user.lockedGroups) &&
                    !(ParentalControls.enabled(live) && live.lockAdultContent && ParentalControls.isAdult(ch.name))
            }
        }.filterValues { it.isNotEmpty() }
    }.stateIn(scope, SharingStarted.Lazily, emptyMap())

    private class LeagueData(val events: List<SportsEvent>, val fetchedAt: Long, val error: String?)

    private val leagueData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** ESPN games from the day after tomorrow to a week ahead (updated a few times a day). */
    private val weekData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    private val fixtureData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /**
     * Leagues you follow or show on My Teams: their games from a week ahead to five weeks ahead
     * (the week before that is in [weekData]), so a league's row runs well past this week; and
     * their results from the last [LEAGUE_BACK_DAYS] days, so a league that doesn't play every
     * week (Formula 1, the Champions League) still has its last race or round in its row.
     */
    private val aheadData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** Followed teams' whole seasons from ESPN, by followed team key. */
    private val scheduleData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** Non-league football (nuvio-data files): whole seasons, by league id. */
    private val tsdbData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    private val tsdbTeams = java.util.concurrent.ConcurrentHashMap<String, List<TeamInfo>>()
    /** The app's own leagues filled from the nuvio-data files (WWE, MotoGP…): league id -> TheSportsDB id. */
    @Volatile private var tsdbAlias: Map<String, String> = emptyMap()
    private fun fromTsdb(id: String) = id.startsWith("tsdb/") || id in tsdbAlias
    private fun tsdbFileId(id: String) = tsdbAlias[id] ?: id.removePrefix("tsdb/")
    /** Games of teams looked up on a table (their card), by team key: so their game pages open. */
    private val lookedUp = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** Shows found in the guide, by day (the day's start). */
    private val guideListings = MutableStateFlow<SportsMatcher.GuideListings?>(null)
    private val titleExclusions = savedFollows.map { it.excludedGuideTitles }
        .distinctUntilChanged().map(::SportsGuideTitleExclusions)
    /**
     * The guide's sports with excluded titles left out. Set together with [guideListings], so a
     * search round works with its own guide hits; excluded titles changing regroups the last hits.
     */
    private val guideData = MutableStateFlow<Map<Long, List<SportsEvent>>>(emptyMap())

    private fun guideEvents(listings: SportsMatcher.GuideListings?, exclusions: SportsGuideTitleExclusions) =
        if (listings == null) emptyMap() else sportsCatching { listings.events(exclusions) }.getOrDefault(emptyMap())

    /** Only when something in it changed: everything built from the games is worked out again on a change. */
    private fun publishGuide(listings: SportsMatcher.GuideListings?) {
        val days = guideEvents(listings, SportsGuideTitleExclusions(follows.value.excludedGuideTitles))
        guideListings.value = listings
        if (days != guideData.value) guideData.value = days
    }
    /** Source choices are available offline, and also for leagues supplied by a later index. */
    private val _listingSourceLeagues = MutableStateFlow(
        SportsCatalog.all.filter(SportsEventListings::hasSourceChoice).mapTo(HashSet()) { it.id }.toSet()
    )
    val listingSourceLeagues: StateFlow<Set<String>> = _listingSourceLeagues.asStateFlow()
    /** Goes up each time the leagues that come with the data ([SportsCatalog.extra]) are read, for screens listing every league. */
    private val _extraVersion = MutableStateFlow(0)
    val extraVersion: StateFlow<Int> = _extraVersion.asStateFlow()

    /**
     * Some guide/fixture cards are replaced before `known`. Restore only an explicitly chosen
     * source; keep the normal event/known projections and SportsDB precedence unchanged.
     */
    internal val listingContext: Flow<List<SportsEvent>> = combine(
        fixtureData, tsdbData, guideData,
        follows.map { f -> f.listingSources.filterValues { it != SportsListingSource.BOTH } }.distinctUntilChanged()
    ) { fixtures, tsdb, guide, choices -> selectedListingContext(fixtures, tsdb, guide, choices) }
        .distinctUntilChanged().flowOn(Dispatchers.Default)

    private fun selectedListingContext(
        fixtures: Map<String, LeagueData>, tsdb: Map<String, LeagueData>,
        guide: Map<Long, List<SportsEvent>>, choices: Map<String, SportsListingSource>
    ): List<SportsEvent> {
        if (choices.isEmpty()) return emptyList()
        val scheduled = choices.filterValues { it == SportsListingSource.SCHEDULE }.keys
        val guideOnly = choices.filterValues { it == SportsListingSource.GUIDE }.keys
        val fixturesChosen = selectedFixtureEvents(fixtures, tsdb, scheduled)
        val guideChosen = if (guideOnly.isEmpty()) emptyList() else guide.values.asSequence().flatten()
            .filter { it.leagueId in guideOnly }.toList()
        return fixturesChosen + guideChosen
    }

    private fun selectedFixtureEvents(
        fixtures: Map<String, LeagueData>, tsdb: Map<String, LeagueData>, leagues: Set<String>
    ): List<SportsEvent> = if (leagues.isEmpty()) emptyList() else leagues.flatMap { id ->
        if (tsdb[id]?.events.isNullOrEmpty()) fixtures[id]?.events.orEmpty() else emptyList()
    }

    private val reminderContext: StateFlow<List<SportsEvent>> = combine(
        fixtureData, guideData, follows.map { it.reminders }.distinctUntilChanged()
    ) { fixtures, guide, reminders -> reminderEvents(fixtures, guide, reminders, System.currentTimeMillis()) }
        .distinctUntilChanged().flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private fun reminderEvents(
        fixtures: Map<String, LeagueData>, guide: Map<Long, List<SportsEvent>>,
        reminders: List<SportsReminder>, now: Long
    ): List<SportsEvent> {
        val ids = reminders.asSequence().filter { it.startMs in (now - 8 * HOUR)..(now + SportsMatcher.AHEAD_MS) }
            .map { it.eventId }.toSet()
        if (ids.isEmpty()) return emptyList()
        return (fixtures.values.asSequence().flatMap { it.events.asSequence() } + guide.values.asSequence().flatten())
            .filter { it.id in ids && SportsMatchingEvents.inWindow(it, now) }.distinctBy { it.id }.toList()
    }

    /** Resolve an explicitly opened cached card even after its source is hidden from listings. */
    fun eventById(eventId: String): SportsEvent? {
        events.value.firstOrNull { it.id == eventId }?.let { return it }
        known.value.firstOrNull { it.id == eventId }?.let { return it }
        val found = fixtureData.value.values.asSequence().flatMap { it.events.asSequence() }.firstOrNull { it.id == eventId }
            ?: guideData.value.values.asSequence().flatten().firstOrNull { it.id == eventId }
            ?: return null
        return SportsEventListings.withContext(emptyList(), listOf(found), System.currentTimeMillis()).first()
    }

    private fun matchingInputEvents(now: Long, s: SportsSettings, requested: Set<String> = emptySet()): List<SportsEvent> {
        val f = follows.value
        val choices = f.listingSources.filterValues { it != SportsListingSource.BOTH }
        val reminders = reminderEvents(fixtureData.value, guideData.value, f.reminders, now)
        val opened = addonJobs.keys.filter { id -> events.value.none { it.id == id } && known.value.none { it.id == id } }
            .mapNotNull(::eventById).filter { SportsMatchingEvents.inWindow(it, now) }
        if (choices.isEmpty() && reminders.isEmpty() && opened.isEmpty())
            return SportsMatchingEvents.select(events.value, known.value, s, now, requested)
        val context = selectedListingContext(fixtureData.value, tsdbData.value, guideData.value, choices)
        val guideLeagues = choices.filterValues { it == SportsListingSource.SCHEDULE }.keys +
            (reminders + opened).filter { it.source != EventSource.GUIDE }.map { it.leagueId }
        fun chosenGuide(event: SportsEvent) = event.source == EventSource.GUIDE &&
            (event.leagueId in choices || event.leagueId in guideLeagues)
        val all = SportsEventListings.withContext(known.value.filterNot(::chosenGuide), context + reminders + opened, now)
        // plainEvents is debounced. Use this scan's guide hits now, not the previous published
        // copies, so a newly restored schedule card gets channels in this same matching round.
        val guide = guideData.value.values.asSequence().flatten().filter { event ->
            event.source == EventSource.GUIDE && event.leagueId in guideLeagues
        }.toList()
        return SportsMatchingEvents.select(events.value.filterNot(::chosenGuide), all + guide, s, now, requested)
    }

    /** TheSportsDB's live rugby (match minute), read while a rugby game is on: see [RugbyLive]. */
    private val rugbyLive = MutableStateFlow<RugbyLive.Snapshot?>(null)
    @Volatile private var rugbyLiveReadAt = 0L

    /** TheSportsDB's TV listings (nuvio-data's sportsdb/tv.json): channels in many countries, for [events]. */
    private val tvData = MutableStateFlow<List<TvListing>>(emptyList())
    private val tvCache = SportsTvListings.Cache()
    private val tvCountries = settings.map { SportsTvListings.countriesFor(it) }.distinctUntilChanged()

    /** Last round's clock copies of schedule and guide events, by the event they were made from. */
    @Volatile private var timedCopies: Map<SportsEvent, SportsEvent> = java.util.IdentityHashMap()

    /** The newest data, before Score Delay: only [events] reads it. */
    private val withChannels: StateFlow<List<SportsEvent>> = combine(plainEvents(), tvData, tvCountries, TeamColors.version) { ev, tv, countries, _ ->
        val listed = runCatching { SportsTvListings.addChannels(ev, tv, countries, tvCache) }.getOrDefault(ev)
        // Each team in the same colours everywhere (see TeamColors).
        TeamColors.learnAll(listed)
        TeamColors.paintAll(listed)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The artwork key typed in Sports settings reaches the poster lookups (see [SportsPosters]). */
    init {
        SportsPosters.setUserKey(settings.value.tsdbKey)
        scope.launch { settings.map { it.tsdbKey }.distinctUntilChanged().collect { SportsPosters.setUserKey(it) } }
        // The match card design reaches the drawing code the same way.
        SportsLookPrefs.cardDesign = settings.value.cardDesign
        scope.launch { settings.map { it.cardDesign }.distinctUntilChanged().collect { SportsLookPrefs.cardDesign = it } }
    }

    /** Score Delay (Sports settings), see [SportsScoreDelay]. */
    private val scoreDelay = SportsScoreDelay()
    private val scoreDelayMs: StateFlow<Long> = settings.map { it.scoreDelaySeconds * 1_000L }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, settings.value.scoreDelaySeconds * 1_000L)
    /** Moves on when a held-back change is due, so it shows without waiting for new data. */
    private val delayTick = MutableStateFlow(0)

    /**
     * Every game and event on the page's days (yesterday to a week ahead), with your country's
     * channels from the TV listings, and scores as late as Score Delay says.
     */
    val events: StateFlow<List<SportsEvent>> = combine(withChannels, scoreDelayMs, delayTick) { ev, delayMs, _ ->
        scoreDelay.apply(ev, delayMs, System.currentTimeMillis())
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** What [plainEvents] worked out for everything that isn't an ESPN game, and what it was worked out from. */
    private class RestMemo(
        val f: Map<String, LeagueData>, val g: Map<Long, List<SportsEvent>>, val t: Map<String, LeagueData>,
        val minute: Long, val fp: Long, val rest: List<SportsEvent>
    )
    @Volatile private var restMemo: RestMemo? = null

    /** A number that changes when an ESPN or TheSportsDB game is added, moved or renamed, not when its score moves. */
    private fun restFingerprint(espn: List<SportsEvent>, t: Map<String, LeagueData>): Long {
        var h = espn.size.toLong()
        fun add(ev: SportsEvent) {
            val a = ev.away ?: return
            val b = ev.home ?: return
            h = h * 1_000_003L + ev.startMs
            h = h * 31L + a.team.name.hashCode()
            h = h * 31L + b.team.name.hashCode()
            h = h * 31L + ev.leagueId.hashCode()
        }
        espn.forEach(::add)
        t.values.forEach { d -> d.events.forEach(::add) }
        return h
    }

    private data class EventInputs(
        val l: Map<String, LeagueData>, val w: Map<String, LeagueData>, val f: Map<String, LeagueData>,
        val g: Map<Long, List<SportsEvent>>, val t: Map<String, LeagueData>
    )

    /**
     * Every game and event on the page's days (yesterday to a week ahead). Worked out once things
     * settle (a short pause after the last change), not once for every one of ~150 leagues as each
     * comes in: on slower boxes that alone kept the processor busy through a whole update round.
     */
    @OptIn(FlowPreview::class)
    private fun plainEvents(): StateFlow<List<SportsEvent>> = combine(
        combine(leagueData, weekData, fixtureData, guideData, tsdbData) { l, w, f, g, t -> EventInputs(l, w, f, g, t) },
        rugbyLive
    ) { inputs, rugby -> inputs to rugby }.debounce(400).map { (inputs, rugby) ->
        val (l, w, f, g, t) = inputs
        val now = System.currentTimeMillis()
        val workStart = System.nanoTime()
        val espn = RugbyLive.fixAll(l.values.flatMap { it.events } + w.values.flatMap { it.events }, rugby, now)
        // Only a score moving (the usual change, every few seconds while games are on) leaves
        // everything that isn't an ESPN game exactly as it was: reused instead of worked out again.
        val minute = now / 60_000L
        val fp = restFingerprint(espn, t)
        val memo = restMemo
        val rest: List<SportsEvent> = if (memo != null && memo.f === f && memo.g === g && memo.t === t && memo.minute == minute && memo.fp == fp) memo.rest else run {
        val copies = java.util.IdentityHashMap<SportsEvent, SportsEvent>()
        val guide = mergeWrestlingAirings(g.values.flatten()).map { timed(it, now, copies) }
        val from = dayStart(-DAYS_BACK - 1)
        val to = dayStart(DAYS_AHEAD + 2)
        val tsdbAll = t.values.flatMap { it.events }.filter { it.startMs in from until to }.map { timed(it, now, copies) }
        // A league with TheSportsDB's schedule (WWE, MotoGP…) doesn't also take the older one.
        val tsdbLeagues = t.filterValues { it.events.isNotEmpty() }.keys
        val (tsdbNamed, tsdb) = tsdbAll.partition { it.home == null }
        // A scheduled event (sporting-events.org, TheSportsDB's races and shows) gives way to the
        // same event found in the guide: one of its league within 3 hours of its start (or, for
        // events with a date only, that day). Anything else in the guide doesn't hide it.
        val guideByLeague = guide.groupBy { it.leagueId }
        // Fights: only a listing of the same fight (both fighters named) counts as the same event;
        // the guide's general "Boxing" or another fight doesn't hide it. And when that listing has
        // already ended (a preview or early replay) while the fight is still on, the schedule's
        // entry is the one kept, so the fight shows as live with its own channels.
        val replacedGuide = HashSet<String>()
        val fixtures = (f.values.flatMap { it.events }.map { timed(it, now, copies) }.filter { it.leagueId !in tsdbLeagues } + tsdbNamed).filter { fx ->
            val same = guideByLeague[fx.leagueId].orEmpty()
            if (fx.hasTime) {
                val near = same.filter { kotlin.math.abs(it.startMs - fx.startMs) <= 3 * HOUR || sameShowShifted(it, fx) }
                val sides = if (SportsCatalog.league(fx.leagueId)?.sport == Sport.FIGHTING) SportsCatalog.fightSides(fx.title) else null
                if (sides == null) near.isEmpty()
                else {
                    val sameFight = near.filter { gEv ->
                        val text = SportsCatalog.norm(gEv.title + " " + (gEv.subtitle ?: ""))
                        sides.first.any { SportsCatalog.hasWord(text, it) } && sides.second.any { SportsCatalog.hasWord(text, it) }
                    }
                    val ended = sameFight.filter { it.state == GameState.POST && fx.state != GameState.POST }
                    if (sameFight.isNotEmpty() && ended.size == sameFight.size) { ended.forEach { replacedGuide += it.id }; true }
                    else sameFight.isEmpty()
                }
            }
            else {
                // A date only: anything of its league that day stands in for it, except for a fight
                // (a Zuffa card, say), which only gives way to a listing of the same fight.
                val sides = if (SportsCatalog.league(fx.leagueId)?.sport == Sport.FIGHTING) SportsCatalog.fightSides(fx.title) else null
                same.none { gEv ->
                    dayOf(gEv.startMs) == dayOf(fx.startMs) && (sides == null || SportsCatalog.norm(gEv.title + " " + (gEv.subtitle ?: "")).let { text ->
                        sides.first.any { SportsCatalog.hasWord(text, it) } && sides.second.any { SportsCatalog.hasWord(text, it) }
                    })
                }
            }
        }
        // Rugby: ESPN's match minute stays at 1', so TheSportsDB's minute (or the half) instead.

        // A match ESPN lists, found again in the guide (or a schedule file) under a guide-only
        // league of the same sport, shows once: the ESPN one, with its score. "The same match":
        // within 3 hours, with one of ESPN's team names in the title. Any sport, not just rugby.
        // (TheSportsDB's leagues count too: rugby league and cricket are also in the guide.)
        // Each game's team names made searchable once (not again for every guide show compared).
        val espnBySport = (espn + tsdb).filter { it.away != null && it.home != null }
            .groupBy { SportsCatalog.league(it.leagueId)?.sport }
            .mapValues { (_, list) ->
                list.map { r -> r.startMs to listOfNotNull(r.away, r.home).map { sd -> SportsCatalog.norm(sd.team.name).trim() }.filter { it.length >= 3 } }
                    .sortedBy { it.first }
            }
        fun coveredByEspn(ev: SportsEvent): Boolean {
            val league = SportsCatalog.league(ev.leagueId) ?: return false
            if (league.espnPath != null) return false
            val same = espnBySport[league.sport] ?: return false
            // Only games within 3 hours (the list is in start order).
            var i = same.binarySearchBy(ev.startMs - 3 * HOUR) { it.first }.let { if (it < 0) -it - 1 else it }
            while (i > 0 && same[i - 1].first >= ev.startMs - 3 * HOUR) i--
            var t: String? = null
            while (i < same.size && same[i].first <= ev.startMs + 3 * HOUR) {
                val text = t ?: SportsCatalog.norm(ev.title + " " + (ev.subtitle ?: "")).also { t = it }
                if (same[i].second.any { text.contains(it) }) return true
                i++
            }
            return false
        }
        timedCopies = copies
        ((fixtures + guide.filterNot { it.id in replacedGuide }).filterNot(::coveredByEspn) + tsdb).also { restMemo = RestMemo(f, g, t, minute, fp, it) }
        }
        // A game the feed last saw live that started long ago is over, whatever the saved copy says.
        SportsStale.fixAll((espn + rest).distinctBy { it.id }, now).also { out ->
            // Every change to any league works the whole list out again: how long that takes, for tuning.
            val ms = (System.nanoTime() - workStart) / 1_000_000
            if (ms >= 150) Log.i(TAG, "plainEvents: $ms ms for ${out.size} games")
        }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /**
     * A scheduled or guide event's state from the clock: these were worked out once, when the
     * file or guide was read (schedule files only every 12 hours), so a fight read in the morning
     * never went live, and one read mid-card could stay live too long.
     */
    private fun timed(ev: SportsEvent, now: Long, next: java.util.IdentityHashMap<SportsEvent, SportsEvent>): SportsEvent {
        // Only events without two teams (fights, races, shows): a team game's state comes from its feed.
        if (ev.source == EventSource.ESPN || !ev.hasTime || ev.state == GameState.OFF || ev.home != null || ev.away != null) return ev
        val end = ev.endMs ?: return ev
        val state = when {
            now >= end -> GameState.POST
            now >= ev.startMs -> GameState.LIVE
            else -> GameState.PRE
        }
        if (state == ev.state) return ev
        // The same copy as last round while its state hasn't moved, not a new one every round.
        val copy = timedCopies[ev]?.takeIf { it.state == state } ?: ev.copy(state = state)
        next[ev] = copy
        return copy
    }

    /**
     * Everything we know, for My Teams: the page's days plus your teams' whole seasons and the
     * non-league seasons. A game in both counts once (the fresher copy, from the page's days).
     */
    /** Moves on every minute, so games that are over by the clock stop showing as live without new data. */
    private val minuteTick: StateFlow<Long> = flow { while (true) { emit(System.currentTimeMillis() / 60_000L); delay(60_000L) } }
        .stateIn(scope, SharingStarted.Eagerly, System.currentTimeMillis() / 60_000L)

    private class KnownInputs(val ev: List<SportsEvent>, val extra: List<SportsEvent>)

    /**
     * Painted copies of [known]'s games, kept while the colours stay the same. Season games
     * used to be painted again every minute: thousands of new copies a minute, and a new list
     * each time, which made the Sports pages and the channel search work everything out again.
     */
    private object KnownPaint {
        var version = -1
        var lastEv: List<SportsEvent>? = null
        var lastExtra: List<SportsEvent>? = null
        var painted = java.util.IdentityHashMap<SportsEvent, SportsEvent>()
        /** Saved games shown as ended because they were live too long ago, by the saved copy. */
        var ended = java.util.IdentityHashMap<SportsEvent, SportsEvent>()
        var result: List<SportsEvent>? = null
    }

    val known: StateFlow<List<SportsEvent>> = combine(
        combine(events, scheduleData, tsdbData, aheadData, lookedUp) { ev, s, t, a, lu ->
            val seen = HashSet<String>(ev.size * 2)
            ev.forEach { seen += dedupeKey(it) }
            val extra = (a.values.flatMap { it.events } + s.values.flatMap { it.events } + t.values.flatMap { it.events } + lu.values.flatMap { it.events })
                .filter { seen.add(dedupeKey(it)) }
            KnownInputs(ev, extra)
        },
        TeamColors.version,
        minuteTick
    ) { inp, version, _ ->
        val k = KnownPaint
        // Saved schedules can be days old: a game they still call live is over, and one they
        // still call upcoming that started hours ago is left out (the scoreboard, in `ev`,
        // has the real result for recent days). Checked every minute, by the clock.
        val now = System.currentTimeMillis()
        val fresh = k.version != version || k.lastEv !== inp.ev || k.lastExtra !== inp.extra
        if (k.lastExtra !== inp.extra) k.ended = java.util.IdentityHashMap()
        // (What SportsStale.fixSaved does, keeping each ended copy so it isn't made again every minute.)
        val all = ArrayList<SportsEvent>(inp.ev.size + inp.extra.size)
        all.addAll(inp.ev)
        for (e in inp.extra) {
            if (SportsStale.isStalePre(e, now)) continue
            all += if (SportsStale.isStaleLive(e, now)) k.ended.getOrPut(e) { SportsStale.fix(e, now) } else e
        }
        if (fresh) {
            // Games further ahead come from team schedules and season files, which often have no
            // colours: the same ones as the page's own days and the rest of the app.
            TeamColors.learnAll(all)
            val keep = java.util.IdentityHashMap<SportsEvent, SportsEvent>(all.size * 2)
            if (k.version == version) for (e in all) {
                val p = k.painted[e]
                if (p != null) keep[e] = p
            }
            k.painted = keep
            k.version = version; k.lastEv = inp.ev; k.lastExtra = inp.extra
        }
        val out = all.map { e -> k.painted.getOrPut(e) { TeamColors.paint(e) } }
        // Nothing changed since last minute: the same list, so nothing downstream runs again.
        val last = k.result
        if (last != null && last.size == out.size && last.indices.all { last[it] === out[it] }) last
        else out.also { k.result = it }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /**
     * The same weekly wrestling show in the schedule file and in your guide, up to a day and a
     * bit apart: TheSportsDB sometimes files a US evening show under the wrong day (SmackDown,
     * Friday 8 pm Eastern, listed as Thursday 8 pm: midnight UTC put on the Friday date).
     * Your guide's airing is the real one, so the schedule's copy gives way to it.
     */
    private fun sameShowShifted(guide: SportsEvent, fx: SportsEvent): Boolean {
        if (SportsCatalog.league(fx.leagueId)?.sport != Sport.WRESTLING) return false
        if (kotlin.math.abs(guide.startMs - fx.startMs) > 30 * HOUR) return false
        val a = SportsCatalog.norm(wrestlingHeadline(guide.title)).trim()
        val b = SportsCatalog.norm(wrestlingHeadline(fx.title)).trim()
        return a.length >= 3 && b.length >= 3 && (a == b || a.contains(b) || b.contains(a))
    }

    /**
     * One wrestling show aired at different times (USA at 8 pm, a later or overseas feed at 1 am):
     * one entry, at the earliest airing, with every channel and its time. Airings of the same show
     * within 12 hours of the first count as one; next week's episode never does.
     */
    private fun mergeWrestlingAirings(guide: List<SportsEvent>): List<SportsEvent> {
        val (wrestling, rest) = guide.partition { SportsCatalog.league(it.leagueId)?.sport == Sport.WRESTLING }
        if (wrestling.size < 2) return guide
        val out = ArrayList<SportsEvent>(wrestling.size)
        val byShow = wrestling.groupBy { it.leagueId + "|" + SportsCatalog.norm(wrestlingHeadline(it.title)).trim() }
        for ((_, airings) in byShow) {
            var run = ArrayList<SportsEvent>()
            fun flush() {
                if (run.isEmpty()) return
                val first = run.first()
                out += if (run.size == 1) first else first.copy(
                    // On now if any airing is; otherwise the first airing's state.
                    state = if (run.any { it.state == GameState.LIVE }) GameState.LIVE else first.state,
                    guideHits = run.flatMap { it.guideHits }.distinctBy { (key, p) -> key + "|" + p.startMs },
                    endMs = run.mapNotNull { it.endMs }.maxOrNull() ?: first.endMs,
                    subtitle = first.subtitle ?: run.firstNotNullOfOrNull { it.subtitle },
                    word = first.word ?: run.firstNotNullOfOrNull { it.word }
                )
                run = ArrayList()
            }
            for (ev in airings.sortedBy { it.startMs }) {
                if (run.isNotEmpty() && ev.startMs - run.first().startMs > 12 * HOUR) flush()
                run += ev
            }
            flush()
        }
        return rest + out
    }

    private fun dedupeKey(ev: SportsEvent): String = ev.espnId?.let { "e:$it" } ?: ev.id

    private val _matches = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    // The normal round honours these requests too (notably prelims and games with a saved link).
    // A pass that was already underway cannot replace a newer explicit result.
    private class GameSearch(val expiresAt: Long)
    private val gameSearches = mutableMapOf<String, GameSearch>()
    private val gameSearchLock = Mutex()
    private val matchSaveLock = Mutex()
    @Volatile private var initialMatchesRead = false
    private var channelEdits = 0L
    /** Channels found for a live game whose guide has had something else on for a while, by game (see [rebuildLiveScores]). */
    private val _movedOn = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    /** Streams your sports add-ons gave for games, by profile and then event id. */
    private val savedAddonLive = MutableStateFlow<Map<Int, Map<String, SportsAddonRetry.Saved>>>(emptyMap())
    /** The same for the profile in use, by event id. */
    private val _addonLive: StateFlow<Map<String, List<ChannelMatch>>> =
        combine(savedAddonLive, prefs.activeProfileId) { all, profile -> all[profile].orEmpty().mapValues { it.value.streams } }
            .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptyMap())
    private val addonLooks = SportsAddonLooks(scope)

    /** Your channel order (Live TV › Playback › Backups & Game Channels), as Sports uses it. */
    val channelOrder: StateFlow<SportsChannelSort> = prefs.settings.map { SportsChannelSort.from(it) }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, SportsChannelSort())

    private class RankedMatches(
        val order: Pair<String, SportsChannelSort>,
        val playlists: Map<String, List<ChannelMatch>>,
        val addons: Map<String, List<ChannelMatch>>,
        val matches: Map<String, List<ChannelMatch>>,
    )

    // Used only by the single matches collector. Add-on lookups can update one game at a time.
    private var lastRankedMatches: RankedMatches? = null
    /**
     * Event id -> the channels showing it, best first, with your "Channels from" region's
     * channels moved up. That's done here, on what's already matched, so changing the region
     * never searches the guide again (with no region chosen this is the list as it was).
     */
    private val visiblePlaylistMatches = combine(_matches, titleExclusions, _movedOn) { existing, exclusions, movedOn ->
        exclusions.visibleMatches(existing).withMovedOn(movedOn)
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())
    val matches: StateFlow<Map<String, List<ChannelMatch>>> = combine(
        visiblePlaylistMatches,
        settings.map { it.channelRegion }.distinctUntilChanged(),
        channelOrder,
        _addonLive
    ) { visible, region, sort, addon ->
        if (sort.enabled) return@combine rankGameMatches(visible, region, sort, addon)
        lastRankedMatches = null
        val m = if (region.isBlank()) visible else visible.mapValues { (_, list) -> ChannelRegions.regionFirst(list, region).doubtfulLast() }
        // Streams from your sports addons (HighFly…) go after your own channels.
        if (addon.isEmpty()) m else {
            val out = HashMap(m)
            for ((id, extra) in addon) if (extra.isNotEmpty()) out[id] = m[id].orEmpty() + extra
            out
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private fun rankGameMatches(
        visible: Map<String, List<ChannelMatch>>,
        region: String,
        sort: SportsChannelSort,
        addons: Map<String, List<ChannelMatch>>,
    ): Map<String, List<ChannelMatch>> {
        val order = region to sort
        val previous = lastRankedMatches?.takeIf { it.order == order }
        val heights = HashMap<Pair<String, String?>, Int>()
        val ids = visible.keys + addons.keys
        val ranked = buildMap(ids.size) {
            for (id in ids) {
                val playlistMatches = visible[id].orEmpty()
                val addonMatches = addons[id].orEmpty()
                if (playlistMatches.isEmpty() && addonMatches.isEmpty()) continue
                val saved = previous?.takeIf { it.playlists[id] == visible[id] && it.addons[id] == addons[id] }
                    ?.matches?.get(id)
                val ordered = saved ?: sort.ordered(ChannelRegions.regionFirst(playlistMatches, region) + addonMatches) { match ->
                    val name = match.channel.name
                    heights.getOrPut(name to match.quality) { sportsMatchQuality(name, match.quality)?.height ?: 0 }
                }
                put(id, ordered)
            }
        }
        lastRankedMatches = RankedMatches(order, visible, addons, ranked)
        return ranked
    }

    /** Add-ons that give live game streams (Backups & Game Channels' order). */
    suspend fun liveStreamAddonNames(): List<String> = addonSource.liveStreamAddonNames()

    /** An explicit live lookup for one game, independent of the replay cache. */
    internal suspend fun liveAddonsForEndedGame(ev: SportsEvent): List<LiveChannel> = withContext(Dispatchers.IO) {
        addonSource.findLive(ev).map { it.channel }
    }

    // ---- games from the sports addons you have installed (see SportsAddonSource)

    private val _addonVod = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    /** Finished games: event id -> their replays and highlights from your sports addons. */
    val vodMatches: StateFlow<Map<String, List<ChannelMatch>>> = _addonVod.asStateFlow()
    private val _vodAddons = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    /** Finished games, once looked for: event id -> names of your addons that offer replays at all (empty: none). */
    val vodAddons: StateFlow<Map<String, List<String>>> = _vodAddons.asStateFlow()
    private val _suggestNuvioSports = MutableStateFlow(false)
    /** Nuvio Live Sports isn't installed: a finished game with no replays recommends it. */
    val suggestNuvioSports: StateFlow<Boolean> = _suggestNuvioSports.asStateFlow()
    private val addonJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /**
     * A game page opened: look for it in your sports addons (live streams, or for a finished game its
     * replays and highlights). Nothing is asked until a game is opened; while it's open it looks
     * again until shortly after the start (see [SportsAddonRetry]): streams appear close to then.
     */
    fun openGame(ev: SportsEvent) {
        findChannelsNow(ev)
        addonJobs.remove(ev.id)?.cancel()
        if (ev.state == GameState.POST) lookForVideos(ev)
        if (ev.state == GameState.POST) {
            // Already being looked for since the card was highlighted: carry on with that.
            val prefetch = replayPrefetch.takeForOpen(ev.id)
            if (prefetch != null) {
                addonJobs[ev.id] = prefetch
                return
            }
            if (vodFresh(ev.id)) return
        }
        addonJobs[ev.id] = scope.launch {
            var rounds = 0
            var found = false
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                if (sharedLook(ev)) found = true
                delay(SportsAddonRetry.nextDelayMs(ev, ++rounds, found, System.currentTimeMillis()) ?: break)
            }
        }
    }

    private val gameChannelSearches = SportsGameChannelSearches()
    private val findJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /**
     * A game that's on (or about to be) with no channel yet was opened, or asked for with Hold OK:
     * look for its channels right now, on their own, instead of waiting for the next full search
     * (which can be ten minutes off), and keep looking every minute while the page is open.
     */
    fun findChannelsNow(ev: SportsEvent) {
        if (ev.state == GameState.POST || !ev.hasTime) return
        if (ev.startMs > System.currentTimeMillis() + SportsMatcher.AHEAD_MS) return
        if (!_matches.value[ev.id].isNullOrEmpty()) return
        if (findJobs.containsKey(ev.id)) return
        val pending = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            var round = 0
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                if (!_matches.value[ev.id].isNullOrEmpty()) break
                // Cancelling this attempt for Find Channels leaves the normal retry timer intact.
                val found = gameChannelSearches.searchAutomatically(ev.id) { findOnce(ev) }
                if (found || ++round >= 10 || viewers.value == 0) break
                delay(60_000L)
            }
        }
        if (findJobs.putIfAbsent(ev.id, pending) != null) {
            pending.cancel()
            return
        }
        pending.invokeOnCompletion { findJobs.remove(ev.id, pending) }
        pending.start()
    }

    private suspend fun findOnce(ev: SportsEvent): Boolean = withContext(Dispatchers.Default) {
        val scanContext = coroutineContext
        matchingCheckpoint()
        val live = prefs.settings.first()
        val user = prefs.userState.first()
        val channels = matchChannels(live, user)
        if (channels.isEmpty()) return@withContext false
        _finding.update { it + 1 }
        try {
            val now = System.currentTimeMillis()
            val picks = SportsPickedChannels.resolve(settings.value, channelStore.allDisplayChannels.value)
            val current = events.value.firstOrNull { it.id == ev.id } ?: ev
            val result = withContext(automaticMatchJob.asContextElement(scanContext[kotlinx.coroutines.Job])) {
                sportsCatching {
                    matcher.match(SportsMatcher.Input(
                        events = listOf(current), channels = channels, quality = user.channelQuality,
                        shiftMs = live.epgOffsetMinutes * MINUTE, settings = picks, now = now, cacheSlots = false
                    ))
                }.getOrNull()
            } ?: return@withContext false
            scanContext.ensureActive()
            matchingCheckpoint()
            val found = result.matches[ev.id].orEmpty()
            val took = System.currentTimeMillis() - now
            if (found.isEmpty()) {
                LiveTvLoadReport.add("Sports: looked for ${ev.title} directly: nothing yet (${took} ms)")
                return@withContext false
            }
            LiveTvLoadReport.add("Sports: found ${found.size} channels for ${ev.title} by looking for it directly in ${took} ms (${found.first().how.englishText()})")
            _matches.update { it + (ev.id to found) }
            rebuildLiveScores()
            true
        } finally {
            _finding.update { it - 1 }
        }
    }

    private val vodAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val replayPrefetch = SportsReplayPrefetch(scope, WARM_DELAY_MS)

    /** Replays found for this game a few minutes ago at most: no need to ask again. */
    private fun vodFresh(eventId: String): Boolean =
        _addonVod.value[eventId]?.isNotEmpty() == true &&
            System.currentTimeMillis() - (vodAt[eventId] ?: 0L) < VOD_FRESH_MS

    /**
     * A finished game's card is highlighted: start looking for its replays now (after a moment, so
     * moving across cards asks for nothing), so they're there when the game is opened. Only the
     * card you're on is looked for.
     */
    fun warmGame(ev: SportsEvent) {
        if (ev.state != GameState.POST || addonJobs.containsKey(ev.id) || vodFresh(ev.id)) {
            replayPrefetch.cancelPending()
            return
        }
        replayPrefetch.schedule(ev.id) {
            lookForVideos(ev)
            lookInAddons(ev)
        }
    }

    internal fun cancelPendingReplayPrefetch(eventId: String? = null) {
        replayPrefetch.cancelPending(eventId)
    }

    // ---- official videos (see SportsVideos)

    private val _videos = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    /** Finished games: event id -> their official highlights, recaps and condensed games. */
    val videoMatches: StateFlow<Map<String, List<ChannelMatch>>> = _videos.asStateFlow()
    private val videoAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val videoJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /** A finished game's official videos, looked for once (again after a while: they keep coming for a few hours). */
    private fun lookForVideos(ev: SportsEvent) {
        if (ev.state != GameState.POST) return
        val at = videoAt[ev.id]
        val have = _videos.value[ev.id]
        val fresh = if (have.isNullOrEmpty()) VIDEO_EMPTY_FRESH_MS else VIDEO_FRESH_MS
        if (at != null && System.currentTimeMillis() - at < fresh) return
        if (videoJobs[ev.id]?.isActive == true) return
        videoJobs[ev.id] = scope.launch {
            try {
                val espn = runCatching { summaryFor(ev)?.videos }.getOrNull().orEmpty()
                val found = videos.find(ev, espn).map { SportsVideos.match(it) }
                _videos.update { it + (ev.id to found) }
                videoAt[ev.id] = System.currentTimeMillis()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                _videos.update { if (it.containsKey(ev.id)) it else it + (ev.id to emptyList()) }
            } finally {
                videoJobs.remove(ev.id)
            }
        }
    }

    /** A picked video ready to play (NHL's and YouTube's links are worked out now); null: it can't be. */
    suspend fun playableVideo(ch: LiveChannel): LiveChannel? =
        if (SportsVideos.needsResolving(ch)) videos.playable(ch) else ch

    /** [lookInAddons], sharing one that's already running for this game (see [SportsAddonLooks]). */
    private suspend fun sharedLook(ev: SportsEvent): Boolean =
        addonLooks.look("${prefs.currentProfile}|${ev.id}|${ev.state == GameState.POST}") { lookInAddons(ev) }

    /**
     * [channel] (a game's stream from a sports add-on) stopped working: its add-on is asked for a
     * new link, which also takes the old one's place in the game's list. Null when there isn't one.
     */
    suspend fun renewAddonStream(channel: LiveChannel): LiveChannel? {
        val profile = prefs.currentProfile
        val fresh = addonSource.renew(channel) ?: return null
        savedAddonLive.update { all ->
            val games = all[profile] ?: return@update all
            all + (profile to games.mapValues { (_, saved) ->
                if (saved.streams.none { it.channel.key == channel.key }) saved
                else SportsAddonRetry.Saved(
                    saved.streams.map { if (it.channel.key == channel.key) it.copy(channel = fresh) else it }, saved.givenAt
                )
            })
        }
        return fresh
    }

    /** One look through your sports addons for [ev], shown add-on by add-on as each answers; true when something was found. */
    private suspend fun lookInAddons(ev: SportsEvent): Boolean {
        val profile = prefs.currentProfile
        fun show(found: SportsAddonSource.Found, done: Boolean) {
            // What was found before stays until its own add-on answers (a finished game has none).
            savedAddonLive.update { all ->
                val games = all[profile].orEmpty()
                val before = games[ev.id]
                val next = when {
                    ev.state != GameState.POST -> SportsAddonRetry.update(
                        before, found.live, found.asked, System.currentTimeMillis(), finished = done, playing = playback.state.value.channelKey
                    )
                    done -> null
                    else -> before
                }
                all + (profile to if (next == null || next.streams.isEmpty()) games - ev.id else games + (ev.id to next))
            }
            if (done || found.vod.isNotEmpty()) _addonVod.update { it + (ev.id to found.vod) }
            _vodAddons.update { it + (ev.id to found.vodAddons) }
            _suggestNuvioSports.value = found.suggestNuvioSports
        }
        val found = try {
            addonSource.find(ev) { show(it, false) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        if (found != null) {
            show(found, true)
            if (ev.state == GameState.POST) vodAt[ev.id] = System.currentTimeMillis()
        } else if (ev.state == GameState.POST) {
            // Couldn't ask: show the "nothing found" text rather than "looking" forever.
            _addonVod.update { it + (ev.id to emptyList()) }
        }
        return found != null && (found.live.isNotEmpty() || found.vod.isNotEmpty())
    }

    /** The game page was closed: stop looking. */
    fun closeGame(eventId: String) {
        findJobs.remove(eventId)?.cancel()
        addonJobs.remove(eventId)?.cancel()
    }

    /** Live TV's "Switch to a backup channel" setting: also covers moving to another channel showing the game. */
    private val backupOn: StateFlow<Boolean> = prefs.settings.map { it.autoBackupChannel }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, true)

    // Load off the UI thread and keep lookups in memory. Bound each profile's history.
    private val gameHistory by lazy { context.getSharedPreferences("sports_game_history", Context.MODE_PRIVATE) }
    private data class SavedStation(val key: String, val backup: Boolean)
    private val recentGames = java.util.concurrent.ConcurrentHashMap<Int, Map<String, SavedStation>>()

    private fun loadGames(profile: Int): Map<String, SavedStation> = recentGames.computeIfAbsent(profile) {
        runCatching {
            val rows = org.json.JSONArray(gameHistory.getString(profile.toString(), "[]") ?: "[]")
            buildMap<String, SavedStation> {
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONArray(i)
                    put(row.getString(0), SavedStation(row.getString(1), row.optBoolean(2)))
                }
            }
        }.getOrDefault(emptyMap())
    }

    // Explicit picks are available immediately, even when Back beats the first video frame.
    // A single writer orders rapid switches and keeps persistence off the player thread.
    private data class GamePick(val profile: Int, val event: String, val channel: String, val backup: Boolean = false)
    private val pendingPicks = java.util.concurrent.ConcurrentHashMap<Pair<Int, String>, GamePick>()
    private val gameWrites = kotlinx.coroutines.channels.Channel<GamePick>(kotlinx.coroutines.channels.Channel.UNLIMITED)

    internal fun rememberBackup(event: String, channel: String) {
        val pick = GamePick(prefs.currentProfile, event, channel, backup = true)
        pendingPicks[pick.profile to event] = pick
        gameWrites.trySend(pick)
    }

    internal suspend fun savedGameChannel(id: String): String? {
        val profile = prefs.currentProfile
        val games = recentGames[profile] ?: withContext(Dispatchers.IO) { loadGames(profile) }
        return pendingPicks[profile to id]?.channel ?: games[id]?.key
    }

    internal fun isGameBackup(id: String, key: String): Boolean {
        val profile = prefs.currentProfile
        pendingPicks[profile to id]?.let { return it.channel == key }
        return recentGames[profile]?.get(id)?.let { it.backup && it.key == key } == true
    }

    internal fun lastGameChannel(id: String): String? {
        val profile = prefs.currentProfile
        return pendingPicks[profile to id]?.channel ?: recentGames[profile]?.get(id)?.key
    }

    init {
        scope.launch {
            loadGames(prefs.currentProfile)
            combine(SportsLive.picked, playback.state.map { state ->
                state.channelKey.takeIf { state.isPlaying && state.catchupTitle == null }
            }.distinctUntilChanged()) { pick, playing ->
                pick?.takeIf { it.first == playing }
            }.distinctUntilChanged().collect { selection ->
                val (channel, event) = selection ?: return@collect
                // Ignore a delayed playing callback from the station just switched away from.
                if (SportsLive.picked.value == selection && lastGameChannel(event) != channel) {
                    gameWrites.trySend(GamePick(prefs.currentProfile, event, channel))
                }
            }
        }
        scope.launch {
            for (pick in gameWrites) {
                val (profile, event, channel, backup) = pick
                val games = LinkedHashMap(loadGames(profile))
                games.remove(event)
                games[event] = SavedStation(channel, backup)
                while (games.size > 64) games.remove(games.keys.first())
                recentGames[profile] = games
                pendingPicks.remove(profile to event, pick)
                val rows = org.json.JSONArray()
                games.forEach { (id, station) -> rows.put(org.json.JSONArray().put(id).put(station.key).put(station.backup)) }
                gameHistory.edit().putString(profile.toString(), rows.toString()).apply()
            }
        }
        // A channel showing a live game won't play or keeps freezing: the player asks here for
        // the next one showing it (wherever the game was started from: here, the Calendar, a
        // reminder, the guide).
        playback.gameFailover = ::nextChannelForGame
        playback.renewGameStream = ::renewAddonStream
        playback.onBackupSwitched = { failed -> probeHistory.recordBackup(prefs.currentProfile, failed) }
        watchDelayedScores()
        // A game picked to watch, or streams found in your sports add-ons: the player's score,
        // game card and game panel follow them straight away.
        scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
            combine(_addonLive, SportsLive.picked) { _, _ -> Unit }.collect { runCatching { rebuildLiveScores() } }
        }
        // Excluded titles changed: regroup the last guide hits without searching the guide again.
        scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
            titleExclusions.drop(1).collect { exclusions ->
                val days = guideEvents(guideListings.value, exclusions)
                if (days != guideData.value) guideData.value = days
            }
        }
    }

    /**
     * The next channel for the game [failedKey] is showing: its other copies (FHD, HD, SD) first,
     * then the other channels sure to be showing it, in the game page's order (your region first).
     */
    private fun nextChannelForGame(failedKey: String, canTry: (LiveChannel) -> Boolean): LiveChannel? {
        if (!backupOn.value) return null
        val all = matches.value
        val game = backupGame(failedKey, events.value, all, SportsLaunch.pickedGame(failedKey), System.currentTimeMillis())
            ?: return null
        // The switched-to channel carries the game on, so a second failure stays with it.
        return sameGameBackup(game, failedKey, all, canTry)?.also { SportsLaunch.pickGame(game.id, it.key) }
    }

    /** The "Live & Upcoming" row title, resolved here so the row builder (no Context) stays testable. */
    internal fun liveUpcomingTitle(): String = context.inAppLanguage().getString(R.string.iptv_sports_live_upcoming)

    /** A live game and the other channels showing it (see [gameChannelsFor]). */
    data class GameChannels(
        val title: String,
        val channels: List<LiveChannel>,
        /** The game, and how each channel was matched to it (for what its guide says). */
        val event: SportsEvent? = null,
        val matched: Map<String, ChannelMatch> = emptyMap()
    ) {
        /** What [ch]'s guide says about the game ([onNow]: what's on it now), for the backup lists. */
        internal fun guideFor(context: Context, ch: LiveChannel, onNow: com.nuvio.tv.livetv.model.EpgProgram?, now: Long, use24h: Boolean): GuideLine? {
            val ev = event ?: return null
            val m = matched[ch.key] ?: return null
            // An add-on's stream of the game has no guide: it's the game itself.
            if (ch.sourceId == SportsAddonSource.SOURCE_ID) return GuideLine(GuideKind.NOW, context.inAppLanguage().getString(R.string.iptv_sports_addon_stream), null)
            return guideLine(context, ev, m, onNow, now, use24h)
        }
    }

    /** The game [channelKey] is showing (see [backupGame]) and its channel list. */
    private fun liveGameOn(channelKey: String): Pair<SportsEvent, List<ChannelMatch>>? {
        val all = matches.value
        val game = backupGame(channelKey, events.value, all, SportsLaunch.pickedGame(channelKey), System.currentTimeMillis())
            ?: return null
        return game to all[game.id].orEmpty()
    }

    /**
     * The player's backup lists (Right twice, the bar's Backups button): the live game (or one
     * starting within 15 minutes) that [channelKey] is showing, and every other channel showing it
     * in the game page's order (your region first), the same channels "won't play" moves through,
     * then the game's streams from your sports add-ons. [exclude]: channels the list already shows
     * (this channel's own copies). Null when the channel isn't showing a game we know of, Sports is
     * off, or there is nothing else.
     */
    fun gameChannelsFor(channelKey: String, exclude: Set<String> = emptySet()): GameChannels? {
        if (!settings.value.showInSidebar) return null
        val (ev, list) = liveGameOn(channelKey) ?: return null
        val playing = list.first { it.channel.key == channelKey }
        val copyKey = SportsMatcher.copyKey(playing.channel)
        val picked = list.asSequence()
            .filter { it.channel.key != channelKey && it.channel.key !in exclude }
            // Your channels, then the game's streams from your sports add-ons (official videos stay on the game page).
            .filter { it.channel.sourceId != SportsVideos.SOURCE_ID }
            .filter { it.sure || it.score >= 150 || SportsMatcher.copyKey(it.channel) == copyKey }
            .distinctBy { it.channel.key }
            .toList()
        val others = picked.map { it.channel }
        if (others.isEmpty()) return null
        val league = SportsCatalog.league(ev.leagueId)
        val sides = if (league != null) ev.ordered(league.sport) else ev.sides
        val title = if (sides.size == 2) sides.joinToString(" " + context.inAppLanguage().getString(R.string.iptv_calendar_vs) + " ") { it.team.name } else ev.title
        return GameChannels(title, others, ev, picked.associateBy { it.channel.key })
    }

    private val liveLookAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val liveLookJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /**
     * A live game (or one starting within half an hour) is being watched or picked somewhere other
     * than its game page (the player, Quick Channels' Games list, Multiview): its streams from your
     * sports add-ons are looked for, so they show next to your channels. Asked once every few
     * minutes at most; nothing when the game page is already looking.
     */
    fun lookForLiveStreams(ev: SportsEvent) {
        if (!settings.value.showInSidebar) return
        val now = System.currentTimeMillis()
        val on = ev.state == GameState.LIVE || (ev.state == GameState.PRE && ev.startMs - now < 30 * MINUTE)
        if (!on) return
        if (addonJobs[ev.id]?.isActive == true || liveLookJobs[ev.id]?.isActive == true) return
        if (now - (liveLookAt[ev.id] ?: 0L) < LIVE_LOOK_MS) return
        liveLookAt[ev.id] = now
        liveLookJobs[ev.id] = scope.launch {
            try { sharedLook(ev) } finally { liveLookJobs.remove(ev.id) }
        }
    }

    fun lookForLiveStreams(eventId: String) {
        events.value.firstOrNull { it.id == eventId }?.let { lookForLiveStreams(it) }
    }

    /** The game [channelKey] is showing (if any): its add-on streams (see [lookForLiveStreams]). */
    fun lookForStreamsOn(channelKey: String) {
        if (!settings.value.showInSidebar) return
        liveGameOn(channelKey)?.first?.let { lookForLiveStreams(it) }
    }

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _matching = MutableStateFlow(false)
    /** Looking through your channels and guide (the first time takes a few seconds). */
    /** Games being looked for one at a time (see [findChannelsNow]). */
    private val _finding = MutableStateFlow(0)
    val matching: StateFlow<Boolean> = combine(_matching, _finding) { all, one -> all || one > 0 }
        .stateIn(scope, SharingStarted.Eagerly, false)
    private val _problem = MutableStateFlow<String?>(null)
    /** Something went wrong getting scores (shown quietly on the page). */
    val problem: StateFlow<String?> = _problem.asStateFlow()
    private val _updatedAt = MutableStateFlow(0L)
    val updatedAt: StateFlow<Long> = _updatedAt.asStateFlow()

    private val viewers = MutableStateFlow(0)
    private val foreground = MutableStateFlow(true)
    private val kick = MutableStateFlow(0)
    @Volatile private var started = false
    /** The saved games are read (see [start]); channel searching waits for it. */
    private val cacheLoaded = MutableStateFlow(false)

    /** Starts the background updates (once). Called by the app as it starts. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            com.nuvio.tv.livetv.data.PlaybackMemory.compact.collect { if (it) matcher.releaseIndexes() }
        }
        scope.launch {
            com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.collect { playing ->
                kick.value++
                if (!playing && matchMissed) matchRetry.value++
            }
        }
        scope.launch {
            // Reading the saved scores is a lot of work at start-up: low priority, so the screen
            // and the video come first.
            val t0 = System.currentTimeMillis()
            // The Sports page's own leagues (yours and your region's) first, at normal speed: the
            // background threads are busy with the guide at start-up, and reading everything there
            // took over 20 seconds before the page had anything to show.
            val first = runCatching {
                val f = SportsFollows.fromJson(prefs.sportsMineJson.first())
                val st = SportsSettings.fromJson(prefs.sportsSettingsJson.first())
                    .copy(showInSidebar = prefs.sportsShowInSidebarNow())
                SportsCatalog.leagues.filter { it.espnPath != null && (isMine(it, f) || SportsCatalog.shown(it, st)) }.map { it.id }.toSet()
            }.getOrDefault(emptySet())
            // A league fetched meanwhile (a league page opened at once, see focusLeague) is newer than its saved copy.
            withContext(Dispatchers.IO) { runCatching { leagueData.update { readSavedScores(first) + it } } }
            withContext(Dispatchers.IO) { runCatching { loadSpreads() } }
            // Which leagues have a table (a small file): read now so league pages know at once whether to offer one.
            withContext(Dispatchers.IO) { runCatching { loadTableSupport() } }
            withContext(Dispatchers.IO) {
                runCatching {
                    val mine = SportsFollows.fromJson(prefs.sportsMineJson.first())
                    val saved = readSavedAhead(mine)
                    // Anything fetched meanwhile is newer than the saved copy.
                    if (saved.isNotEmpty()) aheadData.update { saved + it }
                    readSavedMine(mine)
                }
            }
            val tFirst = System.currentTimeMillis()
            scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) { loadSavedTv() }
            // The other leagues' saved scores (well over a hundred files) are read when something
            // needs them (the Sports page, a Home Sports row, a followed game) or a few minutes after
            // Home is drawn, not at start-up: that read took the processor and memory Home needed.
            awaitOtherLeaguesWanted()
            withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) { runCatching { loadCache(skip = first) } }
            cacheLoaded.value = true
            LiveTvLoadReport.add(
                "Sports: saved scores read in ${(System.currentTimeMillis() - t0) / 1000.0} s (${leagueData.value.size} leagues; " +
                    "${first.size} of the page's own in ${(tFirst - t0) / 1000.0} s)"
            )
            awaitFirstRound()
            scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) { runCatching { guideDb.dropSportsRows() } }
            runCatching { updateLoop() }.onFailure { Log.w(TAG, "Sports updates stopped", it) }
        }
        scope.launch { matchLoop() }
    }

    /** A Home Sports row is shown: it lists games from every league, so their saved scores are read now. */
    fun wantAllSavedScores() { otherLeaguesWanted.value = true }

    private val otherLeaguesWanted = MutableStateFlow(false)

    private suspend fun awaitOtherLeaguesWanted() {
        val t0 = System.currentTimeMillis()
        while (viewers.value == 0 && !otherLeaguesWanted.value && !followedGameOn() && SportsLive.pins.value.isEmpty() &&
            !com.nuvio.tv.livetv.startup.AppSettled.settledFor(OTHER_LEAGUES_AFTER_HOME, OTHER_LEAGUES_FALLBACK)
        ) {
            withTimeoutOrNull(1_000) { combine(viewers, otherLeaguesWanted) { v, w -> v > 0 || w }.first { it } }
        }
        val waited = System.currentTimeMillis() - t0
        if (waited > 1_000) LiveTvLoadReport.add("Sports: other leagues' saved scores read ${waited / 1000} s after start-up")
    }

    /**
     * The first scores round (network) waits, so it doesn't land while Home is loading: until
     * the Sports page opens, a followed team is playing with Scoring Alerts on, or Home has been
     * up for a while (or the app has been, when it opened straight on Live TV). The saved scores
     * show meanwhile.
     */
    private suspend fun awaitFirstRound() {
        val t0 = System.currentTimeMillis()
        while (viewers.value == 0 && !followedGameOn() &&
            !com.nuvio.tv.livetv.startup.AppSettled.settledFor(FIRST_ROUND_AFTER_HOME, FIRST_ROUND_FALLBACK)
        ) {
            withTimeoutOrNull(1_000) { viewers.first { it > 0 } }
        }
        LiveTvLoadReport.add("Sports: first update ${(System.currentTimeMillis() - t0) / 1000} s after the saved scores")
    }

    /** A followed team's game on now (by the clock, from the saved scores), with Scoring Alerts on. */
    private fun followedGameOn(): Boolean {
        val f = follows.value
        val alerts = settings.value.scoringAlerts && !f.isEmpty
        val leagues = settings.value.leagueAlerts
        val picked = f.alertGames.mapTo(HashSet()) { it.eventId }
        if (!alerts && picked.isEmpty()) return false
        val now = System.currentTimeMillis()
        return (leagueData.value.values + weekData.value.values).any { d ->
            d.events.any { ev ->
                ev.hasTime && ev.state != GameState.POST && now >= ev.startMs - 5 * MINUTE && now < endEstimate(ev) &&
                    (ev.id in picked || (alerts && ev.sides.any { f.alertsFor(ev.leagueId, it.team.id, leagues) }))
            }
        }
    }

    /** The page shows every league (anything but My Sports), not only what you follow. */
    @Volatile private var viewAll = false

    /** What the page shows decides which leagues are kept fresh every half minute (see [updateOnce]). */
    fun setViewScope(all: Boolean) {
        if (viewAll == all) return
        viewAll = all
        kick.value++
    }

    /** The Sports page (or a game) is on screen: keep scores fresh. */
    fun setViewing(on: Boolean) {
        if (!on && viewers.value <= 1) viewAll = false
        viewers.update { (it + if (on) 1 else -1).coerceAtLeast(0) }
        if (on) {
            liveRepo.ensureLoaded(updateCheckDelayMs = 20_000)
            kick.value++
            // Nothing matched yet (or not for a while): do it now, don't wait for the next round.
            // (or one was put off while the app was away / video was playing, or the last one is
            // hours old).
            if (_matches.value.isEmpty() || matchMissed || System.currentTimeMillis() - lastMatchAt > SAFETY_ROUND) kickMatch("Sports page opened")
        }
    }

    fun setForeground(on: Boolean) {
        foreground.value = on
        if (on) {
            kick.value++
            // Something changed while the app was away: find channels for it now.
            if (matchMissed) kickMatch("app back in front")
        }
    }

    /** Update now (the page's refresh, a day picked). */
    fun refreshNow() {
        forceAll = true
        forceExtras = true
        kick.value++
    }

    @Volatile private var forceAll = false
    @Volatile private var forceExtras = false

    // ------------------------------------------------------------------ which leagues

    /**
     * Leagues shown on the Sports page by default (your region), plus any league you follow a
     * team or the whole league in, or have chosen to show from the Leagues dialog, minus those you turned off there. This is a
     * display scope, not a fetch one: every built-in league with live data is fetched for
     * everyone (see [allEspnLeagues], [updateOnce]) so browsing to a league outside this list
     * still works, just without the "your region" head start on the Hub's default view.
     */
    fun activeLeagues(s: SportsSettings = settings.value, f: SportsFollows = follows.value): List<League> {
        val mine = followedLeagueIds(f)
        return SportsCatalog.ordered(s).filter { SportsCatalog.isOn(it, s, mine) }
    }

    /** Every built-in league ESPN has data for, region and follows aside: the fetch scope. */
    fun allEspnLeagues(): List<League> = SportsCatalog.leagues.filter { it.espnPath != null }

    /**
     * Leagues you follow something in: your teams' leagues and the other competitions they play
     * in (cups, European games, a country's qualifiers), whole leagues, and top-bar leagues.
     */
    fun followedLeagueIds(f: SportsFollows = follows.value): Set<String> {
        val out = LinkedHashSet<String>()
        f.teams.forEach { t -> out += t.leagueId; out += SportsCatalog.relatedLeagues(t.leagueId) }
        out += f.leagues
        out += f.pins
        return out
    }

    private fun isMine(l: League, f: SportsFollows) = l.id in followedLeagueIds(f) || l.id in alertLeagueIds(f)

    /** Leagues of single games with score alerts on that haven't long finished (kept as up to date as your teams'). */
    private fun alertLeagueIds(f: SportsFollows): Set<String> {
        if (f.alertGames.isEmpty()) return emptySet()
        val since = System.currentTimeMillis() - ALERT_GAME_KEEP
        return f.alertGames.filter { it.startMs > since }.mapTo(HashSet()) { it.leagueId }
    }

    // ------------------------------------------------------------------ updates

    /**
     * How old nuvio-data's list of ready-made score files may get before it's asked for again.
     * Every minute while someone is looking at scores (the Sports page or a game, a followed
     * team's game on, pinned scores, a game with an alert or reminder on now); otherwise every
     * 5 minutes. With nobody looking, the leagues that use it are only checked every 45 minutes
     * or more anyway, so asking every minute only cost requests (most TVs just play a channel).
     */
    @Volatile private var indexMaxAge = MINUTE

    private fun scoresWatched(now: Long): Boolean {
        if (viewers.value > 0 || followedGameOn() || SportsLive.pins.value.isNotEmpty()) return true
        val required = requiredDuringPlayback()
        if (required.isEmpty()) return false
        for (map in listOf(leagueData.value, weekData.value)) {
            for (id in required) {
                val events = map[id]?.events ?: continue
                if (events.any { ev ->
                        ev.state == GameState.LIVE || (ev.state == GameState.PRE && ev.startMs in (now - 15 * MINUTE)..(now + 10 * MINUTE))
                    }) return true
            }
        }
        return false
    }

    private suspend fun updateLoop() {
        var lastKick = -1
        var lastFixtures = 0L
        var lastTv = 0L
        var lastColors = 0L
        suspend fun runExtras(force: Boolean) {
            // Followed schedules and league rows come first in their lanes; the rest runs side by side,
            // rather than eight jobs one after another with yours in the middle.
            suspend fun lane(name: String, block: suspend () -> Unit) {
                awaitVideoIdleIfSmall()
                val t0 = System.currentTimeMillis()
                sportsCatching { block() }.onFailure { Log.w(TAG, "Sports $name failed", it) }
                val took = System.currentTimeMillis() - t0
                if (took > 3_000) LiveTvLoadReport.add("Sports: $name took ${took / 1000.0} s")
            }
            val mine: suspend () -> Unit = {
                lane("team schedules") { updateSchedules(System.currentTimeMillis(), force) }
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                lane("non-league update") { updateTsdb(System.currentTimeMillis(), force) }
            }
            val windows: suspend () -> Unit = {
                lane("weeks further ahead") { updateAhead(System.currentTimeMillis(), force) }
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                lane("past days") { updatePast(System.currentTimeMillis()) }
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                lane("week ahead") { updateWeek(System.currentTimeMillis(), force) }
            }
            val extras: suspend () -> Unit = {
                if (System.currentTimeMillis() - lastTv > 4 * HOUR) {
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                    lane("TV listings") { updateTv() }
                    lastTv = System.currentTimeMillis()
                }
                if (System.currentTimeMillis() - lastColors > 12 * HOUR) {
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                    lane("team colours") { updateTeamColors() }
                    lastColors = System.currentTimeMillis()
                }
                if (System.currentTimeMillis() - lastFixtures > 12 * HOUR) {
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                    lane("fixtures") { updateFixtures() }
                    lastFixtures = System.currentTimeMillis()
                }
            }
            if (smallMemory) { mine(); windows(); extras() }
            else kotlinx.coroutines.coroutineScope {
                launch { mine() }
                launch { windows() }
                launch { extras() }
            }
        }
        var extrasJob: kotlinx.coroutines.Job? = null
        while (true) {
            val active = foreground.value && (settings.value.showInSidebar || viewers.value > 0)
            if (active) indexMaxAge = if (sportsCatching { scoresWatched(System.currentTimeMillis()) }.getOrDefault(true)) MINUTE else 5 * MINUTE
            // While video plays (Multiview, Live TV full screen, a movie) the scores are read on
            // the low-priority threads, so the players get to the processor first. With four
            // Multiview panes, score rounds at full priority every 10 s made every pane skip frames.
            val ctx = if (watching()) com.nuvio.tv.livetv.data.BackgroundWork.quiet else Dispatchers.IO
            if (active) withContext(ctx) { sportsCatching { updateOnce(System.currentTimeMillis()) } }.onFailure { Log.w(TAG, "Sports update failed", it) }
            if (active) withContext(ctx) { sportsCatching { updateRugbyLive(System.currentTimeMillis()) } }.onFailure { Log.w(TAG, "Live rugby update failed", it) }
            // Requested scoreboards and notifications keep their feeds. The catalogue that
            // only helps future browsing waits until the movie or episode closes.
            if (active && com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && requiredDuringPlayback().isNotEmpty()) {
                sportsCatching { updateTsdb(System.currentTimeMillis(), false, requiredOnly = true) }
                    .onFailure { Log.w(TAG, "Required sports update failed", it) }
                sportsCatching { updateFixtures(requiredOnly = true) }
                    .onFailure { Log.w(TAG, "Required sports fixtures update failed", it) }
            }
            // Week, past, and non-league requests can take minutes. Keep the live-score
            // round on its own clock even while those requests are still in progress.
            if (active && !com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && extrasJob?.isCompleted != false) extrasJob = scope.launch {
                // Cancel only speculative lanes. Their suspended continuations can
                // hold entire weeks of raw schedules; the score/alert loop is separate.
                val owner = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
                val stop = launch {
                    BackgroundWork.onDemandPlaying.first { it }
                    owner.cancel()
                }
                val force = forceExtras.also { forceExtras = false }
                try {
                    if (viewers.value == 0) delay(2_000)
                    runExtras(force)
                } finally {
                    stop.cancel()
                    if (force && !owner.isActive) forceExtras = true
                }
            }
            // Every 10 s with Sports on screen; every 20 s while video plays over it (Multiview,
            // full screen), which still keeps the scores on screen current.
            val wait = when {
                viewers.value > 0 && !watching() -> 10_000L
                viewers.value > 0 -> 20_000L
                else -> 30_000L
            }
            lastKick = kick.value
            withTimeoutOrNull(wait) { kick.first { it != lastKick } }
        }
    }

    /**
     * One scores round. [only]: just that league, right now (a league page opened before it had anything, see
     * [focusLeague]); it leaves the shared round's flags (loading, problem, forced refresh) alone.
     */
    private suspend fun updateOnce(now: Long, only: String? = null) {
        val s = settings.value
        val f = follows.value
        val viewing = viewers.value > 0
        val required = requiredDuringPlayback()
        val force = if (only != null) false else forceAll.also { forceAll = false }
        val focus = focused
        val data = leagueData.value
        val playingKey = playback.state.value.channelKey
        val playingLeagues = if (playingKey == null) emptySet() else visiblePlaylistMatches.value
            .filter { (_, list) -> list.any { it.channel.key == playingKey && it.sure } }
            .keys.mapNotNull { id -> events.value.firstOrNull { it.id == id && it.state == GameState.LIVE }?.leagueId }.toSet()
        // A league counts as "fast" when it needs to be right-up-to-date: one you follow, one
        // whose game is on screen, or one on the Hub's default view while you're looking at it.
        // Fast leagues are asked directly, exactly as before. Every other league — including
        // every one outside your region, which used never to be fetched at all — is kept warm
        // through the shared cache in nuvio-data instead, so "every league, not just your
        // region's" costs nothing extra against ESPN itself (see fetchViaSharedCache below).
        fun fastLeague(l: League) = isMine(l, f) || l.id in playingLeagues || SportsCatalog.shown(l, s) || l.id == focus
        // Low-memory TVs while a channel or video plays (and Sports isn't open): only the leagues
        // that are needed now (yours, the one on screen, score alerts). The rest wait until it stops.
        val videoHold = smallMemory && !viewing && videoBusy()
        val due = allEspnLeagues().filter { l ->
            if (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && l.id !in required) return@filter false
            if (!force && lastScoreFailureAt[l.id]?.let { now - it < MINUTE } == true) return@filter false
            if (only != null) return@filter l.id == only && now - lastChecked(l.id, data[l.id]) > 15_000
            if (videoHold && l.id !in required && l.id !in playingLeagues && !isMine(l, f)) return@filter false
            val d = data[l.id]
            val age = now - lastChecked(l.id, d)
            val live = d?.events?.any { it.state == GameState.LIVE || (it.state == GameState.PRE && it.startMs in (now - 15 * MINUTE)..(now + 10 * MINUTE)) } == true
            val nearNow = d?.events?.any { it.startMs in (now - 6 * HOUR)..(now + 6 * HOUR) } == true
            val mine = isMine(l, f)
            when {
                com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value -> age > (if (live) 45_000L else 5 * MINUTE)
                force -> age > 15_000
                // Every league with a game around now only when the page shows every league; on My
                // Sports, the leagues you follow and the page's own (the rest on their slower round).
                viewing && (viewAll || fastLeague(l)) && (live || nearNow) -> age > (if (live) 30_000 else 5 * MINUTE)
                viewing && fastLeague(l) -> age > (if (live) 30_000 else 5 * MINUTE)
                l.id in playingLeagues && s.scoreOnInfoBar -> age > 60_000
                mine && live -> age > (if (s.scoringAlerts || l.id in alertLeagueIds(f)) 45_000 else 90_000)
                mine -> age > 30 * MINUTE
                // Nobody's watching it and it isn't yours: a slow trickle through the shared
                // cache keeps it from staying empty forever once someone does browse to it.
                d == null -> age > 6 * HOUR
                else -> age > otherLeagueEvery(d, now)
            }
        }.sortedWith(compareByDescending<League> { l ->
            val evs = data[l.id]?.events.orEmpty()
            when {
                l.id == focus -> 5
                l.id in playingLeagues || isMine(l, f) -> 4
                evs.any { it.state == GameState.LIVE } -> 3
                evs.any { it.startMs in (now - HOUR)..(now + HOUR) } -> 2
                SportsCatalog.shown(l, s) -> 1
                else -> 0
            }
        })
        if (due.isEmpty()) return
        if (only == null) _loading.value = true
        val roundStart = System.currentTimeMillis()
        val read = java.util.concurrent.atomic.AtomicInteger()
        val same = java.util.concurrent.atomic.AtomicInteger()
        val ready = java.util.concurrent.atomic.AtomicInteger()
        try {
            val (from, to) = espnRange(now)
            val days = espnDays(now)
            val gate = Semaphore(if (oneAtATime) 1 else 4)
            val failed = ArrayList<String>()
            val reasons = LinkedHashSet<String>()
            coroutineScopeFetch(due) { l ->
                gate.withPermit {
                    // The same league is never asked twice at once (the shared round and a league page's own request).
                    if (!fetchingNow.add(l.id)) return@withPermit
                    try {
                    // Playback may have started after the list of due leagues was made.
                    if (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && l.id !in required) return@withPermit
                    val nearNow = data[l.id]?.events?.any { it.startMs in (now - 6 * HOUR)..(now + 6 * HOUR) } == true
                    val useDirect = isMine(l, f) || l.id in playingLeagues || l.id == focus ||
                        (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && l.id in required) ||
                        (viewing && (SportsCatalog.shown(l, s) || (viewAll && nearNow)))
                    // This build has no shared score files (they're nuvio-data's, for the official app).
                    // A league you don't follow and aren't looking at isn't fetched one by one in the
                    // background (that was ~150 leagues, three days each, parsed at once: the app
                    // froze for a moment on a fresh install). It's fetched the moment it's on screen.
                    if (!useDirect && feeds.sharedDead(now)) {
                        checkedAt[l.id] = System.currentTimeMillis()
                        noteSkipped(noShared = true)
                        return@withPermit
                    }
                    // Leagues nobody is looking at wait while the guide is being built or channels
                    // are being found for games, rather than all three running at once.
                    // While Sports is open, defer them to the next round instead of holding
                    // the live-score round behind a guide search that can take minutes.
                    if (!useDirect && viewing && com.nuvio.tv.livetv.data.BackgroundWork.heavyJobs.value > 0) return@withPermit
                    if (!useDirect) com.nuvio.tv.livetv.data.BackgroundWork.awaitNoHeavy()
                    if (!useDirect && memoryTight()) {
                        // Memory nearly full: leagues nobody is looking at wait for a later round.
                        val old = leagueData.value[l.id]
                        leagueData.update { m -> m + (l.id to LeagueData(old?.events.orEmpty(), System.currentTimeMillis() - 30 * MINUTE, old?.error)) }
                        noteSkipped()
                        return@withPermit
                    }
                    // Leagues nobody is looking at: nuvio-data's ready-made file when it's fresh
                    // (already read, and only downloaded when it changed); otherwise as before.
                    // Leagues asked directly use it too while none of their games is on, has just
                    // been on or is about to start: it's far smaller than ESPN's own reply. Games
                    // that are on are always asked directly, so scores stay right up to date.
                    val held = data[l.id]?.events
                    val quietNow = held != null && held.none {
                        it.state == GameState.LIVE || it.startMs in (now - 6 * HOUR)..(now + 30 * MINUTE)
                    }
                    // Keep using each league's own provider unless this scoreboard is refused.
                    val espnRefused = feeds.scoreboardRefusal(l, now) != null && !feeds.sharedDead(now)
                    val compact = if (useDirect && !quietNow && !espnRefused) null else sportsCatching {
                        fromCompact(l, "d", days, now, leagueData.value[l.id] != null) { i -> if (i == 1) 20 * MINUTE else 90 * MINUTE }
                    }.getOrNull()
                    val r = sportsCatching<List<SportsEvent>?> {
                        scoreCheckpoint(l.id)
                        if (compact != null) compact.games
                        else {
                            // A league being asked directly while a game is on: today alone is enough
                            // most of the time (yesterday and tomorrow hardly change), a third of the requests.
                            val busyGames = data[l.id]?.events?.filter { it.state == GameState.LIVE || (it.state == GameState.PRE && it.startMs in (now - 15 * MINUTE)..(now + 10 * MINUTE)) }.orEmpty()
                            val busy = busyGames.isNotEmpty()
                            // A game still on after midnight US Eastern is under yesterday's ESPN day.
                            val busyDays = busyGames.mapTo(HashSet()) { SportsFetchPlan.espnDay(it.startMs) }
                            var direct = (useDirect && !espnRefused) || feeds.sharedDead(now)
                            var askDays = if (direct) SportsFetchPlan.daysToFetch(days, busy, leagueData.value[l.id] != null, fullAt[l.id] ?: 0L, now, busyDays) else days
                            // The days that answered: the others keep their saved games.
                            val answered: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
                            val raws = if (!direct) fetchViaSharedCache(l, days, now, answered = answered)
                            else try {
                                fetchScoreboard(l, from, to, askDays, answered)
                            } catch (e: java.io.IOException) {
                                // ESPN wouldn't answer: the shared copy instead of nothing.
                                if (feeds.sharedDead(now)) throw e
                                direct = false
                                askDays = days
                                fetchViaSharedCache(l, days, now, directProblem = describe(e), answered = answered)
                            }
                            if (direct && askDays.size == days.size) fullAt[l.id] = now
                            // Same answer as last time (or the shared file hasn't changed): nothing to read or save.
                            // A partially answered window may still have restored games; only parsed
                            // replies should replace those. An unchanged full shared copy is fine.
                            if (raws == null || sameAsLast("sb|" + l.id, raws) &&
                                leagueData.value[l.id]?.events?.none { it.restoredScore } == true) null
                            else withContext(if (direct) Dispatchers.IO else com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
                                raws.flatMap { raw -> sportsCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrElse { emptyList() } }
                                    .distinctBy { it.id }
                            }?.let { fresh ->
                                SportsFetchPlan.mergeAnswered(leagueData.value[l.id]?.events, fresh, days, askDays, answered, SportsFetchPlan::espnDay)
                            }
                        }
                    }
                    r.onSuccess { parsed ->
                        lastScoreFailureAt.remove(l.id)
                        if (parsed == null) {
                            val at = System.currentTimeMillis()
                            // A full shared/compact snapshot was confirmed unchanged.
                            leagueData.update { m ->
                                val old = m[l.id]
                                if (old == null || old.events.none { it.restoredScore }) m
                                else m + (l.id to LeagueData(SportsScoreDelay.confirmed(old.events), at, null))
                            }
                            checkedAt[l.id] = at
                            scoresReadAt[l.id] = at
                            touch(File(dir, "sb_${safe(l.id)}.json"))
                            same.incrementAndGet()
                            return@onSuccess
                        }
                        if (compact != null) { compact.hash?.let { compactSeen["d|" + l.id] = it }; ready.incrementAndGet() }
                        else compactSeen.remove("d|" + l.id)
                        compactDirty = true
                        read.incrementAndGet()
                        val before = leagueData.value[l.id]?.events
                        val at = System.currentTimeMillis()
                        // A copy saved before the app was closed, or held while it was in the
                        // background, is too old to alert on: what changed since isn't news.
                        val beforeRecent = SportsAlertAge.recent(maxOf(leagueData.value[l.id]?.fetchedAt ?: 0L, scoresReadAt[l.id] ?: 0L), at)
                        if (before != null && !beforeRecent) alertsQuietUntil[l.id] = SportsAlertAge.quietUntil(at, scoreDelayMs.value)
                        checkedAt[l.id] = at
                        scoresReadAt[l.id] = at
                        // Only when a game actually changed: everything built from the games
                        // (the page, rows, finding channels) is worked out again on every change.
                        if (before != parsed || leagueData.value[l.id]?.error != null) leagueData.update { it + (l.id to LeagueData(parsed, at, null)) }
                        val file = File(dir, "sb_${safe(l.id)}.json")
                        if (before != parsed || resave.remove("sb|" + l.id)) saveGames(file, at, parsed) else touch(file)
                        // With Score Delay on, alerts come from the delayed scores instead (see watchDelayedScores).
                        if (before != null && beforeRecent && scoreDelayMs.value <= 0) noticeScoring(l, before, parsed)
                    }.onFailure { e ->
                        if (e is ScoreRefreshDeferred) return@onFailure
                        lastScoreFailureAt[l.id] = System.currentTimeMillis()
                        synchronized(failed) { failed += l.name; reasons += describe(e) }
                        leagueData.update { m ->
                            val old = m[l.id]
                            m + (l.id to LeagueData(old?.events.orEmpty(), old?.fetchedAt ?: (System.currentTimeMillis() - 4 * MINUTE), e.message))
                        }
                    }
                    } finally { fetchingNow.remove(l.id) }
                }
            }
            // A league page's own request: its games are in; the round's report and live-score cards wait for the next round.
            if (only != null) return
            val why = reasons.sorted().take(2).joinToString(", ")
            val completedAt = System.currentTimeMillis()
            if (same.get() > 0 || read.get() > 0) {
                _updatedAt.value = completedAt
                _problem.value = null
            } else if (failed.isNotEmpty() && completedAt - _updatedAt.value >= 6 * MINUTE) {
                _problem.value = context.inAppLanguage().getString(R.string.iptv_sports_scores_unreachable, why)
            }
            if (failed.isNotEmpty()) {
                val line = "Sports: couldn't get scores for ${failed.sorted().take(6).joinToString(", ")}${if (failed.size > 6) " and ${failed.size - 6} more" else ""} ($why)"
                if (line != lastFailLine) { lastFailLine = line; LiveTvLoadReport.add(line) }
            } else if (lastScoreFailureAt.isEmpty()) lastFailLine = null
            saveCompactSeen()
            saveSpreads()
            rebuildLiveScores()
            // How long a bigger round took and how much of it could be skipped (for the Start-Up Report).
            val took = System.currentTimeMillis() - roundStart
            if (took > 5_000 || due.size >= 10) {
                LiveTvLoadReport.add("Sports scores: ${due.size} leagues checked in ${took / 1000.0} s (${same.get()} unchanged, ${read.get()} read, ${ready.get()} of them ready-made, ${failed.size} failed)")
            }
        } finally {
            if (only == null) _loading.value = false
        }
    }

    private var lastFailLine: String? = null
    private val lastScoreFailureAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // ------------------------------------------------------------------ a league page

    /** Leagues currently being asked for (see [updateOnce]): never two requests for one league at once. */
    private val fetchingNow: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** The league whose page is open (null: none). Kept as fresh as your own leagues while it is. */
    @Volatile private var focused: String? = null

    /**
     * A league page is open: that league is asked for directly (like your own), first in each round, and, when nothing of
     * it has been read yet, right away on its own instead of waiting for the next round. One league, one request: the
     * usual ages still apply (nothing is asked again within 15 s), so opening the page twice costs nothing more.
     */
    fun focusLeague(leagueId: String?) {
        focused = leagueId
        val l = leagueId?.let { SportsCatalog.league(it) } ?: return
        if (l.espnPath == null || l.guideOnly) return
        if (leagueData.value[l.id] != null) { kick.value++; return }
        scope.launch {
            if (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value) return@launch
            sportsCatching { updateOnce(System.currentTimeMillis(), only = l.id) }.onFailure { Log.w(TAG, "League update failed", it) }
        }
    }

    /**
     * Leagues whose games have been read at least once this run (fetched, read from the saved copy, or tried and failed):
     * until a league is in here, its page shows that it is loading rather than "No ... matches".
     */
    val readyLeagues: StateFlow<Set<String>> = combine(leagueData, tsdbData, fixtureData) { a, b, c -> a.keys + b.keys + c.keys }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** True once [leagueId]'s games are known (see [readyLeagues]), or when it has no feed to wait for. */
    fun leagueSettled(leagueId: String, ready: Set<String> = readyLeagues.value): Boolean {
        if (leagueId in ready) return true
        val l = SportsCatalog.league(leagueId) ?: return true
        if (l.guideOnly) return true
        return l.espnPath == null && !leagueId.startsWith("tsdb/")
    }

    /**
     * While a rugby game is on: TheSportsDB's live rugby file (its match minute), read every minute
     * while Sports is open and every 3 minutes otherwise. Each reading moves the minute on, even
     * when the file hasn't changed. Nothing is read when no rugby is on.
     */
    private suspend fun updateRugbyLive(now: Long) {
        val on = (leagueData.value.values.asSequence() + weekData.value.values.asSequence())
            .flatMap { it.events.asSequence() }.any(RugbyLive::applies)
        if (!on) {
            if (rugbyLive.value != null) rugbyLive.value = null
            return
        }
        val every = if (viewers.value > 0) 60_000L else 3 * MINUTE
        if (now - rugbyLiveReadAt < every) return
        rugbyLiveReadAt = now
        val raw = withContext(Dispatchers.IO) { sportsCatching { feeds.rugbyLiveRaw() }.getOrNull() }
        // Not there (yet) or unreadable: the half is shown instead, from the last reading's age.
        rugbyLive.value = raw?.let { RugbyLive.parse(it, now) } ?: rugbyLive.value?.let { RugbyLive.Snapshot(it.atMs, now, it.games) }
    }

    /**
     * How often a league nobody follows or is looking at is checked. Every 45 minutes for all
     * ~150 of them kept slower boxes busy for minutes at a time, mostly re-reading leagues with
     * nothing on. Now: a game on or about to start, every 45 minutes (its score shows in the
     * guide); games later today or tomorrow, every 2 hours; nothing still to come, every 4
     * hours; nothing at all (out of season), every 6. Small boxes: never more than every 3 hours.
     */
    private fun otherLeagueEvery(d: LeagueData, now: Long): Long {
        val evs = d.events
        val base = when {
            evs.any { it.state == GameState.LIVE || (it.state == GameState.PRE && it.startMs in (now - 30 * MINUTE)..(now + 2 * HOUR)) } -> 45 * MINUTE
            evs.isEmpty() -> 6 * HOUR
            evs.none { it.state == GameState.PRE || it.state == GameState.LIVE } -> 4 * HOUR
            else -> 2 * HOUR
        }
        return if (smallMemory) maxOf(base, 3 * HOUR) else base
    }

    /** When a league's games were last looked at (they may not have changed, so weren't replaced). */
    private val checkedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** When a league's scores were last really read, changed or not ([checkedAt] also moves when a league is passed over). */
    private val scoresReadAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Leagues whose last change came from an old copy: their delayed scores raise no alert until then (see [SportsAlertAge]). */
    private val alertsQuietUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** When each league last had all its days read (see [SportsFetchPlan]). */
    private val fullAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun lastChecked(key: String, d: LeagueData?): Long = maxOf(d?.fetchedAt ?: 0L, checkedAt[key] ?: 0L)

    /** A short fingerprint of the last answer per league: the same answer isn't read or saved again. */
    private val lastAnswer = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun sameAsLast(key: String, raws: List<SportsReply>): Boolean {
        var h = raws.size.toLong()
        for (r in raws) h = h * 1_000_003L + r.fingerprint
        return lastAnswer.put(key, h) == h
    }

    /** Leagues still saved the old way: saved again in the short form at their next check. */
    private val resave = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Checked and unchanged: the saved copy counts as this fresh (see loadCache). */
    private fun touch(file: File) { sportsCatching { if (file.exists()) file.setLastModified(System.currentTimeMillis()) } }

    /** Saves games in the app's own short form (see [SportsEventCodec]). */
    private fun saveGames(file: File, at: Long, games: List<SportsEvent>) {
        sportsCatching { file.writeText("P$at\n" + SportsEventCodec.encode(games)) }
    }

    /** Games saved by [saveGames], or by older versions as the feed's answer (read the old way). */
    private fun readGames(l: League, file: File, key: String): Pair<Long, List<SportsEvent>>? {
        val (head, saved) = SportsReply.of(file).splitLine()
        return if (head.startsWith("P")) {
            val at = head.substring(1).toLongOrNull() ?: return null
            at to (SportsEventCodec.decode(saved) ?: return null)
        } else {
            val at = head.toLongOrNull() ?: return null
            resave += key
            at to saved.toString().split(RAW_SEP).flatMap { sportsCatching { SportsFeeds.parseScoreboard(l, it) }.getOrDefault(emptyList()) }.distinctBy { it.id }
        }
    }

    /**
     * On small heaps, fetch one league at a time and defer background schedules during playback.
     * Loading several leagues at once can exhaust the app's memory.
     */
    private val smallMemory: Boolean by lazy {
        isSmallLiveTvHeap(Runtime.getRuntime().maxMemory())
    }

    /** A [RoomyBox] has the small app limit but can ask for several leagues at once while no video plays. */
    private val oneAtATime: Boolean
        get() = RoomyBox.oneLeagueAtATime(smallMemory, RoomyBox.roomy, RoomyBox.videoPlaying)

    /** Memory more than 70% used: leave leagues nobody is looking at for a later round. */
    private fun memoryTight(): Boolean {
        val rt = Runtime.getRuntime()
        val max = rt.maxMemory().takeIf { it in 1 until Long.MAX_VALUE } ?: return false
        return rt.totalMemory() - rt.freeMemory() > max * 0.70
    }

    @Volatile private var skipNotedAt = 0L

    /** [noShared]: left out because this build has no shared score files, not for want of memory. */
    private fun noteSkipped(noShared: Boolean = false) {
        val now = System.currentTimeMillis()
        if (now - skipNotedAt < HOUR) return
        skipNotedAt = now
        if (noShared) {
            LiveTvLoadReport.add("Sports: no shared score files in this build, other leagues' scores wait until you open them")
            return
        }
        val rt = Runtime.getRuntime()
        LiveTvLoadReport.add("Sports: memory nearly full (${(rt.totalMemory() - rt.freeMemory()) / 1048576} of ${rt.maxMemory() / 1048576} MB), other leagues' scores put off for now")
    }

    // ------------------------------------------------------------------ the week ahead, seasons

    /** ESPN games from the day after tomorrow to a week ahead: a few times a day. */
    private suspend fun updateWeek(now: Long, force: Boolean) {
        com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val s = settings.value
        val f = follows.value
        val viewing = viewers.value > 0
        // Same split as updateOnce: a league you follow, or shown on the Hub's default view
        // while you're looking, is asked directly; every other league — region or not — is kept
        // warm through the shared cache instead (see fetchWeekViaSharedCache below).
        val due = allEspnLeagues().filter { l ->
            val age = now - lastChecked("wk|" + l.id, weekData.value[l.id])
            when {
                force -> age > 30 * MINUTE
                viewing && (isMine(l, f) || SportsCatalog.shown(l, s)) -> age > 3 * HOUR
                isMine(l, f) -> age > 6 * HOUR
                // A schedule nobody follows: twice a day is plenty (it was every 5 hours, for ~150 leagues).
                else -> age > 12 * HOUR
            }
        }
        if (due.isEmpty()) return
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
        val singleDays = (2..DAYS_AHEAD).map { d -> fmt.format(java.util.Date(now + d * DAY)) }
        val gate = Semaphore(if (oneAtATime) 1 else 3)
        coroutineScopeFetch(due) { l ->
            gate.withPermit {
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                val useDirect = isMine(l, f) || (viewing && SportsCatalog.shown(l, s))
                // No shared week files in this build: not fetched in the background unless it's yours or on screen.
                if (!useDirect && feeds.sharedDead(now)) {
                    checkedAt["wk|" + l.id] = System.currentTimeMillis()
                    noteSkipped(noShared = true)
                    return@withPermit
                }
                if (!useDirect) com.nuvio.tv.livetv.data.BackgroundWork.awaitNoHeavy()
                if (!useDirect && memoryTight()) {
                    weekData.update { m -> m + (l.id to LeagueData(m[l.id]?.events.orEmpty(), System.currentTimeMillis() - 4 * HOUR, m[l.id]?.error)) }
                    noteSkipped()
                    return@withPermit
                }
                // nuvio-data's ready-made week file when it's fresh, for every league (it's a
                // schedule, not live scores); asked directly only when it can't be used.
                val compact = sportsCatching {
                    fromCompact(l, "w", singleDays, now, weekData.value[l.id] != null) { 6 * HOUR }
                }.getOrNull()
                if (compact != null) {
                    val at = System.currentTimeMillis()
                    checkedAt["wk|" + l.id] = at
                    val file = File(dir, "wk_${safe(l.id)}.json")
                    val games = compact.games
                    if (games == null) { touch(file); return@withPermit }
                    val before = weekData.value[l.id]?.events
                    if (before != games || weekData.value[l.id]?.error != null) weekData.update { it + (l.id to LeagueData(games, at, null)) }
                    if (before != games || resave.remove("wk|" + l.id)) saveGames(file, at, games) else touch(file)
                    compact.hash?.let { compactSeen["w|" + l.id] = it }
                    compactDirty = true
                    return@withPermit
                }
                // One request for the whole week; a feed that won't take a range of days: a day at a time.
                // A day at a time (ESPN turns down a range of days).
                val askDirect = feeds.sharedDead(now) || (useDirect && feeds.scoreboardRefusal(l, now) == null)
                val answered = HashSet<String>()
                val raws: List<SportsReply>? = if (askDirect) singleDays.mapNotNull { d ->
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                    sportsCatching { feeds.scoreboardDayRaw(l, d) }.onSuccess { answered += d }.getOrNull()
                }
                    // ESPN wouldn't answer for any day: the shared copy instead of nothing.
                    .takeIf { it.isNotEmpty() || feeds.sharedDead(now) } ?: fetchWeekViaSharedCache(l, singleDays, now, answered)
                    else fetchWeekViaSharedCache(l, singleDays, now, answered)
                val at = System.currentTimeMillis()
                // Same as last time: nothing to read or save.
                if (raws == null || raws.isNotEmpty() && sameAsLast("wk|" + l.id, raws) && weekData.value[l.id] != null) {
                    checkedAt["wk|" + l.id] = at
                    touch(File(dir, "wk_${safe(l.id)}.json"))
                    return@withPermit
                }
                if (raws.isEmpty()) {
                    // Try again in an hour, not straight away.
                    weekData.update { m -> m + (l.id to LeagueData(m[l.id]?.events.orEmpty(), at - 2 * HOUR, "failed")) }
                    LiveTvLoadReport.add("Sports: couldn't get the week ahead for ${l.name}")
                    return@withPermit
                }
                val parsed = withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
                    raws.flatMap { raw -> sportsCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }
                        // A day that didn't answer keeps its saved games.
                        .let { SportsFetchPlan.mergeAnswered(weekData.value[l.id]?.events, it, singleDays, singleDays, answered, SportsFetchPlan::espnDay) }
                        .distinctBy { it.id }
                }
                checkedAt["wk|" + l.id] = at
                val before = weekData.value[l.id]?.events
                if (before != parsed || weekData.value[l.id]?.error != null) weekData.update { it + (l.id to LeagueData(parsed, at, null)) }
                val file = File(dir, "wk_${safe(l.id)}.json")
                if (before != parsed || resave.remove("wk|" + l.id)) saveGames(file, at, parsed) else touch(file)
                if (compactSeen.remove("w|" + l.id) != null) compactDirty = true
            }
        }
        saveCompactSeen()
        saveSpreads()
    }

    // ------------------------------------------------------------------ ready-made score files (nuvio-data)

    /** What a ready-made file gave: new [games], or null games when it's the same file as last time. */
    private class Compact(val games: List<SportsEvent>?, val hash: String?)

    /**
     * The fingerprint of the ready-made file each league's games last came from ("d|<id>" for
     * yesterday to tomorrow, "w|<id>" for the week ahead). Saved, so after a restart a league
     * that hasn't changed isn't downloaded again.
     */
    private val compactSeen = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile private var compactDirty = false

    /**
     * [l]'s games for [days] from nuvio-data's ready-made files: already read by the same code as
     * the app's, so nothing to work through here. Null when they can't be used (not made yet, a
     * day missing, not fresh enough by [maxAgeFor], other days than wanted, or can't be reached):
     * the caller then reads the old way. [have]: there are games for this league already, so the
     * same file as last time needn't be downloaded.
     */
    private fun fromCompact(l: League, window: String, days: List<String>, now: Long, have: Boolean, maxAgeFor: (Int) -> Long): Compact? {
        val index = feeds.compactIndex(now, indexMaxAge) ?: return null
        if ((if (window == "d") index.day else index.week) != days) return null
        val entry = index.leagues[l.id] ?: return null
        val hash = (if (window == "d") entry.dayHash else entry.weekHash) ?: return null
        val stamps = if (window == "d") entry.dayStamps else entry.weekStamps
        if (stamps.size != days.size || stamps.withIndex().any { (i, at) -> at <= 0L || now - at > maxAgeFor(i) }) return null
        if (have && compactSeen["$window|${l.id}"] == hash) return Compact(null, hash)
        val file = feeds.compactFile(l.id, if (window == "d") "day" else "week") ?: return null
        file.logo?.let { SportsFeeds.leagueLogos.putIfAbsent(l.id, it) }
        return Compact(file.games, file.hash)
    }

    private fun saveCompactSeen() {
        if (!compactDirty) return
        compactDirty = false
        sportsCatching {
            val o = org.json.JSONObject()
            compactSeen.forEach { (k, v) -> o.put(k, v) }
            File(dir, "compact_seen.json").writeText(o.toString())
        }
    }

    private val spreadsFile: File get() = File(dir, "spreads.json")
    @Volatile private var spreadsSaved: Map<String, SportsSpreads.Line>? = null

    /** Games on screen without their line (only asked for with Point Spread on, see [SportsSpreads.want]). */
    private val spreadLookup = SportsSpreadLookup(
        scope,
        still = { withContext(Dispatchers.Main) { com.nuvio.tv.RemoteMotion.awaitIdle() } },
        learned = { saveSpreads() },
    ) { game ->
        val league = SportsCatalog.league(game.leagueId)
        val id = game.espnId
        if (league == null || id == null) null else feeds.gameOdds(league, id)?.let { SportsSpreads.readOdds(it, game) }
    }

    init {
        scope.launch { SportsSpreads.wanted.collect { spreadLookup.want(it) } }
    }

    /** The spreads outlive a restart, so a game's line from before its start is still there during it. */
    @Synchronized
    private fun saveSpreads() {
        val lines = SportsSpreads.lines.value
        if (lines === spreadsSaved) return
        spreadsSaved = lines
        sportsCatching { spreadsFile.writeText(SportsSpreads.encode(lines)) }
    }

    private fun loadSpreads() {
        if (spreadsFile.exists()) SportsSpreads.load(spreadsFile.readText(), System.currentTimeMillis())
    }

    private fun loadCompactSeen() {
        sportsCatching {
            val file = File(dir, "compact_seen.json")
            if (!file.exists()) return
            val o = org.json.JSONObject(file.readText())
            o.keys().forEach { k -> o.optString(k).ifBlank { null }?.let { compactSeen[k] = it } }
        }
    }

    /**
     * Leagues you follow or show on My Teams: up to five weeks ahead (one request each, a few
     * times a day), so their rows aren't only this week. Not for feeds that need asking a day at a time.
     */
    private suspend fun updateAhead(now: Long, force: Boolean) {
        com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val f = follows.value
        // Plus your teams' competitions where ESPN gives no team schedule (rugby): their games
        // further ahead come from the league's months instead.
        val noSchedule = f.teams.flatMap { listOf(it.leagueId) + SportsCatalog.relatedLeagues(it.leagueId) }
            .filter { it.startsWith("rugby/") || it.startsWith("rugby-league/") || it.startsWith("australian-football/") }
        val ids = (f.pins + f.leagues + noSchedule).toSet()
        val dropped = aheadData.value.keys.filter { it.removePrefix(SEASON_KEY) !in ids }
        if (dropped.isNotEmpty()) {
            aheadData.update { m -> m.filterKeys { it.removePrefix(SEASON_KEY) in ids } }
            dropped.forEach { k -> sportsCatching { aheadFile(k).delete() } }
        }
        val due = ids.mapNotNull { SportsCatalog.league(it) }.filter { l ->
            l.espnPath != null && now - (aheadData.value[l.id]?.fetchedAt ?: 0L) > (if (force) HOUR else 6 * HOUR)
        }
        // Nothing due here still checks the seasons (they have their own clock, and may not be saved yet).
        if (due.isEmpty()) { updateSeasonPast(now, ids); return }
        // ESPN takes a whole month ("202611") though not a range of days: the months the next
        // five weeks touch, kept from a week ahead on (the week before is in [weekData]), and the
        // months the last [LEAGUE_BACK_DAYS] days touch, for their results.
        val months = SimpleDateFormat("yyyyMM", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
        val wanted = listOf(now - LEAGUE_BACK_DAYS * DAY, now, now + (DAYS_AHEAD + 1) * DAY, now + 35 * DAY).map { months.format(java.util.Date(it)) }.distinct()
        val keepFrom = dayStart(DAYS_AHEAD + 1)
        val keepTo = now + 36 * DAY
        val backFrom = now - LEAGUE_BACK_DAYS * DAY
        val backTo = now - DAY
        for (l in due) {
            val answered = HashSet<String>()
            val raws = wanted.mapNotNull { m ->
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                sportsCatching { feeds.scoreboardDayRaw(l, m) }.onSuccess { answered += m }.getOrNull()
            }
            val at = System.currentTimeMillis()
            if (raws.isEmpty()) {
                aheadData.update { m -> m + (l.id to LeagueData(m[l.id]?.events.orEmpty(), at - 5 * HOUR, "failed")) }
                continue
            }
            val parsed = withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
                raws.flatMap { raw -> sportsCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }
                    // A month that didn't answer keeps its saved games.
                    .let { SportsFetchPlan.mergeAnswered(aheadData.value[l.id]?.events, it, wanted, wanted, answered) { ms -> SportsFetchPlan.espnDay(ms).take(6) } }
                    .filter { it.startMs in keepFrom until keepTo || (it.startMs in backFrom until backTo && it.state != GameState.PRE) }
                    .distinctBy { it.id }
                    .let { list ->
                        // Of the results, only the last race or round (a few days): a busy league
                        // like the NBA would otherwise keep hundreds of games no row shows.
                        val newest = list.filter { it.startMs < backTo }.maxOfOrNull { it.startMs } ?: 0L
                        list.filter { it.startMs >= keepFrom || it.startMs >= newest - 4 * DAY }
                    }
            }
            aheadData.update { it + (l.id to LeagueData(parsed, at, null)) }
            saveGames(aheadFile(l.id), at, parsed)
        }
        updateSeasonPast(now, ids)
    }

    /**
     * Followed leagues made of a few big events (Formula 1, NASCAR, UFC, golf and tennis tours):
     * every result of the last year, so their row goes back through the whole season (each with
     * its highlights and replays). Months that are over don't change: once a day is plenty.
     */
    private suspend fun updateSeasonPast(now: Long, ids: Set<String>) {
        val due = ids.mapNotNull { SportsCatalog.league(it) }.filter { l ->
            l.kind == LeagueKind.EVENT && l.espnPath != null && now - (aheadData.value[SEASON_KEY + l.id]?.fetchedAt ?: 0L) > DAY
        }
        if (due.isEmpty()) return
        val months = SimpleDateFormat("yyyyMM", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
        val thisMonth = months.format(java.util.Date(now))
        // The months before this one (this month's results come with the weeks ahead above).
        val wanted = (1..SEASON_MONTHS).map { months.format(java.util.Date(now - it * 30L * DAY)) }.distinct().filter { it != thisMonth }
        val from = now - SEASON_MONTHS * 31L * DAY
        for (l in due) {
            val answered = HashSet<String>()
            val raws = wanted.mapNotNull { m ->
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                sportsCatching { feeds.scoreboardDayRaw(l, m) }.onSuccess { answered += m }.getOrNull()
            }
            val at = System.currentTimeMillis()
            if (raws.isEmpty()) {
                aheadData.update { m -> m + (SEASON_KEY + l.id to LeagueData(m[SEASON_KEY + l.id]?.events.orEmpty(), at - 20 * HOUR, "failed")) }
                continue
            }
            val parsed = withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
                raws.flatMap { raw -> sportsCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }
                    // A month that didn't answer keeps its saved games.
                    .let { SportsFetchPlan.mergeAnswered(aheadData.value[SEASON_KEY + l.id]?.events, it, wanted, wanted, answered) { ms -> SportsFetchPlan.espnDay(ms).take(6) } }
                    .filter { it.startMs in from until now - DAY && it.state != GameState.PRE }
                    .distinctBy { it.id }
            }
            aheadData.update { it + (SEASON_KEY + l.id to LeagueData(parsed, at, null)) }
            saveGames(aheadFile(SEASON_KEY + l.id), at, parsed)
        }
    }

    @Volatile private var pastWanted = 0L

    /** A day before yesterday is on screen: get the week back (once, then every couple of hours while looked at). */
    fun wantPast() {
        val now = System.currentTimeMillis()
        if (now - pastWanted > 60_000L) {
            pastWanted = now
            kick.value++
        }
    }

    /**
     * The week before yesterday: for the page's past days when someone has looked at one, and for
     * My Sports' league rows (they keep the last week's results, so a weekly league like the NFL
     * still has last weekend's games midweek): only those leagues, every 6 hours.
     */
    private suspend fun updatePast(now: Long) {
        com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val pageWants = now - pastWanted <= 30 * MINUTE
        val f = follows.value
        val rowLeagues = HashSet<String>().apply { addAll(f.pins); addAll(f.leagues) }
        if (!pageWants && rowLeagues.isEmpty()) return
        val pool = if (pageWants) activeLeagues() else allEspnLeagues().filter { it.id in rowLeagues }
        val due = pool.filter { l ->
            l.espnPath != null && now - (weekData.value["p|" + l.id]?.fetchedAt ?: 0L) > (if (pageWants) 2 * HOUR else 6 * HOUR)
        }
        if (due.isEmpty()) return
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
        val from = fmt.format(java.util.Date(now - DAYS_BACK * DAY))
        val to = fmt.format(java.util.Date(now - 2 * DAY))
        val singleDays = (2..DAYS_BACK).map { d -> fmt.format(java.util.Date(now - d * DAY)) }
        val gate = Semaphore(if (oneAtATime) 1 else 3)
        coroutineScopeFetch(due) { l ->
            gate.withPermit {
                val answered = HashSet<String>()
                val raws: List<SportsReply> = singleDays.mapNotNull { d ->
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                    sportsCatching { feeds.scoreboardDayRaw(l, d) }.onSuccess { answered += d }.getOrNull()
                }
                val at = System.currentTimeMillis()
                val parsed = raws.flatMap { raw -> sportsCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }
                    // A day that didn't answer keeps its saved games.
                    .let { SportsFetchPlan.mergeAnswered(weekData.value["p|" + l.id]?.events, it, singleDays, singleDays, answered, SportsFetchPlan::espnDay) }
                    .distinctBy { it.id }
                weekData.update { it + ("p|" + l.id to LeagueData(parsed, if (raws.isEmpty()) at - HOUR else at, null)) }
                // A league with a My Sports row: kept for next time (see readSavedMine).
                if (raws.isNotEmpty() && l.id in rowLeagues) saveGames(pastFile(l.id), at, parsed)
            }
        }
    }

    /** Your teams' whole seasons (every competition), from ESPN: every 6 hours. */
    private suspend fun updateSchedules(now: Long, force: Boolean) {
        com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val f = follows.value
        val keys = f.teams.map { it.key }.toSet()
        if (scheduleData.value.keys.any { it !in keys }) scheduleData.update { m -> m.filterKeys { it in keys } }
        // Followed teams' schedules a few at a time instead of one after another.
        val gate = Semaphore(if (oneAtATime) 1 else 3)
        kotlinx.coroutines.coroutineScope {
            f.teams.map { t -> async { gate.withPermit { updateOneSchedule(t, now, force) } } }.awaitAll()
        }
    }

    private suspend fun updateOneSchedule(t: FollowedTeam, now: Long, force: Boolean) {
        com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val l = SportsCatalog.league(t.leagueId) ?: return
        val path = l.espnPath ?: return
        val cur = scheduleData.value[t.key]
        // A saved schedule that still holds a game gone stale (live for days, or never started) is fetched again now.
        if (cur != null && now - cur.fetchedAt < (if (force) HOUR else 6 * HOUR) && cur.events.none { SportsStale.isStale(it, now) }) return
        val raws = ArrayList<Pair<League, SportsReply>>()
        var lostResults = false
        var lostFixtures = false
        sportsCatching { feeds.teamScheduleRaw(path, t.teamId, fixtures = false) }.onFailure { lostResults = true }.getOrNull()?.let { raws += l to it }
        if (path.startsWith("soccer/") || l.national) {
            com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
            sportsCatching { feeds.teamScheduleRaw(path, t.teamId, fixtures = true) }.onFailure { lostFixtures = true }.getOrNull()?.let { raws += l to it }
            // The team's other competitions: results as well as games to come (ESPN gives a
            // league's results only when asked for that league, so England's Nations League
            // games and friendlies, or a club's cup games, need their own request).
            for (rid in SportsCatalog.relatedLeagues(l.id)) {
                val rl = SportsCatalog.league(rid) ?: return
                val rp = rl.espnPath ?: return
                for (fixtures in listOf(false, true)) {
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                    sportsCatching { feeds.teamScheduleRaw(rp, t.teamId, fixtures = fixtures) }
                        .onFailure { if (fixtures) lostFixtures = true else lostResults = true }.getOrNull()?.let { raws += rl to it }
                }
            }
        }
        val at = System.currentTimeMillis()
        // The league's team list (saved for a week): where the colours come from.
        if (raws.isNotEmpty()) sportsCatching { leagueTeams(l) }
        if (raws.isEmpty()) {
            scheduleData.update { m -> m + (t.key to LeagueData(m[t.key]?.events.orEmpty(), at - 5 * HOUR, "failed")) }
            return
        }
        val list = withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
            SportsFetchPlan.keepSchedule(cur?.events, mergeSchedule(raws), lostResults, lostFixtures, at)
        }
        scheduleData.update { it + (t.key to LeagueData(list, at, null)) }
        sportsCatching {
            // Only the short form: the feed's own answers (a whole season each, several megabytes a
            // team) used to be saved beside it and were never read again while it was there.
            File(dir, "ts2_${safe(t.key)}.json").writeText("P$at\n" + SportsEventCodec.encode(list))
            File(dir, "ts_${safe(t.key)}.json").delete()
        }
    }

    /** One list from a team's schedule answers: each game once, under the first competition it came with. */
    private fun mergeSchedule(raws: List<Pair<League, SportsReply>>): List<SportsEvent> {
        val byId = LinkedHashMap<String, SportsEvent>()
        for ((rl, raw) in raws) {
            // First answer wins: the team's main league is asked first, and only has its own
            // games (or, when the feed says which competition a game is in, it's under that one).
            sportsCatching { SportsFeeds.parseSchedule(rl, raw) }.getOrDefault(emptyList()).forEach { ev ->
                byId.putIfAbsent(ev.espnId ?: ev.id, ev)
            }
        }
        // A team's schedule from ESPN leaves out the teams' colours (the scoreboard has them):
        // filled in from the league's team list and today's games, so every card has its colours.
        val known = HashMap<String, TeamInfo>()
        fun learn(t: TeamInfo) {
            // Only real colours: the feed's stand-in for a team it gave none for doesn't count.
            if (!TeamColors.isReal(t)) return
            TeamColors.learn(t)
            known.putIfAbsent(SportsCatalog.teamFamily(t.leagueId) + "|" + t.id, t)
        }
        raws.map { it.first }.distinctBy { it.id }.forEach { l -> cachedTeams(l).forEach(::learn) }
        (leagueData.value.values + weekData.value.values).forEach { d -> d.events.forEach { ev -> ev.sides.forEach { learn(it.team) } } }
        synchronized(teamCache) { teamCache.values.toList() }.forEach { list -> list.forEach(::learn) }
        fun fill(side: Side?): Side? {
            // The schedule has no colours, so each team got a stand-in from its name: replaced
            // with the real ones whenever the league's list or today's games have them.
            if (side == null || TeamColors.isReal(side.team)) return side
            val k = known[SportsCatalog.teamFamily(side.team.leagueId) + "|" + side.team.id] ?: return side
            return side.copy(team = side.team.copy(color = k.color, altColor = k.altColor, logo = side.team.logo ?: k.logo))
        }
        return byId.values.map { ev -> if (ev.sides.all { TeamColors.isReal(it.team) }) ev else ev.copy(away = fill(ev.away), home = fill(ev.home)) }
            .sortedBy { it.startMs }
    }

    /** A league's teams as already saved (no download): for colours. */
    private fun cachedTeams(league: League): List<TeamInfo> {
        synchronized(teamCache) { teamCache[league.id] }?.let { return it }
        val file = File(dir, "teams_${safe(league.id)}.json")
        if (!file.exists()) return emptyList()
        // Kept once read: each followed team of a league asked for it again, reading and parsing a
        // file of hundreds of teams every time at start-up.
        val teams = sportsCatching { SportsFeeds.parseTeams(league, SportsReply.of(file)) }.getOrDefault(emptyList())
        if (teams.isNotEmpty()) synchronized(teamCache) { teamCache[league.id] = teams }
        return teams
    }

    @Volatile private var tsdbIndexAt = 0L

    /**
     * Non-league football: the list of leagues and teams (twice a day, for Pick Your Teams),
     * and the seasons of leagues you follow a team in or have on the top bar (every few minutes
     * while one of their games is on).
     */
    private suspend fun updateTsdb(now: Long, force: Boolean, requiredOnly: Boolean = false) {
        if (!requiredOnly) com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val viewing = viewers.value > 0
        val f = follows.value
        val indexAge = now - tsdbIndexAt
        if (!requiredOnly && ((viewing && indexAge > 12 * HOUR) || (force && indexAge > 30 * MINUTE))) {
            sportsCatching { feeds.footballIndexRaw() }.getOrNull()?.let { raw ->
                if (applyTsdbIndex(raw)) {
                    tsdbIndexAt = System.currentTimeMillis()
                    sportsCatching { File(dir, "tsdb_index.json").writeText(raw) }
                }
            } ?: run { tsdbIndexAt = now - 11 * HOUR }
        }
        // Every one of these (non-league football, rugby league and cricket outside the big
        // competitions...), not just your region's: they're nuvio-data's own files, already
        // fetched once a day by its shared job, so reading one more of them costs nothing extra
        // against TheSportsDB itself — the region gate here was only ever about tidiness.
        val wanted = (followedLeagueIds(f) + SportsCatalog.all.map { it.id }).distinct().filter { fromTsdb(it) }
        val required = if (requiredOnly) requiredDuringPlayback() else emptySet()
        for (id in wanted) {
            if (requiredOnly && id !in required) continue
            if (!requiredOnly) com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
            val l = SportsCatalog.league(id) ?: continue
            val cur = tsdbData.value[id]
            val busy = cur?.events?.any { it.state == GameState.LIVE || (it.state == GameState.PRE && it.startMs in (now - 20 * MINUTE)..(now + 15 * MINUTE)) } == true
            val maxAge = when {
                busy && (viewing || force) -> 4 * MINUTE
                busy -> 10 * MINUTE
                force -> 30 * MINUTE
                else -> 3 * HOUR
            }
            if (cur != null && now - cur.fetchedAt < maxAge) continue
            val tid = tsdbFileId(id)
            val raw = sportsCatching { feeds.footballLeagueRaw(tid) }.getOrNull()
            val at = System.currentTimeMillis()
            if (raw == null) {
                tsdbData.update { m -> m + (id to LeagueData(m[id]?.events.orEmpty(), at - maxAge + 5 * MINUTE, "failed")) }
                continue
            }
            val teams = tsdbTeams[id].orEmpty().associateBy { it.id }
            val list = sportsCatching { SportsFeeds.parseFootballLeague(l, raw, teams) }.getOrDefault(emptyList())
            tsdbData.update { it + (id to LeagueData(list, at, null)) }
            sportsCatching { File(dir, "tsdb_$tid.json").writeText(raw) }
        }
        // Only tidy up once the league list has loaded: without it, every league that only comes
        // from that list looks unwanted, and their games (already fetched) were thrown away.
        if (!requiredOnly && SportsCatalog.extra.isNotEmpty() && tsdbData.value.keys.any { it !in wanted }) {
            tsdbData.update { m -> m.filterKeys { it in wanted } }
        }
    }

    /** The non-league leagues and their teams, from the list file. False if it couldn't be read. */
    private fun applyTsdbIndex(raw: String): Boolean {
        val list = sportsCatching { SportsFeeds.parseFootballIndex(raw) }.getOrNull() ?: return false
        if (list.isEmpty()) return false
        list.forEach { if (!it.alias) tsdbTeams[it.league.id] = it.teams }
        tsdbAlias = list.filter { it.alias }.associate { it.league.id to it.tsdbId }
        _listingSourceLeagues.value = SportsCatalog.all.filter(SportsEventListings::hasSourceChoice)
            .mapTo(HashSet()) { it.id }.apply { addAll(tsdbAlias.keys) }
        SportsCatalog.setExtra(list.filterNot { it.alias }.map { it.league })
        _extraVersion.update { it + 1 }
        return true
    }

    /** Leagues whose feed wouldn't take a range of days (asked one day at a time from then on). */
    private val dayByDay: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    /**
     * A league's games for the three days around today: one request for the whole range; if the
     * feed won't take that, one request per day; failing that, whatever day the feed picks.
     */
    private suspend fun fetchScoreboard(l: League, @Suppress("UNUSED_PARAMETER") from: String, @Suppress("UNUSED_PARAMETER") to: String, days: List<String>, answered: MutableSet<String>): List<SportsReply> {
        // ESPN turns down a range of days ("20261019-20261021": HTTP 400, in every league), so
        // a day at a time (the ESPN check in nuvio-data showed it). The days are independent
        // requests, so they go out together: the wait is one round trip, not three.
        val firstError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val singles = if (smallMemory || days.size < 2) days.mapNotNull { d ->
            scoreCheckpoint(l.id)
            sportsCatching { feeds.scoreboardDayRaw(l, d) }.onSuccess { answered += d }.onFailure { firstError.compareAndSet(null, it) }.getOrNull()
        } else kotlinx.coroutines.coroutineScope {
            days.map { d ->
                async(Dispatchers.IO) {
                    scoreCheckpoint(l.id)
                    sportsCatching { feeds.scoreboardDayRaw(l, d) }.onSuccess { answered += d }.onFailure { firstError.compareAndSet(null, it) }.getOrNull()
                }
            }.awaitAll().filterNotNull()
        }
        if (singles.isNotEmpty()) return singles
        scoreCheckpoint(l.id)
        sportsCatching { feeds.scoreboardDefaultRaw(l) }.getOrNull()?.let { return listOf(it) }
        throw firstError.get() ?: java.io.IOException(context.inAppLanguage().getString(R.string.iptv_sports_no_answer))
    }

    /**
     * [l]'s scoreboard for [days], from the shared cache nuvio-data's own job keeps (one GitHub
     * file, read by every TV, instead of every TV asking ESPN itself): yesterday, today and
     * tomorrow for every built-in league that isn't being followed, played, or shown right now.
     * Falls back to asking ESPN directly only for a day the cache hasn't reached yet, and only
     * once this league's own data has gone properly stale — so a brand-new league, or the shared
     * job being a few minutes behind, doesn't turn into a direct ESPN call for every one of the
     * ~150 leagues this covers, every few minutes.
     */
    private fun fetchViaSharedCache(l: League, days: List<String>, now: Long, directProblem: String? = null, answered: MutableSet<String>): List<SportsReply>? {
        scoreCheckpoint(l.id)
        // days = [yesterday, today, tomorrow]; today can go a little longer between shared
        // refreshes than the app would ask for it itself, edge days much longer still.
        // The file is read once for all three days, and not at all when it hasn't changed.
        val read = feeds.espnSharedRead(l.id, "day", days, now) { i -> if (i == 1) 20 * MINUTE else 90 * MINUTE }
        if (read?.unchanged == true) {
            if (leagueData.value[l.id] != null) return null
            feeds.forgetShared(l.id, "day")
            return fetchViaSharedCache(l, days, now, directProblem, answered)
        }
        val found = read?.raws.orEmpty()
        val byDay = days.map { d -> d to found[d]?.let(SportsReply::of) }
        val have = byDay.mapNotNull { it.second }
        byDay.forEach { (d, reply) -> if (reply != null) answered += d }
        val missing = byDay.filter { it.second == null }.map { it.first }
        if (missing.isEmpty()) return have
        val longStale = now - lastChecked(l.id, leagueData.value[l.id]) > 90 * MINUTE
        // ESPN asked only when it hasn't just turned this TV away (or was asked a moment ago).
        var directWhy = directProblem
        val direct = if (directProblem == null && feeds.scoreboardRefusal(l, now) == null && (longStale || have.isEmpty())) missing.mapNotNull { d ->
            scoreCheckpoint(l.id)
            sportsCatching { feeds.scoreboardDayRaw(l, d) }.onSuccess { answered += d }.onFailure { if (directWhy == null) directWhy = describe(it) }.getOrNull()
        } else emptyList()
        val all = have + direct
        if (all.isEmpty()) {
            val provider = SportsScoreProvider.forPath(l.espnPath).label
            val reason = directWhy ?: feeds.scoreboardRefusal(l, now)?.let { "HTTP $it" }
                ?: context.inAppLanguage().getString(R.string.iptv_sports_no_answer)
            throw java.io.IOException("$provider: $reason; ${read?.problem ?: context.inAppLanguage().getString(R.string.iptv_sports_shared_copy_not_yet)}")
        }
        return all
    }

    /**
     * The same idea as [fetchViaSharedCache], for the day-after-tomorrow-to-a-week-ahead window:
     * the shared cache's own week-ahead days are allowed to go longer between refreshes (they're
     * a schedule, not a live score), falling back to a direct day-at-a-time ESPN call only for a
     * day the cache hasn't reached yet, once this league's own week data has gone stale.
     */
    private suspend fun fetchWeekViaSharedCache(l: League, singleDays: List<String>, now: Long, answered: MutableSet<String>): List<SportsReply>? {
        com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val read = feeds.espnSharedRead(l.id, "week", singleDays, now) { 6 * HOUR }
        if (read?.unchanged == true) {
            if (weekData.value[l.id] != null) return null
            feeds.forgetShared(l.id, "week")
            return fetchWeekViaSharedCache(l, singleDays, now, answered)
        }
        val found = read?.raws.orEmpty()
        val byDay = singleDays.map { d -> d to found[d]?.let(SportsReply::of) }
        val have = byDay.mapNotNull { it.second }
        byDay.forEach { (d, reply) -> if (reply != null) answered += d }
        val missing = byDay.filter { it.second == null }.map { it.first }
        if (missing.isEmpty()) return have
        val longStale = now - lastChecked("wk|" + l.id, weekData.value[l.id]) > 8 * HOUR
        val direct = if (feeds.scoreboardRefusal(l, now) == null && (longStale || have.isEmpty())) missing.mapNotNull { d ->
            com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
            sportsCatching { feeds.scoreboardDayRaw(l, d) }.onSuccess { answered += d }.getOrNull()
        } else emptyList()
        return have + direct
    }

    private fun describe(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> context.inAppLanguage().getString(R.string.iptv_sports_no_internet)
        is java.net.SocketTimeoutException -> context.inAppLanguage().getString(R.string.iptv_status_timed_out)
        is javax.net.ssl.SSLException -> context.inAppLanguage().getString(R.string.iptv_sports_secure_connection_failed, e.message?.take(60))
        else -> e.message?.take(80)?.ifBlank { null } ?: e.javaClass.simpleName
    }

    private suspend fun coroutineScopeFetch(list: List<League>, block: suspend (League) -> Unit) {
        kotlinx.coroutines.coroutineScope { list.map { l -> async { block(l) } }.awaitAll() }
    }

    /** TheSportsDB's team colours (nuvio-data's sportsdb/colors.json); the saved copy when it can't be reached. */
    private fun updateTeamColors() {
        val raw = sportsCatching { feeds.teamColorsRaw() }.getOrNull() ?: return
        if (TeamColors.loadFile(raw)) sportsCatching { File(dir, "team_colors.json").writeText(raw) }
    }

    /** TheSportsDB's TV listings (a few hundred games' channels in many countries); the last saved copy when the file can't be reached. */
    private suspend fun updateTv() {
        val file = File(dir, "tv.json")
        val raw = sportsCatching { feeds.tvListingsRaw() }.onSuccess { sportsCatching { file.writeText(it) } }.getOrNull() ?: return
        val list = sportsCatching { SportsTvListings.parse(raw) }.getOrDefault(emptyList())
        if (list.isNotEmpty()) tvData.value = list
    }

    private var playersIndex: List<SportsPlayers.Entry>? = null

    /**
     * [team]'s players, or null when we have none for it. The files change weekly, so a saved copy under
     * a week old is used as it is; an older one only when the file can't be reached.
     */
    suspend fun teamPlayers(team: TeamInfo): Roster? = withContext(Dispatchers.IO) {
        runCatching {
            fun cached(f: File): String? = f.takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }
            fun fresh(f: File) = f.exists() && System.currentTimeMillis() - f.lastModified() < 7L * 24 * 3600 * 1000
            val iFile = File(dir, "players_index.json")
            val index = playersIndex ?: run {
                val raw = (if (fresh(iFile)) cached(iFile) else null)
                    ?: runCatching { feeds.playersIndexRaw() }.onSuccess { runCatching { iFile.writeText(it) } }.getOrNull()
                    ?: cached(iFile)
                SportsPlayers.parseIndex(raw ?: return@runCatching null)
            }.also { playersIndex = it }
            val entry = SportsPlayers.find(team, index) ?: return@runCatching null
            val tFile = File(dir, "pl_${entry.id}.json")
            val raw = (if (fresh(tFile)) cached(tFile) else null)
                ?: runCatching { feeds.playersRaw(entry.id) }.onSuccess { runCatching { tFile.writeText(it) } }.getOrNull()
                ?: cached(tFile) ?: return@runCatching null
            SportsPlayers.parseRoster(raw).takeIf { it.players.isNotEmpty() }
        }.getOrNull()
    }

    private suspend fun updateFixtures(requiredOnly: Boolean = false) {
        if (!requiredOnly) com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val required = if (requiredOnly) requiredDuringPlayback() else emptySet()
        val now = System.currentTimeMillis()
        // Every one of these, not just your region's: one request per slug regardless of how
        // many leagues or regions use it, so there's no traffic reason to hold any of them back.
        // (Leagues TheSportsDB's files fill, WWE or MotoGP, are read with those instead.)
        val leagues = SportsCatalog.all.filter { it.fixtureSlug != null && it.id !in tsdbAlias }
        for (l in leagues) {
            if (requiredOnly && (l.id !in required || now - (fixtureData.value[l.id]?.fetchedAt ?: 0L) < 10 * MINUTE)) continue
            if (!requiredOnly) com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
            val slug = l.fixtureSlug ?: continue
            val file = File(dir, "fx_$slug.json")
            val raw = sportsCatching { feeds.fixturesRaw(slug) }.onSuccess { sportsCatching { file.writeText(it) } }.getOrNull()
                ?: sportsCatching { file.readText() }.getOrNull() ?: continue
            val list = sportsCatching { SportsFeeds.parseFixtures(l, raw) }.getOrDefault(emptyList())
            fixtureData.update { it + (l.id to LeagueData(list, System.currentTimeMillis(), null)) }
        }
        // Wrestling's schedule (from TheSportsDB, through a file a GitHub job keeps up to date).
        // (Boxing's fight cards come in the same file.) One request total, whoever asks for it.
        val wrestling = SportsCatalog.all.filter {
            (it.sport == Sport.WRESTLING || it.id == "guide/boxing") && it.id !in tsdbAlias &&
                (!requiredOnly || (it.id in required && now - (fixtureData.value[it.id]?.fetchedAt ?: 0L) >= 10 * MINUTE))
        }.map { it.id }.toSet()
        if (wrestling.isNotEmpty()) {
            if (!requiredOnly) com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
            val file = File(dir, "fx_wrestling.json")
            val raw = sportsCatching { feeds.wrestlingRaw() }.onSuccess { sportsCatching { file.writeText(it) } }.getOrNull()
                ?: sportsCatching { file.readText() }.getOrNull()
            if (raw != null) {
                val byLeague = sportsCatching { SportsFeeds.parseWrestling(raw) }.getOrDefault(emptyMap())
                val at = System.currentTimeMillis()
                fixtureData.update { cur ->
                    cur + byLeague.filterKeys { it in wrestling }.mapValues { (_, list) -> LeagueData(list, at, null) }
                }
            }
        }
    }

    /** Where a followed league's weeks ahead ("ah_") or season ("as_", [SEASON_KEY]) are saved. */
    private fun aheadFile(key: String): File =
        if (key.startsWith(SEASON_KEY)) File(dir, "as_${safe(key.removePrefix(SEASON_KEY))}.json") else File(dir, "ah_${safe(key)}.json")

    /**
     * Your leagues' weeks ahead and seasons as last saved, so their My Sports rows (UFC, F1,
     * golf: nothing this week) show as soon as the page opens instead of after every league's
     * week has been fetched. Kept at their saved time, so they're fetched again when due.
     */
    private fun readSavedAhead(f: SportsFollows): Map<String, LeagueData> {
        val now = System.currentTimeMillis()
        val out = HashMap<String, LeagueData>()
        for (id in (f.pins + f.leagues).toSet()) {
            val l = SportsCatalog.league(id) ?: continue
            if (l.espnPath == null) continue
            for (key in listOf(id, SEASON_KEY + id)) {
                val file = aheadFile(key)
                if (!file.exists()) continue
                runCatching {
                    if (now - file.lastModified() > 7 * DAY) return@runCatching
                    val (savedAt, games) = readGames(l, file, "ah|$key") ?: return@runCatching
                    out[key] = LeagueData(games, savedAt, null)
                }
            }
        }
        return out
    }

    /** A league's week ahead as last saved (left out when over 3 days old). */
    private fun readSavedWeek(l: League, now: Long): LeagueData? {
        val file = File(dir, "wk_${safe(l.id)}.json")
        if (!file.exists()) return null
        return runCatching {
            if (now - file.lastModified() > 3 * DAY + HOUR) return@runCatching null
            val (savedAt, games) = readGames(l, file, "wk|" + l.id) ?: return@runCatching null
            // Checked since without a change: as fresh as that check.
            val at = maxOf(savedAt, file.lastModified())
            if (now - at > 3 * DAY) return@runCatching null
            LeagueData(games, at, null)
        }.getOrNull()
    }

    /** Where a followed league's last week of results (2 to 7 days back) is saved. */
    private fun pastFile(leagueId: String): File = File(dir, "pa_${safe(leagueId)}.json")

    /**
     * Everything you follow, as last saved, read straight away so My Sports has it when the
     * page opens: your leagues' week ahead and last week's results, and your teams' seasons
     * (these used to wait for the slow pass over every league, and last week's results
     * weren't saved at all).
     */
    private fun readSavedMine(f: SportsFollows) {
        val now = System.currentTimeMillis()
        val leagues = followedLeagueIds(f).mapNotNull { SportsCatalog.league(it) }.filter { it.espnPath != null }
        val wk = HashMap<String, LeagueData>()
        for (l in leagues) readSavedWeek(l, now)?.let { wk[l.id] = it }
        // Last week's results, for the leagues with a row of their own.
        for (id in (f.pins + f.leagues).toSet()) {
            val l = SportsCatalog.league(id)?.takeIf { it.espnPath != null } ?: continue
            val file = pastFile(id)
            if (!file.exists()) continue
            runCatching {
                if (now - file.lastModified() > 2 * DAY) return@runCatching
                val (savedAt, games) = readGames(l, file, "pa|$id") ?: return@runCatching
                wk["p|$id"] = LeagueData(games, savedAt, null)
            }
        }
        if (wk.isNotEmpty()) weekData.update { wk + it }
        val sched = HashMap<String, LeagueData>()
        for (t in f.teams) {
            // The schedule as already worked out (short form), when it's as new as the raw answers:
            // reading and parsing ESPN's whole season answers for every followed team took seconds.
            val quick = File(dir, "ts2_${safe(t.key)}.json")
            val rawFile = File(dir, "ts_${safe(t.key)}.json")
            if (quick.exists() && (!rawFile.exists() || quick.lastModified() >= rawFile.lastModified() - 5_000L)) {
                val got = runCatching {
                    val (head, saved) = SportsReply.of(quick).splitLine()
                    val at = head.substring(1).toLong()
                    SportsEventCodec.decode(saved)?.let { LeagueData(it, at, null) }
                }.getOrNull()
                if (got != null) { sched[t.key] = got; continue }
            }
            val file = rawFile
            if (!file.exists()) continue
            runCatching {
                val text = file.readText()
                val nl = text.indexOf('\n')
                val at = text.substring(0, nl).toLong()
                val raws = text.substring(nl + 1).split(RAW_SEP).mapNotNull { part ->
                    val tab = part.indexOf('\t')
                    if (tab <= 0) null else SportsCatalog.league(part.substring(0, tab))?.let { it to SportsReply.of(part.substring(tab + 1)) }
                }
                if (raws.isNotEmpty()) {
                    val worked = LeagueData(mergeSchedule(raws), at, null)
                    sched[t.key] = worked
                    sportsCatching { quick.writeText("P$at\n" + SportsEventCodec.encode(worked.events)) }
                }
            }
        }
        if (sched.isNotEmpty()) scheduleData.update { sched + it }
    }

    /** The saved scores of [ids] (leagues read from their files; too old ones are left out). */
    private fun readSavedScores(ids: Set<String>): Map<String, LeagueData> {
        val now = System.currentTimeMillis()
        val m = HashMap<String, LeagueData>()
        for (l in SportsCatalog.leagues) {
            if (l.espnPath == null || l.id !in ids) continue
            readSavedLeague(l, now)?.let { m[l.id] = it }
        }
        return m
    }

    private fun readSavedLeague(l: League, now: Long): LeagueData? {
        val file = File(dir, "sb_${safe(l.id)}.json")
        if (!file.exists()) return null
        return runCatching {
            // Too old to be worth reading (saved more than 2 days ago).
            if (now - file.lastModified() > 2 * DAY + HOUR) return@runCatching null
            val (savedAt, games) = readGames(l, file, "sb|" + l.id) ?: return@runCatching null
            // Checked since without a change: as fresh as that check.
            val at = maxOf(savedAt, file.lastModified())
            if (now - at > 2 * DAY) return@runCatching null
            // Saved a while ago: counts as old, so it's checked again when wanted.
            LeagueData(games.map { it.copy(restoredScore = true) }, at, null)
        }.getOrNull()
    }

    /** TheSportsDB's TV listings as last saved: on their own, so the rest needn't wait for them (1.4 s on a Shield). */
    private fun loadSavedTv() {
        val t0 = System.currentTimeMillis()
        runCatching {
            File(dir, "tv.json").takeIf { it.exists() }?.readText()?.let { raw ->
                val list = SportsTvListings.parse(raw)
                if (list.isNotEmpty()) tvData.value = list
            }
        }
        val took = System.currentTimeMillis() - t0
        if (took >= 300) LiveTvLoadReport.add("Sports: reading saved TV listings took $took ms (in the background)")
    }

    /** The saved week-ahead files: league -> games (too old ones left out). */
    private fun readSavedWeeks(now: Long): HashMap<String, LeagueData> {
        val wk = HashMap<String, LeagueData>()
        for (l in SportsCatalog.leagues) {
            if (l.espnPath == null || l.id in weekData.value) continue
            readSavedWeek(l, now)?.let { wk[l.id] = it }
        }
        return wk
    }

    /** Everything else saved last time ([skip]: leagues whose scores were already read). */
    private fun loadCache(skip: Set<String> = emptySet()) {
        val now = System.currentTimeMillis()
        // Which saved files take long to read at start-up (shown in the Start-Up Report when over 0.3 s).
        var lapAt = System.currentTimeMillis()
        fun lap(what: String) {
            val t = System.currentTimeMillis()
            if (t - lapAt >= 300) LiveTvLoadReport.add("Sports: reading saved $what took ${t - lapAt} ms")
            lapAt = t
        }
        loadCompactSeen()
        // The week files are read on a second thread beside the league files (two separate sets of
        // files, nothing shared), instead of one set after the other.
        val pool = java.util.concurrent.Executors.newFixedThreadPool(3) { r -> Thread(r, "sports-saved").apply { priority = Thread.NORM_PRIORITY - 1 } }
        val wkTask = pool.submit<HashMap<String, LeagueData>> { readSavedWeeks(now) }
        // The league files in two halves, each on its own thread (separate files, nothing shared).
        val toRead = SportsCatalog.leagues.filter { it.espnPath != null && it.id !in skip }
        val halves = listOf(toRead.filterIndexed { i, _ -> i % 2 == 0 }, toRead.filterIndexed { i, _ -> i % 2 == 1 })
        val tasks = halves.map { part ->
            pool.submit<HashMap<String, LeagueData>> {
                val r = HashMap<String, LeagueData>()
                for (l in part) readSavedLeague(l, now)?.let { r[l.id] = it }
                r
            }
        }
        val m = HashMap<String, LeagueData>()
        tasks.forEach { t -> runCatching { m.putAll(t.get()) } }
        lap("league scores")
        // TheSportsDB's list first: which of the app's leagues it fills.
        runCatching { File(dir, "tsdb_index.json").takeIf { it.exists() }?.readText()?.let { applyTsdbIndex(it) } }
        lap("non-league list")
        val fx = HashMap<String, LeagueData>()
        for (l in SportsCatalog.leagues) {
            val slug = l.fixtureSlug ?: continue
            val file = File(dir, "fx_$slug.json")
            if (!file.exists()) continue
            runCatching { fx[l.id] = LeagueData(SportsFeeds.parseFixtures(l, file.readText()), 0L, null) }
        }
        runCatching {
            val file = File(dir, "fx_wrestling.json")
            if (file.exists()) SportsFeeds.parseWrestling(file.readText()).forEach { (id, list) -> fx[id] = LeagueData(list, 0L, null) }
        }
        lap("fixtures")
        // Added to the page's own leagues, read first (see start).
        // Anything fetched meanwhile is newer than its saved copy.
        leagueData.update { m + it }
        fixtureData.value = fx
        // The week ahead, team seasons and non-league football, as last saved.
        val wk = runCatching { wkTask.get() }.getOrElse { HashMap() }
        pool.shutdown()
        // Preserve followed leagues and recent results loaded first, or newer fetched data.
        weekData.update { wk + it }
        lap("week files")
        val f = follows.value
        val ts = HashMap<String, LeagueData>()
        for (id in (followedLeagueIds(f).filter { it.startsWith("tsdb/") } + tsdbAlias.keys).distinct()) {
            val l = SportsCatalog.league(id) ?: continue
            val file = File(dir, "tsdb_${tsdbFileId(id)}.json")
            if (!file.exists()) continue
            runCatching {
                ts[id] = LeagueData(SportsFeeds.parseFootballLeague(l, file.readText(), tsdbTeams[id].orEmpty().associateBy { it.id }), 0L, null)
            }
        }
        tsdbData.value = ts
        lap("non-league leagues")
        runCatching { File(dir, "team_colors.json").takeIf { it.exists() }?.readText()?.let { TeamColors.loadFile(it) } }
    }

    // ------------------------------------------------------------------ matching channels

    /**
     * Finding channels for the games is heavy (it reads the whole guide), so it only runs when
     * something it depends on has really changed: the games (a new game, a start time moved, a
     * network added), your channels, the guide itself being replaced, Sports settings or
     * follows, a new day, or a Fix Channel pick. Plus one round every few hours as a safety
     * net. It used to run every 15 minutes and after every automatic playlist / guide check,
     * even when nothing was new, and that work made video stutter on slower boxes.
     * Never while video is playing full screen (Live TV or Nuvio's player), unless you're on the
     * Sports page: it waits until you're back in the guide or the menus.
     */
    @OptIn(FlowPreview::class)
    private suspend fun matchLoop() {
        val trigger = combine(
            // The games: only what changes the search (not scores or clocks). Numbers instead of
            // a list of ~1000 strings each time the feed updates: which games there are, and their
            // details (start times, how many networks listed). The details move often while games
            // are on (a network added, a time nudged), so on their own they only get a quick match.
            combine(events, known, settings, listingContext, reminderContext) { current, all, s, context, reminders ->
                val now = System.currentTimeMillis()
                SportsMatchingEvents.select(current, SportsEventListings.withContext(all, context + reminders, now), s, now)
            }.map { list ->
                var games = 17L
                var details = 17L
                var n = 0
                for (e in list) {
                    if (e.source == EventSource.GUIDE) continue
                    games = games * 31 + e.id.hashCode()
                    details = details * 31 + e.startMs; details = details * 31 + e.broadcasts.size
                    n++
                }
                GamesKey(n, games, details)
            }.distinctUntilChanged(),
            // Your channels (any added, removed or renamed in a playlist update).
            channelStore.allDisplayChannels.map { list ->
                var h = 17L
                for (c in list) h = h * 31 + c.key.hashCode()
                list.size to h
            }.distinctUntilChanged(),
            // Changing your channel order doesn't search again: the shown lists follow it at once
            // (see [matches]), and the next search uses it to pick which channels a game keeps.
            settings.map {
                listOf(it.networkChannels, it.eventChannels, it.teamChannels, it.leagueChannels, it.blocked,
                    it.bestChannelFirst, it.hiddenLeagues, it.region, it.preferredGroups)
            }.distinctUntilChanged(),
            follows.map { Triple(it.words, it.leagues, it.excludedGuideTitles) }.distinctUntilChanged(),
            // Live TV ready, and the guide really replaced (not every update check that found nothing new).
            combine(liveRepo.status.map { it.loadedOnce }, liveRepo.guideGeneration) { a, b -> a to b }.distinctUntilChanged()
        ) { a, b, c, d, e -> listOf(a, b, c, d, e) }
        var lastRun = 0L
        scope.launch {
            // Safety net: a round every few hours, in case something changed that we didn't hear about.
            while (true) {
                delay(15 * MINUTE)
                if (System.currentTimeMillis() - lastRun > SAFETY_ROUND) kickMatch("a few hours since the last search")
            }
        }
        scope.launch {
            // A new day: "yesterday to tomorrow" moves on, so other games come into range.
            while (true) {
                delay((dayStart(1) + MINUTE - System.currentTimeMillis()).coerceAtLeast(MINUTE))
                kickMatch("a new day")
            }
        }
        scope.launch {
            // A round put off because Live TV was busy updating: run it once the update is done.
            liveRepo.status.map { it.loading }.distinctUntilChanged().collect { loading ->
                if (!loading && matchMissed) kickMatch("Live TV update done")
            }
        }
        // A playlist turned off (or its live channels switched off) or deleted: its channels leave
        // every game right now, and the full search follows without waiting its usual 10 minutes.
        // The quick search only ever adds channels, so without this they stayed until the next
        // full search.
        scope.launch {
            var known: Set<String>? = null
            prefs.playlists.collect { list ->
                val ids = list.mapTo(HashSet()) { it.id }
                val gone = list.filter { !it.liveEnabled }.mapTo(HashSet()) { it.id }
                known?.let { gone += it - ids }
                known = ids
                if (gone.isNotEmpty() && dropMatchesOf(gone)) {
                    playlistOffPending = true
                    pickPending = true
                    kickMatch("a playlist was turned off")
                }
            }
        }
        // Last time's matches straight away (the games, the channels), so the page isn't empty
        // while the new round runs.
        scope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { File(dir, "matches.json").takeIf { it.exists() }?.readText() }.getOrNull() }
            if (saved != null) {
                val all = channelStore.allDisplayChannels.first { it.isNotEmpty() }
                if (_matches.value.isEmpty() || synchronized(gameSearches) { gameSearches.isNotEmpty() }) runCatching { restoreMatches(saved, all) }
            }
            val searchedDuringRestore = synchronized(gameSearches) { initialMatchesRead = true; gameSearches.isNotEmpty() }
            if (searchedDuringRestore) sportsCatching { saveMatches() }
            // The guide-only sports those matches belong to, from the last search of this guide.
            runCatching { restoreSavedGuideEvents() }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                Log.w(TAG, "Saved guide events unavailable", it)
            }
        }
        // Not before the saved games are read: a search with no games found nothing, then ran again.
        cacheLoaded.first { it }
        // What the last full search was run for, to tell a real change from games' details moving.
        var lastFullKey: List<Any?>? = null
        var lastFullKick = -1
        var lastFullAt = 0L
        var lastQuickAt = 0L
        // The stored guide the last full search read: a guide read back from storage at start
        // (or any reload with the same listings) isn't a new guide.
        var lastFullRev: Long? = null
        // The last full search from before the app was closed, if its results were kept: when
        // nothing it depends on has changed since, the app's opening doesn't search again.
        var startStamp = withContext(Dispatchers.IO) { readMatchStamp() }
        combine(trigger, matchKick, matchRetry) { t, k, _ -> t to k }.debounce { if (_matches.value.isEmpty()) 0L else 1_500L }.collect { (key, kick) ->
            // Put off (not lost): it runs when the app is back in front / the update is done.
            if (!foreground.value && viewers.value == 0) { matchMissed = true; return@collect }
            if (!settings.value.showInSidebar && viewers.value == 0) { matchMissed = true; return@collect }
            val status = liveRepo.status.value
            // Never the very first match against a playlist that's still importing: it would
            // both fight the import for the database (which is what made this take minutes) and
            // match against a guide that isn't fully there yet (so real channels get missed).
            if (!status.loadedOnce) { matchMissed = true; return@collect }
            if (status.loading && !status.quiet && _matches.value.isNotEmpty() && !pickPending) { matchMissed = true; return@collect }
            // Optional matching waits outside the shared heavy-work lock while a movie plays;
            // recordings and required score updates remain free to run.
            val held = BackgroundWork.onDemandPlaying.value || matchMissed
            BackgroundWork.awaitOnDemandIdle()
            if (held && viewers.value == 0) {
                delay(1_200)
                BackgroundWork.awaitOnDemandIdle()
            }
            // Cleared when the full search starts (below), so a pick made while it waits still counts.
            val picked = pickPending
            val firstSearch = _matches.value.isEmpty()
            // The first guide build can take minutes. Show simple matches for live games
            // as soon as the playlist is ready, then wait for the guide to finish.
            if (firstSearch &&
                (com.nuvio.tv.livetv.data.BackgroundWork.guideBuilding.value || liveRepo.guideReadBusy())) {
                if (!matchOrDefer(quickOnly = true)) return@collect
            }
            // The very first search (nothing shown yet) waits for the start-up guide read to finish:
            // both work on the same guide database, which made the search take many minutes, and
            // the guide isn't all there yet anyway.
            // Same while the guide is being built (a first setup, or new guide files): searching
            // before it's in found channels for only a few games.
            if (firstSearch && com.nuvio.tv.livetv.data.BackgroundWork.guideBuilding.value) {
                _matching.value = true
                val w0 = System.currentTimeMillis()
                kotlinx.coroutines.withTimeoutOrNull(10 * 60_000L) {
                    com.nuvio.tv.livetv.data.BackgroundWork.guideBuilding.first { !it }
                }
                _matching.value = false
                LiveTvLoadReport.add("Sports matching waited ${(System.currentTimeMillis() - w0) / 1000} s for the guide to be built")
            }
            if (firstSearch && liveRepo.guideReadBusy()) {
                _matching.value = true
                var waited = 0
                while (liveRepo.guideReadBusy() && waited < 300_000) { delay(1_000); waited += 1_000 }
                _matching.value = false
                if (waited > 0) LiveTvLoadReport.add("Sports matching waited ${waited / 1000} s for the guide to finish loading")
            }
            // "Start in Full Screen": not while the last channel is starting / playing full screen.
            com.nuvio.tv.livetv.data.BackgroundWork.awaitLiveHold()
            // Not while video is playing full screen (unless you're on the Sports page).
            awaitNotWatching()
            matchMissed = false
            val rev = withContext(Dispatchers.IO) { runCatching { guideDb.revision() }.getOrNull() }
            // Opening the app: last time's search (shown already) still fits when the games, your
            // channels, Sports settings, follows, the stored guide and the app are all the same,
            // and it ran today, within the last few hours. Then only the quick top-up runs; any
            // real change still brings the full search, as does the usual round every few hours.
            val stamp = startStamp
            startStamp = null
            if (stamp != null && lastFullKey == null && !firstSearch && !picked && rev != null) {
                val now = System.currentTimeMillis()
                if (stamp.inputs == matchInputs(key) && stamp.guide == rev &&
                    stamp.build == com.nuvio.tv.BuildConfig.VERSION_CODE.toLong() &&
                    now - stamp.at in 0 until SAFETY_ROUND && stamp.at >= dayStart(0)) {
                    lastFullKey = key
                    lastFullKick = kick
                    lastFullAt = stamp.at
                    lastFullRev = rev
                    lastRun = stamp.at
                    lastMatchAt = stamp.at
                    LiveTvLoadReport.add("Sports matching: last search (${(now - stamp.at) / MINUTE} min ago) still fits, no new search at start")
                    if (now - lastQuickAt >= QUICK_MATCH_GAP) {
                        if (!matchOrDefer(quickOnly = true)) return@collect
                        lastQuickAt = System.currentTimeMillis()
                    }
                    return@collect
                }
            }
            // Only the details of games already listed moved (a score update brought a network or
            // a nudged start time): the quick match (no guide read), at most every 2 minutes. The
            // next full search picks the details up. A full search for every such wiggle ran one
            // after another all afternoon on busy sports days, keeping slower boxes busy.
            val games = key.firstOrNull() as? GamesKey
            val lastGames = lastFullKey?.firstOrNull() as? GamesKey
            val sameAsLastFull = lastFullKey != null && kick == lastFullKick &&
                key.subList(1, 4) == lastFullKey?.subList(1, 4) &&
                (key.getOrNull(4) == lastFullKey?.getOrNull(4) || (rev != null && rev == lastFullRev)) &&
                games?.count == lastGames?.count && games?.games == lastGames?.games
            if (!firstSearch && !picked && sameAsLastFull) {
                if (System.currentTimeMillis() - lastQuickAt >= QUICK_MATCH_GAP) {
                    if (!matchOrDefer(quickOnly = true)) return@collect
                    lastQuickAt = System.currentTimeMillis()
                }
                return@collect
            }
            val why = when {
                firstSearch -> "first search"
                picked -> if (playlistOffPending) "a playlist was turned off" else "a channel pick"
                lastFullKey == null -> kickReason ?: "app start"
                kick != lastFullKick -> kickReason ?: "asked again"
                games?.count != lastGames?.count || games?.games != lastGames?.games -> "games added or removed"
                key.getOrNull(1) != lastFullKey?.getOrNull(1) -> "your channels changed"
                key.getOrNull(2) != lastFullKey?.getOrNull(2) -> "Sports settings changed"
                key.getOrNull(3) != lastFullKey?.getOrNull(3) -> "follows changed"
                else -> "new guide"
            }
            // A real change soon after the last full search: quick channels now, the full search
            // once 10 minutes have passed since the last one (a channel pick doesn't wait).
            val wait = MIN_FULL_MATCH_GAP - (System.currentTimeMillis() - lastFullAt)
            if (!firstSearch && !picked && lastFullAt > 0L && wait > 0L) {
                if (System.currentTimeMillis() - lastQuickAt >= QUICK_MATCH_GAP) {
                    if (!matchOrDefer(quickOnly = true)) return@collect
                    lastQuickAt = System.currentTimeMillis()
                }
                val until = System.currentTimeMillis() + wait
                while (System.currentTimeMillis() < until && !pickPending) delay(1_000)
                if (!foreground.value && viewers.value == 0) { matchMissed = true; return@collect }
                awaitNotWatching()
            }
            val playlistChanged = playlistOffPending
            pickPending = false
            playlistOffPending = false
            val t0 = System.currentTimeMillis()
            if (!matchOrDefer()) {
                if (picked) pickPending = true
                if (playlistChanged) playlistOffPending = true
                return@collect
            }
            // Only a completed search should throttle retries.
            lastRun = t0
            lastFullKey = key
            lastFullKick = kick
            lastFullAt = t0
            lastQuickAt = t0
            lastFullRev = rev
            lastMatchAt = System.currentTimeMillis()
            val took = lastMatchAt - t0
            if (took > 2_000) LiveTvLoadReport.add("Sports matching took ${took / 1000.0} s (page open: ${viewers.value > 0}; for: $why)")
            runCatching { saveMatches() }
            if (rev != null) withContext(Dispatchers.IO) {
                runCatching { writeMatchStamp(MatchStamp(t0, matchInputs(key), rev, com.nuvio.tv.BuildConfig.VERSION_CODE.toLong())) }
            }
        }
    }

    /** What a full search was run for, kept so the next app start can tell if anything changed. */
    private class MatchStamp(val at: Long, val inputs: Int, val guide: Long, val build: Long)

    /**
     * The search's inputs as one number that reads the same after a restart: the games (not
     * their details), your channels, Sports settings and follows. Written out as text because
     * some settings' own hash numbers change from one app start to the next.
     */
    private fun matchInputs(key: List<Any?>): Int {
        val games = key.firstOrNull() as? GamesKey
        return "${games?.count}/${games?.games}|${key.subList(1, 4)}".hashCode()
    }

    private fun readMatchStamp(): MatchStamp? = runCatching {
        val f = File(dir, "match_stamp.json")
        if (!f.exists() || !File(dir, "matches.json").exists()) return@runCatching null
        val o = org.json.JSONObject(f.readText())
        MatchStamp(o.getLong("at"), o.getInt("in"), o.getLong("rev"), o.getLong("build"))
    }.getOrNull()

    private fun writeMatchStamp(stamp: MatchStamp) {
        File(dir, "match_stamp.json").writeText(org.json.JSONObject()
            .put("at", stamp.at).put("in", stamp.inputs).put("rev", stamp.guide).put("build", stamp.build).toString())
    }

    /** The games, for telling a new or removed game from details moving (see [matchLoop]). */
    private data class GamesKey(val count: Int, val games: Long, val details: Long)
    private val matchKick = MutableStateFlow(0)
    // A playback interruption is not a change to the full search inputs.
    private val matchRetry = MutableStateFlow(0)
    /** What asked for the next search (shown in the start-up report). */
    @Volatile private var kickReason: String? = null
    private fun kickMatch(reason: String) { kickReason = reason; matchKick.value++ }
    @Volatile private var lastMatchAt = 0L
    /** A round was put off (app in the background, Live TV updating): run it at the next chance. */
    @Volatile private var matchMissed = false

    private suspend fun matchOrDefer(quickOnly: Boolean = false): Boolean = try {
        matchingCheckpoint()
        if (viewers.value == 0) {
            BackgroundWork.awaitLiveTune()
            BackgroundWork.awaitRemoteIdle()
        }
        if (quickOnly) runMatch(quickOnly = true)
        else com.nuvio.tv.livetv.data.BackgroundWork.heavy { runMatch() }
        true
    } catch (deferred: SportsMatchDeferred) {
        // The matcher has already closed its cursor and released the heavy lock. Keep the
        // last complete result and retry the interrupted work against the latest inputs.
        matchMissed = true
        if (!BackgroundWork.onDemandPlaying.value) matchRetry.value++
        false
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w(TAG, "Sports matching failed", failure)
        false
    }

    /** Live TV full screen or Nuvio's player open: someone is watching. */
    private fun watching(): Boolean =
        com.nuvio.tv.livetv.data.BackgroundWork.nuvioPlaying.value || com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.value

    /**
     * Video is playing: full screen or Nuvio's player, and on low-memory TVs also a Live TV
     * channel playing or starting anywhere (the guide's preview too).
     */
    private fun videoBusy(): Boolean =
        watching() || (smallMemory && playback.state.value.let { it.channelKey != null && (it.isPlaying || it.isBuffering) })

    /** Waits while [videoBusy]; the Sports page being open ends the wait. */
    private suspend fun awaitVideoIdle() {
        if (viewers.value > 0 || !videoBusy()) return
        combine(
            com.nuvio.tv.livetv.data.BackgroundWork.nuvioPlaying,
            com.nuvio.tv.livetv.ui.LiveTvFullscreen.active,
            playback.state,
            viewers
        ) { _, _, _, v -> v > 0 || !videoBusy() }.first { it }
    }

    /** Low-memory TVs: the slower Sports work (week ahead, past days, schedules) waits for video to stop. */
    private suspend fun awaitVideoIdleIfSmall() {
        if (smallMemory) awaitVideoIdle()
    }

    /** Waits while video plays full screen; the Sports page being open ends the wait. */
    private suspend fun awaitNotWatching() {
        if (viewers.value > 0 || !videoBusy()) return
        val t0 = System.currentTimeMillis()
        awaitVideoIdle()
        // Back from the video: a moment for the guide / menu to settle first.
        if (viewers.value == 0) delay(5_000)
        LiveTvLoadReport.add("Sports matching waited ${(System.currentTimeMillis() - t0) / 1000} s while video was playing")
    }

    /** Saves which channels were matched to which games, to show right away next time. */
    private suspend fun saveMatches() = withContext(Dispatchers.IO) { matchSaveLock.withLock { writeMatches() } }

    private fun writeMatches() {
        val arr = org.json.JSONArray()
        for ((id, list) in _matches.value) {
            val o = org.json.JSONObject().put("id", id)
            val items = org.json.JSONArray()
            list.forEach { m ->
                items.put(org.json.JSONObject().put("k", m.channel.key).put("s", m.score).put("h", m.how.englishText()).put("hr", m.how.encode())
                    .put("q", m.quality ?: org.json.JSONObject.NULL).put("c", m.catchup)
                    .put("gt", m.program?.title ?: m.cachedGuideTitle).apply {
                        val program = m.program
                        if (m.channel.stalkerRef != null && program != null && m.catchup) {
                            val shift = guideShiftMs.value
                            put("gs", program.startMs - shift)
                            put("ge", program.stopMs - shift)
                        }
                    })
            }
            arr.put(o.put("m", items))
        }
        File(dir, "matches.json").writeText(arr.toString())
    }

    private fun restoreMatches(text: String, all: List<LiveChannel>) {
        val arr = org.json.JSONArray(text)
        // Only the channels last time's games used, not a lookup of every channel.
        val wanted = HashSet<String>()
        for (i in 0 until arr.length()) {
            val items = arr.getJSONObject(i).getJSONArray("m")
            for (j in 0 until items.length()) wanted += items.getJSONObject(j).getString("k")
        }
        val chans = HashMap<String, LiveChannel>(wanted.size * 2)
        if (wanted.isNotEmpty()) all.forEach { if (it.key in wanted) chans[it.key] = it }
        val out = HashMap<String, List<ChannelMatch>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val items = o.getJSONArray("m")
            val list = ArrayList<ChannelMatch>()
            for (j in 0 until items.length()) {
                val it = items.getJSONObject(j)
                val ch = chans[it.getString("k")] ?: continue
                val title = it.optString("gt").takeIf(String::isNotEmpty)
                val replay = if (ch.stalkerRef != null && title != null && it.has("gs") && it.has("ge"))
                    stalkerReplay(guideDb, ch, it.optLong("gs"), it.optLong("ge"), title,
                        guideShiftMs.value, System.currentTimeMillis()) else null
                list += ChannelMatch(ch, it.getInt("s"), it.optString("hr").takeIf { hr -> hr.isNotEmpty() }?.let(MatchReason::decode)
                    ?: MatchReason.fromEnglish(it.optString("h")), replay, if (it.isNull("q")) null else it.getString("q"),
                    if (ch.stalkerRef != null) replay != null else it.optBoolean("c"), title)
            }
            if (list.isNotEmpty()) out[o.getString("id")] = list
        }
        if (out.isNotEmpty()) synchronized(gameSearches) {
            // A manual lookup can finish during startup, including a valid empty result.
            // Restore the other games without replacing what was just searched.
            _matches.update { current ->
                if (current.keys.any { it !in gameSearches }) current else (out - gameSearches.keys) + current
            }
            LiveTvLoadReport.add("Sports: read last time's channels for ${out.size} games while matching again")
        }
    }
    @Volatile private var pickPending = false
    /** The pending search is for a playlist turned off, not a channel pick (only the report's wording differs). */
    @Volatile private var playlistOffPending = false

    /** Takes the channels of these playlists off every game; true when any game lost one. */
    private fun dropMatchesOf(sourceIds: Set<String>): Boolean {
        var changed = false
        _matches.update { prev ->
            val next = HashMap<String, List<ChannelMatch>>(prev.size)
            for ((id, list) in prev) {
                val kept = list.filter { it.channel.sourceId !in sourceIds }
                if (kept.size != list.size) changed = true
                if (kept.isNotEmpty()) next[id] = kept
            }
            if (changed) next else prev
        }
        return changed
    }
    private var lastSummary: String? = null

    // Nobody on the Sports page: low priority, out of the way of the guide and the video.
    /** The channels Sports may show: not hidden or locked (channels you picked yourself always count). */
    private fun matchChannels(live: com.nuvio.tv.livetv.model.LiveTvSettings, user: com.nuvio.tv.livetv.model.LiveUserState,
                              sp: SportsSettings = settings.value): List<LiveChannel> {
        // Channels you picked yourself (Fix Channel) count even in a hidden group (also
        // after the provider renamed them).
        val all = channelStore.allDisplayChannels.value
        val picked = SportsPickedChannels.keys(SportsPickedChannels.resolve(sp, all))
        // Nothing hidden or locked: the channel list itself, not another copy of it.
        return all.filterOrSame { ch ->
            !user.hidesPlaylistOf(ch) &&
            (ch.key in picked || (ch.key !in user.hiddenChannels && (sp.includeHiddenGroups || ch.groupId !in user.hiddenGroups))) &&
                !ParentalControls.isLocked(ch.groupId, ch.group, live, user.lockedGroups) &&
                !(ParentalControls.enabled(live) && live.lockAdultContent && ParentalControls.isAdult(ch.name))
        }
    }

    /**
     * At start: the sports found only in the guide last time (saved for this same guide) show
     * straight away with their channels, instead of after the first search round. Never reads
     * the guide; the next round replaces them.
     */
    private suspend fun restoreSavedGuideEvents() = withContext(Dispatchers.Default) {
        channelStore.allDisplayChannels.first { it.isNotEmpty() }
        if (guideListings.value != null) return@withContext
        val live = prefs.settings.first()
        val user = prefs.userState.first()
        val channels = matchChannels(live, user, SportsSettings.fromJson(prefs.sportsSettingsJson.first())
            .copy(showInSidebar = prefs.sportsShowInSidebarNow()))
        if (channels.isEmpty()) return@withContext
        val f = SportsFollows.fromJson(prefs.sportsMineJson.first())
        val now = System.currentTimeMillis()
        val listings = matcher.guideListingsDays((-1..1).map { dayStart(it) to dayStart(it + 1) },
            SportsCatalog.all.filter { it.guideOnly }, f.words, channels.associateBy { it.key },
            live.epgOffsetMinutes * MINUTE, now, savedOnly = true)
        if (listings != null && guideListings.compareAndSet(null, listings)) {
            val days = guideEvents(listings, SportsGuideTitleExclusions(f.excludedGuideTitles))
            // A search round that finished meanwhile has newer hits: keep those.
            if (guideListings.value === listings) guideData.value = days
            LiveTvLoadReport.add("Sports: restored guide listings from the last search")
        }
    }

    /** The Sports page is open and nothing is playing: searches may use the full processor. */
    private fun pageOnly(): Boolean = viewers.value > 0 && !watching()

    /** Read the loaded guide for one event and immediately publish its playlist channels. */
    suspend fun findChannelsForGame(event: SportsEvent): Int =
        gameChannelSearches.searchManually(event.id) { readGameChannels(event) }

    private suspend fun readGameChannels(event: SportsEvent): Int = withContext(Dispatchers.IO) {
        gameSearchLock.withLock {
            val job = coroutineContext
            val profile = prefs.currentProfile
            val edits = synchronized(gameSearches) { channelEdits }
            val live = prefs.settings.first()
            val user = prefs.userState.first()
            val saved = settings.value
            val all = channelStore.allDisplayChannels.value
            val channels = matchChannels(live, user, saved)
            val rules = SportsPickedChannels.resolve(saved, all)
            val now = System.currentTimeMillis()
            val selected = events.value.firstOrNull { it.id == event.id } ?: event
            val context = SportsMatchingEvents.select(events.value, known.value, rules, now)
            val guideVersion = guideDb.changes
            // A dedicated reader has no slot cache or optional index to reuse or evict.
            val fresh = SportsMatcher(guideDb, lowRam = MemoryBudget.isLowRamTier, checkpoint = { job.ensureActive() }).match(SportsMatcher.Input(
                events = listOf(selected) + context.filterNot { it.id == selected.id }, channels = channels,
                quality = user.channelQuality, shiftMs = live.epgOffsetMinutes * MINUTE,
                settings = rules, now = now, requestedGames = setOf(event.id), onlyGame = event.id,
                exclusions = SportsGuideTitleExclusions(follows.value.excludedGuideTitles),
                channelSort = SportsChannelSort.from(live)
            )).matches[event.id].orEmpty()
            // A profile or playlist switch must never publish channels from the old search.
            val latestLive = prefs.settings.first()
            check(live.epgOffsetMinutes == latestLive.epgOffsetMinutes &&
                channels == matchChannels(latestLive, prefs.userState.first())) {
                "The guide or channel settings changed during the search"
            }
            job.ensureActive()
            synchronized(gameSearches) {
                check(all === channelStore.allDisplayChannels.value && guideVersion == guideDb.changes &&
                    saved == settings.value && edits == channelEdits && profile == prefs.currentProfile) {
                    "The guide or channel settings changed during the search"
                }
                gameSearches[event.id] = GameSearch(maxOf(now, selected.endMs ?: selected.startMs) + 8 * HOUR)
                _matches.update { if (fresh.isEmpty()) it - event.id else it + (event.id to fresh) }
            }
            rebuildLiveScores()
            if (initialMatchesRead) sportsCatching { saveMatches() }.onFailure { Log.w(TAG, "Could not save game channel matches", it) }
            fresh.size
        }
    }

    private suspend fun runMatch(quickOnly: Boolean = false) = withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
        matchingCheckpoint()
        val live = prefs.settings.first()
        val user = prefs.userState.first()
        val channels: List<LiveChannel> = matchChannels(live, user)
        if (channels.isEmpty()) return@withContext
        _matching.value = true
        try {
            val now = System.currentTimeMillis()
            val shift = live.epgOffsetMinutes * MINUTE
            val saved = settings.value
            // Your picks on channels the provider has since renamed: on the renamed channel.
            val s = SportsPickedChannels.resolve(saved, channelStore.allDisplayChannels.value)
            // My Sports also shows saved cards that plainEvents replaced with a guide card.
            // They need the same channel search and saved choices, within the existing horizon.
            val requested = synchronized(gameSearches) {
                gameSearches.entries.removeAll { it.value.expiresAt < now }
                gameSearches.toMap()
            }
            val matchingEvents = matchingInputEvents(now, s, requested.keys)
            val f = follows.value
            val exclusions = SportsGuideTitleExclusions(f.excludedGuideTitles)
            // Sports ESPN doesn't cover, from the guide: yesterday to tomorrow, every one of
            // them, not just your region's (this is a local guide search, not an API call, so
            // there's no traffic reason to leave any of them out) — plus names you follow.
            val guideLeagues = SportsCatalog.all.filter { it.guideOnly }
            val keys = channels.associateBy { it.key }
            // Put channels found from names, listed networks and the user's picks on game cards
            // before the much larger guide scan, which can take minutes on a busy day. Channel
            // names (event channels like "SMU @ Notre Dame") are looked for in every game, since
            // that's quick and such channels rarely have guide listings; networks only for games
            // on now or starting within 3 hours (that step reads the guide a little). Added to
            // what's already shown; the full round's results replace them when it finishes.
            if (matchingEvents.isNotEmpty()) {
                val quickAt = System.currentTimeMillis()
                sportsCatching {
                    matcher.match(SportsMatcher.Input(
                        events = matchingEvents, channels = channels, quality = user.channelQuality,
                        shiftMs = shift, settings = s, now = now, readGuide = false,
                        networksUntil = now + 3 * HOUR, exclusions = exclusions,
                        channelSort = SportsChannelSort.from(live), byKey = keys
                    ))
                }.onSuccess { quick ->
                    matchingCheckpoint()
                    if (quick.matches.isNotEmpty()) {
                        addMatches(quick.matches, s)
                        rebuildLiveScores()
                    }
                    LiveTvLoadReport.add("Sports quick channels: ${quick.matches.size} games in ${System.currentTimeMillis() - quickAt} ms")
                }.onFailure { Log.w(TAG, "Sports quick matching failed", it) }
            }
            if (quickOnly) return@withContext
            // Let a live score round already in progress finish before spending minutes
            // searching the guide. This avoids immediately repeating the guide scan for
            // the newly arrived games while the quick results remain visible.
            if (_loading.value) {
                withTimeoutOrNull(10_000) { _loading.first { !it } }
                delay(500)
            }
            matchingCheckpoint()
            com.nuvio.tv.livetv.data.BackgroundWork.awaitRemoteQuiet()
            guideSearch = true
            matcher.configureTable(matchingEvents, guideLeagues, f.words, now, gentle = !pageOnly())
            // All three days from one read of the guide (none at all when it hasn't changed).
            val listings = sportsCatching {
                matcher.guideListingsDays((-1..1).map { dayStart(it) to dayStart(it + 1) }, guideLeagues, f.words, keys, shift, now)
            }.getOrNull()
            matchingCheckpoint()
            com.nuvio.tv.livetv.data.BackgroundWork.awaitRemoteQuiet()
            publishGuide(listings)
            val result = matcher.match(
                SportsMatcher.Input(
                    events = matchingInputEvents(now, s, requested.keys),
                    channels = channels,
                    quality = user.channelQuality,
                    shiftMs = shift,
                    settings = s,
                    now = now,
                    gentle = !pageOnly(), requestedGames = requested.keys,
                    exclusions = exclusions,
                    channelSort = SportsChannelSort.from(live), byKey = keys
                ),
                onUrgent = { early ->
                    matchingCheckpoint()
                    // Games on now: the guide's channels as soon as their half-hours are read,
                    // added to what's already shown (the quick matches), before the rest of the day.
                    addMatches(early, s)
                    rebuildLiveScores()
                }
            )
            matchingCheckpoint()
            synchronized(gameSearches) {
                val updatedDuringRound = gameSearches.filter { (id, version) -> requested[id] != version }.keys
                val found = keepPicksMadeMeanwhile(result.matches, saved)
                _matches.update { previous ->
                    if (updatedDuringRound.isEmpty()) found
                    else (found - updatedDuringRound) + previous.filterKeys { it in updatedDuringRound }
                }
                // Once the schedule drops a game, normal rounds can forget its manual request.
                if (requested.isNotEmpty()) {
                    val scheduled = (events.value.asSequence() + known.value.asSequence()).map { it.id }.toHashSet()
                    gameSearches.keys.removeAll { it !in scheduled && it !in updatedDuringRound }
                }
            }
            if (result.summary != lastSummary) {
                lastSummary = result.summary
                LiveTvLoadReport.add(result.summary)
            }
            rebuildLiveScores()
        } finally {
            guideSearch = false
            _matching.value = false
        }
    }

    /** [found] added to the channels already shown for each game (a channel already there keeps the higher score). */
    private fun addMatches(found: Map<String, List<ChannelMatch>>, s: SportsSettings) = synchronized(gameSearches) {
        val rank = SportsMatcher.preferenceRank(s)
        _matches.update { prev ->
            val next = prev.toMutableMap()
            for ((id, list) in found) {
                // A complete on-demand result is already visible until the full round publishes.
                if (id in gameSearches) continue
                val byChannel = prev[id].orEmpty().associateByTo(LinkedHashMap()) { it.channel.key }
                for (m in list) {
                    val old = byChannel[m.channel.key]
                    if (old == null || m.score > old.score) byChannel[m.channel.key] = m
                }
                val ranked = SportsMatcher.sortMatches(byChannel.values.toList(), s.bestChannelFirst, rank)
                next[id] = SportsMatcher.capMatches(ranked, channelOrder.value)
            }
            next
        }
    }

    /**
     * A channel you fixed (or said isn't showing a game) while a search was already running:
     * that search started before your fix, so its results put the old channels back and your
     * fix looked wiped until the next search, which waits while video plays full screen.
     * Your fixes made since [before] go back on top of the results straight away.
     */
    private fun keepPicksMadeMeanwhile(found: Map<String, List<ChannelMatch>>, before: SportsSettings): Map<String, List<ChannelMatch>> {
        val latest = settings.value
        if (latest.eventChannels == before.eventChannels && latest.blocked == before.blocked) return found
        val channels = channelStore.allDisplayChannels.value
        val now = SportsPickedChannels.resolve(latest, channels)
        // Only the picks that changed, not a lookup of every channel.
        val wanted = now.eventChannels.filter { (id, _) -> before.eventChannels[id] != latest.eventChannels[id] }
            .values.mapTo(HashSet()) { it.substringBeforeLast('|') }
        val byKey = HashMap<String, LiveChannel>()
        if (wanted.isNotEmpty()) channels.forEach { if (it.key in wanted) byKey[it.key] = it }
        val out = HashMap(found)
        for ((id, v) in now.eventChannels) {
            if (before.eventChannels[id] == latest.eventChannels[id]) continue
            val ch = byKey[v.substringBeforeLast('|')] ?: continue
            val mine = ChannelMatch(ch, 200, MatchReason.YourPick, null, SportsMatcher.nameQuality(ch.name), false)
            out[id] = listOf(mine) + out[id].orEmpty().filter { it.channel.key != ch.key }
        }
        val newlyBlocked = latest.blocked - before.blocked
        for (b in newlyBlocked) {
            val id = out.keys.firstOrNull { b.startsWith("$it|") } ?: continue
            val key = b.removePrefix("$id|")
            out[id] = out[id].orEmpty().filter { it.channel.key != key }
        }
        return out
    }

    // ------------------------------------------------------------------ scores elsewhere in the app

    /**
     * Channel key -> the live game it's showing, for the Live TV info bar, the guide, the corner
     * card and the game panel:
     *  - the game you picked to watch on that channel (from a game's page, the Games list…),
     *    with or without a guide;
     *  - else a sure match;
     *  - else a likely one when it's the only live game that channel could be showing (a network
     *    channel like ESPN with a game on);
     *  - else any match the Sports page shows when it's the only live game on that channel (a
     *    channel with no guide, matched only by its network's name), so a channel listed under
     *    a game shows that game wherever it's opened from. Two live games on one channel and
     *    nothing we're sure of: no game, rather than the wrong score.
     * Streams from your sports add-ons belong to their game, so they count as that game too.
     * A channel found through its guide or its network drops the game once its guide has had
     * something else entirely on for a while (Saturday Night Live after the game was matched).
     */
    private fun rebuildLiveScores() {
        val evs = events.value.associateBy { it.id }
        val perChannel = HashMap<String, MutableList<Pair<SportsEvent, ChannelMatch>>>()
        val now = System.currentTimeMillis()
        val guideNow = now - guideShiftMs.value
        val shows = liveRepo.programs.value
        fun somethingElseOn(ev: SportsEvent, m: ChannelMatch): Boolean {
            if (m.how !is MatchReason.Guide && m.how !is MatchReason.ListedByEspn) return false
            val p = shows[m.channel.key]?.firstOrNull { guideNow >= it.startMs && guideNow < it.stopMs } ?: return false
            // A game often runs past its slot in the guide: give it a while before believing the guide.
            if (guideNow - p.startMs < OVERRUN_GRACE_MS) return false
            return !SportsMatcher.couldBeGame(ev, p)
        }
        fun collect(all: Map<String, List<ChannelMatch>>) {
            for ((id, list) in all) {
                val ev = evs[id] ?: continue
                if (ev.state != GameState.LIVE) continue
                list.forEach { m -> if (m.score > 0 && !somethingElseOn(ev, m)) perChannel.getOrPut(m.channel.key) { ArrayList() } += ev to m }
            }
        }
        collect(_matches.value)
        collect(_addonLive.value)
        val out = HashMap<String, SportsEvent>()
        val cards = HashMap<String, SportsEvent>()
        for ((key, found) in perChannel) {
            val sure = found.filter { it.second.sure }
            val likely = found.filter { it.second.score >= LIKELY_SCORE }
            val ev = when {
                sure.isNotEmpty() -> sure.maxByOrNull { it.second.score }?.first
                likely.isNotEmpty() -> likely.takeIf { l -> l.map { it.first.id }.distinct().size == 1 }?.first()?.first
                found.map { it.first.id }.distinct().size == 1 -> found.first().first
                else -> null
            } ?: continue
            cards[key] = ev
            if (ev.hasScore) out[key] = ev
        }
        // The game you picked on this channel wins: you told us what it's showing.
        SportsLive.picked.value?.let { (key, id) ->
            val ev = evs[id]?.takeIf { it.state == GameState.LIVE } ?: return@let
            cards[key] = ev
            if (ev.hasScore) out[key] = ev else out.remove(key)
        }
        SportsLive.byChannel.value = out
        SportsLive.cardByChannel.value = cards
        findMovedOn(evs, now, guideNow)
    }

    /**
     * A channel found for a game that's still on, whose own listing is over and whose guide now has something else
     * entirely ("WTGL Golf" after the basketball): it goes after the game's other channels.
     */
    private fun findMovedOn(evs: Map<String, SportsEvent>, now: Long, guideNow: Long) {
        val over = HashMap<String, List<ChannelMatch>>()
        for ((id, list) in _matches.value) {
            if (evs[id]?.state != GameState.LIVE) continue
            val ended = list.filter { m -> m.score < 150 && m.program?.let { it.stopMs + OVERRUN_GRACE_MS <= now } == true }
            if (ended.isNotEmpty()) over[id] = ended
        }
        val onNow = if (over.isEmpty()) emptyMap() else
            sportsCatching { guideDb.currentProgramsAt(guideNow, over.values.flatten().map { it.channel.key }.distinct()) }.getOrDefault(emptyMap())
        _movedOn.value = over.mapValues { (id, list) ->
            list.filter { m -> onNow[m.channel.key]?.let { !SportsMatcher.couldBeGame(evs.getValue(id), it) } == true }
                .mapTo(HashSet()) { it.channel.key }
        }.filterValues { it.isNotEmpty() }
    }

    /**
     * Score Delay: held-back changes show when they're due, scores elsewhere in the app follow
     * what the Sports page shows, and Scoring Alerts go off when the delayed score moves.
     */
    private fun watchDelayedScores() {
        scope.launch {
            scoreDelay.nextChangeAt.collectLatest { at ->
                if (at == null) return@collectLatest
                delay((at - System.currentTimeMillis()).coerceAtLeast(0L) + 50L)
                delayTick.value++
            }
        }
        scope.launch {
            var before: Map<String, SportsEvent> = emptyMap()
            events.collect { list ->
                val now = list.associateBy { it.id }
                if (scoreDelayMs.value > 0 && before.isNotEmpty()) {
                    runCatching { rebuildLiveScores() }
                    list.filter { ev -> SportsScoreDelay.alertChanged(before[ev.id], ev) }
                        .groupBy { it.leagueId }
                        .forEach { (leagueId, changed) ->
                            val league = SportsCatalog.league(leagueId) ?: return@forEach
                            if ((alertsQuietUntil[leagueId] ?: 0L) > System.currentTimeMillis()) return@forEach
                            noticeScoring(league, changed.mapNotNull { before[it.id] }, changed)
                        }
                }
                before = now
            }
        }
    }

    /**
     * A team you follow (or a game you asked alerts for) scored, or its game just finished:
     * tell the app (Scoring Alerts; full time comes with the final score).
     */
    private fun noticeScoring(league: League, before: List<SportsEvent>, after: List<SportsEvent>) {
        val f = follows.value
        val alerts = settings.value.scoringAlerts
        val leagues = settings.value.leagueAlerts
        val picked = f.alertGames.mapTo(HashSet()) { it.eventId }
        if (!alerts && picked.isEmpty()) return
        val old = before.associateBy { it.id }
        for (ev in after) {
            val prev = old[ev.id] ?: continue
            val chosen = ev.id in picked
            fun mine(teamId: String) = alerts && f.alertsFor(league.id, teamId, leagues)
            // Full time: once, as the game goes from live to finished.
            if (ev.state == GameState.POST && prev.state == GameState.LIVE) {
                if (ev.hasScore && (chosen || ev.sides.any { mine(it.team.id) })) {
                    val side = ev.sides.firstOrNull { mine(it.team.id) } ?: ev.sides.firstOrNull() ?: continue
                    SportsLive.alert(SportsAlert(ev, side.team, league, final = true))
                }
                continue
            }
            if (ev.state != GameState.LIVE || !ev.hasScore) continue
            if (!prev.hasScore) continue
            for (side in ev.sides) {
                if (!chosen && !(alerts && f.everyScoreAlertsFor(league, side.team.id, leagues))) continue
                val was = prev.sides.firstOrNull { it.team.id == side.team.id }?.score?.toDoubleOrNull() ?: continue
                val nowScore = side.score?.toDoubleOrNull() ?: continue
                if (nowScore > was) SportsLive.alert(SportsAlert(RugbyLive.fix(ev, rugbyLive.value, System.currentTimeMillis()), side.team, league))
            }
        }
    }

    // ------------------------------------------------------------------ teams, details

    private val teamCache = HashMap<String, List<TeamInfo>>()

    /** A league's teams (for Pick Your Teams): saved for a week, then fetched again. */
    // ------------------------------------------------------------------ tables

    private val _standings = MutableStateFlow<Map<String, Standings>>(emptyMap())
    /** League tables looked at (or needed for My Sports' row headers), by league id. */
    val standings: StateFlow<Map<String, Standings>> = _standings.asStateFlow()
    /** Leagues without a table (a cup, golf…): when we found out, so they aren't asked again for a while. */
    private val noTable = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val tableLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    /** Whether [league] might have a table (it's asked once; one without is left out after that). */
    fun mayHaveTable(league: League): Boolean {
        if (noTable.containsKey(league.id) && System.currentTimeMillis() - (noTable[league.id] ?: 0L) < 12 * HOUR) return false
        if (tableSupport(league.id) == false) return false
        if (league.guideOnly) return false
        if (league.id.startsWith("tsdb/")) return league.kind != LeagueKind.EVENT
        if (league.espnPath == null) return false
        // International cricket: tours, not a league with a table.
        if (league.espnPath == "cricket/panel") return false
        if (league.kind == LeagueKind.EVENT) return league.sport == Sport.RACING && league.id in RACING_TABLES
        return league.sport !in setOf(Sport.GOLF, Sport.TENNIS, Sport.FIGHTING, Sport.WRESTLING, Sport.DARTS, Sport.SNOOKER)
    }

    /**
     * Leagues for the Tables page, in My Sports' order: your teams' leagues (and the European
     * club competitions they play in), the leagues you follow and the ones on your top bar.
     */
    fun tableLeagues(f: SportsFollows = follows.value): List<League> {
        val ids = LinkedHashSet<String>()
        for (key in SportsRows.rowKeys(f)) {
            when {
                key.startsWith("t:") -> f.teams.firstOrNull { "t:${it.key}" == key }?.let { t ->
                    ids += t.leagueId
                    SportsCatalog.relatedLeagues(t.leagueId).filter { it in EUROPEAN_TABLES }.forEach { ids += it }
                }
                key.startsWith("l:") -> ids += key.removePrefix("l:")
            }
        }
        return ids.mapNotNull { SportsCatalog.league(it) }.filter { mayHaveTable(it) }
    }

    /**
     * [leagueId]'s table: from memory when it's under an hour old ([force]: fetched again),
     * otherwise from ESPN or the nuvio-data file, with recent form and places moved since the
     * last round. Null when the league has no table (or it can't be had right now).
     */
    private suspend fun tsdbTable(league: League, now: Long): Standings? =
        runCatching { SportsTsdbTable.fetch(league)?.let { Standings.parseTsdb(league, it, now) } }.getOrNull()

    // ---- which leagues have a table at all (kept in table_support.json: league -> found or not, and when)

    private class TableSupport(val ok: Boolean, val at: Long)
    private val tableSupportMap = java.util.concurrent.ConcurrentHashMap<String, TableSupport>()
    @Volatile private var tableSupportLoaded = false
    private val TABLE_YES_TTL = 30 * DAY
    private val TABLE_NO_TTL = 7 * DAY

    /** Reads table_support.json once (on a background thread: [start] and [standings] call it). */
    private fun loadTableSupport() {
        if (tableSupportLoaded) return
        synchronized(tableSupportMap) {
            if (tableSupportLoaded) return
            runCatching {
                val f = File(dir, "table_support.json")
                if (f.exists()) {
                    val o = org.json.JSONObject(f.readText())
                    for (k in o.keys()) o.optJSONObject(k)?.let { e -> tableSupportMap[k] = TableSupport(e.optBoolean("ok"), e.optLong("at")) }
                }
            }
            tableSupportLoaded = true
        }
    }

    private fun markTable(leagueId: String, ok: Boolean) {
        val old = tableSupportMap[leagueId]
        val now = System.currentTimeMillis()
        // Rewritten only when the answer changed or is getting old (not on every table read).
        if (old != null && old.ok == ok && now - old.at < DAY) return
        tableSupportMap[leagueId] = TableSupport(ok, now)
        runCatching {
            val o = org.json.JSONObject()
            tableSupportMap.forEach { (k, v) -> o.put(k, org.json.JSONObject().put("ok", v.ok).put("at", v.at)) }
            File(dir, "table_support.json").writeText(o.toString())
        }
    }

    /**
     * Whether [leagueId] has a table, as last found on this TV: true (it had one in the last month), false (neither ESPN nor
     * TheSportsDB had one in the last week), null (not known yet). From memory only, so it's safe while drawing.
     */
    fun tableSupport(leagueId: String): Boolean? {
        val e = tableSupportMap[leagueId] ?: return null
        val age = System.currentTimeMillis() - e.at
        return if (e.ok) (if (age < TABLE_YES_TTL) true else null) else (if (age < TABLE_NO_TTL) false else null)
    }

    /** A league page asks once whether its league has a table (the answer also fills the table for the Table page). */
    suspend fun checkTable(leagueId: String): Boolean {
        withContext(Dispatchers.IO) { loadTableSupport() }
        tableSupport(leagueId)?.let { return it }
        val league = SportsCatalog.league(leagueId) ?: return false
        if (!mayHaveTable(league)) return false
        return standings(leagueId) != null
    }

    suspend fun standings(leagueId: String, force: Boolean = false): Standings? = withContext(Dispatchers.IO) {
        standingsRead(leagueId, force).also { st ->
            if (st != null) markTable(leagueId, true)
            else if (noTable.containsKey(leagueId)) markTable(leagueId, false)
        }
    }

    private suspend fun standingsRead(leagueId: String, force: Boolean): Standings? = withContext(Dispatchers.IO) {
        loadTableSupport()
        val league = SportsCatalog.league(leagueId) ?: return@withContext null
        val lock = tableLocks.getOrPut(leagueId) { kotlinx.coroutines.sync.Mutex() }
        lock.lock()
        try {
            val now = System.currentTimeMillis()
            _standings.value[leagueId]?.let { if (!force && now - it.fetchedAt < HOUR) return@withContext it }
            if (!mayHaveTable(league)) return@withContext null
            val file = File(dir, "table_${safe(leagueId)}.json")
            val raw = runCatching {
                if (leagueId.startsWith("tsdb/")) SportsReply.of(feeds.footballLeagueRaw(leagueId.removePrefix("tsdb/")))
                else feeds.standingsRaw(Standings.espnUrl(league) ?: return@withContext null)
            }.getOrElse { e ->
                Log.w(TAG, "Table for $leagueId failed: ${describe(e)}")
                // No connection: the last copy (it says how old it is on the page).
                val old = runCatching { file.takeIf { it.exists() }?.let { SportsReply.of(it).splitLine() } }.getOrNull()
                // ESPN answered with an error (HTTP 400 for the leagues it has no table for) and there is no copy: TheSportsDB's table.
                if (old == null) tsdbTable(league, now)?.let { st -> _standings.update { it + (leagueId to st) }; return@withContext st }
                // ESPN said plainly it has no table (HTTP 400/404, or no table in the other feeds) and TheSportsDB has none
                // either: remembered, so the table isn't offered and asked for again and again (it used to wait forever).
                if (old == null && _standings.value[leagueId] == null) {
                    val msg = e.message.orEmpty()
                    if (msg == "no table" || msg.startsWith("HTTP 400") || msg.startsWith("HTTP 404")) noTable[leagueId] = now
                }
                val at = old?.first?.toLongOrNull() ?: return@withContext _standings.value[leagueId]
                return@withContext (parseTable(league, old.second, at) ?: _standings.value[leagueId])
                    ?.also { st -> _standings.update { it + (leagueId to st) } }
            }
            var table = parseTable(league, raw, now)
            if (table == null) {
                // ESPN has no rows for this league: TheSportsDB's table, when it has one.
                tsdbTable(league, now)?.let { st -> _standings.update { it + (leagueId to st) }; return@withContext st }
                noTable[leagueId] = now
                return@withContext null
            }
            runCatching { raw.saveTo(file, "$now\n") }
            // Form (the last five as squares): ESPN's tables don't have it, so it comes from the last
            // six weeks' results (one request).
            if (table.kind != StandingsKind.RACING && table.source == "ESPN") {
                val recent = known.value.filter { it.leagueId == leagueId }
                val past = runCatching {
                    val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
                    SportsFeeds.parseScoreboard(league, feeds.scoreboardRaw(league, fmt.format(now - 42 * DAY), fmt.format(now)))
                }.getOrDefault(emptyList())
                table = Standings.withForm(table, Standings.formFrom((past + recent).distinctBy { it.espnId ?: it.id }, leagueId))
            }
            // Team colours for the rows: the league's team list (kept for a week), else games we know.
            if (table.kind != StandingsKind.RACING) {
                val listed = if (league.espnPath != null) runCatching { leagueTeams(league) }.getOrDefault(emptyList()).associateBy { it.id } else emptyMap()
                val fam = SportsCatalog.teamFamily(leagueId)
                val seen = HashMap<String, TeamInfo>()
                if (listed.size < table.groups.sumOf { it.rows.size }) known.value.forEach { ev ->
                    ev.sides.forEach { sd -> if (sd.team.color != null && SportsCatalog.teamFamily(sd.team.leagueId) == fam) seen.putIfAbsent(sd.team.id, sd.team) }
                }
                table = table.copy(groups = table.groups.map { g ->
                    g.copy(rows = g.rows.map { r ->
                        val t = listed[r.id]?.takeIf { it.color != null || it.altColor != null } ?: seen[r.id]
                        if (t == null) r else r.copy(color = t.color, altColor = t.altColor, logo = r.logo ?: t.logo)
                    })
                })
            }
            // Places moved since the last round (remembered on this TV).
            val mem = File(dir, "table_moves_${safe(leagueId)}.json")
            val (moved, save) = Standings.withChanges(table, runCatching { mem.takeIf { it.exists() }?.readText() }.getOrNull())
            runCatching { mem.writeText(save) }
            _standings.update { it + (leagueId to moved) }
            moved
        } finally {
            lock.unlock()
        }
    }

    private fun parseTable(league: League, raw: SportsReply, at: Long): Standings? = runCatching {
        if (league.id.startsWith("tsdb/")) Standings.parseTsdb(league, raw.toString(), at, context) else Standings.parseEspn(league, raw, at, context)
    }.getOrNull()?.takeIf { s -> s.groups.any { it.rows.isNotEmpty() } }

    /** The tables My Sports' row headers need ("2nd in Premier League"): your teams' own leagues. */
    suspend fun loadTeamTables() {
        val ids = follows.value.teams.map { it.leagueId }.distinct()
        for (id in ids) {
            val l = SportsCatalog.league(id) ?: continue
            if (!mayHaveTable(l)) continue
            runCatching { standings(id) }
        }
    }

    /**
     * A team as the app knows it (colours and logo from its league's team list), for a row of a
     * table: so following it from the table is the same as following it anywhere else.
     */
    fun teamFor(leagueId: String, row: StandingsRow): TeamInfo {
        val league = SportsCatalog.league(leagueId)
        val info = league?.let { l -> (synchronized(teamCache) { teamCache[l.id] } ?: cachedTeams(l)).firstOrNull { it.id == row.id } }
            ?: tsdbTeams[leagueId]?.firstOrNull { it.id == row.id }
            ?: known.value.asSequence().flatMap { it.sides.asSequence() }.map { it.team }
                .firstOrNull { it.id == row.id && SportsCatalog.teamFamily(it.leagueId) == SportsCatalog.teamFamily(leagueId) }
        return info?.copy(leagueId = leagueId, logo = info.logo ?: row.logo)
            ?: TeamInfo(leagueId, row.id, row.shortName, row.name, row.abbr, null, null, null, row.logo)
    }

    /**
     * A team's games for its card: results and games to come. A followed team's season is
     * already here; another team's is fetched (and kept for an hour, so its games open).
     */
    suspend fun teamGames(team: TeamInfo): List<SportsEvent> = withContext(Dispatchers.IO) {
        val fam = SportsCatalog.teamFamily(team.leagueId)
        fun mine(ev: SportsEvent) = ev.sides.any { it.team.id == team.id && SportsCatalog.teamFamily(it.team.leagueId) == fam }
        val now = System.currentTimeMillis()
        val league = SportsCatalog.league(team.leagueId)
        val followed = follows.value.teams.any { it.leagueId == team.leagueId && it.teamId == team.id }
        val cur = lookedUp.value[team.key]
        val path = league?.espnPath
        if (!followed && league != null && path != null && (cur == null || now - cur.fetchedAt > HOUR)) {
            val raws = ArrayList<Pair<League, SportsReply>>()
            runCatching { feeds.teamScheduleRaw(path, team.id, fixtures = false) }.getOrNull()?.let { raws += league to it }
            if (path.startsWith("soccer/") || league.national) {
                runCatching { feeds.teamScheduleRaw(path, team.id, fixtures = true) }.getOrNull()?.let { raws += league to it }
            }
            if (raws.isNotEmpty()) {
                val list = mergeSchedule(raws)
                // Only a few teams at a time (the most recent ones).
                lookedUp.update { m -> (m + (team.key to LeagueData(list, now, null))).entries.sortedByDescending { it.value.fetchedAt }.take(6).associate { it.key to it.value } }
            }
        }
        known.value.filter(::mine).distinctBy { dedupeKey(it) }.sortedBy { it.startMs }
    }

    suspend fun teams(league: League): List<TeamInfo> = withContext(Dispatchers.IO) {
        if (league.id.startsWith("tsdb/")) {
            if (tsdbTeams[league.id] == null) runCatching { feeds.footballIndexRaw() }.getOrNull()?.let { raw ->
                if (applyTsdbIndex(raw)) {
                    tsdbIndexAt = System.currentTimeMillis()
                    runCatching { File(dir, "tsdb_index.json").writeText(raw) }
                }
            }
            return@withContext tsdbTeams[league.id].orEmpty()
        }
        // Countries: the same list whichever international competition you open (every country
        // ESPN lists in any of them), so England is there even between tournaments.
        if (league.national) {
            val all = LinkedHashMap<String, TeamInfo>()
            for (l in SportsCatalog.leagues.filter { it.national && it.nationalGroup == league.nationalGroup }) {
                leagueTeams(l).forEach { t -> all.putIfAbsent(t.id, if (l.id == league.id) t else t.copy(leagueId = league.id)) }
            }
            return@withContext all.values.sortedBy { it.fullName.lowercase(Locale.ROOT) }
        }
        leagueTeams(league)
    }

    private fun leagueTeams(league: League): List<TeamInfo> {
        synchronized(teamCache) { teamCache[league.id] }?.let { return it }
        if (league.espnPath == null) return emptyList()
        val file = File(dir, "teams_${safe(league.id)}.json")
        val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < 7 * DAY
        val raw = (if (fresh) runCatching { SportsReply.of(file) }.getOrNull() else null)
            ?: runCatching { feeds.teamsRaw(league).also { runCatching { it.saveTo(file) } } }.getOrNull()
            ?: runCatching { SportsReply.of(file) }.getOrNull()
            ?: return emptyList()
        val list = runCatching { SportsFeeds.parseTeams(league, raw) }.getOrDefault(emptyList())
            .sortedBy { (it.location ?: it.fullName).lowercase(Locale.ROOT) }
        if (list.isNotEmpty()) synchronized(teamCache) { teamCache[league.id] = list }
        return list
    }

    /** A game's summary as last asked: when, the score then, its scoring plays and the rest. */
    private class GameSummary(
        val at: Long, val sig: String, val plays: List<ScoringPlay>, val extras: GameExtras,
        /** The game's videos in ESPN's summary (highlights, big plays). */
        val videos: List<SportsVideos.Video> = emptyList()
    )
    // The 50 games last opened; older ones are asked again if opened later.
    private val summaryCache = object : LinkedHashMap<String, GameSummary>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GameSummary>?) = size > SUMMARY_CACHE_SIZE
    }

    /** A summary being fetched right now: the game page asks for its plays and its extras at once, and both share one request. */
    private val summaryInFlight = HashMap<String, kotlinx.coroutines.Deferred<GameSummary?>>()

    /**
     * The game's ESPN summary, one request for the latest scoring and everything under it (team
     * stats, leaders, form, the table…). Asked again after 25 seconds while it's on (straight away
     * when the score changes), otherwise after half an hour.
     */
    private suspend fun summaryFor(ev: SportsEvent): GameSummary? {
        val key = "${ev.id}|${ev.away?.score}-${ev.home?.score}-${ev.state}"
        val job = synchronized(summaryCache) {
            summaryInFlight[key]?.takeIf { it.isActive } ?: scope.async { loadSummary(ev) }.also { d ->
                summaryInFlight[key] = d
                d.invokeOnCompletion { synchronized(summaryCache) { if (summaryInFlight[key] === d) summaryInFlight.remove(key) } }
            }
        }
        return job.await()
    }

    private suspend fun loadSummary(ev: SportsEvent): GameSummary? = withContext(Dispatchers.IO) {
        val league = SportsCatalog.league(ev.leagueId) ?: return@withContext null
        if (league.kind != LeagueKind.TEAMS) return@withContext null
        // TheSportsDB's games: the details the nuvio-data job keeps (finished and live games).
        val tsdbId = if (league.espnPath == null && ev.id.startsWith("tsdb:") && ev.home != null) ev.id.substringAfterLast(':') else null
        val id = ev.espnId ?: tsdbId ?: return@withContext null
        if (league.espnPath == null && tsdbId == null) return@withContext null
        val sig = summarySig(ev)
        val cached = synchronized(summaryCache) { summaryCache[ev.id] }
        if (cached != null && cached.sig == sig && System.currentTimeMillis() - cached.at < (if (ev.state == GameState.LIVE) 25_000 else 30 * MINUTE)) return@withContext cached
        if (tsdbId != null && ev.state == GameState.PRE) return@withContext null
        val root = runCatching {
            if (tsdbId != null) SportsFeeds.tsdbSummary(feeds.tsdbGameRaw(tsdbId), ev) else feeds.summaryJson(league, id, videos = ev.state == GameState.POST)
        }.getOrNull() ?: return@withContext cached
        val plays = if (ev.state == GameState.PRE) emptyList() else runCatching { SportsFeeds.parseSummary(root) }.getOrDefault(emptyList())
        val extras = runCatching { SportsExtras.parse(root, ev, league.sport, context) }.getOrDefault(GameExtras())
        // Highlights are only looked for once a game is over (see lookForVideos): a live game's
        // details are fetched every 30 seconds while watched, so they skip reading the videos.
        val clips = if (tsdbId != null || ev.state != GameState.POST) emptyList() else runCatching { SportsVideos.espn(root) }.getOrDefault(emptyList())
        GameSummary(System.currentTimeMillis(), sig, plays, extras, clips).also { synchronized(summaryCache) { summaryCache[ev.id] = it } }
    }

    /** The game's scoring plays (touchdowns, goals…), when ESPN has them. */
    suspend fun scoringPlays(ev: SportsEvent): List<ScoringPlay> {
        if (ev.state == GameState.PRE) return emptyList()
        return shownPlays(summaryFor(ev), ev)
    }

    /** The scoring plays read before, at this same score, without asking for anything. */
    fun knownPlays(ev: SportsEvent): List<ScoringPlay> {
        if (ev.state == GameState.PRE) return emptyList()
        return shownPlays(synchronized(summaryCache) { summaryCache[ev.id] }?.takeIf { it.sig == summarySig(ev) }, ev)
    }

    private fun shownPlays(summary: GameSummary?, ev: SportsEvent): List<ScoringPlay> {
        val plays = summary?.plays.orEmpty()
        // Score Delay: a play past the score shown waits until that score shows.
        return if (scoreDelayMs.value > 0) SportsScoreDelay.playsUpTo(plays, ev) else plays
    }

    private fun summarySig(ev: SportsEvent) = "${ev.away?.score}-${ev.home?.score}-${ev.state}"

    /** Everything else about the game ESPN has (see [GameExtras]); null when there's nothing to ask. */
    suspend fun gameExtras(ev: SportsEvent): GameExtras? = heldExtras(ev)?.shown

    /**
     * Score Delay: what a live game's details look like while they're held back. [shown] is what
     * may be shown now (null until the details are as old as the delay), [waiting] the newest
     * details (only to know which tabs the game has, never shown) and [readyInMs] how long until
     * something can be shown.
     */
    class HeldExtras(val shown: GameExtras?, val waiting: GameExtras?, val readyInMs: Long)

    suspend fun heldExtras(ev: SportsEvent): HeldExtras? {
        val summary = summaryFor(ev) ?: return null
        val delayMs = scoreDelayMs.value
        if (delayMs <= 0 || ev.state != GameState.LIVE) return HeldExtras(summary.extras, summary.extras, 0L)
        // Score Delay: live stats and win chances as they were that long ago (none until then).
        return synchronized(delayedExtras) {
            val l = delayedExtras.getOrPut(ev.id) { ArrayDeque() }
            if (l.lastOrNull()?.first != summary.at) l.addLast(summary.at to summary.extras)
            val cutoff = System.currentTimeMillis() - delayMs
            while (l.size > 1 && l[1].first <= cutoff) l.removeFirst()
            val oldest = l.first()
            if (oldest.first <= cutoff) HeldExtras(oldest.second, summary.extras, 0L)
            else HeldExtras(null, summary.extras, oldest.first - cutoff)
        }
    }

    /** Score Delay: a live game's extras by when they arrived, oldest first. */
    private val delayedExtras = object : LinkedHashMap<String, ArrayDeque<Pair<Long, GameExtras>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ArrayDeque<Pair<Long, GameExtras>>>?) = size > 12
    }

    // ------------------------------------------------------------------ your choices

    fun updateSettings(transform: (SportsSettings) -> SportsSettings) {
        scope.launch {
            // The change starts from what this profile sees (its own Sports on/off included);
            // saving keeps the shared settings' on/off as the first profile's (see
            // LiveTvPreferences.editSportsSettings).
            val flag = prefs.sportsShowInSidebarNow()
            prefs.editSportsSettings { raw -> transform(SportsSettings.fromJson(raw).copy(showInSidebar = flag)).toJson() }
        }
    }

    fun updateFollows(transform: (SportsFollows) -> SportsFollows) {
        scope.launch {
            prefs.editSportsMine { raw -> transform(SportsFollows.fromJson(raw)).toJson() }
            kick.value++
        }
    }

    fun toggleTeam(team: TeamInfo) = updateFollows { f ->
        val had = f.followedTeam(team)
        if (had != null) f.copy(teams = f.teams - had)
        // Just the team (its league isn't followed with it: following the NFL is a separate choice).
        else f.copy(teams = f.teams + FollowedTeam(team.leagueId, team.id, team.name, team.abbr, team.color, team.logo), setUp = true)
    }

    /** Moves a row of My Sports up ([by] -1) or down (+1). */
    fun moveRow(key: String, by: Int) = updateFollows { f ->
        val keys = SportsRows.rowKeys(f).toMutableList()
        val i = keys.indexOf(key)
        val j = i + by
        if (i < 0 || j !in keys.indices) f
        else {
            keys.add(j, keys.removeAt(i))
            f.copy(order = keys)
        }
    }

    /** A league's own button on the Sports top bar (and its row under My Teams): on or off. */
    fun togglePin(leagueId: String) {
        if (leagueId !in follows.value.pins) showAgain(listOf(leagueId))
        updateFollows { f ->
            if (leagueId in f.pins) f.copy(pins = f.pins - leagueId, unpinned = f.unpinned + leagueId)
            else f.copy(pins = f.pins + leagueId, unpinned = f.unpinned - leagueId, setUp = true)
        }
    }

    /** Following a whole league turns it back on in All Events, if you had turned it off there. */
    private fun showAgain(ids: Collection<String>) {
        if (ids.any { "-$it" in settings.value.hiddenLeagues }) updateSettings { SportsCatalog.withoutOff(ids, it) }
    }

    /** Follows (or stops following) every one of [ids] at once: a whole sport's leagues from the Follow screen. */
    fun setPins(ids: Collection<String>, on: Boolean) {
        if (on) showAgain(ids)
        updateFollows { f ->
            val set = ids.toSet()
            if (on) f.copy(pins = f.pins + ids.filter { it !in f.pins }, unpinned = f.unpinned - set, setUp = true)
            else f.copy(pins = f.pins.filter { it !in set }, unpinned = f.unpinned + set)
        }
    }

    fun toggleLeague(leagueId: String) = updateFollows { f ->
        f.copy(leagues = if (leagueId in f.leagues) f.leagues - leagueId else f.leagues + leagueId, setUp = true)
    }

    fun addWord(word: String) {
        val w = word.trim()
        if (w.length < 3) return
        updateFollows { f -> if (f.words.any { it.equals(w, true) }) f else f.copy(words = f.words + w, setUp = true) }
    }

    fun removeWord(word: String) = updateFollows { f -> f.copy(words = f.words.filterNot { it.equals(word, true) }) }

    fun markSetUp() = updateFollows { it.copy(setUp = true) }

    fun markCardStyleAsked() = updateFollows { it.copy(cardStyleAsked = true) }

    fun isReminded(ev: SportsEvent): Boolean = follows.value.reminders.any { it.eventId == ev.id }

    fun toggleReminder(ev: SportsEvent) = updateFollows { f ->
        if (f.reminders.any { it.eventId == ev.id }) f.copy(reminders = f.reminders.filterNot { it.eventId == ev.id })
        else f.copy(reminders = (f.reminders.filter { it.startMs > System.currentTimeMillis() - 3 * HOUR } + SportsReminder(ev.id, ev.title, ev.startMs)))
    }

    /** This game's reminder: switch to it by itself, or ask (sets a reminder if there wasn't one). */
    fun setAutoSwitch(ev: SportsEvent, on: Boolean) = updateFollows { f ->
        val has = f.reminders.any { it.eventId == ev.id }
        f.copy(reminders = if (has) f.reminders.map { if (it.eventId == ev.id) it.copy(autoSwitch = on) else it }
            else f.reminders + SportsReminder(ev.id, ev.title, ev.startMs, on))
    }

    /** Whether [ev]'s reminder switches by itself: its own choice, else the setting. */
    fun switchesFor(ev: SportsEvent): Boolean =
        follows.value.reminders.firstOrNull { it.eventId == ev.id }?.autoSwitch ?: settings.value.autoSwitch

    /** A reminder that was shown is done, on every profile that had it. */
    fun dropReminder(eventId: String) {
        updateFollows { f -> f.copy(reminders = f.reminders.filterNot { it.eventId == eventId }) }
        scope.launch {
            prefs.editOthersSportsMine { raw ->
                val theirs = SportsFollows.fromJson(raw)
                if (theirs.reminders.none { it.eventId == eventId }) null
                else theirs.copy(reminders = theirs.reminders.filterNot { it.eventId == eventId }).toJson()
            }
        }
    }

    private var othersRead: Pair<List<String>, List<SportsReminder>> = emptyList<String>() to emptyList()

    /** Game reminders set on the other profiles. */
    suspend fun othersReminders(): List<SportsReminder> {
        val raw = prefs.othersSportsMine()
        if (raw != othersRead.first) othersRead = raw to raw.flatMap { SportsFollows.fromJson(it).reminders }.distinctBy { it.eventId }
        return othersRead.second
    }

    /** Score alerts for just this game (its scores and the final result), without following its teams. */
    fun toggleGameAlerts(ev: SportsEvent) = updateFollows { f ->
        val since = System.currentTimeMillis() - ALERT_GAME_KEEP
        if (f.alertGames.any { it.eventId == ev.id }) f.copy(alertGames = f.alertGames.filterNot { it.eventId == ev.id })
        else f.copy(alertGames = f.alertGames.filter { it.startMs > since } + GameAlertPick(ev.id, ev.leagueId, ev.startMs))
    }

    /**
     * Whether this game's scores come as alerts already: a team you follow, with Scoring Alerts on, or a league you follow with its alerts on too.
     * Not for a high-scoring sport's league followed whole (final scores only), so a game there can still be picked.
     */
    fun alertsFromFollows(ev: SportsEvent, f: SportsFollows = follows.value): Boolean =
        settings.value.scoringAlerts && ((settings.value.leagueAlerts && f.followsWholeLeague(ev.leagueId) && SportsCatalog.league(ev.leagueId)?.sport?.leagueAlertsFinalOnly != true) ||
            ev.sides.any { f.followsTeam(ev.leagueId, it.team.id) })

    /**
     * "This is the right channel" for [ev]. With [forNetwork] (one of its networks), also for
     * every game that network has from now on (FOX on your FOX 4K channel, say).
     */
    fun pickChannel(ev: SportsEvent, channelKey: String, forNetwork: String? = null, forTeam: TeamInfo? = null, forLeague: Boolean = false) = updateSettings { s ->
        val keep = s.eventChannels.filterValues { v -> (v.substringAfterLast('|').toLongOrNull() ?: 0L) > System.currentTimeMillis() - 3 * DAY }
        s.copy(
            eventChannels = keep + (ev.id to "$channelKey|${ev.startMs}"),
            networkChannels = if (forNetwork != null) s.networkChannels + (SportsMatcher.networkKey(forNetwork) to channelKey) else s.networkChannels,
            teamChannels = if (forTeam != null) s.teamChannels + (teamChannelKey(ev.leagueId, forTeam.id) to channelKey) else s.teamChannels,
            leagueChannels = if (forLeague) s.leagueChannels + (ev.leagueId to channelKey) else s.leagueChannels,
            blocked = s.blocked - "${ev.id}|$channelKey"
        )
    }.also {
        // Show it on the game straight away (the next channel search keeps it there), and
        // search again now rather than waiting for the guide to finish loading.
        channelStore.allDisplayChannels.value.firstOrNull { it.key == channelKey }?.let { ch ->
            val mine = ChannelMatch(ch, 200, MatchReason.YourPick, null, SportsMatcher.nameQuality(ch.name), false)
            synchronized(gameSearches) {
                channelEdits++
                _matches.update { prev -> prev + (ev.id to (listOf(mine) + prev[ev.id].orEmpty().filter { it.channel.key != channelKey })) }
            }
        }
        pickPending = true
        kickMatch("a channel pick")
    }

    /** "Not this channel" for [ev] (and it stops being used for its network). */
    fun blockChannel(ev: SportsEvent, channelKey: String) = updateSettings { s ->
        s.copy(
            blocked = (s.blocked + "${ev.id}|$channelKey").toList().takeLast(400).toSet(),
            eventChannels = s.eventChannels.filterNot { (id, v) -> id == ev.id && v.substringBeforeLast('|') == channelKey },
            networkChannels = s.networkChannels.filterNot { (n, key) -> key == channelKey && ev.broadcasts.any { SportsMatcher.networkKey(it) == n } },
            teamChannels = s.teamChannels.filterNot { (t, key) -> key == channelKey && ev.sides.any { teamChannelKey(ev.leagueId, it.team.id) == t } },
            leagueChannels = s.leagueChannels.filterNot { (l, key) -> key == channelKey && l == ev.leagueId }
        )
    }.also {
        synchronized(gameSearches) {
            channelEdits++
            _matches.update { prev -> prev[ev.id]?.let { prev + (ev.id to it.filter { m -> m.channel.key != channelKey }) } ?: prev }
        }
        pickPending = true
        kickMatch("a channel pick")
    }

    /** Your channel links: forget one (games of it go back to finding their channel by themselves). */
    fun removeLink(link: ChannelLink) = updateSettings { s ->
        when (link.kind) {
            ChannelLink.Kind.NETWORK -> s.copy(networkChannels = s.networkChannels - link.key)
            ChannelLink.Kind.TEAM -> s.copy(teamChannels = s.teamChannels - link.key)
            ChannelLink.Kind.LEAGUE -> s.copy(leagueChannels = s.leagueChannels - link.key)
            ChannelLink.Kind.GAME -> s.copy(eventChannels = s.eventChannels - link.key)
        }
    }.also {
        synchronized(gameSearches) {
            channelEdits++
            if (link.kind == ChannelLink.Kind.GAME) _matches.update { prev ->
                prev[link.key]?.let { prev + (link.key to it.filter { m -> m.score < 150 }) } ?: prev
            }
        }
        pickPending = true
        kickMatch("a channel pick")
    }

    /**
     * Every channel link you saved, with names to show: networks, teams, leagues and single games
     * (games already over are left out). [channelName] is null for a channel no longer in your playlists.
     */
    fun channelLinks(): List<ChannelLink> {
        val s = settings.value
        val channels = channelStore.allDisplayChannels.value.associateBy({ it.key }, { it.name })
        val games = known.value.associateBy { it.id }
        val teams = HashMap<String, String>()
        follows.value.teams.forEach { teams[teamChannelKey(it.leagueId, it.teamId)] = it.name }
        known.value.forEach { ev -> ev.sides.forEach { side -> teams.putIfAbsent(teamChannelKey(ev.leagueId, side.team.id), side.team.name) } }
        val now = System.currentTimeMillis()
        val out = ArrayList<ChannelLink>()
        s.networkChannels.forEach { (n, key) -> out += ChannelLink(ChannelLink.Kind.NETWORK, n, ChannelLink.networkLabel(n), channels[key]) }
        s.teamChannels.forEach { (t, key) -> out += ChannelLink(ChannelLink.Kind.TEAM, t, teams[t] ?: context.inAppLanguage().getString(R.string.iptv_sports_a_team_id, t.substringAfter('|')), channels[key]) }
        s.leagueChannels.forEach { (l, key) -> out += ChannelLink(ChannelLink.Kind.LEAGUE, l, SportsCatalog.league(l)?.name ?: l, channels[key]) }
        s.eventChannels.forEach { (id, v) ->
            val start = v.substringAfterLast('|').toLongOrNull() ?: 0L
            if (start > now - 6 * HOUR) {
                val ev = games[id]
                val day = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(java.util.Date(start))
                out += ChannelLink(ChannelLink.Kind.GAME, id, (ev?.title ?: context.inAppLanguage().getString(R.string.iptv_sports_a_game)) + ", " + day, channels[v.substringBeforeLast('|')])
            }
        }
        return out.sortedWith(compareBy<ChannelLink> { it.kind.ordinal }.thenBy { it.label.lowercase() })
    }

    fun clearFixes() = updateSettings { it.copy(networkChannels = emptyMap(), eventChannels = emptyMap(), blocked = emptySet(), teamChannels = emptyMap(), leagueChannels = emptyMap()) }

    /** The channel to tune for a reminder or "watch now": the best match, if any. */
    fun bestChannel(eventId: String, requireSure: Boolean = false): ChannelMatch? {
        val settings = settings.value
        if (channelOrder.value.enabled) {
            return matches.value[eventId]?.firstOrNull {
                it.channel.sourceId != SportsAddonSource.SOURCE_ID && (!requireSure || it.sure)
            }
        }
        return visiblePlaylistMatches.value[eventId]?.let { ChannelRegions.regionFirst(it, settings.channelRegion).doubtfulLast() }
            ?.firstOrNull()?.takeIf { !requireSure || it.sure }
    }

    fun channelsForPicker(): List<LiveChannel> = channelStore.allDisplayChannels.value

    /** League Networks: use this channel for the network (saved, and synced with the other Sports settings). */
    fun pickLeagueNetwork(networkId: String, channelKey: String) =
        updateSettings { it.copy(leagueNetworkChannels = it.leagueNetworkChannels + (networkId to channelKey)) }

    /** League Networks: back to the automatic channel. */
    fun resetLeagueNetwork(networkId: String) =
        updateSettings { it.copy(leagueNetworkChannels = it.leagueNetworkChannels - networkId) }

    /**
     * What's on now and what's next on each channel, from the stored guide (however far ahead,
     * so a channel that's only on some nights still says when). Times are shifted by the guide
     * offset. Only the two shows needed are read for each channel: this is asked every minute
     * on a game's page, and it used to read a whole week of listings for up to 40 channels.
     */
    suspend fun nowAndNext(keys: Collection<String>): Map<String, Pair<com.nuvio.tv.livetv.model.EpgProgram?, com.nuvio.tv.livetv.model.EpgProgram?>> =
        withContext(Dispatchers.IO) {
            if (keys.isEmpty()) return@withContext emptyMap()
            val shift = prefs.settings.first().epgOffsetMinutes * MINUTE
            val now = System.currentTimeMillis()
            val listings = runCatching { guideDb.nowNext(now - shift, channels = keys) }
                .recoverCatching { guideDb.range(now - shift, now - shift + 7 * DAY, channels = keys) }
                .getOrDefault(emptyMap())
            keys.associateWith { k ->
                val list = listings[k].orEmpty()
                    .map { p -> if (shift == 0L) p else p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift) }
                    .sortedBy { it.startMs }
                list.firstOrNull { it.isLive(now) } to list.firstOrNull { it.startMs > now }
            }
        }

    // ------------------------------------------------------------------ days

    fun dayStart(offset: Int): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, offset)
    }.timeInMillis

    private fun dayOf(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** ESPN groups games by US Eastern days: yesterday to tomorrow there covers the page's three days. */
    private fun espnRange(now: Long): Pair<String, String> {
        val f = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
        return f.format(java.util.Date(now - DAY)) to f.format(java.util.Date(now + DAY))
    }

    /** The ESPN (US Eastern) dates for yesterday, today and tomorrow. */
    private fun espnDays(now: Long): List<String> {
        val f = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
        return listOf(now - DAY, now, now + DAY).map { f.format(java.util.Date(it)) }
    }

    private fun safe(id: String) = id.replace(NOT_FILE_SAFE, "_")

    companion object {
        private const val TAG = "Sports"
        /** A game card must keep the highlight this long before its replays are looked for. */
        private const val WARM_DELAY_MS = 600L
        /** Replays found this recently aren't asked for again when the game is opened. */
        private const val VOD_FRESH_MS = 10 * 60_000L
        /** Add-on streams of a live game watched outside its page: looked for again after this. */
        private const val LIVE_LOOK_MS = 3 * 60_000L
        /** Official videos found: asked again after half an hour (more get added for a few hours). */
        private const val VIDEO_FRESH_MS = 30 * 60_000L
        /** None found yet: asked again after five minutes. */
        private const val VIDEO_EMPTY_FRESH_MS = 5 * 60_000L
        /** Racing series with a drivers' table on ESPN. */
        private val RACING_TABLES = setOf("racing/f1", "racing/nascar-premier", "racing/nascar-secondary", "racing/nascar-truck", "racing/irl")
        /** Club competitions with a table of their own (the league phase), shown with your team's league. */
        private val EUROPEAN_TABLES = setOf("soccer/uefa.champions", "soccer/uefa.europa", "soccer/uefa.europa.conf")
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private const val SUMMARY_CACHE_SIZE = 50
        /** Sports' first scores round: this long after Home is drawn… */
        /** The other leagues' saved scores: this long after Home is drawn… */
        private const val OTHER_LEAGUES_AFTER_HOME = 180_000L
        /** …or this long after the app started, when Home never shows. */
        private const val OTHER_LEAGUES_FALLBACK = 240_000L
        private const val FIRST_ROUND_AFTER_HOME = 35_000L
        /** …or this long after the app started, when Home never shows. */
        private const val FIRST_ROUND_FALLBACK = 55_000L
        /** The safety-net round: this long after the last one. */
        private const val SAFETY_ROUND = 4 * HOUR
        /** Full channel searches (they read the whole guide) at most this often, except a channel pick. */
        private const val MIN_FULL_MATCH_GAP = 10 * MINUTE
        /** Quick matches (names and networks only) for games' details moving, at most this often. */
        private const val QUICK_MATCH_GAP = 2 * MINUTE
        private const val DAY = 24 * HOUR
        /** A single game's score alerts are dropped this long after it started. */
        private const val ALERT_GAME_KEEP = 12 * HOUR
        /** The page's days run from this many days back to [DAYS_AHEAD] ahead. */
        const val DAYS_AHEAD = 7
        /** How far back followed leagues keep results (for leagues that play every few weeks). */
        const val LEAGUE_BACK_DAYS = 45
        /** Event leagues (races, fight cards, tournaments) keep this many months of results. */
        const val SEASON_MONTHS = 12
        private const val SEASON_KEY = "s|"
        const val DAYS_BACK = 7
        /** Between saved answers when a league was asked one day at a time. */
        private const val RAW_SEP = "\n\u0001\n"
    }
}

/** A team you follow just scored, or its game finished ([final]) (shown for a few seconds wherever you are). */
data class SportsAlert(val event: SportsEvent, val team: TeamInfo, val league: League, val final: Boolean = false, val id: Long = System.nanoTime())

/** Sports data the rest of the app shows: scores on Live TV's info bar, scoring alerts. */
/** A "maybe" channel match good enough to show its game's score when nothing else could be on it. */
private const val LIKELY_SCORE = 52
/** How long a non-sports show must have been on before its channel stops showing a game. */
private const val OVERRUN_GRACE_MS = 15 * 60_000L

object SportsLive {
    val byChannel = MutableStateFlow<Map<String, SportsEvent>>(emptyMap())
    /** Channel key -> the live game on it (with or without a score), for the card on the info panel. */
    val cardByChannel = MutableStateFlow<Map<String, SportsEvent>>(emptyMap())
    /** Channel key to the game picked to watch on it (set by [SportsLaunch.pickGame]). */
    val picked = MutableStateFlow<Pair<String, String>?>(null)
    /** The alert on screen now; others wait their turn (several games can score or finish in one update). */
    val alerts = MutableStateFlow<SportsAlert?>(null)
    private class Watching(val eventId: String?, val goalPopups: Boolean) {
        fun suppresses(alert: SportsAlert): Boolean =
            alert.event.id == eventId || (!goalPopups && !alert.final)
    }
    private var watching: Watching? = null
    private val waiting = ArrayDeque<SportsAlert>()

    /** Suppress alerts for the game on screen, including any already in the queue. */
    internal fun watchGame(eventId: String?, goalPopups: Boolean = true): AutoCloseable = synchronized(waiting) {
        val watch = Watching(eventId, goalPopups)
        watching = watch
        waiting.removeAll(watch::suppresses)
        if (alerts.value?.let(watch::suppresses) == true) alerts.value = waiting.removeFirstOrNull()
        AutoCloseable {
            synchronized(waiting) {
                if (watching === watch) watching = null
            }
        }
    }

    fun alert(a: SportsAlert) = synchronized(waiting) {
        if (watching?.suppresses(a) == true) return@synchronized
        if (alerts.value == null) alerts.value = a else if (waiting.size < 8) waiting.addLast(a)
    }
    /** [a] has been on screen long enough: the next one, if any. */
    fun done(a: SportsAlert) = synchronized(waiting) {
        if (alerts.value == a) alerts.value = waiting.removeFirstOrNull()
    }

    /** Games pinned to the corner (event ids, oldest first). Kept in memory only: a new start clears them. */
    val pins = MutableStateFlow<List<String>>(emptyList())
    /** The full-screen player sets this while its panel, channel list or a menu covers the corner. */
    val pinsHidden = MutableStateFlow(false)
    const val MAX_PINS = 3

    /** Pins or unpins the game; true = it's pinned now. A fourth pin replaces the oldest. */
    fun togglePin(id: String): Boolean {
        val cur = pins.value
        return if (id in cur) {
            pins.value = cur - id
            false
        } else {
            pins.value = (cur + id).takeLast(MAX_PINS)
            true
        }
    }
}
