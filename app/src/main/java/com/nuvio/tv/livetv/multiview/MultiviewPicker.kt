package com.nuvio.tv.livetv.multiview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.mui.MuiPickerChannel
import com.nuvio.tv.livetv.mui.MuiPickerGame
import com.nuvio.tv.livetv.mui.MuiPickerGroup
import com.nuvio.tv.livetv.mui.MuiPickerHead
import com.nuvio.tv.livetv.mui.MuiPickerHost
import com.nuvio.tv.livetv.mui.MuiPickerOption
import com.nuvio.tv.livetv.mui.MuiPickerSection
import com.nuvio.tv.livetv.mui.MuiPickerStream
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.displayStatus
import com.nuvio.tv.livetv.sports.SportsBadge
import com.nuvio.tv.livetv.sports.SportsWatchFilter
import com.nuvio.tv.livetv.sports.SportsWatchGame
import com.nuvio.tv.livetv.sports.SportsWatchRow
import com.nuvio.tv.livetv.sports.StripGameCard
import com.nuvio.tv.livetv.ui.ChannelLogo
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTextField
import com.nuvio.tv.livetv.ui.ModernLook
import com.nuvio.tv.livetv.ui.liveCellColors
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.livetv.ui.LONG_PRESS_MS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nuvio.tv.ui.util.tryRequestFocus

/*
 * The Multiview pickers. They float over the video in the play bar's glass, like the Multiview
 * bar, but work like overlay mode: groups first, then a list down the side (number, logo, name,
 * what's on now with its progress), OK plays in the pane; Sports lists the games as cards.
 * The panel sits on the side away from the pane being filled, so that pane stays in view.
 * The highlight is a cursor (one real focus target per list), like overlay mode's lists.
 */

private val PickerWidth = 330.dp

/** The Modern Interface's panel width (the board's 440, at the design's 1280 width). */
private val MODERN_PICKER_WIDTH = 440.dp
private val RowShape = RoundedCornerShape(8.dp)

/** True when [key] is one of the remote keys the pickers handle themselves. */
private fun isPickerKey(key: Key): Boolean =
    key == Key.DirectionUp || key == Key.DirectionDown || key == Key.DirectionLeft ||
        key == Key.DirectionRight || key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

private fun isPickerOk(key: Key): Boolean = key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

