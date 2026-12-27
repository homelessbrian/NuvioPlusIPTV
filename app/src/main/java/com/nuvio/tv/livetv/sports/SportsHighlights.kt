package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.ForkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/*
 * The "Highlights & Recaps" row of a sport or league page. Two sources into one list, newest first:
 *   - ESPN's own league videos (the league's /news feed): direct HLS or MP4 links;
 *   - the league's official YouTube channel, through its free public feed (no key, no quota, nothing scraped):
 *     https://www.youtube.com/feeds/videos.xml?channel_id=<ID>, the latest uploads with id, title, date and thumbnail.
 * A clip plays through the player that already exists: SportsVideos.match() builds the list line, SportsViewModel.playReplay()
 * works a YouTube link out in the app (InAppYouTubeExtractor) and opens the Nuvio player. Never a browser, never another app.
 * Results are kept for a quarter of an hour; a feed that fails says nothing and the others still show.
 */
internal object SportsHighlights {
    enum class ClipKind(val label: String) { HIGHLIGHTS("HIGHLIGHTS"), RECAP("RECAP"), PROMO("PROMO"), PRESSER("PRESSER") }

    class Clip(
        val id: String,
        val title: String,
        val kind: ClipKind,
        val seconds: Int?,
        val thumb: String?,
        /** A direct link (ESPN) or a youtube.com/watch address (worked out when it is played). */
        val url: String,
        val from: String,
        val publishedMs: Long,
        /** A YouTube Short (a vertical clip): the card marks it with a small icon. */
        val short: Boolean = false,
    ) {
        /** The same clip as the video the player already knows how to open. */
        fun asVideo() = SportsVideos.Video(
            id = id, title = title,
            kind = when (kind) { ClipKind.RECAP -> SportsVideos.Kind.RECAP; ClipKind.HIGHLIGHTS -> SportsVideos.Kind.HIGHLIGHTS; else -> SportsVideos.Kind.PLAY },
            from = from, seconds = seconds, url = url, short = short,
        )
    }

