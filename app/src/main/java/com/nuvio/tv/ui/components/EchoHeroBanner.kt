package com.nuvio.tv.ui.components

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import com.nuvio.tv.R
import android.view.KeyEvent as AndroidKeyEvent
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.MDBListSettings
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

enum class HeroBannerStyle(val storedKey: String, val label: String) {
    CLEAN("clean", "Clean"),
    FULL_BLEED("full_bleed", "Full bleed");

    companion object {
        fun fromStoredKey(key: String?): HeroBannerStyle =
            entries.firstOrNull { it.storedKey.equals(key, ignoreCase = true) } ?: CLEAN
    }
}

/** Persists the ON/OFF toggles, style, catalog source, shuffle, and startup cache for Hero Banners. */
internal object EchoBannerPrefs {
    private const val PREFS_NAME = "nuvio_tv_echo_banners"
    private const val KEY_HOME = "home_enabled"
    private const val KEY_COLLECTIONS = "collections_enabled"
    private const val KEY_STYLE = "hero_banner_style"
    private const val KEY_HOME_SOURCE = "home_source_key"
    private const val KEY_HOME_SOURCES = "home_source_keys_v2"
    private const val KEY_HOME_SHUFFLE = "home_shuffle"
    private const val KEY_COLLECTIONS_SOURCE = "collections_source_key"
    private const val KEY_COLLECTIONS_SOURCES = "collections_source_keys_v2"
    private const val KEY_COLLECTIONS_SHUFFLE = "collections_shuffle"
    private const val KEY_CACHED_HOME_ITEMS = "cached_home_items_v1"

    /** One shuffle seed per app open so banners only reshuffle when the app restarts. */
    val sessionShuffleSeed: Int = kotlin.random.Random.nextInt()

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var lastSavedHomeJson: String? = null

    private val _homeEnabled = MutableStateFlow(true)
    val homeEnabled: StateFlow<Boolean> = _homeEnabled.asStateFlow()

    private val _collectionsEnabled = MutableStateFlow(true)
    val collectionsEnabled: StateFlow<Boolean> = _collectionsEnabled.asStateFlow()

    private val _style = MutableStateFlow(HeroBannerStyle.CLEAN)
    val style: StateFlow<HeroBannerStyle> = _style.asStateFlow()

    private val _homeSourceKeys = MutableStateFlow<Set<String>>(emptySet())
    val homeSourceKeys: StateFlow<Set<String>> = _homeSourceKeys.asStateFlow()

    private val _homeShuffle = MutableStateFlow(false)
    val homeShuffle: StateFlow<Boolean> = _homeShuffle.asStateFlow()

    private val _collectionsSourceKeys = MutableStateFlow<Set<String>>(emptySet())
    val collectionsSourceKeys: StateFlow<Set<String>> = _collectionsSourceKeys.asStateFlow()

    private val _collectionsShuffle = MutableStateFlow(false)
    val collectionsShuffle: StateFlow<Boolean> = _collectionsShuffle.asStateFlow()

    private val _availableHomeSources = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val availableHomeSources: StateFlow<List<Pair<String, String>>> = _availableHomeSources.asStateFlow()

    private val _availableCollectionSources = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val availableCollectionSources: StateFlow<List<Pair<String, String>>> = _availableCollectionSources.asStateFlow()

