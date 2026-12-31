@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package com.nuvio.tv.livetv.home

import androidx.compose.runtime.Immutable
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.ondemand.OnDemandRepository
import com.nuvio.tv.livetv.ondemand.VodKind
import com.nuvio.tv.livetv.ondemand.VodGroupNames
import com.nuvio.tv.R
import com.nuvio.tv.livetv.inAppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A Live TV, Sports or On Demand row on Nuvio's home screen, added from Reorder Home Catalogs (Add a row).
 * Each row sits in Nuvio's own row order under the key [key], so it moves, turns off and on like
 * an addon catalog or a collection. Kept per Nuvio profile (like favorites).
 */
@Immutable
data class HomeLiveRow(
    val id: String,
    /** [KIND_CHANNELS], [KIND_SPORTS], [KIND_VOD], [KIND_DOWNLOADS] or [KIND_RECORDINGS]. */
    val kind: String,
    /**
     * Channels: the group (Favorites, Recently watched, a playlist group or one of your own).
     * Sports: "" for every sport, "sport:<SPORT>" or "league:<league id>".
     * On Demand: "recent:movie", "recent:series", "group:<category uid>" or one of [TidyHomeRows].
     */
    val source: String,
    /** Your name for the row; blank = the group's or league's own name. */
    val title: String = "",
    /** Channels: "yours" (the group's order), "number" or "ending" (ending soonest first). */
    val sort: String = "yours",
    /** Most cards in the row: [ALL] (rows show everything, like your addons' rows). */
    val limit: Int = ALL,
    /** Channels: what's on next under what's on now. */
    val showNext: Boolean = false,
    /** Channels: the channel's number on its card. */
    val showNumber: Boolean = true,
    /** Channels: leave out channels with no real listing ("No information"). */
    val hidePlaceholders: Boolean = false,
    /** Channels: OK opens the guide on the channel (instead of full screen). */
    val opensGuide: Boolean = false,
    /** Sports: OK plays the game's best channel (instead of opening the game page). */
    val playsGame: Boolean = false,
    /** Sports: fill the row with games starting soon (always after the live ones). */
    val startingSoon: Boolean = true,
    /** [SHAPE_AUTO] (as the Home layout's cards), [SHAPE_PORTRAIT] or [SHAPE_LANDSCAPE]. */
    val shape: String = SHAPE_AUTO,
    /**
     * The row it sits under on Home ("" = the top), so another TV the rows sync to puts it in
     * the same place. Home's own row order isn't part of Live TV's sync.
     */
    val after: String = "",
    /** On Demand: the category's own name when it was added (shown until you rename the row). */
    val label: String = ""
) {
    val key: String get() = KEY_PREFIX + id

    /** Drawn by Home itself as a row of posters (On Demand, Downloaded, Recordings). */
    val isPosterRow: Boolean get() = kind == KIND_VOD || isSavedRow

    /** A tile for each genre or director, drawn by Home as a collection. */
    val isTileRow: Boolean get() = kind == KIND_VOD && TidyHomeRows.isTiles(source)

    /** Downloaded or Recordings: what you've saved, shown whatever's on the side menu. */
    val isSavedRow: Boolean get() = kind == KIND_DOWNLOADS || kind == KIND_RECORDINGS

    /** A kind this app knows how to show (a newer device's kinds are kept, not shown). */
    val isKnown: Boolean get() = kind in KINDS

    /** [list] cut to this row's number of cards (all of it when the row shows all). */
    fun <T> capped(list: List<T>): List<T> = if (limit == ALL) list else list.take(limit)

    companion object {
        const val KEY_PREFIX = "livetv_"
        const val KIND_CHANNELS = "channels"
        const val KIND_SPORTS = "sports"
        const val KIND_VOD = "ondemand"
        /** What this profile has downloaded (movies, and a folder per show). */
        const val KIND_DOWNLOADS = "downloads"
        /** What you've recorded from Live TV (a recording, or a folder per show). */
        const val KIND_RECORDINGS = "recordings"
        const val VOD_RECENT_MOVIES = "recent:movie"
        const val VOD_RECENT_SERIES = "recent:series"
        /** The On Demand titles you started and haven't finished, last watched first. */
        const val VOD_CONTINUE = "continue"
        const val VOD_GROUP_PREFIX = "group:"
        const val SHAPE_AUTO = "auto"
        const val SHAPE_PORTRAIT = "portrait"
        const val SHAPE_LANDSCAPE = "landscape"
        /** The most cards a row can be set to; [limit] 0 means all of them (like your addons' rows). */
        const val MAX_LIMIT = 500
        const val ALL = 0

        private val KINDS = setOf(KIND_CHANNELS, KIND_SPORTS, KIND_VOD, KIND_DOWNLOADS, KIND_RECORDINGS)

        fun isKey(key: String): Boolean = key.startsWith(KEY_PREFIX)
        fun idOf(key: String): String? = key.takeIf(::isKey)?.removePrefix(KEY_PREFIX)

        fun channels(group: String) = HomeLiveRow(newId(), KIND_CHANNELS, group)
        fun sports(source: String = "") = HomeLiveRow(newId(), KIND_SPORTS, source)
        fun vod(source: String, label: String = "") = HomeLiveRow(newId(), KIND_VOD, source, label = label)
        fun downloads() = HomeLiveRow(newId(), KIND_DOWNLOADS, "")
        fun recordings() = HomeLiveRow(newId(), KIND_RECORDINGS, "")

        private fun newId(): String =
            java.lang.Long.toString(System.currentTimeMillis(), 36) +
                Integer.toString((Math.random() * 1296).toInt(), 36)

        fun decode(json: String?): List<HomeLiveRow> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    // Any kind is kept, even one this app doesn't know yet (added on a newer phone or TV),
                    // so saving the list here never drops another device's rows. [isKnown] says which show.
                    val kind = o.optString("kind").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    HomeLiveRow(
                        id = id,
                        kind = kind,
                        source = o.optString("source"),
                        title = o.optString("title"),
                        sort = o.optString("sort", "yours"),
                        // Rows show everything now (like your addons' rows); an old saved number is ignored.
                        limit = ALL,
                        showNext = o.optBoolean("showNext", false),
                        showNumber = o.optBoolean("showNumber", true),
                        hidePlaceholders = o.optBoolean("hidePlaceholders", false),
                        opensGuide = o.optBoolean("opensGuide", false),
                        playsGame = o.optBoolean("playsGame", false),
                        startingSoon = o.optBoolean("startingSoon", true),
                        shape = o.optString("shape", SHAPE_AUTO),
                        after = o.optString("after"),
                        label = o.optString("label")
                    )
                }.distinctBy { it.id }
            }.getOrDefault(emptyList())
        }

        fun encode(rows: List<HomeLiveRow>): String = JSONArray().apply {
            rows.forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id)
                    put("kind", r.kind)
                    put("source", r.source)
                    put("title", r.title)
                    put("sort", r.sort)
                    put("limit", r.limit)
                    put("showNext", r.showNext)
                    put("showNumber", r.showNumber)
                    put("hidePlaceholders", r.hidePlaceholders)
                    put("opensGuide", r.opensGuide)
                    put("playsGame", r.playsGame)
                    put("startingSoon", r.startingSoon)
                    put("shape", r.shape)
                    put("after", r.after)
                    put("label", r.label)
                })
            }
        }.toString()
    }
}

