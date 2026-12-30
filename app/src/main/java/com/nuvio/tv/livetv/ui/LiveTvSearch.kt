package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.mui.muiGridCell
import com.nuvio.tv.livetv.data.LiveTvRepository
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.produceState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.ui.theme.NuvioTheme

// Made once: making a pattern is slow, and these were made again on every call.
private val WHITE_SPACE_RUN = Regex("\\s+")

data class LiveSearchHit(
    val channel: LiveChannel,
    /** The program to show on the card: what's on now, or the upcoming show that matched. */
    val program: EpgProgram?,
    val matchedProgram: Boolean
)

class LiveTvSearchResults(
    val hits: List<LiveSearchHit>,
    val use24h: Boolean,
    val open: (LiveSearchHit) -> Unit,
    val posterFor: suspend (LiveSearchHit) -> String?,
    internal val viewModel: LiveTvViewModel? = null,
    /** Playlist id -> name, shown on each card when you have more than one playlist. */
    val playlistNames: Map<String, String> = emptyMap(),
    /** The channel playing behind the search (picked once with OK), or null. */
    val previewKey: String? = null,
    /** The search these results are for. */
    val query: String = "",
    /** Plays [LiveSearchHit] behind the search (TiviMate style); OK again on it goes full screen. */
    val preview: (LiveSearchHit) -> Unit = {}
)

private const val MAX_HITS = 200
private const val UPCOMING_WINDOW_MS = 6L * 60 * 60 * 1000

/** Words after a channel's name that only say which copy it is (its quality). */
private val QUALITY_WORDS = setOf("hd", "fhd", "uhd", "sd", "4k", "hevc", "h265", "backup", "1080p", "720p")

/** The channel's name without its region prefix and quality tags: "US: TNT HD" -> "tnt". */
private fun cleanChannelName(name: String): String =
    name.substringAfterLast(':').substringAfterLast('|').trim().lowercase()
        .split(' ', '-', '_').filter { it.isNotEmpty() && it !in QUALITY_WORDS }.joinToString(" ")

/** How good this copy is, best first: 4K, then FHD, HD, no tag, SD, and backups last. */
private fun qualityRank(name: String): Int {
    val words = name.lowercase().split(' ', '-', '_', '|', ':', '(', ')', '[', ']').filter { it.isNotEmpty() }.toSet()
    return when {
        "backup" in words -> 5
        words.any { it == "4k" || it == "uhd" || it == "2160p" } -> 0
        words.any { it == "fhd" || it == "1080p" } -> 1
        words.any { it == "hd" || it == "720p" || it == "hevc" || it == "h265" } -> 2
        "sd" in words -> 4
        else -> 3
    }
}

/** 0 = the channel's name is exactly [q], 1 = starts with it, 2 = a word in it starts with it, 3 = contains it. */
private fun nameMatchTier(name: String, q: String): Int {
    // "US: CNN HD" / "UK | TNT Sports 1" -> "cnn" / "tnt sports 1": no region prefix, no quality tags.
    val words = name.substringAfterLast(':').substringAfterLast('|').trim().lowercase()
        .split(' ', '-', '_').filter { it.isNotEmpty() && it !in QUALITY_WORDS }
    val clean = words.joinToString(" ")
    // Quality words typed in the search ("tnt hd") are dropped like the ones in channel names.
    val query = q.lowercase().split(' ').filter { it.isNotEmpty() && it !in QUALITY_WORDS }.joinToString(" ")
        .ifEmpty { q.lowercase() }
    return when {
        clean == query -> 0
        clean.startsWith(query) -> 1
        words.any { it.startsWith(query) } -> 2
        else -> 3
    }
}

/**
 * Live TV matches for Nuvio's search screen: channels whose name matches, then channels
 * showing (now or in the next few hours) a program whose title matches.
 * [onOpened] is called after the channel starts playing, to show the full-screen player.
 */