    private val _cachedHomePairs = MutableStateFlow<List<Pair<MetaPreview, String>>>(emptyList())
    val cachedHomePairs: StateFlow<List<Pair<MetaPreview, String>>> = _cachedHomePairs.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _homeEnabled.value = sp.getBoolean(KEY_HOME, true)
            _collectionsEnabled.value = sp.getBoolean(KEY_COLLECTIONS, true)
            _style.value = HeroBannerStyle.fromStoredKey(sp.getString(KEY_STYLE, null))
            val savedHomeSet = sp.getStringSet(KEY_HOME_SOURCES, null)?.filter { it.isNotBlank() }?.toSet()
            val legacyHome = sp.getString(KEY_HOME_SOURCE, null)?.takeIf { it.isNotBlank() }
            _homeSourceKeys.value = savedHomeSet ?: legacyHome?.let(::setOf).orEmpty()
            _homeShuffle.value = sp.getBoolean(KEY_HOME_SHUFFLE, false)
            val savedColSet = sp.getStringSet(KEY_COLLECTIONS_SOURCES, null)?.filter { it.isNotBlank() }?.toSet()
            val legacyCol = sp.getString(KEY_COLLECTIONS_SOURCE, null)?.takeIf { it.isNotBlank() }
            _collectionsSourceKeys.value = savedColSet ?: legacyCol?.let(::setOf).orEmpty()
            _collectionsShuffle.value = sp.getBoolean(KEY_COLLECTIONS_SHUFFLE, false)
            val json = sp.getString(KEY_CACHED_HOME_ITEMS, null)
            lastSavedHomeJson = json
            _cachedHomePairs.value = decodeCachedPairs(json)
            prefs = sp
        }
    }

    fun setHomeEnabled(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        _homeEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_HOME, enabled)?.apply()
    }

    fun setCollectionsEnabled(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        _collectionsEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_COLLECTIONS, enabled)?.apply()
    }

    fun setStyle(context: Context, style: HeroBannerStyle) {
        ensureLoaded(context)
        _style.value = style
        prefs?.edit()?.putString(KEY_STYLE, style.storedKey)?.apply()
    }

    fun toggleHomeSourceKey(context: Context, key: String) {
        ensureLoaded(context)
        val updated = _homeSourceKeys.value.toMutableSet().apply {
            if (!add(key)) remove(key)
        }.toSet()
        setHomeSourceKeys(context, updated)
    }

    fun setHomeSourceKeys(context: Context, keys: Set<String>) {
        ensureLoaded(context)
        val clean = keys.filter { it.isNotBlank() }.toSet()
        _homeSourceKeys.value = clean
        prefs?.edit()?.apply {
            remove(KEY_HOME_SOURCE)
            if (clean.isEmpty()) remove(KEY_HOME_SOURCES) else putStringSet(KEY_HOME_SOURCES, clean.toHashSet())
        }?.apply()
    }

    fun setHomeShuffle(context: Context, shuffle: Boolean) {
        ensureLoaded(context)
        _homeShuffle.value = shuffle
        prefs?.edit()?.putBoolean(KEY_HOME_SHUFFLE, shuffle)?.apply()
    }

    fun toggleCollectionsSourceKey(context: Context, key: String) {
        ensureLoaded(context)
        val updated = _collectionsSourceKeys.value.toMutableSet().apply {
            if (!add(key)) remove(key)
        }.toSet()
        setCollectionsSourceKeys(context, updated)
    }

    fun setCollectionsSourceKeys(context: Context, keys: Set<String>) {
        ensureLoaded(context)
        val clean = keys.filter { it.isNotBlank() }.toSet()
        _collectionsSourceKeys.value = clean
        prefs?.edit()?.apply {
            remove(KEY_COLLECTIONS_SOURCE)
            if (clean.isEmpty()) remove(KEY_COLLECTIONS_SOURCES) else putStringSet(KEY_COLLECTIONS_SOURCES, clean.toHashSet())
        }?.apply()
    }

    fun interleaveGroups(groups: List<List<Pair<MetaPreview, String>>>): List<Pair<MetaPreview, String>> {
        if (groups.size <= 1) return groups.firstOrNull().orEmpty()
        val maxLen = groups.maxOfOrNull { it.size } ?: 0
        val out = ArrayList<Pair<MetaPreview, String>>(groups.sumOf { it.size })
        val seen = HashSet<String>()
        for (idx in 0 until maxLen) {
            for (group in groups) {
                val pair = group.getOrNull(idx) ?: continue
                if (seen.add(pair.first.id)) out.add(pair)
            }
        }
        return out
    }

    fun setCollectionsShuffle(context: Context, shuffle: Boolean) {
        ensureLoaded(context)
        _collectionsShuffle.value = shuffle
        prefs?.edit()?.putBoolean(KEY_COLLECTIONS_SHUFFLE, shuffle)?.apply()
    }

    fun updateAvailableHomeSources(sources: List<Pair<String, String>>) {
        val cleaned = sources.filter { it.first.isNotBlank() && it.second.isNotBlank() }.distinctBy { it.first }
        if (cleaned.isNotEmpty() && cleaned != _availableHomeSources.value) {
            _availableHomeSources.value = cleaned
        }
    }

    fun updateAvailableCollectionSources(sources: List<Pair<String, String>>) {
        val cleaned = sources.filter { it.first.isNotBlank() && it.second.isNotBlank() }.distinctBy { it.first }
        if (cleaned.isNotEmpty() && cleaned != _availableCollectionSources.value) {
            _availableCollectionSources.value = cleaned
        }
    }

    fun saveCachedHomePairs(context: Context, pairs: List<Pair<MetaPreview, String>>) {
        ensureLoaded(context)
        val filtered = pairs
            .filter { !it.first.backdropUrl.isNullOrBlank() }
            .distinctBy { it.first.id }
            .take(7)
        if (filtered.isEmpty()) return
        val encoded = encodeCachedPairs(filtered) ?: return
        if (encoded == lastSavedHomeJson) return
        lastSavedHomeJson = encoded
        _cachedHomePairs.value = filtered
        prefs?.edit()?.putString(KEY_CACHED_HOME_ITEMS, encoded)?.apply()
    }

    private const val BACKDROP_MAX_W = 1280
    private const val BACKDROP_MAX_H = 720
    private const val LOGO_MAX_W = 520
    private const val LOGO_MAX_H = 120

    /** Kicks off Coil prefetch for the cached hero backdrop & logo on cold app launch. */
    fun prefetchHomeBanner(context: Context) {
        runCatching {
            val appCtx = context.applicationContext
            ensureLoaded(appCtx)
            if (!_homeEnabled.value) return
            val first = _cachedHomePairs.value.firstOrNull()?.first ?: return
            val loader = appCtx.imageLoader
            val backdrop = first.backdropUrl ?: first.landscapePoster ?: first.poster
            if (!backdrop.isNullOrBlank()) {
                loader.enqueue(
                    ImageRequest.Builder(appCtx)
                        .data(backdrop)
                        .size(BACKDROP_MAX_W, BACKDROP_MAX_H)
                        .memoryCacheKey(backdrop)
                        .diskCacheKey(backdrop)
                        .build()
                )
            }
            val logo = first.logo
            if (!logo.isNullOrBlank()) {
                loader.enqueue(
                    ImageRequest.Builder(appCtx)
                        .data(logo)
                        .size(LOGO_MAX_W, LOGO_MAX_H)
                        .memoryCacheKey(logo)
                        .diskCacheKey(logo)
                        .build()
                )
            }
        }
    }

    private fun encodeCachedPairs(pairs: List<Pair<MetaPreview, String>>): String? = runCatching {
        val array = JSONArray()
        pairs.forEach { (item, addon) ->
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("rawType", item.rawType)
            obj.put("name", item.name)
            obj.put("poster", item.poster)
            obj.put("background", item.background)
            obj.put("logo", item.logo)
            obj.put("description", item.description)
            obj.put("releaseInfo", item.releaseInfo)
            obj.put("released", item.released)
            obj.put("landscapePoster", item.landscapePoster)
            obj.put("addon", addon)
            if (item.imdbRating != null) obj.put("imdbRating", item.imdbRating.toDouble())
            if (item.genres.isNotEmpty()) {
                val genres = JSONArray()
                item.genres.forEach { genres.put(it) }
                obj.put("genres", genres)
            }
            if (item.mdbListRatingOrder.isNotEmpty()) {
                val order = JSONArray()
                item.mdbListRatingOrder.forEach { order.put(it) }
                obj.put("mdbOrder", order)
            }
            item.mdbListRatings?.let { r ->
                val ro = JSONObject()
                r.trakt?.let { ro.put("trakt", it) }
                r.imdb?.let { ro.put("imdb", it) }
                r.tmdb?.let { ro.put("tmdb", it) }
                r.letterboxd?.let { ro.put("letterboxd", it) }
                r.tomatoes?.let { ro.put("tomatoes", it) }
                r.audience?.let { ro.put("audience", it) }
                r.metacritic?.let { ro.put("metacritic", it) }
                r.mal?.let { ro.put("mal", it) }
                ro.put("tomatoesCertified", r.tomatoesCertified)
                ro.put("audienceCertified", r.audienceCertified)
                obj.put("mdb", ro)
            }
            array.put(obj)
        }
        array.toString()
    }.getOrNull()

    private fun decodeCachedPairs(json: String?): List<Pair<MetaPreview, String>> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(json)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val rawType = obj.optString("rawType").ifBlank { "movie" }
                    val genres = buildList {
                        val ga = obj.optJSONArray("genres")
                        if (ga != null) {
                            for (g in 0 until ga.length()) {
                                val s = ga.optString(g)
                                if (s.isNotBlank()) add(s)
                            }
                        }
                    }
                    val order = buildList {
                        val oa = obj.optJSONArray("mdbOrder")
                        if (oa != null) {
                            for (k in 0 until oa.length()) {
                                val s = oa.optString(k)
                                if (s.isNotBlank()) add(s)
                            }
                        }
                    }.ifEmpty { MDBListSettings.DEFAULT_RATING_ORDER }
                    val mdb = obj.optJSONObject("mdb")?.let { ro ->
                        MDBListRatings(
                            trakt = ro.optDouble("trakt").takeIf { !it.isNaN() },
                            imdb = ro.optDouble("imdb").takeIf { !it.isNaN() },
                            tmdb = ro.optDouble("tmdb").takeIf { !it.isNaN() },
                            letterboxd = ro.optDouble("letterboxd").takeIf { !it.isNaN() },
                            tomatoes = ro.optDouble("tomatoes").takeIf { !it.isNaN() },
                            audience = ro.optDouble("audience").takeIf { !it.isNaN() },
                            metacritic = ro.optDouble("metacritic").takeIf { !it.isNaN() },
                            mal = ro.optDouble("mal").takeIf { !it.isNaN() },
                            tomatoesCertified = ro.optBoolean("tomatoesCertified", false),
                            audienceCertified = ro.optBoolean("audienceCertified", false),
                        )
                    }
                    val imdb = obj.optDouble("imdbRating").takeIf { !it.isNaN() }?.toFloat()
                    val meta = MetaPreview(
                        id = id,
                        type = ContentType.fromString(rawType),
                        rawType = rawType,
                        name = obj.optString("name"),
                        poster = obj.optString("poster").takeIf { it.isNotBlank() && it != "null" },
                        posterShape = PosterShape.LANDSCAPE,
                        background = obj.optString("background").takeIf { it.isNotBlank() && it != "null" },
                        logo = obj.optString("logo").takeIf { it.isNotBlank() && it != "null" },
                        description = obj.optString("description").takeIf { it.isNotBlank() && it != "null" },
                        releaseInfo = obj.optString("releaseInfo").takeIf { it.isNotBlank() && it != "null" },
                        imdbRating = imdb,
                        genres = genres,
                        released = obj.optString("released").takeIf { it.isNotBlank() && it != "null" },
                        landscapePoster = obj.optString("landscapePoster").takeIf { it.isNotBlank() && it != "null" },
                        mdbListRatings = mdb,
                        mdbListRatingOrder = order,
                    )
                    add(meta to obj.optString("addon"))
                }
            }
        }.getOrDefault(emptyList())
    }
}

