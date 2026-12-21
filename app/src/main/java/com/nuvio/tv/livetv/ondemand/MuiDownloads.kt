@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.ondemand

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiActionRound
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.record.muiEpisodeBlock
import com.nuvio.tv.livetv.mui.MuiPill
import com.nuvio.tv.livetv.mui.muiRememberFocus
import com.nuvio.tv.livetv.mui.muiGlowPadding
import com.nuvio.tv.livetv.mui.muiGlowRoom
import com.nuvio.tv.livetv.mui.MuiTopBarHeight
import com.nuvio.tv.livetv.mui.MuiTopRound
import com.nuvio.tv.livetv.mui.MuiProgress
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.MuiTitleHero
import com.nuvio.tv.livetv.record.MuiTitleRow
import com.nuvio.tv.livetv.record.RecordingStorage
import java.util.Locale
import com.nuvio.tv.livetv.mui.MuiTopBarGap
import com.nuvio.tv.livetv.mui.muiTopBarRow

/*
 * The Downloads page in the Modern look (the approved "Downloads" board): the title with All / Movies /
 * Series, the Downloading strip, and a list of titles on the left with, on the right, the highlighted
 * show's episodes or the highlighted movie's details card. What each button does is the classic page's own (PlaylistDownloadsScreen passes it in);
 * this only draws. Waiting and failed downloads show in their title with their status instead of on a
 * separate Queue tab.
 */

internal const val MUI_DL_ALL = 0
internal const val MUI_DL_MOVIES = 1
internal const val MUI_DL_SERIES = 2
/** NuTube (YouTube) videos; the tab shows once one has been downloaded. */
internal const val MUI_DL_VIDEOS = 3
/** Music songs (board T1); the tab shows once a song has been downloaded and Music is on. */
internal const val MUI_DL_MUSIC = 4

/** Title, the All / Movies / Series tabs, where downloads are saved, Move All and the settings button. */
@Composable
internal fun MuiDownloadsHeader(
    tab: Int,
    savingText: String?,
    folderChosen: Boolean,
    /** Some NuTube videos are downloaded: the Videos tab shows. */
    showVideos: Boolean = false,
    /** Some songs are downloaded: the Music tab shows. */
    showMusic: Boolean = false,
    canMoveAll: Boolean,
    tabReqs: List<FocusRequester>,
    folderRequester: FocusRequester,
    onTab: (Int) -> Unit,
    onMoveAll: () -> Unit,
    onSettings: () -> Unit,
) {
    Row(Modifier.muiTopBarRow(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap)) {
        Row(
            Modifier.focusProperties { enter = { tabReqs[tab] } }.focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The tab you're on shows its name; the others are round icons until highlighted.
            listOf(
                Triple(stringResource(R.string.mui_dl_all), Icons.Filled.Apps, MUI_DL_ALL),
                Triple(stringResource(R.string.iptv_od_movies), Icons.Filled.Movie, MUI_DL_MOVIES),
                Triple(stringResource(R.string.iptv_od_series), Icons.Filled.VideoLibrary, MUI_DL_SERIES),
            ).let { if (showVideos) it + Triple(stringResource(R.string.nutube_dl_videos), Icons.Filled.SmartDisplay, MUI_DL_VIDEOS) else it }
            .let { if (showMusic) it + Triple(stringResource(R.string.dl_music_tab), Icons.Filled.MusicNote, MUI_DL_MUSIC) else it }
            .forEach { (text, icon, index) ->
                MuiTopRound(
                    icon, text,
                    selected = tab == index,
                    requester = tabReqs[index],
                    showName = tab == index,
                    onFocusChange = { if (it && tab != index) onTab(index) },
                    onClick = { onTab(index) },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (savingText != null) MuiText(savingText, size = 14, color = Mui.Dim)
        if (canMoveAll) MuiTopRound(Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.iptv_od_move_all), onClick = onMoveAll)
        // A plain round ⚙ (its name shows while highlighted). It opens the folder picker: the only download setting.
        MuiTopRound(
            Icons.Default.Settings,
            stringResource(if (folderChosen) R.string.mui_dl_settings else R.string.iptv_od_choose_dl_folder),
            selected = !folderChosen,
            requester = folderRequester,
            onClick = onSettings,
        )
    }
}

/** "Downloading": what it is, how far along, and Cancel. */
@Composable
internal fun MuiDownloadingNow(entry: VodDownload, onCancel: () -> Unit, onMenu: () -> Unit) {
    val context = LocalContext.current
    val sh = entry.shown()
    val label = if (sh.series) listOfNotNull(sh.show, sh.episodeName.ifBlank { null }, sh.number()).joinToString(" · ") else sh.show
    val progress = if (entry.total > 0) stringResource(R.string.iptv_od_progress, RecordingStorage.sizeLabel(context, entry.bytes), RecordingStorage.sizeLabel(context, entry.total), entry.percent())
        else RecordingStorage.sizeLabel(context, entry.bytes)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Card).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MuiText(stringResource(R.string.mui_dl_downloading), size = 15, strong = true)
        MuiText(label, size = 15, color = Mui.Text.copy(alpha = 0.8f), modifier = Modifier.weight(1f))
        MuiProgress(entry.fraction(), Modifier.width(220.dp))
        MuiText(progress, size = 14, color = Mui.Dim)
        MuiPill(stringResource(R.string.iptv_od_cancel), selected = false, height = 32.dp, onLong = onMenu, onClick = onCancel)
    }
}