@Composable
fun rememberLiveTvSearchResults(
    query: String,
    onOpened: () -> Unit,
    enabled: Boolean = true
): LiveTvSearchResults {
    // Live TV turned off for search (or hidden from the menu): Nuvio's search stays exactly as
    // it is without the fork — movies and series only. Live TV isn't even loaded here, so it
    // can't slow Nuvio's own search down.
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java
        ).liveTvPreferences()
    }
    val liveSettings by prefs.settings.collectAsStateWithLifecycle(initialValue = null)
    // Whose channels come first in the results: the "Channels from" pick in Sports settings, else
    // the TV's own region (its language/region setting). "" = no preference.
    val sportsJson by prefs.sportsSettingsJson.collectAsStateWithLifecycle(initialValue = null)
    val preferredRegion = remember(sportsJson) {
        val st = com.nuvio.tv.livetv.sports.SportsSettings.fromJson(sportsJson)
        st.channelRegion.ifBlank {
            com.nuvio.tv.livetv.sports.SportsCatalog.regionOf(st).takeIf { it != "OTHER" }.orEmpty()
        }
    }
    val s = liveSettings
    // What this search shows (by where it was opened from; see rememberSearchScope).
    if (s == null || !enabled) {
        return remember { LiveTvSearchResults(emptyList(), false, {}, { null }) }
    }
    return rememberLiveTvSearchResultsEnabled(query, onOpened, preferredRegion)
}

@Composable
private fun rememberLiveTvSearchResultsEnabled(
    query: String,
    onOpened: () -> Unit,
    preferredRegion: String,
    viewModel: LiveTvViewModel = hiltViewModel()
): LiveTvSearchResults {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val programs by viewModel.programs.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val playlistNames by viewModel.playlistNames.collectAsStateWithLifecycle()
    val q = query.trim()
    // The channel playing behind the search, if one was picked.
    var previewKey by remember { mutableStateOf<String?>(null) }

    // Search once typing pauses (not on every letter), and off the main thread, so typing
    // stays smooth on slower devices with big playlists.
    val settled by produceState(initialValue = q, q) {
        if (q.length >= 2) delay(300)
        value = q
    }
    val searchLive = true
    val generation by viewModel.guideGeneration.collectAsStateWithLifecycle()
    var searchRevision by remember(settled) { androidx.compose.runtime.mutableIntStateOf(0) }
    val candidates by produceState(initialValue = emptyList<LiveSearchHit>(), generation, settled, ui.allVisibleChannels, searchLive, preferredRegion, searchRevision) {
        val searchNow = System.currentTimeMillis()
        val q = settled
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            if (!searchLive || q.length < 2) return@withContext emptyList()
            val out = ArrayList<LiveSearchHit>()
            val seen = HashSet<String>()
            // Every channel whose name matches, best match first (the exact name, then names that
            // start with it, then the rest); at the same match, your region's channels first, then
            // channels with no region in their name, then other regions'. Playlist order otherwise.
            val matched = ui.allVisibleChannels.filter { c ->
                c.name.contains(q, ignoreCase = true) || c.number.toString() == q
            }
            val ranked = if (matched.size < 2) matched else {
                val tiers = HashMap<String, Int>(matched.size)
                for (c in matched) {
                    tiers[c.key] = if (c.number.toString() == q) 0 else nameMatchTier(c.name, q)
                }
                // Same match: names A to Z, and each name's copies best quality first.
                matched.sortedWith(
                    compareBy<LiveChannel>({ tiers[it.key] ?: 3 }, { cleanChannelName(it.name) }, { qualityRank(it.name) })
                )
            }
            viewModel.requestSearchChannels(ranked.take(MAX_HITS).map { it.key })
            for (c in ranked) {
                if (out.size >= MAX_HITS) break
                out += LiveSearchHit(c, null, matchedProgram = false)
                seen += c.key
            }
            if (out.size < MAX_HITS) {
                val matches = viewModel.searchUpcomingGuide(q,
                    ui.allVisibleChannels.asSequence().filter { it.key !in seen }.map { it.key }.toList(), searchNow, UPCOMING_WINDOW_MS)
                for (c in ui.allVisibleChannels) {
                    if (out.size >= MAX_HITS) break
                    if (c.key in seen) continue
                    val match = matches[c.key] ?: continue
                    out += LiveSearchHit(c, match, matchedProgram = true)
                }
            }
            out
        }
    }

    LaunchedEffect(candidates) {
        val nextEnd = candidates.asSequence().filter { it.matchedProgram }
            .mapNotNull { it.program?.stopMs }.filter { it > System.currentTimeMillis() }.minOrNull()
        if (nextEnd != null) {
            delay((nextEnd - System.currentTimeMillis()).coerceAtLeast(1L))
            searchRevision++
        }
    }
    val hits = remember(candidates, programs, now) {
        candidates.map { hit ->
            if (hit.matchedProgram) hit else hit.copy(program = programs[hit.channel.key]?.firstOrNull {
                now >= it.startMs && now < it.stopMs
            })
        }
    }
    return LiveTvSearchResults(
        hits = hits,
        use24h = settings.use24HourClock,
        open = { hit ->
            viewModel.preview(hit.channel)
            viewModel.markFullscreenOpened()
            onOpened()
        },
        posterFor = { hit ->
            val p = hit.program?.takeIf { !LiveTvRepository.isPlaceholderTitle(it.title) }
            when {
                !viewModel.settings.value.showPosters -> null
                // Sports: the channel's logo, never a guessed poster.
                com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(hit.channel, hit.program) -> null
                p != null -> viewModel.posterFor(p.title, p, hit.channel) ?: p.icon
                // A 24/7 channel (no listing, or only the channel's own name all day): the
                // show's poster by the channel's name, as the guide shows it.
                else -> viewModel.channelPoster(hit.channel, hit.program)
            }
        },
        viewModel = viewModel,
        playlistNames = playlistNames,
        previewKey = previewKey,
        query = q,
        preview = { hit ->
            if (viewModel.settings.value.searchPreview) {
                viewModel.preview(hit.channel)
                previewKey = hit.channel.key
            }
        }
    )
}

