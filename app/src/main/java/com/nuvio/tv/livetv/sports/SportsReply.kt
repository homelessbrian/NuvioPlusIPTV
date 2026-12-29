package com.nuvio.tv.livetv.sports

import com.squareup.moshi.JsonReader
import java.io.File
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ByteString.Companion.decodeHex
import okio.buffer
import okio.sink
import okio.source
import org.json.JSONArray
import org.json.JSONObject

/**
 * A feed's reply as it came, kept in small pieces rather than as one long text. A busy league's
 * scoreboard is a megabyte or more and is asked for again every 30 seconds: as one text, plus the
 * bytes it is made from, each reply was several big blocks of memory that made Android stop to clean
 * up. Reading the pieces also leaves out what no screen shows (see [JsonSkim]).
 */
internal class SportsReply private constructor(private val body: Buffer) {

    /** The same answer gives the same number, without reading what it says. */
    val fingerprint: Long by lazy(LazyThreadSafetyMode.NONE) { body.md5().asByteBuffer().long xor body.size }

    /** The reply as the usual tree, without what [skim] passes over. The reply itself isn't used up. */
    fun read(skim: JsonSkim): JSONObject = skim.read(body.clone())

    fun readList(skim: JsonSkim): JSONArray = skim.readList(body.clone())

    /** What stands before the first line break ("" when there is none), and everything after it. */
    fun splitLine(): Pair<String, SportsReply> {
        val rest = body.clone()
        val end = rest.indexOf('\n'.code.toByte())
        if (end < 0L) return "" to this
        val head = rest.readUtf8(end)
        rest.skip(1)
        return head to SportsReply(rest)
    }

    /** Saves the reply to [file], after [head]. */
    fun saveTo(file: File, head: String = "") = file.sink().buffer().use { out ->
        out.writeUtf8(head)
        out.writeAll(body.clone())
    }

    override fun toString(): String = body.clone().readUtf8()

    companion object {
        private val BOM = "efbbbf".decodeHex()

        fun of(text: String) = SportsReply(Buffer().writeUtf8(text))

        fun of(file: File) = SportsReply(Buffer().also { all -> file.source().use { all.writeAll(it) } })

        fun of(body: ResponseBody): SportsReply {
            // JSON is UTF-8; anything a server labels otherwise is turned into it first.
            if (body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8 != Charsets.UTF_8) return of(body.string())
            val all = Buffer()
            body.source().readAll(all)
            if (all.rangeEquals(0, BOM)) all.skip(BOM.size.toLong())
            return SportsReply(all)
        }
    }
}

/**
 * Reads a JSON reply without the branches the app has no use for: everything under a name in [skip],
 * at any depth, is passed over without being made into objects. In ESPN's replies that is most of it
 * (links, articles, tickets, most of the betting, calendars). The rest comes out exactly as [JSONObject] reads it.
 *
 * Never put a name in [skip] that a parser reads (SportsReplyTest looks for that).
 * [known]: names that come up all the time, so they aren't made anew for every game or play.
 * [inside]: names that are read another way below them.
 */
internal class JsonSkim(skip: Set<String>, known: Set<String>, inside: Map<String, JsonSkim> = emptyMap()) {
    val skipped: Set<String> = skip
    private val names = (skip + (known - skip)).toTypedArray()
    private val firstKept = skip.size
    private val options = JsonReader.Options.of(*names)
    private val below = Array(names.size) { inside[names[it]] ?: this }

    fun read(source: BufferedSource): JSONObject = readObject(open(source))

    fun readList(source: BufferedSource): JSONArray = readArray(open(source))

    private fun open(source: BufferedSource) = JsonReader.of(source).apply { isLenient = true }

