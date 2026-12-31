@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.livetv.mui.muiStep
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.record.PillButton
import com.nuvio.tv.livetv.record.PosterThumb
import com.nuvio.tv.livetv.record.ProgressLine
import com.nuvio.tv.livetv.record.RecordingStorage
import com.nuvio.tv.livetv.record.RecordingsTab
import com.nuvio.tv.livetv.record.cardColors
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.liveCorner
import com.nuvio.tv.livetv.ui.okTapOrHold
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch
import java.util.Locale
import com.nuvio.tv.livetv.mui.muiPageFrame
import com.nuvio.tv.livetv.mui.muiScreenBackground

private const val TAB_MOVIES = 0
private const val TAB_SERIES = 1
private const val TAB_QUEUE = 2
private const val POSTER_COLUMNS = 6

/**
 * Downloads, laid out like Recordings: what's downloading now in a strip at the top, then
 * Movies (posters), Series (a folder per show) and Queue (waiting and failed).
 */
@Composable
internal fun PlaylistDownloadsScreen(
    /** Leaves the page: Back from a show's folder that a Home row card opened goes back to Home. */
    onLeave: (() -> Unit)? = null,
    /** The ⚙: Settings › Downloads (every download choice). Null: it opens the folder picker. */
    onOpenSettings: (() -> Unit)? = null,
    onPlay: (VodDownloadPlay) -> Unit
) {
    val profile = activeDownloadProfile() ?: return
    key(profile) {
        val context = LocalContext.current
        val colors = NuvioTheme.colors
        val downloads = remember(context) { vodDownloads(context) }
        val saved by remember(downloads, profile) { downloads.entries(profile) }.collectAsStateWithLifecycle()
        // Posters from your poster provider (as on On Demand cards), filled in once they're worked out.
        val posters by remember(downloads, profile) { downloads.posters(profile) }.collectAsStateWithLifecycle(emptyMap())
        val entries = remember(saved, posters) {
            // Music songs have their own Music tab (songEntries).
            saved.filterNot { it.song }.map { e -> e.withPoster(posters[e.id]) }
        }
        val songEntries = remember(saved) { saved.filter { it.song } }
        val folder by remember(downloads, profile) { downloads.folder(profile) }.collectAsStateWithLifecycle()
        val playlistNames by remember(downloads) { downloads.playlistNames }.collectAsStateWithLifecycle(emptyMap())
        val scope = rememberCoroutineScope()
        // Sent here from a Home row card: open on that show's folder, or that download's options.
        val launch = remember { DownloadsLaunch.take() }
        var pickFolder by rememberSaveable { mutableStateOf(false) }
        var selectedId by rememberSaveable { mutableStateOf(launch?.downloadId) }
        var confirmRemoval by rememberSaveable { mutableStateOf(false) }
        var confirmShow by rememberSaveable { mutableStateOf<String?>(null) }
        var openShow by rememberSaveable { mutableStateOf(launch?.showKey) }
        // The folder a Home card opened: Back from it returns to Home, not to the Downloads list.
        var launchedShow by rememberSaveable { mutableStateOf(launch?.showKey) }
        var unavailable by remember { mutableStateOf(false) }
        // Moving downloads: which ones are being placed, choosing a folder for them, and stopping a move.
        var moveIds by remember { mutableStateOf<List<String>?>(null) }
        var moveChoose by remember { mutableStateOf(false) }
        var confirmStopMove by remember { mutableStateOf(false) }
        val moving by remember(downloads) { downloads.move }.collectAsStateWithLifecycle()
        // Saved downloads on a drive or stick that isn't plugged in (checked every few seconds).
        val offline by produceState(emptySet<String>(), entries.map { it.id to it.folderLabel }) {
            while (true) {
                value = downloads.disconnected(profile)
                kotlinx.coroutines.delay(5_000)
            }
        }
        fun moveOrStop(ids: List<String>) { if (moving != null) confirmStopMove = true else if (ids.isNotEmpty()) moveIds = ids }
        var pickedTab by rememberSaveable { mutableStateOf(if (launch?.showKey != null) TAB_SERIES else null) }
        // The Modern Interface (Settings > Live TV > Look): the approved Downloads board, with All / Movies / Series.
        val modern = com.nuvio.tv.livetv.ui.ModernLook.on
        val modernFirst = remember { FocusRequester() }
        var modernTab by rememberSaveable { mutableStateOf(if (launch?.showKey != null) MUI_DL_SERIES else MUI_DL_ALL) }
        var returnDownloadId by rememberSaveable { mutableStateOf<String?>(null) }
        val folderButton = remember { FocusRequester() }
        val tabReqs = remember { List(5) { FocusRequester() } }
        fun notify(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

        val free by produceState<Long?>(null, folder, entries.count { it.status == VodDownloadStatus.COMPLETE }) {
            value = downloads.freeBytes(profile)
        }

        val shown = remember(entries) { entries.map { it to it.shown() } }
        val movies = remember(shown) {
            shown.filter { !it.second.series && !it.first.video && it.first.status == VodDownloadStatus.COMPLETE }.map { it.first }
                .sortedByDescending { it.addedMs }
        }
        val shows = remember(shown) { groupShows(shown) }
        val queue = remember(entries) { entries.filter { it.status != VodDownloadStatus.COMPLETE } }
        val now = remember(entries) { entries.filter { it.status == VodDownloadStatus.DOWNLOADING } }
        val waiting = queue.count { it.status == VodDownloadStatus.QUEUED }
        val tab = pickedTab ?: when {
            movies.isNotEmpty() -> TAB_MOVIES
            shows.isNotEmpty() -> TAB_SERIES
            else -> TAB_QUEUE
        }

        fun showOptions(entry: VodDownload) {
            unavailable = false
            confirmRemoval = false
            selectedId = entry.id
        }
        // A saved NuTube video plays in NuTube's own player (where it was left, its SponsorBlock skips) while NuTube is on.
        val media = com.nuvio.tv.mediaextras.LocalMediaAccess.current
        val hasVideos = entries.any { it.video }
        LaunchedEffect(hasVideos) { if (!hasVideos && modernTab == MUI_DL_VIDEOS) modernTab = MUI_DL_ALL }
        // Songs play in Music, so their tab shows only while Music is on.
        val hasMusic = modern && songEntries.isNotEmpty() && media?.music != null
        LaunchedEffect(hasMusic) { if (!hasMusic && modernTab == MUI_DL_MUSIC) modernTab = MUI_DL_ALL }
        // Only songs saved: open on the Music tab.
        LaunchedEffect(Unit) { if (hasMusic && entries.isEmpty()) modernTab = MUI_DL_MUSIC }
        fun playVideo(entry: VodDownload, fromStart: Boolean) {
            scope.launch {
                val play = downloads.playback(profile, entry.id)
                val videoId = entry.videoId
                if (play == null) {
                    unavailable = true
                    selectedId = entry.id
                } else if (media != null && media.videos && videoId != null) {
                    if (modern && openShow == null) returnDownloadId = entry.id
                    media.savedVideo = com.nuvio.tv.mediaextras.SavedVideoLaunch(videoId, play.uri.toString(), entry.title, entry.poster, fromStart)
                    media.openVideos()
                } else {
                    if (modern && openShow == null) returnDownloadId = entry.id
                    onPlay(play)
                }
            }
        }
        fun play(entry: VodDownload) {
            if (entry.video) { playVideo(entry, fromStart = false); return }
            scope.launch {
                val play = downloads.playback(profile, entry.id)
                if (play == null) {
                    unavailable = true
                    selectedId = entry.id
                } else {
                    if (modern && openShow == null) returnDownloadId = entry.id
                    onPlay(play)
                }
            }
        }
        // OK: play what's saved, try a failed one again; anything else opens its options.
        fun ok(entry: VodDownload) {
            when (entry.status) {
                VodDownloadStatus.COMPLETE -> play(entry)
                VodDownloadStatus.FAILED -> scope.launch { downloads.retry(profile, entry.id)?.let { notify(it) } }
                else -> showOptions(entry)
            }
        }

        ModernWrap(modern) {
        Column(
            Modifier
                .fillMaxSize()
                .then(if (modern) Modifier.muiScreenBackground() else Modifier.background(colors.Background))
                // While a show's folder is open the page underneath can't take the highlight.
                .focusProperties { enter = { if (openShow != null) FocusRequester.Cancel else FocusRequester.Default } }
                .focusGroup()
                .then(if (modern) Modifier.muiPageFrame() else Modifier.padding(start = 56.dp, end = 48.dp, top = 32.dp))
        ) {
            // Up and Down take the page's rows one at a time: the top bar, each Downloading strip, the list (the strip's
            // Cancel is at the far right, so the highlight used to jump over it).
            val steps = com.nuvio.tv.livetv.mui.rememberMuiSteps()
            if (modern) Box(Modifier.muiStep(steps, 0)) { MuiDownloadsHeader(
                tab = modernTab,
                savingText = folder?.let { f ->
                    free?.let { stringResource(R.string.iptv_od_saving_to_free, f.label, RecordingStorage.sizeLabel(context, it)) }
                        ?: stringResource(R.string.iptv_od_saving_to, f.label)
                },
                folderChosen = folder != null,
                showVideos = hasVideos,
                showMusic = hasMusic,
                canMoveAll = entries.any { it.status == VodDownloadStatus.COMPLETE },
                tabReqs = tabReqs,
                folderRequester = folderButton,
                onTab = { modernTab = it },
                onMoveAll = { moveOrStop(entries.filter { it.status == VodDownloadStatus.COMPLETE }.map { it.id }) },
                onSettings = { onOpenSettings?.invoke() ?: run { pickFolder = true } },
            ) } else Row(verticalAlignment = Alignment.CenterVertically) {
                LiveText(stringResource(R.string.iptv_od_downloads), size = 30.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                folder?.let { f ->
                    LiveText(
                        free?.let { stringResource(R.string.iptv_od_saving_to_free, f.label, RecordingStorage.sizeLabel(context, it)) }
                            ?: stringResource(R.string.iptv_od_saving_to, f.label),
                        size = 15.sp, color = colors.TextSecondary
                    )
                    Spacer(Modifier.width(18.dp))
                }
                PillButton(
                    stringResource(if (folder == null) R.string.iptv_od_choose_dl_folder else R.string.iptv_od_change_folder),
                    primary = folder == null,
                    modifier = Modifier.focusRequester(folderButton),
                    onFocus = {},
                    onClick = { pickFolder = true },
                    onMenu = { pickFolder = true }
                )
            }
            Spacer(Modifier.height(if (modern) 18.dp else 20.dp))

            if (entries.isEmpty() && !hasMusic) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LiveText(stringResource(R.string.iptv_od_no_downloads), size = 20.sp, weight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        LiveText(
                            stringResource(if (folder == null) R.string.iptv_od_no_downloads_folder else R.string.iptv_od_no_downloads_hint),
                            size = 14.sp, color = colors.TextSecondary, maxLines = 3
                        )
                    }
                }
                LaunchedEffect(Unit) { runCatching { folderButton.requestFocus() } }
                return@Column
            }

            // ---- Downloading now: a strip each, above the tabs.
            if (now.isNotEmpty() && modernTab != MUI_DL_MUSIC) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    now.take(2).forEachIndexed { i, entry ->
                        if (modern) Box(Modifier.muiStep(steps, 1 + i)) { MuiDownloadingNow(entry, onCancel = { selectedId = entry.id; confirmRemoval = true }, onMenu = { showOptions(entry) }) }
                        else DownloadingNowCard(entry, onCancel = { selectedId = entry.id; confirmRemoval = true }, onMenu = { showOptions(entry) })
                    }
                    val more = now.size - 2 + waiting
                    if (more > 0) LiveText(stringResource(R.string.iptv_od_more_waiting, more), size = 13.sp, color = colors.TextSecondary)
                }
                Spacer(Modifier.height(16.dp))
            }

            // ---- Movies · Series · Queue. Coming in from above or below lands on the tab you're on.
            if (!modern) Row(
                modifier = Modifier.focusProperties { enter = { tabReqs[tab] } }.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RecordingsTab(stringResource(R.string.iptv_od_movies), movies.size, tab == TAB_MOVIES, Modifier.focusRequester(tabReqs[TAB_MOVIES])) { pickedTab = TAB_MOVIES }
                RecordingsTab(stringResource(R.string.iptv_od_series), shows.size, tab == TAB_SERIES, Modifier.focusRequester(tabReqs[TAB_SERIES])) { pickedTab = TAB_SERIES }
                RecordingsTab(stringResource(R.string.iptv_od_queue), queue.size, tab == TAB_QUEUE, Modifier.focusRequester(tabReqs[TAB_QUEUE])) { pickedTab = TAB_QUEUE }
            }
            // The Modern look has no tab row here (the tabs are in the top bar), so no gap for one.
            if (!modern) Spacer(Modifier.height(18.dp))

            Box(Modifier.fillMaxWidth().weight(1f).then(if (modern) Modifier.muiStep(steps, 3, free = true) else Modifier)) {
                if (modern && modernTab == MUI_DL_MUSIC) com.nuvio.tv.music.MuiDownloadsMusic(
                    songs = songEntries,
                    profile = profile,
                    offline = offline,
                    firstRequester = modernFirst,
                    onPlay = { list, index ->
                        com.nuvio.tv.music.MusicLaunch.playOnOpen(list, index)
                        media?.openMusic?.invoke()
                    },
                    onMove = { moveOrStop(it) },
                ) else if (modern) MuiDownloadsTab(
                    entries = entries,
                    tab = modernTab,
                    offline = offline,
                    firstRequester = modernFirst,
                    returnDownloadId = returnDownloadId,
                    onFocusRestored = { returnDownloadId = null },
                    onOk = { ok(it) },
                    onOptions = { showOptions(it) },
                    onOpenShow = { openShow = it },
                    onMove = { moveOrStop(it) },
                    onRemoveShow = { confirmShow = it },
                    onRemoveOne = { unavailable = false; selectedId = it.id; confirmRemoval = true },
                    onPlayVideo = { entry, fromStart -> playVideo(entry, fromStart) },
                    onOpenChannel = media?.takeIf { it.videos }?.let { m ->
                        { entry: VodDownload ->
                            val id = entry.channelId
                            if (id != null) {
                                m.openChannel = id to entry.channel
                                m.openVideos()
                            }
                        }
                    },
                ) else when (tab) {
                    TAB_MOVIES -> if (movies.isEmpty()) EmptyNote(stringResource(R.string.iptv_od_no_movies)) else LazyVerticalGrid(
                        columns = GridCells.Fixed(POSTER_COLUMNS),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)
                    ) {
                        gridItems(movies, key = { it.id }) { m ->
                            DownloadPosterCard(
                                poster = m.poster, title = m.shown().show,
                                detail = if (m.id in offline) stringResource(R.string.iptv_od_not_connected, m.folderLabel)
                                    else listOfNotNull(m.year?.toString(), RecordingStorage.sizeLabel(context, m.bytes)).joinToString(" · "),
                                onClick = { play(m) }, onMenu = { showOptions(m) }
                            )
                        }
                    }
                    TAB_SERIES -> if (shows.isEmpty()) EmptyNote(stringResource(R.string.iptv_od_no_episodes_saved)) else LazyVerticalGrid(
                        columns = GridCells.Fixed(POSTER_COLUMNS),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)
                    ) {
                        gridItems(shows, key = { it.key }) { s ->
                            DownloadPosterCard(
                                poster = s.poster, title = s.name, detail = s.countLabel(), folder = true,
                                onClick = { openShow = s.key }, onMenu = { openShow = s.key }
                            )
                        }
                    }
                    else -> if (queue.isEmpty()) EmptyNote(stringResource(R.string.iptv_od_queue_empty)) else LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)
                    ) {
                        items(queue, key = { it.id }) { q ->
                            val sh = q.shown()
                            DownloadRow(
                                entry = q,
                                picture = { PosterThumb(q.poster, null, sh.show, Modifier.width(44.dp).aspectRatio(2f / 3f)) },
                                name = if (sh.series) sh.episodeName.ifBlank { sh.show } else sh.show,
                                number = if (sh.series) listOfNotNull(sh.show.takeIf { sh.episodeName.isNotBlank() }, sh.number()).joinToString(" · ") else null,
                                onClick = { ok(q) }, onMenu = { showOptions(q) }
                            )
                        }
                    }
                }
            }
        }

        }

        // ---- A show's folder, over the page.
        shows.firstOrNull { it.key == openShow }?.let { s ->
            ModernWrap(modern) {
            DownloadShowPage(
                show = s,
                playlistName = playlistNames[s.playlist],
                onPlay = { play(it) },
                onOk = { ok(it) },
                onMenu = { showOptions(it) },
                offline = offline,
                onRemoveAll = { confirmShow = s.key },
                onMoveAll = { moveOrStop(s.episodes.filter { it.status == VodDownloadStatus.COMPLETE }.map { it.id }) },
                onClose = {
                    val leave = onLeave
                    if (leave != null && openShow != null && openShow == launchedShow) {
                        launchedShow = null
                        leave()
                    } else openShow = null
                }
            )
            }
        }
        // The page takes the highlight on its tab: on opening, and back from a show's folder.
        LaunchedEffect(openShow, entries.isEmpty()) {
            if (openShow == null && entries.isNotEmpty()) { kotlinx.coroutines.delay(80); runCatching { tabReqs[if (modern) modernTab else tab].requestFocus() } }
        }
        // Its last episode removed: back to the page.
        // (While the list is still being read, give it a moment: a folder opened from Home.)
        LaunchedEffect(shows, openShow) {
            if (openShow != null && shows.none { it.key == openShow }) {
                if (shows.isEmpty()) kotlinx.coroutines.delay(1_500)
                openShow = null
            }
        }

        if (pickFolder) {
            PlaylistDownloadFolderPicker(profile, onChosen = { pickFolder = false }, onDismiss = { pickFolder = false })
        }

        shows.firstOrNull { it.key == confirmShow }?.let { s ->
            val removeFailed = stringResource(R.string.iptv_od_remove_failed)
            val missing = rememberMissingDrive(profile, s.episodes.map { it.id })
            com.nuvio.tv.livetv.ui.ModernGuideTheme { NuvioDialog(onDismiss = { confirmShow = null }, title = stringResource(R.string.iptv_od_remove_all_of, s.name),
                subtitle = if (missing.warn) stringResource(R.string.iptv_od_remove_not_connected)
                    else stringResource(R.string.iptv_od_episodes_with_files, s.episodes.size)) {
                SettingsActionRow(stringResource(R.string.iptv_od_keep), subtitle = null, onClick = { confirmShow = null })
                SettingsActionRow(stringResource(R.string.iptv_od_remove_all), subtitle = null, onClick = {
                    val ids = s.episodes.map { it.id }
                    scope.launch {
                        if (missing.justFound()) return@launch
                        confirmShow = null
                        var ok = true
                        ids.forEach { if (!downloads.remove(profile, it)) ok = false }
                        if (!ok) notify(removeFailed)
                    }
                })
            } }
        }

        entries.firstOrNull { it.id == selectedId }?.let { entry ->
            val dismiss = { selectedId = null; confirmRemoval = false; unavailable = false }
            val complete = entry.status == VodDownloadStatus.COMPLETE
            val active = entry.status == VodDownloadStatus.QUEUED || entry.status == VodDownloadStatus.DOWNLOADING
            val reconnect = stringResource(R.string.iptv_od_reconnect, entry.folderLabel)
            if (confirmRemoval) {
                val missing = rememberMissingDrive(profile, remember(entry.id) { listOf(entry.id) })
                com.nuvio.tv.livetv.ui.ModernGuideTheme { NuvioDialog(onDismiss = dismiss,
                    title = stringResource(if (active) R.string.iptv_od_cancel_q else R.string.iptv_od_remove_q),
                    subtitle = if (missing.warn) entry.title + "\n" + stringResource(R.string.iptv_od_remove_not_connected) else entry.title) {
                    SettingsActionRow(stringResource(R.string.iptv_od_keep), subtitle = null, onClick = dismiss)
                    SettingsActionRow(stringResource(if (active) R.string.iptv_od_cancel_download else R.string.iptv_od_remove_download), subtitle = null, onClick = {
                        scope.launch {
                            if (missing.justFound()) return@launch
                            if (downloads.remove(profile, entry.id)) dismiss()
                            else notify(reconnect)
                        }
                    })
                } }
            } else {
                com.nuvio.tv.livetv.ui.ModernGuideTheme { NuvioDialog(onDismiss = dismiss, title = entry.title,
                    subtitle = if (unavailable) stringResource(R.string.iptv_od_reconnect_check, entry.folderLabel)
                        else entry.downloadStatusLabel()) {
                    if (complete) {
                        SettingsActionRow(stringResource(R.string.iptv_od_play_saved), subtitle = null, onClick = {
                            scope.launch {
                                val play = downloads.playback(profile, entry.id)
                                if (play == null) unavailable = true
                                else { dismiss(); onPlay(play) }
                            }
                        })
                    }
                    if (complete) {
                        SettingsActionRow(stringResource(R.string.iptv_od_move_to), subtitle = null, onClick = {
                            dismiss(); moveOrStop(listOf(entry.id))
                        })
                    }
                    if (entry.status == VodDownloadStatus.FAILED) {
                        SettingsActionRow(stringResource(R.string.iptv_od_retry_download), subtitle = null, onClick = {
                            scope.launch {
                                val problem = downloads.retry(profile, entry.id)
                                if (problem == null) dismiss() else notify(problem)
                            }
                        })
                    }
                    SettingsActionRow(stringResource(if (active) R.string.iptv_od_cancel_download else R.string.iptv_od_remove_download),
                        subtitle = null, onClick = { confirmRemoval = true })
                } }
            }
        }

        // ---- Move To: the places they can go, or a folder on a stick or drive just plugged in.
        moveIds?.let { ids ->
            val picked = entries.filter { it.id in ids && it.status == VodDownloadStatus.COMPLETE }
            val places by produceState<List<VodDownloadFolder>?>(null, ids) { value = downloads.moveTargets(profile, ids) }
            val start: (VodDownloadFolder) -> Unit = { target ->
                moveIds = null
                moveChoose = false
                scope.launch { downloads.startMove(profile, ids, target)?.let { notify(it) } }
            }
            if (picked.isEmpty()) moveIds = null
            else if (moveChoose) {
                PlaylistDownloadFolderPicker(profile, onChosen = {}, onDismiss = { moveChoose = false }, onPicked = start)
            } else {
                val from = picked.map { it.folderLabel }.distinct().joinToString(", ")
                com.nuvio.tv.livetv.ui.ModernGuideTheme { NuvioDialog(
                    onDismiss = { moveIds = null },
                    title = stringResource(R.string.iptv_od_move_title),
                    subtitle = if (places?.isEmpty() == true) stringResource(R.string.iptv_od_move_none_here)
                        else stringResource(R.string.iptv_od_move_subtitle, picked.size, RecordingStorage.sizeLabel(context, picked.sumOf { it.bytes }), from)
                ) {
                    places.orEmpty().forEach { place ->
                        SettingsActionRow(place.label,
                            subtitle = if (place.id == folder?.id) stringResource(R.string.iptv_od_move_where_new) else null,
                            onClick = { start(place) })
                    }
                    SettingsActionRow(stringResource(R.string.iptv_od_move_choose_folder),
                        subtitle = stringResource(R.string.iptv_od_move_choose_hint), onClick = { moveChoose = true })
                } }
            }
        }
        if (confirmStopMove) {
            if (moving == null) confirmStopMove = false
            else com.nuvio.tv.livetv.ui.ModernGuideTheme { NuvioDialog(onDismiss = { confirmStopMove = false }, title = stringResource(R.string.iptv_od_moving_q),
                subtitle = moving?.title) {
                SettingsActionRow(stringResource(R.string.iptv_od_moving_stop), subtitle = null, onClick = {
                    confirmStopMove = false; downloads.stopMove()
                })
                SettingsActionRow(stringResource(R.string.iptv_od_moving_keep), subtitle = null, onClick = { confirmStopMove = false })
            } }
        }
        // ---- A move going on: what's moving and how far along (like moving recordings).
        moving?.let { m ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                Column(
                    modifier = Modifier
                        .padding(end = 48.dp, bottom = 28.dp)
                        .width(340.dp)
                        .clip(RoundedCornerShape(liveCorner()))
                        .background(com.nuvio.tv.livetv.ui.guideSurface())
                        .border(1.dp, com.nuvio.tv.livetv.ui.GuideGlassEdge, RoundedCornerShape(liveCorner()))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LiveText(stringResource(if (m.stopping) R.string.iptv_od_moving_stopping else R.string.iptv_od_moving_title), size = 14.sp, weight = FontWeight.Bold)
                    LiveText(m.title, size = 13.sp, color = colors.TextSecondary, maxLines = 1)
                    LiveText(stringResource(R.string.iptv_od_moving_to, m.to, (m.done + 1).coerceAtMost(m.count), m.count), size = 12.sp, color = colors.TextTertiary)
                    val fraction = if (m.total > 0) (m.bytes.toFloat() / m.total).coerceIn(0f, 1f) else 0f
                    ProgressLine(fraction, colors.Secondary, Modifier.fillMaxWidth())
                    LiveText(
                        if (m.stopping) stringResource(R.string.iptv_od_moving_stopping) + "…"
                        else RecordingStorage.sizeLabel(context, m.bytes) + " / " + RecordingStorage.sizeLabel(context, m.total) + " · " + stringResource(R.string.iptv_od_moving_hint),
                        size = 12.sp, color = colors.TextTertiary
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- what each download shows

/** A download as the page shows it: the title, and for episodes the show, numbers and name. */
internal data class VodDownloadShown(
    val show: String,
    val series: Boolean,
    val season: Int?,
    val episode: Int?,
    val episodeName: String
) {
    fun number(): String? = when {
        season != null && episode != null -> "S$season E$episode"
        episode != null -> "E$episode"
        else -> null
    }
}

/** Older downloads only kept "Show · S1 E2 · Name" as their title. */
private val OLD_EPISODE_TITLE = Regex("""^(.*) · S(\d+) E(\d+) · (.*)$""")

internal fun VodDownload.shown(): VodDownloadShown {
    if (show.isNotBlank()) return VodDownloadShown(show, series, season, episode, episodeName)
    OLD_EPISODE_TITLE.matchEntire(title)?.let { m ->
        return VodDownloadShown(m.groupValues[1], true, m.groupValues[2].toIntOrNull(), m.groupValues[3].toIntOrNull(), m.groupValues[4])
    }
    return VodDownloadShown(title, false, null, null, "")
}

/** One show's downloaded episodes, in order. */
internal data class DownloadedShow(
    val key: String,
    val name: String,
    val playlist: String,
    val poster: String?,
    val episodes: List<VodDownload>
) {
    fun savedBytes() = episodes.filter { it.status == VodDownloadStatus.COMPLETE }.sumOf { it.bytes }
    @Composable
    fun countLabel(): String {
        val n = episodes.size
        val busy = episodes.count { it.status == VodDownloadStatus.DOWNLOADING || it.status == VodDownloadStatus.QUEUED }
        val failed = episodes.count { it.status == VodDownloadStatus.FAILED }
        return listOfNotNull(
            stringResource(R.string.iptv_od_episode_count, n),
            if (busy > 0) stringResource(R.string.iptv_od_downloading_n, busy) else null,
            if (failed > 0) stringResource(R.string.iptv_od_failed_n, failed) else null
        ).joinToString(" · ")
    }
}

internal fun groupShows(shown: List<Pair<VodDownload, VodDownloadShown>>): List<DownloadedShow> =
    shown.filter { it.second.series }
        .groupBy { (d, s) -> s.show.trim().lowercase(Locale.ROOT) + "|" + d.playlist }
        .map { (key, list) ->
            val eps = list.sortedWith(compareBy({ it.second.season ?: 0 }, { it.second.episode ?: 0 })).map { it.first }
            DownloadedShow(key, list.first().second.show, list.first().first.playlist,
                list.firstNotNullOfOrNull { it.first.poster }, eps)
        }
        .sortedByDescending { s -> s.episodes.maxOf { it.addedMs } }

@Composable
internal fun VodDownload.downloadStatusLabel(): String {
    val context = LocalContext.current
    return when (status) {
        VodDownloadStatus.QUEUED -> stringResource(R.string.iptv_od_queued)
        VodDownloadStatus.DOWNLOADING -> if (total > 0) {
            stringResource(R.string.iptv_od_downloading_pct, percent())
        } else stringResource(R.string.iptv_od_downloading_size, RecordingStorage.sizeLabel(context, bytes))
        VodDownloadStatus.COMPLETE -> stringResource(R.string.iptv_od_saved_size, RecordingStorage.sizeLabel(context, bytes))
        VodDownloadStatus.FAILED -> error ?: stringResource(R.string.iptv_od_download_failed)
    }
}

internal fun VodDownload.percent(): Int = if (total > 0) (bytes.toDouble() / total * 100).toInt().coerceIn(0, 100) else 0
internal fun VodDownload.fraction(): Float = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f

// ---------------------------------------------------------------- pieces

@Composable
private fun EmptyNote(text: String) {
    LiveText(text, size = 14.sp, color = NuvioTheme.colors.TextTertiary, modifier = Modifier.padding(top = 4.dp))
}

/** The download going now: what it is, how far along, and Cancel (like Recording now). */
@Composable
private fun DownloadingNowCard(entry: VodDownload, onCancel: () -> Unit, onMenu: () -> Unit) {
    val context = LocalContext.current
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(liveCorner())
    var focused by remember { mutableStateOf(false) }
    val (bg, ring) = cardColors(focused)
    val sh = entry.shown()
    val label = if (sh.series) listOfNotNull(sh.episodeName.ifBlank { null }, sh.show, sh.number()).joinToString(" · ") else sh.show
    val progress = if (entry.total > 0) stringResource(R.string.iptv_od_progress, RecordingStorage.sizeLabel(context, entry.bytes), RecordingStorage.sizeLabel(context, entry.total), entry.percent())
        else RecordingStorage.sizeLabel(context, entry.bytes)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(shape)
            .background(bg)
            .border(2.dp, ring, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.clip(RoundedCornerShape(5.dp)).background(colors.Secondary).padding(horizontal = 8.dp, vertical = 3.dp)
        ) { LiveText("DL", size = 12.sp, weight = FontWeight.Bold, color = colors.Background) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LiveText(label, size = 16.sp, weight = FontWeight.Bold, marquee = focused)
            LiveText(stringResource(if (sh.series) R.string.iptv_od_episode else R.string.iptv_od_movie) + " · " + progress, size = 13.sp, color = colors.TextSecondary)
        }
        Spacer(Modifier.width(14.dp))
        ProgressLine(entry.fraction(), colors.Secondary, Modifier.width(160.dp))
        Spacer(Modifier.width(16.dp))
        PillButton(stringResource(R.string.iptv_od_cancel), primary = true, onFocus = { focused = it }, onClick = onCancel, onMenu = onMenu)
    }
}

/** A poster with its title and one line under it: a movie, or a show's folder (a stack behind it). */
@Composable
private fun DownloadPosterCard(
    poster: String?,
    title: String,
    detail: String,
    folder: Boolean = false,
    onClick: () -> Unit,
    onMenu: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(liveCorner())
    val layer = com.nuvio.tv.livetv.ui.guideSurfaceVariant()
    val top = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onMenu(); true } else false
            }
            .okTapOrHold(onTap = onClick, onHold = onMenu)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onMenu
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.fillMaxWidth()) {
            if (folder) {
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth(0.86f).height(16.dp).clip(top).background(layer.copy(alpha = 0.55f)))
                Box(Modifier.align(Alignment.TopCenter).padding(top = 5.dp).fillMaxWidth(0.93f).height(16.dp).clip(top).background(layer.copy(alpha = 0.8f)))
            }
            PosterThumb(
                poster, null, title,
                Modifier
                    .padding(top = if (folder) 10.dp else 0.dp)
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .border(2.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
            )
        }
        LiveText(title, size = 14.sp, weight = FontWeight.SemiBold, marquee = focused)
        LiveText(detail, size = 12.sp, color = colors.TextSecondary)
    }
}