/**
 * The Live TV row in Nuvio's search, drawn like the addon rows around it.
 * [entryFocusRequester] goes on the first card so the search screen can move focus into the row;
 * [upFocusRequester] is where D-pad up goes from the row.
 *
 * OK on a channel plays it behind the search (TiviMate style), to see that it loads and how it
 * looks; OK on the one playing opens it full screen. (With the preview off in settings, OK
 * opens it full screen straight away, as before.)
 */
@Composable
fun LiveTvSearchRow(
    results: LiveTvSearchResults,
    modifier: Modifier = Modifier,
    entryFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    posterCardStyle: com.nuvio.tv.ui.components.PosterCardStyle = com.nuvio.tv.ui.components.PosterCardDefaults.Style
) {
    if (results.hits.isEmpty()) return
    var menuFor by remember { mutableStateOf<LiveSearchHit?>(null) }
    menuFor?.let { hit ->
        results.viewModel?.let { vm -> ChannelQuickMenu(hit.channel, vm, program = hit.program, onDismiss = { menuFor = null }) }
    }
    val settingsNow = results.viewModel?.settings?.collectAsStateWithLifecycle()?.value
    val previewOn = settingsNow?.searchPreview ?: false
    val view = settingsNow?.searchResultsView?.takeIf { it == "posters" || it == "list" } ?: "cards"
    // Channel names are long, so there are three ways to see the results (the button next to the
    // heading changes it, and it's remembered): the original poster row, wide cards in a grid, or a list.
    // The cards and the list start with a dozen results, then "Show more".
    // Kept for as long as the search is the same: the listings on the cards change while you look.
    var shown by rememberSaveable(results.query) { mutableStateOf(WIDE_FIRST) }
    val count = minOf(shown, results.hits.size)
    val chipFocus = remember { FocusRequester() }
    val nextView = when (view) { "posters" -> "cards"; "cards" -> "list"; else -> "posters" }
    val viewName = when (view) {
        "posters" -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_search_view_posters)
        "list" -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_search_view_list)
        else -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_search_view_cards)
    }
    fun cardFor(index: Int, style: String, upToChip: Boolean, modifier: Modifier = Modifier): @Composable () -> Unit = {
        val hit = results.hits[index]
        LiveSearchCard(
            hit = hit,
            playlistName = results.playlistNames[hit.channel.sourceId],
            posterFor = results.posterFor,
            gameCards = settingsNow?.showPosters ?: true,
            posterCardStyle = posterCardStyle,
            playing = hit.channel.key == results.previewKey,
            style = style,
            modifier = modifier
                .then(if (index == 0 && entryFocusRequester != null) Modifier.focusRequester(entryFocusRequester) else Modifier)
                .focusProperties { if (upToChip) up = chipFocus },
            onClick = {
                if (previewOn && hit.channel.key != results.previewKey) results.preview(hit) else results.open(hit)
            },
            onLongClick = { menuFor = hit }
        )
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = NuvioTheme.spacing.xxxl, end = NuvioTheme.spacing.xxxl, bottom = NuvioTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.tv.material3.Text(
                text = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_live_tv),
                style = androidx.tv.material3.MaterialTheme.typography.headlineMedium,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 1
            )
            Spacer(Modifier.width(18.dp))
            ViewChip(
                label = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_search_view, viewName),
                modifier = Modifier
                    .focusRequester(chipFocus)
                    .focusProperties { if (upFocusRequester != null) up = upFocusRequester },
                onClick = { results.viewModel?.updateSettings { it.copy(searchResultsView = nextView) } }
            )
        }
        if (view == "posters") {
            LazyRow(
                contentPadding = PaddingValues(start = NuvioTheme.spacing.xxxl, end = 200.dp),
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
            ) {
                itemsIndexed(results.hits, key = { _, h -> h.channel.key }) { index, _ -> cardFor(index, "posters", index < 1)() }
            }
        } else {
            val cols = if (view == "list") 1 else WIDE_COLUMNS
            val grid = com.nuvio.tv.livetv.mui.rememberMuiGridRows()
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = NuvioTheme.spacing.xxxl, end = NuvioTheme.spacing.xxxl),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
            ) {
                (0 until count).chunked(cols).forEachIndexed { at, rowIdx ->
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                        rowIdx.forEachIndexed { col, index ->
                            Box(Modifier.weight(1f).fillMaxHeight().muiGridCell(grid, at, col, rowIdx.size)) { cardFor(index, view, index < cols)() }
                        }
                        repeat(cols - rowIdx.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (count < results.hits.size) {
                    val more = minOf(WIDE_MORE, results.hits.size - count)
                    Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                        Box(Modifier.weight(1f).muiGridCell(grid, (count + cols - 1) / cols, 0, 1)) {
                            SearchResultWideCard(
                                title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_search_show_more, more),
                                lines = listOf(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_search_more_channels_match, results.hits.size - count)),
                                poster = null, logo = null, thumbText = "+$more",
                                posterCardStyle = posterCardStyle,
                                onClick = { shown = count + more }
                            )
                        }
                        repeat(cols - 1) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** The small button by the heading that changes how the results look (OK: the next view). */
@Composable
private fun ViewChip(label: String, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    LiveText(
        label,
        modifier = modifier
            .clip(shape)
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
            .border(
                if (focused) NuvioTheme.focusRing.border(2.dp) else androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                shape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        color = Color.White,
        size = 12.sp,
        weight = FontWeight.Bold
    )
}

private const val WIDE_COLUMNS = 3
private const val WIDE_FIRST = 12
private const val WIDE_MORE = 24

private fun channelInitials(name: String): String =
    name.substringAfterLast(':').substringAfterLast('|').trim()
        .split(' ', '-', '_').filter { it.firstOrNull()?.isLetterOrDigit() == true }
        .take(2).joinToString("") { it.first().uppercase() }

/**
 * The channel picked in search, playing full size behind the results under a dark veil so the
 * results stay readable. Goes when search closes (unless it was opened full screen).
 */
@Composable
fun LiveTvSearchPreview(results: LiveTvSearchResults, modifier: Modifier = Modifier) {
    val vm = results.viewModel ?: return
    if (results.previewKey == null) return
    androidx.compose.runtime.DisposableEffect(vm) {
        vm.playback.attach()
        onDispose { vm.playback.detach() }
    }
    val playback by vm.playback.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Back on search after a details page (the player was let go meanwhile): start it again.
    LaunchedEffect(results.previewKey) {
        val key = results.previewKey ?: return@LaunchedEffect
        if (vm.playback.state.value.channelKey != key) {
            results.hits.firstOrNull { it.channel.key == key }?.let { vm.preview(it.channel) }
        }
    }
    Box(modifier = modifier) {
        LivePlayerSurface(
            player = vm.playback.player,
            subtitleAppearance = settings.subtitleAppearance,
            modifier = Modifier.fillMaxSize(),
            useSurfaceView = false,
            onAttached = { vm.playback.onSurfaceAttached() },
            channelChanging = rememberChannelChanging(vm.playback)
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f)))
        playback.error?.let {
            PlayerStatusMessage(
                androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_reconnecting), it,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
                compact = true
            )
        }
    }
}

