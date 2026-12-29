package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import android.util.Base64
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.vpn.android.VpnHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Call
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Channel lists from installed add-ons (CNCVerse Bridge's "Clown IPTV", "EasyPlay Live TV"…),
 * used as playlists in Live TV.
 *
 * An add-on doesn't hand out channel links up front: it gives a list of channels, and the links
 * for one channel only when asked. So the saved playlist holds an [isRef] placeholder for each
 * channel ("addon-ref:…", what to ask the add-on for), and the player, Multiview, recordings and
 * Sports' channel check ask for the real link right before they open it ([pick]).
 */
/** The installed add-ons, for finding an add-on list again (see [AddonChannels.relocate]). */
@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface AddonListEntryPoint {
    fun addonRepository(): com.nuvio.tv.domain.repository.AddonRepository
}

object AddonChannels {
    private const val PREFIX = "addon-ref:"

    /** At most this many channels from one list (a runaway add-on can't fill the TV's memory). */
    private const val MAX_CHANNELS = 30_000
    /** Pages read per group (or per list, when it has no groups): enough for a 30,000 list at 100 a page. */
    private const val MAX_PAGES = 300
    /** Channels asked for per page from add-ons whose lists take a "limit" (PenguPlay's 200 otherwise). */
    private const val PAGE_LIMIT = 2000
    /**
     * Channels asked for per page of a list's own guide: guide pages carry each channel's shows
     * too (several times bigger than list pages), so fewer at once keeps each page small enough
     * for low-memory TVs (PenguPlay: ~11,700 channels with a guide).
     */
    private const val GUIDE_PAGE_LIMIT = 1000
    /** Groups read at the same time: quick, without swamping an add-on running on this TV. */
    private const val PARALLEL = 4
    /** Times one background request is sent again after "too many requests" before giving up. */
    private const val BUSY_TRIES = 6
    /** Pauses before an empty page that followed a full one is asked for again. */
    private val EMPTY_AGAIN_MS = longArrayOf(5_000L, 15_000L)
    /** AIOStreams answers an error as a normal list holding one made-up entry with such an id. */
    private const val ERROR_ENTRY = "aiostreamserror."
    /** How long a channel's links are reused (switching back, reconnecting) before asking again. */
    private const val LINKS_TTL_MS = 3 * 60_000L

    private val TYPES = setOf("tv", "channel", "channels", "live")
    private val NOT_CHANNELS = listOf("highlight", "replay", "recap", "catchup", "catch-up", "vod", "movie", "series")
    // "Support us" / donation entries in a stream list aren't the channel.
    private val NOT_A_STREAM = Regex("(?i)support us|donat|buy me a coffee|patreon|ko-fi")

    private val http: OkHttpClient by lazy {
        ForkHttp.builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(2, TimeUnit.MINUTES)
            .followRedirects(true)
            .followSslRedirects(true)
            .dns(ForkDns.provider)
            .build()
    }
    private val refreshHttp by lazy { VpnHttpClient.wrapForRefresh(http) }

    /** One channel list an add-on offers, as shown when adding one. */
    data class ListChoice(val addon: Addon, val catalog: CatalogDescriptor) {
        val listName: String get() = cleanName(catalog.name).ifBlank { catalog.id }
        val addonName: String get() = addon.displayName.ifBlank { addon.name }
    }

    /** A channel's link, as the add-on gave it. */
    data class Link(val url: String, val headers: Map<String, String>)

    /** Why a link couldn't be got, as a code: the callers resolve it to the user's language. */
    enum class AddonLinkError { DAMAGED_DETAILS, NO_LINK, NO_LONGER_OFFERS, UNREACHABLE_LOCAL, UNREACHABLE_REMOTE }

    /** The add-on couldn't be reached, or had no link for the channel. [code] says why (resolved to the user's language by [failureMessage]); [message] stays the English wording, for the report. [arg] is the name the wording needs (the list, or the channel). */
    class AddonLinkException(message: String, val code: AddonLinkError? = null, val arg: String? = null) : IOException(message)

    // ------------------------------------------------------------------ which lists

    /**
     * The channel lists the installed add-ons offer: lists of live TV channels ("tv" or "channel"
     * type) that can be read without filling anything in (a country to pick from is fine, it
     * becomes the groups). Replay and highlight lists are left out: those are videos, not channels.
     */
    fun channelLists(addons: List<Addon>): List<ListChoice> = addons.flatMap { a ->
        a.catalogs.filter { isChannelList(it) }.map { ListChoice(a, it) }
    }

    fun isChannelList(c: CatalogDescriptor): Boolean {
        if (c.apiType.lowercase(Locale.ROOT) !in TYPES) return false
        if (c.extra.any { it.isRequired && !it.name.equals("genre", true) && !it.name.equals("skip", true) }) return false
        val t = (c.id + " " + c.name).lowercase(Locale.ROOT)
        return NOT_CHANNELS.none { t.contains(it) }
    }

    /** "Clown IPTV (tv)" → "Clown IPTV"; emoji and symbols at the start dropped ("⚡SportzX…"). */
    fun cleanName(name: String): String = name
        .replace(Regex("\\s*\\((tv|channel|channels|live)\\)\\s*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("^[^\\p{L}\\p{N}]+"), "")
        .trim()

    // ------------------------------------------------------------------ finding a list again

    /** Where a list is found now, when its saved address or id stopped working. */
    data class Moved(val url: String, val type: String, val catalog: String)

    /**
     * Finds a list again after an update failed because the add-on changed: a new address (an
     * add-on reinstalled with new settings, like PenguPlay's) or a list renamed inside it. Looks in
     * the saved add-on first, then in the installed add-ons: the one offering the same list, then
     * the same add-on. Returns null when it isn't anywhere else, or nothing changed.
     */
    suspend fun relocate(pl: PlaylistSource, installed: List<Addon>): Moved? = withContext(Dispatchers.IO) {
        val oldManifest = runCatching { fetch(manifestUrl(pl.url)) }.getOrNull()
        oldManifest?.let { m ->
            findCatalog(m, pl)?.let { c ->
                val moved = Moved(pl.url, c.optString("type"), c.optString("id"))
                return@withContext moved.takeIf { it.catalog != pl.addonCatalog || !it.type.equals(pl.addonType, true) }
            }
        }
        val oldId = oldManifest?.optString("id")?.trim()?.ifBlank { null }
        val host = hostOf(split(pl.url).first)
        fun rank(a: Addon): Int = when {
            a.catalogs.any { it.id == pl.addonCatalog && it.apiType.equals(pl.addonType, true) } -> 0
            oldId != null && a.id == oldId -> 1
            hostOf(split(a.baseUrl).first) == host -> 2
            else -> 9
        }
        val candidates = installed
            .filter { it.enabled && split(it.baseUrl) != split(pl.url) && rank(it) < 9 }
            .sortedBy { rank(it) }
            .take(3)
        for (a in candidates) {
            coroutineContext.ensureActive()
            val m = runCatching { fetch(manifestUrl(a.baseUrl)) }.getOrNull() ?: continue
            findCatalog(m, pl)?.let { c -> return@withContext Moved(a.baseUrl, c.optString("type"), c.optString("id")) }
        }
        null
    }

    /**
     * The list in [manifest]: same id and type, else a channel list with the same name. (Never just
     * "the other list": a list that's really gone mustn't quietly turn into a different one.)
     */
    private fun findCatalog(manifest: JSONObject, pl: PlaylistSource): JSONObject? {
        val all = (0 until (manifest.optJSONArray("catalogs")?.length() ?: 0))
            .mapNotNull { manifest.optJSONArray("catalogs")?.optJSONObject(it) }
        all.firstOrNull { it.optString("id") == pl.addonCatalog && it.optString("type").equals(pl.addonType, true) }?.let { return it }
        val lists = all.filter { isChannelList(it) }
        val name = cleanName(pl.name)
        return lists.firstOrNull { cleanName(it.optString("name")).equals(name, true) }
    }

    /** [isChannelList] for a list as the add-on's details describe it. */
    private fun isChannelList(c: JSONObject): Boolean {
        if (c.optString("type").lowercase(Locale.ROOT) !in TYPES) return false
        val extra = c.optJSONArray("extra")
        if (extra != null) for (i in 0 until extra.length()) {
            val e = extra.optJSONObject(i) ?: continue
            val n = e.optString("name")
            if (e.optBoolean("isRequired") && !n.equals("genre", true) && !n.equals("skip", true)) return false
        }
        c.optJSONArray("extraRequired")?.let { r ->
            for (i in 0 until r.length()) r.optString(i).let { if (!it.equals("genre", true) && !it.equals("skip", true)) return false }
        }
        val t = (c.optString("id") + " " + c.optString("name")).lowercase(Locale.ROOT)
        return NOT_CHANNELS.none { t.contains(it) }
    }

    // ------------------------------------------------------------------ reading a list

    /** An add-on that keeps answering "no channels" is believed from this many times in a row, over at least [EMPTY_FOR_MS]. */
    private const val EMPTY_TIMES = 3
    private const val EMPTY_FOR_MS = 3_600_000L

    /**
     * An add-on answered "no channels" for a list that had some. [saved] is what was kept from the
     * empty answers before ("times|since"). Null = believe it now, the list really is empty (a list
     * of games with nothing on); otherwise what to keep, and the saved channels stay.
     */
    internal fun emptyAnswer(saved: String?, now: Long): String? {
        val times = (saved?.substringBefore('|')?.trim()?.toIntOrNull() ?: 0) + 1
        val since = saved?.substringAfter('|', "")?.trim()?.toLongOrNull()?.takeIf { it in 1L..now } ?: now
        return if (times >= EMPTY_TIMES && now - since >= EMPTY_FOR_MS) null else "$times|$since"
    }

    /** What [download] found: the groups in the add-on's order, and whether the list brings its own guide. */
    class Downloaded(val order: List<String>, val guide: Boolean, val channels: Int = 0)

    /**
     * The list's channels written as an M3U playlist into [out] (the same file every playlist is
     * saved in). Groups come from the list's own choices (countries, "24/7"…), in the add-on's
     * order, which is also returned; a list without them is one group, named after the channels'
     * own genre when they say one. Throws when nothing could be read at all. Also says whether the
     * list brings its own guide.
     */
    suspend fun download(pl: PlaylistSource, out: Appendable): Downloaded = withContext(Dispatchers.IO) {
        val manifest = runCatching { fetch(manifestUrl(pl.url)) }.getOrElse {
            LiveTvLoadReport.add("Add-on list \"${pl.name}\": the add-on's details couldn't be read (${reason(it)})")
            throw unreachable(pl.name, it)
        }
        val catalog = (0 until (manifest.optJSONArray("catalogs")?.length() ?: 0))
            .mapNotNull { manifest.optJSONArray("catalogs")?.optJSONObject(it) }
            .firstOrNull { it.optString("id") == pl.addonCatalog && it.optString("type").equals(pl.addonType, true) }
            ?: throw AddonLinkException(
                "The add-on no longer offers \"${pl.name}\". It may have been changed or removed.",
                AddonLinkError.NO_LONGER_OFFERS, pl.name
            )
        val genres = genreOptions(catalog)
        val limit = pageLimit(catalog)
        val listName = pl.name
        var seenTotal = ConcurrentHashMap.newKeySet<String>()
        val failed = java.util.concurrent.atomic.AtomicInteger()
        val firstError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val gate = Semaphore(PARALLEL)
        val fullest = java.util.concurrent.atomic.AtomicInteger()
        var groups: List<Pair<String, List<Meta>>> = coroutineScope {
            (genres.ifEmpty { listOf<String?>(null) }).map { genre ->
                async {
                    gate.withPermit {
                        val result = runCatching { readAll(pl, genre, seenTotal, fullest, limit = limit) }
                        result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it; failed.incrementAndGet(); firstError.compareAndSet(null, it) }
                        (genre ?: "") to result.getOrDefault(emptyList())
                    }
                }
            }.awaitAll()
        }
        var failures = failed.get()
        firstError.get()?.let {
            LiveTvLoadReport.add("Add-on list \"${pl.name}\": $failures of ${genres.size.coerceAtLeast(1)} request(s) failed (${reason(it)})")
        }
        // Nothing came back the usual way, but the list can also be asked for one day (lists with
        // their own guide, like PenguPlay's "Channels - TV"): that answer lists the same channels.
        if (groups.all { it.second.isEmpty() } && "date" in extraNames(catalog)) {
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
                .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())
            seenTotal = ConcurrentHashMap.newKeySet()
            val byDay = runCatching { readAll(pl, null, seenTotal, fullest, date = today, limit = limit) }
            byDay.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
            val metas = byDay.getOrDefault(emptyList())
            LiveTvLoadReport.add("Add-on list \"${pl.name}\": asked for today's list instead: " +
                (byDay.exceptionOrNull()?.let { "failed too (${reason(it)})" } ?: "${metas.size} channels"))
            if (metas.isNotEmpty()) {
                groups = listOf("" to metas)
                failures = 0
            } else if (byDay.isFailure) failures++
        }
        if (groups.all { it.second.isEmpty() } && failures > 0) throw unreachable(pl.name, firstError.get())
        val order = ArrayList<String>()
        var count = 0
        out.append("#EXTM3U\n")
        for ((genre, metas) in groups) {
            for (m in metas) {
                val group = genre.ifBlank { m.genre ?: listName }
                if (group !in order) order += group
                out.append("#EXTINF:-1 tvg-name=\"").append(attr(m.name)).append('"')
                m.logo?.let { out.append(" tvg-logo=\"").append(attr(it)).append('"') }
                out.append(" group-title=\"").append(attr(group)).append('"')
                out.append(',').append(m.name.replace('\n', ' ').replace('\r', ' ')).append('\n')
                out.append(ref(pl.url, m.type.ifBlank { pl.addonType }, m.id)).append('\n')
                count++
            }
        }
        LiveTvLoadReport.add("Add-on list \"${pl.name}\": $count channels in ${order.size} group(s)" +
            (if (failures > 0) ", $failures group(s) couldn't be read" else ""))
        val guide = hasGuide(manifest, catalog)
        if (guide) LiveTvLoadReport.add("Add-on list \"${pl.name}\": brings its own guide")
        Downloaded(order, guide, count)
    }

    private data class Meta(val id: String, val type: String, val name: String, val logo: String?, val genre: String?)

    private fun genreOptions(catalog: JSONObject): List<String> {
        val extra = catalog.optJSONArray("extra") ?: return legacyGenres(catalog)
        for (i in 0 until extra.length()) {
            val e = extra.optJSONObject(i) ?: continue
            if (!e.optString("name").equals("genre", true)) continue
            val opts = e.optJSONArray("options") ?: return emptyList()
            return (0 until opts.length()).mapNotNull { opts.optString(it).trim().ifBlank { null } }.distinct()
        }
        return legacyGenres(catalog)
    }

    /** Older add-ons list their genres as "genres" next to "extraSupported". */
    private fun legacyGenres(catalog: JSONObject): List<String> {
        val supported = catalog.optJSONArray("extraSupported") ?: return emptyList()
        val hasGenre = (0 until supported.length()).any { supported.optString(it).equals("genre", true) }
        if (!hasGenre) return emptyList()
        val g = catalog.optJSONArray("genres") ?: return emptyList()
        return (0 until g.length()).mapNotNull { g.optString(it).trim().ifBlank { null } }.distinct()
    }

    /** Every page of one group (or of the whole list): until a page is empty or brings nothing new. */
    private suspend fun readAll(pl: PlaylistSource, genre: String?, seenTotal: MutableSet<String>, fullest: java.util.concurrent.atomic.AtomicInteger, date: String? = null, limit: Int? = null): List<Meta> {
        val list = ArrayList<Meta>()
        val seen = HashSet<String>()
        var skip = 0
        var lastSize = 0
        var emptyAgain = 0
        for (page in 0 until MAX_PAGES) {
            coroutineContext.ensureActive()
            val extra = buildList {
                genre?.let { add("genre" to it) }
                date?.let { add("date" to it) }
                if (skip > 0 || limit != null) add("skip" to skip.toString())
                limit?.let { add("limit" to it.toString()) }
            }
            val json = try { fetch(catalogUrl(pl.url, pl.addonType, pl.addonCatalog, extra)) } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException || page == 0) throw e
                // A later page that fails (some add-ons don't do pages and hang or error on
                // "skip"): keep the channels already read instead of losing the whole list.
                LiveTvLoadReport.add("Add-on list \"${pl.name}\"${genre?.let { " ($it)" } ?: ""}: page ${page + 1} couldn't be read (${reason(e)}); kept the ${list.size} channels read before it")
                break
            }
            val metas = json.optJSONArray("metas") ?: json.optJSONArray("metasDetailed") ?: JSONArray()
            // An add-on that passes on another's list (AIOStreams) answers an empty page when the
            // other one fails or is busy, which looks like the end. After a full page, ask again.
            // [fullest] is the add-on's page size, known once a page of that size had more after it.
            val full = fullest.get()
            if (metas.length() == 0 && full > 0 && lastSize >= full && emptyAgain < EMPTY_AGAIN_MS.size) {
                kotlinx.coroutines.delay(EMPTY_AGAIN_MS[emptyAgain++])
                continue
            }
            if (metas.length() > 0) fullest.accumulateAndGet(lastSize, ::maxOf)
            lastSize = metas.length()
            var added = 0
            for (i in 0 until metas.length()) {
                val m = metas.optJSONObject(i) ?: continue
                val id = m.optString("id").trim().ifBlank { null } ?: continue
                if (id.startsWith(ERROR_ENTRY)) continue
                val name = m.optString("name").trim().ifBlank { null } ?: continue
                if (!seen.add(id)) continue
                added++
                if (seenTotal.size >= MAX_CHANNELS) break
                seenTotal += id
                val logo = m.optString("logo").ifBlank { m.optString("poster") }.trim()
                    .takeIf { it.startsWith("http://") || it.startsWith("https://") }
                val ownGenre = m.optJSONArray("genres")?.optString(0)?.trim()?.ifBlank { null }
                list += Meta(id, m.optString("type").trim(), name, logo, ownGenre)
            }
            if (metas.length() == 0 || added == 0 || seenTotal.size >= MAX_CHANNELS) break
            skip += metas.length()
        }
        return list
    }

    // ------------------------------------------------------------------ the add-on's own guide

    /** Days asked for at most (an add-on usually has a day or two, a few have a week). */
    private const val MAX_GUIDE_DAYS = 9
    /** Pages read per day, for guides that come in pages (30,000 channels at 100 a page). */
    private const val MAX_GUIDE_PAGES = 300

    /**
     * Whether a list brings its own guide (Stremio's native EPG): the add-on says it provides one
     * and the list can be asked for a day ("date"). Its channels then get their listings from the
     * add-on itself, matched by the channel's own id rather than by name.
     */
    private fun hasGuide(manifest: JSONObject, catalog: JSONObject): Boolean {
        if (manifest.optJSONObject("behaviorHints")?.optBoolean("epgProvider") != true) return false
        return extraNames(catalog).contains("date")
    }

    /** Channels to ask for per page: lots at once when the list takes a "limit", else the add-on's own page size. */
    private fun pageLimit(catalog: JSONObject): Int? = if ("limit" in extraNames(catalog)) PAGE_LIMIT else null

    private fun extraNames(catalog: JSONObject): Set<String> {
        val names = HashSet<String>()
        catalog.optJSONArray("extra")?.let { e ->
            for (i in 0 until e.length()) e.optJSONObject(i)?.optString("name")?.lowercase(Locale.ROOT)?.let { names += it }
        }
        catalog.optJSONArray("extraSupported")?.let { e ->
            for (i in 0 until e.length()) names += e.optString(i).lowercase(Locale.ROOT)
        }
        return names
    }

    /** The add-on's id for an add-on channel (what its guide lists the channel under), or null. */
    fun channelId(url: String?): String? = if (isRef(url)) decode(url!!)?.id else null

    /**
     * The list's own guide, written into [out] as an XMLTV guide (zipped), so it goes through the
     * same storage and matching as any guide. Each day between [fromMs] and [toMs] is asked for
     * (Stremio's days are UTC days); shows are listed under the channel's own add-on id. Returns
     * how many shows were written. Throws when the add-on couldn't be reached at all.
     */
    suspend fun writeGuide(pl: PlaylistSource, fromMs: Long, toMs: Long, out: java.io.OutputStream): Int = withContext(Dispatchers.IO) {
        val manifest = runCatching { fetch(manifestUrl(pl.url)) }.getOrElse { throw unreachable(pl.name, it) }
        val catalog = (0 until (manifest.optJSONArray("catalogs")?.length() ?: 0))
            .mapNotNull { manifest.optJSONArray("catalogs")?.optJSONObject(it) }
            .firstOrNull { it.optString("id") == pl.addonCatalog && it.optString("type").equals(pl.addonType, true) }
            ?: throw AddonLinkException(
                "The add-on no longer offers \"${pl.name}\". It may have been changed or removed.",
                AddonLinkError.NO_LONGER_OFFERS, pl.name
            )
        val limit = pageLimit(catalog)?.let { GUIDE_PAGE_LIMIT }
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = utc }
        val dayMs = 24 * 60 * 60_000L
        // Add-on guides hold today and the days ahead, not weeks back: start no earlier than yesterday,
        // so a long "past hours" setting doesn't use up the days asked for on days that are empty.
        val startMs = maxOf(fromMs, System.currentTimeMillis() - dayMs)
        var d = startMs - Math.floorMod(startMs, dayMs)
        val channels = LinkedHashMap<String, Pair<String, String?>>()
        // Channel id -> its shows by start time (the same show from two days is kept once).
        val shows = HashMap<String, java.util.TreeMap<Long, Show>>()
        var answered = 0
        var lastError: Throwable? = null
        var emptyAhead = 0
        var days = 0
        while (d < toMs && days < MAX_GUIDE_DAYS) {
            coroutineContext.ensureActive()
            val date = day.format(java.util.Date(d))
            val before = shows.values.sumOf { it.size }
            var skip = 0
            var gotDay = false
            // A day's guide can come in pages like the list (PenguPlay: 200 channels a page), even
            // when the add-on doesn't say so: asked until a page is empty, repeats or fails.
            val dayIds = HashSet<String>()
            for (page in 0 until MAX_GUIDE_PAGES) {
                coroutineContext.ensureActive()
                val extra = buildList {
                    add("date" to date)
                    if (skip > 0 || limit != null) add("skip" to skip.toString())
                    limit?.let { add("limit" to it.toString()) }
                }
                val json = try { fetch(catalogUrl(pl.url, pl.addonType, pl.addonCatalog, extra)) } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    if (page > 0) LiveTvLoadReport.add("Add-on guide \"${pl.name}\" $date: page ${page + 1} couldn't be read (${reason(e)}); kept the pages before it")
                    break
                }
                gotDay = true
                val metas = json.optJSONArray("metasDetailed") ?: json.optJSONArray("metas") ?: JSONArray()
                if (metas.length() == 0) break
                var newIds = 0
                for (i in 0 until metas.length()) {
                    val m = metas.optJSONObject(i) ?: continue
                    val id = m.optString("id").trim().ifBlank { null } ?: continue
                    if (id.startsWith(ERROR_ENTRY)) continue
                    if (dayIds.add(id)) newIds++
                    val name = m.optString("name").trim()
                    if (id !in channels) channels[id] = name to m.optString("logo").ifBlank { m.optString("poster") }.trim().ifBlank { null }
                    val videos = m.optJSONArray("videos") ?: continue
                    val list = shows.getOrPut(id) { java.util.TreeMap() }
                    for (j in 0 until videos.length()) {
                        val v = videos.optJSONObject(j) ?: continue
                        val start = time(v.opt("startTime")) ?: continue
                        val stop = time(v.opt("endTime")) ?: continue
                        if (stop <= start) continue
                        val title = v.optString("title").trim().ifBlank { v.optString("name").trim() }.ifBlank { null } ?: continue
                        list[start] = Show(
                            start, stop, title,
                            v.optString("overview").trim().ifBlank { v.optString("description").trim() }.ifBlank { null },
                            v.optJSONArray("genres")?.optString(0)?.trim()?.ifBlank { null },
                            v.optString("thumbnail").trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
                        )
                    }
                }
                if (newIds == 0) break
                skip += metas.length()
            }
            if (gotDay) answered++
            // Past today, two days in a row with nothing: the add-on's guide ends there.
            val added = shows.values.sumOf { it.size } - before
            if (d > System.currentTimeMillis() && added == 0) { if (++emptyAhead >= 2) break } else emptyAhead = 0
            d += dayMs
            days++
        }
        if (answered == 0) {
            LiveTvLoadReport.add("Add-on guide \"${pl.name}\": no day could be read (${lastError?.let { reason(it) } ?: "no answer"})")
            throw unreachable(pl.name, lastError)
        }
        val stamp = java.text.SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { timeZone = utc }
        val at = java.util.Date(0L)
        fun ts(ms: Long): String { at.time = ms; return stamp.format(at) }
        var count = 0
        java.util.zip.GZIPOutputStream(out).use { gz ->
            val xml = android.util.Xml.newSerializer().apply { setOutput(gz, "UTF-8") }
            fun text(tag: String, value: String?) { if (!value.isNullOrBlank()) { xml.startTag(null, tag); xml.text(value); xml.endTag(null, tag) } }
            xml.startDocument("UTF-8", true); xml.startTag(null, "tv")
            for ((id, info) in channels) {
                xml.startTag(null, "channel"); xml.attribute(null, "id", id)
                text("display-name", info.first.ifBlank { id })
                info.second?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let {
                    xml.startTag(null, "icon"); xml.attribute(null, "src", it); xml.endTag(null, "icon")
                }
                xml.endTag(null, "channel")
            }
            for ((id, list) in shows) for (s in list.values) {
                xml.startTag(null, "programme"); xml.attribute(null, "channel", id)
                xml.attribute(null, "start", ts(s.start)); xml.attribute(null, "stop", ts(s.stop))
                text("title", s.title); text("desc", s.desc); text("category", s.category)
                s.image?.let { xml.startTag(null, "icon"); xml.attribute(null, "src", it); xml.endTag(null, "icon") }
                xml.endTag(null, "programme")
                count++
            }
            xml.endTag(null, "tv"); xml.endDocument(); xml.flush()
        }
        LiveTvLoadReport.add("Add-on guide \"${pl.name}\": $count shows for ${shows.count { it.value.isNotEmpty() }} of ${channels.size} channels over $answered day(s)")
        count
    }

    private class Show(val start: Long, val stop: Long, val title: String, val desc: String?, val category: String?, val image: String?)

    /** An ISO 8601 time ("2026-09-12T18:00:00.000Z", "…+01:00") or epoch time (seconds or ms). */
    private fun time(v: Any?): Long? {
        when (v) {
            null, JSONObject.NULL -> return null
            is Number -> return v.toLong().let { if (it < 100_000_000_000L) it * 1000 else it }
        }
        val s = v.toString().trim().ifBlank { return null }
        s.toLongOrNull()?.let { return if (it < 100_000_000_000L) it * 1000 else it }
        return runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.LocalDateTime.parse(s).toInstant(java.time.ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }

    // ------------------------------------------------------------------ links

    fun isRef(url: String?): Boolean = url?.startsWith(PREFIX) == true

    private data class Ref(val base: String, val type: String, val id: String)

    private fun ref(base: String, type: String, id: String): String {
        val json = JSONObject().put("b", base).put("t", type).put("i", id).toString()
        return PREFIX + Base64.encodeToString(json.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
    }

    private fun decode(url: String): Ref? = runCatching {
        val o = JSONObject(String(Base64.decode(url.removePrefix(PREFIX), Base64.NO_WRAP or Base64.URL_SAFE), Charsets.UTF_8))
        Ref(o.getString("b"), o.getString("t"), o.getString("i"))
    }.getOrNull()

    private class Cached(val at: Long, val links: List<Link>)
    private val cache = ConcurrentHashMap<String, Cached>()

    /**
     * The link to open for an add-on channel: its first one, or on a later try ([attempt]) the
     * next one, so a dead link doesn't stop the channel. Asked again once every link was tried or
     * the answer is a few minutes old. Throws [AddonLinkException] with a message to show.
     */
    suspend fun pick(channel: LiveChannel, attempt: Int = 0): Link {
        val r = decode(channel.url) ?: throw AddonLinkException(
            "This channel's add-on details are damaged. Update the playlist.",
            AddonLinkError.DAMAGED_DETAILS
        )
        val now = System.currentTimeMillis()
        val cached = cache[channel.url]?.takeIf { now - it.at < LINKS_TTL_MS && attempt < it.links.size }
        val links = cached?.links ?: fetchLinks(r, channel.sourceName.ifBlank { "this add-on" }).also {
            if (cache.size > 300) cache.clear()
            cache[channel.url] = Cached(now, it)
        }
        if (links.isEmpty()) throw AddonLinkException(
            "${channel.name} has no link at the moment. Try again later or pick another channel.",
            AddonLinkError.NO_LINK, channel.name
        )
        return links[attempt.coerceAtLeast(0) % links.size]
    }

    /** Forget a channel's links (they all failed): the next try asks the add-on again. */
    fun forget(channel: LiveChannel) { cache.remove(channel.url) }

    private suspend fun fetchLinks(r: Ref, listName: String): List<Link> = withContext(Dispatchers.IO) {
        val (path, query) = split(r.base)
        val url = "$path/stream/${enc(r.type)}/${enc(r.id)}.json$query"
        val json = try { fetch(url, background = false) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { throw unreachable(listName, e) }
        val streams = json.optJSONArray("streams") ?: JSONArray()
        (0 until streams.length()).mapNotNull { i ->
            val s = streams.optJSONObject(i) ?: return@mapNotNull null
            val link = s.optString("url").trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: return@mapNotNull null
            val info = listOf("name", "title", "description").joinToString(" ") { s.optString(it) }
            if (NOT_A_STREAM.containsMatchIn(info)) return@mapNotNull null
            val headers = HashMap<String, String>()
            s.optJSONObject("behaviorHints")?.optJSONObject("proxyHeaders")?.optJSONObject("request")?.let { h ->
                h.keys().forEach { k -> h.optString(k).takeIf { it.isNotBlank() }?.let { headers[k] = it } }
            }
            Link(link, headers)
        }.distinctBy { it.url }
    }

    /** The message for a link that couldn't be got (the player and Multiview show it), in the user's language. */
    fun failureMessage(context: Context, e: Throwable, channel: LiveChannel): String {
        val ex = (e as? AddonLinkException) ?: unreachable(channel.sourceName.ifBlank { "this add-on" }, e)
        return when (ex.code) {
            AddonLinkError.DAMAGED_DETAILS -> context.inAppLanguage().getString(R.string.iptv_addon_link_damaged)
            AddonLinkError.NO_LINK -> context.inAppLanguage().getString(R.string.iptv_addon_link_no_link, ex.arg ?: channel.name)
            AddonLinkError.NO_LONGER_OFFERS -> context.inAppLanguage().getString(R.string.iptv_addon_link_no_longer_offers, ex.arg ?: channel.sourceName.ifBlank { "this add-on" })
            AddonLinkError.UNREACHABLE_LOCAL -> context.inAppLanguage().getString(R.string.iptv_addon_link_unreachable_local, ex.arg ?: channel.sourceName.ifBlank { "this add-on" })
            AddonLinkError.UNREACHABLE_REMOTE -> context.inAppLanguage().getString(R.string.iptv_addon_link_unreachable_remote, ex.arg ?: channel.sourceName.ifBlank { "this add-on" })
            null -> ex.message.orEmpty()
        }
    }

    /** Why a request to an add-on failed, in a few words for the report. */
    private fun reason(e: Throwable): String = when (e) {
        is TooManyRequests -> "asked too often"
        is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "no answer in time"
        is java.net.ConnectException -> "couldn't connect"
        is java.net.UnknownHostException -> "address not found"
        is org.json.JSONException -> "answer wasn't readable"
        else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    }

    private fun unreachable(listName: String, cause: Throwable?): AddonLinkException {
        if (cause is AddonLinkException) return cause
        val local = cause is java.net.ConnectException
        return if (local) AddonLinkException(
            "Couldn't reach the add-on for $listName. If it's an app on this TV (like CNCVerse Bridge), open it and try again.",
            AddonLinkError.UNREACHABLE_LOCAL, listName
        ) else AddonLinkException(
            "The add-on for $listName didn't answer. If it's an app on this TV (like CNCVerse Bridge), make sure it's running, then try again.",
            AddonLinkError.UNREACHABLE_REMOTE, listName
        )
    }

    // ------------------------------------------------------------------ addresses

    /** The add-on's address without "/manifest.json", and its "?…" part (some add-ons keep settings there). */
    private fun split(baseUrl: String): Pair<String, String> {
        val clean = baseUrl.trim().trimEnd('/')
        val q = clean.indexOf('?')
        var path = if (q >= 0) clean.substring(0, q).trimEnd('/') else clean
        if (path.endsWith("/manifest.json", true)) path = path.dropLast("/manifest.json".length)
        return path to (if (q >= 0) clean.substring(q) else "")
    }

    private fun manifestUrl(base: String): String = split(base).let { (p, q) -> "$p/manifest.json$q" }

    private fun catalogUrl(base: String, type: String, id: String, extra: List<Pair<String, String>>): String {
        val (path, query) = split(base)
        val args = if (extra.isEmpty()) "" else "/" + extra.joinToString("&") { enc(it.first) + "=" + enc(it.second) }
        return "$path/catalog/${enc(type)}/${enc(id)}$args.json$query"
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun attr(s: String): String = s.replace('"', '\'').replace('\n', ' ').replace('\r', ' ')

    // ------------------------------------------------------------------ asking

    private val pacing = AddonPacing()

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host?.lowercase(Locale.ROOT) }.getOrNull() ?: url

    /**
     * One request to an add-on. Background ones (lists, guides) are paced per server (see
     * [AddonPacing]), wait and try again when the add-on says "too many requests", and try once
     * more after any other failure (some add-ons miss the odd request). Tuning a channel
     * ([background] false) never waits.
     */
    private suspend fun fetch(url: String, background: Boolean = true): JSONObject {
        val host = hostOf(url)
        val client = if (background) refreshHttp else http
        var busyTries = 0
        var retried = false
        while (true) {
            val sentAt = if (background) pacing.await(host) else pacing.sendNow(host)
            try {
                return getJson(url, client)
            } catch (e: TooManyRequests) {
                val wait = pacing.tooOften(host, sentAt, e.retryAfterSec, ++busyTries)
                if (!background || busyTries > BUSY_TRIES) throw e
                LiveTvLoadReport.add("Add-on at $host: asked too often, waiting ${wait / 1000} s")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!background || retried) throw e
                retried = true
                kotlinx.coroutines.delay(3_000L)
            }
        }
    }

    /** The add-on said it's being asked too often ("too many requests"). */
    private class TooManyRequests(val retryAfterSec: Long?) : IOException("HTTP 429")

    private fun getJson(url: String, client: Call.Factory): JSONObject {
        val request = Request.Builder().url(url).header("User-Agent", LiveTvRepository.DEFAULT_UA).build()
        client.newCall(request).execute().use { response ->
            val retryAfter = response.header("Retry-After")?.trim()?.toLongOrNull()
            if (response.code == 429) throw TooManyRequests(retryAfter)
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val text = response.body?.string() ?: throw IOException("Empty response")
            val json = JSONObject(text)
            errorEntry(json)?.let { why ->
                if (why.contains("rate limit", ignoreCase = true)) throw TooManyRequests(retryAfter)
                throw IOException(why)
            }
            return json
        }
    }

    /** What went wrong, when a list answer is only an AIOStreams error (it comes as "200 OK"). */
    private fun errorEntry(json: JSONObject): String? {
        val metas = json.optJSONArray("metas") ?: json.optJSONArray("metasDetailed") ?: return null
        if (metas.length() != 1) return null
        val m = metas.optJSONObject(0) ?: return null
        if (!m.optString("id").startsWith(ERROR_ENTRY)) return null
        return m.optString("description").ifBlank { "the add-on answered with an error" }
    }
}