/**
 * One download in a list (the Queue, a show's folder): its picture, the name first with the
 * episode number smaller after it, and where the download is.
 */
@Composable
private fun DownloadRow(
    entry: VodDownload,
    picture: @Composable () -> Unit,
    name: String,
    number: String?,
    modifier: Modifier = Modifier,
    offline: Boolean = false,
    onClick: () -> Unit,
    onMenu: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(liveCorner())
    val (bg, ring) = cardColors(focused)
    val failed = entry.status == VodDownloadStatus.FAILED
    val busy = entry.status == VodDownloadStatus.DOWNLOADING
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(2.dp, ring, shape)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onMenu(); true } else false
            }
            .okTapOrHold(onTap = onClick, onHold = onMenu)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onMenu
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        picture()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveText(name, size = 17.sp, weight = FontWeight.SemiBold, marquee = focused, modifier = Modifier.weight(1f, fill = false))
                if (number != null) {
                    Spacer(Modifier.width(10.dp))
                    LiveText(number, size = 13.sp, weight = FontWeight.Medium, color = colors.TextSecondary, maxLines = 1)
                }
            }
            LiveText(
                if (offline) stringResource(R.string.iptv_od_not_connected, entry.folderLabel) else entry.downloadStatusLabel(),
                size = 13.sp,
                color = when {
                    failed || offline -> colors.Error
                    busy -> colors.Secondary
                    else -> colors.TextSecondary
                }
            )
            if (busy) ProgressLine(entry.fraction(), colors.Secondary, Modifier.width(220.dp).padding(top = 3.dp))
        }
        Spacer(Modifier.width(12.dp))
        when (entry.status) {
            VodDownloadStatus.FAILED -> LiveText(stringResource(R.string.iptv_od_ok_retry), size = 13.sp, color = colors.TextTertiary)
            VodDownloadStatus.QUEUED -> LiveText(stringResource(R.string.iptv_od_waiting), size = 13.sp, color = colors.TextTertiary)
            else -> Unit
        }
    }
}