/**
 * One Live TV result: the show's poster (or the channel's logo), with a LIVE / UPCOMING tag,
 * then the show, "CH: channel" and the playlist, like Nuvio's addon results.
 */
@Composable
private fun LiveSearchCard(
    hit: LiveSearchHit,
    playlistName: String?,
    posterFor: suspend (LiveSearchHit) -> String?,
    gameCards: Boolean,
    posterCardStyle: com.nuvio.tv.ui.components.PosterCardStyle,
    playing: Boolean,
    style: String,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val now = System.currentTimeMillis()
    val p = hit.program
    val live = p != null && now >= p.startMs && now < p.stopMs
    val upcoming = p != null && p.startMs > now
    val sports = com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(hit.channel, p)
    val poster by produceState<String?>(initialValue = if (sports) null else p?.icon, p?.title, hit.channel.key) {
        if (sports) return@produceState
        // Give Nuvio's own addon search a head start, so poster lookups never compete with it.
        kotlinx.coroutines.delay(2_500)
        posterFor(hit)?.let { value = it }
    }
    // A game: its card in the design picked in Sports settings (upright in the Posters view, else wide).
    val game = if (gameCards) com.nuvio.tv.livetv.home.rememberGameOn(hit.channel.key, p) else null
    val picture: (@Composable () -> Unit)? = game?.let { ev ->
        {
            com.nuvio.tv.livetv.home.GamePosterCard(
                ev, Modifier.fillMaxSize(),
                shape = if (style == "posters" && posterCardStyle.height > posterCardStyle.width) com.nuvio.tv.livetv.home.CardShape.TALL else com.nuvio.tv.livetv.home.CardShape.WIDE,
                aired = p != null && p.stopMs <= now
            )
        }
    }
    val title = p?.title?.takeIf { !LiveTvRepository.isPlaceholderTitle(it) }?.let { titleMarks(it).title } ?: hit.channel.name
    val channelLine = if (title != hit.channel.name) androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_search_channel_line, hit.channel.name) else null
    val tagBadge: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
        val tag = when {
            playing -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_search_tag_playing)
            live -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.home_hero_live)
            upcoming -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.calendar_upcoming).uppercase()
            else -> null
        }
        tag?.let {
            LiveText(
                it,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (live || playing) NuvioTheme.colors.Error else Color.Black.copy(alpha = 0.75f))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                color = Color.White,
                size = 10.sp,
                weight = FontWeight.Bold
            )
        }
        if (live) {
            ProgressBar(p!!.progress(now), Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp))
        }
    }
    when (style) {
        "posters" -> SearchResultCard(
            title = title,
            lines = listOfNotNull(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_search_channel_line, hit.channel.name), playlistName),
            poster = poster,
            logo = hit.channel.logo,
            posterCardStyle = posterCardStyle,
            modifier = modifier,
            onClick = onClick,
            onLongClick = onLongClick,
            badge = tagBadge,
            picture = picture
        )
        "list" -> SearchResultListRow(
            title = title,
            channel = channelLine,
            playlist = playlistName,
            poster = poster,
            logo = hit.channel.logo,
            thumbText = channelInitials(hit.channel.name),
            posterCardStyle = posterCardStyle,
            modifier = modifier,
            onClick = onClick,
            onLongClick = onLongClick,
            badge = tagBadge,
            picture = picture
        )
        else -> SearchResultWideCard(
            title = title,
            lines = listOfNotNull(channelLine, playlistName),
            poster = poster,
            logo = hit.channel.logo,
            thumbText = channelInitials(hit.channel.name),
            posterCardStyle = posterCardStyle,
            modifier = modifier,
            onClick = onClick,
            onLongClick = onLongClick,
            badge = tagBadge,
            picture = picture
        )
    }
}