/**
 * The line under a Live TV, Sports or On Demand row in Reorder Home Catalogs: what it holds and how many cards it can
 * have. A row without a limit says "All". [text] looks a string up.
 */
internal inline fun homeRowSummary(row: HomeLiveRow, text: (id: Int, args: Array<out Any>) -> String): String {
    val what = text(
        when (row.kind) {
            HomeLiveRow.KIND_SPORTS -> if (row.startingSoon) R.string.home_rows_pick_sports_all_hint else R.string.home_rows_type_sports
            HomeLiveRow.KIND_VOD -> R.string.home_rows_type_vod
            else -> R.string.home_rows_type_live
        },
        emptyArray()
    )
    if (row.limit == HomeLiveRow.ALL) return what + " · " + text(R.string.home_rows_limit_all, emptyArray())
    return text(
        when (row.kind) {
            HomeLiveRow.KIND_SPORTS -> R.string.home_rows_desc_sports
            HomeLiveRow.KIND_VOD -> R.string.home_rows_desc_vod
            else -> R.string.home_rows_desc_channels
        },
        arrayOf<Any>(what, row.limit)
    )
}

/** True for a home row key that belongs to a Live TV, Sports or On Demand row. */
fun isLiveHomeRowKey(key: String): Boolean = HomeLiveRow.isKey(key)

