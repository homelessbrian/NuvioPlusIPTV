package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.formatClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Made once: making a pattern is slow, and these were made again on every call.
private val ROUND_AT_START = Regex("""^Round \d+""")
private val WEEK_NUMBER = Regex("""Week \d+""")

// ------------------------------------------------------------------ colors

/**
 * A team's color that reads on a dark screen. Always the same for the same team, wherever it's shown: the rule the game
 * cards follow ([com.nuvio.tv.livetv.mui.knownTeamPaint]), and for a team it knows nothing about, the feed's color, or the
 * alternate one when the main one is near white.
 */
internal fun teamColor(t: TeamInfo?): Color {
    t?.let { com.nuvio.tv.livetv.mui.knownTeamPaint(it) }?.let { return it }
    val known = t?.let { TeamColors.paint(it) }
    val main = known?.color?.let { Color(it) }
    val alt = known?.altColor?.let { Color(it) }
    val pick = when {
        main == null -> alt
        main.luminance() > 0.62f && alt != null && alt.luminance() < 0.62f -> alt
        else -> main
    }
    return pick ?: Color(0xFF3A4150)
}

internal fun leagueColor(l: League?): Color = Color(l?.color ?: 0xFF2A2F3A)

// ------------------------------------------------------------------ words for times and states

internal fun startLabel(context: Context, ev: SportsEvent, use24h: Boolean): String = when {
    ev.hasTime -> formatClock(ev.startMs, use24h)
    // Several days (a tournament, a race weekend): when it begins, not "All day".
    ev.endMs != null && ev.endMs - ev.startMs > 20 * 3_600_000L -> context.inAppLanguage().getString(R.string.iptv_sports_starts)
    else -> context.inAppLanguage().getString(R.string.iptv_calendar_all_day)
}

/** "in 1 h 51", "in 12 min", "Tonight", "Tomorrow". */
internal fun untilLabel(context: Context, startMs: Long, now: Long, dayEnd: Long): String {
    val m = ((startMs - now) / 60_000L).toInt()
    return when {
        m <= 0 -> context.inAppLanguage().getString(R.string.iptv_sports_starting)
        m < 60 -> context.inAppLanguage().getString(R.string.iptv_sports_in_minutes, m)
        m < 6 * 60 -> context.inAppLanguage().getString(R.string.iptv_sports_in_hours_minutes, m / 60, m % 60)
        startMs < dayEnd -> context.inAppLanguage().getString(R.string.iptv_sports_later_today)
        else -> ""
    }
}

/** What the corner of a card says: the game clock, "Started 1:00", "Final", or the start time. */
internal fun cornerStatus(context: Context, ev: SportsEvent, use24h: Boolean, hideScores: Boolean): String = when (ev.state) {
    GameState.LIVE -> if (!hideScores && displayStatus(context, ev) != null && ev.source != EventSource.GUIDE && ev.hasScore) displayStatus(context, ev)!!
    else context.inAppLanguage().getString(R.string.iptv_sports_started_at, formatClock(ev.startMs, use24h))
    GameState.POST -> if (ev.source == EventSource.GUIDE) context.inAppLanguage().getString(R.string.iptv_sports_status_ended) else (displayStatus(context, ev, hideScores) ?: context.inAppLanguage().getString(R.string.iptv_sports_status_final))
    GameState.OFF -> displayStatus(context, ev) ?: context.inAppLanguage().getString(R.string.iptv_sports_postponed)
    GameState.PRE -> startLabel(context, ev, use24h)
}

/**
 * A game's status in the language on screen, from its [SportsEvent.statusCode]. A clock ("72'"),
 * a score detail ("3rd · 4:12") and anything the feed words its own way have no code and show as
 * stored; old saved games without a code do the same. Null when there is no code and no stored text,
 * or when scores are hidden and the text would tell how the game stands ([statusTellsScore]).
 */
internal fun displayStatus(context: Context, ev: SportsEvent, hideScores: Boolean = false): String? = when (ev.statusCode) {
    "final", "ft" -> context.inAppLanguage().getString(R.string.iptv_sports_status_final)
    "live" -> context.inAppLanguage().getString(R.string.iptv_sports_status_live)
    "postponed" -> context.inAppLanguage().getString(R.string.iptv_sports_postponed)
    "halftime" -> context.inAppLanguage().getString(R.string.iptv_sports_half_time)
    "half1" -> context.inAppLanguage().getString(R.string.iptv_sports_first_half)
    "half2" -> context.inAppLanguage().getString(R.string.iptv_sports_second_half)
    "ended" -> context.inAppLanguage().getString(R.string.iptv_sports_status_ended)
    else -> ev.status?.takeUnless { hideScores && statusTellsScore(ev) }
}