private fun startsInLabel(context: android.content.Context, ms: Long): String {
    val min = (ms / 60_000L).coerceAtLeast(1)
    return when {
        min < 60 -> context.getString(com.nuvio.tv.R.string.iptv_search_starts_in_min, min)
        min < 24 * 60 -> context.getString(com.nuvio.tv.R.string.iptv_search_starts_in_hours, min / 60, min % 60)
        else -> context.getString(com.nuvio.tv.R.string.iptv_search_starts_in_days, min / (24 * 60))
    }
}

/**
 * Hands a program title from Live TV to Nuvio's search screen, which picks it up once and
 * runs the search. From there the normal detail page streams it through your addons / debrid.
 */
object LiveTvSearchBridge {
    /**
     * Where search was opened from: the guide ([GUIDE]: its Search button, the Search key or
     * the channel menu), On Demand ([ON_DEMAND]), or anywhere else ([HOME]: everything shows).
     * What the guide and On Demand show is set in Live TV settings. Back to [HOME] when the
     * search screen closes.
     */
    val origin = kotlinx.coroutines.flow.MutableStateFlow(HOME)
    const val HOME = "home"
    const val GUIDE = "guide"
    const val ON_DEMAND = "ondemand"

    /** The title waiting to be searched, or null. The search screen collects this. */
    val pending = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun request(programTitle: String) {
        pending.value = cleanTitle(programTitle).ifBlank { programTitle.trim() }
    }