    private fun readObject(reader: JsonReader): JSONObject {
        val out = JSONObject()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.selectName(options)
            when {
                name < 0 -> out.put(reader.nextName(), readValue(reader))
                name < firstKept -> reader.skipValue()
                else -> out.put(names[name], below[name].readValue(reader))
            }
        }
        reader.endObject()
        return out
    }

    private fun readArray(reader: JsonReader): JSONArray {
        val out = JSONArray()
        reader.beginArray()
        while (reader.hasNext()) out.put(readValue(reader))
        reader.endArray()
        return out
    }

    private fun readValue(reader: JsonReader): Any = when (reader.peek()) {
        JsonReader.Token.BEGIN_OBJECT -> readObject(reader)
        JsonReader.Token.BEGIN_ARRAY -> readArray(reader)
        JsonReader.Token.NUMBER -> number(reader.nextString())
        JsonReader.Token.BOOLEAN -> reader.nextBoolean()
        JsonReader.Token.NULL -> { reader.nextNull<Any>(); JSONObject.NULL }
        else -> reader.nextString()
    }

    /** As org.json does it: a whole number is an Int (a Long when it has to be), any other a Double. */
    private fun number(text: String): Any {
        val whole = if ('.' in text) null else text.toLongOrNull()
        return when {
            whole == null -> text.toDoubleOrNull() ?: text
            whole in Int.MIN_VALUE..Int.MAX_VALUE -> whole.toInt()
            else -> whole
        }
    }

    companion object {
        /** A bookmaker's odds on a scoreboard, for [SportsSpreads.read]: the spread alone, and what it opened at. */
        val ODDS = JsonSkim(
            skip = setOf(
                "provider", "overUnder", "overOdds", "underOdds", "homeTeamOdds", "awayTeamOdds", "drawOdds", "moneyline",
                "total", "open", "current", "link", "links", "header", "footer",
            ),
            known = setOf("details", "spread", "pointSpread"),
            inside = mapOf("pointSpread" to JsonSkim(skip = setOf("away", "close", "current", "odds", "link"), known = setOf("home", "open", "line")))
        )

        /** Every book's odds for one game, for [SportsSpreads.readOdds]. */
        val GAME_ODDS = JsonSkim(
            skip = setOf(
                "\$ref", "links", "team", "moneyLine", "total", "over", "under", "overUnder", "overOdds", "underOdds", "drawOdds",
                "propBets", "bettingOdds", "spreadOdds", "fraction", "decimal",
            ),
            known = setOf(
                "items", "provider", "name", "details", "spread", "homeTeamOdds", "awayTeamOdds", "open", "close", "current",
                "pointSpread", "american", "alternateDisplayValue", "displayValue", "id", "priority", "favorite", "underdog",
            )
        )

        /** For [SportsFeeds.parseScoreboard]. */
        val SCOREBOARD = JsonSkim(
            skip = setOf(
                "links", "leaders", "statistics", "tickets", "headlines", "highlights", "calendar",
                "season", "format", "probables", "series", "details", "athletesInvolved", "lastPlay", "address",
                "images", "uid", "guid", "featuredAthletes", "relatedVideos", "videos", "news", "weather",
            ),
            known = setOf(
                "abbreviation", "alternateColor", "athlete", "broadcast", "broadcasts", "clock", "color", "competitions",
                "competitors", "completed", "conferenceCompetition", "date", "description", "detail", "displayClock",
                "displayName", "displayValue", "events", "fullName", "geoBroadcasts", "headline", "homeAway", "id",
                "isActive", "lang", "linescores", "location", "logo", "market", "media", "name", "names", "neutralSite",
                "notes", "odds", "order", "period", "recent", "records", "region", "score", "shortDetail", "shortDisplayName",
                "shortName", "situation", "state", "status", "summary", "team", "timeValid", "type", "value", "venue",
                "winner",
            ),
            inside = mapOf("odds" to ODDS)
        )

        /** For [SportsFeeds.parseSchedule]: a season's games come in the scoreboard's shape. */
        val SCHEDULE = SCOREBOARD

        /** For [SportsFeeds.parseTeams]. */
        val TEAMS = JsonSkim(
            skip = setOf("links", "uid", "guid", "images", "venue", "nextEvent", "athletes", "statistics"),
            known = setOf(
                "abbreviation", "alternateColor", "color", "displayName", "height", "href", "id", "isActive", "isAllStar",
                "lastUpdated", "location", "logos", "name", "nickname", "rel", "shortDisplayName", "slug", "team", "width",
            )
        )

        /** For [Standings.parseEspn]. */
        val STANDINGS = JsonSkim(
            skip = setOf("links", "uid", "guid", "images", "venue"),
            known = setOf(
                "abbreviation", "description", "displayName", "displayValue", "entries", "href", "id", "isActive", "location",
                "logos", "name", "shortDisplayName", "stats", "summary", "team", "type", "value",
            )
        )

        /** For [SportsEventCodec]: the app's own files, where nothing is left out. */
        val SAVED_GAMES = JsonSkim(
            skip = emptySet(),
            known = setOf(
                "i", "l", "t", "st", "n", "nt", "sub", "s", "a", "h", "b", "si", "src", "p", "e", "no", "sc", "nc", "na", "rd",
                "wk", "end", "w", "sd", "d", "ab", "ss", "m", "r", "id", "f", "lo", "c", "c2", "lg", "tr", "rk", "of", "pe",
            )
        )

        private val SUMMARY_SKIP = setOf(
            "links", "logos", "images", "uid", "guid", "news", "article", "odds", "pickcenter", "againstTheSpread",
            "drives", "seasonseries", "atBats", "ticketsInfo", "tickets", "wallclock", "format", "calendar",
            "descriptions", "keys", "alternateColor", "probables", "coordinate", "broadcasts", "geoBroadcasts", "videos",
        )
        private val SUMMARY_KNOWN = setOf(
            "abbreviation", "active", "athlete", "athletes", "awayScore", "clock", "displayName", "displayValue", "headshot",
            "homeScore", "homeWinPercentage", "href", "id", "jersey", "label", "name", "number", "participants", "period",
            "playId", "position", "scoreValue", "scoringPlay", "sequenceNumber", "shootingPlay", "shortName", "starter",
            "stats", "team", "text", "tiePercentage", "type", "value",
        )

        /** For a game's details: [SportsFeeds.parseSummary], [SportsExtras] and [SportsMatchIncidents]. */
        val SUMMARY = JsonSkim(SUMMARY_SKIP, SUMMARY_KNOWN)

        /** The same with the game's videos (see [SportsVideos.espn]), which only a finished game shows. */
        val SUMMARY_WITH_VIDEOS = JsonSkim(
            SUMMARY_SKIP - "videos", SUMMARY_KNOWN + "videos",
            inside = mapOf("videos" to JsonSkim(skip = setOf("images", "keywords", "gameId", "playId"), known = setOf("links", "href")))
        )
    }
}
