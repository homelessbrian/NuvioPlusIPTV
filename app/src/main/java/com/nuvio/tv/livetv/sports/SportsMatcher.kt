package com.nuvio.tv.livetv.sports

import androidx.collection.IntList
import androidx.collection.MutableIntList
import com.nuvio.tv.livetv.data.CatchupUrlBuilder
import com.nuvio.tv.livetv.data.EpgDatabase
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.sports.SportsCatalog.hasWord
import com.nuvio.tv.livetv.sports.SportsCatalog.norm
import java.io.File

/**
 * Finds which of your channels show each game, in four ways (best first):
 *  1. your TV guide: a show around kick-off naming both teams (or the event),
 *  2. the channel's own name ("NFL 03: Bears @ Lions", common for event channels),
 *  3. the network ESPN lists (FOX, ESPN, TNT…) with a sports show on at the time,
 *  4. channels you picked yourself with Fix Match (and never the ones you said were wrong).
 * Works for any country: UK users get Sky Sports / TNT Sports from their own guide.
 */
internal class SportsMatcher(
    private val db: EpgDatabase,
    /** Where what was found in the guide is saved, so a restart with the same guide doesn't search it all again. */
    private val dir: File? = null,
    /**
     * Read the optional guide index when its revision, time window and terms cover a query.
     */
    private val sportsTable: Boolean = false,
    /** Diagnostic builds can compare indexed reads against the full guide once per rebuild. */
    private val validateSportsTable: Boolean = false,
    private val indexLimits: SportsChannelIndex.Limits = SportsChannelIndex.Limits(),
    private val lowRam: Boolean = false,
    /** Periodic cooperative checks, outside the innermost text/term comparisons. */
    private val checkpoint: () -> Unit = {}
) {
    private var nativeTextEnabled = true

    /** Other-alphabet team names, chosen by what the guide and channel list are written in. */
    private var foreign = SportsForeignNames.NONE
    private var foreignRevision = 0L
    private var guideScripts: Set<Character.UnicodeScript> = emptySet()
    private var channelScripts: Set<Character.UnicodeScript> = emptySet()

    /** [channels] null: the ones of the last search. */
    private fun chooseLanguages(channels: List<LiveChannel>?) {
        val revision = db.revision()
        if (revision != foreignRevision || revision == 0L) {
            val seen = HashSet<Character.UnicodeScript>()
            var read = 0
            db.forEachChannelTitle { title ->
                if (++read % 1000 == 0) checkpoint()
                SportsForeignNames.scriptsIn(title, seen)
            }
            guideScripts = seen
            foreignRevision = revision
        }
        if (channels != null) channelScripts = HashSet<Character.UnicodeScript>().also { seen ->
            channels.forEach { SportsForeignNames.scriptsIn(it.name, seen) }
        }
        foreign = SportsForeignNames.of(guideScripts + channelScripts)
    }

    /** [termsFor], with what the teams and the competition are called in the guide's other languages. */
    private fun termsInGuideLanguages(ev: SportsEvent): Terms {
        val terms = termsFor(ev)
        val league = SportsCatalog.league(ev.leagueId) ?: return terms
        val away = ev.away?.takeIf { terms.twoTeams }?.let { foreign.team(it.team, league) }
        val home = ev.home?.takeIf { terms.twoTeams }?.let { foreign.team(it.team, league) }
        return terms.with(away, home, foreign.league(league.id))
    }

    /** A reference run uses the identical pipeline with the managed text path. */
    internal constructor(db: EpgDatabase, dir: File?, sportsTable: Boolean, checkpoint: () -> Unit,
        nativeTextEnabled: Boolean) : this(db = db, dir = dir, sportsTable = sportsTable, checkpoint = checkpoint) {
        this.nativeTextEnabled = nativeTextEnabled
    }

    class Input(
        val events: List<SportsEvent>,
        /** Channels you can see (not hidden, not locked). */
        val channels: List<LiveChannel>,
        /** Channel key -> picture quality seen ("4K", "FHD", "HD", "SD"). */
        val quality: Map<String, String>,
        /** Your guide time shift (Live TV settings), in ms: the database keeps the guide's own times. */
        val shiftMs: Long,
        val settings: SportsSettings,
        val now: Long,
        /** Nobody is on the Sports page: take short breaks while reading the guide so the box stays smooth. */
        val gentle: Boolean = false,
        /** Show name, network and user picks promptly while the full guide search runs. */
        val readGuide: Boolean = true,
        /**
         * Keep (and save) what this search found per half-hour for the next one. False for a search of
         * a single game: its few half-hours would replace the full search's, so the next full search
         * had nothing to reuse.
         */
        val cacheSlots: Boolean = true,
        /** Networks are only looked at for games starting before this (quick channels: games on now or soon; names are looked for in every game). */
        val networksUntil: Long = Long.MAX_VALUE,
        /** A requested game searches the guide even when it already has a channel link. */
        val requestedGames: Set<String> = emptySet(),
        /** Search just this game. Other events supply context to distinguish overlapping tournaments. */
        val onlyGame: String? = null,
        val exclusions: SportsGuideTitleExclusions = SportsGuideTitleExclusions.Empty,
        /** Your channel order (Backups & Game Channels): which channels a game keeps when it has too many. */
        val channelSort: SportsChannelSort = SportsChannelSort(),
        /** [channels] by key, when the caller already has it (saves building another one each search). */
        val byKey: Map<String, LiveChannel>? = null
    )

    /** One guide find from step 1, kept to be used again while the guide and the half-hour's games stay the same. */
    private class SlotFind(val eventId: String, val key: String, val score: Int, val how: MatchReason, val program: EpgProgram)
    private class SlotCache(
        val key: Long,
        val revision: Long?,
        val channelFingerprint: Long,
        val shiftMs: Long,
        val slots: Map<Long, List<SlotFind>>,
    )
    @Volatile private var slotCache: SlotCache? = null
    /** The saved copy has been looked at (once per app start), and which cache it holds. */
    @Volatile private var slotsLoaded = false
    @Volatile private var savedSlotsKey = 0L

    /** What step 1's result for a half-hour depends on: its games (who, when, where) and the words looked for. */
    private fun slotSignature(gs: GuideSlot, discIds: Set<String>): Long {
        var h = gs.fromMs * 31 + gs.toMs
        h = h * 31 + gs.minStopMs
        for (ev in gs.slot.sortedBy { it.id }) {
            h = h * 31 + ev.id.hashCode(); h = h * 31 + ev.startMs; h = h * 31 + ev.title.hashCode()
            h = h * 31 + ev.leagueId.hashCode(); h = h * 31 + (ev.subtitle?.hashCode() ?: 0)
            for (sd in ev.sides) { h = h * 31 + sd.team.id.hashCode(); h = h * 31 + sd.team.name.hashCode(); h = h * 31 + sd.team.fullName.hashCode() }
            if (ev.id in discIds) h = h * 31 + 7
        }
        for (w in gs.words.sorted()) h = h * 31 + w.hashCode()
        return h
    }

    /** [summary]: a line for the report, put together only when somebody reads it (it goes through every channel name). */
    class Result(val matches: Map<String, List<ChannelMatch>>, summary: () -> String) {
        val summary: String by lazy(summary)
    }

    private class Found(val key: String, var score: Int, var how: MatchReason, var program: EpgProgram?)

    /** Disc golf is its own sport: its events keep their matches, and no other event takes its shows. */
    private fun isDiscGolf(ev: SportsEvent): Boolean =
        hasWord(norm(ev.title), "disc golf") || ev.leagueId.contains("disc", ignoreCase = true)

    /** Runs [block] over the channels (in list order) whose name has one of [tokens] as a word. */
    private inline fun forNamed(
        index: Map<String, IntList>,
        tokens: Set<String>,
        names: List<Pair<LiveChannel, String>>,
        hits: java.util.BitSet,
        block: (LiveChannel, String) -> Unit
    ) {
        hits.clear()
        for (tok in tokens) index[tok]?.forEach { hits.set(it) }
        var i = hits.nextSetBit(0)
        var visited = 0
        while (i >= 0) {
            if (visited++ % 256 == 0) checkpoint()
            val (ch, nn) = names[i]
            block(ch, nn)
            i = hits.nextSetBit(i + 1)
        }
    }

    /** Channel names worked out once per channel list and kept between searches (they rarely change). */
    private class NameData(
        val fingerprint: Long,
        val names: List<Pair<LiveChannel, String>>,
        val tokenIndex: Map<String, IntList>,
        val discNames: Set<String>
    )
    @Volatile private var nameData: NameData? = null

    // Name tokens and staged inputs are disposable. Keep the ordered slot/day
    // results: their disk write may not have completed, and exclusions reuse them.
    @Synchronized
    internal fun releaseIndexes() {
        nameData = null
        tableRequest = null
        sportyWords.clear()
    }

    private fun nameData(channels: List<LiveChannel>): NameData {
        checkpoint()
        // The channel list is rebuilt for every search, so it's recognised by its contents.
        var fp = channels.size.toLong()
        for (ch in channels) fp = fp * 31 + ch.key.hashCode() * 17L + ch.name.hashCode()
        nameData?.let { if (it.fingerprint == fp) return it }
        SportsCatalog.folds // Many names have signs or raised letters: cleaned up the quick way.
        // Separator "channels" ("##### USA SPORTS #####", "==== UK ====") are never a game's channel.
        // No minimum length any more: short real names ("FS1", "TNT", "TSN1", "ESPN") used to be
        // dropped here and could never be found by channel-name or network matching. isBanner()
        // alone still catches separator rows (it needs a run of symbols, or mostly-symbol text).
        val names = channels.mapIndexedNotNull { i, ch ->
            if (i % 256 == 0) checkpoint()
            if (isBanner(ch.name)) null
            else ch to norm(SportsSchools.sayWhose(ch.name).replace("+", " plus ").replace("@", " at "))
        }
        // Channel names by word, so a game's channels are found without going through every channel.
        val tokenIndex = HashMap<String, MutableIntList>()
        for (i in names.indices) {
            if (i % 256 == 0) checkpoint()
            // Walked in place: splitting each name allocated lists for every channel on the playlist.
            val nn = names[i].second
            var start = 0
            while (start < nn.length) {
                if (nn[start] == ' ') { start++; continue }
                var end = nn.indexOf(' ', start)
                if (end < 0) end = nn.length
                val positions = tokenIndex.getOrPut(nn.substring(start, end)) { MutableIntList(1) }
                // Channels are indexed in order, so a repeated word can only repeat the last position.
                if (positions.isEmpty() || positions.last() != i) positions.add(i)
                for (stem in SportsScripts.stems(nn.substring(start, end))) {
                    val stemmed = tokenIndex.getOrPut(stem) { MutableIntList(1) }
                    if (stemmed.isEmpty() || stemmed.last() != i) stemmed.add(i)
                }
                start = end + 1
            }
        }
        val discNames = names.filter { (_, nn) -> hasWord(nn, "disc golf") }.mapTo(HashSet()) { it.first.key }
        return NameData(fp, names, tokenIndex, discNames).also {
            synchronized(this) {
                checkpoint()
                nameData = it
            }
        }
    }

    /**
     * [onUrgent]: when given, the half-hours of games on now (or starting within a quarter of an
     * hour) are read from the guide first and what the guide has for those games is handed over
     * straight away, before the rest of the day is searched. Only the guide's channels: channel
     * names, networks and your own picks come with the full result.
     */
    fun match(input: Input, onUrgent: ((Map<String, List<ChannelMatch>>) -> Unit)? = null): Result {
        checkpoint()
        val byKey = input.byKey ?: input.channels.associateBy { it.key }
        val preference = preferenceRank(input.settings)
        // Sorting calls the same rank repeatedly across networks and games. Use object
        // identity so two copies of a key with different display metadata stay distinct.
        val ranks = java.util.IdentityHashMap<LiveChannel, Int>()
        fun rank(ch: LiveChannel): Int = ranks.getOrPut(ch) { preference(ch) }
        // A provider's channel can match many games. Parse its label once for this pass,
        // including channels whose names contain no quality information.
        val qualities = HashMap<String, SportsReportedQuality>()
        fun quality(ch: LiveChannel) = qualities.getOrPut(ch.key) {
            sportsMatchQuality(ch.name, input.quality[ch.key]) ?: UNKNOWN_QUALITY
        }
        val tStart = System.currentTimeMillis()
        val nd0 = nameData(input.channels)
        val names = nd0.names
        val tokenIndex = nd0.tokenIndex
        val discNames = nd0.discNames
        val discIds = input.events.filter { isDiscGolf(it) }.mapTo(HashSet()) { it.id }
        val found = HashMap<String, HashMap<String, Found>>()
        fun add(eventId: String, key: String, score: Int, how: MatchReason, program: EpgProgram?) {
            if (key !in byKey || score <= 0 || (program != null && input.exclusions.matches(program.title))) return
            val m = found.getOrPut(eventId) { HashMap() }
            val cur = m[key]
            if (cur == null || score > cur.score) m[key] = Found(key, score, how, program ?: cur?.program)
            else if (cur.program == null && program != null) cur.program = program
        }

        // Race weekends now carry each session's own time, but are still named only by the
        // competition ("Formula 1", "Grand Prix"), so they're matched the same careful way.
        fun raceWeekend(ev: SportsEvent) = ev.source == EventSource.ESPN &&
            SportsCatalog.league(ev.leagueId)?.let { it.kind == LeagueKind.EVENT && it.sport == Sport.RACING } == true
        // Their ids: with no start time of their own, only a show that names the competition ("Formula 1",
        // "Grand Prix"…) counts, not one that merely shares a word or two with the title ("United States").
        val noStart = HashSet<String>()
        val events = input.events.mapNotNull { ev ->
            val start = SportsMatchingEvents.startMs(ev, input.now)
                ?: if (ev.id in input.requestedGames) ev.startMs else return@mapNotNull null
            (if (start == ev.startMs) ev else ev.copy(startMs = start))
                .also { if (!ev.hasTime || raceWeekend(ev)) noStart.add(ev.id) }
        }
        val contextEvents = events.filter { SportsMatchingEvents.inWindow(it, input.now) || it.id in input.requestedGames }
        val wanted = contextEvents.filter { (input.onlyGame == null || it.id == input.onlyGame) && it.state != GameState.OFF }
        // A channel you picked yourself shows straight away, however far off the game is (the
        // search above only looks a couple of days ahead).
        val byId = events.filter { (input.onlyGame == null || it.id == input.onlyGame) &&
            (SportsMatchingEvents.eligible(it, input.settings, input.now) || (it.id in input.requestedGames && it.state != GameState.OFF))
        }.associateBy { it.id }
        var byGuide = 0; var byName = 0; var byNetwork = 0

        // Shows found in the guide already know their channels.
        val guideWanted = contextEvents.filter { it.source == EventSource.GUIDE && it.id !in input.requestedGames }
        guideWanted.filter { input.onlyGame == null || it.id == input.onlyGame }.forEach { ev ->
            ev.guideHits.forEach { (key, p) -> add(ev.id, key, 100, MatchReason.Guide(p.title), p) }
        }
        // A race, show or fight night from a schedule (TheSportsDB's "Portugal Sprint Race") also
        // gets the channels of a guide listing of the same competition that's on air when it
        // starts ("MOTOGP | ROUND 21 | PORTUGAL" on an event channel all day, or TNT Sports 2's
        // coverage): the two cards are one weekend, and the schedule's card used to show none.
        if (guideWanted.isNotEmpty()) {
            val guideByLeague = guideWanted.groupBy { it.leagueId }
            for (ev in wanted) {
                // Explicit searches read current listings; sibling guide cards may still hold old channel links.
                if (ev.id in input.requestedGames || ev.source == EventSource.GUIDE || !ev.hasTime || ev.home != null || ev.away != null) continue
                if (SportsCatalog.league(ev.leagueId)?.kind != LeagueKind.EVENT) continue
                for (g in guideByLeague[ev.leagueId].orEmpty()) for ((key, p) in g.guideHits) {
                    if (ev.startMs >= p.startMs - 15 * MINUTE && ev.startMs < p.stopMs)
                        add(ev.id, key, 95, MatchReason.Guide(p.title), p)
                }
            }
        }

        val teamEvents = wanted.filter { it.source != EventSource.GUIDE || it.id in input.requestedGames }
        // Fights found in the guide ("Boxing : Canelo Alvarez vs. Christian Mbilli") are also looked
        // for by channel name: their event channels ("Canelo v Mbilli") usually have no listings.
        val guideFights = wanted.filter { ev ->
            ev.source == EventSource.GUIDE && ev.id !in input.requestedGames && SportsCatalog.league(ev.leagueId)?.sport == Sport.FIGHTING &&
                SportsCatalog.fightSides(ev.title) != null
        }
        val multiEvents = contextEvents.filter { it.id in noStart && it.source != EventSource.GUIDE }
        chooseLanguages(input.channels)
        val terms = (teamEvents + guideFights + multiEvents).distinctBy { it.id }.associate { ev -> ev.id to termsInGuideLanguages(ev) }
        val fightCards = teamEvents.filter { it.id in input.requestedGames && SportsCatalog.league(it.leagueId)?.sport == Sport.FIGHTING }
            .associate { it.id to UFC_NUMBER.find(norm(it.title))?.groupValues?.get(1) }

        // Tournaments and race weekends running at the same time (several tennis events, two golf
        // tours): a channel or show that just says "Tennis" or "Golf" can't tell them apart.
        // Each one's own words ("basel", "bermuda") pick it out; the competition's words only
        // count when no other event running now uses them.
        val specific: Map<String, Set<String>> = multiEvents.associate { ev ->
            val league = terms[ev.id]?.leagueWords.orEmpty().flatMap { it.split(' ') }.toSet()
            ev.id to norm(ev.title).trim().split(' ')
                .filter { it.length >= 4 && it.any { c -> c.isLetter() } && it !in GENERIC_TOURNAMENT_WORDS && it !in league }
                .toSet()
        }
        val leagueWordUse = HashMap<String, Int>()
        multiEvents.forEach { ev -> terms[ev.id]?.leagueWords.orEmpty().toSet().forEach { leagueWordUse[it] = (leagueWordUse[it] ?: 0) + 1 } }
        fun specificHits(evId: String, text: String) = specific[evId].orEmpty().count { hasWord(text, it) }
        // A word usually too common to tell events apart ("Finals", "Masters") that only one event
        // running now has in its name picks that one out ("WTA Finals" while five other WTA events
        // are on), when the show also names that event's own competition ("WTA", not just "Tennis").
        val ownLeague: Map<String, Set<String>> = multiEvents.associate { ev ->
            ev.id to terms[ev.id]?.leagueWords.orEmpty().filter { w ->
                multiEvents.none { o -> o.leagueId != ev.leagueId && w in terms[o.id]?.leagueWords.orEmpty() }
            }.toSet()
        }
        val titleWordUse = HashMap<String, Int>()
        multiEvents.forEach { ev -> norm(ev.title).trim().split(' ').toSet().forEach { titleWordUse[it] = (titleWordUse[it] ?: 0) + 1 } }
        val rare: Map<String, Set<String>> = multiEvents.associate { ev ->
            ev.id to norm(ev.title).trim().split(' ').filter { it in RARE_TOURNAMENT_WORDS && titleWordUse[it] == 1 }.toSet()
        }
        fun rareHit(evId: String, text: String) =
            rare[evId].orEmpty().any { hasWord(text, it) } && ownLeague[evId].orEmpty().any { hasWord(text, it) }
        /** The competition named by a word only this event uses ("pga tour" while the DP World Tour is on too). */
        fun distinctLeague(evId: String, text: String) = terms[evId]?.leagueWords.orEmpty()
            .any { it != "grand prix" && (leagueWordUse[it] ?: 0) <= 1 && hasWord(text, it) }
        /** The text names another event of the same kind running now ("Vienna" for the Basel tournament). */
        fun namesOther(evId: String, text: String): Boolean {
            val mine = terms[evId]?.leagueWords.orEmpty().toSet()
            return multiEvents.any { o ->
                o.id != evId && terms[o.id]?.leagueWords.orEmpty().any { it in mine } && specificHits(o.id, text) > 0
            }
        }

        // Games whose channel you already linked (this game, its team, its league or one of its
        // networks, on a channel still in your playlists) skip the guide search below: it's the
        // slow part on low-end boxes, and your link decides the channel anyway. Channel names and
        // networks are still checked for them (cheap), so other channels showing it still turn up.
        val linked = teamEvents.filter { ev ->
            val st = input.settings
            fun inList(k: String?) = k != null && k in byKey
            inList(st.eventChannels[ev.id]?.substringBeforeLast('|')) || inList(st.leagueChannels[ev.leagueId]) ||
                (st.teamChannels.isNotEmpty() && ev.sides.any { inList(st.teamChannels[teamChannelKey(ev.leagueId, it.team.id)]) }) ||
                (st.networkChannels.isNotEmpty() && ev.broadcasts.any { inList(st.networkChannels[networkKey(it)]) })
        }.mapTo(HashSet()) { it.id }

        // ---- 1. The guide, a half-hour slot at a time.
        // The guide is read once for all the slots (it used to be searched again for every slot,
        // which on a slower box took minutes); each show is checked against every slot's words as it goes by.
        val guideSlots = teamEvents.filter { input.readGuide && (it.id !in linked || it.id in input.requestedGames) }.groupBy { it.startMs / (30 * MINUTE) }.values.mapNotNull { slot ->
            val slotStart = slot.minOf { it.startMs }
            val slotEnd = slot.maxOf { it.startMs }
            val cardStarts = slot.filter { it.id in fightCards }.map { it.startMs }
            val words = slot.flatMap { ev ->
                val words = terms[ev.id]?.sqlWords.orEmpty()
                if (ev.id in input.requestedGames && ev.source == EventSource.GUIDE) words + norm(ev.title).trim() else words
            }.map { it.trim() }.filter { it.length >= 3 }.toSet()
            if (words.isEmpty()) null
            else GuideSlot(
                slot = slot,
                fromMs = minOf(slotStart - 100 * MINUTE, cardStarts.minOrNull()?.minus(6 * HOUR) ?: Long.MAX_VALUE) - input.shiftMs,
                toMs = maxOf(slotEnd + 70 * MINUTE, cardStarts.maxOrNull()?.plus(6 * HOUR) ?: Long.MIN_VALUE) - input.shiftMs,
                minStopMs = minOf(slotStart + 10 * MINUTE, cardStarts.minOrNull()?.minus(6 * HOUR) ?: Long.MAX_VALUE) - input.shiftMs,
                words = words
            )
        }
        // Half-hours whose games and guide listings haven't changed since the last search:
        // what the guide gave them then still holds, so only new or changed ones
        // (and race weekends / tournaments, which depend on what else is on) are searched. That
        // also covers games that found nothing: they aren't searched again until something changes.
        val guideAt = db.changes
        // The guide's own stamp, kept across restarts: what was found last time (saved) still holds
        // after a restart while the guide is the same.
        val rev = sportsCatching { db.revision() }.getOrNull()
        val cacheKey = ((rev ?: guideAt) * 1_000_003L + nd0.fingerprint) * 31 + input.shiftMs
        if (input.readGuide && !slotsLoaded) {
            slotsLoaded = true
            if (rev != null && slotCache?.key != cacheKey) loadSlots(cacheKey)?.let {
                slotCache = SlotCache(cacheKey, rev, nd0.fingerprint, input.shiftMs, it)
                savedSlotsKey = cacheKey
            }
        }
        val previous = slotCache?.takeIf {
            input.readGuide && it.channelFingerprint == nd0.fingerprint && it.shiftMs == input.shiftMs
        }
        val changedStarts = when {
            previous == null -> null
            previous.key == cacheKey -> emptyList()
            previous.revision != null && rev != null -> db.changedSourceStarts(previous.revision, rev)
            else -> null
        }
        val prevCache = if (changedStarts == null) emptyMap() else previous?.slots.orEmpty()
        val newCache = HashMap<Long, List<SlotFind>>()
        val toScan = ArrayList<GuideSlot>()
        val toScanSig = ArrayList<Long?>()
        var reused = 0
        for (gs in guideSlots) {
            checkpoint()
            val cacheable = gs.slot.none { it.id in noStart || it.id in input.requestedGames }
            val sig = if (cacheable) slotSignature(gs, discIds) else null
            val kept = sig?.let { prevCache[it] }?.takeIf {
                changedStarts.orEmpty().none { range -> range.first < gs.toMs && range.last >= gs.fromMs }
            }
            if (kept != null) {
                kept.forEach { f -> add(f.eventId, f.key, f.score, f.how, f.program) }
                newCache[sig!!] = kept
                reused++
            } else {
                toScan += gs
                toScanSig += sig
            }
        }
        fun channelMatches(eventId: String, m: Map<String, Found>): List<ChannelMatch>? {
            val ev = byId[eventId] ?: return null
            val list = m.values
                .filter { "$eventId|${it.key}" !in input.settings.blocked }
                .mapNotNull { f ->
                    val ch = byKey[f.key] ?: return@mapNotNull null
                    ChannelMatch(
                        channel = ch,
                        score = f.score,
                        how = f.how,
                        program = f.program,
                        quality = quality(ch).label.ifEmpty { null },
                        catchup = if (ch.stalkerRef != null) f.program?.let { CatchupUrlBuilder.isAvailable(ch, it, input.now) } == true
                        else ch.catchup != null && CatchupUrlBuilder.isAvailable(ch.catchup, f.program?.startMs ?: ev.startMs, input.now),
                        // A listing with one of the two teams in it never goes before a channel that names both.
                        doubtful = f.how is MatchReason.Guide && ev.home != null && ev.away != null && f.score <= LONE_TEAM_SCORE
                    )
                }
            if (list.isEmpty()) return null
            // Every channel the guide has for it (FHD/HD/SD copies are folded into one row on the
            // game page, other regions under "+ N from other regions"), so nothing the guide shows
            // is left out. 40 is only a guard against a runaway list; it costs no extra searching.
            val ranked = orderedMatches(list, input.settings.bestChannelFirst, ::rank) { quality(it.channel) }
            val capped = capMatches(ranked, input.channelSort) { quality(it.channel).height }
            // Slot and day caches share compact listings across channels. Resolve a portal ID
            // only for a surviving replay candidate, never for every programme scanned.
            if (capped.none { it.channel.stalkerRef != null }) return capped
            return capped.map { match ->
                val p = match.program
                if (match.channel.stalkerRef == null || p == null || match.catchup) return@map match
                val replay = stalkerReplay(db, match.channel, p.startMs - input.shiftMs,
                    p.stopMs - input.shiftMs, p.title, input.shiftMs, input.now) ?: return@map match
                match.copy(program = replay, catchup = true)
            }
        }
        fun urgent(ev: SportsEvent) = ev.state == GameState.LIVE ||
            (ev.state == GameState.PRE && ev.startMs in (input.now - 15 * MINUTE)..(input.now + 15 * MINUTE))
        // A show's cleaned-up text, worked out once however many half-hours and channels it turns up in
        // (null: studio shows, replays and the like, which never count). Kept by a 64-bit fingerprint of
        // its title, description and category, so the memo holds the results, not the original text.
        val textNone = ShowText("", "", false)
        val channelNames = Names()
        val showTexts = HashMap<Long, ShowText>()
        val showTextLimit = if (lowRam) 4_096 else 150_000
        var cachedTextBytes = 0L
        fun showText(p: EpgProgram): ShowText? {
            val desc = p.description.orEmpty()
            val key = (((p.title.hashCode().toLong() shl 32) or (desc.hashCode().toLong() and 0xFFFFFFFFL)) * 1_000_003L) +
                p.category.orEmpty().hashCode()
            showTexts[key]?.let { return if (it === textNone) null else it }
            var out: ShowText? = null
            // The guide's own label for studio shows and replays, when it has one.
            val cat = norm(p.category.orEmpty())
            if (!(hasWord(cat, "sports non event") || hasWord(cat, "classic sport event"))) {
                // Many guides put the match-up in the episode title ("MLB Baseball" / "Cubs at
                // Cardinals"); it's the first line of the description here: read it with the title.
                val sub = if ('\n' in desc) desc.substringBefore('\n').takeIf { it.length <= 90 } else null
                val nt = norm(SportsSchools.sayWhose(p.title) + (sub?.let { " $it" } ?: ""))
                if (!SportsCatalog.NOT_LIVE_WORDS.any { hasWord(nt, it) }) {
                    val nd = norm(desc)
                    out = ShowText(nt, nd, hasWord(nt, "disc golf") || hasWord(nd, "disc golf"))
                }
            }
            if (showTexts.size < showTextLimit) {
                val bytes = if (lowRam && out != null) 2L * (out.nt.length + out.nd.length) else 0L
                if (cachedTextBytes + bytes <= 2L * 1024 * 1024) {
                    showTexts[key] = out ?: textNone
                    cachedTextBytes += bytes
                }
            }
            return out
        }
        // Live games' half-hours first (a narrow read around now), then the rest of the day.
        val urgentIdx = if (onUrgent == null) emptyList() else toScan.indices.filter { i -> toScan[i].slot.any(::urgent) }
        val passes = if (urgentIdx.isEmpty() || urgentIdx.size == toScan.size) listOf(toScan.indices.toList())
            else listOf(urgentIdx, toScan.indices.filter { it !in urgentIdx })
        for ((passNo, pass) in passes.withIndex()) {
            checkpoint()
            val passSlots = pass.map { toScan[it] }
            var passScanned = true
            val slotHits = sportsCatching { guideHitsBySlot(passSlots, input.gentle, rev) }
                .getOrElse {
                    if (input.onlyGame != null) throw it
                    passScanned = false
                    passSlots.map { emptyList() }
                }
            passSlots.forEachIndexed { slotIndex, gs ->
                checkpoint()
                val slot = gs.slot
                val hits = slotHits[slotIndex]
                val finds = ArrayList<SlotFind>()
                // (Not kept when the guide couldn't be read: nothing found then doesn't mean nothing's there.)
                if (passScanned) toScanSig[pass[slotIndex]]?.let { newCache[it] = finds }
                if (hits.isEmpty()) return@forEachIndexed
                val prepared = hits.mapNotNull { (key, p0) ->
                    val ch = byKey[key] ?: return@mapNotNull null
                    val p = if (input.shiftMs == 0L) p0 else p0.copy(startMs = p0.startMs + input.shiftMs, stopMs = p0.stopMs + input.shiftMs)
                    if (channelNames.fillerOrLoop(ch, p, gameChannels = true)) return@mapNotNull null
                    val text = showText(p) ?: return@mapNotNull null
                    Triple(key, p, text)
                }
                var comparisons = 0
                val usualFrom = slot.minOf { it.startMs } - 100 * MINUTE
                for (ev in slot) {
                    checkpoint()
                    val t = terms[ev.id] ?: continue
                    // What this game's words make of each different show's text (the same show is on many channels).
                    val scores = java.util.IdentityHashMap<ShowText, Int>()
                    for ((key, p, text) in prepared) {
                        if (comparisons++ % 256 == 0) checkpoint()
                        val nt = text.nt
                        val nd = text.nd
                        // Disc golf shows never count for regular golf.
                        if (ev.id !in discIds && text.discGolf) continue
                        val usualTime = p.startMs in usualFrom..(ev.startMs + 60 * MINUTE) && p.stopMs >= ev.startMs + 15 * MINUTE
                        val cardNumber = fightCards[ev.id]
                        val listedCard = if (ev.id in fightCards) UFC_NUMBER.find(nt)?.groupValues?.get(1)
                            ?: UFC_NUMBER.find(nd)?.groupValues?.get(1) else null
                        if (cardNumber != null && listedCard != null && cardNumber != listedCard) continue
                        val sameCard = cardNumber != null && cardNumber == listedCard
                        if (!usualTime && !(ev.id in fightCards && p.startMs in (ev.startMs - 6 * HOUR)..(ev.startMs + 6 * HOUR) &&
                                (sameCard || t.namesBothFighters(nt, nd)))) continue
                        if (ev.id in fightCards && FIGHT_STUDIO_WORDS.any { hasWord(nt, it) }) continue
                        var score = when {
                            sameCard || (ev.source == EventSource.GUIDE && ev.id in input.requestedGames && nt.trim() == norm(ev.title).trim()) -> 100
                            else -> scores[text] ?: t.scoreText(nt, nd).also { scores[text] = it }
                        }
                        // No start time (a race weekend, a tournament): a show on now that names this
                        // event, or the competition when nothing else of its kind is on.
                        if (ev.id in noStart) {
                            val hits = specificHits(ev.id, nt) + specificHits(ev.id, nd)
                            if (!t.namesLeague(nt, nd) && hits < 2) continue
                            when {
                                score > 0 -> Unit
                                hits >= 1 -> score = 88
                                namesOther(ev.id, nt) || namesOther(ev.id, nd) -> continue
                                rareHit(ev.id, nt) -> score = 75
                                distinctLeague(ev.id, nt) || distinctLeague(ev.id, nd) -> score = 70
                                else -> continue
                            }
                        }
                        if (score <= 0) continue
                        // Pre-game shows often start an hour early on the same channel; much earlier or later is less likely the game.
                        if (p.startMs < ev.startMs - 80 * MINUTE || p.startMs > ev.startMs + 25 * MINUTE) score -= 10
                        add(ev.id, key, score, MatchReason.Guide(p.title), p)
                        if (score > 0) finds += SlotFind(ev.id, key, score, MatchReason.Guide(p.title), p)
                    }
                }
            }
            if (passNo == 0 && passes.size > 1 && onUrgent != null) {
                val ids = urgentIdx.flatMap { toScan[it].slot }.filter(::urgent).mapTo(HashSet()) { it.id }
                val early = HashMap<String, List<ChannelMatch>>()
                for (id in ids) found[id]?.let { m -> channelMatches(id, m)?.let { early[id] = it } }
                if (early.isNotEmpty()) sportsCatching { onUrgent(early) }
            }
        }
        // The guide changed while it was being read: keep nothing, search it all next time.
        if (!input.cacheSlots) {
            // A one-game search leaves the full search's saved half-hours alone.
        } else if (input.readGuide && db.changes == guideAt) {
            // Saved when its half-hours changed (or it's for another guide), for the next app start.
            if (rev != null && (savedSlotsKey != cacheKey || newCache.keys != prevCache.keys)) {
                saveSlots(cacheKey, newCache); savedSlotsKey = cacheKey
            }
            slotCache = SlotCache(cacheKey, rev, nd0.fingerprint, input.shiftMs, newCache)
        }
        else if (input.readGuide) { slotCache = null }
        byGuide = found.size
        val tGuide = System.currentTimeMillis()
        // Name and network searches run sequentially within this match.
        val nameHits = java.util.BitSet(names.size)

        // ---- 2. The channel's own name.
        for (ev in teamEvents + guideFights) {
            checkpoint()
            if (ev.state == GameState.POST && ev.startMs < input.now - 5 * HOUR) continue
            val t = terms[ev.id] ?: continue
            val discEvent = ev.id in discIds
            // Only channels whose name has one of the game's words can match: look at those, not
            // all of them (with tens of thousands of channels, every game against every channel took minutes).
            forNamed(tokenIndex, t.anchorTokens(), names, nameHits) { ch, nn ->
                if (!discEvent && ch.key in discNames) return@forNamed
                val card = fightCards[ev.id]
                if (ev.id in fightCards && (FIGHT_STUDIO_WORDS.any { hasWord(nn, it) } ||
                        SportsCatalog.NOT_LIVE_WORDS.any { hasWord(nn, it) })) return@forNamed
                val namedCard = if (card == null) null else UFC_NUMBER.find(nn)?.groupValues?.get(1)
                if (namedCard != null && namedCard != card) return@forNamed
                if (namedCard != null || (t.inName(nn) && !(t.twoTeams && SportsSchools.namesAnotherDay(nn, ev.startMs)))) { add(ev.id, ch.key, 95, MatchReason.ChannelName, null); byName++ }
                // A channel named for the event ("Tennis: Swiss Indoors Basel") or for the competition
                // ("Sky Sports F1") when nothing else of its kind is on.
                else if (ev.id in noStart) {
                    val hits = specificHits(ev.id, nn)
                    when {
                        (hits >= 1 && t.leagueInName(nn)) || hits >= 2 -> { add(ev.id, ch.key, 90, MatchReason.ChannelName, null); byName++ }
                        !namesOther(ev.id, nn) && rareHit(ev.id, nn) -> { add(ev.id, ch.key, 85, MatchReason.ChannelName, null); byName++ }
                        !namesOther(ev.id, nn) && distinctLeague(ev.id, nn) -> { add(ev.id, ch.key, 78, MatchReason.ChannelName, null); byName++ }
                    }
                }
            }
        }

        val tNames = System.currentTimeMillis()

        // ---- 3. The network ESPN lists, with a sports show on at the time.
        val networkEvents = teamEvents.filter { it.broadcasts.isNotEmpty() && it.startMs > input.now - 5 * HOUR && it.startMs <= input.networksUntil }
        val candidates = HashMap<String, List<LiveChannel>>()
        networkEvents.flatMap { it.broadcasts }.map { networkKey(it) }.distinct().forEach { n ->
            val mapped = NETWORKS[n]
            // A network not on the hand-built list is usually a regional sports network (ESPN's
            // broadcasts say "Bally Sports Detroit", "FanDuel Sports Network - Detroit", "NESN",
            // "MSG Network"...). Requiring the whole phrase, as one unit, almost never matches a
            // real channel name; requiring every distinctive word in it (dropping "sports",
            // "network" and the like) does, and needs no per-network brand list to keep working
            // through a rebrand.
            val kept = if (mapped == null) n.split(' ').filter { it.length >= 3 && it !in GENERIC_NETWORK_WORDS } else emptyList()
            // Keep short market codes attached to the brand. Dropping them would select
            // every market, and a separate "ca" could just be a playlist country prefix.
            val words = if (kept.isNotEmpty() && kept.all { it in BROADCAST_BRANDS } && hasWord(" $n ", "sports"))
                listOf(n) else kept
            val pats = mapped ?: (words.ifEmpty { listOf(n).filter { it.length >= 3 } })
            if (pats.isEmpty()) return@forEach
            val not = NETWORK_NOT[n].orEmpty()
            val list = ArrayList<LiveChannel>()
            val anchors = pats.mapNotNull { it.trim().substringBefore(' ').takeIf { w -> w.isNotEmpty() } }.toSet()
            forNamed(tokenIndex, anchors, names, nameHits) { ch, nn ->
                val isMatch = if (mapped != null) pats.any { hasWord(nn, it) } else pats.all { hasWord(nn, it) }
                if (isMatch && not.none { hasWord(nn, it) }) list += ch
            }
            candidates[n] = list
        }
        // What's on now, as text to compare with: worked out once per channel and slot, not again for
        // every game, network and sport word (a network like ESPN is on hundreds of channels, and each
        // was normalised again for each of them: 16 s of a 22 s search on a Shield).
        class NowText(val show: String, val title: String, val disc: Boolean)
        // A late kickoff can still be showing the preceding programme at the first
        // game's check time. Share the lookup only for games with the same kickoff.
        networkEvents.groupBy { it.startMs }.forEach { (kickoff, slot) ->
            checkpoint()
            val nowTexts = HashMap<String, NowText>()
            fun nowTextOf(key: String, p: EpgProgram): NowText = nowTexts.getOrPut(key) {
                val show = norm(p.title + " " + (p.episode ?: ""))
                NowText(show, norm(p.title), hasWord(show, "disc golf"))
            }
            // Whether a channel's show at this kickoff reads as this sport: the same answer for every game
            // of a league, so it's worked out once per league and channel, not again for each game.
            val sportyShows = HashMap<String, HashMap<String, Boolean>>()
            val at = kickoff + 20 * MINUTE
            // Your own channel for a network counts even when no channel is named like it (Sky
            // Sports F1 for "Apple TV"): nothing to look through, but the pick still applies.
            for (ev in slot) for (b in ev.broadcasts) {
                input.settings.networkChannels[networkKey(b)]?.let { key -> add(ev.id, key, 75, MatchReason.YourChannel(b), null) }
            }
            val keys = slot.flatMap { ev -> ev.broadcasts.flatMap { candidates[networkKey(it)].orEmpty() } }.map { it.key }.distinct()
            if (keys.isEmpty()) return@forEach
            val shows = showsOnAt(at - input.shiftMs, keys)
            val onNow = if (input.shiftMs == 0L) shows else shows.mapValues { (_, p) ->
                p.copy(startMs = p.startMs + input.shiftMs, stopMs = p.stopMs + input.shiftMs)
            }
            for (ev in slot) {
                val league = SportsCatalog.league(ev.leagueId) ?: continue
                val sporty = sportyWords.getOrPut(league.id) { (league.guideWords + SPORT_WORDS).map { norm(it).trim() } }
                val sportyShow = sportyShows.getOrPut(league.id) { HashMap() }
                for (b in ev.broadcasts) {
                    val n = networkKey(b)
                    input.settings.networkChannels[n]?.let { key -> add(ev.id, key, 75, MatchReason.YourChannel(b), onNow[key]) }
                    // No start time (a race weekend, a tournament): the network's listing says nothing about what's on now.
                    if (ev.id in noStart) continue
                    val national = n in NATIONAL
                    val reason = MatchReason.ListedByEspn(b)
                    val networkMatches = candidates[n].orEmpty()
                        .mapNotNull { ch ->
                            val p = onNow[ch.key]
                            val nt = p?.let { nowTextOf(ch.key, it) }
                            val score = when {
                                p != null && input.exclusions.matches(p.title) -> 0
                                ev.id !in discIds && nt != null && nt.disc -> 0
                                p == null -> if (keys.size < 400 && national) 45 else 0
                                // The guide says it's a different game: not this one.
                                terms[ev.id]?.otherGame(nt!!.show) == true -> 0
                                sportyShow.getOrPut(ch.key) {
                                    sporty.any { hasWord(nt!!.title, it) } && SportsCatalog.NOT_LIVE_WORDS.none { hasWord(nt!!.title, it) }
                                } ->
                                    if (national) NATIONAL_GUIDE_SCORE else REGIONAL_GUIDE_SCORE
                                else -> 0
                            }
                            if (score > 0) ChannelMatch(ch, score, reason, p, null, false) else null
                        }
                        .sortedWith(
                            compareByDescending<ChannelMatch> { rank(it.channel) }
                                .thenByDescending { quality(it.channel).height }
                                .thenByDescending { quality(it.channel).frameRate }
                        )
                    // Let the same preferences pick survivors of the smaller per-network limit.
                    // Keep copies and alternate providers as backups if one freezes.
                    capMatches(networkMatches, input.channelSort, if (national) 8 else 12) { quality(it.channel).height }
                        .forEach { add(ev.id, it.channel.key, it.score, it.how, it.program); byNetwork++ }
                }
            }
        }

        // ---- 4. Your own fixes: this game, then every game of a team.
        for (ev in byId.values) {
            checkpoint()
            input.settings.eventChannels[ev.id]?.substringBeforeLast('|')?.let { add(ev.id, it, 200, MatchReason.YourPick, null) }
            // Your channel for the whole competition (every Formula 1 round, every PGA Tour event).
            input.settings.leagueChannels[ev.leagueId]?.let { add(ev.id, it, 140, MatchReason.YourChannel(SportsCatalog.league(ev.leagueId)?.name ?: "this competition"), null) }
            if (input.settings.teamChannels.isNotEmpty()) for (side in ev.sides) {
                input.settings.teamChannels[teamChannelKey(ev.leagueId, side.team.id)]?.let { add(ev.id, it, 150, MatchReason.YourChannel(side.team.name), null) }
            }
        }

        val out = HashMap<String, List<ChannelMatch>>()
        for ((eventId, m) in found) channelMatches(eventId, m)?.let { out[eventId] = it }
        val tEnd = System.currentTimeMillis()
        val notes = takeTableNotes()
        checkpoint()
        return Result(out) {
            // Events that run for days (golf, race weekends): what was looked for and found, for the report.
            val multi = teamEvents.filter { it.id in noStart }.joinToString(" | ") { ev ->
                val t = terms[ev.id]
                "${ev.title.take(32)}: looked for ${t?.leagueWords?.joinToString("/")}, " +
                    "channels named like that ${names.count { (_, nn) -> t?.leagueInName(nn) == true }}, channels found (names + guide) ${out[ev.id]?.size ?: 0}"
            }
            "Sports: ${wanted.size} games and events in the next day or so · channels found for ${out.size} " +
                "(guide $byGuide, channel names $byName, networks $byNetwork, ${linked.size} linked games skipped the guide, " +
                "$reused of ${guideSlots.size} half-hours unchanged) · ${input.channels.size} channels searched in " +
                "${(tEnd - tStart) / 1000} s (guide ${(tGuide - tStart) / 1000}, names ${(tNames - tGuide) / 1000}, networks ${(tEnd - tNames) / 1000})" +
                (if (multi.isNotEmpty()) " · multi-day: $multi" else "") + notes
        }
    }

    /** A league's sports words, made matchable once (they never change). */
    private val sportyWords = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    /**
     * The show on at [atMs] (guide time) on each of [keys]: the earliest-starting show that's
     * still on then. Read just the active listing with an indexed lookup. Fall back to the
     * guide's range reader if the query fails.
     */
    private fun showsOnAt(atMs: Long, keys: List<String>): Map<String, EpgProgram> {
        sportsCatching {
            return db.currentProgramsAt(atMs, keys, checkpoint)
        }
        return sportsCatching {
            db.range(atMs, atMs + 1, light = true, channels = keys, checkpoint = checkpoint)
                .mapNotNull { (k, l) -> l.firstOrNull()?.let { k to it } }.toMap()
        }.getOrDefault(emptyMap())
    }

    /**
     * Shows in the guide for sports ESPN doesn't cover (darts, snooker, rugby…) and names you
     * follow: live shows on [dayStart, dayEnd) whose title says so.
     */
    fun guideEvents(
        dayStart: Long,
        dayEnd: Long,
        leagues: List<League>,
        followedWords: List<String>,
        channels: Map<String, LiveChannel>,
        shiftMs: Long,
        now: Long
    ): List<SportsEvent> = guideEventsDays(listOf(dayStart to dayEnd), leagues, followedWords, channels, shiftMs, now)[dayStart].orEmpty()

    /** What [guideEventsDays] read from the guide last time, kept while the guide and the words stay the same. */
    private class DayHits(val key: Long, val byDay: Map<Long, List<Pair<String, EpgProgram>>>)
    @Volatile private var dayHits: DayHits? = null
    @Volatile private var daysLoaded = false

    /**
     * [guideEvents] for several days at once, by day start: the guide is read once for all of
     * them (it used to be searched twice a day, for up to 360 words each time), and not at all
     * when it hasn't changed since last time (then only whether each show is on now is worked
     * out again).
     * [savedOnly]: only what was found last time (kept, or saved for this same guide); nothing
     * when that's missing, and the guide itself is never read.
     */
    fun guideEventsDays(
        days: List<Pair<Long, Long>>,
        leagues: List<League>,
        followedWords: List<String>,
        channels: Map<String, LiveChannel>,
        shiftMs: Long,
        now: Long,
        savedOnly: Boolean = false
    ): Map<Long, List<SportsEvent>> =
        guideListingsDays(days, leagues, followedWords, channels, shiftMs, now, savedOnly)?.events(SportsGuideTitleExclusions.Empty).orEmpty()

    /** Raw guide hits can be regrouped when exclusions change, without searching the database again. */
    fun interface GuideListings {
        fun events(exclusions: SportsGuideTitleExclusions): Map<Long, List<SportsEvent>>
    }

    fun guideListingsDays(
        days: List<Pair<Long, Long>>,
        leagues: List<League>,
        followedWords: List<String>,
        channels: Map<String, LiveChannel>,
        shiftMs: Long,
        now: Long,
        savedOnly: Boolean = false
    ): GuideListings? {
        checkpoint()
        if (days.isEmpty()) return null
        sportsCatching { chooseLanguages(channels.values.toList()) }
        val leagueWords = leagues.flatMap { l -> l.guideWords.map { it to l } } + foreign.guideWords(leagues)
        val titleWords = leagueWords.map { norm(it.first).trim() }.filter(SportsScripts::worthLooking).toSet()
        val followed = followedWords.map { norm(it).trim() }.filter { it.length >= 3 }.toSet()
        val guideAt = db.changes
        val rev = sportsCatching { db.revision() }.getOrNull()
        var key = (rev ?: guideAt) * 31 + shiftMs
        for (d in days) key = key * 31 + d.first * 7 + d.second
        for (w in titleWords.sorted()) key = key * 31 + w.hashCode()
        key = key * 17
        for (w in followed.sorted()) key = key * 31 + w.hashCode()
        fun listings(hits: Map<Long, List<Pair<String, EpgProgram>>>): GuideListings {
            // The exclusions collector outlives this match. Capture only channels
            // with hits, using the same resolved channel as the original lookup.
            val selected = HashMap<String, LiveChannel>()
            for (bucket in hits.values) bucket.forEachIndexed { index, (id, _) ->
                if (index % 256 == 0) checkpoint()
                channels[id]?.let { selected[id] = it }
            }
            return GuideListings { exclusions ->
                days.associate { (ds, _) ->
                    ds to guideEventsFrom(hits[ds].orEmpty(), leagueWords, followedWords, selected, shiftMs, now, exclusions)
                }
            }
        }
        if (savedOnly) {
            // Doesn't use up the one disk read at start: the words may not all be known yet.
            if (rev != null && dayHits?.key != key) loadDays(key)?.let { dayHits = DayHits(key, it) }
            val saved = dayHits?.takeIf { it.key == key }?.byDay ?: return null
            return listings(saved)
        }
        if (!daysLoaded) {
            daysLoaded = true
            if (rev != null && dayHits?.key != key) loadDays(key)?.let { dayHits = DayHits(key, it) }
        }
        val byDay = dayHits?.takeIf { it.key == key }?.byDay ?: run {
            val out = days.associate { it.first to ArrayList<Pair<String, EpgProgram>>() }
            var ok = true
            if (titleWords.isNotEmpty() || followed.isNotEmpty()) sportsCatching {
                val firstTitle = HashMap<String, MutableList<String>>()
                titleWords.forEach { w -> firstTitle.getOrPut(w.substringBefore(' ')) { ArrayList() } += w }
                val firstFollowed = HashMap<String, MutableList<String>>()
                followed.forEach { w -> firstFollowed.getOrPut(w.substringBefore(' ')) { ArrayList() } += w }
                fun has(text: String, index: Map<String, List<String>>): Boolean {
                    if (index.isEmpty() || text.length <= 2) return false
                    for (tok in text.split(' ')) {
                        if (tok.isEmpty()) continue
                        if (index[tok]?.any { hasWord(text, it) } == true) return true
                        // Hebrew and Arabic write short words onto the front of a name ("בדארטס", "in the darts").
                        for (stem in SportsScripts.stems(tok)) if (index[stem]?.any { hasWord(text, it) } == true) return true
                    }
                    return false
                }
                val from = days.minOf { it.first } - shiftMs
                val to = days.maxOf { it.second } - shiftMs
                // (A description is only cleaned up when names you follow are looked for in it.)
                val wantDesc = firstFollowed.isNotEmpty()
                fun collect(src: From, into: Map<Long, ArrayList<Pair<String, EpgProgram>>>) {
                    fun consider(channels: List<String>, start: Long, stop: Long, title: String, descr: String?, cat: String?, nt: String, nd: String) {
                        val hit = has(nt, firstTitle) || has(nt, firstFollowed) || (wantDesc && has(nd, firstFollowed))
                        if (!hit) return
                        for ((ds, de) in days) {
                            if (start >= ds - shiftMs && start < de - shiftMs && stop > ds - shiftMs) {
                                val program = EpgProgram(startMs = start, stopMs = stop, title = title, description = descr, category = cat)
                                channels.forEach { ch -> into[ds]?.add(ch to program) }
                            }
                        }
                    }
                    if (src == From.GUIDE) {
                        scanGuideText(from, to, from, wantDesc, gentle = false,
                            words = titleWords + followed, onRow = ::consider)
                    } else {
                        readRows(src, from, to, from, wantDesc, gentle = false) { ch, start, stop, title, descr, cat, nt, nd ->
                            consider(listOf(ch), start, stop, title, descr, cat, nt, nd)
                        }
                    }
                }
                var src = pickSource(rev, from, to, titleWords + followed)
                val t0 = System.currentTimeMillis()
                val collected = sportsCatching { collect(src, out) }
                if (collected.isFailure && src == From.TABLE) {
                    rejectTable("read failed; whole guide used")
                    out.values.forEach { it.clear() }
                    src = From.GUIDE
                    collect(src, out)
                } else collected.getOrThrow()
                if (src == From.TABLE) {
                    val tTable = System.currentTimeMillis() - t0
                    if (checkDays) {
                        val full = days.associate { it.first to ArrayList<Pair<String, EpgProgram>>() }
                        val t1 = System.currentTimeMillis()
                        collect(From.GUIDE, full)
                        checkDays = false
                        val tFull = System.currentTimeMillis() - t1
                        fun ids(m: Map<Long, List<Pair<String, EpgProgram>>>) =
                            m.mapValues { (_, list) -> canonicalHits(list) }
                        val a = ids(out); val b = ids(full)
                        if (a == b) tableNote("check: guide-only sports and followed names the same (${full.values.sumOf { it.size }} shows; table ${tTable} ms, whole guide ${tFull / 1000} s)")
                        else {
                            rejectTable("guide-only sports differ; whole guide used")
                            days.forEach { (ds, _) -> out[ds]?.clear(); out[ds]?.addAll(full[ds].orEmpty()) }
                        }
                    }
                }
            }.onFailure { ok = false }
            val read: Map<Long, List<Pair<String, EpgProgram>>> = out
            // Not kept when the guide couldn't be read, or changed while it was being read.
            if (ok && db.changes == guideAt) {
                dayHits = DayHits(key, read)
                if (rev != null) saveDays(key, read)
            }
            read
        }
        return listings(byDay)
    }

    /** A show from the guide as a game or event: [program] is null when it isn't one; [notOnNamed] words rule out a channel named like that. */
    private class GuideShow(val program: EpgProgram?, val league: League?, val word: String?, val notOnNamed: List<String>, val group: String) {
        companion object {
            val EXCLUDED = GuideShow(null, null, null, emptyList(), "")
            val NOT_LIVE = GuideShow(null, null, null, emptyList(), "")
        }
    }

    private fun guideEventsFrom(
        hits: List<Pair<String, EpgProgram>>,
        leagueWords: List<Pair<String, League>>,
        followedWords: List<String>,
        channels: Map<String, LiveChannel>,
        shiftMs: Long,
        now: Long,
        exclusions: SportsGuideTitleExclusions
    ): List<SportsEvent> {
        val groups = LinkedHashMap<String, MutableList<Pair<String, EpgProgram>>>()
        val meta = HashMap<String, Pair<League?, String?>>()
        val seen = HashSet<String>()
        val names = Names()
        val titled = leagueWords.map { (w, l) -> norm(w).trim() to l }
        val followed = followedWords.map { it to norm(it).trim() }
        // What a show is doesn't depend on the channel, and one show is often on dozens of them: judged once.
        val shows = java.util.IdentityHashMap<EpgProgram, GuideShow>()
        fun judge(p0: EpgProgram): GuideShow {
            if (exclusions.matches(p0.title)) return GuideShow.EXCLUDED
            val p = if (shiftMs == 0L) p0 else p0.copy(startMs = p0.startMs + shiftMs, stopMs = p0.stopMs + shiftMs)
            val nt = norm(p.title)
            val nd = norm(p.description.orEmpty())
            if (SportsCatalog.NOT_LIVE_WORDS.any { hasWord(nt, it) }) return GuideShow.NOT_LIVE
            // The first listed sport the title names, unless the show is plainly another sport
            // ("Australian Volleyball Super League" isn't rugby league's Super League).
            val league = titled.firstOrNull { (w, l) -> hasWord(nt, w) && !otherSport(l.sport, nt, nd) }?.second
            val clean = cleanTitle(p.title)
            // Wrestling words turn up in other shows' titles ("RuPaul's Drag Race - Lip Sync
            // Smackdown", "The Goldbergs - WrestleMania"): the title must start with the show's
            // name, or name the promotion (WWE, AEW, TNA).
            if (league?.sport == Sport.WRESTLING && !wrestlingTitle(clean, league)) return GuideShow.NOT_LIVE
            // Looks back and talk shows ("WWE's Greatest Moments", "The Deal With…"): never live.
            if (league?.sport == Sport.WRESTLING && SportsCatalog.WRESTLING_NOT_LIVE.any { hasWord(nt, norm(it).trim()) }) return GuideShow.NOT_LIVE
            val saysLive = isLive(nt, nd)
            // Wrestling's weekly shows are live without the guide saying so, but not on a channel
            // named after the show or league (those run old shows all day), and only when the
            // title names a real show or big event (Raw, SmackDown, WrestleMania…), not just "WWE".
            if (!saysLive && (league?.liveByDefault != true || !SportsCatalog.wrestlingLiveShow(nt))) return GuideShow.NOT_LIVE
            val word = followed.firstOrNull { (_, w) -> hasWord(nt, w) || hasWord(nd, w) }?.first
            if (league == null && word == null) return GuideShow.NOT_LIVE
            return GuideShow(p, league, word, if (saysLive) emptyList() else league!!.guideWords.map { norm(it).trim() },
                norm(clean).trim() + "|" + (p.startMs / (15 * MINUTE)))
        }
        for ((key, p0) in hits) {
            val ch = channels[key] ?: continue
            val show = shows.getOrPut(p0) { judge(p0) }
            if (show === GuideShow.EXCLUDED) continue
            if (!seen.add("$key|${p0.startMs}")) continue
            val p = show.program ?: continue
            // 24/7 and loop channels ("NETFLIX WWE", a movie channel called "… NXT"): not live sport.
            if (names.fillerOrLoop(ch, p)) continue
            if (show.notOnNamed.any { hasWord(names.of(ch), it) }) continue
            val g = show.group
            groups.getOrPut(g) { ArrayList() } += key to p
            val prev = meta[g]
            meta[g] = (prev?.first ?: show.league) to (prev?.second ?: show.word)
        }
        return mergeSameSession(groups.map { (g, list) ->
            val p = list.first().second
            val (league, word) = meta[g] ?: (null to null)
            SportsEvent(
                id = "guide:" + g.hashCode().toUInt().toString(16) + ":" + (p.startMs / 60_000),
                leagueId = league?.id ?: OTHER_ID,
                startMs = p.startMs,
                hasTime = true,
                state = when {
                    now >= p.stopMs -> GameState.POST
                    now >= p.startMs -> GameState.LIVE
                    else -> GameState.PRE
                },
                title = cleanTitle(p.title),
                subtitle = p.description?.takeIf { it.isNotBlank() }?.let { d -> d.take(140) + if (d.length > 140) "…" else "" },
                status = null,
                away = null, home = null,
                source = EventSource.GUIDE,
                guideHits = list,
                endMs = p.stopMs,
                word = word
            )
        }, now)
    }

    /**
     * One session listed under different names by different channels ("MotoGP: Malaysia
     * Warm-Up", "MotoGP - Malaysia Practice 3", "(L) MotoGP Malaysia: Warm Up, Round 20"):
     * one entry with every channel. Same sport, on at the same time, and the titles share a
     * word that isn't the sport's own or a session word (here "Malaysia"), so two different
     * games on at once ("Wigan v Leeds", "Hull v Warrington") stay separate. Wrestling has its
     * own merging (SportsRepository) and names you follow are left as they are.
     *
     * Event sports (snooker, darts, golf…) are often listed with nothing but the sport and the
     * tournament ("Snooker: UK Championship", "World Snooker Tour - UK Championship"), which
     * leaves no word to compare. Those plain listings, on at the same time, are one event; a
     * plain one also joins a named one when that's the only one of the sport on then.
     */
    private fun mergeSameSession(events: List<SportsEvent>, now: Long): List<SportsEvent> {
        if (events.size < 2) return events
        class Run(val league: League, first: SportsEvent) {
            val items = arrayListOf(first)
            val words = HashSet(sessionWords(first.title, league))
            var end = first.endMs ?: first.startMs
        }
        val out = ArrayList<SportsEvent>(events.size)
        val runs = ArrayList<Run>()
        for (ev in events.sortedBy { it.startMs }) {
            val league = SportsCatalog.league(ev.leagueId)
            if (league == null || ev.word != null || league.sport == Sport.WRESTLING) { out += ev; continue }
            val words = sessionWords(ev.title, league)
            fun onWith(r: Run) = r.league.id == league.id &&
                (ev.startMs < r.end || ev.startMs - r.items.first().startMs <= 30 * MINUTE) &&
                ev.startMs - r.items.first().startMs <= 60 * MINUTE
            val run = if (words.isNotEmpty()) runs.firstOrNull { r -> onWith(r) && words.any { it in r.words } }
            else if (league.kind != LeagueKind.EVENT) null
            else runs.firstOrNull { r -> onWith(r) && r.words.isEmpty() }
                ?: runs.filter { r -> onWith(r) }.singleOrNull()
            if (run == null) {
                runs += Run(league, ev)
            } else {
                run.items += ev
                run.words += words
                run.end = maxOf(run.end, ev.endMs ?: ev.startMs)
            }
        }
        for (r in runs) {
            if (r.items.size == 1) { out += r.items.first(); continue }
            // The first listing (earliest, then by name) names it, so its id stays the same
            // between updates (a channel you picked for it is kept).
            val first = r.items.minWith(compareBy<SportsEvent>({ it.startMs }, { it.title }))
            val start = r.items.minOf { it.startMs }
            val end = r.items.mapNotNull { it.endMs }.maxOrNull()
            out += first.copy(
                startMs = start,
                endMs = end,
                state = when {
                    end != null && now >= end -> GameState.POST
                    now >= start -> GameState.LIVE
                    else -> GameState.PRE
                },
                subtitle = first.subtitle ?: r.items.firstNotNullOfOrNull { it.subtitle },
                guideHits = r.items.flatMap { it.guideHits }.distinctBy { (key, p) -> key + "|" + p.startMs }
            )
        }
        return out.sortedBy { it.startMs }
    }

    /** A title's words that tell one session or game from another (not the sport's own words, session words or numbers). */
    private fun sessionWords(title: String, league: League): Set<String> {
        val own = (league.guideWords + foreign.league(league.id)).flatMapTo(HashSet()) { norm(it).trim().split(' ') }
        SportsCatalog.FOREIGN_LIVE_WORDS.forEach { own += it.split(' ') }
        return norm(title).trim().split(' ').filterTo(HashSet()) { w ->
            w.length >= 3 && w.any { it.isLetter() } && w !in own && w !in GENERIC_TOURNAMENT_WORDS && w !in SESSION_WORDS
        }
    }

    /** The show is plainly a different sport from [sport]: its title (or, failing that, description) names another sport and never its own. */
    private fun otherSport(sport: Sport, nt: String, nd: String): Boolean {
        fun names(text: String, s: Sport) = SPORT_NAMES[s].orEmpty().any { hasWord(text, it) }
        fun another(text: String) = SPORT_NAMES.keys.any { it != sport && names(text, it) }
        if (names(nt, sport) || names(nd, sport)) return false
        return another(nt) || another(nd)
    }

    // ------------------------------------------------------------------ the guide, read once

    /** A guide show's title (with the match-up line some guides put first in the description) and description, cleaned up for matching. */
    private class ShowText(val nt: String, val nd: String, val discGolf: Boolean)

    /** One half-hour of games: its guide window and every word its games are looked for by. */
    private class GuideSlot(
        val slot: List<SportsEvent>,
        val fromMs: Long,
        val toMs: Long,
        val minStopMs: Long,
        val words: Set<String>
    )

    /**
     * The guide shows for each slot, in the same order as [slots]: shows starting in the slot's window
     * (and still on at its minimum stop time) whose title or description has one of its words.
     * One pass over the guide for all slots; a show is split into words once and looked up, rather
     * than every show being compared with every word for every slot. With [gentle], a short pause
     * every so often so the screen and video keep priority on slower boxes.
     */
    private fun guideHitsBySlot(slots: List<GuideSlot>, gentle: Boolean, rev: Long? = null): List<List<Pair<String, EpgProgram>>> {
        if (slots.size <= 1) return guideHitsBySlotOnce(slots, gentle, rev)
        // Half-hours far apart (a game now and one tomorrow evening, with everything in between
        // unchanged) are read as separate stretches: one read from the first to the last used
        // to go through the whole guide in between for nothing. Each half-hour only uses shows
        // inside its own window, so what's found is the same.
        val order = slots.indices.sortedBy { slots[it].fromMs }
        val groups = ArrayList<MutableList<Int>>()
        var groupTo = Long.MIN_VALUE
        for (i in order) {
            val s = slots[i]
            if (groups.isEmpty() || s.fromMs > groupTo + 2 * HOUR) { groups += mutableListOf(i); groupTo = s.toMs }
            else { groups.last() += i; groupTo = maxOf(groupTo, s.toMs) }
        }
        if (groups.size == 1) return guideHitsBySlotOnce(slots, gentle, rev)
        val out = arrayOfNulls<List<Pair<String, EpgProgram>>>(slots.size)
        for (g in groups) {
            checkpoint()
            val got = guideHitsBySlotOnce(g.map { slots[it] }, gentle, rev)
            g.forEachIndexed { j, i -> out[i] = got[j] }
        }
        return out.map { it.orEmpty() }
    }

    private fun guideHitsBySlotOnce(slots: List<GuideSlot>, gentle: Boolean, rev: Long? = null): List<List<Pair<String, EpgProgram>>> {
        if (slots.isEmpty()) return emptyList()
        val words = slots.flatMapTo(HashSet<String>()) { it.words }
        val from = slots.minOf { it.fromMs }
        val to = slots.maxOf { it.toMs }
        val minStop = slots.minOf { it.minStopMs }
        val src = pickSource(rev, from, to, words)
        val t0 = System.currentTimeMillis()
        val out = if (src == From.TABLE) sportsCatching {
            hitsBySlot(src, slots, words, from, to, minStop, gentle)
        }.getOrElse {
            rejectTable("read failed; whole guide used")
            return hitsBySlot(From.GUIDE, slots, words, from, to, minStop, gentle)
        } else hitsBySlot(src, slots, words, from, to, minStop, gentle)
        if (src != From.TABLE) return out
        val tTable = System.currentTimeMillis() - t0
        if (!checkSlots) {
            tableNote("${slots.size} half-hours read from it in $tTable ms")
            return out
        }
        // First use since it was built: the whole guide too, to check nothing is missed.
        val t1 = System.currentTimeMillis()
        val full = hitsBySlot(From.GUIDE, slots, words, from, to, minStop, gentle)
        checkSlots = false
        val tFull = System.currentTimeMillis() - t1
        val differ = slots.indices.filter { i ->
            canonicalHits(out[i]) != canonicalHits(full[i])
        }
        if (differ.isEmpty()) {
            tableNote("check: same shows for all ${slots.size} half-hours (table $tTable ms, whole guide ${tFull / 1000} s)")
            return out
        }
        rejectTable("check: ${differ.size} of ${slots.size} half-hours DIFFER (" +
            differ.take(3).joinToString { i -> slots[i].slot.first().title.take(40) } + "); the whole guide's result is used")
        return full
    }

    private fun hitsBySlot(
        src: From,
        slots: List<GuideSlot>,
        words: Set<String>,
        from: Long,
        to: Long,
        minStop: Long,
        gentle: Boolean
    ): List<List<Pair<String, EpgProgram>>> {
        val out = List(slots.size) { ArrayList<Pair<String, EpgProgram>>() }
        // Every word looked for, by its first word, so a show only needs checking against the few that start like one of its own words.
        val wordIndex = SportsGuideWords(words)
        val seen = List(slots.size) { HashSet<String>() }
        val matchingSlots = IntArray(slots.size)
        // The part that has to run in the guide's order (who gets which show); the text matching before it doesn't.
        fun place(channels: List<String>, start: Long, stop: Long, title: String, descr: String?, cat: String?, m: Set<String>) {
            var matchingCount = 0
            for (i in slots.indices) {
                val s = slots[i]
                if (start < s.fromMs || start >= s.toMs || stop <= s.minStopMs) continue
                if (s.words.none { it in m }) continue
                matchingSlots[matchingCount++] = i
            }
            if (matchingCount == 0) return

            // Overlapping windows keep independent duplicate checks, but share the listing and
            // each alias hit. Appending one listing at a time preserves the order in every slot.
            var program: EpgProgram? = null
            for (ch in channels) {
                val key = "$ch|$start"
                var hit: Pair<String, EpgProgram>? = null
                for (index in 0 until matchingCount) {
                    val slot = matchingSlots[index]
                    if (!seen[slot].add(key)) continue
                    if (hit == null) {
                        val listing = program ?: EpgProgram(
                            startMs = start, stopMs = stop, title = title, description = descr, category = cat
                        ).also { program = it }
                        hit = ch to listing
                    }
                    out[slot] += hit
                }
            }
        }
        fun consider(channels: List<String>, start: Long, stop: Long, title: String, descr: String?, cat: String?, nt: String, nd: String) {
            val m = wordIndex.matched(nt, nd) ?: return
            place(channels, start, stop, title, descr, cat, m)
        }
        if (src == From.GUIDE) {
            val scanT0 = System.nanoTime()
            scanGuideText(from, to, minStop, wantDesc = true, gentle = gentle, words = words, onRow = ::consider)
            LiveTvLoadReport.add("Sports guide scan: ${(System.nanoTime() - scanT0) / 1_000_000} ms (${slots.size} half-hours, ${words.size} words)")
        } else {
            readRows(src, from, to, minStop, wantDesc = true, gentle = gentle) { ch, start, stop, title, descr, cat, nt, nd ->
                consider(listOf(ch), start, stop, title, descr, cat, nt, nd)
            }
        }
        return out
    }

    /** Words by their first word for the optional bounded index. */
    private fun byFirstWord(words: Collection<String>): Map<String, List<String>> {
        val byFirst = HashMap<String, MutableList<String>>()
        words.forEach { w -> byFirst.getOrPut(w.substringBefore(' ')) { ArrayList() } += w }
        return byFirst
    }

    // ------------------------------------------------------------------ where the guide is read from

    private enum class From { GUIDE, TABLE }

    private fun scanGuideText(
        from: Long, to: Long, minStop: Long, wantDesc: Boolean, gentle: Boolean, words: Collection<String>,
        onRow: (List<String>, Long, Long, String, String?, String?, String, String) -> Unit,
    ) {
        val pace = Pacer(gentle)
        SportsGuideText(words, wantDesc, checkpoint, onRow, nativeEnabled = nativeTextEnabled).use { text ->
            db.scanListingsGrouped(from, to, minStop) { channels, start, stop, show ->
                pace.tick()
                text.add(channels, start, stop, show.titleChars.data, show.titleChars.sizeCopied,
                    show.descriptionChars.data, if (show.hasDescription) show.descriptionChars.sizeCopied else -1,
                    show.categoryChars.data, if (show.hasCategory) show.categoryChars.sizeCopied else -1)
            }
            text.finish()
        }
    }

    /**
     * Guide shows starting in [from, to) and still on after [minStop], with their title and
     * description cleaned up for matching ([wantDesc] false: the description isn't, "" instead).
     * From the whole guide, or from the sports-shows table (already cleaned up there).
     * With [gentle], a short pause every so often so the screen and video keep priority.
     */
    private fun readRows(
        src: From,
        from: Long,
        to: Long,
        minStop: Long,
        wantDesc: Boolean,
        gentle: Boolean,
        onRow: (ch: String, start: Long, stop: Long, title: String, descr: String?, cat: String?, nt: String, nd: String) -> Unit
    ) {
        val pace = Pacer(gentle)
        if (src == From.TABLE) {
            db.scanSportsRows(from, to, minStop) { ch, start, stop, title, descr, cat, nt, nd ->
                pace.tick()
                onRow(ch, start, stop, title, descr, cat, nt, if (wantDesc) nd else "")
            }
        } else {
            db.scanListingsGrouped(from, to, minStop) { channels, start, stop, title, descr, cat ->
                // HD, SD and backup channels often point to the same guide show. Normalize
                // its text once, then hand the result to each channel that uses it.
                val nt = norm(title)
                val nd = if (wantDesc && !descr.isNullOrEmpty()) norm(descr) else ""
                for (ch in channels) {
                    pace.tick()
                    onRow(ch, start, stop, title, descr, cat, nt, nd)
                }
            }
        }
    }

    /**
     * Quiet reading: every 1000 shows, rest about as long as the last stretch of work took (at most
     * 80 ms), so the search uses about half a core instead of a whole one while nobody is waiting on it.
     */
    private inner class Pacer(private val on: Boolean) {
        private var rows = 0
        private var since = System.nanoTime()
        fun tick() {
            if (rows++ % 256 == 0) checkpoint()
            if (!on || rows % 1000 != 0) return
            val workedMs = (System.nanoTime() - since) / 1_000_000
            Thread.sleep(workedMs.coerceIn(3L, 80L))
            since = System.nanoTime()
        }
    }

    /** The sports-shows table as last read: which guide it's for, the time span, and the words it was built for. */
    private class TableState(val stamp: String, val rev: Long, val fromMs: Long, val toMs: Long, val rows: Int, val words: Set<String>)
    @Volatile private var tableState: TableState? = null
    /** The table was just (re)built: the next guide reads also read the whole guide, to compare. */
    @Volatile private var checkSlots = false
    @Volatile private var checkDays = false
    @Volatile private var rejectedTable: String? = null
    @Volatile private var limitedRevision: Long? = null
    private class TableRequest(val events: List<SportsEvent>, val leagues: List<League>,
        val followedWords: List<String>, val now: Long, val gentle: Boolean)
    @Volatile private var tableRequest: TableRequest? = null

    /** Stage inputs only. Cached day/slot results never pay for optional index preparation. */
    @Synchronized
    fun configureTable(events: List<SportsEvent>, leagues: List<League>, followedWords: List<String>, now: Long, gentle: Boolean) {
        checkpoint()
        tableRequest = TableRequest(events, leagues, followedWords, now, gentle)
    }
    private val tableNotes = ArrayList<String>()

    private fun tableNote(text: String) = synchronized(tableNotes) { tableNotes += text }

    private fun rejectTable(reason: String) {
        rejectedTable = tableState?.stamp
        tableNote(reason)
    }

    private fun canonicalHits(hits: List<Pair<String, EpgProgram>>): List<Pair<String, EpgProgram>> =
        hits.distinctBy { (channel, program) -> channel to program.startMs }

    private fun takeTableNotes(): String = synchronized(tableNotes) {
        if (tableNotes.isEmpty()) "" else (" · guide sports table: " + tableNotes.joinToString("; ")).also { tableNotes.clear() }
    }

    private fun refreshTable() {
        val info = db.sportsRowsInfo()
        if (info?.stamp == tableState?.stamp) return
        // Old test builds published no capacity metadata. Never load/reuse their unrestricted
        // word set or rows; a real cache miss rebuilds them using the current limits.
        tableState = info?.takeIf {
            it.formatVersion == EpgDatabase.SPORTS_ROWS_FORMAT && it.rows in 0..indexLimits.rows &&
                it.textBytes in 0..indexLimits.textBytes && it.wordCount in 0..indexLimits.words &&
                it.wordTextBytes in 0..indexLimits.wordTextBytes
        }?.let {
            val words = db.sportsRowsWords()
            if (words.size != it.wordCount || words.sumOf { word -> word.length.toLong() * 2 } != it.wordTextBytes) null
            else TableState(it.stamp, it.rev, it.fromMs, it.toMs, it.rows, words)
        }
        checkSlots = validateSportsTable && tableState != null
        checkDays = validateSportsTable && tableState != null
    }

    /**
     * The table, when it's built for this guide, covers [from, to) and was built for every one of
     * [words] (then it holds every show the whole guide would give for them); otherwise the whole guide.
     */
    private fun pickSource(rev: Long?, from: Long, to: Long, words: Collection<String>): From {
        if (!sportsTable || rev == null) return From.GUIDE
        refreshTable()
        if (!tableCovers(rev, from, to, words)) {
            tableRequest?.let { request ->
                // Requests outside the index's normal build span keep the direct guide path.
                if (from >= request.now - 60 * HOUR && to <= request.now + 8 * 24 * HOUR)
                    prepareTable(request.events, request.leagues, request.followedWords, request.now, request.gentle)
            }
        }
        val t = tableState ?: return From.GUIDE
        if (t.stamp == rejectedTable || t.rows > indexLimits.rows) return From.GUIDE
        if (t.rev != rev || from < t.fromMs || to > t.toMs) return From.GUIDE
        if (!t.words.containsAll(words)) {
            tableNote("whole guide read: ${(words - t.words).size} words the table wasn't built for")
            return From.GUIDE
        }
        return From.TABLE
    }

    private fun tableCovers(rev: Long, from: Long, to: Long, words: Collection<String>): Boolean =
        tableState?.let { it.stamp != rejectedTable && it.rev == rev && from >= it.fromMs &&
            to <= it.toMs && it.words.containsAll(words) } == true

    /**
     * Makes sure the guide's sports-shows table is there for the guide stored now and
     * holds every show naming a word these games (or the guide-only sports and names you follow)
     * are looked for by; otherwise rebuilds it from one read of the guide. Runs before the
     * uncached database reads. [configureTable] keeps this work out of result-cache hits.
     */
    fun prepareTable(events: List<SportsEvent>, leagues: List<League>, followedWords: List<String>, now: Long, gentle: Boolean) {
        checkpoint()
        if (!sportsTable) return
        sportsCatching {
            val rev = db.revision()
            if (limitedRevision == rev) return
            refreshTable()
            val words = tableWords(events, leagues, followedWords)
            val t = tableState
            if (t != null && t.rev == rev && t.stamp == rejectedTable) return
            if (t != null && t.rev == rev && t.words.containsAll(words) &&
                t.fromMs <= now - 50 * HOUR && t.toMs >= now + AHEAD_MS + 12 * HOUR
            ) return
            // Same guide: the words it was built for stay, so it isn't rebuilt back and forth.
            val all = if (t != null && t.rev == rev) words + t.words else words
            if (all.size > indexLimits.words || all.sumOf { it.length.toLong() * 2 } > indexLimits.wordTextBytes) {
                limitedRevision = rev
                tableNote("term budget reached; whole guide used")
                return
            }
            // The writer clears its published stamp first. No failed/aborted rebuild may leave
            // the old in-memory state pointing at a partially written table.
            tableState = null
            buildTable(rev, now - 60 * HOUR, now + 8 * 24 * HOUR, all, gentle)
            refreshTable()
        }.onFailure { tableNote("couldn't be built (${it.javaClass.simpleName})") }
    }

    /** Every word a search might look for: each game's ([termsFor]), the listed sports' guide words, names you follow. */
    private fun tableWords(events: List<SportsEvent>, leagues: List<League>, followedWords: List<String>): Set<String> {
        val out = HashSet<String>()
        chooseLanguages(null)
        for (ev in events) {
            val fight = ev.source == EventSource.GUIDE && SportsCatalog.league(ev.leagueId)?.sport == Sport.FIGHTING &&
                SportsCatalog.fightSides(ev.title) != null
            if (ev.source == EventSource.GUIDE && !fight) continue
            termsInGuideLanguages(ev).sqlWords.forEach { w -> w.trim().takeIf { it.length >= 3 }?.let(out::add) }
        }
        leagues.forEach { l -> l.guideWords.forEach { w -> norm(w).trim().takeIf { it.length >= 3 }?.let(out::add) } }
        foreign.guideWords(leagues).forEach { (w, _) -> norm(w).trim().takeIf(SportsScripts::worthLooking)?.let(out::add) }
        followedWords.forEach { w -> norm(w).trim().takeIf { it.length >= 3 }?.let(out::add) }
        return out
    }

    private fun buildTable(rev: Long, from: Long, to: Long, words: Set<String>, gentle: Boolean) {
        val t0 = System.currentTimeMillis()
        val byFirst = byFirstWord(words)
        val writer = db.startSportsRows()
        val budget = SportsChannelIndex.Budget(indexLimits)
        val pace = Pacer(gentle)
        var read = 0
        val ok = try {
            db.scanListingsGrouped(from, to, from) { channels, start, stop, title, descr, cat ->
                val nt = norm(title)
                val nd = if (descr.isNullOrEmpty()) "" else norm(descr)
                if (channels.isEmpty()) return@scanListingsGrouped
                // Check before the text work as before, then once per remaining alias. The
                // shared listing only needs one boolean answer, not a set for every alias.
                pace.tick()
                val keep = hasAnySportsGuideWord(nt, nd, byFirst)
                channels.forEachIndexed { i, ch ->
                    if (i > 0) pace.tick()
                    read++
                    if (!keep) return@forEachIndexed
                    val textBytes = (ch.length.toLong() + title.length + (descr?.length ?: 0) +
                        (cat?.length ?: 0) + nt.length + nd.length) * 2
                    if (!budget.add(textBytes)) {
                        limitedRevision = rev
                        throw IllegalStateException("Sports index storage budget reached")
                    }
                    writer.add(ch, start, stop, title, descr, cat, nt, nd)
                }
            }
            writer.finish(rev, from, to, words)
        } catch (e: Throwable) {
            writer.abort()
            throw e
        }
        val secs = (System.currentTimeMillis() - t0) / 1000
        if (ok) {
            checkSlots = validateSportsTable; checkDays = validateSportsTable
            tableNote("built: ${writer.rows} of $read shows kept, for ${words.size} words, in $secs s")
        } else {
            tableNote("guide changed while it was built (${secs} s): whole guide read until the next try")
        }
    }

    // ------------------------------------------------------------------ saved between app starts

    // Saved as plain lines, not one JSON document: the whole file used to be read into memory,
    // turned into a tree of JSON objects (several times the file's size on a big guide) and only
    // then checked against the current guide, which after every guide change it no longer
    // matched. Now the first line says which guide it was made for, so a stale file is passed
    // over after one line, and the rest is read a line at a time. A show that's on several
    // channels (or found for several games) is written once and shared when read back.
    //   line 1: "<KIND>\t<key>"; then "P" shows (start, stop, title, description, category),
    //   then the finds pointing at them by number.

    private class ShowKey(val p: EpgProgram) {
        override fun equals(other: Any?): Boolean = other is ShowKey && other.p.startMs == p.startMs &&
            other.p.stopMs == p.stopMs && other.p.title == p.title &&
            other.p.description == p.description && other.p.category == p.category
        override fun hashCode(): Int = ((p.startMs.hashCode() * 31 + p.stopMs.hashCode()) * 31 + p.title.hashCode()) * 31 +
            (p.description?.hashCode() ?: 0)
    }

    private fun esc(v: String?): String {
        if (v == null) return "\\0"
        if (v.none { it == '\\' || it == '\t' || it == '\n' || it == '\r' }) return v
        val b = StringBuilder(v.length + 8)
        for (c in v) when (c) {
            '\\' -> b.append("\\\\")
            '\t' -> b.append("\\t")
            '\n' -> b.append("\\n")
            '\r' -> b.append("\\r")
            else -> b.append(c)
        }
        return b.toString()
    }

    private fun unesc(v: String): String? {
        if (v == "\\0") return null
        if ('\\' !in v) return v
        val b = StringBuilder(v.length)
        var i = 0
        while (i < v.length) {
            val c = v[i]
            if (c == '\\' && i + 1 < v.length) {
                when (v[i + 1]) {
                    't' -> b.append('\t'); 'n' -> b.append('\n'); 'r' -> b.append('\r'); else -> b.append(v[i + 1])
                }
                i += 2
            } else { b.append(c); i++ }
        }
        return b.toString()
    }

    /** Writes [name] through a temporary file, so a half-written copy is never read back. */
    private fun saveLines(name: String, write: (java.io.Writer) -> Unit) {
        val d = dir ?: return
        val tmp = File(d, "$name.tmp")
        sportsCatching {
            d.mkdirs()
            tmp.bufferedWriter().use(write)
            if (!tmp.renameTo(File(d, name))) { File(d, name).delete(); tmp.renameTo(File(d, name)) }
            // The copy an earlier version saved as one JSON document: no longer read.
            File(d, name.removeSuffix(".txt") + ".json").delete()
        }.onFailure { tmp.delete() }
    }

    /** Reads [name] when it was saved as [kind] for [key]; null otherwise (after reading one line). */
    private fun <T> loadLines(name: String, kind: String, key: Long, read: (java.io.BufferedReader) -> T): T? {
        val d = dir ?: return null
        val f = File(d, name).takeIf { it.exists() } ?: return null
        return sportsCatching {
            f.bufferedReader().use { r ->
                val head = r.readLine()?.split('\t') ?: return@use null
                if (head.size < 2 || head[0] != kind || head[1].toLongOrNull() != key) return@use null
                read(r)
            }
        }.getOrNull()
    }

    /** Writes [p] as a "P" line and remembers its number. */
    private fun writeShow(w: java.io.Writer, shows: HashMap<ShowKey, Int>, p: EpgProgram): Int =
        shows.getOrPut(ShowKey(p)) {
            w.write("P\t${p.startMs}\t${p.stopMs}\t${esc(p.title)}\t${esc(p.description)}\t${esc(p.category)}\n")
            shows.size
        }

    private fun readShow(parts: List<String>): EpgProgram = EpgProgram(
        startMs = parts[1].toLong(), stopMs = parts[2].toLong(), title = unesc(parts[3]).orEmpty(),
        description = unesc(parts[4]), category = unesc(parts[5])
    )

    private fun saveSlots(key: Long, cache: Map<Long, List<SlotFind>>) = saveLines(SLOTS_FILE) { w ->
        w.write("$SLOTS_KIND\t$key\n")
        val shows = HashMap<ShowKey, Int>()
        val at = HashMap<SlotFind, Int>()
        cache.values.forEach { finds -> finds.forEach { x -> at[x] = writeShow(w, shows, x.program) } }
        cache.forEach { (sig, finds) ->
            w.write("S\t$sig\n")
            finds.forEach { x -> w.write("F\t${esc(x.eventId)}\t${esc(x.key)}\t${x.score}\t${esc(x.how.encode())}\t${at.getValue(x)}\n") }
        }
    }

    /** The saved half-hour finds, when they were saved for [key] (same guide, channels and time shift). */
    private fun loadSlots(key: Long): Map<Long, List<SlotFind>>? = loadLines(SLOTS_FILE, SLOTS_KIND, key) { r ->
        val shows = ArrayList<EpgProgram>()
        val out = HashMap<Long, List<SlotFind>>()
        var current: ArrayList<SlotFind>? = null
        while (true) {
            val line = r.readLine() ?: break
            val x = line.split('\t')
            when (x[0]) {
                "P" -> shows += readShow(x)
                "S" -> current = ArrayList<SlotFind>().also { out[x[1].toLong()] = it }
                "F" -> current?.add(SlotFind(unesc(x[1]).orEmpty(), unesc(x[2]).orEmpty(), x[3].toInt(), MatchReason.decode(unesc(x[4]).orEmpty()), shows[x[5].toInt()]))
            }
        }
        out
    }

    private fun saveDays(key: Long, byDay: Map<Long, List<Pair<String, EpgProgram>>>) = saveLines(DAYS_FILE) { w ->
        w.write("$DAYS_KIND\t$key\n")
        val shows = HashMap<ShowKey, Int>()
        val numbers = byDay.mapValues { (_, hits) -> hits.map { (_, p) -> writeShow(w, shows, p) } }
        byDay.forEach { (ds, hits) ->
            w.write("D\t$ds\n")
            val n = numbers.getValue(ds)
            hits.forEachIndexed { i, (ch, _) -> w.write("H\t${esc(ch)}\t${n[i]}\n") }
        }
    }

    private fun loadDays(key: Long): Map<Long, List<Pair<String, EpgProgram>>>? = loadLines(DAYS_FILE, DAYS_KIND, key) { r ->
        val shows = ArrayList<EpgProgram>()
        val out = HashMap<Long, List<Pair<String, EpgProgram>>>()
        var current: ArrayList<Pair<String, EpgProgram>>? = null
        while (true) {
            val line = r.readLine() ?: break
            val x = line.split('\t')
            when (x[0]) {
                "P" -> shows += readShow(x)
                "D" -> current = ArrayList<Pair<String, EpgProgram>>().also { out[x[1].toLong()] = it }
                "H" -> current?.add(unesc(x[1]).orEmpty() to shows[x[2].toInt()])
            }
        }
        out
    }

    // ------------------------------------------------------------------ how a game is named

    private class Terms(
        val a: List<String>, val aWeak: List<String>,
        val b: List<String>, val bWeak: List<String>,
        val abbrA: String?, val abbrB: String?,
        val leagueWords: List<String>,
        val eventWords: List<String>,
        val sqlWords: List<String>,
        /** A fight's two sides ("canelo", "alvarez" / "mbilli"): a show or channel naming both is it. */
        val fightA: List<String> = emptyList(),
        val fightB: List<String> = emptyList(),
        /** A college game's league, and the longer school names that aren't [a] or [b] ("indiana state" for Indiana). */
        private val college: League? = null,
        private val notA: List<String> = emptyList(),
        private val notB: List<String> = emptyList()
    ) {
        val twoTeams: Boolean get() = a.isNotEmpty() && b.isNotEmpty()

        /** More names for the two teams (strong to weak) and more words for the competition. */
        fun with(away: Pair<List<String>, List<String>>?, home: Pair<List<String>, List<String>>?, league: List<String>): Terms {
            if (away?.first.isNullOrEmpty() && away?.second.isNullOrEmpty() && home?.first.isNullOrEmpty() &&
                home?.second.isNullOrEmpty() && league.isEmpty()) return this
            val moreA = away?.first.orEmpty()
            val moreB = home?.first.orEmpty()
            return Terms((a + moreA).distinct(), (aWeak + away?.second.orEmpty()).distinct(), (b + moreB).distinct(),
                (bWeak + home?.second.orEmpty()).distinct(), abbrA, abbrB, (leagueWords + league).distinct(), eventWords,
                // Two teams are searched for by their names; anything else by the competition's words too.
                (sqlWords + if (twoTeams) moreA + moreB else league.filter { it.length >= 3 }).distinct(),
                fightA, fightB, college, notA, notB)
        }

        private fun any(text: String, list: List<String>) = list.any { hasWord(text, it) }

        /** [text] with the names in [longer] taken out. "Men's Indiana" isn't "S. Indiana". */
        private fun without(text: String, longer: List<String>): String =
            longer.fold(text.replace("men s ", "mens ")) { t, w -> if (hasWord(t, w)) t.replace(" $w ", " | ") else t }

        private fun namesA(text: String) = any(text, a) && (college == null || any(without(text, notA), a))
        private fun namesB(text: String) = any(text, b) && (college == null || any(without(text, notB), b))

        /** One team by its letters right beside the other's name: "UNC at Duke", "Duke vs 7 UNC". */
        private fun lettersBeside(text: String): Boolean =
            (abbrA != null && hasWord(text, abbrA) && namesB(text) && beside(without(text, notB), abbrA, b)) ||
                (abbrB != null && hasWord(text, abbrB) && namesA(text) && beside(without(text, notA), abbrB, a))

        private fun beside(text: String, letters: String, names: List<String>): Boolean {
            // Rankings in between don't matter ("Duke at No. 7 UNC").
            val plain = text.replace(RANKING, "")
            return VERSUS.any { v -> names.any { n -> hasWord(plain, "$letters $v $n") || hasWord(plain, "$n $v $letters") } }
        }

        /** The ways a channel is named after the two teams' short names ("DET at KC"). */
        private val shortNames: List<String> = if (abbrA == null || abbrB == null) emptyList() else
            listOf(" ", " at ", " vs ", " v ").flatMap { listOf(abbrA + it + abbrB, abbrB + it + abbrA) }

        fun namesBothFighters(nt: String, nd: String): Boolean =
            (any(nt, fightA) || any(nd, fightA)) && (any(nt, fightB) || any(nd, fightB))

        fun scoreText(nt: String, nd: String): Int {
            val base = baseScore(nt, nd)
            if (fightA.isEmpty() || fightB.isEmpty()) return base
            val aT = any(nt, fightA); val bT = any(nt, fightB)
            val fight = when {
                aT && bT -> 100
                (aT || any(nd, fightA)) && (bT || any(nd, fightB)) -> 85
                else -> 0
            }
            return maxOf(base, fight)
        }

        private fun baseScore(nt: String, nd: String): Int {
            if (twoTeams) {
                val aT = namesA(nt); val bT = namesB(nt)
                val aW = any(nt, aWeak); val bW = any(nt, bWeak)
                val aD = namesA(nd); val bD = namesB(nd)
                val score = when {
                    aT && bT -> 100
                    (aT && bW) || (bT && aW) -> 90
                    (aT || bT) && lettersBeside(nt) -> 90
                    (aT || aD) && (bT || bD) -> 82
                    (aT || bT) && any(nt, leagueWords) -> LONE_TEAM_SCORE
                    else -> 0
                }
                return if (score > 0 && college != null && SportsSchools.otherContest(college, nt)) 0 else score
            }
            val ew = eventWords.count { hasWord(nt, it) || hasWord(nd, it) }
            val lw = any(nt, leagueWords)
            return when {
                lw && ew > 0 -> 92
                ew >= 2 -> 75
                ew > 0 && any(nd, leagueWords) -> 70
                else -> 0
            }
        }

        /** The show names a game ("Bills at Raiders", "Juventus vs. Lazio") that isn't this one. */
        fun otherGame(text: String): Boolean {
            if (!twoTeams) return false
            val us = namesA(text) || any(text, aWeak) || namesB(text) || any(text, bWeak) ||
                listOfNotNull(abbrA, abbrB).any { it.length >= 2 && hasWord(text, it) }
            if (us) return false
            return MATCHUP.containsMatchIn(text)
        }

        /** The show's title or description names the competition itself ("Formula 1", "Grand Prix"). */
        fun namesLeague(nt: String, nd: String): Boolean = leagueWords.any { hasWord(nt, it) || hasWord(nd, it) }

        /** The first word of every name this game looks for in a channel's name (to find those channels quickly). */
        fun anchorTokens(): Set<String> {
            val out = HashSet<String>()
            for (l in listOf(a, b, leagueWords, eventWords)) for (term in l) {
                term.trim().substringBefore(' ').takeIf { it.isNotEmpty() }?.let { out.add(it) }
            }
            abbrA?.let { out.add(it) }
            abbrB?.let { out.add(it) }
            out.addAll(fightA)
            out.addAll(fightB)
            return out
        }

        /** The channel's own name carries the competition's name ("Sky Sports F1", "Formula 1 HD"). */
        fun leagueInName(nn: String): Boolean = leagueWords.any { it.length >= 2 && it != "grand prix" && hasWord(nn, it) }

        fun inName(nn: String): Boolean {
            // An event channel named for the fight ("03 - (HD) Canelo v Mbilli"): both fighters.
            if (fightA.isNotEmpty() && fightB.isNotEmpty() && any(nn, fightA) && any(nn, fightB)) return true
            if (twoTeams) {
                if (!(namesA(nn) && namesB(nn)) && !any(nn, shortNames) && !lettersBeside(nn)) return false
                return college == null || !SportsSchools.otherContest(college, nn)
            }
            return eventWords.isNotEmpty() && any(nn, leagueWords) && eventWords.count { hasWord(nn, it) } >= 1
        }
    }

    /** A wrestling show's own title: starts with one of the league's names, or names the promotion. */
    private fun wrestlingTitle(title: String, league: League): Boolean {
        val t = norm(title)
        if (listOf("wwe", "aew", "tna", "njpw", "all elite wrestling", "impact wrestling").any { hasWord(t, it) }) return true
        val start = t.trim()
        return league.guideWords.any { w ->
            val n = norm(w).trim()
            start == n || start.startsWith("$n ") || start.startsWith("friday night $n") || start.startsWith("monday night $n")
        }
    }

    /** A channel name without "US:" and quality words, for comparing with show titles. */
    private fun nameNorm(name: String): String =
        norm(name.replace(NAME_PREFIX, "")).replace(NAME_NOISE, " ").replace(MANY_SPACES, " ")

    /** Channels' and shows' names cleaned up for comparing, each worked out once: one pass meets the same ones over and over. */
    private inner class Names {
        private inner class Station(ch: LiveChannel) {
            val is247 = com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(ch)
            val padded = nameNorm(ch.name)
            val name = padded.trim()
        }
        private inner class Title(title: String) {
            val name = nameNorm(cleanTitle(title)).trim()
            val matchup by lazy(LazyThreadSafetyMode.NONE) {
                MATCHUP.containsMatchIn(" " + norm(title.replace("@", " at ")).trim() + " ")
            }
        }
        private val stations = HashMap<String, Station>()
        private val titles = HashMap<String, Title>()

        private fun station(ch: LiveChannel) = stations.getOrPut(ch.key) { Station(ch) }
        fun of(ch: LiveChannel): String = station(ch).padded

        /**
         * Not a real broadcast of a game or show: a 24/7 channel, a block of 6 hours or more, or a
         * listing that's just the channel's own name ("CINE PRO NXT" on CINE PRO NXT). With [gameChannels], a
         * channel named after its game ("BIG10+ 04: FDU at Indiana") may repeat that name in its guide.
         */
        fun fillerOrLoop(ch: LiveChannel, p: EpgProgram, gameChannels: Boolean = false): Boolean {
            val station = station(ch)
            if (station.is247) return true
            if (p.stopMs - p.startMs >= 6 * HOUR) return true
            val title = titles.getOrPut(p.title) { Title(p.title) }
            val t = title.name
            val c = station.name
            if (t.isEmpty() || c.isEmpty()) return t.isEmpty()
            if (t == c) return !(gameChannels && title.matchup)
            // The listing repeats the whole (multi-word) channel name: filler ("CINE PRO NXT"). But a
            // team's own channel ("ATLANTA HAWKS") showing its game ("Atlanta Hawks @ Orlando
            // Magic") is a real game, not the channel's name repeated.
            return c.contains(' ') && c.length >= 8 && " $t ".contains(" $c ") && !title.matchup
        }
    }

    private fun termsFor(ev: SportsEvent): Terms {
        val league = SportsCatalog.league(ev.leagueId)
        val leagueWords = league?.guideWords.orEmpty().map { norm(it).trim() }.filter { it.length >= 2 }
        val away = ev.away
        val home = ev.home
        if (league != null && away != null && home != null) return teamTerms(league, away.team, home.team, leagueWords)
        // A wrestling show: its own name ("RAW #1743" -> "raw", "SmackDown", "NXT"), so a channel
        // called "LIVE EVENT 01 - WWE Monday Night RAW" is found.
        if (league?.sport == Sport.WRESTLING) {
            val show = norm(wrestlingHeadline(ev.title)).trim()
            val words = listOf(show).filter { it.length >= 3 }
            if (words.isNotEmpty()) return Terms(emptyList(), emptyList(), emptyList(), emptyList(), null, null, leagueWords, words, (words + leagueWords).distinct())
        }
        // One event (a race, a fight card, a tournament): its own words ("mexico city", "pantoja").
        val core = norm(ev.title).trim()
            .split(" vs ", " v ", " at ")
            .flatMap { part -> listOf(part.trim()) + part.trim().split(' ').filter { it.length >= 5 } }
            .map { it.trim() }
            .filter { it.length >= 4 && it !in GENERIC_EVENT_WORDS && leagueWords.none { lw -> lw == it } }
            .distinct()
            .take(8)
        // A fight ("Canelo Álvarez vs Christian Mbilli"): event channels are named after the two
        // fighters and rarely say "Boxing", so naming both is enough.
        val fight = if (league?.sport == Sport.FIGHTING) SportsCatalog.fightSides(ev.title) else null
        return Terms(
            emptyList(), emptyList(), emptyList(), emptyList(), null, null, leagueWords, core,
            (core + leagueWords + fight?.first.orEmpty() + fight?.second.orEmpty()).filter { it.length >= 3 }.distinct(),
            fightA = fight?.first.orEmpty(),
            fightB = fight?.second.orEmpty()
        )
    }

    companion object {
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private val UFC_NUMBER = Regex("""\bufc\s+(\d{1,4})\b""")
        private val FIGHT_STUDIO_WORDS = listOf("weigh in", "weigh ins", "weighin", "countdown", "press conference")
        /** How far ahead games are looked for in your channels (most guides cover 2–3 days). */
        const val AHEAD_MS = 56 * HOUR
        const val NATIONAL_GUIDE_SCORE = 62
        const val REGIONAL_GUIDE_SCORE = 52
        /** The guide names the competition and only one of the two teams. */
        const val LONE_TEAM_SCORE = 58

        /** What the guide gave each half-hour of games, and the guide-only sports by day (see [match], [guideEventsDays]). */
        // New names: a copy saved as one JSON document by an earlier version is never read
        // (it's deleted when the new one is first saved; see saveLines).
        private const val SLOTS_FILE = "matcher_slots.txt"
        private const val DAYS_FILE = "matcher_days.txt"
        private const val SLOTS_KIND = "SLOTS5"
        private const val DAYS_KIND = "DAYS4"

        private val NAME_PREFIX = Regex("""^\s*[A-Za-z]{2,3}\s*[:|\-]\s*""")
        private val NAME_NOISE = Regex(""" (fhd|uhd|hd|sd|4k|hevc|raw|backup|vip) """)
        private val MANY_SPACES = Regex(" +")

        /** Shows found in the guide for a followed name that isn't one of the listed sports. */
        const val OTHER_ID = "guide/other"

        /** Session and filler words in event titles ("Warm-Up", "Round 20", "(L)"). */
        private val SESSION_WORDS = setOf(
            "warm", "practise", "session", "day", "night", "coverage", "from", "with", "matches", "match",
            "game", "games", "league", "super", "premier", "full", "main", "event", "stage", "leg", "heat", "heats",
            "pre", "post", "show", "build", "studio", "uncut", "only", "action", "free"
        )

        /**
         * Words that name a sport, for telling when a show is plainly a different sport from the
         * listed one its title happened to match. Already through norm ("Women's" -> "women s").
         */
        private val SPORT_NAMES: Map<Sport, List<String>> = mapOf(
            Sport.RUGBY to listOf("rugby", "nrl"),
            Sport.FOOTBALL to listOf("soccer", "football", "women s super league", "wsl", "indian super league",
                "chinese super league", "super league greece", "swiss super league", "super league kerala"),
            Sport.AMERICAN_FOOTBALL to listOf("nfl", "american football", "ncaaf"),
            Sport.AUSSIE_RULES to listOf("afl", "aflw", "aussie rules"),
            Sport.GAELIC to listOf("gaelic", "hurling", "camogie", "gaa"),
            Sport.VOLLEYBALL to listOf("volleyball", "beach volley"),
            Sport.BASKETBALL to listOf("basketball", "nba", "wnba", "nbl", "euroleague"),
            Sport.NETBALL to listOf("netball"),
            Sport.HANDBALL to listOf("handball", "ehf", "starligue", "handball bundesliga", "hbl"),
            Sport.HOCKEY to listOf("hockey", "nhl"),
            Sport.BASEBALL to listOf("baseball", "mlb"),
            Sport.CRICKET to listOf("cricket"),
            Sport.DARTS to listOf("darts"),
            Sport.SNOOKER to listOf("snooker"),
            Sport.TENNIS to listOf("tennis"),
            Sport.GOLF to listOf("golf"),
            Sport.RACING to listOf("motogp", "formula 1", "formula one", "nascar", "indycar", "superbikes", "wsbk"),
            Sport.LACROSSE to listOf("lacrosse"),
            Sport.OTHER to listOf("futsal", "badminton", "table tennis", "esports", "cycling", "horse racing")
        )

        /** Words too common to tell one tournament or race from another ("Hall of Fame Open" is hall/fame, never open). */
        private val GENERIC_TOURNAMENT_WORDS = setOf(
            "atp", "wta", "tour", "tennis", "golf", "open", "cup", "championship", "championships", "masters",
            "classic", "international", "invitational", "presented", "the", "for", "and", "ladies", "mens", "womens",
            "grand", "prix", "race", "series", "world", "trophy", "tournament", "challenger", "final", "finals",
            "round", "qualifying", "practice", "sprint", "week", "weekend", "live", "season", "formula", "edition"
        )

        /** Of those, the ones that pick out one event when no other event running now has them in its name (see `rareHit`). */
        private val RARE_TOURNAMENT_WORDS = setOf(
            "final", "finals", "masters", "championship", "championships", "classic", "invitational",
            "cup", "trophy", "challenger", "international", "open"
        )

        private const val BANNER_SIGNS = "#=*~_▬━─•■◆★|-"

        /** A separator in the channel list ("##### USA SPORTS #####", "▬▬ UK ▬▬"), not a channel. */
        fun isBanner(name: String): Boolean {
            // Looked at a character at a time: this is asked for every channel on the playlist.
            var letters = 0
            var run = 0
            for (i in name.indices) {
                val c = name[i]
                run = if (i > 0 && c == name[i - 1]) run + 1 else 1
                if (run == 3 && c in BANNER_SIGNS) return true
                if (c.isLetterOrDigit()) letters++
            }
            return name.length >= 6 && letters * 10 < name.length * 4
        }

        private val GENERIC_EVENT_WORDS = setOf(
            "grand prix", "grand", "prix", "championship", "championships", "open", "classic", "tour", "the", "final",
            "finals", "race", "series", "invitational", "masters", "trophy", "fight night", "night", "main card", "prelims"
        )

        /** Words that make a show on a sports network look like a game (not news or a talk show). */
        private val SPORT_WORDS = listOf(
            // No "live" on its own: "Saturday Night Live" on a local NBC station looked like a game.
            "football", "basketball", "hockey", "baseball", "soccer", "game", "ncaa", "college", "sports",
            "nfl", "nba", "nhl", "mlb", "mls", "playoff", "playoffs", "bowl", "series"
        )

        private fun isLive(nt: String, nd: String): Boolean =
            nt.startsWith(" live ") || hasWord(nt, "live") || nd.startsWith(" live ") ||
                SportsCatalog.FOREIGN_LIVE_WORDS.any { hasWord(nt, it) || hasWord(nd, it) } ||
                hasWord(nd, "live coverage") || hasWord(nd, "live action") || hasWord(nd, "coverage of")

        private val VERSUS = listOf("at", "vs", "v", "versus")
        /** A team's ranking in front of its name ("No. 7", "#7"), already through norm. */
        private val RANKING = Regex("""(?<= )(?:no )?\d{1,2} """)
        /** "x at y", "x vs y", "x v y" in a show title (text already through norm). */
        private val MATCHUP = Regex("""\s(?:at|vs|v|versus|נגד|מול|ضد|против|проти|срещу|εναντιον|κοντρα|مقابل|对|對|対)\s""")

        private val LIVE_PREFIX = Regex("""^\s*(?:live\s*[:\-–|]?\s*)""", RegexOption.IGNORE_CASE)
        // Guides mark first showings: "New: AEW Collision", "AEW Collision (New)", "… - NEW". Only
        // with the colon, dash or brackets ("New England Patriots" and "New York" stay as they are).
        private val NEW_PREFIX = Regex("""^\s*\(?new\)?\s*[:\-–|]\s*""", RegexOption.IGNORE_CASE)
        private val NEW_SUFFIX = Regex("""\s*(?:\(new\)|\[new]|[\-–|]\s*new)\s*$""", RegexOption.IGNORE_CASE)
        fun cleanTitle(t: String): String {
            var s = SportsCatalog.withoutSmallMarks(t)
            repeat(2) { s = s.replace(LIVE_PREFIX, "").replace(NEW_PREFIX, "").replace(NEW_SUFFIX, "").trim() }
            return s.ifBlank { t }
        }

        /** A network as we key it ("ESPN+" -> "espn plus", "USA Net" -> "usa net"). */
        fun networkKey(name: String): String = norm(name.replace("+", " plus ")).trim()

        /** Networks that show the same thing everywhere (no local stations). */
        private val NATIONAL = setOf(
            "espn", "espn2", "espnu", "espnews", "espn plus", "espn deportes", "fs1", "fs2", "nfl net", "nfl network", "nfln",
            "nba tv", "nhl net", "nhl network", "mlb net", "mlb network", "tnt", "tbs", "trutv", "usa net", "usa network",
            "cbssn", "cbs sports network", "btn", "big ten network", "secn", "sec network", "accn", "acc network",
            "golf", "golf channel", "tennis channel", "fox deportes", "tudn", "univision", "telemundo", "universo", "peacock",
            "prime video", "paramount plus", "apple tv", "netflix", "bein sports", "nbcsn", "mlb tv", "max", "truetv",
            // UK, Canada, Australia: these don't vary by local market the way US RSNs do.
            "sky sports", "sky sports main event", "sky sports football", "sky sports premier league", "sky sports arena",
            "tnt sports", "dazn", "itv", "itv1", "itv4", "bbc", "bbc one", "bbc two", "bbc iplayer",
            "tsn", "sportsnet", "sportsnet one", "ctv", "cbc",
            "fox sports australia", "kayo", "stan sport", "seven", "nine", "optus sport"
        )

        /** Words a network's own name is never worth searching on (too common to mean anything alone). */
        private val GENERIC_NETWORK_WORDS = setOf("sports", "network", "tv", "channel", "the", "regional", "home", "plus")

        /** Broadcast networks with local stations everywhere. */
        private val BROADCAST_BRANDS = setOf("nbc", "abc", "cbs", "fox", "cw", "pbs")

        /**
         * Whether [p] could still be [ev] (or its coverage): the league's words, a sport word, or a
         * team's name in the show's title. False for something else entirely ("Saturday Night Live").
         */
        fun couldBeGame(ev: SportsEvent, p: EpgProgram): Boolean {
            val text = norm(p.title + " " + (p.episode ?: ""))
            val league = SportsCatalog.league(ev.leagueId)
            val words = (league?.guideWords.orEmpty() + SPORT_WORDS).map { norm(it).trim() }
            if (words.any { it.isNotEmpty() && hasWord(text, it) }) return true
            return ev.sides.any { s ->
                listOfNotNull(s.team.name, s.team.location, s.team.fullName)
                    .map { norm(it).trim() }.any { it.length >= 3 && hasWord(text, it) }
            }
        }

        /** How each network appears in channel names. */
        private val nbcCalifornia = listOf("nbc sports ca", "nbc sports california", "nbcs ca", "nbcsca")
        private val nbcBayArea = listOf("nbc sports ba", "nbc sports bay area", "nbcs ba", "nbcsba")
        private val NETWORKS: Map<String, List<String>> = mapOf(
            "nbc sports ca" to nbcCalifornia,
            "nbc sports california" to nbcCalifornia,
            "nbc sports ba" to nbcBayArea,
            "nbc sports bay area" to nbcBayArea,
            "fox" to listOf("fox"),
            "cbs" to listOf("cbs"),
            "nbc" to listOf("nbc"),
            "abc" to listOf("abc"),
            "espn" to listOf("espn"),
            "espn2" to listOf("espn2", "espn 2"),
            "espnu" to listOf("espnu", "espn u"),
            "espnews" to listOf("espnews", "espn news"),
            "espn plus" to listOf("espn plus"),
            "espn deportes" to listOf("espn deportes"),
            "fs1" to listOf("fs1", "fox sports 1"),
            "fs2" to listOf("fs2", "fox sports 2"),
            "nfl net" to listOf("nfl network", "nfl net", "nfln"),
            "nfl network" to listOf("nfl network", "nfl net", "nfln"),
            "nfln" to listOf("nfl network", "nfl net", "nfln"),
            "nba tv" to listOf("nba tv", "nbatv"),
            "nhl net" to listOf("nhl network", "nhl net"),
            "nhl network" to listOf("nhl network", "nhl net"),
            "mlb net" to listOf("mlb network", "mlb net"),
            "mlb network" to listOf("mlb network", "mlb net"),
            "tnt" to listOf("tnt"),
            "tbs" to listOf("tbs"),
            "trutv" to listOf("trutv", "tru tv"),
            "usa net" to listOf("usa network", "usa net"),
            "usa network" to listOf("usa network", "usa net"),
            "cbssn" to listOf("cbs sports network", "cbssn", "cbs sports net"),
            "cbs sports network" to listOf("cbs sports network", "cbssn", "cbs sports net"),
            "btn" to listOf("big ten network", "btn", "big ten"),
            "big ten network" to listOf("big ten network", "btn", "big ten"),
            "secn" to listOf("sec network", "secn"),
            "sec network" to listOf("sec network", "secn"),
            "accn" to listOf("acc network", "accn"),
            "acc network" to listOf("acc network", "accn"),
            "golf" to listOf("golf channel", "golf"),
            "golf channel" to listOf("golf channel", "golf"),
            "tennis channel" to listOf("tennis channel"),
            "fox deportes" to listOf("fox deportes"),
            "tudn" to listOf("tudn"),
            "univision" to listOf("univision"),
            "telemundo" to listOf("telemundo"),
            "universo" to listOf("universo"),
            "peacock" to listOf("peacock"),
            "prime video" to listOf("prime video", "amazon prime"),
            "paramount plus" to listOf("paramount plus", "paramount"),
            "apple tv" to listOf("apple tv", "mls season pass"),
            "netflix" to listOf("netflix"),
            "bein sports" to listOf("bein sports", "bein"),
            "max" to listOf("max", "hbo max"),
            // ---- UK
            "sky sports" to listOf("sky sports"),
            "sky sports main event" to listOf("sky sports main event", "sky sports 1"),
            "sky sports football" to listOf("sky sports football"),
            "sky sports premier league" to listOf("sky sports premier league", "sky sports prem"),
            "sky sports arena" to listOf("sky sports arena"),
            "sky sports racing" to listOf("sky sports racing"),
            "sky sports f1" to listOf("sky sports f1", "sky sports formula 1"),
            "sky sports cricket" to listOf("sky sports cricket"),
            "sky sports golf" to listOf("sky sports golf"),
            "sky sports tennis" to listOf("sky sports tennis"),
            "tnt sports" to listOf("tnt sports"),
            "tnt sports 1" to listOf("tnt sports 1"),
            "tnt sports 2" to listOf("tnt sports 2"),
            "dazn" to listOf("dazn"),
            "itv" to listOf("itv1", "itv"),
            "itv4" to listOf("itv4"),
            "bbc" to listOf("bbc one", "bbc two", "bbc"),
            "bbc iplayer" to listOf("bbc iplayer", "bbc one", "bbc two"),
            // ---- Canada
            "tsn" to listOf("tsn"),
            "sportsnet" to listOf("sportsnet"),
            "sportsnet one" to listOf("sportsnet one"),
            "ctv" to listOf("ctv"),
            "cbc" to listOf("cbc"),
            // ---- Australia
            "fox sports australia" to listOf("fox sports", "foxsports"),
            "kayo" to listOf("kayo"),
            "stan sport" to listOf("stan sport"),
            "seven" to listOf("channel 7", "seven network", "7mate"),
            "nine" to listOf("channel 9", "nine network", "9gem"),
            "optus sport" to listOf("optus sport"),
            // ---- bein sports numbered variants (ESPN lists these for several international competitions)
            "bein sports 1" to listOf("bein sports 1", "bein 1"),
            "bein sports 2" to listOf("bein sports 2", "bein 2"),
            "bein sports 3" to listOf("bein sports 3", "bein 3")
        )

        /** Channel-name words that rule a channel out for that network (FOX News isn't FOX). */
        private val NETWORK_NOT: Map<String, List<String>> = mapOf(
            "fox" to listOf("news", "business", "deportes", "sports 1", "sports 2", "fs1", "fs2", "soccer", "weather", "life", "kids", "movies", "classics", "comedy", "nation", "family", "crime", "reality"),
            "cbs" to listOf("news", "sports", "cbssn", "golazo", "reality", "drama", "action"),
            "nbc" to listOf("news", "nbcsn", "sports", "universo", "golf"),
            "abc" to listOf("news", "family", "kids", "me", "australia"),
            "espn" to listOf("2", "u", "news", "deportes", "classic", "plus", "espn2", "espnu", "espnews"),
            "tnt" to listOf("sports 1", "sports 2", "sports 3", "sports 4", "sports 5", "drama", "series", "film", "comedy"),
            "tbs" to listOf("news"),
            "max" to listOf("cinemax", "maximum", "maxx", "movies"),
            "golf" to listOf("tv"),
            "paramount plus" to listOf("network", "comedy"),
            "itv" to listOf("itv2", "itv3", "itv4", "itvbe"),
            "bbc" to listOf("news", "parliament", "alba", "four"),
            "seven" to listOf("news", "mate extra"),
            "nine" to listOf("news", "gem extra")
        )

        /** The listing is just the channel's own name. */
        fun repeatsName(ch: LiveChannel, title: String): Boolean = norm(title) == norm(ch.name)

        /**
         * [p] is this game by its own words: on around the start, naming both teams, and not a replay or another day's
         * game. For a channel the guide search hasn't read yet, which has no listing of its own.
         */
        fun isGame(ev: SportsEvent, p: EpgProgram): Boolean {
            if (!ev.hasTime || p.startMs !in (ev.startMs - 100 * MINUTE)..(ev.startMs + 60 * MINUTE) || p.stopMs < ev.startMs + 15 * MINUTE) return false
            val league = SportsCatalog.league(ev.leagueId) ?: return false
            val away = ev.away ?: return false
            val home = ev.home ?: return false
            val category = norm(p.category.orEmpty())
            if (hasWord(category, "sports non event") || hasWord(category, "classic sport event")) return false
            // The teams can be in the episode's title, which is the description's first line here.
            val episode = p.description?.takeIf { '\n' in it }?.substringBefore('\n')?.takeIf { it.length <= 90 }.orEmpty()
            val text = norm(SportsSchools.sayWhose(p.title) + " " + episode)
            return SportsCatalog.NOT_LIVE_WORDS.none { hasWord(text, it) } && !SportsSchools.namesAnotherDay(text, ev.startMs) &&
                teamTerms(league, away.team, home.team, emptyList()).inName(text)
        }

        /** The names two teams go by. */
        private fun teamTerms(league: League, away: TeamInfo, home: TeamInfo, leagueWords: List<String>): Terms {
            val (a, aw) = SportsCatalog.teamNames(away, league)
            val (b, bw) = SportsCatalog.teamNames(home, league)
            fun ab(t: TeamInfo) = norm(t.abbr).trim().takeIf { it.length in 2..4 }
            val college = league.takeIf { it.schoolNames }
            return Terms(a, aw, b, bw, ab(away), ab(home), leagueWords, emptyList(), (a + b).distinct(), college = college,
                notA = if (college != null) SportsSchools.longerNames(a) else emptyList(),
                notB = if (college != null) SportsSchools.longerNames(b) else emptyList())
        }

        fun nameQuality(name: String): String? = reportedSportsQuality(name)?.label

        private val UNKNOWN_QUALITY = SportsReportedQuality(0, 0f, "")

        /** Your own region's words, as channel names and groups use them ("UK: TNT Sports 1", group "UK | Sports"). */
        internal val REGION_WORDS = mapOf(
            "UK" to listOf("uk", "gb", "united kingdom", "britain", "england", "scotland"),
            "IE" to listOf("ie", "ireland", "irish", "irl", "eir"),
            "US" to listOf("us", "usa", "united states"),
            "CA" to listOf("ca", "canada", "can"),
            "AU" to listOf("au", "aus", "australia", "nz", "new zealand")
        )

        /**
         * How much a channel is preferred for any game: 2 in a group you chose (Sports settings),
         * 1 from your own region (its group or the start of its name says so), else 0.
         */
        /** Words that mark a channel's language, at the start of its name or in its group ("ES: ESPN", "Deportes | Spanish"). */
        private val LANGUAGE_WORDS = mapOf(
            "es" to listOf("es", "esp", "spain", "spanish", "espanol", "latino", "latin", "latam", "mx", "mexico", "argentina", "deportes"),
            "fr" to listOf("fr", "fra", "france", "french", "francais"),
            "de" to listOf("de", "ger", "germany", "german", "deutsch", "deutschland"),
            "it" to listOf("it", "ita", "italy", "italia", "italian", "italiano"),
            "pt" to listOf("pt", "por", "portugal", "portuguese", "br", "brasil", "brazil"),
            "nl" to listOf("nl", "netherlands", "dutch", "nederland"),
            "pl" to listOf("pl", "poland", "polish", "polska"),
            "tr" to listOf("tr", "turkey", "turkish", "turkiye"),
            "ar" to listOf("arabic", "arab", "mena"),
            "ru" to listOf("ru", "russia", "russian")
        )
        private val LANGUAGE_TAG = Regex("[\\[(]([A-Za-z]{2,3})[\\])]")

        /** The language a channel's name or group says it's in, if any. */
        private fun channelLanguage(ch: LiveChannel): String? {
            val prefix = if (ch.name.contains(':') || ch.name.contains('|'))
                norm(ch.name.substringBefore(':').substringBefore('|').take(16)) else " "
            val tags = norm(LANGUAGE_TAG.findAll(ch.name).joinToString(" ") { it.groupValues[1] })
            val group = norm(ch.group.substringBefore('|').substringBefore(':'))
            return LANGUAGE_WORDS.entries.firstOrNull { (_, w) ->
                w.any { hasWord(prefix, it) || hasWord(tags, it) || (it.length > 3 && hasWord(group, it)) }
            }?.key
        }

        /**
         * Where a channel says it's from: a language other than English ("lang:es", from its
         * name or group: "ES: ESPN", "USA | Latino"), else a region ("UK", "US", "IE", "CA", "AU",
         * from its group, the start of its name, or a tag like "[UK]"). Null when it doesn't say.
         */
        fun channelRegionCode(ch: LiveChannel): String? {
            channelLanguage(ch)?.let { return "lang:$it" }
            val prefix = if (ch.name.contains(':') || ch.name.contains('|'))
                norm(ch.name.substringBefore(':').substringBefore('|').take(16)) else " "
            val tags = norm(LANGUAGE_TAG.findAll(ch.name).joinToString(" ") { it.groupValues[1] })
            val group = norm(ch.group)
            return REGION_WORDS.entries.firstOrNull { (_, w) ->
                w.any { hasWord(prefix, it) || hasWord(tags, it) || hasWord(group, it) }
            }?.key
        }

        /** Words that only say which copy of a channel it is (its quality, a backup feed). */
        private val COPY_WORDS = setOf(
            "hevc", "h265", "h264", "fps", "backup", "alt"
        )

        /** The same channel's copies (ESPN FHD, ESPN HD, ESPN SD) share this; other regions' don't. */
        fun copyKey(ch: LiveChannel): String =
            norm(withoutSportsQualityTags(ch.name).replace("+", " plus ")).split(' ')
                .filter { it.isNotEmpty() && it !in COPY_WORDS }.joinToString(" ")

        /**
         * [list] (in order) with each channel's copies together: one entry per channel, the first
         * copy in the list leading (or [playingKey]'s, while it plays).
         */
        fun groupCopies(list: List<ChannelMatch>, playingKey: String? = null): List<List<ChannelMatch>> {
            val groups = LinkedHashMap<String, MutableList<ChannelMatch>>()
            list.forEach { m -> groups.getOrPut(copyKey(m.channel).ifBlank { m.channel.key }) { ArrayList() } += m }
            return groups.values.map { g ->
                val i = g.indexOfFirst { it.channel.key == playingKey }
                if (i > 0) listOf(g[i]) + g.filterIndexed { j, _ -> j != i } else g
            }
        }

        fun preferenceRank(settings: SportsSettings): (LiveChannel) -> Int {
            val groups = settings.preferredGroups.map { it.lowercase().trim() }.toSet()
            val words = REGION_WORDS[SportsCatalog.regionOf(settings)].orEmpty()
            // Channels in another language than the TV's go below the rest (a Spanish feed of the
            // game isn't what most English speakers want first). Your own groups still come first.
            val myLanguage = java.util.Locale.getDefault().language.lowercase()
            return { ch ->
                when {
                    groups.isNotEmpty() && ch.group.lowercase().trim() in groups -> 2
                    channelLanguage(ch)?.let { it != myLanguage } == true -> -1
                    words.isNotEmpty() && (
                        norm(ch.group).let { g -> words.any { hasWord(g, it) } } ||
                            norm(ch.name.substringBefore(':').substringBefore('|').take(16)).let { n ->
                                (ch.name.contains(':') || ch.name.contains('|')) && words.any { hasWord(n, it) }
                            }
                        ) -> 1
                    else -> 0
                }
            }
        }

        fun sortMatches(list: List<ChannelMatch>, bestFirst: Boolean, rank: (LiveChannel) -> Int = { 0 }): List<ChannelMatch> {
            val qualities = if (bestFirst) list.associate { it.channel.key to sportsMatchQuality(it.channel.name, it.quality) } else emptyMap()
            return orderedMatches(list, bestFirst, rank) { qualities[it.channel.key] ?: UNKNOWN_QUALITY }
        }

        fun capMatches(
            ranked: List<ChannelMatch>,
            channelSort: SportsChannelSort,
            limit: Int = 40,
            heightOf: (ChannelMatch) -> Int = { sportsMatchQuality(it.channel.name, it.quality)?.height ?: 0 },
        ): List<ChannelMatch> {
            if (!channelSort.enabled || ranked.size <= limit) return ranked.take(limit)
            val kept = channelSort.ordered(ranked, heightOf).take(limit).mapTo(HashSet()) { it.channel.key }
            // Keep the legacy tie order in the match cache so the display can switch modes immediately.
            return ranked.filter { it.channel.key in kept }
        }

        private fun orderedMatches(
            list: List<ChannelMatch>, bestFirst: Boolean, rank: (LiveChannel) -> Int,
            quality: (ChannelMatch) -> SportsReportedQuality,
        ): List<ChannelMatch> {
            fun band(score: Int) = when {
                score >= 150 -> 3
                score >= 80 -> 2
                score >= 55 -> 1
                else -> 0
            }
            // Your own picks first; then your groups and region; then how sure and how good.
            val sorted = if (bestFirst) list.sortedWith(
                compareByDescending<ChannelMatch> { if (band(it.score) == 3) 1 else 0 }
                    .thenByDescending { rank(it.channel) }
                    .thenByDescending { band(it.score) }
                    .thenByDescending { quality(it).height }
                    .thenByDescending { quality(it).frameRate }
                    .thenByDescending { it.score }
                    .thenBy { it.channel.name.length }
            ) else list.sortedWith(
                compareByDescending<ChannelMatch> { if (band(it.score) == 3) 1 else 0 }
                    .thenByDescending { rank(it.channel) }
                    .thenByDescending { it.score }
                    .thenBy { it.channel.number }
            )
            return sorted.doubtfulLast()
        }
    }
}