    fun consume(): String? = pending.value.also { pending.value = null }

    private val leadingTags = Regex("""^\s*(new|live|premiere|repeat|re-?run|encore|movie|film)\s*[:!\-–]\s*""", RegexOption.IGNORE_CASE)
    private val bracketed = Regex("""\s*[\[(][^\])]*[\])]\s*""")
    private val episodeCode = Regex("""\b[Ss]\d{1,2}\s*[Ee]\d{1,3}\b""")
    private val trailingEpisode = Regex("""\s*[-:–]\s*(episode|ep\.?|part)\s*\d+.*$""", RegexOption.IGNORE_CASE)

    /** "24/7", "24-7", "24/7:", "24x7", "(24/7)"… (marks a channel, never part of a show's name). */
    private val twentyFourSeven = Regex("""(?i)[\[(]?\b24\s*[/\\|\-x]?\s*7\b[\])]?\s*[:|\-–]?""")

    /** "(2012)" or "[2018]" at the end of a title: its release year, not part of the name. */
    private val trailingYear = Regex("""\s*[(\[]\s*((?:19|20)\d{2})\s*[)\]]\s*$""")

    /** The release year a title ends with ("American Pie: Reunion (2012)" -> 2012), if any. */
    internal fun yearInTitle(raw: String): Int? = trailingYear.find(raw.trim())?.groupValues?.get(1)?.toIntOrNull()

