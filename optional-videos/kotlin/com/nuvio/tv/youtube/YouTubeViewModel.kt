/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/youtube/YouTubeViewModel.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import com.nuvio.tv.core.util.withAppLocale
import androidx.lifecycle.ViewModel
import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.sharedutils.rx.RxHelper
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

enum class YtKind { VIDEO, CHANNEL, PLAYLIST }

/** One card. Kept separate from MediaServiceCore's types so the UI never touches them. */
data class YtItem(
    val kind: YtKind,
    val videoId: String?,
    val title: String,
    val author: String?,
    /** Views and upload time, as YouTube words them. */
    val meta: String? = null,
    /** The engine's published-time text, used when the second line leaves it out. */
    val postTime: String? = null,
    val thumbnail: String?,
    val badge: String?,
    val isLive: Boolean,
    /** A vertical Short: its card keeps the tall shape instead of a 16:9 crop. */
    val isShorts: Boolean = false,
    val channelId: String?,
    /** How much YouTube says you've watched (0-100), from your account. */
    val percentWatched: Int,
    internal val source: MediaItem,
    /** A subscribed channel with videos you haven't seen yet (YouTube's dot in the channel list). */
    val hasNew: Boolean = false
)

/**
 * The Subscriptions page's extra parts, laid out like YouTube's: its "Most relevant" row and the Shorts from your
 * channels above the newest-first list (which stays in [YtUiState.grid]), and the channel list down the side.
 */
data class YtSubsPage(
    /** YouTube's own name for the row when it sends one; the screen says "Most relevant" otherwise. */
    val relevantTitle: String? = null,
    val relevant: List<YtItem> = emptyList(),
    val shorts: List<YtItem> = emptyList(),
    /** The channels YouTube lists first (the ones you watch most). Can be empty. */
    val topChannels: List<YtItem> = emptyList(),
    /** Every channel you follow, A–Z. */
    val channels: List<YtItem> = emptyList()
)

data class YtRow(
    val title: String,
    val items: List<YtItem>,
    /** Where this row's next page comes from, so scrolling to its end can load more. */
    internal val group: MediaGroup? = null,
    val canLoadMore: Boolean = false,
    val moreFailed: Boolean = false,
)

/** The feeds along the top. Grid feeds are one long list; the others are rows of videos. */
enum class YtTab(
    /** The English label the YouTube engine expects for this feed. */
    val title: String,
    @StringRes val titleRes: Int,
    val needsSignIn: Boolean = false,
    val grid: Boolean = false
) {
    // No Trending: YouTube retired that page, and its requests are now refused.
    HOME("Home", R.string.nutube_tab_home),
    SUBSCRIPTIONS("Subscriptions", R.string.nutube_tab_subscriptions, needsSignIn = true, grid = true),
    HISTORY("History", R.string.nutube_tab_history, needsSignIn = true, grid = true),
    PLAYLISTS("Playlists", R.string.nutube_tab_playlists, needsSignIn = true, grid = true),
    LIVE("Live", R.string.nutube_tab_live),
    MUSIC("Music", R.string.nutube_tab_music),
    GAMING("Gaming", R.string.nutube_tab_gaming),
    NEWS("News", R.string.nutube_tab_news),
    SPORTS("Sports", R.string.nutube_tab_sports),
    SHORTS("Shorts", R.string.nutube_tab_shorts, grid = true)
    // The old Channels tab is part of Subscriptions now (its channel list down the side, like YouTube).
}

/** The filter chips over search results, in YouTube's order. */
enum class YtSearchFilter(@StringRes val labelRes: Int) {
    ALL(R.string.nutube_search_all),
    VIDEOS(R.string.nutube_search_videos),
    SHORTS(R.string.nutube_tab_shorts),
    CHANNELS(R.string.nutube_tab_channels),
    LIVE(R.string.nutube_tab_live)
}

data class YtSearch(val query: String, val filter: YtSearchFilter = YtSearchFilter.ALL)

data class YtUiState(
    val tab: YtTab = YtTab.HOME,
    val signedIn: Boolean = false,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val moreFailed: Boolean = false,
    val error: String? = null,
    val rows: List<YtRow> = emptyList(),
    val grid: List<YtItem> = emptyList(),
    val canLoadMore: Boolean = false,
    /** Set while looking at a channel, playlist or search opened from a feed; Back returns to the feed. */
    val subTitle: String? = null,
    /** The Subscriptions page's rows and channel list; null on every other page. */
    val subs: YtSubsPage? = null,
    /** What was searched and which filter chip is picked, while the page is a search; null otherwise. */
    val search: YtSearch? = null
) {
    val isEmpty get() = rows.isEmpty() && grid.isEmpty() &&
        (subs == null || (subs.relevant.isEmpty() && subs.shorts.isEmpty() && subs.channels.isEmpty()))
}

/** A card's long-press menu: what it is, and what the menu has found out about it. */
data class YtItemMenu(
    val item: YtItem,
    val signedIn: Boolean = false,
    /** Whether the video's channel is subscribed, once it's known. */
    val subscribed: Boolean? = null,
    /** A feed card often arrives without its channel ID; the menu is looking it up. */
    val loadingChannel: Boolean = false,
    val playlists: List<YtPlaylistRow>? = null,
    val loadingPlaylists: Boolean = false,
    val busy: Boolean = false,
    /** A playlist card that is already in the pinned row on the YouTube page. */
    val pinned: Boolean = false,
    val message: String? = null
)

/** What the player needs to start a video. */
data class YtPlayable(
    val url: String,
    val title: String,
    val poster: String?,
    val videoId: String,
    val headers: Map<String, String> = emptyMap(),
    /** Whether this is a live stream; live uses VLC when it is the selected engine. */
    val isLive: Boolean = false,
    /** A vertical Short: it opens in the Shorts screen instead of the regular player. */
    val isShorts: Boolean = false,
    /** When this was looked up. YouTube's stream links stop working after a few hours. */
    val lookedUpAt: Long = android.os.SystemClock.elapsedRealtime(),
    /** The copy saved in Downloads ([url] is the file): played as it is, with nothing looked up again. */
    val saved: Boolean = false,
    /** Start at the beginning instead of where it was left. */
    val fromStart: Boolean = false,
    /** A live stream from its own pieces, like a video's links: the player's window reaches as far back as YouTube keeps it. */
    val livePieces: Boolean = false,
    /** InnerTube playback client that produced these URLs (used to switch away on 403), see [client]. */
    val clientName: String? = null,
    /** Clients whose links for this video were refused before these ones; new links skip them too. */
    val refused: Set<String> = emptySet(),
) {
    /** Still safe to play from, without asking YouTube again. */
    val isFresh: Boolean get() = android.os.SystemClock.elapsedRealtime() - lookedUpAt < 20 * 60 * 1000L
    /** Played long enough that a refusal means the links ran out, not that YouTube refuses the client. */
    val isWorn: Boolean get() = android.os.SystemClock.elapsedRealtime() - lookedUpAt > 40 * 60 * 1000L
}

/**
 * The YouTube section's data. Everything here is shown only inside the YouTube page; nothing is
 * handed to Home, Continue Watching or the library.
 */