/** A title in the left list: a movie, or a show with its episodes. */
private sealed interface DlItem {
    val key: String
    val recency: Long
}

private data class DlMovie(val d: VodDownload) : DlItem {
    override val key: String get() = d.id
    override val recency: Long get() = d.addedMs
}

private data class DlShow(val s: DownloadedShow) : DlItem {
    override val key: String get() = s.key
    override val recency: Long get() = s.episodes.maxOf { it.addedMs }
}

/**
 * The list of titles and the highlighted one's episodes. OK on a show moves across to its episodes,
 * hold OK on a show opens its full page. OK on an episode plays it (or retries a failed one, or opens
 * the options of one that's still downloading); hold OK opens its options.
 */
@Composable
internal fun MuiDownloadsTab(
    entries: List<VodDownload>,
    tab: Int,
    offline: Set<String>,
    firstRequester: FocusRequester,
    returnDownloadId: String?,
    onFocusRestored: () -> Unit,
    onOk: (VodDownload) -> Unit,
    onOptions: (VodDownload) -> Unit,
    onOpenShow: (String) -> Unit,
    onMove: (List<String>) -> Unit,
    onRemoveShow: (String) -> Unit,
    onRemoveOne: (VodDownload) -> Unit,
    /** Plays a saved NuTube video (from the beginning when asked). */
    onPlayVideo: (VodDownload, Boolean) -> Unit = { d, _ -> onOk(d) },
    /** Opens a saved NuTube video's channel in NuTube; null when NuTube is off. */
    onOpenChannel: ((VodDownload) -> Unit)? = null,
) {
    val context = LocalContext.current
    val pairs = remember(entries) { entries.filter { !it.video }.map { it to it.shown() } }
    val titles = remember(pairs, entries, tab) {
        val movies = if (tab == MUI_DL_SERIES || tab == MUI_DL_VIDEOS) emptyList() else pairs.filter { !it.second.series }.map { DlMovie(it.first) }
        val shows = if (tab == MUI_DL_MOVIES || tab == MUI_DL_VIDEOS) emptyList() else groupShows(pairs).map { DlShow(it) }
        val videos = if (tab == MUI_DL_ALL || tab == MUI_DL_VIDEOS) entries.filter { it.video }.map { DlMovie(it) } else emptyList()
        (movies + shows + videos).sortedByDescending { it.recency }
    }
    if (titles.isEmpty()) {
        MuiText(
            stringResource(when (tab) {
                MUI_DL_SERIES -> R.string.iptv_od_no_episodes_saved
                MUI_DL_VIDEOS -> R.string.nutube_dl_none_saved
                else -> R.string.iptv_od_no_movies
            }),
            size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp),
        )
        return
    }
    var focusedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = titles.firstOrNull { it.key == focusedKey } ?: titles.first()
    val rowReqs = remember { HashMap<String, FocusRequester>() }
    val episodeReqs = remember { LinkedHashMap<String, FocusRequester>() }
    var lastEpisodeId by remember(shown.key) { mutableStateOf<String?>(null) }
    val titleList = rememberLazyListState()
    val episodeList = rememberLazyListState()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(lifecycleState, titles) {
        val id = returnDownloadId ?: return@LaunchedEffect
        if (lifecycleState != androidx.lifecycle.Lifecycle.State.RESUMED) return@LaunchedEffect
        val titleIndex = titles.indexOfFirst { item ->
            when (item) {
                is DlMovie -> item.d.id == id
                is DlShow -> item.s.episodes.any { it.id == id }
            }
        }
        if (titleIndex < 0) {
            onFocusRestored()
            return@LaunchedEffect
        }
        val item = titles[titleIndex]
        focusedKey = item.key
        titleList.scrollToItem(titleIndex)
        withFrameNanos { }
        val episodeIndex = if (item is DlShow) item.s.episodes.indexOfFirst { it.id == id } else 0
        episodeList.scrollToItem(episodeIndex)
        repeat(3) {
            withFrameNanos { }
            if (episodeReqs[id]?.requestFocus() == true) {
                onFocusRestored()
                return@LaunchedEffect
            }
        }
        rowReqs[item.key]?.requestFocus()
        onFocusRestored()
    }

    Row(Modifier.fillMaxSize().padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        // ---- The titles.
        LazyColumn(
            Modifier.width(360.dp).fillMaxHeight().muiGlowRoom()
                .focusProperties { enter = { rowReqs[shown.key] ?: FocusRequester.Default } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            state = titleList,
            contentPadding = muiGlowPadding(bottom = 24.dp),
        ) {
            items(titles, key = { it.key }) { item ->
                val req = remember { FocusRequester() }
                DisposableEffect(item.key) {
                    rowReqs[item.key] = req
                    onDispose { if (rowReqs[item.key] === req) rowReqs.remove(item.key) }
                }
                val title: String
                val sub: String
                var extra: List<String> = emptyList()
                val poster: String?
                when (item) {
                    is DlMovie -> {
                        val d = item.d
                        title = if (d.video) d.title else d.shown().show
                        poster = d.poster
                        sub = when {
                            d.id in offline -> stringResource(R.string.iptv_od_not_connected, d.folderLabel)
                            d.video && d.status == VodDownloadStatus.COMPLETE ->
                                listOfNotNull(d.channel.takeIf { it.isNotBlank() }, RecordingStorage.sizeLabel(context, d.bytes)).joinToString(" · ")
                            d.status == VodDownloadStatus.COMPLETE -> listOfNotNull(d.year?.toString(), RecordingStorage.sizeLabel(context, d.bytes)).joinToString(" · ")
                            else -> d.downloadStatusLabel()
                        }
                    }
                    is DlShow -> {
                        title = item.s.name
                        poster = item.s.poster
                        sub = item.s.countLabel()
                        extra = item.s.episodes.filter { it.status == VodDownloadStatus.COMPLETE }.sumOf { it.bytes }
                            .takeIf { it > 0 }?.let { listOf(RecordingStorage.sizeLabel(context, it)) } ?: emptyList()
                    }
                }
                MuiTitleRow(
                    modifier = if (item.key == titles.first().key) Modifier.focusRequester(firstRequester) else Modifier,
                    requester = req,
                    selected = item.key == shown.key,
                    poster = poster,
                    logo = null,
                    logoName = title,
                    title = title,
                    sub = sub,
                    extra = extra,
                    wide = item is DlMovie && item.d.video,
                    onFocus = { focusedKey = item.key },
                    onLong = { if (item is DlShow) onOpenShow(item.key) else onOptions((item as DlMovie).d) },
                    onClick = {
                        if (item is DlShow) episodeReqs.values.firstOrNull()?.let { runCatching { it.requestFocus() } }
                        else onOk((item as DlMovie).d)
                    },
                )
            }
        }

        // ---- A NuTube video: its picture, channel and facts, Resume / Play from start / Open channel / Move To / Remove.
        if (shown is DlMovie && shown.d.video) {
            MuiDownloadVideoCard(
                d = shown.d,
                offline = shown.d.id in offline,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onBackToList = { (rowReqs[shown.key] ?: rowReqs.values.firstOrNull())?.let { runCatching { it.requestFocus() } } },
                onPlay = { fromStart -> if (shown.d.status == VodDownloadStatus.COMPLETE) onPlayVideo(shown.d, fromStart) else onOk(shown.d) },
                onChannel = onOpenChannel?.takeIf { shown.d.channelId != null }?.let { openIt -> { openIt(shown.d) } },
                onOptions = { onOptions(shown.d) },
                onMove = { onMove(listOf(shown.d.id)) },
                onRemove = { onRemoveOne(shown.d) },
            )
            return@Row
        }

        // ---- A movie: its details card (backdrop, description, Play / Move To / Remove).
        if (shown is DlMovie) {
            MuiDownloadMovieCard(
                d = shown.d,
                offline = shown.d.id in offline,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onBackToList = { (rowReqs[shown.key] ?: rowReqs.values.firstOrNull())?.let { runCatching { it.requestFocus() } } },
                onPlay = { onOk(shown.d) },
                onOptions = { onOptions(shown.d) },
                onMove = { onMove(listOf(shown.d.id)) },
                onRemove = { onRemoveOne(shown.d) },
            )
            return@Row
        }

        // ---- A show (board 50): its backdrop, name, facts and description like a downloaded movie's card, then
        // Play / Move To / Remove All, then its episodes.
        val episodes = when (shown) {
            is DlShow -> shown.s.episodes
            is DlMovie -> listOf(shown.d)
        }
        val completeIds = episodes.filter { it.status == VodDownloadStatus.COMPLETE }.map { it.id }
        val downloads = remember(context) { vodDownloads(context) }
        val info by androidx.compose.runtime.produceState<VodDownloads.DownloadDetails?>(null, shown.key) {
            value = null
            value = runCatching { downloads.details(episodes.first().id) }.getOrNull()
        }
        val buttonReq = remember(shown.key) { FocusRequester() }
        val showName = if (shown is DlShow) shown.s.name else (shown as DlMovie).d.shown().show
        Column(
            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(Mui.Card)
                .focusProperties {
                    enter = { (lastEpisodeId?.let { episodeReqs[it] } ?: episodeReqs.values.firstOrNull()) ?: buttonReq }
                    // Left out of the card: back to the show you were on.
                    exit = { d ->
                        if (d == androidx.compose.ui.focus.FocusDirection.Left) rowReqs[shown.key] ?: rowReqs.values.firstOrNull() ?: FocusRequester.Default
                        else FocusRequester.Default
                    }
                }
                .focusGroup(),
        ) {
            val totalBytes = episodes.filter { it.status == VodDownloadStatus.COMPLETE }.sumOf { it.bytes }
            MuiTitleHero(
                backdrop = info?.background ?: (shown as? DlShow)?.s?.poster,
                logo = info?.logo,
                title = showName,
                facts = listOfNotNull(
                    info?.release,
                    info?.genres?.take(3)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
                    info?.rating?.let { "★ $it" },
                    (shown as? DlShow)?.s?.countLabel(),
                    RecordingStorage.sizeLabel(context, totalBytes).takeIf { totalBytes > 0 },
                ),
                description = info?.description,
                height = 170.dp,
                fill = true,
                modifier = Modifier.weight(1f),
                people = listOfNotNull(
                    info?.director?.take(2)?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.cast_role_director) + ": " + it.joinToString(", ") },
                    info?.cast?.take(4)?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.pause_cast_label) + ": " + it.joinToString(", ") },
                ),
                descriptionLines = 2,
            )
            Row(
                Modifier.padding(horizontal = 26.dp).padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Play: the first episode that's saved (S1 E1 first, as the list is ordered).
                val first = episodes.firstOrNull { it.status == VodDownloadStatus.COMPLETE && it.id !in offline }
                if (first != null) MuiActionRound(
                    androidx.compose.material.icons.Icons.Filled.PlayArrow, stringResource(R.string.iptv_od_play) + (first.shown().number()?.let { " · $it" } ?: ""),
                    requester = buttonReq, onLong = { onOptions(first) }, onClick = { onOk(first) },
                )
                if (completeIds.isNotEmpty()) MuiActionRound(
                    androidx.compose.material.icons.Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.iptv_od_move_to),
                    requester = if (first == null) buttonReq else null, onClick = { onMove(completeIds) },
                )
                if (shown is DlShow) MuiActionRound(
                    androidx.compose.material.icons.Icons.Filled.Delete, stringResource(R.string.iptv_od_remove_all),
                    requester = if (first == null && completeIds.isEmpty()) buttonReq else null, onClick = { onRemoveShow(shown.key) },
                )
            }
            LazyColumn(
                // Room for four episodes (the rest scroll), plus the highlighted one's description; everything above is the hero.
                Modifier.padding(horizontal = 12.dp).padding(top = 10.dp).muiEpisodeBlock().muiGlowRoom().muiRememberFocus(),
                state = episodeList, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = muiGlowPadding(bottom = 8.dp),
            ) {
                items(episodes, key = { it.id }) { e ->
                    val req = remember { FocusRequester() }
                    DisposableEffect(e.id) {
                        episodeReqs[e.id] = req
                        onDispose { if (episodeReqs[e.id] === req) episodeReqs.remove(e.id) }
                    }
                    MuiDownloadRow(
                        entry = e,
                        about = e.shown().let { sh -> if (sh.season != null && sh.episode != null) info?.episodes?.get("${sh.season}:${sh.episode}") else null },
                        single = shown is DlMovie,
                        offline = e.id in offline,
                        requester = req,
                        onFocus = { lastEpisodeId = e.id },
                        onClick = { onOk(e) },
                        onMenu = { onOptions(e) },
                    )
                }
            }
            MuiText(stringResource(R.string.mui_dl_shared_hint), size = 12, color = Mui.Dim, modifier = Modifier.padding(horizontal = 26.dp, vertical = 10.dp))
        }
    }
}