    /**
     * Small raised letters some providers put in titles and names ("ᴸᴵⱽᴱ", "ᴺᴱᵂ", "ᴴᴰ", "ʟɪᴠᴇ"):
     * superscript and small-capital letters, as one string of ordinary letters per run.
     */
    private const val SMALL = "ᴬᴮᴰᴱᴳᴴᴵᴶᴷᴸᴹᴺᴼᴾᴿᵀᵁⱽᵂᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖʳˢᵗᵘᵛʷˣʸᶻᶦᶫᶰᶸᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘʀꜱᴛᴜᴠᴡʏᴢ⁰¹²³⁴⁵⁶⁷⁸⁹⁺"
    private const val PLAIN = "abdeghijklmnoprtuvwabcdefghijklmnoprstuvwxyzilnuabcdefghijklmnoprstuvwyz0123456789+"
    private val smallRun = Regex("[$SMALL]+(?:\\s*[$SMALL]+)*")

    private fun plainOf(run: String): String = buildString {
        run.forEach { ch -> val i = SMALL.indexOf(ch); if (i >= 0) append(PLAIN[i]) }
    }

    /** The small raised words in [raw], as plain lower-case words ("ᴸᴵⱽᴱ" -> "live"). */
    internal fun smallWords(raw: String): List<String> = smallRun.findAll(raw).map { plainOf(it.value) }.toList()

    /** [raw] without the small raised words in [words] ("ᴸᴵⱽᴱ" when [words] has "live"). */
    internal fun withoutSmallWords(raw: String, words: Set<String>): String =
        if (raw.none { it in SMALL }) raw
        else raw.replace(smallRun) { m -> if (plainOf(m.value) in words) " " else m.value }.replace(WHITE_SPACE_RUN, " ").trim()

    /** [raw] without its small raised letters ("Monday Night Football ᴸᴵⱽᴱ" -> "Monday Night Football"). */
    internal fun withoutSmallMarks(raw: String): String =
        if (raw.none { it in SMALL }) raw else raw.replace(smallRun, " ").replace(WHITE_SPACE_RUN, " ").trim()

    internal fun cleanTitle(raw: String): String {
        // Small raised "ᴸᴵⱽᴱ" / "ᴺᴱᵂ" / "ᴴᴰ" marks aren't part of the name: searching with them
        // in found nothing, so those shows got no poster.
        var t = withoutSmallMarks(raw).trim().replace(trailingYear, "").replace(twentyFourSeven, " ")
        repeat(2) { t = t.replace(leadingTags, "") }
        t = t.replace(bracketed, " ")
            .replace(episodeCode, " ")
            .replace(trailingEpisode, "")
        return t.replace(WHITE_SPACE_RUN, " ").trim().trimEnd(':', '-', '–').trim()
    }
}

/**
 * Long-press menu for a Live TV search result: favorites, groups, rename, renumber, hide.
 */