/** A show's folder: its poster and buttons on the left, every downloaded episode on the right. */
@Composable
private fun DownloadShowPage(
    show: DownloadedShow,
    playlistName: String?,
    onPlay: (VodDownload) -> Unit,
    onOk: (VodDownload) -> Unit,
    onMenu: (VodDownload) -> Unit,
    offline: Set<String>,
    onRemoveAll: () -> Unit,
    onMoveAll: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    androidx.activity.compose.BackHandler(onBack = onClose)
    val colors = NuvioTheme.colors
    val first = remember { FocusRequester() }
    LaunchedEffect(show.key) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    val firstSaved = show.episodes.firstOrNull { it.status == VodDownloadStatus.COMPLETE }
    val bySeason = remember(show) { show.episodes.groupBy { it.shown().season } }
    Row(
        Modifier
            .fillMaxSize()
            .then(if (com.nuvio.tv.livetv.ui.ModernLook.on) Modifier.muiScreenBackground() else Modifier.background(colors.Background))
            // The highlight stays in the folder (the page underneath sits in the same places).
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .padding(start = 56.dp, end = 48.dp, top = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp)
    ) {
        Column(Modifier.width(280.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LiveText(stringResource(R.string.iptv_od_breadcrumb, show.name), size = 14.sp, color = colors.TextSecondary)
            PosterThumb(show.poster, null, show.name, Modifier.weight(1f, fill = false).widthIn(max = 220.dp).aspectRatio(2f / 3f))
            LiveText(show.name, size = 28.sp, weight = FontWeight.Bold, maxLines = 2)
            LiveText(
                listOfNotNull(
                    show.countLabel(),
                    show.savedBytes().takeIf { it > 0 }?.let { stringResource(R.string.iptv_od_saved_bytes, RecordingStorage.sizeLabel(context, it)) },
                    playlistName?.takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                size = 14.sp, color = colors.TextSecondary, maxLines = 2
            )
            if (firstSaved != null) {
                PillButton(
                    stringResource(R.string.iptv_od_play_named, firstSaved.shown().number() ?: stringResource(R.string.iptv_od_first_episode)),
                    primary = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(first),
                    onFocus = {}, onClick = { onPlay(firstSaved) }, onMenu = { onMenu(firstSaved) }
                )
            }
            if (firstSaved != null) {
                PillButton(
                    stringResource(R.string.iptv_od_move_all), primary = false,
                    modifier = Modifier.fillMaxWidth(),
                    onFocus = {}, onClick = onMoveAll, onMenu = onMoveAll
                )
            }
            PillButton(
                stringResource(R.string.iptv_od_remove_all), primary = false,
                modifier = Modifier.fillMaxWidth().then(if (firstSaved == null) Modifier.focusRequester(first) else Modifier),
                onFocus = {}, onClick = onRemoveAll, onMenu = onRemoveAll
            )
        }
        LazyColumn(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 40.dp)
        ) {
            bySeason.forEach { (season, eps) ->
                item(key = "season:$season") {
                    LiveText(
                        if (season != null) stringResource(R.string.iptv_od_season_caps, season) else stringResource(R.string.iptv_od_episodes_caps),
                        size = 13.sp, weight = FontWeight.SemiBold, color = colors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }
                items(eps, key = { it.id }) { e ->
                    val sh = e.shown()
                    DownloadRow(
                        entry = e,
                        picture = { EpisodeStill(e.still ?: e.poster, sh.episodeName.ifBlank { show.name }) },
                        name = sh.episodeName.ifBlank { sh.number() ?: show.name },
                        number = sh.number().takeIf { sh.episodeName.isNotBlank() },
                        offline = e.id in offline,
                        onClick = { onOk(e) }, onMenu = { onMenu(e) }
                    )
                }
            }
        }
    }
}

/** An episode's picture (16:9), or the show's poster cropped when the provider gave none. */
@Composable
private fun EpisodeStill(picture: String?, title: String) {
    Box(
        Modifier
            .width(120.dp)
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(liveCorner()))
            .background(com.nuvio.tv.livetv.ui.guideSurfaceVariant()),
        contentAlignment = Alignment.Center
    ) {
        if (picture != null) {
            AsyncImage(model = picture, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            LiveText(title, size = 11.sp, color = NuvioTheme.colors.TextSecondary, maxLines = 2,
                align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(6.dp))
        }
    }
}

/** The Modern Interface draws this page at the design's size (like the guide and Sports); the classic look is left alone. */
@Composable
private fun ModernWrap(on: Boolean, content: @Composable () -> Unit) {
    if (on) com.nuvio.tv.livetv.mui.MuiTheme { com.nuvio.tv.livetv.mui.MuiScale(1280f) { content() } } else content()
}