/** Brings the cursor row fully on screen: the list moves only when the row isn't wholly visible. */
private suspend fun androidx.compose.foundation.lazy.LazyListState.keepRowVisible(index: Int) {
    val info = layoutInfo
    val full = info.visibleItemsInfo.filter { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
    if (full.isEmpty()) return
    val first = full.first().index
    val last = full.last().index
    if (index < first) scrollToItem((index - 1).coerceAtLeast(0))
    else if (index > last) scrollToItem((index - (last - first)).coerceAtLeast(0))
}

/** One line of the channel tree: a playlist's heading, one of its groups, or a channel inside the open group. */
private sealed interface TreeItem {
    val key: String
    class Head(val sourceId: String, val name: String, val count: Int, val collapsed: Boolean) : TreeItem {
        override val key get() = "h:$sourceId"
    }
    class Group(val id: String, val title: String, val count: Int, val isOpen: Boolean) : TreeItem {
        override val key get() = "g:$id"
    }
    class Channel(val option: MultiviewChannelOption) : TreeItem {
        override val key get() = "c:${option.key}"
    }
}

/** The "All channels" row's id in the tree (and in the remembered group). */
private const val ALL_GROUP = "__all__"

/** One line of the Sports list: a section's title, or a game under it. */
private sealed interface PanelItem {
    class Title(val key: String, val text: String) : PanelItem
    class Game(val game: SportsWatchGame, val rowKey: String) : PanelItem
}

/**
 * The side panel for filling a pane. Top: Channels / Sports tabs, then Search, Clear and Retry.
 * Channels are one list: each playlist is a heading that folds away (remembered), its groups sit
 * under it, and OK on a group opens its channels right underneath (one group open at a time).
 * Sports lists the games as the same cards the Sports page uses; holding OK on one offers its other
 * streams or its page in the Sports hub. The whole list is one focus target with a cursor (like
 * overlay mode's lists).
 */
@Composable
internal fun MultiviewChannelPicker(
    state: MultiviewState,
    paneId: Int,
    dockRight: Boolean,
    optionsSource: List<LiveChannel>,
    groups: List<MultiviewGroup>,
    channelsIn: suspend (String?) -> List<MultiviewChannelOption>,
    group: String?,
    onGroup: (String?) -> Unit,
    sportsMode: Boolean,
    onSportsMode: (Boolean) -> Unit,
    rows: List<SportsWatchRow>,
    /** Chips over the games: My Sports, All Events, Live Now and each sport on now. */
    filters: List<SportsWatchFilter>,
    /** The chip the list is showing now (null: a Sports page filter the chips don't offer). */
    filterKey: String?,
    onFilter: (String) -> Unit,
    /** The games are still being fetched and matched to channels (the first time Sports is used). */
    loadingGames: Boolean,
    selectedEventId: String?,
    hideScores: Boolean,
    onGame: (SportsWatchGame) -> Boolean,
    /** A game the cursor rests on: its add-on streams are looked for, so they're there when it's picked. */
    onGameFocus: (SportsWatchGame) -> Unit = {},
    onPlayGame: (SportsWatchGame) -> Boolean,
    onStream: (SportsWatchGame, String) -> Unit,
    /** Hold OK on a game: its page in the Sports hub (Back there comes back to this panel). */
    onGameInfo: (SportsWatchGame) -> Unit,
    /** Coming back from that page: the cursor starts on this game. */
    startGameId: String?,
    panelBackground: String,
    nowOn: suspend (Collection<String>) -> Map<String, EpgProgram>,
    onSelect: (MultiviewChannelOption) -> Unit,
    onClear: () -> Unit,
    onRetry: () -> Unit,
    onMakePrimary: (() -> Unit)?,
    onClose: () -> Unit,
    /** "Keep list open when changing channel": picking something new fills the pane and the panel stays. */
    keepOpen: Boolean = false,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val selectedPane = state.panes.firstOrNull { it.id == paneId }
    // The panel closes after a pick unless the list is kept open and it put something new in the pane.
    fun closeAfterStream(channelKey: String) { if (!keepOpen || channelKey == selectedPane?.channelKey) onClose() }
    val logos by produceState(emptyMap<String, String>(), optionsSource) {
        value = withContext(Dispatchers.Default) {
            buildMap {
                optionsSource.forEachIndexed { i, c ->
                    if (i % 256 == 0) ensureActive()
                    c.logo?.takeIf { it.isNotBlank() }?.let { put(c.key, it) }
                }
            }
        }
    }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    // Playlists folded away (remembered between visits), and the one group that's open.
    var collapsed by remember { mutableStateOf(MultiviewCollapseMemory.load(context.applicationContext)) }
    var openId by remember { mutableStateOf(group?.takeIf { it == ALL_GROUP || groups.any { g -> g.id == it } }) }
    // The open group's channels in the guide's order (your "Reorder channels" first), tagged with the group they're for.
    val openChannels by produceState(null as Pair<String?, List<MultiviewChannelOption>>?, openId, groups, optionsSource) {
        val id = openId
        value = if (id == null) null else id to channelsIn(id.takeIf { it != ALL_GROUP })
    }
    val everything by produceState(emptyList<MultiviewChannelOption>(), searching, optionsSource) {
        value = if (searching) channelsIn(null) else emptyList()
    }
    val results by produceState(emptyList<MultiviewChannelOption>(), everything, searching, query) {
        value = if (searching) searchMultiviewChannels(everything, query, 5000) else emptyList()
    }
    val paneOf = remember(state.panes) {
        buildMap { state.panes.forEach { pane -> pane.channelKey?.let { k -> if (k !in this) put(k, pane.id) } } }
    }
    val paneKeys = remember(state.panes) { state.panes.map { it.channelKey } }

    // The tree: All channels, your own groups, then each playlist with its groups; the open group's channels under it.
    val tree = remember(groups, collapsed, openId, openChannels, optionsSource.size) {
        val loaded = openChannels?.takeIf { it.first == openId }?.second.orEmpty()
        buildList<TreeItem> {
            fun addGroup(id: String, title: String, count: Int) {
                val nowOpen = openId == id
                add(TreeItem.Group(id, title, count, nowOpen))
                if (nowOpen) loaded.forEach { add(TreeItem.Channel(it)) }
            }
            addGroup(ALL_GROUP, context.getString(R.string.iptv_multiview_all_channels), optionsSource.size)
            groups.filter { it.sourceId == null }.forEach { addGroup(it.id, it.title, it.count) }
            val byList = LinkedHashMap<String, MutableList<MultiviewGroup>>()
            groups.filter { it.sourceId != null }.forEach { byList.getOrPut(it.sourceId!!) { ArrayList() }.add(it) }
            byList.forEach { (sourceId, list) ->
                val folded = sourceId in collapsed
                add(TreeItem.Head(sourceId, list.first().sourceName ?: context.getString(R.string.iptv_od_playlist), list.size, folded))
                if (!folded) list.forEach { addGroup(it.id, it.title, it.count) }
            }
        }
    }

    var index by remember { mutableIntStateOf(0) }
    var placed by remember { mutableStateOf(false) }
    var focusKey by remember { mutableStateOf<String?>(null) }
    var searchIndex by remember { mutableIntStateOf(0) }
    var hasFocus by remember { mutableStateOf(false) }
    val treeState = rememberLazyListState()
    val searchState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val listFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    /** The first of Search / Clear (the top row's buttons), where Up from the list goes. */
    val actionFocus = remember { FocusRequester() }
    val tabFocus = remember { FocusRequester() }
    val hasChannel = selectedPane?.channelKey != null
    val failed = selectedPane?.error != null
    val showActions = searching || !sportsMode || hasChannel || failed
    // The filter chips sit under the buttons while the games list is showing.
    val filterFocus = remember { FocusRequester() }
    var filterJump by remember { mutableStateOf(false) }

    // Sports: the games under their section titles, a cursor over the games, and one game's streams.
    val items = remember(rows) {
        buildList<PanelItem> {
            rows.forEach { row ->
                if (row.games.isNotEmpty()) {
                    add(PanelItem.Title(row.key, row.title))
                    row.games.forEach { add(PanelItem.Game(it, row.key)) }
                }
            }
        }
    }
    val gameAt = remember(items) { items.indices.filter { items[it] is PanelItem.Game } }
    val sportsState = rememberLazyListState()
    var gameCursor by remember { mutableIntStateOf(0) }
    var gamePlaced by remember { mutableStateOf(false) }
    var streamOpenGame by remember { mutableStateOf<SportsWatchGame?>(null) }
    // The open game as the list has it now: add-on streams found after it was opened show too.
    val streamsGame: SportsWatchGame? = streamOpenGame?.let { g ->
        rows.firstNotNullOfOrNull { r -> r.games.firstOrNull { it.event.id == g.event.id } } ?: g
    }
    var streamIndex by remember { mutableIntStateOf(0) }
    val streamState = rememberLazyListState()
    val streams = streamsGame?.channels.orEmpty().distinctBy { it.channel.key }
    // Hold OK on a game: a short menu (change stream, or its page in the Sports hub).
    var optionsGame by remember { mutableStateOf<SportsWatchGame?>(null) }
    var optionIndex by remember { mutableIntStateOf(0) }
    val okHeld = remember { booleanArrayOf(false) }
    val holdJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }

    // What's on now, read only for the rows on screen (and a few below), once scrolling pauses.
    val shows = remember { mutableStateMapOf<String, EpgProgram>() }
    val windowKeys by remember(tree, results, searching) {
        derivedStateOf {
            if (searching) {
                val from = searchState.firstVisibleItemIndex.coerceIn(0, results.size)
                results.subList(from, (from + 16).coerceAtMost(results.size)).map { it.key }
            } else {
                val from = treeState.firstVisibleItemIndex.coerceIn(0, tree.size)
                tree.subList(from, (from + 16).coerceAtMost(tree.size)).mapNotNull { (it as? TreeItem.Channel)?.option?.key }
            }
        }
    }
    LaunchedEffect(windowKeys, sportsMode) {
        if (sportsMode) return@LaunchedEffect
        delay(150L)
        val missing = windowKeys.filter { it !in shows }
        if (missing.isNotEmpty()) shows.putAll(nowOn(missing))
    }
    val now = remember { System.currentTimeMillis() }

    LaunchedEffect(tree) {
        val moveTo = focusKey
        if (moveTo != null) {
            focusKey = null
            tree.indexOfFirst { it.key == moveTo }.takeIf { it >= 0 }?.let { index = it }
        } else if (!placed) {
            // Opening: the channel already in this pane if its group is open, else the open group, else the top.
            val loaded = openId == null || openChannels?.first == openId
            if (!loaded) return@LaunchedEffect
            placed = true
            val at = tree.indexOfFirst { it is TreeItem.Channel && it.option.key == selectedPane?.channelKey }.takeIf { it >= 0 }
                ?: tree.indexOfFirst { it is TreeItem.Group && it.id == openId }.takeIf { it >= 0 }
                ?: 0
            index = at
            treeState.scrollToItem((at - 2).coerceAtLeast(0))
        } else index = index.coerceIn(0, (tree.size - 1).coerceAtLeast(0))
    }
    LaunchedEffect(results) { searchIndex = searchIndex.coerceIn(0, (results.size - 1).coerceAtLeast(0)) }
    LaunchedEffect(query) {
        searchIndex = 0
        searchState.scrollToItem(0)
    }
    LaunchedEffect(items) {
        if (filterJump) {
            // A new filter: the list starts at the top.
            filterJump = false
            gameCursor = 0
            sportsState.scrollToItem(0)
            return@LaunchedEffect
        }
        if (gameAt.isEmpty()) return@LaunchedEffect
        if (!gamePlaced) {
            gamePlaced = true
            val target = items.indexOfFirst { it is PanelItem.Game && it.game.event.id == startGameId }.takeIf { it >= 0 }
                ?: items.indexOfFirst { it is PanelItem.Game && it.game.event.id == selectedEventId }.takeIf { it >= 0 }
                ?: items.indexOfFirst { it is PanelItem.Game && it.game.channels.any { m -> m.channel.key == selectedPane?.channelKey } }.takeIf { it >= 0 }
                ?: items.indexOfFirst { it is PanelItem.Game && it.game.channels.isNotEmpty() }.takeIf { it >= 0 }
                ?: gameAt.first()
            gameCursor = gameAt.indexOf(target).coerceAtLeast(0)
            sportsState.scrollToItem((target - 1).coerceAtLeast(0))
        } else gameCursor = gameCursor.coerceIn(0, gameAt.lastIndex)
    }
    LaunchedEffect(index) { treeState.keepRowVisible(index) }
    LaunchedEffect(searchIndex) { searchState.keepRowVisible(searchIndex) }
    LaunchedEffect(gameCursor, gameAt) {
        val at = gameAt.getOrNull(gameCursor) ?: return@LaunchedEffect
        // Moving up to a section's first game shows its title too.
        sportsState.keepRowVisible(if (items.getOrNull(at - 1) is PanelItem.Title) at - 1 else at)
    }
    val restingGameId = if (sportsMode) (items.getOrNull(gameAt.getOrNull(gameCursor) ?: -1) as? PanelItem.Game)?.game?.event?.id else null
    LaunchedEffect(restingGameId) {
        val id = restingGameId ?: return@LaunchedEffect
        delay(600L)
        (items.getOrNull(gameAt.getOrNull(gameCursor) ?: -1) as? PanelItem.Game)?.game
            ?.takeIf { it.event.id == id }?.let(onGameFocus)
    }
    LaunchedEffect(streamIndex) { streamState.keepRowVisible(streamIndex) }
    LaunchedEffect(Unit) {
        delay(60L)
        runCatching { listFocus.requestFocus() }
    }

    val filtersShown = sportsMode && !searching && optionsGame == null && streamsGame == null && filters.isNotEmpty()
    fun upFromList() {
        runCatching {
            (if (searching) fieldFocus else if (filtersShown) filterFocus else if (showActions) actionFocus else tabFocus).requestFocus()
        }
    }
    fun pickFilter(key: String) {
        if (key == filterKey) {
            runCatching { listFocus.requestFocus() }
            return
        }
        filterJump = true
        gameCursor = 0
        onFilter(key)
        scope.launch {
            sportsState.scrollToItem(0)
            // The new list normally arrives well within this; a later update mustn't jump to the top.
            delay(3_000L)
            filterJump = false
        }
        runCatching { listFocus.requestFocus() }
    }
    fun openSearch() {
        searching = true
    }
    fun closeSearch() {
        query = ""
        searching = false
        scope.launch {
            delay(60L)
            runCatching { actionFocus.requestFocus() }
        }
    }
    fun toggleList(head: TreeItem.Head) {
        val next = if (head.collapsed) collapsed - head.sourceId else collapsed + head.sourceId
        collapsed = next
        MultiviewCollapseMemory.save(context.applicationContext, next)
        focusKey = head.key
    }
    fun toggleGroup(g: TreeItem.Group) {
        openId = if (g.isOpen) null else g.id
        if (!g.isOpen) onGroup(g.id)
        // The row stays under the cursor even though a group above it may fold shut.
        focusKey = g.key
    }
    fun playGame(game: SportsWatchGame) {
        if (game.channels.isEmpty()) {
            com.nuvio.tv.livetv.record.LiveTvNotice.show(
                context.getString(R.string.iptv_multiview_no_matched_channel))
        } else {
            val already = game.event.id == selectedEventId
            if (onPlayGame(game)) { if (!keepOpen || already) onClose() }
            else com.nuvio.tv.livetv.record.LiveTvNotice.show(
                context.getString(R.string.iptv_multiview_no_available_stream))
        }
    }
    fun openStreams(game: SportsWatchGame) {
        if (game.channels.isNotEmpty() && onGame(game)) {
            streamOpenGame = game
            streamIndex = game.channels.distinctBy { it.channel.key }
                .indexOfFirst { it.channel.key == selectedPane?.channelKey }.coerceAtLeast(0)
        } else com.nuvio.tv.livetv.record.LiveTvNotice.show(context.getString(R.string.iptv_multiview_no_other_streams))
    }
    fun back() {
        when {
            searching -> closeSearch()
            sportsMode && optionsGame != null -> optionsGame = null
            sportsMode && streamsGame != null -> streamOpenGame = null
            else -> onClose()
        }
    }

    val title = when {
        searching -> stringResource(R.string.remote_action_search)
        sportsMode && optionsGame != null -> optionsGame?.event?.title ?: stringResource(R.string.iptv_panel_game)
        sportsMode -> streamsGame?.event?.title?.let { stringResource(R.string.iptv_multiview_other_streams) } ?: stringResource(R.string.iptv_player_games)
        else -> stringResource(R.string.home_rows_channels_title)
    }
    val hint = when {
        searching -> stringResource(R.string.iptv_multiview_hint_search, paneId + 1)
        sportsMode && optionsGame != null -> stringResource(R.string.iptv_multiview_hint_choose)
        sportsMode && streamsGame != null -> stringResource(R.string.iptv_multiview_hint_stream, paneId + 1)
        sportsMode -> stringResource(R.string.iptv_multiview_hint_games, paneId + 1)
        else -> stringResource(R.string.iptv_multiview_hint_channels, paneId + 1)
    }

    Dialog(
        onDismissRequest = ::back,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val modern = ModernLook.on
        // Modern Interface: the same panel at the design's width and look; everything inside works the same.
        val host: @Composable (@Composable () -> Unit) -> Unit = { body -> if (modern) MuiPickerHost(body) else body() }
        host {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.15f))) {
            Column(
                Modifier.align(if (dockRight) Alignment.CenterEnd else Alignment.CenterStart)
                    .fillMaxHeight()
                    .then(if (modern) Modifier.padding(start = 16.dp, end = 16.dp, top = 80.dp, bottom = 16.dp).width(MODERN_PICKER_WIDTH)
                          else Modifier.padding(10.dp).width(PickerWidth))
                    .multiviewPanel(panelBackground)
            ) {
                // The design's panel starts with the tabs; the pane and title show only inside a game's menus and the search.
                if (!modern || searching || (sportsMode && (optionsGame != null || streamsGame != null))) {
                    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 4.dp)) {
                        if (modern) {
                            MuiText(stringResource(R.string.iptv_multiview_pane, paneId + 1), size = 11, color = Mui.Dim)
                            MuiText(title, size = 17, strong = true)
                        } else {
                            LiveText(stringResource(R.string.iptv_multiview_pane, paneId + 1), size = 10.sp, color = NuvioTheme.colors.TextSecondary)
                            LiveText(title, size = 17.sp, weight = FontWeight.SemiBold)
                        }
                    }
                } else Box(Modifier.height(16.dp))
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = if (modern) 16.dp else 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(if (modern) 10.dp else 6.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth()
                            .onPreviewKeyEvent { event ->
                                if (event.key == Key.DirectionDown) {
                                    // Down goes to the buttons under the tabs (from either tab), or to the list when there are none.
                                    if (event.type == KeyEventType.KeyDown) {
                                        val target = when {
                                            searching -> fieldFocus
                                            showActions -> actionFocus
                                            filtersShown -> filterFocus
                                            else -> listFocus
                                        }
                                        if (!target.tryRequestFocus()) runCatching { listFocus.requestFocus() }
                                    }
                                    true
                                } else false
                            },
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MultiviewChip(
                            if (modern) stringResource(R.string.mui_live_tv) else stringResource(R.string.home_rows_channels_title),
                            Modifier.weight(1f).then(if (!sportsMode) Modifier.focusRequester(tabFocus) else Modifier),
                            selected = !sportsMode, center = true
                        ) {
                            if (searching) closeSearch()
                            onSportsMode(false)
                        }
                        MultiviewChip(
                            stringResource(R.string.remote_screen_sports),
                            Modifier.weight(1f).then(if (sportsMode) Modifier.focusRequester(tabFocus) else Modifier),
                            selected = sportsMode, icon = Icons.Default.SportsSoccer, center = true
                        ) {
                            if (searching) closeSearch()
                            onSportsMode(true)
                        }
                    }
                    if (searching) {
                        Row(
                            Modifier.fillMaxWidth()
                                .onPreviewKeyEvent { event ->
                                    if (event.key == Key.DirectionDown) {
                                        if (event.type == KeyEventType.KeyDown) runCatching { listFocus.requestFocus() }
                                        true
                                    } else false
                                },
                            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.weight(1f)) {
                                LiveTextField(
                                    value = query, onValueChange = { query = it }, hint = stringResource(R.string.iptv_guide_search_channels),
                                    focusRequester = fieldFocus,
                                    onDone = { if (results.isNotEmpty()) runCatching { listFocus.requestFocus() } }
                                )
                            }
                            MultiviewChip(stringResource(R.string.iptv_settings_done), onClick = ::closeSearch)
                        }
                        LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }
                    } else if (showActions) {
                        Row(
                            Modifier.fillMaxWidth()
                                .onPreviewKeyEvent { event ->
                                    if (event.key == Key.DirectionDown) {
                                        if (event.type == KeyEventType.KeyDown) {
                                            runCatching { (if (filtersShown) filterFocus else listFocus).requestFocus() }
                                        }
                                        true
                                    } else false
                                },
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (!sportsMode) {
                                MultiviewChip(
                                    stringResource(R.string.remote_action_search),
                                    Modifier.weight(1f).focusRequester(actionFocus),
                                    icon = Icons.Default.Search, center = true, onClick = ::openSearch
                                )
                            }
                            if (hasChannel || failed) {
                                MultiviewChip(
                                    stringResource(R.string.action_clear),
                                    if (sportsMode) Modifier.focusRequester(actionFocus) else Modifier,
                                    icon = Icons.Default.Close, onClick = onClear
                                )
                            }
                            if (failed) MultiviewChip(stringResource(R.string.action_retry), icon = Icons.Default.Refresh, onClick = onRetry)
                            if (onMakePrimary != null) MultiviewChip(stringResource(R.string.iptv_multiview_make_primary), onClick = onMakePrimary)
                        }
                    }
                    if (filtersShown) {
                        // Up goes back to the buttons (or the tabs), Down to the games; Left/Right move along.
                        val chipKey = filterKey?.takeIf { k -> filters.any { it.key == k } } ?: filters.first().key
                        val chipState = rememberLazyListState()
                        LaunchedEffect(chipKey, filters) {
                            val at = filters.indexOfFirst { it.key == chipKey }
                            if (at > 0) chipState.scrollToItem((at - 1).coerceAtLeast(0))
                        }
                        LazyRow(
                            Modifier.fillMaxWidth()
                                .onPreviewKeyEvent { event ->
                                    when (event.key) {
                                        Key.DirectionDown -> {
                                            if (event.type == KeyEventType.KeyDown) runCatching { listFocus.requestFocus() }
                                            true
                                        }
                                        Key.DirectionUp -> {
                                            if (event.type == KeyEventType.KeyDown) {
                                                runCatching { (if (showActions) actionFocus else tabFocus).requestFocus() }
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                },
                            state = chipState,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp)
                        ) {
                            itemsIndexed(filters, key = { _, f -> f.key }) { _, f ->
                                MultiviewChip(
                                    "${f.icon}  ${f.label}",
                                    if (f.key == chipKey) Modifier.focusRequester(filterFocus) else Modifier,
                                    selected = f.key == filterKey, subtle = true
                                ) { pickFilter(f.key) }
                            }
                        }
                    }
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .onPreviewKeyEvent { event ->
                            if (!isPickerKey(event.key)) return@onPreviewKeyEvent false
                            val down = event.type == KeyEventType.KeyDown
                            val ok = isPickerOk(event.key)
                            when {
                                sportsMode && optionsGame != null -> if (down) when {
                                    event.key == Key.DirectionDown -> { if (optionIndex < 1) optionIndex++ }
                                    event.key == Key.DirectionUp -> { if (optionIndex > 0) optionIndex-- else upFromList() }
                                    event.key == Key.DirectionLeft -> optionsGame = null
                                    // The OK that opened this menu may still be held: its repeats don't choose.
                                    ok && event.nativeKeyEvent.repeatCount == 0 -> optionsGame?.let { g -> if (optionIndex == 0) { optionsGame = null; openStreams(g) } else onGameInfo(g) }
                                }
                                sportsMode && streamsGame != null -> if (down) when {
                                    event.key == Key.DirectionDown -> { if (streamIndex < streams.lastIndex) streamIndex++ }
                                    event.key == Key.DirectionUp -> { if (streamIndex > 0) streamIndex-- else upFromList() }
                                    event.key == Key.DirectionLeft -> streamOpenGame = null
                                    ok && event.nativeKeyEvent.repeatCount == 0 -> streams.getOrNull(streamIndex)?.let { m ->
                                        streamsGame?.let { g -> val k = m.channel.key; closeAfterStream(k); onStream(g, k) }
                                    }
                                }
                                sportsMode -> {
                                    val game = (items.getOrNull(gameAt.getOrNull(gameCursor) ?: -1) as? PanelItem.Game)?.game
                                    when {
                                        ok -> {
                                            // Hold OK: more options for the game; a quick press plays it. Timed, not
                                            // only by key repeats: some remotes (HDMI-CEC) send none while OK is held.
                                            fun openOptions() {
                                                okHeld[0] = false
                                                holdJob[0]?.cancel()
                                                game?.let { optionsGame = it; optionIndex = 0 }
                                            }
                                            if (down) {
                                                if (event.nativeKeyEvent.repeatCount == 0) {
                                                    okHeld[0] = true
                                                    holdJob[0]?.cancel()
                                                    holdJob[0] = scope.launch {
                                                        delay(LONG_PRESS_MS)
                                                        if (okHeld[0]) openOptions()
                                                    }
                                                } else if (okHeld[0]) openOptions()
                                            } else if (okHeld[0]) {
                                                okHeld[0] = false
                                                holdJob[0]?.cancel()
                                                game?.let(::playGame)
                                            }
                                        }
                                        !down -> Unit
                                        event.key == Key.DirectionDown -> { if (gameCursor < gameAt.lastIndex) gameCursor++ }
                                        event.key == Key.DirectionUp -> { if (gameCursor > 0) gameCursor-- else upFromList() }
                                        // Left: back to the top of the list, then up to the tabs.
                                        event.key == Key.DirectionLeft -> if (event.nativeKeyEvent.repeatCount == 0) {
                                            if (gameCursor > 0) gameCursor = 0 else upFromList()
                                        }
                                    }
                                }
                                !down -> Unit
                                searching -> when {
                                    event.key == Key.DirectionDown -> { if (searchIndex < results.lastIndex) searchIndex++ }
                                    event.key == Key.DirectionUp -> { if (searchIndex > 0) searchIndex-- else upFromList() }
                                    ok -> results.getOrNull(searchIndex)?.let(onSelect)
                                }
                                else -> {
                                    val item = tree.getOrNull(index)
                                    when {
                                        event.key == Key.DirectionDown -> { if (index < tree.lastIndex) index++ }
                                        event.key == Key.DirectionUp -> { if (index > 0) index-- else upFromList() }
                                        // Left folds a playlist or group shut; on a channel it goes back to its group.
                                        // With nothing to fold: back to the top of the list, then up to the tabs.
                                        event.key == Key.DirectionLeft -> {
                                            val folded = when (item) {
                                                is TreeItem.Head -> if (!item.collapsed) { toggleList(item); true } else false
                                                is TreeItem.Group -> if (item.isOpen) { toggleGroup(item); true } else false
                                                is TreeItem.Channel -> tree.subList(0, index.coerceIn(0, tree.size)).indexOfLast { it is TreeItem.Group && it.isOpen }
                                                    .takeIf { it >= 0 }?.let { index = it; true } ?: false
                                                null -> false
                                            }
                                            if (!folded && event.nativeKeyEvent.repeatCount == 0) {
                                                if (index > 0) index = 0 else upFromList()
                                            }
                                        }
                                        event.key == Key.DirectionRight -> when (item) {
                                            is TreeItem.Head -> if (item.collapsed) toggleList(item)
                                            is TreeItem.Group -> if (!item.isOpen) toggleGroup(item)
                                            else -> Unit
                                        }
                                        ok -> when (item) {
                                            is TreeItem.Head -> toggleList(item)
                                            is TreeItem.Group -> toggleGroup(item)
                                            is TreeItem.Channel -> onSelect(item.option)
                                            null -> Unit
                                        }
                                    }
                                }
                            }
                            true
                        }
                        .onFocusChanged { hasFocus = it.hasFocus }
                        .focusRequester(listFocus)
                        .focusable()
                ) {
                    when {
                        sportsMode && optionsGame != null -> Column(Modifier.fillMaxSize().padding(vertical = 4.dp)) {
                            PickerOptionRow(stringResource(R.string.iptv_multiview_change_stream), stringResource(R.string.iptv_multiview_change_stream_hint), optionIndex == 0, hasFocus) {
                                optionsGame?.let { g -> optionsGame = null; openStreams(g) }
                            }
                            PickerOptionRow(stringResource(R.string.iptv_multiview_view_sports_hub), stringResource(R.string.iptv_multiview_view_sports_hub_hint), optionIndex == 1, hasFocus) {
                                optionsGame?.let(onGameInfo)
                            }
                        }
                        sportsMode && streamsGame != null -> {
                            if (streams.isEmpty()) {
                                LiveText(stringResource(R.string.iptv_multiview_no_streams_available), Modifier.padding(18.dp),
                                    color = NuvioTheme.colors.TextSecondary, maxLines = 3)
                            } else LazyColumn(state = streamState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
                                itemsIndexed(streams, key = { _, m -> m.channel.key }) { i, match ->
                                    PickerStreamRow(
                                        match = match,
                                        selected = i == streamIndex,
                                        active = hasFocus,
                                        playing = match.channel.key == selectedPane?.channelKey,
                                        best = i == 0,
                                        onClick = { streamsGame?.let { g -> val k = match.channel.key; closeAfterStream(k); onStream(g, k) } },
                                    )
                                }
                            }
                        }
                        sportsMode -> {
                            if (gameAt.isEmpty()) {
                                Column(Modifier.padding(18.dp)) {
                                    if (loadingGames) {
                                        LiveText(stringResource(R.string.iptv_multiview_loading_games), size = 15.sp, weight = FontWeight.SemiBold)
                                        LiveText(stringResource(R.string.iptv_multiview_loading_games_hint),
                                            size = 12.sp, color = NuvioTheme.colors.TextSecondary, maxLines = 4)
                                    } else {
                                        LiveText(stringResource(R.string.iptv_multiview_no_live_games), size = 15.sp, weight = FontWeight.SemiBold)
                                        LiveText(stringResource(R.string.iptv_multiview_no_live_games_hint),
                                            size = 12.sp, color = NuvioTheme.colors.TextSecondary, maxLines = 3)
                                    }
                                }
                            } else LazyColumn(state = sportsState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
                                itemsIndexed(items, key = { _, item ->
                                    // A game can sit in more than one section: each line needs its own id.
                                    when (item) { is PanelItem.Title -> "t:${item.key}"; is PanelItem.Game -> "g:${item.rowKey}:${item.game.event.id}" }
                                }) { i, item ->
                                    when (item) {
                                        is PanelItem.Title -> if (modern) MuiPickerSection(item.text) else LiveText(
                                            item.text, Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 3.dp),
                                            size = 12.sp, weight = FontWeight.SemiBold, color = NuvioTheme.colors.TextSecondary
                                        )
                                        is PanelItem.Game -> if (modern) PickerGameRow(
                                            game = item.game,
                                            selected = item.game.event.id == selectedEventId,
                                            paneChannelKeys = paneKeys,
                                            focusedPane = paneId,
                                            hideScores = hideScores,
                                            on = hasFocus && gameAt.getOrNull(gameCursor) == i,
                                            onClick = { gameCursor = gameAt.indexOf(i).coerceAtLeast(0); playGame(item.game) },
                                            onLongClick = { gameCursor = gameAt.indexOf(i).coerceAtLeast(0); optionsGame = item.game; optionIndex = 0 },
                                        ) else StripGameCard(
                                            game = item.game,
                                            selected = item.game.event.id == selectedEventId,
                                            paneChannelKeys = paneKeys,
                                            focusedPane = paneId,
                                            hideScores = hideScores,
                                            onClick = { gameCursor = gameAt.indexOf(i).coerceAtLeast(0); playGame(item.game) },
                                            onLongClick = { gameCursor = gameAt.indexOf(i).coerceAtLeast(0); optionsGame = item.game; optionIndex = 0 },
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            cursorOn = hasFocus && gameAt.getOrNull(gameCursor) == i,
                                            cardHeight = 108.dp,
                                        )
                                    }
                                }
                            }
                        }
                        searching -> {
                            if (results.isEmpty()) LiveText(
                                if (optionsSource.isEmpty()) stringResource(R.string.iptv_multiview_no_channels) else stringResource(R.string.iptv_multiview_no_matching_channels),
                                Modifier.padding(18.dp), color = NuvioTheme.colors.TextSecondary, maxLines = 3
                            ) else LazyColumn(state = searchState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
                                itemsIndexed(results, key = { _, option -> option.key }) { i, option ->
                                    PickerChannelRow(
                                        option = option,
                                        logo = logos[option.key],
                                        show = shows[option.key],
                                        now = now,
                                        selected = i == searchIndex,
                                        active = hasFocus,
                                        playingHere = selectedPane?.channelKey == option.key,
                                        otherPane = paneOf[option.key]?.takeIf { it != paneId },
                                        onClick = { onSelect(option) },
                                    )
                                }
                            }
                        }
                        optionsSource.isEmpty() -> LiveText(
                            stringResource(R.string.iptv_multiview_no_channels),
                            Modifier.padding(18.dp), color = NuvioTheme.colors.TextSecondary, maxLines = 3
                        )
                        else -> LazyColumn(state = treeState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
                            itemsIndexed(tree, key = { _, item -> item.key }) { i, item ->
                                when (item) {
                                    is TreeItem.Head -> PickerHeadRow(item.name, item.count, item.collapsed, i == index, hasFocus) { toggleList(item) }
                                    is TreeItem.Group -> PickerGroupRow(item.title, item.count, item.isOpen, i == index, hasFocus) { toggleGroup(item) }
                                    is TreeItem.Channel -> PickerChannelRow(
                                        option = item.option,
                                        logo = logos[item.option.key],
                                        show = shows[item.option.key],
                                        now = now,
                                        selected = i == index,
                                        active = hasFocus,
                                        playingHere = selectedPane?.channelKey == item.option.key,
                                        otherPane = paneOf[item.option.key]?.takeIf { it != paneId },
                                        onClick = { onSelect(item.option) },
                                        indent = 14.dp,
                                    )
                                }
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                    if (modern) MuiText(hint, size = 12, color = Mui.Dim, maxLines = 2)
                    else LiveText(hint, size = 10.sp, color = NuvioTheme.colors.TextSecondary)
                }
            }
        }
        }
    }
}