    private val http: OkHttpClient by lazy {
        ForkHttp.builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).followRedirects(true).addInterceptor(com.nuvio.tv.livetv.data.AroundVpn.interceptor(com.nuvio.tv.livetv.data.AroundVpn.SPORTS))
            .build()
    }

    private const val TTL_MS = 15L * 60_000
    private val cache = object : LinkedHashMap<String, Pair<Long, List<Clip>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<Clip>>>?) = size > 40
    }

    private fun get(url: String): String? = try {
        http.newCall(Request.Builder().url(url).header("User-Agent", "NuvioTV-Sports/1.0").build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    } catch (_: java.io.IOException) { null } catch (_: RuntimeException) { null }

    // ------------------------------------------------------------------ the official channels (RSS)

    /**
     * Official league channels by league, matched on the league id or its name. Every channel id here was
     * checked against the channel's own RSS feed. A feed that returns nothing is skipped without a word.
     */
    private val CHANNELS: List<Pair<Regex, List<Pair<String, String>>>> = listOf(
        Regex("ufc|mma/ufc", RegexOption.IGNORE_CASE) to listOf("UCvgfXK4nTYKudb0rFR6noLA" to "UFC"),
        Regex("eng\\.1|premier league", RegexOption.IGNORE_CASE) to listOf("UCG5qGWdu8nIRZqJ_GgDwQ-w" to "Premier League"),
        Regex("ger\\.1|bundesliga", RegexOption.IGNORE_CASE) to listOf("UC6UL29enLNe4mqwTfAyeNuw" to "Bundesliga"),
        Regex("esp\\.1|laliga", RegexOption.IGNORE_CASE) to listOf("UCTv-XvfzLX3i4IGWAm4sbmA" to "LaLiga"),
        Regex("basketball/nba$|^nba$", RegexOption.IGNORE_CASE) to listOf("UCWJ2lWNubArHWmf3FIHbfcQ" to "NBA"),
        Regex("formula 1|\\bf1\\b|racing/f1", RegexOption.IGNORE_CASE) to listOf("UCB_qr75-ydFVKSF9Dmo6izg" to "Formula 1"),
        Regex("tennis/atp|atp tour", RegexOption.IGNORE_CASE) to listOf("UCbcxFkd6B9xUU54InHv4Tig" to "ATP Tour"),
        // Every UEFA competition (Champions League, Europa League, Conference League, Nations League, EURO and its
        // qualifiers, Super Cup, the women's ones): UEFA's own channel. Matched on the league id only, so the AFC, CAF and
        // CONCACAF "Champions" competitions are not given UEFA's videos.
        Regex("^soccer/uefa\\.", RegexOption.IGNORE_CASE) to listOf("UCyGa1YEx9ST66rYrJTGIKOw" to "UEFA"),
        Regex("^soccer/ita\\.1$", RegexOption.IGNORE_CASE) to listOf("UCBJeMCIeLQos7wacox4hmLQ" to "Serie A"),
        Regex("^soccer/usa\\.1$", RegexOption.IGNORE_CASE) to listOf("UCSZbXT5TLLW_i-5W8FZpFsg" to "MLS"),
        Regex("^football/nfl$", RegexOption.IGNORE_CASE) to listOf("UCDVYQ4Zhbm3S2dlz7P1GBDg" to "NFL"),
        Regex("^hockey/nhl$", RegexOption.IGNORE_CASE) to listOf("UCqFMzb-4AUf6WAIbl132QKA" to "NHL"),
        Regex("^baseball/mlb$", RegexOption.IGNORE_CASE) to listOf("UCoLrcjPV5PbUrUyXq5mjc_A" to "MLB"),
    )

    private fun channelsFor(league: League): List<Pair<String, String>> =
        CHANNELS.firstOrNull { (re, _) -> re.containsMatchIn(league.id) || re.containsMatchIn(league.name) }?.second.orEmpty()

    private val ENTRY = Regex("<entry>([\\s\\S]*?)</entry>")
    private fun tag(block: String, name: String) = Regex("<$name>([^<]*)</$name>").find(block)?.groupValues?.get(1)?.trim()

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")

    private fun rss(channelId: String, from: String): List<Clip> {
        val xml = get("https://www.youtube.com/feeds/videos.xml?channel_id=$channelId") ?: return emptyList()
        val out = ArrayList<Clip>()
        for (m in ENTRY.findAll(xml)) {
            val b = m.groupValues[1]
            val id = tag(b, "yt:videoId") ?: continue
            val title = unescape(tag(b, "title") ?: continue)
            if (isShort(title)) continue
            // YouTube's feed links a Short as youtube.com/shorts/<id> (a normal upload as /watch?v=): the card gets the icon.
            val short = SHORTS_LINK.containsMatchIn(b)
            val thumb = Regex("<media:thumbnail[^>]*url=\"([^\"]+)\"").find(b)?.groupValues?.get(1) ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
            val at = tag(b, "published")?.let { SportsFeeds.parseIso(it) } ?: 0L
            out += Clip("yt:$id", title, kindOf(title), null, thumb, "https://www.youtube.com/watch?v=$id", from, at, short)
        }
        return out
    }

    private val SHORTS_LINK = Regex("<link[^>]+href=\"https?://(?:www\\.|m\\.)?youtube\\.com/shorts/")

    /** Vertical clips and reaction snippets are not what the row is for. */
    private fun isShort(title: String) = title.contains("#shorts", true)

    /** With scores hidden, a clip's own title and picture stay hidden ("Bears beat Lions 24-17"); only a preview's can't tell anything. */
    fun nameHidden(kind: ClipKind, hideScores: Boolean): Boolean = hideScores && kind != ClipKind.PROMO

    /** What a title says it is, in the row's four words. */
    fun kindOf(title: String): ClipKind {
        val t = YtMatch.fold(title)
        return when {
            "press conference" in t || "presser" in t || "post fight" in t || "post match" in t -> ClipKind.PRESSER
            "trailer" in t || "preview" in t || "promo" in t || "countdown" in t || "teaser" in t || "official trailer" in t -> ClipKind.PROMO
            "recap" in t || "full match" in t || "summary" in t || "review" in t -> ClipKind.RECAP
            else -> ClipKind.HIGHLIGHTS
        }
    }

    // ------------------------------------------------------------------ ESPN league videos

    private fun espn(league: League): List<Clip> {
        val path = league.espnPath ?: return emptyList()
        val body = get("https://site.api.espn.com/apis/site/v2/sports/$path/news") ?: return emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        // The videos sit in a "videos" array, or under each article ("video" / "videos"): all are gathered, then read by the
        // same code that reads a game's videos (HLS first, then MP4).
        val all = JSONArray()
        root.optJSONArray("videos")?.let { for (i in 0 until it.length()) all.put(it.get(i)) }
        root.optJSONArray("articles")?.let { arts ->
            for (i in 0 until arts.length()) {
                val a = arts.optJSONObject(i) ?: continue
                a.optJSONArray("videos")?.let { v -> for (j in 0 until v.length()) all.put(v.get(j)) }
                a.optJSONObject("video")?.let { all.put(it) }
            }
        }
        if (all.length() == 0) return emptyList()
        val parsed = SportsVideos.espn(JSONObject().put("videos", all))
        // The thumbnail and the date come from the same objects, in the same order the parser keeps (it skips entries without a link or title).
        val byId = HashMap<String, JSONObject>()
        for (i in 0 until all.length()) all.optJSONObject(i)?.let { byId["espn:" + it.optString("id")] = it }
        return parsed.map { v ->
            val o = byId[v.id]
            val thumb = o?.optString("thumbnail")?.takeIf { it.startsWith("http") }
                ?: o?.optJSONObject("posterImages")?.optJSONObject("default")?.optString("href")?.takeIf { it.startsWith("http") }
            val at = (o?.optString("lastModified")?.ifBlank { null } ?: o?.optString("originalPublishDate")?.ifBlank { null })?.let { SportsFeeds.parseIso(it) } ?: 0L
            Clip(v.id, v.title, if (v.kind == SportsVideos.Kind.RECAP) ClipKind.RECAP else kindOf(v.title), v.seconds, thumb, v.url, "ESPN", at, v.short)
        }
    }

    // ------------------------------------------------------------------ the row

    /** The clips for [league]: ESPN's and the official channel's, newest first. Empty (never an error) when neither has any. */
    suspend fun forLeague(league: League): List<Clip> = withContext(Dispatchers.IO) {
        val key = league.id
        synchronized(cache) { cache[key] }?.let { (at, list) -> if (System.currentTimeMillis() - at < TTL_MS) return@withContext list }
        val merged = coroutineScope {
            val a = async { runCatching { espn(league) }.getOrDefault(emptyList()) }
            val feeds = channelsFor(league).map { (id, name) -> async { runCatching { rss(id, name) }.getOrDefault(emptyList()) } }
            (a.await() + feeds.flatMap { it.await() })
        }
        val list = merged.distinctBy { it.id }.sortedByDescending { it.publishedMs }.take(24)
        // An empty answer is kept only briefly (it may be a failed feed), so the row tries again soon.
        synchronized(cache) { cache[key] = (if (list.isEmpty()) System.currentTimeMillis() - TTL_MS + 60_000L else System.currentTimeMillis()) to list }
        list
    }

    /**
     * A finished game's highlights and recaps from its league's row (the official channel's uploads and ESPN's league
     * videos): the ones naming both teams that came out after the game started and within a few days of it (see YtMatch).
     * No request of its own: the row's list, kept a quarter of an hour, is shared with the league page.
     */
    suspend fun forGame(league: League, ev: SportsEvent): List<Clip> {
        if (ev.away == null || ev.home == null) return emptyList()
        val clips = forLeague(league)
        if (clips.isEmpty()) return emptyList()
        val m = YtMatch.of(ev, league.sport)
        return clips.filter { c ->
            (c.kind == ClipKind.HIGHLIGHTS || c.kind == ClipKind.RECAP) && c.publishedMs > 0 &&
                m.channelFits(c.title, c.publishedMs, league.sport.name, false)
        }
    }

    /**
     * The best clip for one event (the UFC trailer or highlights): the official feed's upload whose title carries the card's
     * number ("UFC 335") or both main-event surnames, trailers for a card still to come, highlights for one that is over.
     */
    suspend fun forEvent(league: League, ev: SportsEvent): Clip? {
        val clips = forLeague(league)
        val num = PosterEngine.eventNumber(ev.title)
        val fighters = PosterEngine.fighterTokens(ev.title)
        val over = ev.state == GameState.POST
        val scored = clips.mapNotNull { c ->
            val t = YtMatch.fold(c.title)
            var s = 0
            if (num != null && Regex("\\b$num\\b").containsMatchIn(t)) s += 3
            if (fighters.size >= 2 && fighters.all { it in t }) s += 3
            if (s == 0) return@mapNotNull null
            if (over && c.kind == ClipKind.HIGHLIGHTS) s += 1
            if (!over && c.kind == ClipKind.PROMO) s += 1
            c to s
        }
        return scored.maxByOrNull { it.second }?.first
    }
}