/** Direct-play hook registered by NuvioNavHost so Echo banner "Play" launches playback across Home & Collections.
 *  3rd parameter is manualSelection: false honors user's StreamAutoPlayMode (manual opens Streams, regex/auto plays);
 *  true (long-press / MENU) always opens Streams. */
internal object EchoBannerActions {
    @Volatile var onPlayItem: ((MetaPreview, String, Boolean) -> Unit)? = null
}

private val AmbientPalette = listOf(
    Color(0xFF7B3418), // burnt amber
    Color(0xFF5E4E10), // warm olive gold
    Color(0xFF173E5C), // deep ocean blue
    Color(0xFF3E1F4F), // midnight plum
    Color(0xFF1A4336), // dark emerald
    Color(0xFF5C1E26), // cinema crimson
)

private fun ambientColorFor(item: MetaPreview, fallback: Color): Color {
    val key = item.id.ifBlank { item.name }
    if (key.isBlank()) return fallback
    return AmbientPalette[abs(key.hashCode()) % AmbientPalette.size]
}

/**
 * Reusable Nuvio Echo rounded featured hero banner card with:
 * - Wide rounded framing + soft ambient glow wash behind the card
 * - Crossfading 16:9 backdrop (with prefetch + poster fallback) and cinema scrim
 * - Clear logo (with automatic title fallback if logo fails/missing)
 * - Full MDBList ratings row (IMDb, RT, Popcorn, Metacritic, Letterboxd, TMDB, Trakt, MAL)
 * - 1-second auto-playing trailer preview that hides controls/metadata leaving ONLY the logo + "Press back to exit trailer"
 * - "Play" (direct playback) and "Details" glass pill buttons with rock-solid focus & key handling
 * - Bottom-right carousel dot indicator with D-pad Left/Right cycling + auto-advance
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun EchoHeroBannerCard(
    items: List<MetaPreview>,
    onWatchNow: (MetaPreview) -> Unit,
    onMoreInfo: (MetaPreview) -> Unit,
    onPlayLongPress: ((MetaPreview) -> Unit)? = null,
    modifier: Modifier = Modifier,
    bannerHeight: Dp = 278.dp,
    horizontalPadding: Dp = 16.dp,
    topPadding: Dp = 8.dp,
    bottomPadding: Dp = 8.dp,
    firstButtonFocusRequester: FocusRequester? = null,
    secondaryButtonFocusRequester: FocusRequester? = null,
    mdbListRatingOrder: List<String> = MDBListSettings.DEFAULT_RATING_ORDER,
    trailerPreviewUrls: Map<String, String> = emptyMap(),
    trailerPreviewAudioUrls: Map<String, String> = emptyMap(),
    onRequestTrailerPreview: ((MetaPreview) -> Unit)? = null,
    onRequestEnrichment: ((MetaPreview) -> Unit)? = null,
    onUpFromBanner: (() -> Boolean)? = null,
    onDownFromBanner: (() -> Unit)? = null,
    onBannerFocused: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val bannerStyle by EchoBannerPrefs.style.collectAsState()
    val isFullBleed = bannerStyle == HeroBannerStyle.FULL_BLEED
    val pageBgColor = NuvioTheme.colors.Background
    val bannerShape = if (isFullBleed) RoundedCornerShape(0.dp) else RoundedCornerShape(20.dp)
    val effectiveHorizontalPadding = if (isFullBleed) 0.dp else horizontalPadding
    val effectiveTopPadding = if (isFullBleed) 0.dp else topPadding
    val effectiveBottomPadding = if (isFullBleed) 0.dp else bottomPadding
    val featured = remember(items) {
        items
            .filter { !it.backdropUrl.isNullOrBlank() }
            .distinctBy { it.id }
            .take(7)
            .ifEmpty { items.distinctBy { it.id }.take(7) }
    }
    if (featured.isEmpty()) {
        // Show the hero banner shell immediately while items load (never flash Modern hero!)
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(
                    start = effectiveHorizontalPadding,
                    end = effectiveHorizontalPadding,
                    top = effectiveTopPadding,
                    bottom = effectiveBottomPadding,
                ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bannerHeight)
                    .clip(bannerShape)
                    .background(if (isFullBleed) pageBgColor else Color(0xFF0E1015))
                    .then(
                        if (isFullBleed) Modifier
                        else Modifier.border(
                            BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            bannerShape,
                        )
                    ),
            )
        }
        return
    }

    // Preserve the active slide by ID so catalog updates or metadata enrichment never snap back to slide 0.
    var activeItemId by remember { mutableStateOf<String?>(null) }
    val activeIndex = remember(featured, activeItemId) {
        val id = activeItemId
        if (id == null) 0
        else featured.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: 0
    }
    val safeIndex = activeIndex.coerceIn(0, featured.lastIndex)
    val current = featured[safeIndex]

    val latestCurrent by rememberUpdatedState(current)
    val latestOnPlay by rememberUpdatedState(onWatchNow)
    val latestOnPlayLong by rememberUpdatedState(onPlayLongPress)
    val latestOnDetails by rememberUpdatedState(onMoreInfo)
    val latestOnRequestTrailer by rememberUpdatedState(onRequestTrailerPreview)
    val latestOnRequestEnrichment by rememberUpdatedState(onRequestEnrichment)
    val playLongPressTracker = rememberLongPressKeyTracker()
    var playLongPressFired by remember { mutableStateOf(false) }

    var watchFocused by remember { mutableStateOf(false) }
    var infoFocused by remember { mutableStateOf(false) }
    var pressingWatch by remember { mutableStateOf(false) }
    var pressingInfo by remember { mutableStateOf(false) }
    var lastActionAtMs by remember { mutableLongStateOf(0L) }
    val anyFocused = watchFocused || infoFocused
    var bannerFocusedDebounced by remember { mutableStateOf(false) }

    // Trailer preview state: starts after staying > 1s on the current slide while focused.
    var trailerRequestedForId by remember { mutableStateOf<String?>(null) }
    var trailerPlayingForId by remember { mutableStateOf<String?>(null) }
    var trailerFirstFrameRendered by remember { mutableStateOf(false) }
    var trailerDismissedForId by remember { mutableStateOf<String?>(null) }

    val activeTrailerUrl = trailerPreviewUrls[current.id]?.takeIf { it.isNotBlank() }
    val activeTrailerAudioUrl = trailerPreviewAudioUrls[current.id]
    val isTrailerActive = trailerPlayingForId == current.id && activeTrailerUrl != null
    val hideChromeForTrailer = isTrailerActive && trailerFirstFrameRendered

    val stopTrailer: (Boolean) -> Unit = { dismissCurrent ->
        if (dismissCurrent) {
            trailerDismissedForId = current.id
        }
        trailerPlayingForId = null
        trailerFirstFrameRendered = false
    }

    LaunchedEffect(anyFocused) {
        if (anyFocused) {
            bannerFocusedDebounced = true
            onBannerFocused?.invoke()
        } else {
            delay(220L)
            bannerFocusedDebounced = false
            trailerPlayingForId = null
            trailerFirstFrameRendered = false
        }
    }

    // Reset trailer state cleanly and trigger MDBList/metadata enrichment when changing slides.
    LaunchedEffect(current.id) {
        if (trailerPlayingForId != current.id) {
            trailerPlayingForId = null
            trailerFirstFrameRendered = false
        }
        if (trailerDismissedForId != current.id) {
            trailerDismissedForId = null
        }
        trailerRequestedForId = null
        latestOnRequestEnrichment?.invoke(latestCurrent)
    }

    // Trigger trailer preview after staying > 1s on a slide while focused.
    // Debounced focus ensures Play <-> Details never cancels or restarts the trailer!
    // Retries twice if URL is still empty (e.g., startup grace or slow extraction).
    LaunchedEffect(current.id, bannerFocusedDebounced, trailerDismissedForId, onRequestTrailerPreview != null) {
        if (!bannerFocusedDebounced || onRequestTrailerPreview == null || trailerDismissedForId == current.id) {
            return@LaunchedEffect
        }
        delay(1_000L)
        if (!bannerFocusedDebounced || trailerDismissedForId == current.id) return@LaunchedEffect
        if (trailerRequestedForId != current.id || trailerPreviewUrls[current.id].isNullOrBlank()) {
            trailerRequestedForId = current.id
            latestOnRequestTrailer?.invoke(latestCurrent)
        }
        trailerPlayingForId = current.id
        repeat(2) { attempt ->
            delay(if (attempt == 0) 2_400L else 3_500L)
            if (!bannerFocusedDebounced || trailerDismissedForId == current.id) return@LaunchedEffect
            if (trailerPreviewUrls[current.id].isNullOrBlank()) {
                latestOnRequestTrailer?.invoke(latestCurrent)
            }
        }
    }

    // Pressing Back exits the trailer back to the full banner first!
    BackHandler(enabled = isTrailerActive) {
        stopTrailer(true)
    }

    // Prefetch adjacent backdrops (plus active logo) sized to 720p so Mali-G52 decodes instantly.
    LaunchedEffect(featured, safeIndex) {
        listOf(safeIndex, (safeIndex + 1) % featured.size, (safeIndex + 2) % featured.size)
            .distinct()
            .forEach { idx ->
                val item = featured.getOrNull(idx) ?: return@forEach
                val url = item.backdropUrl ?: item.landscapePoster ?: item.poster
                if (!url.isNullOrBlank()) {
                    context.imageLoader.enqueue(
                        ImageRequest.Builder(context)
                            .data(url)
                            .size(1280, 720)
                            .memoryCacheKey(url)
                            .diskCacheKey(url)
                            .build()
                    )
                }
                if (idx == safeIndex && !item.logo.isNullOrBlank()) {
                    context.imageLoader.enqueue(
                        ImageRequest.Builder(context)
                            .data(item.logo)
                            .size(520, 120)
                            .memoryCacheKey(item.logo)
                            .diskCacheKey(item.logo)
                            .build()
                    )
                }
            }
    }

    val fireAction: (isPlay: Boolean) -> Unit = { isPlay ->
        val now = System.currentTimeMillis()
        if (now - lastActionAtMs > 300L) {
            lastActionAtMs = now
            // Pause without permanently dismissing so returning from Details can play the trailer again.
            stopTrailer(false)
            if (isPlay) latestOnPlay(latestCurrent) else latestOnDetails(latestCurrent)
        }
    }

    val infoRequester = remember { FocusRequester() }
    val fallbackWatchRequester = remember { FocusRequester() }
    val watchRequester = firstButtonFocusRequester ?: fallbackWatchRequester

    // Gentle auto-advance while the user isn't hovering a banner button or watching a trailer.
    LaunchedEffect(featured.size, anyFocused, isTrailerActive) {
        if (featured.size <= 1 || anyFocused || isTrailerActive) return@LaunchedEffect
        while (true) {
            delay(8_000L)
            activeItemId = featured[(safeIndex + 1) % featured.size].id
        }
    }

    val ambientGlowEnabled = LocalAmbientGlowEnabled.current
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val ambientTarget = ambientColorFor(current, NuvioTheme.colors.Secondary)
    val ambientColor by animateColorAsState(
        targetValue = ambientTarget,
        animationSpec = tween(700),
        label = "echoAmbientColor",
    )

    var logoLoadFailed by remember(current.logo) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (ambientGlowEnabled && !isFullBleed) {
                    Modifier.background(
                        Brush.verticalGradient(
                            colors = listOf(
                                ambientColor.copy(alpha = 0.52f),
                                ambientColor.copy(alpha = 0.18f),
                                Color.Transparent,
                            )
                        )
                    )
                } else {
                    Modifier
                }
            )
            .padding(
                start = effectiveHorizontalPadding,
                end = effectiveHorizontalPadding,
                top = effectiveTopPadding,
                bottom = effectiveBottomPadding,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(bannerHeight)
                .clip(bannerShape)
                .background(if (isFullBleed) pageBgColor else Color(0xFF0E1015))
                .then(
                    if (isFullBleed) {
                        Modifier
                    } else {
                        Modifier.border(
                            BorderStroke(
                                1.dp,
                                if (liquidGlassEnabled) {
                                    Brush.linearGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.34f),
                                            Color.White.copy(alpha = 0.12f),
                                            Color.White.copy(alpha = 0.08f),
                                        )
                                    )
                                } else {
                                    Brush.linearGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.14f),
                                            Color.White.copy(alpha = 0.14f),
                                        )
                                    )
                                }
                            ),
                            bannerShape,
                        )
                    }
                ),
        ) {
            // Crossfading backdrop image keyed ONLY on (id, url) so metadata enrichment never reloads or re-fades it!
            val currentBackdropCandidates = remember(current.id, current.background, current.landscapePoster, current.poster) {
                listOfNotNull(current.background, current.landscapePoster, current.poster)
                    .filter { it.isNotBlank() }
                    .distinct()
            }
            var backdropFallbackIdx by remember(current.id) { mutableIntStateOf(0) }
            val currentBackdropUrl = currentBackdropCandidates.getOrNull(
                backdropFallbackIdx.coerceIn(0, (currentBackdropCandidates.size - 1).coerceAtLeast(0))
            )
            Crossfade(
                targetState = current.id to currentBackdropUrl,
                animationSpec = tween(420),
                label = "echoBannerBackdrop",
                modifier = Modifier.fillMaxSize(),
            ) { (_, imgUrl) ->
                if (!imgUrl.isNullOrBlank()) {
                    val backdropRequest = remember(context, imgUrl) {
                        ImageRequest.Builder(context)
                            .data(imgUrl)
                            .size(1280, 720)
                            .memoryCacheKey(imgUrl)
                            .diskCacheKey(imgUrl)
                            .build()
                    }
                    AsyncImage(
                        model = backdropRequest,
                        contentDescription = current.name,
                        contentScale = ContentScale.Crop,
                        onError = { err ->
                            android.util.Log.w("EchoBanner", "Backdrop failed ($imgUrl): ${err.result.throwable}")
                            if (backdropFallbackIdx < currentBackdropCandidates.lastIndex) {
                                backdropFallbackIdx++
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Inline trailer preview player (plays automatically after 1s on banner!)
            if (isTrailerActive && activeTrailerUrl != null) {
                TrailerPlayer(
                    trailerUrl = activeTrailerUrl,
                    trailerAudioUrl = activeTrailerAudioUrl,
                    isPlaying = true,
                    onEnded = { stopTrailer(true) },
                    onError = { stopTrailer(false) },
                    onFirstFrameRendered = { trailerFirstFrameRendered = true },
                    muted = false,
                    cropToFill = true,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Left + bottom dark cinema scrim; Full bleed fades seamlessly right into page background!
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colorStops = if (hideChromeForTrailer) {
                                arrayOf(
                                    0.0f to (if (isFullBleed) pageBgColor else Color.Black).copy(alpha = 0.35f),
                                    0.45f to Color.Transparent,
                                    1.0f to Color.Transparent,
                                )
                            } else if (isFullBleed) {
                                arrayOf(
                                    0.0f to pageBgColor.copy(alpha = 0.92f),
                                    0.38f to pageBgColor.copy(alpha = 0.56f),
                                    0.68f to Color.Transparent,
                                    1.0f to Color.Transparent,
                                )
                            } else {
                                arrayOf(
                                    0.0f to Color.Black.copy(alpha = 0.88f),
                                    0.42f to Color.Black.copy(alpha = 0.56f),
                                    0.72f to Color.Black.copy(alpha = 0.14f),
                                    1.0f to Color.Transparent,
                                )
                            }
                        )
                    ),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = if (isFullBleed) {
                                arrayOf(
                                    0.0f to Color.Black.copy(alpha = if (hideChromeForTrailer) 0.0f else 0.16f),
                                    0.42f to Color.Transparent,
                                    0.78f to pageBgColor.copy(alpha = if (hideChromeForTrailer) 0.50f else 0.72f),
                                    1.0f to pageBgColor,
                                )
                            } else {
                                arrayOf(
                                    0.0f to Color.Black.copy(alpha = if (hideChromeForTrailer) 0.0f else 0.10f),
                                    0.55f to Color.Transparent,
                                    1.0f to Color.Black.copy(alpha = if (hideChromeForTrailer) 0.62f else 0.84f),
                                )
                            }
                        )
                    ),
            )
            // Clean seamless Full bleed (no hazy radial oval overlay behind hero text).

            // Bottom-left content stack:
            // Normal chrome stays ALWAYS composed (faded via graphicsLayer alpha during trailer) so
            // Play/Details NEVER lose focus — keeping the full trailer playing AND letting Down/Up/Left/Right work!
            val chromeAlpha by animateFloatAsState(
                targetValue = if (hideChromeForTrailer) 0f else 1f,
                animationSpec = tween(240),
                label = "echoChromeAlpha",
            )
            val trailerOverlayAlpha by animateFloatAsState(
                targetValue = if (hideChromeForTrailer) 1f else 0f,
                animationSpec = tween(300),
                label = "echoTrailerOverlayAlpha",
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(if (isFullBleed) 0.66f else 0.62f)
                    .padding(
                        start = if (isFullBleed) 28.dp else 24.dp,
                        bottom = if (isFullBleed) 26.dp else 22.dp,
                        end = 16.dp
                    ),
            ) {
                val showLogo = !current.logo.isNullOrBlank() && !logoLoadFailed
                Column(
                    modifier = Modifier.graphicsLayer { alpha = chromeAlpha },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Logo (only fall back to title text when no logo exists or loading actually fails)
                    if (showLogo) {
                        val logoRequest = remember(context, current.logo) {
                            ImageRequest.Builder(context)
                                .data(current.logo)
                                .size(520, 120)
                                .memoryCacheKey(current.logo)
                                .diskCacheKey(current.logo)
                                .build()
                        }
                        AsyncImage(
                            model = logoRequest,
                            contentDescription = current.name,
                            onError = { err ->
                                android.util.Log.w("EchoBanner", "Logo failed (${current.logo}): ${err.result.throwable}")
                                logoLoadFailed = true
                            },
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.BottomStart,
                            modifier = Modifier
                                .heightIn(min = 32.dp, max = 58.dp)
                                .widthIn(max = 260.dp),
                        )
                    } else {
                        Text(
                            text = current.name.uppercase(Locale.getDefault()),
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.2.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // Metadata, MDBList ratings, description, and action buttons
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Metadata row: Show/Movie • Genre • Year
                        val typeLabel = when (current.type) {
                            ContentType.SERIES -> "Show"
                            ContentType.MOVIE -> "Movie"
                            else -> current.rawType.replaceFirstChar { it.uppercase() }
                        }
                        val year = current.releaseInfo
                            ?.let { Regex("(19|20)\\d{2}").find(it)?.value }
                            ?: current.released?.take(4)?.takeIf { it.all(Char::isDigit) }
                        val genre = current.genres.firstOrNull()
                        val parts = listOfNotNull(typeLabel, genre, year)
                        val mdbRatings = current.mdbListRatings
                        val hasMdbList = mdbRatings != null && !mdbRatings.isEmpty()
                        val imdbFallback = current.imdbRating?.takeIf { it > 0f }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = parts.joinToString("  •  "),
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!hasMdbList && imdbFallback != null) {
                                Text(
                                    text = "•",
                                    color = Color.White.copy(alpha = 0.65f),
                                    fontSize = 12.sp,
                                )
                                val imdbLogoModel = remember(context) {
                                    ImageRequest.Builder(context)
                                        .data(R.raw.imdb_logo_2016)
                                        .build()
                                }
                                AsyncImage(
                                    model = imdbLogoModel,
                                    contentDescription = "IMDb",
                                    modifier = Modifier.size(20.dp),
                                    contentScale = ContentScale.Fit,
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1f", imdbFallback),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        // Full MDBList ratings row (IMDb, RT, Popcorn, Metacritic, Letterboxd, TMDB, Trakt, MAL...)
                        if (hasMdbList) {
                            MDBListRatingsRow(
                                ratings = mdbRatings!!,
                                order = current.mdbListRatingOrder.ifEmpty { mdbListRatingOrder },
                                iconSize = 18.dp,
                            )
                        }

                        // 2-line description
                        val overview = current.description?.trim().orEmpty()
                        if (overview.isNotEmpty()) {
                            Text(
                                text = overview,
                                color = Color.White.copy(alpha = 0.84f),
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        // Action pills: ▶ Play  |  Details — original Nuvio proportions in translucent liquid glass
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val accent = NuvioTheme.colors.Secondary
                            val watchBg = if (watchFocused) {
                                accent.copy(alpha = 0.90f)
                            } else {
                                Color.White.copy(alpha = 0.16f)
                            }
                            val watchBorder = if (watchFocused) {
                                Color.White.copy(alpha = 0.92f)
                            } else {
                                Color.White.copy(alpha = 0.34f)
                            }
                            val watchTint = when {
                                watchFocused && accent.luminance() > 0.45f -> Color(0xFF0C0E14)
                                else -> Color.White
                            }
                            val isSelectKeyCode: (Int) -> Boolean = { code ->
                                code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                                    code == AndroidKeyEvent.KEYCODE_ENTER ||
                                    code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                            }
                            Row(
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(NuvioTheme.spacing.xxl))
                                    .background(watchBg)
                                    .border(
                                        BorderStroke(
                                            width = if (watchFocused) 2.dp else 1.dp,
                                            color = watchBorder,
                                        ),
                                        RoundedCornerShape(NuvioTheme.spacing.xxl),
                                    )
                                    .focusRequester(watchRequester)
                                    .then(
                                        if (secondaryButtonFocusRequester != null) {
                                            Modifier.focusRequester(secondaryButtonFocusRequester)
                                        } else Modifier
                                    )
                                    .onFocusChanged { watchFocused = it.isFocused }
                                    .onPreviewKeyEvent { ev ->
                                        val native = ev.nativeKeyEvent
                                        if (!hideChromeForTrailer && latestOnPlayLong != null) {
                                            if (native.action == AndroidKeyEvent.ACTION_DOWN && native.repeatCount == 0 && isSelectKeyCode(native.keyCode)) {
                                                playLongPressFired = false
                                            }
                                            if (native.action == AndroidKeyEvent.ACTION_DOWN && native.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
                                                playLongPressFired = true
                                                if (native.repeatCount == 0) {
                                                    stopTrailer(true)
                                                    latestOnPlayLong?.invoke(latestCurrent)
                                                }
                                                return@onPreviewKeyEvent true
                                            }
                                            if (playLongPressTracker.handle(native, isSelectKeyCode) {
                                                    playLongPressFired = true
                                                    stopTrailer(true)
                                                    latestOnPlayLong?.invoke(latestCurrent)
                                                }
                                            ) {
                                                if (native.action == AndroidKeyEvent.ACTION_UP) {
                                                    playLongPressFired = false
                                                    pressingWatch = false
                                                }
                                                return@onPreviewKeyEvent true
                                            }
                                            if (native.action == AndroidKeyEvent.ACTION_UP && playLongPressFired && isSelectKeyCode(native.keyCode)) {
                                                playLongPressFired = false
                                                pressingWatch = false
                                                return@onPreviewKeyEvent true
                                            }
                                        }
                                        val isConfirm = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
                                        if (isConfirm) {
                                            if (hideChromeForTrailer) {
                                                if (ev.type == KeyEventType.KeyUp) stopTrailer(true)
                                                return@onPreviewKeyEvent true
                                            }
                                            if (ev.type == KeyEventType.KeyDown) {
                                                pressingWatch = true
                                            } else if (ev.type == KeyEventType.KeyUp) {
                                                pressingWatch = false
                                                if (!playLongPressFired) fireAction(true)
                                            }
                                            return@onPreviewKeyEvent true
                                        }
                                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (ev.key) {
                                            Key.DirectionRight -> {
                                                runCatching { infoRequester.requestFocus() }
                                                true
                                            }
                                            Key.DirectionLeft -> {
                                                if (featured.size > 1) {
                                                    stopTrailer(true)
                                                    activeItemId = featured[(safeIndex - 1 + featured.size) % featured.size].id
                                                }
                                                true
                                            }
                                            Key.DirectionUp -> {
                                                stopTrailer(false)
                                                onUpFromBanner?.invoke() ?: false
                                            }
                                            Key.DirectionDown -> {
                                                stopTrailer(false)
                                                if (onDownFromBanner != null) { onDownFromBanner(); true } else false
                                            }
                                            else -> false
                                        }
                                    }
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        if (hideChromeForTrailer) stopTrailer(true)
                                        else if (!playLongPressFired) fireAction(true)
                                    }
                                    .padding(horizontal = NuvioTheme.spacing.xl),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = watchTint,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = "Play",
                                    color = watchTint,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            val infoBg = if (infoFocused) {
                                accent.copy(alpha = 0.88f)
                            } else {
                                Color.Black.copy(alpha = 0.34f)
                            }
                            val infoBorder = if (infoFocused) {
                                Color.White.copy(alpha = 0.92f)
                            } else {
                                Color.White.copy(alpha = 0.34f)
                            }
                            val infoTint = when {
                                infoFocused && accent.luminance() > 0.45f -> Color(0xFF0C0E14)
                                else -> Color.White
                            }
                            Row(
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(NuvioTheme.spacing.xxl))
                                    .background(infoBg)
                                    .border(
                                        BorderStroke(
                                            width = if (infoFocused) 2.dp else 1.dp,
                                            color = infoBorder,
                                        ),
                                        RoundedCornerShape(NuvioTheme.spacing.xxl),
                                    )
                                    .focusRequester(infoRequester)
                                    .onFocusChanged { infoFocused = it.isFocused }
                                    .onPreviewKeyEvent { ev ->
                                        val isConfirm = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
                                        if (isConfirm) {
                                            if (hideChromeForTrailer) {
                                                if (ev.type == KeyEventType.KeyUp) stopTrailer(true)
                                                return@onPreviewKeyEvent true
                                            }
                                            if (ev.type == KeyEventType.KeyDown) {
                                                pressingInfo = true
                                            } else if (ev.type == KeyEventType.KeyUp) {
                                                pressingInfo = false
                                                fireAction(false)
                                            }
                                            return@onPreviewKeyEvent true
                                        }
                                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (ev.key) {
                                            Key.DirectionLeft -> {
                                                runCatching { watchRequester.requestFocus() }
                                                true
                                            }
                                            Key.DirectionRight -> {
                                                if (featured.size > 1) {
                                                    stopTrailer(true)
                                                    activeItemId = featured[(safeIndex + 1) % featured.size].id
                                                }
                                                true
                                            }
                                            Key.DirectionUp -> {
                                                stopTrailer(false)
                                                onUpFromBanner?.invoke() ?: false
                                            }
                                            Key.DirectionDown -> {
                                                stopTrailer(false)
                                                if (onDownFromBanner != null) { onDownFromBanner(); true } else false
                                            }
                                            else -> false
                                        }
                                    }
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        if (hideChromeForTrailer) stopTrailer(true)
                                        else fireAction(false)
                                    }
                                    .padding(horizontal = NuvioTheme.spacing.xl),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = infoTint,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Details",
                                    color = infoTint,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                    // Clean trailer-only overlay: ONLY the logo (no hint text)
                if (trailerOverlayAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .graphicsLayer { alpha = trailerOverlayAlpha },
                    ) {
                        if (showLogo) {
                            val trailerLogoRequest = remember(context, current.logo) {
                                ImageRequest.Builder(context)
                                    .data(current.logo)
                                    .size(520, 120)
                                    .memoryCacheKey(current.logo)
                                    .diskCacheKey(current.logo)
                                    .build()
                            }
                            AsyncImage(
                                model = trailerLogoRequest,
                                contentDescription = current.name,
                                onError = { logoLoadFailed = true },
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.BottomStart,
                                modifier = Modifier
                                    .heightIn(min = 24.dp, max = 42.dp)
                                    .widthIn(max = 168.dp),
                            )
                        } else {
                            Text(
                                text = current.name.uppercase(Locale.getDefault()),
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.0.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Bottom-right carousel dot indicator (fades out during trailer playback)
            AnimatedVisibility(
                visible = featured.size > 1 && !hideChromeForTrailer,
                enter = fadeIn(tween(240)),
                exit = fadeOut(tween(180)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 18.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.42f))
                        .border(BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f)), RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                        .animateContentSize(tween(200)),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    featured.indices.forEach { idx ->
                        val isActive = idx == safeIndex
                        val dotWidth by animateDpAsState(
                            targetValue = if (isActive) 14.dp else 5.dp,
                            animationSpec = tween(220),
                            label = "echoDotWidth",
                        )
                        Box(
                            modifier = Modifier
                                .height(5.dp)
                                .width(dotWidth)
                                .clip(CircleShape)
                                .background(
                                    if (isActive) Color.White else Color.White.copy(alpha = 0.38f)
                                ),
                        )
                    }
                }
            }
        }
    }
}