/** A playlist's heading: its name and how many groups it has, with a fold arrow; OK folds it shut or open. */
@Composable
private fun PickerHeadRow(name: String, count: Int, collapsed: Boolean, selected: Boolean, active: Boolean, onClick: () -> Unit) {
    if (ModernLook.on) { MuiPickerHead(name, count, collapsed, selected && active, onClick); return }
    val colors = liveCellColors(focused = selected && active, idle = if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
    Row(
        Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RowShape).background(colors.background).border(2.dp, colors.border, RowShape)
            .clickable(onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            if (collapsed) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Default.KeyboardArrowDown,
            contentDescription = if (collapsed) stringResource(R.string.iptv_multiview_folded) else stringResource(R.string.layout_open),
            tint = NuvioTheme.colors.TextSecondary, modifier = Modifier.size(18.dp)
        )
        LiveText(name, Modifier.weight(1f), color = NuvioTheme.colors.TextSecondary, size = 12.sp,
            weight = FontWeight.SemiBold, marquee = selected && active)
        LiveText(count.toString(), color = NuvioTheme.colors.TextSecondary, size = 11.sp)
    }
}

/** One choice in a game's long-press menu. */
@Composable
private fun PickerOptionRow(title: String, subtitle: String, selected: Boolean, active: Boolean, onClick: () -> Unit) {
    if (ModernLook.on) { MuiPickerOption(title, subtitle, selected && active, onClick); return }
    val colors = liveCellColors(focused = selected && active, idle = if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
    Column(
        Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 8.dp, vertical = 3.dp)
            .clip(RowShape).background(colors.background).border(2.dp, colors.border, RowShape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        LiveText(title, color = colors.text, size = 15.sp, weight = FontWeight.SemiBold)
        LiveText(subtitle, color = NuvioTheme.colors.TextSecondary, size = 11.sp)
    }
}

/** One stream of a game: its channel's logo and name, the picture quality and source, and what it is. */
@Composable
private fun PickerStreamRow(
    match: ChannelMatch,
    selected: Boolean,
    active: Boolean,
    playing: Boolean,
    best: Boolean,
    onClick: () -> Unit,
) {
    if (ModernLook.on) {
        MuiPickerStream(
            logo = match.channel.logo,
            name = match.channel.name,
            sub = listOfNotNull(match.quality?.takeIf { it.isNotBlank() }, match.channel.sourceName.takeIf { it.isNotBlank() }).joinToString(" · "),
            tag = if (playing) stringResource(R.string.iptv_search_tag_playing) else if (best) stringResource(R.string.iptv_calendar_tag_best_match) else null,
            tagAccent = playing,
            on = selected && active,
            onClick = onClick,
        )
        return
    }
    val colors = liveCellColors(focused = selected && active, idle = if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
    Row(
        Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 8.dp, vertical = 3.dp)
            .clip(RowShape).background(colors.background).border(2.dp, colors.border, RowShape)
            .clickable(onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ChannelLogo(match.channel.logo, backup = match.channel.logoBackup, size = 30.dp)
        Column(Modifier.weight(1f)) {
            LiveText(match.channel.name, color = colors.text, size = 14.sp, weight = FontWeight.SemiBold, marquee = selected && active)
            LiveText(
                listOfNotNull(match.quality?.takeIf { it.isNotBlank() }, match.channel.sourceName.takeIf { it.isNotBlank() }).joinToString(" · "),
                color = NuvioTheme.colors.TextSecondary, size = 11.sp
            )
        }
        if (playing) com.nuvio.tv.livetv.sports.PlayingBadge(text = stringResource(R.string.iptv_search_tag_playing))
        else if (best) SportsBadge(stringResource(R.string.iptv_calendar_tag_best_match), MultiviewNeutralTag, NuvioTheme.colors.TextPrimary)
    }
}

/** One channel row, like overlay mode's: number, logo, name, what's on now (accent) and its progress. */
@Composable
private fun PickerChannelRow(
    option: MultiviewChannelOption,
    logo: String?,
    show: EpgProgram?,
    now: Long,
    selected: Boolean,
    active: Boolean,
    playingHere: Boolean,
    otherPane: Int?,
    onClick: () -> Unit,
    /** Extra space on the left: a channel shown under its group. */
    indent: androidx.compose.ui.unit.Dp = 0.dp,
) {
    if (ModernLook.on) {
        val use24h = android.text.format.DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current)
        val inPane = playingHere || otherPane != null
        MuiPickerChannel(
            number = option.number.toString(),
            logo = logo,
            title = option.title,
            line = when {
                playingHere -> stringResource(R.string.iptv_multiview_playing_here)
                otherPane != null -> stringResource(R.string.mmv_playing_in_pane, otherPane + 1)
                show != null -> show.title + " · " + multiviewShowTimes(show, use24h)
                else -> stringResource(R.string.iptv_guide_no_program_info)
            },
            lineAccent = inPane,
            progress = show?.progress(now),
            playingHere = playingHere,
            tint = inPane,
            on = selected && active,
            indent = indent,
            onClick = onClick,
        )
        return
    }
    val colors = liveCellColors(focused = selected && active, idle = if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
    val accent = NuvioTheme.colors.Secondary
    Row(
        Modifier.fillMaxWidth().height(62.dp).padding(start = 8.dp + indent, end = 8.dp, top = 3.dp, bottom = 3.dp)
            .clip(RowShape).background(colors.background).border(2.dp, colors.border, RowShape)
            .clickable(onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LiveText(option.number.toString(), modifier = Modifier.width(34.dp), align = TextAlign.End,
            color = NuvioTheme.colors.TextSecondary, size = 13.sp)
        Box(Modifier.width(8.dp))
        ChannelLogo(logo, 30.dp)
        Box(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            LiveText(option.title, color = colors.text, size = 15.sp, marquee = selected && active)
            LiveText(
                show?.title ?: stringResource(R.string.iptv_guide_no_program_info),
                color = if (show == null) NuvioTheme.colors.TextTertiary else accent,
                size = 12.sp, marquee = selected && active
            )
            if (show != null) MultiviewProgress(show.progress(now), Modifier.padding(top = 3.dp))
        }
        when {
            playingHere -> Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.iptv_multiview_playing_here), tint = accent, modifier = Modifier.size(20.dp))
            otherPane != null -> SportsBadge(stringResource(R.string.iptv_multiview_pane_short, otherPane + 1), MultiviewNeutralTag, NuvioTheme.colors.TextPrimary)
        }
    }
}

@Composable
private fun PickerGroupRow(title: String, count: Int, isOpen: Boolean, selected: Boolean, active: Boolean, onClick: () -> Unit) {
    if (ModernLook.on) { MuiPickerGroup(title, count, isOpen, selected && active, onClick); return }
    val colors = liveCellColors(focused = selected && active, idle = if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RowShape).background(colors.background).border(2.dp, colors.border, RowShape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            if (isOpen) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null, tint = colors.text, modifier = Modifier.size(16.dp)
        )
        LiveText(title, Modifier.weight(1f), color = colors.text, size = 15.sp,
            weight = if (isOpen) FontWeight.Bold else FontWeight.Normal, marquee = selected && active)
        LiveText(count.toString(), color = NuvioTheme.colors.TextSecondary, size = 12.sp)
    }
}