// A finished game's own wording that adds how it was settled: "Final/OT", "FT-Pens", "AET".
private val SETTLED_LATE = Regex("""^(final|ft|f)\b|\b(aet|ot|so|pens?|penalties)\b""", RegexOption.IGNORE_CASE)

/**
 * True when the feed's own status text gives away how the game stands or ended. Cricket's says it
 * outright ("India need 45 runs", "Australia won by 5 wickets"); elsewhere an ending in overtime
 * or on penalties says it was level. A clock and the statuses with a code never do.
 */
internal fun statusTellsScore(ev: SportsEvent): Boolean {
    val status = ev.status
    if (ev.statusCode != null || status.isNullOrBlank()) return false
    val cricket = SportsCatalog.league(ev.leagueId)?.sport == Sport.CRICKET
    return when (ev.state) {
        GameState.LIVE -> cricket
        GameState.POST -> cricket || SETTLED_LATE.containsMatchIn(status.trim())
        else -> false
    }
}

/** A game's short note in the language on screen, from its [SportsEvent.noteCode]. Null when there is no code and no stored note. */
internal fun displayNote(context: Context, ev: SportsEvent): String? = when (ev.noteCode) {
    "tbc" -> context.inAppLanguage().getString(R.string.iptv_sports_time_to_be_confirmed)
    "starts_today" -> context.inAppLanguage().getString(R.string.iptv_sports_starts_today)
    "until" -> ev.endMs?.let { context.inAppLanguage().getString(R.string.iptv_sports_until_date, SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(it))) } ?: ev.note
    "race" -> context.inAppLanguage().getString(R.string.iptv_sports_race)
    "race_live" -> context.inAppLanguage().getString(R.string.iptv_sports_race_live)
    "race_session_live" -> ev.noteArg?.let { context.inAppLanguage().getString(R.string.iptv_sports_session_live, it) } ?: ev.note
    "race_next" -> {
        val race = ev.sessions.lastOrNull { it.race } ?: ev.sessions.lastOrNull()
        val day = race?.let { SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(it.startMs)) }
        if (ev.noteArg != null && day != null) context.inAppLanguage().getString(R.string.iptv_sports_race_next, ev.noteArg, day) else ev.note
    }
    else -> ev.note
}

/**
 * A game's subtitle in the language on screen: a leading "Round N" (TheSportsDB) or a "Week N"
 * part (ESPN) is rebuilt from [SportsEvent.round] / [SportsEvent.week]; anything else in the
 * subtitle (the ground, a headline) is feed text and stays as stored. Null when there is no subtitle.
 */
internal fun displaySubtitle(context: Context, ev: SportsEvent): String? {
    var out = ev.subtitle ?: return null
    if (ev.round != null) out = ROUND_AT_START.replaceFirst(out,
        Regex.escapeReplacement(context.inAppLanguage().getString(R.string.iptv_sports_round, ev.round)))
    if (ev.week != null) out = WEEK_NUMBER.replaceFirst(out,
        Regex.escapeReplacement(context.inAppLanguage().getString(R.string.iptv_sports_week, ev.week)))
    return out
}

/** Time bar: how far through, from the game clock when known, otherwise from the start time and usual length. */
internal fun progressOf(ev: SportsEvent, now: Long): Float {
    if (ev.state == GameState.POST) return 1f
    if (ev.state != GameState.LIVE) return 0f
    ev.progress?.let { return it }
    val league = SportsCatalog.league(ev.leagueId)
    val end = ev.endMs ?: (ev.startMs + (league?.minutes ?: 120) * 60_000L)
    return ((now - ev.startMs).toFloat() / (end - ev.startMs).coerceAtLeast(1L)).coerceIn(0.02f, 0.98f)
}

internal fun endEstimate(ev: SportsEvent): Long {
    val league = SportsCatalog.league(ev.leagueId)
    return ev.endMs?.takeIf { ev.hasTime } ?: (ev.startMs + (league?.minutes ?: 120) * 60_000L)
}

/** A followed team plays, a league you follow, a name you follow, or a reminder you set. */
internal fun isMine(ev: SportsEvent, f: SportsFollows): Boolean =
    ev.leagueId in f.leagues || ev.word != null ||
        // A followed event sport (UFC, F1, wrestling…): its events are yours (there's no team to pick).
        (ev.leagueId in f.pins && SportsCatalog.league(ev.leagueId)?.kind == LeagueKind.EVENT) ||
        ev.sides.any { f.followsTeam(ev.leagueId, it.team.id) } ||
        f.reminders.any { it.eventId == ev.id }