/** The rows this profile has added, their names, and changes to them. */
@Singleton
class HomeLiveRows @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val prefs: LiveTvPreferences,
    private val channelStore: com.nuvio.tv.livetv.data.LiveTvChannelStore,
    private val layoutPrefs: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
    private val onDemand: OnDemandRepository
) {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)

    /** The rows this app can show (a kind from a newer device stays saved, but isn't listed). */
    val rows: Flow<List<HomeLiveRow>> = prefs.homeRowsJson
        .map { HomeLiveRow.decode(it).filter { r -> r.isKnown } }
        .distinctUntilChanged()

    /**
     * The rows as Home needs them: while Live TV is hidden from the side menu, only Downloaded
     * and Recordings (what you've saved stays reachable; the rest goes, like the tucked-away
     * Live TV row).
     */
    val shownRows: Flow<List<HomeLiveRow>> = combine(rows, prefs.settings) { r, s ->
        if (s.showInSidebar) r else r.filter { it.isSavedRow }
    }.distinctUntilChanged()

    // Resolve current provider labels, including rows added by an older client that saved a
    // manual name as its fallback. The stored row and source identity never change.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val vodNames = combine(
        rows.map { list -> list.any { it.kind == HomeLiveRow.KIND_VOD && it.source.startsWith(HomeLiveRow.VOD_GROUP_PREFIX) } }.distinctUntilChanged(),
        onDemand.version
    ) { needed, _ -> needed }.mapLatest { needed ->
        if (!needed) emptyMap() else
            (onDemand.categories(VodKind.MOVIE) + onDemand.categories(VodKind.SERIES))
                .associate { it.uid to it.name }
    }.flowOn(Dispatchers.IO)

    /** Each row's name as shown on Home and in Reorder Home Catalogs, by row id. */
    val names: StateFlow<Map<String, String>> = combine(
        rows,
        prefs.userState.map { Triple(it.customGroups, it.groupNames, it.vodGroupNames) }.distinctUntilChanged(),
        channelStore.displayChannels,
        prefs.playlists.map { l -> l.associate { it.id to it.name } }.distinctUntilChanged(),
        combine(prefs.settings.map { it.homeRowPlaylistNames to VodGroupNames.from(it) }.distinctUntilChanged(), vodNames) { settings, names ->
            Triple(settings.first, settings.second, names)
        }
    ) { list, (custom, renamed, vodRenamed), channels, playlistNames, (withPlaylist, groupNames, providerNames) ->
        if (list.isEmpty()) return@combine emptyMap()
        val wanted = list.filter { it.kind == HomeLiveRow.KIND_CHANNELS }.mapTo(HashSet()) { it.source }
        val found = HashMap<String, String>()
        // The playlist each group comes from ("UK: Entertainment - HBStrong").
        val playlistOf = HashMap<String, String>()
        if (wanted.isNotEmpty()) for (c in channels) {
            if (c.groupId in wanted && c.groupId !in found) {
                found[c.groupId] = c.group
                c.sourceName.takeIf { it.isNotBlank() }?.let { playlistOf[c.groupId] = it }
            }
        }
        val ctx = context.inAppLanguage()
        list.associate { row ->
            row.id to row.title.ifBlank {
                when (row.kind) {
                    HomeLiveRow.KIND_SPORTS -> sportsTitle(ctx, row.source)
                    HomeLiveRow.KIND_DOWNLOADS -> ctx.inAppLanguage().getString(R.string.home_rows_downloads_title)
                    HomeLiveRow.KIND_RECORDINGS -> ctx.inAppLanguage().getString(R.string.home_rows_recordings_title)
                    HomeLiveRow.KIND_VOD -> when (row.source) {
                        HomeLiveRow.VOD_RECENT_MOVIES -> ctx.inAppLanguage().getString(R.string.home_rows_vod_recent_movies_title)
                        HomeLiveRow.VOD_RECENT_SERIES -> ctx.inAppLanguage().getString(R.string.home_rows_vod_recent_series_title)
                        HomeLiveRow.VOD_CONTINUE -> ctx.inAppLanguage().getString(R.string.home_rows_vod_continue_title)
                        else -> if (TidyHomeRows.isTidy(row.source)) TidyHomeRows.title(ctx, row.source, row.label) else {
                            val uid = row.source.removePrefix(HomeLiveRow.VOD_GROUP_PREFIX)
                            val name = groupNames.display(
                                providerNames[uid] ?: row.label.ifBlank { ctx.inAppLanguage().getString(R.string.home_rows_type_vod) },
                                vodRenamed[uid]
                            )
                            // With the playlist's name ("NETFLIX MOVIES - HBStrong"); the category's
                            // uid is "<movie|series>:<playlist id>:<category id>".
                            val playlist = uid.split(':', limit = 3).getOrNull(1)?.let { playlistNames[it] }?.takeIf { it.isNotBlank() && withPlaylist }
                            if (playlist != null) "$name - $playlist" else name
                        }
                    }
                    else -> when (row.source) {
                        ChannelGroup.FAVORITES -> ctx.inAppLanguage().getString(R.string.home_rows_favorites_title)
                        ChannelGroup.RECENT -> ctx.inAppLanguage().getString(R.string.home_rows_recent_title)
                        else -> custom.firstOrNull { it.id == row.source }?.name
                            ?: (renamed[row.source]?.takeIf { it.isNotBlank() } ?: found[row.source])
                                // A playlist group: with the playlist's name, so the same group from two
                                // playlists (or a group you'd only know by its playlist) is clear.
                                ?.let { name -> playlistOf[row.source]?.takeIf { withPlaylist }?.let { "$name - $it" } ?: name }
                            ?: row.source.substringAfter("::").ifBlank { ctx.inAppLanguage().getString(R.string.home_rows_channels_title) }
                    }
                }
            }
        }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyMap())

    // ------------------------------------------------------------------ what Home can show

    private val _emptyLive = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    private val _vodRows = kotlinx.coroutines.flow.MutableStateFlow<Map<String, com.nuvio.tv.domain.model.CatalogRow>>(emptyMap())
    private val _savedRows = kotlinx.coroutines.flow.MutableStateFlow<Map<String, com.nuvio.tv.domain.model.CatalogRow>>(emptyMap())

    /**
     * Each On Demand, Downloaded and Recordings row's cards, as Nuvio's own catalog row (by row
     * id; missing = nothing yet).
     */
    val vodRows: StateFlow<Map<String, com.nuvio.tv.domain.model.CatalogRow>> =
        combine(_vodRows, _savedRows) { vod, saved -> if (saved.isEmpty()) vod else vod + saved }
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val _tileRows = kotlinx.coroutines.flow.MutableStateFlow<Map<String, com.nuvio.tv.domain.model.Collection>>(emptyMap())
    /** Each Genres or Directors row's tiles, as a Nuvio collection (by row id; missing = nothing yet). */
    val tileRows: StateFlow<Map<String, com.nuvio.tv.domain.model.Collection>> = _tileRows

    /**
     * Rows with nothing to show right now (by row id): Home leaves them out altogether, and
     * Reorder Home Catalogs says so under them.
     */
    val emptyRowIds: StateFlow<Set<String>> = combine(rows, _emptyLive, vodRows, _tileRows) { list, live, vod, tiles ->
        list.filter { r ->
            if (r.isTileRow) r.id !in tiles else if (r.isPosterRow) vod[r.id]?.items.isNullOrEmpty() else r.id in live
        }.mapTo(HashSet()) { it.id } as Set<String>
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** Live TV and Sports rows that have nothing to show (worked out by Home's row model). */
    fun setEmptyLiveRows(ids: Set<String>) { _emptyLive.value = ids }

    fun setVodRows(rows: Map<String, com.nuvio.tv.domain.model.CatalogRow>) { _vodRows.value = rows }

    /** Genres and Directors rows' tiles (by row id). */
    fun setTileRows(rows: Map<String, com.nuvio.tv.domain.model.Collection>) { _tileRows.value = rows }

    /** Downloaded and Recordings rows' cards (by row id). */
    fun setSavedRows(rows: Map<String, com.nuvio.tv.domain.model.CatalogRow>) { _savedRows.value = rows }

    @Volatile private var placesStarted = false

    /** Each row's place the last time Home's order was looked at (row id → the row above it). */
    private var seenAnchors: Map<String, String> = emptyMap()

    /**
     * Keeps each row's place in step with Home's row order, both ways (started by Home, once):
     * a row you move remembers the row above it; a row synced from another TV that this TV's
     * order doesn't have yet goes under that same row.
     */
    fun keepPlaces() {
        if (placesStarted) return
        placesStarted = true
        scope.launch {
            combine(layoutPrefs.homeCatalogOrderKeys, rows) { order, list -> order to list }
                .debounce(1_500)
                .collectLatest { (order, list) ->
                    if (list.isEmpty()) return@collectLatest
                    val missing = list.filter { it.key !in order }
                    if (missing.isNotEmpty() && order.isNotEmpty()) {
                        val next = order.toMutableList()
                        missing.forEach { r ->
                            val at = if (r.after.isBlank()) 0 else next.indexOf(r.after).let { if (it < 0) -1 else it + 1 }
                            if (at >= 0) next.add(at, r.key)
                        }
                        if (next.size != order.size) {
                            layoutPrefs.setHomeCatalogOrderKeys(next)
                            return@collectLatest
                        }
                    }
                    // Remember where each row is now (the nearest row above it that isn't another live row),
                    // but only for rows that moved on this TV. The phone's Home has other rows, so a row
                    // can sit under a different one there; saving every difference would make the two
                    // keep overwriting each other's place.
                    val anchors = list.mapNotNull { r ->
                        val i = order.indexOf(r.key)
                        if (i < 0) null else r.id to order.subList(0, i).lastOrNull { !HomeLiveRow.isKey(it) }.orEmpty()
                    }.toMap()
                    val seen = seenAnchors
                    seenAnchors = anchors
                    val moved = anchors.filter { (id, at) -> seen[id]?.let { it != at } == true }
                    if (list.any { r -> moved[r.id]?.let { it != r.after } == true }) {
                        edit { rows -> rows.map { r -> moved[r.id]?.let { r.copy(after = it) } ?: r } }
                    }
                }
        }
    }

    suspend fun add(row: HomeLiveRow) = edit { it + row }

    suspend fun update(row: HomeLiveRow) = edit { list -> list.map { if (it.id == row.id) row else it } }

    suspend fun remove(id: String) = edit { list -> list.filterNot { it.id == id } }

    /** Replaces every row at once (the add-ons phone page sends the whole list back). */
    suspend fun setAll(rows: List<HomeLiveRow>) = edit { old ->
        // Rows of a kind this app doesn't show (from a newer device) weren't on the page: kept.
        rows.distinctBy { it.id } + old.filterNot { it.isKnown || listed(it.id, rows) }
    }

    private fun listed(id: String, rows: List<HomeLiveRow>) = rows.any { it.id == id }

    private suspend fun edit(transform: (List<HomeLiveRow>) -> List<HomeLiveRow>) {
        prefs.editHomeRows { HomeLiveRow.encode(transform(HomeLiveRow.decode(it))) }
    }

    companion object {
        /** A Sports row's own name: every sport, one sport or one league. */
        fun sportsTitle(ctx: android.content.Context, source: String): String = when {
            source.startsWith("sport:") -> com.nuvio.tv.livetv.sports.Sport.entries
                .firstOrNull { it.name == source.removePrefix("sport:") }
                ?.let { ctx.inAppLanguage().getString(R.string.home_rows_sports_one_title, ctx.getString(it.labelRes)) }
                ?: ctx.inAppLanguage().getString(R.string.home_rows_sports_title)
            source.startsWith("league:") -> com.nuvio.tv.livetv.sports.SportsCatalog.league(source.removePrefix("league:"))
                ?.let { ctx.inAppLanguage().getString(R.string.home_rows_sports_one_title, it.name) }
                ?: ctx.inAppLanguage().getString(R.string.home_rows_sports_title)
            else -> ctx.inAppLanguage().getString(R.string.home_rows_sports_title)
        }
    }
}