/**
 * A game in the Modern look: its title, then the status with the best stream (or the pane it plays in),
 * and the score. Same click and hold as the classic card; the cursor is drawn by the list.
 */
@Composable
private fun PickerGameRow(
    game: SportsWatchGame,
    selected: Boolean,
    paneChannelKeys: List<String?>,
    focusedPane: Int,
    hideScores: Boolean,
    on: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val event = game.event
    val sport = SportsCatalog.league(event.leagueId)?.sport ?: Sport.OTHER
    val sides = event.ordered(sport)
    val streams = game.channels.distinctBy { it.channel.key }
    val assigned = paneChannelKeys.indices.filter { pane -> streams.any { it.channel.key == paneChannelKeys[pane] } }
    val best = streams.firstOrNull { it.channel.key == paneChannelKeys.getOrNull(focusedPane) } ?: streams.firstOrNull()
    val status = when (event.state) {
        GameState.LIVE -> if (!hideScores && event.hasScore) displayStatus(context, event) ?: stringResource(R.string.iptv_sports_status_live) else stringResource(R.string.iptv_sports_status_live)
        GameState.PRE -> stringResource(R.string.iptv_sports_status_starting_soon)
        GameState.POST -> if (hideScores) stringResource(R.string.iptv_sports_status_ended) else displayStatus(context, event) ?: stringResource(R.string.iptv_sports_status_final)
        GameState.OFF -> displayStatus(context, event) ?: stringResource(R.string.iptv_sports_status_unavailable)
    }
    val streamLine = when {
        assigned.isNotEmpty() -> stringResource(R.string.mmv_game_playing_in_pane, assigned.first() + 1)
        best == null -> stringResource(R.string.mmv_no_channel)
        streams.size > 1 -> stringResource(R.string.mmv_best_streams, best.channel.name, streams.size)
        else -> stringResource(R.string.mmv_best_stream, best.channel.name)
    }
    MuiPickerGame(
        title = event.title,
        line = "$status · $streamLine",
        score = if (event.hasScore && !hideScores) sides.joinToString(" – ") { it.score.orEmpty() } else null,
        tint = selected || assigned.isNotEmpty(),
        on = on,
        onClick = onClick,
        onLongClick = onLongClick,
    )
}