/** One download in the right panel: its name and number, where it is, and when highlighted where it's saved. */
@Composable
private fun MuiDownloadRow(
    entry: VodDownload,
    about: String?,
    single: Boolean,
    offline: Boolean,
    requester: FocusRequester,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    val context = LocalContext.current
    val sh = entry.shown()
    val failed = entry.status == VodDownloadStatus.FAILED
    val complete = entry.status == VodDownloadStatus.COMPLETE
    val name = if (single) sh.show else sh.episodeName.ifBlank { sh.number() ?: sh.show }
    val number = if (single) null else sh.number().takeIf { sh.episodeName.isNotBlank() }
    val status = when {
        offline -> stringResource(R.string.iptv_od_not_connected, entry.folderLabel)
        complete -> RecordingStorage.sizeLabel(context, entry.bytes)
        else -> entry.downloadStatusLabel()
    }
    MuiFocusBox(
        modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onMenu(); true } else false
        },
        shape = RoundedCornerShape(12.dp),
        scale = 1f,
        requester = requester,
        onFocusChange = { if (it) onFocus() },
        onLong = onMenu,
        onClick = onClick,
    ) { focused ->
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if (focused) Mui.Raised else Color.Transparent)
                .padding(horizontal = 14.dp).padding(bottom = if (focused) 10.dp else 0.dp),
        ) {
            // The line itself, the same height on every row.
            Column(Modifier.fillMaxWidth().height(44.dp), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The name and number share the room on the left, so the size always ends at the same right edge.
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MuiText(name, size = 16, strong = true, modifier = Modifier.weight(1f, fill = false))
                        if (number != null) MuiText(number, size = 13, color = Mui.Dim)
                    }
                    MuiText(status, size = 12, color = if (failed || offline) Mui.Live else Mui.Dim)
                }
                if (entry.status == VodDownloadStatus.DOWNLOADING) MuiProgress(entry.fraction(), Modifier.fillMaxWidth().padding(top = 6.dp), height = 3.dp)
            }
            // Highlighted: the row opens up to show the episode's description (slowly scrolling when it's long)
            // and where it's saved.
            if (focused) {
                if (!failed && about != null) {
                    com.nuvio.tv.livetv.ui.ScrollingDescription(about, color = Mui.Text.copy(alpha = 0.75f), size = 13.sp, maxLines = 3)
                }
                val where = listOfNotNull(
                    entry.folderLabel.takeIf { it.isNotBlank() },
                    stringResource(R.string.iptv_od_ok_retry).takeIf { failed },
                    stringResource(R.string.iptv_od_waiting).takeIf { entry.status == VodDownloadStatus.QUEUED },
                ).joinToString(" · ")
                if (where.isNotEmpty()) MuiText(where, size = 12, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/**
 * A downloaded movie on the right of the Downloads page: its backdrop with the logo (or name) over it, the year,
 * length, rating, genres and size, the description, director and cast, and Play (Retry for a failed download),
 * Move To and Remove. Hold OK (or Menu) on any button: the download's options. Left: back to the list.
 */
@Composable
private fun MuiDownloadMovieCard(
    d: VodDownload,
    offline: Boolean,
    modifier: Modifier,
    onBackToList: () -> Unit,
    onPlay: () -> Unit,
    onOptions: () -> Unit,
    onMove: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val downloads = remember(context) { vodDownloads(context) }
    val info by androidx.compose.runtime.produceState<VodDownloads.DownloadDetails?>(null, d.id) {
        value = null
        value = runCatching { downloads.details(d.id) }.getOrNull()
    }
    val complete = d.status == VodDownloadStatus.COMPLETE
    val failed = d.status == VodDownloadStatus.FAILED
    val active = d.status == VodDownloadStatus.QUEUED || d.status == VodDownloadStatus.DOWNLOADING
    val firstReq = remember(d.id) { FocusRequester() }
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(Mui.Card)
            .focusProperties { enter = { firstReq } }
            .focusGroup()
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Menu && e.type == KeyEventType.KeyDown) { onOptions(); true } else false
            },
    ) {
        // ---- Same size as every other title card (Recordings and Downloads, movies and shows).
        val facts = listOfNotNull(
            d.year?.toString() ?: info?.release,
            info?.runtime,
            info?.rating?.let { "★ $it" },
            info?.genres?.take(3)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
            when {
                offline -> stringResource(R.string.iptv_od_not_connected, d.folderLabel)
                complete -> RecordingStorage.sizeLabel(context, d.bytes)
                else -> d.downloadStatusLabel()
            },
        )
        MuiTitleHero(
            backdrop = info?.background ?: d.poster,
            logo = info?.logo,
            title = d.shown().show,
            facts = facts,
            description = info?.description,
            height = 300.dp,
            people = listOfNotNull(
                info?.director?.take(2)?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.cast_role_director) + ": " + it.joinToString(", ") },
                info?.cast?.take(4)?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.pause_cast_label) + ": " + it.joinToString(", ") },
            ),
            descriptionLines = 5,
            fill = true,
            modifier = Modifier.weight(1f),
        )
        if (d.status == VodDownloadStatus.DOWNLOADING) MuiProgress(d.fraction(), Modifier.width(320.dp).padding(horizontal = 26.dp).padding(top = 8.dp), height = 3.dp)
        // ---- The buttons. Left on the first one goes back to the list.
        Row(
            Modifier.padding(horizontal = 26.dp).padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val toList = Modifier.onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { onBackToList(); true } else false
            }
            when {
                complete && !offline -> MuiActionRound(androidx.compose.material.icons.Icons.Filled.PlayArrow, stringResource(R.string.iptv_od_play), requester = firstReq, modifier = toList, onLong = onOptions, onClick = onPlay)
                failed -> MuiActionRound(androidx.compose.material.icons.Icons.Filled.Refresh, stringResource(R.string.iptv_od_retry_download), requester = firstReq, modifier = toList, onLong = onOptions, onClick = onPlay)
                else -> Unit
            }
            val noFirst = !(complete && !offline) && !failed
            if (complete) MuiActionRound(
                androidx.compose.material.icons.Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.iptv_od_move_to),
                requester = if (noFirst) firstReq else null, modifier = if (noFirst) toList else Modifier,
                onLong = onOptions, onClick = onMove,
            )
            MuiActionRound(
                if (active) androidx.compose.material.icons.Icons.Filled.Close else androidx.compose.material.icons.Icons.Filled.Delete,
                stringResource(if (active) R.string.iptv_od_cancel_download else R.string.iptv_od_remove_download),
                requester = if (noFirst && !complete) firstReq else null, modifier = if (noFirst && !complete) toList else Modifier,
                onLong = onOptions, onClick = onRemove,
            )
        }
        MuiText(
            listOfNotNull(d.folderLabel.takeIf { it.isNotBlank() }, stringResource(R.string.mui_dl_shared_hint)).joinToString(" · "),
            size = 12, color = Mui.Dim, modifier = Modifier.padding(horizontal = 26.dp, vertical = 12.dp),
        )
    }
}