class YouTubeViewModel(
    private val context: Context,
    private val playerSettingsDataStore: PlayerSettingsDataStore
) : ViewModel() {
    private companion object {
        const val TAG = "YouTubeVM"
        /** A single format lookup that takes longer than this is treated as stuck. */
        const val LOOKUP_TIMEOUT_MS = 30_000L
        /** Total time a video may spend switching clients before the user gets an error. */
        const val LOOKUP_BUDGET_MS = 75_000L
        const val PREFETCH_DELAY_MS = 600L
        const val SHORTS_PREFETCH_DELAY_MS = 250L
        /** How many Shorts after the current one have their links looked up ahead. */
        const val SHORTS_AHEAD = 3
        const val MAX_CACHED = 24
        const val MAX_HISTORY = 50
        /** How many more pages a Shorts session looks through for new Shorts before giving up. */
        const val MAX_SHORTS_PAGES = 4
        /** How much of a video counts as watched for hiding it. */
        const val WATCHED_PERCENT = 90
        /** A feed older than this is reloaded when the app comes back to NuTube. */
        const val FEED_MAX_AGE_MS = 5 * 60 * 1000L

        /**
         * Clients the engine marks as needing a proof-of-origin token. Their plain stream URLs come
         * back HTTP 403 in the player often enough that they are not worth trying for finished
         * videos. Live HLS from them is still used, since that path works.
         */
        val BROKEN_CLIENTS = setOf(
            "WEB", "WEB_CREATOR", "WEB_REMIX", "WEB_EMBEDDED_PLAYER", "MWEB",
            "ANDROID_VR", "iOS", "TVHTML5_SIMPLY_EMBEDDED_PLAYER"
        )
    }

    /** Channels left since the page loaded, which its channel list still has. */
    private val _unsubscribed = MutableStateFlow<Set<String>>(emptySet())
    val unsubscribed: StateFlow<Set<String>> = _unsubscribed.asStateFlow()

    private val _state = MutableStateFlow(YtUiState())
    val state: StateFlow<YtUiState> = _state.asStateFlow()

    private fun text(@StringRes id: Int, vararg args: Any): String =
        context.withAppLocale().getString(id, *args)

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** The video whose stream is being looked up right now, so the card can show a spinner. */
    private val _resolving = MutableStateFlow<String?>(null)
    val resolving: StateFlow<String?> = _resolving.asStateFlow()

    /** The card whose long-press menu is open. */
    private val _menu = MutableStateFlow<YtItemMenu?>(null)
    val menu: StateFlow<YtItemMenu?> = _menu.asStateFlow()

    private val service: com.liskovsoft.mediaserviceinterfaces.ServiceManager
        get() = YouTubeAccountScopes.engine(context, videoScope)
    private val videoScope = YouTubeAccountScopes.current()
    private val content: ContentService get() = service.contentService

    /** The page being shown: pages opened from it go on top, and Back takes them off. */
    private class Page(
        val state: YtUiState, val group: MediaGroup?, val filtersOn: Boolean, val channelBlockOn: Boolean,
        val load: (suspend CoroutineScope.() -> Unit)?
    )
    private val backStack = ArrayDeque<Page>()
    private var currentGroup: MediaGroup? = null
    /** The grid is a Shorts search: every card it loads is a Short. */
    private var gridShorts = false
    private var loadJob: Job? = null
    private var pageGeneration = 0L
    /** What loads the page being shown, so "Try again" repeats it. */
    private var pageLoad: (suspend CoroutineScope.() -> Unit)? = null

    // If the provider is unreachable, keep Back and retry usable. A slow second
    // batch must never discard the first one or replace another tab's results.
    private fun loadPage(block: suspend CoroutineScope.() -> Unit) {
        loadJob?.cancel()
        pageGeneration++
        currentGroup = null
        gridShorts = false
        pageLoad = block
        // The page before this one may have been loading more; its answer is dropped, so it can't clear these itself.
        _state.update { it.copy(loadingMore = false, moreFailed = false) }
        val request = viewModelScope.launch(block = block)
        loadJob = request
        val deadline = viewModelScope.launch {
            delay(12_000L)
            if (loadJob === request && request.isActive && _state.value.loading && _state.value.isEmpty) {
                request.cancel()
                _state.update { it.copy(loading = false, error = text(R.string.nutube_load_failed)) }
            }
        }
        request.invokeOnCompletion { deadline.cancel() }
    }
    /** When the feed last finished loading, used to refresh after the app has been away. */
    private var lastFeedLoadedAt = 0L

    /**
     * Caption languages kept in YouTube's generated manifest. YouTube offers a translation for
     * every language it knows (often 150+), which ExoPlayer turns into a separate text track.
     * Only the subtitle preference, the device languages and English are kept; see
     * [YouTubeCaptionTracks]. Starts with the device languages so playback works before settings load.
     */
    /** Your subtitle languages from Playback > Subtitles, best first: what "Automatically select subtitles" picks from. */
    @Volatile var subtitleLanguages: List<String> = emptyList()
        private set
    private val captionKeepLanguages = MutableStateFlow(YouTubeCaptionTracks.keepLanguages(null, null))

    // The first page sets these from init, so they have to be declared before it.
    /** Feed filters apply everywhere except History, which is meant to show what you've watched. */
    private var filtersOn = true
    /** Hidden channels are left out of feeds, but not out of that channel's own page. */
    private var channelBlockOn = true
    /** Your hidden words and channels, read again for every page. */
    private var hiddenWords: List<String> = emptyList()
    private var hiddenChannelIds: Set<String> = emptySet()
    private var hiddenVideoIds: Set<String> = emptySet()
    private var hiddenChannelNames: Set<String> = emptySet()

    val canGoBack: Boolean get() = backStack.isNotEmpty()

    init {
        // Clear an old experiment flag: VLC's adaptive HLS path crashes on YouTube manifests.
        runCatching {
            service
            MediaServiceData.instance().setFormatEnabled(MediaServiceData.FORMATS_EXTENDED_HLS, false)
        }
        selectTab(YouTubeSettings.lastTab(context))
        YouTubeMpdServer.attach(context.cacheDir)
        // Keep the caption keep-list in step with Playback > Subtitles. Reading the whole
        // settings flow is cheap here and avoids a DataStore read for every video lookup.
        viewModelScope.launch {
            runCatching {
                playerSettingsDataStore.playerSettings.collect { settings ->
                    val subtitle = settings.subtitleStyle
                    subtitleLanguages = YouTubeCaptionTracks.preferredLanguages(
                        preferred = subtitle.preferredLanguage,
                        secondary = subtitle.secondaryPreferredLanguage
                    )
                    captionKeepLanguages.value = YouTubeCaptionTracks.keepLanguages(
                        preferred = subtitle.preferredLanguage,
                        secondary = subtitle.secondaryPreferredLanguage
                    )
                }
            }
        }
    }

    // ---- feeds ----

    /** The account the feeds are for, once it's known. */
    private var feedAccount: Int? = null
    private var accountKnown = false

    /** Says which account is in use now (null: signed out). The feeds load again when it isn't the one they are for. */
    fun useAccount(id: Int?) {
        val changed = accountKnown && id != feedAccount
        accountKnown = true
        feedAccount = id
        // The page can open before the account is known; once it turns out you're signed in, load your feed.
        if (changed || (id != null && !_state.value.signedIn)) selectTab(_state.value.tab)
    }

    /** The line picked in the Subscriptions channel list, kept while a video or another page is open. */
    var subscriptionsPick: String? = null

    fun selectTab(tab: YtTab) {
        _error.value = null
        subscriptionsPick = null
        _unsubscribed.value = emptySet()
        YouTubeContentRegion.apply(context)
        backStack.clear()
        filtersOn = tab != YtTab.HISTORY && tab != YtTab.SHORTS
        channelBlockOn = true
        YouTubeSettings.setLastTab(context, tab)
        _state.update { YtUiState(tab = tab, signedIn = it.signedIn, loading = true) }
        val rowsSource: (() -> io.reactivex.Observable<List<MediaGroup>>)? = when (tab) {
            YtTab.HOME -> { { content.homeObserve } }
            YtTab.LIVE -> { { content.liveObserve } }
            YtTab.MUSIC -> { { content.musicObserve } }
            YtTab.GAMING -> { { content.gamingObserve } }
            YtTab.NEWS -> { { content.newsObserve } }
            YtTab.SPORTS -> { { content.sportsObserve } }
            else -> null
        }
        if (rowsSource != null) {
            loadRows(tab.title, rowsSource)
            return
        }
        load(tab.title) {
            val signed = runCatching { service.signInService.isSigned }.getOrDefault(false)
            _state.update { it.copy(signedIn = signed) }
            if (tab.needsSignIn && !signed) return@load Feed.Nothing
            withRetry {
            when (tab) {
                YtTab.HOME -> rows(content.homeObserve.blockingFirst())
                YtTab.LIVE -> rows(content.liveObserve.blockingFirst())
                YtTab.MUSIC -> rows(content.musicObserve.blockingFirst())
                YtTab.GAMING -> rows(content.gamingObserve.blockingFirst())
                YtTab.NEWS -> rows(content.newsObserve.blockingFirst())
                YtTab.SPORTS -> rows(content.sportsObserve.blockingFirst())
                YtTab.SUBSCRIPTIONS -> subscriptionsFeed()
                YtTab.SHORTS -> grid(content.shortsObserve.blockingFirst())
                YtTab.HISTORY -> grid(content.historyObserve.blockingFirst())
                YtTab.PLAYLISTS -> grid(content.playlistsObserve.blockingFirst())
            }
            }
        }
    }

    /**
     * Reloads the current feed when it is older than [maxAgeMs]. Used when the app comes back to
     * NuTube: YouTube's recommendations change over time, but a long-lived process would otherwise
     * keep the rows it loaded days ago. Channel, playlist and search pages are left alone.
     */
    fun refreshIfStale(maxAgeMs: Long = FEED_MAX_AGE_MS) {
        val current = _state.value
        if (current.subTitle != null || backStack.isNotEmpty() || current.loading) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastFeedLoadedAt > 0L && now - lastFeedLoadedAt < maxAgeMs) return
        selectTab(current.tab)
    }

    fun search(query: String) {
        if (query.isBlank()) return
        pushPage()
        filtersOn = true
        channelBlockOn = true
        val search = YtSearch(query.trim())
        _state.update {
            it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false,
                subTitle = text(R.string.nutube_results_for, search.query), search = search)
        }
        runSearch(search)
    }

    /** Picks a filter chip over the search results. Stays on the same page, so Back still leaves the search. */
    fun setSearchFilter(filter: YtSearchFilter) {
        val current = _state.value.search ?: return
        if (current.filter == filter) return
        val search = current.copy(filter = filter)
        _state.update {
            it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false, search = search)
        }
        runSearch(search)
    }

    private var searchChannelJob: Job? = null

    /**
     * Search laid out like YouTube's app: All is YouTube's own answer in its own order, with at most one channel card
     * on top (only when the search is that channel's name); the other chips ask YouTube for just that kind of result.
     */
    private fun runSearch(search: YtSearch) {
        searchChannelJob?.cancel()
        val query = search.query
        // Labels are only for the log (and must never read "Home", which would reorder the rows like the Home tab).
        val label = "search: $query"
        when (search.filter) {
            YtSearchFilter.ALL -> {
                loadRows(label) { content.getSearchObserve(query) }
                searchChannelJob = viewModelScope.launch { addTopChannel(search) }
            }
            YtSearchFilter.VIDEOS -> load(label) { searchGrid(content.getSearchObserve(query, SearchOptions.TYPE_VIDEO).blockingFirst()) }
            YtSearchFilter.CHANNELS -> load(label) { searchGrid(content.getSearchObserve(query, SearchOptions.TYPE_CHANNEL).blockingFirst()) }
            YtSearchFilter.LIVE -> load(label) { searchGrid(content.getSearchObserve(query, SearchOptions.FEATURE_LIVE).blockingFirst()) }
            YtSearchFilter.SHORTS -> load(label) { searchGrid(NuTubeSearch.shorts(query), shorts = true) }
        }
    }

    /** A filtered search comes back as one long section (sometimes a few); shown as a grid that keeps loading. */
    private fun searchGrid(groups: List<MediaGroup>?, shorts: Boolean = false): Feed {
        val group = groups.orEmpty().firstOrNull { !it.mediaItems.isNullOrEmpty() } ?: return Feed.Nothing
        return Feed.Grid(group, forceShorts = shorts)
    }

    /**
     * YouTube's app shows a channel card above the results only when you searched for that channel. Ask for the top
     * channel on the side (the results don't wait for it) and put it first only when its name or handle is what was typed.
     */
    private suspend fun addTopChannel(search: YtSearch) {
        val channel = withContext(Dispatchers.IO) {
            runCatching {
                content.getSearchObserve(search.query, SearchOptions.TYPE_CHANNEL).blockingFirst()
                    .asSequence().flatMap { it.mediaItems.orEmpty().asSequence() }
                    .filterNotNull().firstOrNull { it.type == MediaItem.TYPE_CHANNEL }
            }.getOrNull()
        } ?: return
        if (!channelMatches(search.query, channel)) return
        val card = toItem(channel) ?: return
        // Wait for the results, so the card isn't wiped by their first batch.
        val shown = _state.first { it.search != search || !it.loading }
        if (shown.search != search || shown.rows.isEmpty()) return
        _state.update { s ->
            if (s.search != search || s.rows.any { r -> r.title.isEmpty() && r.items.singleOrNull()?.kind == YtKind.CHANNEL }) s
            else {
                val key = card.uniqueKey()
                val rest = s.rows.map { r -> r.copy(items = r.items.filter { it.uniqueKey() != key }) }.filter { it.items.isNotEmpty() }
                s.copy(rows = listOf(YtRow("", listOf(card), null, false)) + rest)
            }
        }
    }

    private fun channelMatches(query: String, channel: MediaItem): Boolean {
        fun norm(text: String?) = text.orEmpty().lowercase().filter { it.isLetterOrDigit() }
        val q = norm(query)
        if (q.isEmpty()) return false
        val name = norm(channel.title)
        if (name == q) return true
        // A name that's mostly what was typed: "linus tech" finds Linus Tech Tips, "news" doesn't pick News Nation Now.
        if (q.length >= 4 && name.startsWith(q) && q.length * 10 >= name.length * 6) return true
        // The @handle, which YouTube puts in the channel's second line.
        val handles = Regex("@([\\w.\\-]+)").findAll(channel.secondTitle?.toString().orEmpty()).map { norm(it.groupValues[1]) }
        return handles.any { it == q }
    }

    /** Opens a channel or playlist on top of the current page. */
    fun open(item: YtItem) {
        _error.value = null
        // A channel card with nothing behind it would make the engine return null ("fromNullable
        // result is null"), so say it plainly instead of trying to open it.
        if (item.kind == YtKind.CHANNEL && item.source.reloadPageKey == null && item.channelId == null) {
            _error.value = text(R.string.nutube_error_channel)
            return
        }
        // Cards from the feeds often carry only a playlist id, with no continuation key.
        // Open those by id instead.
        if (item.kind == YtKind.PLAYLIST && item.source.reloadPageKey == null) {
            val playlistId = item.source.playlistId
            if (playlistId.isNullOrBlank()) {
                _error.value = text(R.string.nutube_error_playlist)
                return
            }
            pushPage()
            filtersOn = true
            channelBlockOn = true
            _state.update {
                it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false,
                    subTitle = item.title)
            }
            load(item.title) {
                val byId = runCatching { content.getPlaylist(playlistId) }.getOrNull()
                if (byId != null) {
                    grid(byId)
                } else {
                    // Home cards sometimes only have a reload/page key behind them, not a
                    // playable playlist id. Failing over to that page beats a dead error.
                    grid(content.getGroupObserve(item.source).blockingFirst())
                }
            }
            return
        }
        pushPage()
        filtersOn = true
        channelBlockOn = item.kind != YtKind.CHANNEL
        _state.update {
            it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false,
                subTitle = item.title)
        }
        load(item.title) {
            when (item.kind) {
                // A channel from the Subscriptions list opens its uploads by its reload key; any other by its id.
                YtKind.CHANNEL ->
                    if (item.source.channelId == null && item.source.reloadPageKey != null) grid(content.getGroupObserve(item.source).blockingFirst())
                    else rows(content.getChannelObserve(item.source).blockingFirst())
                else -> grid(content.getGroupObserve(item.source).blockingFirst())
            }
        }
    }

    /** Opens a channel by its id, on top of the current page. Used from the player's YouTube panel. */
    fun openChannel(channelId: String, name: String) {
        pushPage()
        filtersOn = true
        channelBlockOn = false
        _state.update {
            it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false, subTitle = name)
        }
        loadRows(name) { content.getChannelObserve(channelId) }
    }

    /** Opens a pinned playlist straight from its id. */
    fun openPlaylistById(playlistId: String, title: String) {
        _error.value = null
        pushPage()
        filtersOn = true
        channelBlockOn = true
        _state.update {
            it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false, subTitle = title)
        }
        load(title) { grid(content.getPlaylist(playlistId)) }
    }

    private fun pushPage() {
        // A page that's still loading has nothing to come back to.
        if (!_state.value.loading) backStack.addLast(Page(_state.value, currentGroup, filtersOn, channelBlockOn, pageLoad))
        // A channel or playlist opened from the results isn't a search page itself, nor the Subscriptions page.
        _state.update { it.copy(search = null, subs = null) }
    }

    /** Takes the top page off. Returns false when there's nothing to go back to. */
    fun back(): Boolean {
        _error.value = null
        val page = backStack.removeLastOrNull()
        if (page == null) {
            if (_state.value.subTitle == null) return false
            // Opened before the tab's feed had loaded, so there was no page to keep: load that feed now.
            selectTab(_state.value.tab)
            return true
        }
        loadJob?.cancel()
        pageGeneration++
        currentGroup = page.group
        gridShorts = page.state.search?.filter == YtSearchFilter.SHORTS
        filtersOn = page.filtersOn
        channelBlockOn = page.channelBlockOn
        pageLoad = page.load
        _state.value = page.state.copy(loading = false, loadingMore = false)
        return true
    }

    /** Loads the page being shown again: a channel, playlist or search stays on that page. */
    fun retry() {
        val current = _state.value
        val again = pageLoad
        if (current.subTitle == null || again == null) {
            selectTab(current.tab)
            return
        }
        _error.value = null
        _state.update { it.copy(loading = true, error = null) }
        current.search?.let(::runSearch) ?: loadPage(again)
    }

    private val rowsLoading: MutableSet<MediaGroup> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Loads the next page of row [index], when you're getting near its end. */
    fun loadMoreRow(index: Int) {
        val row = _state.value.rows.getOrNull(index) ?: return
        val group = row.group ?: return
        if (!row.canLoadMore || !rowsLoading.add(group)) return
        val generation = pageGeneration
        _state.update { s -> s.copy(rows = s.rows.map { if (it.group === group) it.copy(moreFailed = false) else it }) }
        viewModelScope.launch {
            try {
            val page = withContext(Dispatchers.IO) {
                nextShownPage(group, ::toItems) { generation == pageGeneration }
            }
            if (generation != pageGeneration) return@launch
            val next = page.group
            val more = page.items
            _state.update { s ->
                s.copy(rows = s.rows.map { r ->
                    if (r.group === group) r.copy(
                        items = (r.items + more).distinctBy { item -> item.uniqueKey() },
                        group = next,
                        canLoadMore = page.canLoadMore,
                        moreFailed = page.failed
                    ) else r
                })
            }
            fetchDeArrow()
            } finally {
                rowsLoading.remove(group)
            }
        }
    }

    /** The videos of the channel highlighted in the Channels list, shown beside it. */
    data class ChannelPreview(
        val key: String = "",
        val title: String = "",
        val items: List<YtItem> = emptyList(),
        val loading: Boolean = false,
        val canLoadMore: Boolean = false,
        val moreFailed: Boolean = false,
        internal val group: MediaGroup? = null
    )

    private val _preview = MutableStateFlow(ChannelPreview())
    val preview: StateFlow<ChannelPreview> = _preview.asStateFlow()
    private val previews = java.util.concurrent.ConcurrentHashMap<String, ChannelPreview>()
    private var previewJob: Job? = null

    /** Shows [channel]'s videos beside the list. Waits a moment, so scrolling past channels doesn't ask for each one. */
    fun previewChannel(channel: YtItem) {
        previewJob?.cancel()
        val key = channel.previewKey()
        previews[key]?.let { _preview.value = it; return }
        _preview.value = ChannelPreview(key = key, title = channel.title, loading = true)
        previewJob = viewModelScope.launch {
            delay(350)
            val group = withContext(Dispatchers.IO) {
                runCatching { content.getGroupObserve(channel.source).blockingFirst() }.getOrNull()
            }
            val result = ChannelPreview(
                key = key,
                title = channel.title,
                items = group?.let(::toItems).orEmpty(),
                canLoadMore = group?.nextPageKey != null,
                group = group
            )
            if (group != null) previews[key] = result
            _preview.value = result
            fetchDeArrow()
        }
    }

    fun previewMore() {
        val cur = _preview.value
        val group = cur.group ?: return
        if (cur.loading || !cur.canLoadMore) return
        _preview.value = cur.copy(loading = true, moreFailed = false)
        viewModelScope.launch {
            val page = withContext(Dispatchers.IO) {
                nextShownPage(group, ::toItems) { _preview.value.key == cur.key }
            }
            val more = page.items
            val merged = cur.copy(
                items = (cur.items + more).distinctBy { item -> item.uniqueKey() },
                loading = false,
                canLoadMore = page.canLoadMore,
                moreFailed = page.failed,
                group = page.group
            )
            previews[cur.key] = merged
            if (_preview.value.key == cur.key && _preview.value.group === group) _preview.value = merged
            fetchDeArrow()
        }
    }

    fun loadMore() {
        val group = currentGroup ?: return
        val s = _state.value
        if (s.loading || s.loadingMore || !s.canLoadMore) return
        val generation = pageGeneration
        val shorts = gridShorts
        _state.update { it.copy(loadingMore = true, moreFailed = false) }
        viewModelScope.launch {
            val page = withContext(Dispatchers.IO) {
                nextShownPage(group, { toItems(it, shorts) }) { generation == pageGeneration && currentGroup === group }
            }
            if (generation != pageGeneration || currentGroup !== group) return@launch
            val more = page.items
            currentGroup = page.group
            _state.update {
                it.copy(
                    grid = (it.grid + more).distinctBy { item -> item.uniqueKey() },
                    loadingMore = false,
                    canLoadMore = page.canLoadMore,
                    moreFailed = page.failed
                )
            }
            fetchDeArrow()
        }
    }

    /** The next page after [from] that has something left once your filters are applied. */
    private fun nextShownPage(from: MediaGroup, shown: (MediaGroup) -> List<YtItem>, wanted: () -> Boolean) =
        loadShownPage(
            from = from,
            fetch = { content.continueGroupObserve(it).blockingFirst() },
            shown = shown,
            hasItems = { !it.mediaItems.isNullOrEmpty() },
            hasNext = { it.nextPageKey != null },
            wanted = wanted
        )

    /**
     * Runs a feed request, trying again if YouTube answers with nothing or an error. Right after a
     * clean install the first answers can be empty until the engine has set up its session, so the
     * first retry also asks it to refresh that.
     */
    private fun toRows(groups: List<MediaGroup>?): List<YtRow> =
        groups.orEmpty().map { YtRow(it.title.orEmpty(), toItems(it), it, it.nextPageKey != null) }.filter { it.items.isNotEmpty() }

    /** Home follows SmartTube's useful order; unknown rows keep their place after the known ones. */
    private fun orderedHomeRows(rows: List<YtRow>): List<YtRow> {
        val priority = listOf("recommended", "recently uploaded", "continue watching", "trending", "live", "music")
        return rows.sortedBy { row ->
            val title = row.title.lowercase()
            priority.indexOfFirst { title.contains(it) }.let { if (it < 0) priority.size else it }
        }
    }

    /**
     * Loads a page made of rows. YouTube sends it in batches of rows, and SmartTube keeps taking batches until
     * there are none left; so the first batch shows straight away, and the rest are added underneath as they come.
     */
    private fun loadRows(label: String, source: () -> io.reactivex.Observable<List<MediaGroup>>) {
        refreshHidden()
        loadPage {
            val result = runInterruptible(Dispatchers.IO) {
                runCatching {
                    val signed = runCatching { service.signInService.isSigned }.getOrDefault(false)
                    _state.update { it.copy(signedIn = signed) }
                    val tab = _state.value.tab
                    if (_state.value.subTitle == null && tab.needsSignIn && !signed) return@runCatching
                    var got = false
                    var lastError: Throwable? = null
                    for (attempt in 0 until 3) {
                        try {
                            ensureActive()
                            source().blockingForEach { groups ->
                                ensureActive()
                                val incoming = toRows(groups)
                                ensureActive()
                                if (incoming.isEmpty()) return@blockingForEach
                                val batch = if (label == YtTab.HOME.title) orderedHomeRows(incoming) else incoming
                                val firstEver = !got
                                got = true
                                _state.update { s ->
                                    val rows = if (firstEver) batch else s.rows + batch
                                    s.copy(
                                        loading = false,
                                        grid = emptyList(),
                                        canLoadMore = false,
                                        rows = if (label == YtTab.HOME.title) orderedHomeRows(rows) else rows
                                    )
                                }
                                if (firstEver) {
                                    // The first lookup after the app starts is slow, so do it while you're still choosing.
                                    batch.firstOrNull()?.items?.firstOrNull { it.kind == YtKind.VIDEO }?.let { lookup(it) }
                                }
                            }
                            lastError = null
                            break
                        } catch (e: Throwable) {
                            ensureActive()
                            lastError = e
                            if (got) break // what's already shown stays
                            if (attempt == 0) runCatching { service.refreshCacheIfNeeded() }
                            if (attempt < 2) Thread.sleep(1500L * (attempt + 1))
                        }
                    }
                    lastError?.let { if (!got) throw it }
                }
            }
            if (result.isSuccess) lastFeedLoadedAt = android.os.SystemClock.elapsedRealtime()
            result.onFailure { e ->
                Log.e(TAG, "couldn't load $label", e)
                _state.update {
                    if (e is NoSuchElementException) it.copy(loading = false)
                    else it.copy(loading = false, error = text(R.string.nutube_load_failed))
                }
            }
            _state.update { it.copy(loading = false) }
            fetchDeArrow()
        }
    }

    private fun <T> withRetry(block: () -> T): T {
        var last: Throwable? = null
        for (attempt in 0 until 3) {
            try {
                return block()
            } catch (e: Throwable) {
                if (e is InterruptedException || Thread.currentThread().isInterrupted) throw e
                last = e
                if (attempt == 0) runCatching { service.refreshCacheIfNeeded() }
                if (attempt < 2) Thread.sleep(1500L * (attempt + 1))
            }
        }
        throw last ?: IllegalStateException("No answer from NuTube")
    }

    private sealed interface Feed {
        data object Nothing : Feed
        class Rows(val rows: List<YtRow>) : Feed
        class Grid(val group: MediaGroup, val subs: YtSubsPage? = null, val forceShorts: Boolean = false) : Feed
    }

    private fun rows(groups: List<MediaGroup>?): Feed =
        Feed.Rows(groups.orEmpty().map { YtRow(it.title.orEmpty(), toItems(it), it, it.nextPageKey != null) }.filter { it.items.isNotEmpty() })

    private fun grid(group: MediaGroup?): Feed = if (group == null) Feed.Nothing else Feed.Grid(group)

    /**
     * Subscriptions, laid out like YouTube's: the newest-first list from the engine, plus the "Most relevant" row,
     * your channels' Shorts and the channel list, which the engine leaves out ([SubscriptionsPage] reads them from
     * the same YouTube page). If that read fails, the channel list and Shorts come from the engine instead and
     * there's no "Most relevant" row.
     */
    private fun subscriptionsFeed(): Feed {
        val latest = content.subscriptionsObserve.blockingFirst()
        val page = runCatching { SubscriptionsPage.load() }
            .onFailure { Log.w(TAG, "subscriptions page read failed", it) }
            .getOrNull()
        fun channel(c: SubscriptionsPage.Channel): YtItem? =
            toItem(c.item)?.copy(channelId = c.channelId, hasNew = c.item.hasNewContent())
        // The page only lists the first handful of channels (YouTube sends the rest a batch at a time), so the full
        // A–Z list comes from the engine's channel list, as the old Channels tab did. Channels the page has keep its
        // version (it carries the new-video dot); the page's list is only used on its own if the engine's fails.
        val allChannels = runCatching { content.subscribedChannelsByNameObserve.blockingFirst() }
            .onFailure { Log.w(TAG, "subscribed channels read failed", it) }
            .getOrNull()?.mediaItems.orEmpty()
            .mapNotNull { i -> toItem(i)?.copy(hasNew = i.hasNewContent()) }
        val subs = if (page != null) {
            YtSubsPage(
                relevantTitle = page.relevantTitle?.takeIf { it.isNotBlank() },
                relevant = itemsOf(page.relevant),
                shorts = itemsOf(page.shorts, true),
                topChannels = page.topChannels.mapNotNull(::channel).distinctBy { it.channelId },
                channels = mergeSubscribedChannels(allChannels, page.allChannels.mapNotNull(::channel))
            )
        } else {
            val shorts = runCatching { content.shortsObserve.blockingFirst() }.getOrNull()
            YtSubsPage(
                shorts = shorts?.let { toItems(it, forceShorts = true) }.orEmpty().take(30),
                channels = mergeSubscribedChannels(allChannels, emptyList()).distinctBy { it.uniqueKey() }
            )
        }
        if (latest == null) {
            _state.update { it.copy(subs = subs) }
            return Feed.Nothing
        }
        return Feed.Grid(latest, subs)
    }

    private fun load(label: String, fetch: () -> Feed) {
        refreshHidden()
        loadPage {
            val result = runInterruptible(Dispatchers.IO) { runCatching { fetch() } }
            result.fold(
                onSuccess = { feed ->
                    lastFeedLoadedAt = android.os.SystemClock.elapsedRealtime()
                    when (feed) {
                        Feed.Nothing -> _state.update { it.copy(loading = false) }
                        is Feed.Rows -> {
                            _state.update { it.copy(loading = false, rows = feed.rows, grid = emptyList(), canLoadMore = false) }
                            // The first lookup after the app starts is slow (YouTube's player scripts
                            // load then), so do it now, while you're still choosing.
                            feed.rows.firstOrNull()?.items?.firstOrNull { it.kind == YtKind.VIDEO }?.let { lookup(it) }
                        }
                        is Feed.Grid -> {
                            currentGroup = feed.group
                            gridShorts = feed.forceShorts
                            _state.update {
                                it.copy(
                                    loading = false,
                                    rows = emptyList(),
                                    grid = toItems(feed.group, feed.forceShorts),
                                    canLoadMore = feed.group.nextPageKey != null,
                                    subs = feed.subs
                                )
                            }
                        }
                    }
                    fetchDeArrow()
                },
                onFailure = { e ->
                    Log.e(TAG, "couldn't load $label", e)
                    _state.update {
                        // "Nothing came back" is an empty page, not a broken connection.
                        if (e is NoSuchElementException) it.copy(loading = false)
                        else it.copy(loading = false, error = text(R.string.nutube_load_failed))
                    }
                }
            )
        }
    }

    // ---- DeArrow: community titles and thumbnails ----

    private val deArrow = java.util.concurrent.ConcurrentHashMap<String, Pair<String?, String?>>()
    private val deArrowAsked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** [item] with its DeArrow title and thumbnail, if they've been looked up and you've left them on. */
    private fun deArrowCached(item: YtItem): YtItem {
        val id = item.videoId ?: return item
        val (title, thumb) = deArrow[id] ?: return item
        return item.copy(
            title = title?.takeIf { it.isNotBlank() && YouTubeSettings.deArrowTitles(context) } ?: item.title,
            thumbnail = thumb?.takeIf { it.isNotBlank() && YouTubeSettings.deArrowThumbnails(context) } ?: item.thumbnail
        )
    }

    /** Looks up DeArrow data for what's on screen, and swaps it in as each answer arrives. */
    private val DEARROW_BATCH = 20

    private fun fetchDeArrow() {
        if (!YouTubeSettings.deArrowTitles(context) && !YouTubeSettings.deArrowThumbnails(context)) return
        val s = _state.value
        val ids = (s.rows.flatMap { it.items } + s.subs?.relevant.orEmpty() + s.grid).mapNotNull { it.videoId }.filter { deArrowAsked.add(it) }.take(60)
        if (ids.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                // Answers come one video at a time. Redrawing the whole page for each one made the rows
                // stutter right after more cards loaded, so they're applied in batches.
                val pending = mutableSetOf<String>()
                fun flush() {
                    if (pending.isEmpty()) return
                    val done = pending.toSet()
                    pending.clear()
                    _state.update { st ->
                        st.copy(
                            rows = st.rows.map { r ->
                                if (r.items.none { it.videoId in done }) r
                                else r.copy(items = r.items.map { if (it.videoId in done) deArrowCached(it) else it })
                            },
                            grid = if (st.grid.none { it.videoId in done }) st.grid
                                else st.grid.map { if (it.videoId in done) deArrowCached(it) else it },
                            subs = st.subs?.let { sp ->
                                if (sp.relevant.none { it.videoId in done }) sp
                                else sp.copy(relevant = sp.relevant.map { if (it.videoId in done) deArrowCached(it) else it })
                            }
                        )
                    }
                }
                try {
                    service.mediaItemService.getDeArrowDataObserve(ids).blockingForEach { d ->
                        val id = d.videoId ?: return@blockingForEach
                        deArrow[id] = d.title to d.thumbnailUrl
                        pending += id
                        if (pending.size >= DEARROW_BATCH) flush()
                    }
                } finally {
                    flush()
                }
            }.onFailure { Log.w(TAG, "DeArrow lookup failed", it) }
        }
    }

    private fun refreshHidden() {
        hiddenWords = YouTubeSettings.hiddenKeywords(context)
        hiddenVideoIds = YouTubeSettings.hiddenVideos(context).toSet()
        val channels = YouTubeSettings.hiddenChannels(context)
        hiddenChannelIds = channels.map { it.first }.toSet()
        hiddenChannelNames = channels.map { youtubeChannelKey(it.second) }.filter { it.isNotEmpty() }.toSet()
    }

    // ---- card menu ----

    /** Opens the long-press menu for [item] and starts looking up its channel and playlist state. */
    fun openMenu(item: YtItem) {
        val playlistId = item.source.playlistId
        val pinned = item.kind == YtKind.PLAYLIST && playlistId != null &&
            YouTubeSettings.pinnedPlaylists(context).any { it.first == playlistId }
        _menu.value = YtItemMenu(item = item, signedIn = _state.value.signedIn, pinned = pinned)
        // A channel card has no video id; ask the engine for its subscription state directly.
        if (item.kind == YtKind.CHANNEL) {
            val channelId = item.channelId ?: return
            viewModelScope.launch {
                val meta = withContext(Dispatchers.IO) {
                    runCatching { service.mediaItemService.getMetadata(item.source) }.getOrNull()
                }
                _menu.update { menu ->
                    if (menu?.item?.channelId == channelId) menu.copy(subscribed = meta?.isSubscribed) else menu
                }
            }
            return
        }
        val videoId = item.videoId ?: return
        if (item.kind != YtKind.VIDEO) return

        // Home and search cards usually carry the author name but not the channel ID. The
        // metadata call fills it in so Open channel / Subscribe / Block can appear.
        if (item.channelId == null) _menu.update { it?.copy(loadingChannel = true) }
        viewModelScope.launch {
            val meta = withContext(Dispatchers.IO) {
                runCatching { service.mediaItemService.getMetadata(videoId) }.getOrNull()
            }
            Log.i(TAG, "menu video=$videoId channel=${meta?.channelId} subscribed=${meta?.isSubscribed}")
            _menu.update { menu ->
                if (menu?.item?.videoId != videoId) {
                    menu
                } else {
                    menu.copy(
                        item = if (menu.item.channelId == null && !meta?.channelId.isNullOrBlank()) {
                            menu.item.copy(channelId = meta?.channelId)
                        } else {
                            menu.item
                        },
                        subscribed = meta?.isSubscribed ?: menu.subscribed,
                        loadingChannel = false
                    )
                }
            }
        }

        if (!_state.value.signedIn) return
        loadMenuPlaylists(videoId)
    }

    private fun loadMenuPlaylists(videoId: String) {
        if (!_state.value.signedIn) return
        _menu.update { it?.copy(loadingPlaylists = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { service.mediaItemService.getPlaylistsInfoObserve(videoId).blockingFirst() }
            }
            _menu.update { menu ->
                if (menu?.item?.videoId != videoId) {
                    menu
                } else {
                    menu.copy(
                        loadingPlaylists = false,
                        playlists = result.getOrNull().orEmpty()
                            .withoutDuplicatePlaylists()
                            .map {
                                YtPlaylistRow(it.playlistId.orEmpty(), it.title.orEmpty(), it.isSelected)
                            },
                        message = if (result.isFailure) text(R.string.nutube_playlists_failed) else null
                    )
                }
            }
        }
    }

    /** Creates a playlist named [name] and puts the open card's video in it. */
    fun menuCreatePlaylist(name: String) {
        val menu = _menu.value ?: return
        val videoId = menu.item.videoId ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        _menu.update { it?.copy(busy = true) }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    service.mediaItemService.createPlaylistObserve(trimmed, videoId)
                        .ignoreElements().blockingAwait()
                }.isSuccess
            }
            _menu.update { current ->
                if (current?.item?.videoId != videoId) {
                    current
                } else {
                    current.copy(
                        busy = false,
                        message = if (ok) text(R.string.nutube_saved_to, trimmed) else text(R.string.nutube_playlist_create_failed)
                    )
                }
            }
            if (ok) loadMenuPlaylists(videoId)
        }
    }

    /** Deletes a playlist card from your YouTube account. */
    fun menuDeletePlaylist() {
        val menu = _menu.value ?: return
        if (menu.item.kind != YtKind.PLAYLIST) return
        val playlistId = menu.item.source.playlistId
        if (playlistId.isNullOrBlank()) {
            _menu.update { it?.copy(message = text(R.string.nutube_playlist_no_delete)) }
            return
        }
        if (!_state.value.signedIn) {
            _menu.update { it?.copy(message = text(R.string.nutube_sign_in_first)) }
            return
        }
        _menu.update { it?.copy(busy = true, message = null) }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    service.mediaItemService.removePlaylistObserve(playlistId)
                        .ignoreElements().blockingAwait()
                }.isSuccess
            }
            if (ok) {
                YouTubeSettings.unpinPlaylist(context, playlistId)
                _menu.value = null
                // Reload the feed so the deleted card disappears.
                selectTab(_state.value.tab)
            } else {
                _menu.update { it?.copy(busy = false, message = text(R.string.nutube_playlist_delete_failed)) }
            }
        }
    }

    fun closeMenu() {
        _menu.value = null
    }

    /**
     * Subscribe to, or leave, [channelId] from the Subscriptions page's channel heading. [done] gets whether it
     * worked, on the main thread.
     */
    fun setSubscribed(channelId: String, subscribe: Boolean, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val call = if (subscribe) service.mediaItemService.subscribeObserve(channelId)
                        else service.mediaItemService.unsubscribeObserve(channelId)
                    call.ignoreElements().blockingAwait()
                }.isSuccess
            }
            if (ok) markSubscribed(channelId, subscribe)
            done(ok)
        }
    }

    private fun markSubscribed(channelId: String, subscribed: Boolean) =
        _unsubscribed.update { if (subscribed) it - channelId else it + channelId }

    /** Subscribe to, or leave, the channel of the card whose menu is open. */
    fun menuToggleSubscribe() {
        val menu = _menu.value ?: return
        val channelId = menu.item.channelId ?: return
        val wasSubscribed = menu.subscribed ?: return
        _menu.update { it?.copy(busy = true) }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val call = if (wasSubscribed) {
                        service.mediaItemService.unsubscribeObserve(channelId)
                    } else {
                        service.mediaItemService.subscribeObserve(channelId)
                    }
                    call.ignoreElements().blockingAwait()
                }.isSuccess
            }
            if (ok) markSubscribed(channelId, !wasSubscribed)
            _menu.update { current ->
                if (current?.item?.channelId != channelId) {
                    current
                } else {
                    current.copy(
                        busy = false,
                        subscribed = if (ok) !wasSubscribed else current.subscribed,
                        message = if (ok) {
                            if (wasSubscribed) text(R.string.nutube_unsubscribed) else text(R.string.nutube_subscribed)
                        } else {
                            text(R.string.nutube_try_again)
                        }
                    )
                }
            }
        }
    }

    /** Adds the open card's video to a playlist, or takes it out again. */
    fun menuTogglePlaylist(row: YtPlaylistRow) {
        val menu = _menu.value ?: return
        val videoId = menu.item.videoId ?: return
        _menu.update { it?.copy(busy = true) }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val call = if (row.contains) {
                        service.mediaItemService.removeFromPlaylistObserve(row.id, videoId)
                    } else {
                        service.mediaItemService.addToPlaylistObserve(row.id, videoId)
                    }
                    call.ignoreElements().blockingAwait()
                }.isSuccess
            }
            _menu.update { current ->
                if (current?.item?.videoId != videoId) {
                    current
                } else {
                    current.copy(
                        busy = false,
                        playlists = if (ok) {
                            current.playlists?.map {
                                if (it.id == row.id) it.copy(contains = !row.contains) else it
                            }
                        } else {
                            current.playlists
                        },
                        message = if (ok) {
                            if (row.contains) text(R.string.nutube_removed_from, row.title) else text(R.string.nutube_saved_to, row.title)
                        } else {
                            text(R.string.nutube_try_again)
                        }
                    )
                }
            }
        }
    }

    /** Pins a playlist card to the row at the top of the YouTube page, or takes it off. */
    fun menuTogglePinned() {
        val menu = _menu.value ?: return
        if (menu.item.kind != YtKind.PLAYLIST) return
        val playlistId = menu.item.source.playlistId ?: return
        if (menu.pinned) {
            YouTubeSettings.unpinPlaylist(context, playlistId)
        } else {
            YouTubeSettings.pinPlaylist(context, playlistId, menu.item.title)
        }
        _menu.update { current ->
            current?.copy(
                pinned = !menu.pinned,
                message = if (menu.pinned) text(R.string.nutube_unpinned) else text(R.string.nutube_pinned)
            )
        }
    }

    /** Hides the open card's channel everywhere on the YouTube page. */
    fun menuBlockChannel() {
        val item = _menu.value?.item ?: return
        val channelId = item.channelId ?: return
        val name = item.author?.takeIf { it.isNotBlank() } ?: item.title
        YouTubeSettings.hideChannel(context, channelId, name)
        refreshHidden()
        closeMenu()
        // Take the channel's cards off what's on screen right away. Home and search cards usually have no channel id, so
        // those go by the channel's name.
        val ids = setOf(channelId)
        val names = setOf(youtubeChannelKey(item.author)) - ""
        fun List<YtItem>.kept() = filterNot {
            fromHiddenChannel(it.channelId, it.author, ids, names) || (it.videoId != null && it.videoId == item.videoId)
        }
        _state.update { st ->
            st.copy(
                rows = st.rows
                    .map { row -> row.copy(items = row.items.kept()) }
                    .filter { it.items.isNotEmpty() },
                grid = st.grid.kept(),
                subs = st.subs?.let { it.copy(relevant = it.relevant.kept(), shorts = it.shorts.kept()) }
            )
        }
    }

    /** The open card's "Not interested". */
    fun menuNotInterested() {
        val item = _menu.value?.item ?: return
        closeMenu()
        item.videoId?.let { notInterested(it, item) }
    }

    /**
     * Not interested in [videoId]: YouTube is told when it gave a way to (its own feeds do; search, live and
     * channel pages mostly don't), and the video stays off NuTube's pages here either way.
     */
    fun notInterested(videoId: String, item: YtItem? = null) {
        YouTubeSettings.hideVideo(context, videoId)
        refreshHidden()
        val st = _state.value
        val token = sequenceOf(listOfNotNull(item), st.rows.flatMap { it.items }, st.grid, st.subs?.relevant.orEmpty(), st.subs?.shorts.orEmpty(), queue)
            .flatten().filter { it.videoId == videoId }
            .firstNotNullOfOrNull { it.source.feedbackToken?.takeIf { t -> t.isNotBlank() } }
        dropCards { it.videoId == videoId }
        queue = queue.filterNot { it.videoId == videoId }
        if (token != null) viewModelScope.launch(Dispatchers.IO) {
            runCatching { service.mediaItemService.markAsNotInterestedObserve(token).ignoreElements().blockingAwait() }
                .onFailure { Log.w(TAG, "couldn't tell YouTube about a video", it) }
        }
    }

    /** A live stream ended while it was watched: its LIVE card goes. */
    fun liveEnded(videoId: String) = dropCards { it.videoId == videoId && it.isLive }

    private fun dropCards(gone: (YtItem) -> Boolean) = _state.update { st ->
        st.copy(
            rows = st.rows.map { row -> if (row.items.any(gone)) row.copy(items = row.items.filterNot(gone)) else row }
                .filter { it.items.isNotEmpty() },
            grid = st.grid.filterNot(gone),
            subs = st.subs?.let { it.copy(relevant = it.relevant.filterNot(gone), shorts = it.shorts.filterNot(gone)) },
        )
    }

    private fun toItems(g: MediaGroup, forceShorts: Boolean = false): List<YtItem> =
        itemsOf(g.mediaItems.orEmpty(), forceShorts || isShortsGroup(g))

    private fun itemsOf(list: List<MediaItem?>, allShorts: Boolean = false): List<YtItem> {
        return list.filterNotNull().filter(::allowed).mapNotNull(::toItem)
            // Everything on the Shorts tab and on a "Shorts" shelf is a Short, even when YouTube leaves the mark off.
            .map { if (allShorts && it.kind == YtKind.VIDEO && !it.isLive && !it.isShorts) it.copy(isShorts = true) else it }
            // The engine can list a playlist twice (for example, once from the account and once from a
            // local group); keep the first card for each id.
            .distinctBy { it.uniqueKey() }
    }

    private fun isShortsGroup(g: MediaGroup): Boolean {
        val s = _state.value
        if (s.tab == YtTab.SHORTS && s.subTitle == null) return true
        return g.title?.trim()?.equals("Shorts", ignoreCase = true) == true
    }

    /** A card's identity for de-duplication. Playlists go by title: the engine's two copies can differ in id. */
    private fun YtItem.uniqueKey(): String = when (kind) {
        YtKind.PLAYLIST -> "p:" + title.trim().lowercase()
        YtKind.CHANNEL -> "c:" + (channelId ?: source.reloadPageKey ?: title)
        YtKind.VIDEO -> "v:" + (videoId ?: title)
    }

    /** Whether your filters in Settings let [i] through. Channels and playlists always do. */
    private fun allowed(i: MediaItem): Boolean {
        if (!filtersOn) return true
        if (i.type == MediaItem.TYPE_CHANNEL || i.type == MediaItem.TYPE_PLAYLIST) return true
        if (i.videoId != null && i.videoId in hiddenVideoIds) return false
        if (i.isShorts && YouTubeSettings.hideShorts(context)) return false
        // The Sports shelves come with Shorts in them; they aren't sports fixtures. A search or channel opened from
        // the Sports tab keeps its Shorts.
        if (i.isShorts && _state.value.let { it.tab == YtTab.SPORTS && it.subTitle == null }) return false
        if (i.isUpcoming && YouTubeSettings.hideUpcoming(context)) return false
        if (hiddenWords.isNotEmpty()) {
            val text = "${i.title.orEmpty()} ${i.author.orEmpty()}".lowercase()
            if (hiddenWords.any { it in text }) return false
        }
        if (channelBlockOn && fromHiddenChannel(i.channelId, i.author, hiddenChannelIds, hiddenChannelNames)) return false
        if (YouTubeSettings.hideWatched(context)) {
            val watched = maxOf(i.percentWatched, YouTubeProgress.localPercent(context, i.videoId))
            if (watched >= WATCHED_PERCENT) return false
        }
        return true
    }

    private fun toItem(i: MediaItem): YtItem? {
        val kind = when {
            i.type == MediaItem.TYPE_CHANNEL -> YtKind.CHANNEL
            i.type == MediaItem.TYPE_PLAYLIST -> YtKind.PLAYLIST
            // A subscribed channel in the Channels list: no video, opened through its reload key.
            i.videoId == null && i.reloadPageKey != null -> YtKind.CHANNEL
            else -> YtKind.VIDEO
        }
        if (kind == YtKind.VIDEO && i.videoId == null) return null
        val base = YtItem(
            kind = kind,
            videoId = i.videoId,
            title = i.title.orEmpty(),
            author = i.author,
            meta = i.secondTitle?.toString()?.takeIf { it.isNotBlank() && it != i.author },
            postTime = i.productionDate?.takeIf { it.isNotBlank() && it != i.title },
            thumbnail = i.cardImageUrl,
            badge = i.badgeText,
            isLive = i.isLive,
            isShorts = i.isShorts,
            channelId = i.channelId,
            percentWatched = i.percentWatched.coerceIn(0, 100),
            source = i
        )
        return deArrowCached(base)
    }

    // ---- playback ----

    private val resolved = java.util.concurrent.ConcurrentHashMap<String, YtPlayable>()
    /** Videos opened as Shorts, so what plays after one is another Short (kept apart from [resolved], which empties). */
    private val shortIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private var prefetchJob: Job? = null
    private var prefetchLookup: Deferred<Result<YtPlayable>>? = null
    private var prefetchLookupId: String? = null
    private val inflight = java.util.concurrent.ConcurrentHashMap<String, Deferred<Result<YtPlayable>>>()

    /** Keeps [video]'s links; the oldest go first, so the ones looked up ahead are never thrown away by newer ones. */
    private fun keepResolved(video: YtPlayable) {
        while (resolved.size >= MAX_CACHED) {
            val oldest = resolved.values.minByOrNull { it.lookedUpAt } ?: break
            resolved.remove(oldest.videoId)
        }
        resolved[video.videoId] = video
    }

    /** [videoId]'s links don't play: opening it again must ask for new ones. */
    internal fun forgetLinks(videoId: String) {
        resolved.remove(videoId)
    }

    /**
     * Rebuild signed playback URLs without reactivating the card or changing the queue. [playlistOnly]: YouTube didn't
     * refuse this live stream's links, but its pieces didn't play, so the same client's live playlist is tried.
     */
    internal fun refreshPlayback(video: YtPlayable, playlistOnly: Boolean = false): YtPlayable? {
        if (!YouTubeAccountScopes.active(videoScope)) return null
        forgetLinks(video.videoId)
        PlaybackFormats.forgetLastFormat()
        val refused = when {
            video.isWorn -> emptySet()
            playlistOnly -> video.refused
            else -> video.refused + setOfNotNull(video.clientName)
        }
        val replacement = resolveBlocking(video.videoId, video.title, video.poster, avoidClients = refused, playlistOnly = playlistOnly)
            .copy(refused = refused)
        if (replacement.isLive != video.isLive || !YouTubeAccountScopes.active(videoScope)) return null
        // Not from a live stream, as in SmartTube: YouTube treats those differently.
        if (!video.isLive && replacement.clientName !in refused) YouTubeLinks.worked(context, replacement.clientName)
        keepResolved(replacement)
        return replacement
    }

    /** Looks up the stream details for [videoId]; slow (several requests), so call off the main thread. */
    private fun resolveBlocking(
        videoId: String, title: String, poster: String?, avoidClients: Set<String> = emptySet(),
        playlistOnly: Boolean = false, ensureActive: () -> Unit = {},
    ): YtPlayable {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        fun since() = android.os.SystemClock.elapsedRealtime() - startedAt
        val info = formatInfo(videoId, ensureActive, avoidClients, playlistOnly)
        if (info.isUnplayable) error(friendlyReason(info.playabilityReason))
        if (!info.isLive) {
            runCatching { info.createStoryboard() }.getOrNull()?.let { YouTubeStoryboards.put(videoId, it) }
        }
        Log.i(TAG, "formats video=$videoId dash=${info.containsDashFormats()} " +
            "sabr=${info.containsSabrFormats()} hls=${info.containsHlsUrl()} " +
            "adaptive=${info.adaptiveFormats?.size} urlFormats=${info.urlFormats?.size ?: 0} " +
            "live=${info.isLive} client=${info.clientInfo?.clientName}")
        Log.i(TAG, "live sources video=$videoId hls=${info.hlsManifestUrl != null} " +
            "dashManifest=${!info.dashManifestUrl.isNullOrBlank()} urlFormats=${info.urlFormats?.size ?: 0}")
        // YouTube VODs play through ExoPlayer, which can use the generated DASH manifest for
        // quality switching and seeking. Live streams use the same kind of links, with HLS as the backup.
        val pieces = if (info.isLive && !playlistOnly) livePiecesUrl(videoId, info) else null
        val url = if (info.isLive) {
            pieces
                ?: info.hlsManifestUrl
                ?: dashUrl(videoId, info)
                ?: info.dashManifestUrl
                ?: info.urlFormats?.firstOrNull()?.url
        } else {
            dashUrl(videoId, info)
                ?: info.hlsManifestUrl
                ?: info.dashManifestUrl
                ?: info.urlFormats?.firstOrNull()?.url
        } ?: error(text(R.string.nutube_no_stream))
        if (info.isLive) {
            if (liveInfos.size >= 4) liveInfos.clear()
            liveInfos[videoId] = info
        }
        Log.i(TAG, "ready $videoId after ${since()}ms")
        // Stream URLs are tied to the client that asked for them, so the player has to present
        // the same user-agent.
        val headers = info.clientInfo?.userAgent?.takeIf { it.isNotBlank() }
            ?.let { mapOf("User-Agent" to it) }.orEmpty()
        return YtPlayable(
            url,
            title,
            poster,
            videoId,
            headers,
            isLive = info.isLive,
            livePieces = pieces != null,
            clientName = info.client,
        )
    }

    /**
     * YouTube's answer for [videoId] from a client whose links play (see [playable]), switching clients when one
     * doesn't. Shared by playback and Download, so both get the same links.
     */
    private fun formatInfo(
        videoId: String,
        ensureActive: () -> Unit = {},
        avoidClients: Set<String> = emptySet(),
        playlistOnly: Boolean = false,
    ): MediaItemFormatInfo {
        // Start from the default client on normal lookups. On a 403 refresh, step off the
        // failing client instead of resetting right back onto it.
        if (avoidClients.isNotEmpty()) runCatching { service.switchNextClientNow() }
        else {
            YouTubeLinks.start(context)
            runCatching { service.resetPlaybackClient() }
        }
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val deadline = startedAt + LOOKUP_BUDGET_MS
        fun since() = android.os.SystemClock.elapsedRealtime() - startedAt
        // Keep the engine's scheduler and VPN transport. Its default Rx adapter throws an
        // internal error for a null format. Carry the nullable payload inside a non-null reply.
        return try {
            val result = lookupVideoFormats(
                maxSwitches = maxClientSwitches(avoidClients),
                remainingMs = { (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L) },
                read = { remaining ->
                    ensureActive()
                    val media = service.mediaItemService
                    RxHelper.fromCallable { FormatReply(media.getFormatInfo(videoId)) }
                        .timeout(minOf(LOOKUP_TIMEOUT_MS, remaining), TimeUnit.MILLISECONDS)
                        .blockingFirst().info
                },
                playable = { playable(it, playlistOnly) },
                switchClient = {
                    ensureActive()
                    Log.i(TAG, "Trying another playback client after ${since()}ms")
                    service.switchNextClientNow()
                },
                clientName = { it.client },
                avoidClients = avoidClients,
            ) ?: error(text(R.string.nutube_no_stream))
            if (avoidClients.isNotEmpty()) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                    "NuTube: switched client from ${avoidClients.joinToString()} to ${result.client ?: "unknown"}"
                )
            }
            result
        } catch (_: TimeoutException) {
            error(text(R.string.nutube_lookup_timeout))
        }
    }

    /**
     * The qualities [item] can be downloaded in (best first), each with its picture and sound files' links. Only H.264
     * pictures with AAC sound: those go into an MP4 every TV plays. Throws with a message to show when there are none.
     */
    suspend fun downloadChoices(item: YtDownloadTarget): List<YtDownloadChoice> = withContext(Dispatchers.IO) {
        val info = formatInfo(item.videoId)
        if (info.isUnplayable) error(friendlyReason(info.playabilityReason))
        if (info.isLive) error(text(R.string.nutube_dl_err_live))
        youTubeDownloadChoices(info.adaptiveFormats.orEmpty(), info.clientInfo?.userAgent.orEmpty(), item.videoId)
            .ifEmpty { error(text(R.string.nutube_dl_err_none)) }
    }

    private class FormatReply(val info: MediaItemFormatInfo?)

    /** One lookup per video at a time: hovering a card and then pressing OK share the same request. */
    private fun lookup(video: YtItem): Deferred<Result<YtPlayable>> {
        val id = video.videoId ?: return CompletableDeferred(Result.failure(IllegalStateException("Not a video")))
        if (video.isShorts) {
            if (shortIds.size >= 500) shortIds.clear()
            shortIds += id
        }
        resolved[id]?.takeIf { it.isFresh }?.let {
            return CompletableDeferred(Result.success(if (video.isShorts && !it.isShorts) it.copy(isShorts = true) else it))
        }
        // Register before starting. A fast failed request must not stay cached, and a
        // cancelled preview finishing late must not remove a newer request for the same card.
        val request = viewModelScope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
            runCatching {
                resolveBlocking(id, video.title, video.thumbnail) { ensureActive() }
                    .let { if (video.isShorts) it.copy(isShorts = true) else it }
            }.also { result ->
                ensureActive()
                result.getOrNull()?.let {
                    keepResolved(it)
                }
            }
        }
        val existing = inflight.putIfAbsent(id, request)
        if (existing != null) {
            request.cancel()
            return existing
        }
        request.invokeOnCompletion { inflight.remove(id, request) }
        request.start()
        return request
    }

    suspend fun previewVideo(item: YtItem): YtPlayable? = lookup(item).await().getOrNull()

    /**
     * Starts looking up [item]'s stream while its card is highlighted, so pressing OK is instant.
     * Waits a moment first so scrolling past cards doesn't fire a request for each one, and drops
     * the previous card's lookup so a few quick moves can't queue up behind each other.
     */
    fun prefetch(item: YtItem) {
        val id = item.videoId ?: return
        if (item.kind != YtKind.VIDEO || resolved[id]?.isFresh == true) return
        cancelPrefetchLookup()
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            // A Short plays as soon as it's opened, so its links are asked for sooner.
            delay(if (item.isShorts) SHORTS_PREFETCH_DELAY_MS else PREFETCH_DELAY_MS)
            val lookup = lookup(item)
            prefetchLookup = lookup
            prefetchLookupId = id
            lookup.await()
        }
    }

    /** Stops the lookup started for a card that is no longer highlighted, unless it was opened. */
    private fun cancelPrefetchLookup() {
        val lookup = prefetchLookup ?: return
        val id = prefetchLookupId
        prefetchLookup = null
        prefetchLookupId = null
        if (id == null || _resolving.value != id) {
            if (id != null) inflight.remove(id, lookup)
            lookup.cancel()
        }
    }

    /** A preview left the screen before its stream was found: stop waiting on it. */
    fun cancelPreview(item: YtItem) {
        val id = item.videoId ?: return
        if (item.kind != YtKind.VIDEO) return
        if (_resolving.value == id || prefetchLookupId == id || resolved[id]?.isFresh == true) return
        inflight.remove(id)?.cancel()
    }

    /** What plays after the video that's on now: the rest of the list it was picked from, then YouTube's pick. */
    private var queue: List<YtItem> = emptyList()
    private val played = HashSet<String>()

    /** What will play after the video on now, once it's been picked. Shown as the "up next" card. */
    private val _upNext = MutableStateFlow<YtItem?>(null)
    val upNext: StateFlow<YtItem?> = _upNext.asStateFlow()
    private var upNextFor: String? = null

    /**
     * Picks what plays after [currentVideoId] ahead of time, and starts looking up its stream, so the
     * card can show it and the switch is instant when the video ends.
     */
    fun prepareNext(currentVideoId: String) {
        if (upNextFor == currentVideoId) return
        upNextFor = currentVideoId
        _upNext.value = null
        viewModelScope.launch {
            val next = pickNext(currentVideoId)
            if (upNextFor == currentVideoId) _upNext.value = next
            if (next == null) return@launch
            if (currentVideoId in shortIds && next.isShorts) lookAhead(currentVideoId, next)
            else lookup(next).await()
        }
    }

    /** The next Shorts whose links are ready, nearest first: (the Short on now, the ones after it). Their start is loaded early. */
    private val _shortsAhead = MutableStateFlow<Pair<String, List<YtPlayable>>?>(null)
    val shortsAhead: StateFlow<Pair<String, List<YtPlayable>>?> = _shortsAhead.asStateFlow()

    /** Looks up [first] and the Shorts after it, one after another, until you move on from [currentVideoId]. */
    private suspend fun lookAhead(currentVideoId: String, first: YtItem) {
        val ready = ArrayList<YtPlayable>()
        var item: YtItem = first
        for (n in 1..SHORTS_AHEAD) {
            val stream = lookup(item).await().getOrNull()
            if (upNextFor != currentVideoId) return
            if (stream != null) {
                ready += stream
                _shortsAhead.value = currentVideoId to ready.toList()
            }
            if (n == SHORTS_AHEAD) return
            val id = item.videoId ?: return
            item = nextShortInQueue(id) ?: moreShorts(id) ?: return
            if (upNextFor != currentVideoId) return
        }
    }

    /** The video after [currentVideoId]: on the feeds YouTube's related pick, else the list's next. */
    private suspend fun pickNext(currentVideoId: String): YtItem? {
        played += currentVideoId
        // From a Short, the next Short in the list it was picked from comes first (Shorts scroll on through Shorts):
        // then that list's next page, then YouTube's Shorts feed. Only after that YouTube's related video.
        if (currentVideoId in shortIds) {
            nextShortInQueue(currentVideoId)?.let { return it }
            moreShorts(currentVideoId)?.let { return it }
        }
        val fromList = queue.dropWhile { it.videoId != currentVideoId }.drop(1)
            .firstOrNull { it.kind == YtKind.VIDEO && !it.isLive && it.videoId !in played }
        // On the feeds, follow YouTube's related video (SmartTube's behaviour) rather than whatever
        // card happens to be next on the page. Channel, playlist and search pages keep their order.
        if (_state.value.subTitle == null) {
            withContext(Dispatchers.IO) { runCatching { upNext(currentVideoId) }.getOrNull() }
                ?.let { return it }
        }
        return fromList ?: withContext(Dispatchers.IO) { runCatching { upNext(currentVideoId) }.getOrNull() }
    }

    /**
     * Plays the video after [currentVideoId], and calls [onReady] with it on the main thread, or
     * [onNone] if there isn't one. Used when a video ends and autoplay is on.
     */
    fun playNext(currentVideoId: String, onReady: (YtPlayable) -> Unit, onNone: () -> Unit): Job {
        Log.i(TAG, "playNext requested after=$currentVideoId")
        return viewModelScope.launch {
            // The one the card showed, if it was picked in time.
            val next = _upNext.value?.takeIf { upNextFor == currentVideoId } ?: pickNext(currentVideoId)
            if (next == null) {
                onNone()
                return@launch
            }
            lookup(next).await().fold(
                onSuccess = {
                    rememberPlayed(next)
                    onReady(it)
                },
                onFailure = { onNone() }
            )
        }
    }

    /** Where the list a video was opened from goes on (its row's or page's next page), for Shorts. */
    private var queueGroup: MediaGroup? = null
    /** That list is all Shorts (the Shorts tab, a Shorts shelf, YouTube's Shorts feed). */
    private var queueAllShorts = false
    /** YouTube's own Shorts feed has already been added after the list ran out. */
    private var queueUsedShortsFeed = false

    private fun nextShortInQueue(currentVideoId: String): YtItem? =
        queue.dropWhile { it.videoId != currentVideoId }.drop(1)
            .firstOrNull { it.kind == YtKind.VIDEO && it.isShorts && !it.isLive && it.videoId !in played }

    /**
     * The list a Short was opened from has no more Shorts: load its next page, and when it has none, YouTube's
     * Shorts feed. The new Shorts join the list, so Down keeps going through them.
     */
    private suspend fun moreShorts(currentVideoId: String): YtItem? = shortsPages.withLock {
        // Looking ahead may just have loaded the page.
        nextShortInQueue(currentVideoId) ?: loadMoreShorts(currentVideoId)
    }

    /** One page at a time: looking ahead and pressing Down can both reach the end of the list. */
    private val shortsPages = Mutex()

    private suspend fun loadMoreShorts(currentVideoId: String): YtItem? = withContext(Dispatchers.IO) {
        repeat(MAX_SHORTS_PAGES) {
            val group = queueGroup
            val nextPage = if (group?.nextPageKey != null)
                runCatching { content.continueGroupObserve(group).blockingFirst() }.getOrNull() else null
            val page: List<YtItem> = when {
                nextPage != null -> {
                    queueGroup = nextPage
                    toItems(nextPage, forceShorts = queueAllShorts)
                }
                !queueUsedShortsFeed -> {
                    queueUsedShortsFeed = true
                    val feed = runCatching { content.shortsObserve.blockingFirst() }.getOrNull()
                        ?: return@withContext null
                    queueGroup = feed
                    queueAllShorts = true
                    toItems(feed, forceShorts = true)
                }
                else -> return@withContext null
            }
            val known = queue.mapNotNullTo(HashSet()) { it.videoId }
            val fresh = page.filter {
                it.kind == YtKind.VIDEO && it.isShorts && !it.isLive && it.videoId !in played && it.videoId !in known
            }
            if (fresh.isNotEmpty()) {
                queue = if (queue.any { it.videoId == currentVideoId }) queue + fresh else fresh
                return@withContext fresh.first()
            }
        }
        null
    }

    /** Videos played in this session, most recent last, so Previous can walk back. */
    private val history = ArrayDeque<YtItem>()

    private fun rememberPlayed(item: YtItem) {
        val id = item.videoId ?: return
        history.removeAll { it.videoId == id }
        history.addLast(item)
        while (history.size > MAX_HISTORY) history.removeFirst()
    }

    /**
     * Plays the video before [currentVideoId] in this session. Going back drops the current video
     * from the history, so repeated presses keep walking back instead of bouncing between two.
     */
    fun playPrevious(currentVideoId: String, onReady: (YtPlayable) -> Unit, onNone: () -> Unit): Job =
        viewModelScope.launch {
            // Do not consume history while resolving. Home can interrupt this lookup.
            val target = history.lastOrNull {
                it.kind == YtKind.VIDEO && !it.isLive && it.videoId != null && it.videoId != currentVideoId
            } ?: return@launch onNone()
            lookup(target).await().fold(
                onSuccess = {
                    history.removeAll { it.videoId == currentVideoId }
                    // Next goes back to the one you came from.
                    played -= currentVideoId
                    onReady(it)
                },
                onFailure = { onNone() }
            )
        }

    /** YouTube's own "up next", or the first suggestion that hasn't played yet. */
    private fun upNext(currentVideoId: String): YtItem? {
        val meta = service.mediaItemService.getMetadataObserve(currentVideoId).blockingFirst()
        val candidates = listOfNotNull(meta.nextVideo) + meta.suggestions.orEmpty().flatMap { it.mediaItems.orEmpty() }
        val items = candidates.filter(::allowed).mapNotNull(::toItem).filter { it.kind == YtKind.VIDEO && !it.isLive && it.videoId !in played }
        // Whatever follows keeps playing on from this list.
        queue = listOfNotNull(toItem(candidates.firstOrNull() ?: return null)) + items
        return items.firstOrNull()
    }

    /**
     * If your account says you stopped part-way through, and this device hasn't played it since, start
     * from there. The player resumes from what it has saved, so put the account's position there.
     */
    private fun seedResume(item: YtItem) {
        val id = item.videoId ?: return
        val durationMs = item.source.durationMs
        if (item.isLive || durationMs <= 0 || item.percentWatched !in 3..94) return
        YouTubeProgress.seed(context, id, durationMs * item.percentWatched / 100, durationMs)
    }

    /** Plays a video, or opens a channel or playlist. [onReady] runs on the main thread. */
    var lastPlayedVideoId: String? = null
        private set

    fun activate(item: YtItem, from: List<YtItem>, onReady: (YtPlayable) -> Unit) {
        if (item.kind != YtKind.VIDEO) {
            open(item)
            return
        }
        val id = item.videoId ?: return
        Log.i(TAG, "Opening selected video")
        // A second press while this video is already being looked up is the same request, not a new one.
        // Checking the marker rather than the cache also covers the gap before the lookup is launched.
        if (_resolving.value == id) return
        _error.value = null
        // Drop a lookahead started for another card so this video isn't stuck behind it.
        if (prefetchLookupId != id) cancelPrefetchLookup()
        seedResume(item)
        // What was on screen with it becomes the list that plays on from here.
        queue = from.filter { it.kind == YtKind.VIDEO }
        // Where that list goes on, so Shorts can keep scrolling past its end.
        val page = _state.value
        queueGroup = page.rows.firstOrNull { r -> r.items.any { it.videoId == id } }?.group
            ?: currentGroup.takeIf { page.grid.any { it.videoId == id } }
        queueAllShorts = queue.isNotEmpty() && queue.all { it.isShorts }
        queueUsedShortsFeed = false
        played.clear()
        prefetchJob?.cancel()
        _resolving.value = id
        viewModelScope.launch {
            try {
                val result = lookup(item).await()
                // Another card was picked while this one was still looking up, so this one is stale.
                if (_resolving.value != id) return@launch
                result.fold(
                    onSuccess = {
                        lastPlayedVideoId = item.videoId
                        rememberPlayed(item)
                        onReady(it)
                    },
                    onFailure = { _error.value = it.message ?: text(R.string.nutube_play_failed) }
                )
            } finally {
                if (_resolving.value == id) _resolving.value = null
            }
        }
    }

    /** Turns YouTube's reason for refusing a video into something that says what to do. */
    private fun friendlyReason(reason: String?): String {
        val r = reason.orEmpty().lowercase()
        val signedIn = runCatching { service.signInService.isSigned }.getOrDefault(false)
        return when {
            "age" in r || "confirm your age" in r || "inappropriate" in r ->
                if (signedIn) text(R.string.nutube_age_account)
                else text(R.string.nutube_age_signin)
            "country" in r || "region" in r || "location" in r -> text(R.string.nutube_country)
            "private" in r -> text(R.string.nutube_private)
            "member" in r || "join this channel" in r -> text(R.string.nutube_members)
            "premiere" in r || "will begin" in r || "live event" in r -> text(R.string.nutube_not_started)
            "copyright" in r -> text(R.string.nutube_copyright)
            "removed" in r || "terminated" in r || "no longer available" in r || "unavailable" in r ->
                text(R.string.nutube_unavailable)
            "sign in" in r -> text(R.string.nutube_sign_in_watch)
            reason.isNullOrBlank() -> text(R.string.nutube_cant_play)
            else -> reason
        }
    }

    /** [playlistOnly]: a live stream's own pieces didn't play, so only one with a playlist will do. */
    private fun playable(info: MediaItemFormatInfo, playlistOnly: Boolean = false): Boolean {
        if (info.isUnplayable) return false
        // Live HLS works from these clients; their URLs for finished videos usually give a 403.
        if (!info.isLive && info.clientInfo?.clientName in BROKEN_CLIENTS) return false
        if (info.isLive) {
            if (playlistOnly) return info.containsHlsUrl()
            if (info.containsDashFormats() && com.liskovsoft.youtubeapi.videoinfo.models.LiveHead.of(info.videoId) != null) return true
            // A live answer that only has adaptive DASH can be a dynamic manifest the player
            // can't use. Try the next client: another one usually has HLS or YouTube's own
            // manifest for the same stream.
            return info.containsHlsUrl() || !info.dashManifestUrl.isNullOrBlank() || info.containsUrlFormats()
        }
        return info.containsDashFormats()
    }

    /** Live streams looked up lately, for going back in them (see [liveRewind]). */
    private val liveInfos = java.util.concurrent.ConcurrentHashMap<String, MediaItemFormatInfo>()

    /**
     * Everything YouTube still keeps of the live stream [videoId], up to now, as a finished video. The engine's live
     * manifest is open-ended, which the player's DASH engine refuses; given a length it plays like any other.
     */
    internal suspend fun liveRewind(videoId: String): LiveRewindSource? = withContext(Dispatchers.IO) {
        runCatching {
            val info = liveInfos[videoId] ?: return@runCatching null
            val started = info.startTimeMs
            // The newest pieces may not be there yet.
            val length = System.currentTimeMillis() - started - 20_000L
            if (started <= 0L || length < 60_000L || !info.containsDashFormats()) return@runCatching null
            val mpd = info.createMpdStream()?.use { it.readBytes() }?.toString(Charsets.UTF_8) ?: return@runCatching null
            val closed = closeLiveManifest(mpd, length) ?: return@runCatching null
            LiveRewindSource(
                YouTubeMpdServer.publish(videoId + "_live", closed.toByteArray(), info.visitorCookie, captionKeepLanguages.value), length,
            )
        }.onFailure { Log.w(TAG, "no rewind for $videoId", it) }.getOrNull()
    }

    /** The live stream [videoId] from its own pieces; null when YouTube didn't say where it is, or it has none to play. */
    private fun livePiecesUrl(videoId: String, info: MediaItemFormatInfo): String? = runCatching {
        if (!info.containsDashFormats()) return null
        val head = com.liskovsoft.youtubeapi.videoinfo.models.LiveHead.of(videoId) ?: return null
        val mpd = info.createMpdStream()?.use { it.readBytes() }?.toString(Charsets.UTF_8) ?: return null
        val pieceSec = info.adaptiveFormats?.firstOrNull()?.targetDurationSec ?: 0
        val live = liveDashManifest(mpd, head.number, head.timeMs, head.atMs, pieceSec) ?: return null
        YouTubeMpdServer.publish(videoId + "_pieces", live.toByteArray(), info.visitorCookie, captionKeepLanguages.value)
    }.onFailure { Log.w(TAG, "no live pieces for $videoId", it) }.getOrNull()

    private fun dashUrl(videoId: String, info: MediaItemFormatInfo): String? {
        if (!info.containsDashFormats()) return null
        val mpd = runCatching { info.createMpdStream()?.use { it.readBytes() } }.getOrNull()
        Log.i(TAG, "mpd bytes=${mpd?.size}")
        if (mpd == null || mpd.isEmpty()) return null
        // The engine writes a live manifest as dynamic, without the availability time the player's
        // DASH engine requires, so it would fail with "Unexpected IllegalStateException". Leave those
        // to HLS or YouTube's own manifest.
        if (mpd.toString(Charsets.UTF_8).contains("type=\"dynamic\"")) {
            Log.i(TAG, "mpd is dynamic; not using it")
            return null
        }
        return YouTubeMpdServer.publish(videoId, mpd, info.visitorCookie, captionKeepLanguages.value)
    }

    // ---- search suggestions and recent searches ----

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()
    private var suggestJob: Job? = null

    /** What to offer under the search box for [text]; with nothing typed, your recent searches. */
    fun suggest(text: String) {
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            delay(250)
            val found = withContext(Dispatchers.IO) {
                runCatching { content.getSearchTagsObserve(text.trim()).blockingFirst() }.getOrNull().orEmpty()
            }
            _suggestions.value = found.filter { it.isNotBlank() }.take(8)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { content.clearSearchHistory() }
            _suggestions.value = emptyList()
        }
    }

    fun clearError() { _error.value = null }
}

internal fun YtItem.previewKey(): String = channelId?.takeIf { it.isNotBlank() }?.let { "id:$it" }
    ?: source.reloadPageKey?.takeIf { it.isNotBlank() }?.let { "reload:$it" }
    ?: "item:" + System.identityHashCode(source)

/**
 * Every channel you follow, A–Z: [all] from the engine's list, with [fromPage]'s version of a channel where the page has
 * it. One of the two lists can leave out channel ids, so a channel without one is matched by its name.
 */
internal fun mergeSubscribedChannels(all: List<YtItem>, fromPage: List<YtItem>): List<YtItem> {
    fun key(item: YtItem) = item.channelId ?: item.title.lowercase()
    val left = fromPage.distinctBy(::key).toMutableList()
    val merged = all.distinctBy(::key).map { item ->
        val at = left.indexOfFirst {
            if (item.channelId != null && it.channelId != null) it.channelId == item.channelId
            else it.title.equals(item.title, ignoreCase = true)
        }
        if (at < 0) item else left.removeAt(at).let { it.copy(hasNew = it.hasNew || item.hasNew) }
    }
    return (merged + left).sortedBy { it.title.lowercase() }
}