// ------------------------------------------------------------------ layouts

internal class MultiviewLayoutChoice(val layout: MultiviewLayout, @StringRes val title: Int, @StringRes val subtitle: Int)

/** The layouts in the order the picker lists them (with the little pictures). */
internal val MULTIVIEW_LAYOUT_CHOICES = listOf(
    MultiviewLayoutChoice(MultiviewLayout.ONE, R.string.iptv_multiview_layout_one_screen, R.string.iptv_multiview_full_screen),
    MultiviewLayoutChoice(MultiviewLayout.TWO, R.string.iptv_multiview_layout_two_screens, R.string.iptv_multiview_layout_side_by_side),
    MultiviewLayoutChoice(MultiviewLayout.TWO_STACKED, R.string.iptv_multiview_layout_two_screens, R.string.iptv_multiview_layout_stacked),
    MultiviewLayoutChoice(MultiviewLayout.THREE, R.string.iptv_multiview_layout_three_screens, R.string.iptv_multiview_layout_two_top_one_wide),
    MultiviewLayoutChoice(MultiviewLayout.THREE_WIDE_TOP, R.string.iptv_multiview_layout_three_screens, R.string.iptv_multiview_layout_one_wide_two_below),
    MultiviewLayoutChoice(MultiviewLayout.THREE_BIG_LEFT, R.string.iptv_multiview_layout_three_screens, R.string.iptv_multiview_layout_big_left),
    MultiviewLayoutChoice(MultiviewLayout.FOUR, R.string.iptv_multiview_layout_four_screens, R.string.iptv_multiview_layout_two_by_two),
    MultiviewLayoutChoice(MultiviewLayout.FOUR_WIDE_TOP, R.string.iptv_multiview_layout_four_screens, R.string.iptv_multiview_layout_one_wide_three_below),
)

