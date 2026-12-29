package com.nuvio.tv.livetv.sports

import kotlin.math.abs
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/**
 * The point spread of each game ("KC -3.5"). Kept beside the games rather than in them, so a line that moves is not
 * a changed game (the rows and the channel search are worked out again for those); only what shows the line looks
 * here, and only with Point Spread on in Sports settings.
 *
 * Before a game it comes out of the scoreboards the app reads anyway. ESPN takes it off those once the game starts,
 * so for a started game that is on screen ([want]) the line it closed at is asked for, once (see [SportsSpreadLookup]).
 * Until that is in, the last line from before the start stands. A game to come that no scoreboard had a line for is
 * asked for too: the week ahead is read again only every few hours, and a team's own schedule has no lines at all.
 */
internal object SportsSpreads {
    /**
     * [home]: the home team's line, -3.5 when it is favoured by 3.5. [open]: the first line there was, when known.
     * [closed]: the line the game started at, which stays what it is.
     */
    data class Line(val home: Double, val startMs: Long, val open: Double? = null, val closed: Boolean = false)

    /** Older games are asked for again when they come on screen. */
    private const val KEEP_MS = 30 * 24 * 3_600_000L
    private const val SAME_GAME_MS = 12 * 3_600_000L
    private const val AHEAD_MS = 8 * 24 * 3_600_000L

    private val _lines = MutableStateFlow<Map<String, Line>>(emptyMap())
    /** By event id. */
    val lines: StateFlow<Map<String, Line>> = _lines.asStateFlow()

    private val _wanted = MutableSharedFlow<SportsEvent>(extraBufferCapacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Games on screen whose line isn't known: started ones the closing line of, others any at all. */
    val wanted: SharedFlow<SportsEvent> = _wanted.asSharedFlow()

    /** [game] is on screen with its spread. */
    fun want(game: SportsEvent, now: Long = System.currentTimeMillis()) {
        if (missing(game, now)) _wanted.tryEmit(game)
    }

    fun missing(game: SportsEvent, now: Long): Boolean = when (game.state) {
        GameState.LIVE, GameState.POST -> _lines.value[game.id]?.closed != true
        // No book has a line much further ahead.
        GameState.PRE -> game.id !in _lines.value && game.startMs < now + AHEAD_MS
        else -> false
    }

    /** Lines just read; the same numbers again change nothing. */
    fun learn(found: Map<String, Line>) = _lines.update { old ->
        val changed = found.mapValues { (id, line) -> newer(old[id], line) }.filter { (id, line) -> old[id] != line }
        if (changed.isEmpty()) old else old + changed
    }

    private fun newer(old: Line?, new: Line): Line = when {
        old == null -> new
        // A scoreboard from before the start that is only read now. (A game that was moved to another day is a new one.)
        old.closed && !new.closed && abs(old.startMs - new.startMs) < SAME_GAME_MS -> old
        new.open == null -> new.copy(open = old.open)
        else -> new
    }

    /** [game]'s line in the scoreboard's [event] it was read from; null when ESPN gives none (yet), or it has started. */
    fun read(event: JSONObject, game: SportsEvent): Line? {
        if (game.state != GameState.PRE) return null
        val home = game.home?.team ?: return null
        val away = game.away?.team ?: return null
        val books = event.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("odds") ?: return null
        for (i in 0 until books.length()) {
            val book = books.optJSONObject(i) ?: continue
            val line = homeLine(book, home.abbr, away.abbr) ?: continue
            val open = book.optJSONObject("pointSpread")?.optJSONObject("home")?.optJSONObject("open")?.let { points(it, "line") }
            return Line(line, game.startMs, open)
        }
        return null
    }

    /**
     * [game]'s line in ESPN's own page of [odds] for it, which keeps the lines each book opened and closed at.
     * Seasons before 2025 have one line per book, without saying when it was from.
     */
    fun readOdds(odds: JSONObject, game: SportsEvent): Line? {
        val home = game.home?.team ?: return null
        val away = game.away?.team ?: return null
        val items = odds.optJSONArray("items") ?: return null
        // Not the lines a book gives during the game, which follow the score.
        val books = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            .filterNot { DURING_GAME.containsMatchIn(it.optJSONObject("provider")?.optString("name").orEmpty()) }
        // Before the start nothing has closed yet, whatever stands there.
        if (game.state != GameState.PRE) for (book in books) {
            val close = moment(book, "close") ?: continue
            return Line(close, game.startMs, moment(book, "open"), closed = true)
        }
        for (book in books) {
            val line = homeLine(book, home.abbr, away.abbr) ?: moment(book, "current") ?: moment(book, "close") ?: continue
            return Line(line, game.startMs, moment(book, "open"), closed = game.state == GameState.POST)
        }
        return null
    }

    /** The home team's line at "open", "close" or "current". */
    private fun moment(book: JSONObject, name: String): Double? {
        fun side(key: String) = book.optJSONObject(key)?.optJSONObject(name)?.optJSONObject("pointSpread")
            ?.let { points(it, "american") ?: points(it, "alternateDisplayValue") }
        return side("homeTeamOdds") ?: side("awayTeamOdds")?.let { 0.0 - it }
    }

    /** "-3.5", "+7", "PK". */
    private fun points(from: JSONObject, name: String): Double? {
        val text = from.optString(name).trim()
        if (EVEN.matches(text)) return 0.0
        return text.toDoubleOrNull()?.takeIf { abs(it) < MONEY_LINE }?.plus(0.0)
    }

    /**
     * "spread" is the home team's number. "details" names the favourite ("KC -3.5"), so when it gives the same number
     * it settles whose it is; in hockey, baseball and soccer it is the money line instead ("COL -162").
     */
    private fun homeLine(book: JSONObject, home: String, away: String): Double? {
        val spread = book.optDouble("spread", Double.NaN).takeIf { !it.isNaN() && abs(it) < MONEY_LINE }
        val (team, points) = FAVOURITE.matchEntire(book.optString("details").trim())?.destructured ?: return spread
        val number = points.toDouble()
        return when {
            abs(number) >= MONEY_LINE || (spread != null && abs(spread) != abs(number)) -> spread
            team.equals(home, ignoreCase = true) -> number
            team.equals(away, ignoreCase = true) -> -number
            else -> spread
        }
    }

    private val FAVOURITE = Regex("""^(\S+) ([+-]\d+(?:\.\d+)?)$""")
    private val EVEN = Regex("PK|PICK|EVEN", RegexOption.IGNORE_CASE)
    private val DURING_GAME = Regex("""\bLive\b""", RegexOption.IGNORE_CASE)
    /** A money line is at least 100 either way, and no spread comes near it. */
    private const val MONEY_LINE = 100.0

    /** "KC -3.5": the favourite and what it gives. "PK" when neither is favoured. */
    fun label(game: SportsEvent, line: Line): String? = label(game, line.home)

    /** What the line opened at, the same way; null when not known. */
    fun openLabel(game: SportsEvent, line: Line): String? = line.open?.let { label(game, it) }

    private fun label(game: SportsEvent, home: Double): String? {
        val favourite = (if (home <= 0) game.home else game.away)?.team ?: return null
        if (home == 0.0) return "PK"
        return "${favourite.abbr.ifBlank { favourite.name }} -${number(home)}"
    }

    /** 3.0 as "3", 3.5 as "3.5"; without its sign. */
    fun number(points: Double): String = abs(points).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }

    /**
     * How many points the home team is past the spread at the score as it stands: below 0 the away team is covering,
     * 0 is a push. Null without a score to go by.
     */
    fun margin(game: SportsEvent, line: Line): Double? {
        if (!game.hasScore) return null
        // Bets on soccer end with the 90 minutes, and a score after extra time no longer says what it was then.
        if (SportsCatalog.league(game.leagueId)?.sport == Sport.FOOTBALL && EXTRA_TIME.containsMatchIn(game.status.orEmpty())) return null
        val home = game.home?.score?.trim()?.toDoubleOrNull() ?: return null
        val away = game.away?.score?.trim()?.toDoubleOrNull() ?: return null
        return home - away + line.home
    }

    /** How the favourite is doing against the spread. */
    enum class Cover { YES, NO, PUSH }

    /** Null without a score to go by, or without a favourite to say it of. */
    fun cover(game: SportsEvent, line: Line): Cover? {
        val margin = margin(game, line) ?: return null
        return when {
            line.home == 0.0 -> null
            margin == 0.0 -> Cover.PUSH
            (margin > 0) == (line.home < 0) -> Cover.YES
            else -> Cover.NO
        }
    }

    /** "AET", "FT-Pens", and the clock during it ("105'"; the end of a normal game is "90'+4'"). */
    private val EXTRA_TIME = Regex("""AET|\bET\b|pen|extra|^(?:9[1-9]|1\d\d)'""", RegexOption.IGNORE_CASE)

    fun encode(lines: Map<String, Line>): String = JSONObject().apply {
        lines.forEach { (id, l) -> put(id, JSONArray().put(l.home).put(l.startMs).put(l.open ?: JSONObject.NULL).put(l.closed)) }
    }.toString()

    /** Lines saved by [encode], without games long over. What was read since the app started is newer and stays. */
    fun load(text: String, now: Long) {
        val saved = JSONObject(text)
        val kept = HashMap<String, Line>()
        saved.keys().forEach { id ->
            val l = saved.optJSONArray(id) ?: return@forEach
            val line = Line(l.optDouble(0, Double.NaN), l.optLong(1), l.optDouble(2, Double.NaN).takeIf { !it.isNaN() }, l.optBoolean(3))
            if (!line.home.isNaN() && line.startMs > now - KEEP_MS) kept[id] = line
        }
        _lines.update { read -> kept + read.mapValues { (id, line) -> newer(kept[id], line) } }
    }
}
