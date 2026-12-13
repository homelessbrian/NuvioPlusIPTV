package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.isExplicitGuidePlaceholder
import com.nuvio.tv.livetv.model.ChannelNameSchedule
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.EventSource
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.MatchReason
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import java.util.regex.Matcher

/** Names are display hints for dedicated event slots, never inputs to the provider EPG or Sports matcher. */
internal object EventGuidePrograms {
    private const val MINUTE_MS = 60_000L
    private const val MAX_EVENT_MS = 8 * 60 * MINUTE_MS
    private const val FRESH_SLOT_MS = 12 * 60 * MINUTE_MS
    private const val LOOK_AHEAD_MS = 3 * 24 * 60 * MINUTE_MS
    private val eastern = ZoneId.of("America/New_York")
    private val pacific = ZoneId.of("America/Los_Angeles")
    private val monthNumbers = "jan feb mar apr may jun jul aug sep oct nov dec".split(' ')
    private val slotName = Regex(
        """^\s*(?:(?:\|[a-z]{2,3}\||\[[a-z]{2,3}\]|[a-z]{2,3}\s*(?:[:|]|\s-))\s*|[a-z]{2,3}\s+(?=\())?""" +
            """\(?(?:espn\+|espn plus|ppv|events?|ncaaf|ncaab|nfl|nhl|nba|mlb|ufc)\s*#?\s*\d{1,4}\)?\s*[-:|]\s*(.+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val stamp = Regex("""\s*\((\d{4}-\d{2}-\d{2})[ T](\d{2}:\d{2}(?::\d{2})?)(Z|[+-]\d{2}:\d{2})?\)\s*$""", RegexOption.IGNORE_CASE)
    private val clock = Regex(
        """\s+(?:(\d{4}-\d{2}-\d{2})\s+|([a-z]{3})\s+(\d{1,2})\s+)?(\d{1,2}):(\d{2})\s*(am|pm)?\s*(et|est|edt|pt|pst|pdt|gmt|utc)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val liveSlotName = Regex(
        """^\s*(?:live|next)\s*\|\s*([^|]+?)\s*\|\s*([a-z]{3})\s+(\d{1,2})\s+([a-z]{3})\s+(\d{1,2}):(\d{2})\s*(am|pm)?\s*""" +
            """(et|est|edt|pt|pst|pdt|gmt|utc)(?:\s+\([a-z]{2,3}\))?(?:\s*\|\s*[^|]+)*?\s*\|\s*""" +
            """(?:[a-z]{2,3}\s*:\s*)?(?:espn\+|espn plus)\s+ppv\s*#?\s*\d{1,4}\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val notEvent = Regex("""\b(?:no events?|no game|off air|to be announced|tba|coming soon|replay|highlights?)\b|^[-\s]*\d*[-\s]*$""", RegexOption.IGNORE_CASE)
    private val announcerDate = Regex("""(?:\b\d{4}-\d{2}-\d{2}\b|\b\d{1,2}:\d{2}\b)""")

    internal data class Slot(
        val channel: LiveChannel,
        val title: String,
        val statedDate: LocalDate?,
        val explicitStart: Long?,
        val calendarClock: CalendarClock? = null,
    )

    internal data class CalendarClock(
        val day: MonthDay,
        val weekday: DayOfWeek,
        val time: LocalTime,
        val zone: ZoneId,
    )

    fun slots(channels: List<LiveChannel>): Map<String, Slot> = buildMap {
        val liveMatcher = liveSlotName.toPattern().matcher("")
        val slotMatcher = slotName.toPattern().matcher("")
        for (channel in channels) {
            val live = parseLiveSlot(channel, liveMatcher)
            if (live != null) {
                put(channel.key, live)
                continue
            }
            if (!slotMatcher.reset(channel.name).matches()) continue
            val payload = slotMatcher.group(1) ?: continue
            val machine = stamp.find(payload)
            val date = parseDate(machine?.groupValues?.get(1).orEmpty())
            if (machine != null && date == null) continue
            val unstamped = if (machine == null) payload else payload.substring(0, machine.range.first).trimEnd()
            val human = clock.find(unstamped)
            val title = if (human == null) unstamped.trim() else unstamped.substring(0, human.range.first).trimEnd()
            if (!isEventTitle(title)) continue
            val statedDate = human?.groupValues?.get(1)?.let(::parseDate) ?: date
            // The visible ET clock is the source's stated start. The appended local timestamp can
            // add seconds to number slots, so its clock is only used when it carries its own offset.
            val offsetTime = offsetStart(machine, date)
            if (!machine?.groupValues?.get(3).isNullOrEmpty() && offsetTime == null) continue
            val explicit = if (human != null) humanStart(human, statedDate, date) else offsetTime
            // Don't promote an event to a schedule after rejecting conflicting or incomplete timing.
            if ((human != null && explicit == null) || (human == null && announcerDate.containsMatchIn(title))) continue
            if (offsetTime != null && explicit != null && kotlin.math.abs(offsetTime - explicit) > 2 * MINUTE_MS) continue
            put(channel.key, Slot(channel, title, statedDate, explicit))
        }
    }

    private fun parseLiveSlot(channel: LiveChannel, match: Matcher): Slot? {
        if (!match.reset(channel.name).matches()) return null
        val title = match.group(1).orEmpty().trim()
        if (!isEventTitle(title)) return null
        val day = match.group(3).orEmpty().toInt()
        val month = monthNumbers.indexOf(match.group(4).orEmpty().lowercase(Locale.ROOT)) + 1
        val monthDay = runCatching { MonthDay.of(month, day) }.getOrNull() ?: return null
        val dayLabel = match.group(2).orEmpty()
        val weekday = DayOfWeek.entries.firstOrNull { it.name.take(3).equals(dayLabel, ignoreCase = true) }
            ?: return null
        val time = parseTime(match.group(5).orEmpty(), match.group(6).orEmpty(), match.group(7).orEmpty()) ?: return null
        return Slot(channel, title, statedDate = null, explicitStart = null,
            calendarClock = CalendarClock(monthDay, weekday, time, zoneFor(match.group(8).orEmpty())))
    }

    private fun isEventTitle(title: String): Boolean =
        title.count(Char::isLetter) >= 4 && !notEvent.containsMatchIn(title) && !isExplicitGuidePlaceholder(title)

    private fun parseDate(text: String): LocalDate? = text.takeIf(String::isNotBlank)?.let {
        runCatching { LocalDate.parse(it) }.getOrNull()
    }

    private fun humanStart(clock: MatchResult, date: LocalDate?, machineDate: LocalDate?): Long? {
        date ?: return null
        if (machineDate != null && date != machineDate) return null
        val month = clock.groupValues[2].lowercase(Locale.ROOT)
        if (month.isNotEmpty() && (monthNumbers.indexOf(month) + 1 != date.monthValue ||
                clock.groupValues[3].toIntOrNull() != date.dayOfMonth)) return null
        val time = parseTime(clock.groupValues[4], clock.groupValues[5], clock.groupValues[6]) ?: return null
        return timeAt(date, time, zoneFor(clock.groupValues[7]))
    }

    private fun parseTime(hours: String, minutes: String, amPm: String): LocalTime? {
        var hour = hours.toInt()
        val suffix = amPm.lowercase(Locale.ROOT)
        if (suffix.isNotEmpty()) {
            if (hour !in 1..12) return null
            hour = hour % 12 + if (suffix == "pm") 12 else 0
        }
        return runCatching { LocalTime.of(hour, minutes.toInt()) }.getOrNull()
    }

    private fun zoneFor(zone: String): ZoneId = when (zone.uppercase(Locale.ROOT)) {
        "ET" -> eastern
        "PT" -> pacific
        "EST" -> ZoneOffset.ofHours(-5)
        "EDT" -> ZoneOffset.ofHours(-4)
        "PST" -> ZoneOffset.ofHours(-8)
        "PDT" -> ZoneOffset.ofHours(-7)
        else -> ZoneOffset.UTC
    }

    private fun timeAt(date: LocalDate, time: LocalTime, zone: ZoneId): Long? {
        val dateTime = date.atTime(time)
        val offset = zone.rules.getValidOffsets(dateTime).singleOrNull() ?: return null
        return dateTime.toInstant(offset).toEpochMilli()
    }

    private fun offsetStart(stamp: MatchResult?, date: LocalDate?): Long? {
        stamp ?: return null
        date ?: return null
        val offset = stamp.groupValues[3].takeIf(String::isNotBlank) ?: return null
        return runCatching {
            date.atTime(LocalTime.parse(stamp.groupValues[2])).toInstant(ZoneOffset.of(offset.uppercase(Locale.ROOT))).toEpochMilli()
        }.getOrNull()
    }

    fun infer(
        slots: Map<String, Slot>,
        events: List<SportsEvent>,
        matches: Map<String, List<ChannelMatch>>,
        playlistUpdated: Map<String, Long>,
        now: Long,
    ): Map<String, EpgProgram> {
        if (slots.isEmpty()) return emptyMap()
        val explicitStarts = buildMap {
            for ((key, slot) in slots) {
                val start = slot.explicitStart ?: slot.calendarClock?.let { clock ->
                    val updated = playlistUpdated[slot.channel.sourceId]?.takeIf { it in (now - FRESH_SLOT_MS)..now }
                        ?: return@let null
                    // A date without a year must agree with the printed weekday and with
                    // the new playlist's soon-to-air window, including at New Year.
                    val year = Instant.ofEpochMilli(updated).atZone(clock.zone).year
                    (year - 1..year + 1).mapNotNull { y ->
                        val date = clock.day.takeIf { it.isValidYear(y) }?.atYear(y) ?: return@mapNotNull null
                        if (date.dayOfWeek == clock.weekday) timeAt(date, clock.time, clock.zone) else null
                    }.singleOrNull { it in (now - MAX_EVENT_MS)..(now + LOOK_AHEAD_MS) }
                }
                if (start != null) put(key, start)
            }
        }
        val candidates = HashMap<String, MutableList<SportsEvent>>()
        for (event in events) {
            if (!event.hasTime || event.state == GameState.OFF || event.source == EventSource.GUIDE ||
                event.startMs !in (now - MAX_EVENT_MS)..(now + LOOK_AHEAD_MS)) continue
            for (match in matches[event.id].orEmpty()) {
                if (match.how != MatchReason.ChannelName || match.score < 95 || match.program != null) continue
                val slot = slots[match.channel.key] ?: continue
                // A cached match must still be for the exact feed and its current, unrenamed label.
                if (slot.channel.sourceId != match.channel.sourceId || slot.channel.name != match.channel.name) continue
                val explicit = explicitStarts[slot.channel.key]
                if ((slot.calendarClock != null && explicit == null) || !sameStart(slot.statedDate, explicit, event.startMs)) continue
                if (slot.statedDate == null && explicit == null) {
                    val updated = playlistUpdated[slot.channel.sourceId] ?: continue
                    if (updated !in (now - FRESH_SLOT_MS)..now || kotlin.math.abs(event.startMs - updated) > FRESH_SLOT_MS) continue
                }
                candidates.getOrPut(slot.channel.key) { ArrayList() }.add(event)
            }
        }
        return buildMap {
            for ((key, slot) in slots) {
                val match = candidates[key].orEmpty().distinctBy { it.id }.singleOrNull()
                if (match?.state == GameState.POST) continue
                val start = explicitStarts[key] ?: match?.startMs ?: continue
                val knownEnd = match?.endMs?.takeIf { it in (start + MINUTE_MS)..(start + MAX_EVENT_MS) }
                val minutes = match?.let { SportsCatalog.league(it.leagueId)?.minutes } ?: 120
                val stop = knownEnd ?: start + minutes.coerceIn(30, 360) * MINUTE_MS
                if (stop <= now || start > now + LOOK_AHEAD_MS) continue
                put(key, EpgProgram(startMs = start, stopMs = stop, title = slot.title,
                    channelNameSchedule = if (knownEnd == null) ChannelNameSchedule.ESTIMATED_END else ChannelNameSchedule.KNOWN_END))
            }
        }
    }

    private fun sameStart(date: LocalDate?, explicit: Long?, startMs: Long): Boolean {
        if (explicit != null) return kotlin.math.abs(startMs - explicit) <= 2 * MINUTE_MS
        date ?: return true
        val instant = Instant.ofEpochMilli(startMs)
        return date == instant.atZone(eastern).toLocalDate() || date == instant.atZone(ZoneOffset.UTC).toLocalDate()
    }

    fun merge(
        provider: Map<String, List<EpgProgram>>,
        estimated: Map<String, EpgProgram>,
        manualAssignments: Set<String>,
    ): Map<String, List<EpgProgram>> = buildMap {
        for ((key, entry) in estimated) {
            if (key in manualAssignments) continue
            val origin = provider[key].orEmpty()
            if (origin.any { it.startMs < entry.stopMs && it.stopMs > entry.startMs && !isExplicitGuidePlaceholder(it.title) }) continue
            val kept = ArrayList<EpgProgram>(origin.size + 3)
            for (p in origin) {
                if (p.stopMs <= entry.startMs || p.startMs >= entry.stopMs) kept += p
                else {
                    if (p.startMs < entry.startMs) kept += p.copy(stopMs = entry.startMs)
                    if (p.stopMs > entry.stopMs) kept += p.copy(startMs = entry.stopMs)
                }
            }
            kept += entry
            kept.sortBy { it.startMs }
            put(key, kept)
        }
    }
}