/** A saved NuTube video's card on the Downloads page: its picture, channel, length, quality and size, and how far you watched. */
@Composable
private fun MuiDownloadVideoCard(
    d: VodDownload,
    offline: Boolean,
    modifier: Modifier,
    onBackToList: () -> Unit,
    onPlay: (fromStart: Boolean) -> Unit,
    onChannel: (() -> Unit)?,
    onOptions: () -> Unit,
    onMove: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val complete = d.status == VodDownloadStatus.COMPLETE
    val failed = d.status == VodDownloadStatus.FAILED
    val active = d.status == VodDownloadStatus.QUEUED || d.status == VodDownloadStatus.DOWNLOADING
    // Where it was left in NuTube (the same place whether it was watched online or from this copy).
    val watched = remember(d.videoId, d.status) { com.nuvio.tv.youtube.YouTubeProgress.localPercent(context, d.videoId) }
    val resume = complete && !offline && watched in 1..94
    val firstReq = remember(d.id) { FocusRequester() }
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(Mui.Card)
            .focusProperties { enter = { firstReq } }
            .focusGroup()
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Menu && e.type == KeyEventType.KeyDown) { onOptions(); true } else false
            },
    ) {
        val minutes = d.durationSec.takeIf { it > 0 }?.let { s ->
            if (s >= 3600) "%d:%02d:%02d".format(Locale.US, s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(Locale.US, s / 60, s % 60)
        }
        MuiTitleHero(
            backdrop = d.poster,
            logo = null,
            title = d.title,
            facts = listOfNotNull(
                d.channel.takeIf { it.isNotBlank() },
                minutes,
                d.height.takeIf { it > 0 }?.let { "${it}p" },
                when {
                    offline -> stringResource(R.string.iptv_od_not_connected, d.folderLabel)
                    complete -> RecordingStorage.sizeLabel(context, d.bytes)
                    else -> d.downloadStatusLabel()
                },
                if (complete && watched > 0) stringResource(R.string.nutube_dl_watched, watched) else null,
            ),
            description = if (failed) d.error else null,
            height = 300.dp,
            people = emptyList(),
            descriptionLines = 3,
            fill = true,
            modifier = Modifier.weight(1f),
        )
        if (d.status == VodDownloadStatus.DOWNLOADING) MuiProgress(d.fraction(), Modifier.width(320.dp).padding(horizontal = 26.dp).padding(top = 8.dp), height = 3.dp)
        Row(
            Modifier.padding(horizontal = 26.dp).padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val toList = Modifier.onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { onBackToList(); true } else false
            }
            val playable = complete && !offline
            when {
                playable -> MuiActionRound(
                    Icons.Filled.PlayArrow, stringResource(if (resume) R.string.nutube_dl_resume else R.string.iptv_od_play),
                    requester = firstReq, modifier = toList, onLong = onOptions, onClick = { onPlay(false) },
                )
                failed -> MuiActionRound(Icons.Filled.Refresh, stringResource(R.string.iptv_od_retry_download), requester = firstReq, modifier = toList, onLong = onOptions, onClick = { onPlay(false) })
                else -> Unit
            }
            if (resume) MuiActionRound(Icons.Filled.Replay, stringResource(R.string.nutube_dl_play_from_start), onLong = onOptions, onClick = { onPlay(true) })
            val noFirst = !playable && !failed
            if (onChannel != null) MuiActionRound(
                Icons.Filled.AccountCircle, stringResource(R.string.nutube_dl_open_channel),
                requester = if (noFirst) firstReq else null, modifier = if (noFirst) toList else Modifier,
                onLong = onOptions, onClick = onChannel,
            )
            val noneYet = noFirst && onChannel == null
            if (complete) MuiActionRound(
                Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.iptv_od_move_to),
                requester = if (noneYet) firstReq else null, modifier = if (noneYet) toList else Modifier,
                onLong = onOptions, onClick = onMove,
            )
            MuiActionRound(
                if (active) Icons.Filled.Close else Icons.Filled.Delete,
                stringResource(if (active) R.string.iptv_od_cancel_download else R.string.iptv_od_remove_download),
                requester = if (noneYet && !complete) firstReq else null, modifier = if (noneYet && !complete) toList else Modifier,
                onLong = onOptions, onClick = onRemove,
            )
        }
        MuiText(
            listOfNotNull(d.folderLabel.takeIf { it.isNotBlank() }, stringResource(R.string.mui_dl_shared_hint)).joinToString(" · "),
            size = 12, color = Mui.Dim, modifier = Modifier.padding(horizontal = 26.dp, vertical = 12.dp),
        )
    }
}