@StringRes
internal fun multiviewLayoutTitle(layout: MultiviewLayout): Int =
    MULTIVIEW_LAYOUT_CHOICES.firstOrNull { it.layout == layout }?.title ?: R.string.settings_layout

/** Picks the screen layout: a list with a picture of each, OK applies it. */
@Composable
internal fun MultiviewLayoutPicker(
    current: MultiviewLayout,
    panelBackground: String,
    onPick: (MultiviewLayout) -> Unit,
    onClose: () -> Unit,
) {
    var index by remember { mutableIntStateOf(MULTIVIEW_LAYOUT_CHOICES.indexOfFirst { it.layout == current }.coerceAtLeast(0)) }
    var hasFocus by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(index) { listState.keepRowVisible(index) }
    LaunchedEffect(Unit) {
        delay(60L)
        runCatching { focus.requestFocus() }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.15f))) {
            Column(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(10.dp).width(PickerWidth - 30.dp)
                    .multiviewPanel(panelBackground)
            ) {
                Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 6.dp)) {
                    LiveText(stringResource(R.string.iptv_multiview_kicker), size = 10.sp, color = NuvioTheme.colors.TextSecondary)
                    LiveText(stringResource(R.string.settings_layout), size = 17.sp, weight = FontWeight.SemiBold)
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .onPreviewKeyEvent { event ->
                            if (!isPickerKey(event.key)) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyDown) {
                                when {
                                    event.key == Key.DirectionDown -> { if (index < MULTIVIEW_LAYOUT_CHOICES.lastIndex) index++ }
                                    event.key == Key.DirectionUp -> { if (index > 0) index-- }
                                    isPickerOk(event.key) -> {
                                        onPick(MULTIVIEW_LAYOUT_CHOICES[index].layout)
                                        onClose()
                                    }
                                }
                            }
                            true
                        }
                        .onFocusChanged { hasFocus = it.hasFocus }
                        .focusRequester(focus)
                        .focusable()
                ) {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
                        itemsIndexed(MULTIVIEW_LAYOUT_CHOICES, key = { _, c -> c.layout.name }) { i, choice ->
                            val colors = liveCellColors(focused = i == index && hasFocus,
                                idle = if (i == index) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                            Row(
                                Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 8.dp, vertical = 3.dp)
                                    .clip(RowShape).background(colors.background).border(2.dp, colors.border, RowShape)
                                    .clickable {
                                        onPick(choice.layout)
                                        onClose()
                                    }
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                MultiviewLayoutIcon(choice.layout, Modifier.width(48.dp).height(28.dp), color = colors.text.copy(alpha = 0.85f))
                                Column(Modifier.weight(1f)) {
                                    LiveText(stringResource(choice.title), color = colors.text, size = 15.sp, weight = FontWeight.SemiBold)
                                    LiveText(stringResource(choice.subtitle), color = NuvioTheme.colors.TextSecondary, size = 11.sp)
                                }
                                if (choice.layout == current) SportsBadge(stringResource(R.string.iptv_multiview_current), MultiviewNeutralTag, NuvioTheme.colors.TextPrimary)
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                    LiveText(stringResource(R.string.iptv_multiview_hint_layout), size = 10.sp, color = NuvioTheme.colors.TextSecondary)
                }
            }
        }
    }
}