/** The index only asks whether a show names any term; its scoring readers still need full sets. */
internal fun hasAnySportsGuideWord(nt: String, nd: String, byFirst: Map<String, List<String>>): Boolean =
    byFirst.isNotEmpty() && (hasAnySportsGuideWordIn(nt, nt, nd, byFirst) || hasAnySportsGuideWordIn(nd, nt, nd, byFirst))

private fun hasAnySportsGuideWordIn(text: String, nt: String, nd: String, byFirst: Map<String, List<String>>): Boolean {
    var start = 0
    while (start < text.length) {
        val space = text.indexOf(' ', start)
        val end = if (space < 0) text.length else space
        if (end > start) {
            val token = text.substring(start, end)
            val candidates = byFirst[token]
            if (candidates != null) for (word in candidates) {
                if (hasWord(nt, word) || hasWord(nd, word)) return true
            }
            for (stem in SportsScripts.stems(token)) for (word in byFirst[stem].orEmpty()) {
                if (hasWord(nt, word) || hasWord(nd, word)) return true
            }
        }
        if (end == text.length) break
        start = end + 1
    }
    return false
}

/** Exact airing only. A stale sports cache must never borrow a different portal's archive ID. */
internal fun stalkerReplay(
    db: EpgDatabase, channel: LiveChannel, start: Long, stop: Long, title: String, shift: Long, now: Long,
): EpgProgram? {
    if (channel.stalkerRef == null || !CatchupUrlBuilder.isAvailable(channel.catchup, start + shift, now)) return null
    val row = sportsCatching { db.program(channel.key, start) }.getOrNull() ?: return null
    if (row.stopMs != stop || row.title != title) return null
    val program = EpgProgram(start + shift, stop + shift, title,
        providerProgramId = row.providerProgramId, providerSourceIdentity = row.providerSourceIdentity)
    return program.takeIf { CatchupUrlBuilder.isAvailable(channel, it, now) }
}

/** The key a team's own channel is saved under: the same club or country in every competition. */
internal fun teamChannelKey(leagueId: String, teamId: String): String = SportsCatalog.teamFamily(leagueId) + "|" + teamId