@Composable
private fun ChannelQuickMenu(channel: LiveChannel, viewModel: LiveTvViewModel, program: EpgProgram? = null, onDismiss: () -> Unit) {
    var step by remember { mutableStateOf("menu") }
    val first = remember { FocusRequester() }
    when (step) {
        "rename" -> TextInputDialog(
            title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_rename_channel),
            initial = channel.name,
            hint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_rename_hint),
            confirmLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_save),
            onDismiss = onDismiss,
            onConfirm = { viewModel.renameChannel(channel, it); onDismiss() }
        )
        "number" -> TextInputDialog(
            title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.home_rows_sort_number),
            initial = channel.number.toString(),
            hint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_number_hint),
            confirmLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_save),
            numeric = true,
            onDismiss = onDismiss,
            onConfirm = { viewModel.setChannelNumber(channel, it.trim().toIntOrNull()); onDismiss() }
        )
        "newgroup" -> TextInputDialog(
            title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_new_group),
            initial = "",
            hint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_group_name_hint),
            confirmLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_save),
            onDismiss = onDismiss,
            onConfirm = { name -> viewModel.createGroupWith(name, channel); onDismiss() }
        )
        "group" -> GroupPickerDialog(
            channel = channel,
            groups = viewModel.copyTargets(channel),
            title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_copy_to_title, channel.name),
            onDismiss = onDismiss,
            onPick = { g -> viewModel.copyToGroup(g.id, channel); onDismiss() },
            onNewGroup = { step = "newgroup" }
        )
        else -> {
            val isFavorite = channel.key in viewModel.userState.value.favorites
            // The Calendar's bell for the show in this result (follow the show / put the movie on the Calendar).
            val bell = com.nuvio.tv.livetv.calendar.rememberLiveBell(program, channel)
            LiveDialog(onDismiss = onDismiss, width = 440.dp) {
                LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_channel_title, channel.number, channel.name), size = 20.sp, weight = FontWeight.Bold)
                LiveText(channel.group, color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                Spacer(Modifier.height(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MenuItem(androidx.compose.ui.res.stringResource(if (isFavorite) com.nuvio.tv.R.string.livetv_backups_remove_favorite else com.nuvio.tv.R.string.livetv_backups_add_favorite), Modifier.focusRequester(first)) {
                        viewModel.toggleFavorite(channel)
                        onDismiss()
                    }
                    if (bell != null) MenuItem(bell.label) {
                        bell.toggle()
                        onDismiss()
                    }
                    MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_copy_to_group)) { step = "group" }
                    MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_rename_channel_menu)) { step = "rename" }
                    MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_change_number)) { step = "number" }
                    MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_hide_channel)) {
                        viewModel.hideChannel(channel)
                        onDismiss()
                    }
                }
            }
            LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
        }
    }
}


/** What a search shows: Live TV, Nuvio's movies and series, your provider's On Demand. */
data class SearchScope(
    val live: Boolean,
    val catalog: Boolean,
    val onDemand: Boolean,
    /** The order the result sections appear in: "live", "ondemand" and "catalog". */
    val order: List<String> = SEARCH_SECTIONS
)

/** Nuvio's search sections, in their default order. */
val SEARCH_SECTIONS = listOf("live", "ondemand", "catalog")

/** A saved search order, with anything missing put back at the end (in the default order). */
fun parseSearchOrder(raw: String?): List<String> {
    val saved = raw.orEmpty().split(',').map { it.trim() }.filter { it in SEARCH_SECTIONS }.distinct()
    return saved + SEARCH_SECTIONS.filter { it !in saved }
}

/**
 * What this search shows, by where it was opened from: from the guide or On Demand, what's set
 * for it in Live TV settings (by default the guide shows Live TV, On Demand shows On Demand);
 * from anywhere else (Home, the side menu), everything.
 */
@Composable
fun rememberSearchScope(): SearchScope {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java
        ).liveTvPreferences()
    }
    val settings by prefs.settings.collectAsStateWithLifecycle(initialValue = null)
    val origin by LiveTvSearchBridge.origin.collectAsStateWithLifecycle()
    val s = settings ?: com.nuvio.tv.livetv.model.LiveTvSettings()
    return when (origin) {
        LiveTvSearchBridge.GUIDE -> SearchScope(s.guideSearchLive, s.guideSearchCatalog, s.guideSearchOnDemand)
        LiveTvSearchBridge.ON_DEMAND -> SearchScope(s.onDemandSearchLive, s.onDemandSearchCatalog, s.onDemandSearchOnDemand)
        else -> SearchScope(live = true, catalog = true, onDemand = true)
    }.let { if (!it.live && !it.catalog && !it.onDemand) SearchScope(true, true, true) else it }
        // Live TV or On Demand switched off (Settings → Menu & Features): none of their results.
        .let { it.copy(live = it.live && s.showInSidebar, onDemand = it.onDemand && s.onDemandEnabled) }
        .let { if (!it.live && !it.catalog && !it.onDemand) it.copy(catalog = true) else it }
        .copy(order = parseSearchOrder(s.searchOrder))
}