/** Remembers the layout last used, so Multiview opens the way you left it (a plain preference, not synced). */
internal object MultiviewLayoutMemory {
    private const val FILE = "multiview"
    private const val KEY = "layout"

    fun load(context: android.content.Context): MultiviewLayout? {
        val name = context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).getString(KEY, null) ?: return null
        return MultiviewLayout.entries.firstOrNull { it.name == name }
    }

    fun save(context: android.content.Context, layout: MultiviewLayout) {
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putString(KEY, layout.name).apply()
    }
}

/**
 * How this box did when an HDR pane tried one of the TV's video windows in the grid: "passed"
 * (smooth, picture shown), "failed" (black or choppy — never tried again), or nothing yet.
 * Remembered per box (a plain preference, not synced), so a failed box is not retried every visit.
 */
internal object MultiviewHdrWindowMemory {
    private const val FILE = "multiview"
    private const val KEY = "hdr_grid_window"

    /** True when the trial passed, false when it failed, null when this box has not been tried. */
    fun verdict(context: android.content.Context): Boolean? =
        when (context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).getString(KEY, null)) {
            "passed" -> true
            "failed" -> false
            else -> null
        }

    fun rememberPassed(context: android.content.Context) {
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putString(KEY, "passed").apply()
    }

    fun rememberFailed(context: android.content.Context) {
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putString(KEY, "failed").apply()
    }
}

/** Playlists folded away in the channel list, remembered between visits (a plain preference, not synced). */
internal object MultiviewCollapseMemory {
    private const val FILE = "multiview"
    private const val KEY = "collapsed_playlists"

    fun load(context: android.content.Context): Set<String> =
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).getStringSet(KEY, emptySet())?.toSet() ?: emptySet()

    fun save(context: android.content.Context, collapsed: Set<String>) {
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putStringSet(KEY, collapsed).apply()
    }
}
