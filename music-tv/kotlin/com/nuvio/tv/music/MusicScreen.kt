/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.livetv.mui.muiScreenBackground
import com.nuvio.tv.livetv.mui.Mui
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.platform.LocalConfiguration
import com.nuvio.tv.livetv.mui.LocalMuiK
import com.nuvio.tv.livetv.mui.LocalMuiScaled
import com.nuvio.tv.livetv.modern.ModernPrefs
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.MuiMargin
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.MuiTheme
import com.nuvio.tv.livetv.mui.MuiTopBarClockGap
import com.nuvio.tv.livetv.mui.MuiTopBarGap
import com.nuvio.tv.livetv.mui.MuiTopBarHeight
import com.nuvio.tv.livetv.mui.MuiTopClock
import com.nuvio.tv.livetv.mui.MuiTopRound
import com.nuvio.tv.livetv.mui.muiTopBarRow
import com.nuvio.tv.livetv.mui.muiTopBarInset
import com.nuvio.tv.livetv.mui.MuiChrome
import com.nuvio.tv.livetv.mui.MuiTopBarRowHeight

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.YtMusicRepository
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.Song
import com.nuvio.tv.youtube.YouTubeAccountViewModel
import com.nuvio.tv.LocalOpenSidebar
import com.nuvio.tv.LocalSidebarExpanded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext

/** One density scale for the whole Music section. */
private const val MUSIC_UI_SCALE = 0.88f

/** [songId] is the queue song that [video] stands in for. */
private data class MusicVideoRequest(val video: Song, val startPositionMs: Long, val songId: String?)

/** A queue item that can open the full-screen video player instead of audio-only. */
private fun Song.hasMusicVideo(): Boolean =
    localUri == null &&
        !videoId.startsWith("local:") &&
        !videoId.startsWith("webdav:") &&
        !videoId.startsWith("navidrome:")

/** Queue picks and skip keys must start audio when there is no video to take over. */
internal fun selectMusicQueueItem(queue: List<Song>, index: Int, select: (Song, Boolean) -> Unit) {
    val song = queue.getOrNull(index) ?: return
    select(song, !song.hasMusicVideo())
}

/**
 * The Music section: YouTube Music browsing, search and an audio-first player, in BitChord's
 * Apple-Music-inspired layout.
 *
 * Ported from BitChord (GPL-3.0); see the Credits section of the README.
 */
@Composable
fun MusicScreen(
    viewModel: MusicViewModel,
    accountViewModel: YouTubeAccountViewModel,
    onPersonalLibrary: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    val playback by MusicPlayer.state.collectAsState()
    val liked by MusicLibrary.liked.collectAsState()
    val recents by MusicLibrary.recents.collectAsState()
    val playlists by MusicLibrary.playlists.collectAsState()
    val party by MusicPartyManager.state.collectAsState()
    val account by accountViewModel.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val videoLookup = remember(scope) { MusicVideoLookup(scope) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var musicVideo by remember { mutableStateOf<MusicVideoRequest?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    var showParty by remember { mutableStateOf(false) }
    var showWebDav by remember { mutableStateOf(false) }
    var showIntegrations by remember { mutableStateOf(MusicLaunch.takeIntegrations()) }
    var showSources by remember { mutableStateOf(false) }
    var showNavidrome by remember { mutableStateOf(false) }
    var showAccount by remember { mutableStateOf(false) }
    var lastAccountKey by remember { mutableStateOf<String?>(null) }
    var openPlaylistId by remember { mutableStateOf<String?>(null) }
    val topNavFocus = remember { FocusRequester() }
    // The Search page's search bar: Down from the top bar goes straight to it while the Search page is showing.
    val searchBoxFocus = remember { FocusRequester() }
    var searchBoxShown by remember { mutableStateOf(false) }
    val openNuvioSidebar = LocalOpenSidebar.current
    val sidebarExpanded = LocalSidebarExpanded.current
    val openPlaylist = playlists.firstOrNull { it.id == openPlaylistId }
    val view = LocalView.current

    // A TV treats a paused video surface as idle and starts its screensaver. Keep the window
    // awake while music is actually playing (or between tracks), while a party is waiting for
    // guests, and let it sleep again when playback stops or the Music section is left.
    val keepAwake = playback.isPlaying || playback.isBuffering || party.running
    DisposableEffect(keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }


    // Leaving Nuvio for the TV launcher (or another app) must not leave audio running.
    // Pause instead of stop so the queue and position survive for the next visit.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                MusicPlayer.persistNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        MusicPlayer.init(context)
        MusicLibrary.init(context)
        MusicDownloads.init(context)
        accountViewModel.refresh()
    }

    LaunchedEffect(account.checked, account.signedIn, account.accountName, account.accounts) {
        if (!account.checked) return@LaunchedEffect
        val key = buildString {
            append(account.signedIn)
            append(':')
            append(account.accountName)
            account.accounts.firstOrNull { it.selected }?.let {
                append(':')
                append(it.id)
            }
        }
        if (key != lastAccountKey) {
            lastAccountKey = key
            viewModel.reloadForAccount(account.accounts.firstOrNull { it.selected }?.id?.toString())
        }
    }

    fun play(items: List<Song>, index: Int) {
        if (items.isEmpty()) return
        viewModel.play(items, index.coerceIn(0, items.lastIndex))
        showNowPlaying = true
    }

    fun openShelfItem(shelf: HomeShelf, index: Int) {
        val item = shelf.items.getOrNull(index) ?: return
        // Playlist/mix cards can carry a preview track. Open the playlist itself rather than
        // playing that one preview and leaving the rest of the mix behind.
        val playlistId = item.browseId?.takeIf(::isCollectionId)
        if (playlistId != null) {
            val isAlbum = playlistId.startsWith("MPRE")
            viewModel.openDetail(
                browseId = collectionPageId(playlistId),
                title = item.title,
                subtitle = item.subtitle,
                thumbnailUrl = item.thumbnailUrl,
                type = if (isAlbum) BrowseType.ALBUM else BrowseType.PLAYLIST
            )
        } else if (item.videoId != null) {
            viewModel.playShelfItem(shelf, index)
            showNowPlaying = true
        } else {
            item.browseId?.let { id ->
                viewModel.openDetail(
                    browseId = id,
                    title = item.title,
                    subtitle = item.subtitle,
                    thumbnailUrl = item.thumbnailUrl,
                    type = browseTypeOf(id)
                )
            }
        }
    }

    fun showVideoFor(song: Song, startMs: Long) {
        // A local track has no YouTube video; leave the video screen and let its audio play.
        if (!song.hasMusicVideo()) {
            videoLookup.cancel()
            musicVideo = null
            showNowPlaying = true
            return
        }
        videoLookup.select(song, resolve = { track ->
            withContext(Dispatchers.IO) { YtMusicRepository.resolveVideo(track) }
        }) { video ->
            if (musicVideo != null && MusicPlayer.state.value.song?.videoId == song.videoId) {
                musicVideo = MusicVideoRequest(video, startMs, song.videoId)
            }
        }
    }

    // A video still being looked up when the sleep timer runs out must not start afterwards.
    LaunchedEffect(Unit) {
        MusicPlayer.sleepTimerEnds.drop(1).collect { videoLookup.cancel() }
    }

    fun selectVideoQueue(index: Int) {
        selectMusicQueueItem(MusicPlayer.state.value.queue, index) { song, playAudio ->
            MusicPlayer.jumpTo(index, play = playAudio)
            showVideoFor(song, 0L)
        }
    }

    fun skipVideo(direction: Int, auto: Boolean = false) {
        val s = MusicPlayer.state.value
        if (s.queue.isEmpty() || s.index !in s.queue.indices) return
        val target = when {
            direction > 0 && s.index < s.queue.lastIndex -> s.index + 1
            direction < 0 && s.index > 0 -> s.index - 1
            direction > 0 && s.repeatMode == RepeatMode.ALL -> 0
            direction < 0 && s.repeatMode == RepeatMode.ALL -> s.queue.lastIndex
            else -> null
        }
        if (target == null) {
            // End of the queue. Let the audio player do its usual autoplay/stop, then
            // hand back to Now Playing because there is no next video to show.
            if (auto && direction > 0) {
                videoLookup.cancel()
                MusicPlayer.next(auto = true)
                musicVideo = null
                showNowPlaying = true
            }
            return
        }
        selectVideoQueue(target)
    }

    fun closeVideo(videoPositionMs: Long) {
        val request = musicVideo ?: return
        videoLookup.cancel()
        // After Next, the old video stays up until the new one is found: its position isn't the new song's.
        val current = MusicPlayer.state.value.song?.videoId
        val mapped = if (request.songId == null || request.songId == current) {
            MusicPlayer.audioPositionForVideo(request.video.videoId, videoPositionMs)
        } else {
            0L
        }
        musicVideo = null
        showNowPlaying = true
        MusicPlayer.jumpTo(MusicPlayer.state.value.index, mapped, play = true)
    }

    /** These pages are drawn over an artist or album page, so they close when one opens. */
    fun showDetailPage() {
        showNowPlaying = false
        showWebDav = false
        showNavidrome = false
        showSources = false
        showIntegrations = false
    }

    fun selectTab(tab: MusicTab) {
        openPlaylistId = null
        showIntegrations = false
        showWebDav = false
        showSources = false
        showNavidrome = false
        // Leave a mood/genre detail instead of keeping it as a hidden overlay that would
        // swallow the first Back press on the new tab.
        if (state.explore.selected != null) viewModel.closeMood()
        if (state.detail.open) viewModel.closeDetail()
        viewModel.selectTab(tab)
    }

    // Sent here from elsewhere: open on Local (Settings › Downloads › Google Drive), or play something and show Now playing (the Downloads page's Music tab).
    LaunchedEffect(Unit) {
        if (MusicLaunch.takeLocal()) selectTab(MusicTab.LOCAL)
        MusicLaunch.takePlay()?.let { (songs, index) ->
            MusicPlayer.init(context)
            play(songs, index)
        }
    }

    val musicOverlayOpen = showNowPlaying || state.detail.open ||
        state.explore.selected != null || openPlaylistId != null ||
        showSettings || showDownloads || showParty || showWebDav ||
        showIntegrations || showSources || showNavidrome || showAccount || musicVideo != null

    // Re-anchor focus to the selected top tab whenever the tab changes or an overlay closes.
    // Without this, tapping a tab (which does not move focus) or closing Integrations leaves
    // the remote with no focused control, and the next D-pad press lands somewhere random.
    LaunchedEffect(state.tab, musicOverlayOpen) {
        if (!musicOverlayOpen) {
            kotlinx.coroutines.delay(250)
            runCatching { topNavFocus.requestFocus() }
        }
    }

    BackHandler(
        enabled = showNowPlaying || state.detail.open ||
            state.explore.selected != null || openPlaylistId != null
    ) {
        when {
            showNowPlaying -> showNowPlaying = false
            state.detail.open -> viewModel.closeDetail()
            openPlaylistId != null -> openPlaylistId = null
            else -> viewModel.closeMood()
        }
    }

    // Music is a menu page like Live TV/Sports. At its root, Back opens Nuvio's side menu
    // instead of letting the navigation stack pop back to Home. Overlays and the open menu
    // keep their own Back handling.
    // Like Home: the first Back takes the highlight to the first card of its row, the next one opens the menu.
    val rowBack = com.nuvio.tv.livetv.mui.rememberMuiRowBack()
    BackHandler(enabled = !musicOverlayOpen && !sidebarExpanded) {
        if (!rowBack()) openNuvioSidebar()
    }

    MusicTextTheme {
        Column(
            Modifier
                .fillMaxSize()
                .muiScreenBackground()
        ) {
            MusicTopNavigation(
                selectedTab = state.tab,
                onTabSelected = ::selectTab,
                playback = playback,
                accountName = account.accountName,
                accountAvatar = account.accounts.firstOrNull { it.selected }?.avatar,
                partyRunning = party.running,
                onOpenNowPlaying = { showNowPlaying = true },
                onOpenAccount = { showAccount = true },
                onOpenSettings = { showSettings = true },
                onOpenParty = { showParty = true },
                onOpenNuvioMenu = { openNuvioSidebar() },
                initialFocus = topNavFocus,
                downTarget = if (searchBoxShown) searchBoxFocus else null
            )
            if (playback.error != null && playback.song == null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 26.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MusicPalette.error.copy(alpha = 0.2f))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = playback.error.orEmpty(),
                        color = MusicPalette.error,
                        fontSize = 13.sp
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    showWebDav -> MusicWebDavScreen(
                        onClose = {
                            showWebDav = false
                            showIntegrations = true
                        },
                        onPlay = { songs, index ->
                            showWebDav = false
                            showIntegrations = false
                            MusicPlayer.playQueue(songs, index)
                            showNowPlaying = true
                        }
                    )
                    showNavidrome -> MusicNavidromeScreen(
                        onClose = {
                            showNavidrome = false
                            showIntegrations = true
                        },
                        onPlay = { songs, index ->
                            showNavidrome = false
                            showIntegrations = false
                            MusicPlayer.playQueue(songs, index)
                            showNowPlaying = true
                        }
                    )
                    showSources -> MusicSourcesScreen(
                        onClose = {
                            showSources = false
                            showIntegrations = true
                        }
                    )
                    showIntegrations -> MusicIntegrationsScreen(
                        onClose = { showIntegrations = false },
                        onOpenWebDav = {
                            showIntegrations = false
                            showWebDav = true
                        },
                        onOpenNavidrome = {
                            showIntegrations = false
                            showNavidrome = true
                        },
                        onOpenSources = {
                            showIntegrations = false
                            showSources = true
                        }
                    )
                    state.detail.open -> MusicDetailScreen(
                        state = state.detail,
                        onBack = viewModel::closeDetail,
                        onPlay = { index ->
                            viewModel.playDetail(index)
                            showNowPlaying = true
                        },
                        onRetry = {
                            val detail = state.detail
                            viewModel.openDetail(
                                browseId = detail.browseId,
                                title = detail.title,
                                subtitle = detail.subtitle,
                                thumbnailUrl = detail.thumbnailUrl,
                                type = detail.type
                            )
                        },
                        onShelfItemClick = ::openShelfItem,
                        onLoadMore = viewModel::loadMoreDetail,
                        onDownload = viewModel::downloadDetail
                    )
                    state.tab == MusicTab.HOME -> MusicHomeScreen(
                        state = state.home,
                        onShelfItemClick = ::openShelfItem,
                        onHeroDetails = { item ->
                            item.browseId?.let { id ->
                                viewModel.openDetail(
                                    browseId = id,
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    thumbnailUrl = item.thumbnailUrl,
                                    type = browseTypeOf(id)
                                )
                            }
                        },
                        onLoadMore = viewModel::loadMoreHome,
                        onRetry = viewModel::loadHome,
                        recentSongs = recents.map { it.toSong() },
                        localPlaylists = playlists,
                        accountPlaylists = state.accountLibrary.playlists,
                        onPlayCurated = { songs, index -> play(songs, index) },
                        onPlayMix = { mix -> play(mix.tracks, 0) },
                        onOpenLocalPlaylist = { playlist ->
                            openPlaylistId = playlist.id
                            viewModel.selectTab(MusicTab.LIBRARY)
                        },
                        onOpenAccountPlaylist = { playlist ->
                            viewModel.openDetail(
                                browseId = "account:playlist:${playlist.id}",
                                title = playlist.title,
                                subtitle = context.getString(R.string.music_screen_playlist),
                                thumbnailUrl = playlist.thumbnailUrl,
                                type = BrowseType.PLAYLIST
                            )
                        }
                    )
                    state.tab == MusicTab.DISCOVER -> MusicDiscoverScreen(
                        curation = state.home.curation,
                        loading = state.home.curationLoading,
                        onPlaySongs = { songs, index -> play(songs, index) },
                        onOpenRelease = { release ->
                            viewModel.openDetail(
                                browseId = release.browseId,
                                title = release.title,
                                subtitle = release.artist,
                                thumbnailUrl = release.thumbnailUrl,
                                type = BrowseType.ALBUM
                            )
                        },
                        onOpenArtist = { artist ->
                            viewModel.openDetail(
                                browseId = artist.browseId,
                                title = artist.name,
                                subtitle = context.getString(R.string.music_p2_artist),
                                thumbnailUrl = artist.thumbnailUrl,
                                type = BrowseType.ARTIST
                            )
                        }
                    )
                    state.tab == MusicTab.EXPLORE -> MusicExploreScreen(
                        state = state.explore,
                        onMoodClick = viewModel::openMood,
                        onMoodBack = viewModel::closeMood,
                        onShelfItemClick = ::openShelfItem,
                        onPlayShelfItem = { shelf, index ->
                            viewModel.playShelfItem(shelf, index)
                            showNowPlaying = true
                        },
                        onRetry = viewModel::loadExplore
                    )
                    state.tab == MusicTab.LIBRARY && openPlaylist != null ->
                        MusicLocalPlaylistScreen(
                            playlist = openPlaylist,
                            onBack = { openPlaylistId = null },
                            onPlay = { index ->
                                play(openPlaylist.songs.map { it.toSong() }, index)
                            },
                            onDelete = {
                                MusicLibrary.deletePlaylist(openPlaylist.id)
                                openPlaylistId = null
                            }
                        )
                    state.tab == MusicTab.LIBRARY -> MusicLibraryScreen(
                        liked = liked.map { it.toSong() },
                        recents = recents.map { it.toSong() },
                        playlists = playlists,
                        accountName = account.accountName,
                        accountLiked = state.accountLibrary.liked,
                        accountPlaylists = state.accountLibrary.playlists,
                        accountLoading = state.accountLibrary.loading,
                        onRefreshAccount = { viewModel.loadAccountLibrary() },
                        onOpenAccountPlaylist = { playlist ->
                            viewModel.openDetail(
                                browseId = "account:playlist:${playlist.id}",
                                title = playlist.title,
                                subtitle = context.getString(R.string.music_screen_youtube_account),
                                thumbnailUrl = playlist.thumbnailUrl,
                                type = BrowseType.PLAYLIST
                            )
                        },
                        onCreatePlaylist = {
                            val created = MusicLibrary.createPlaylist()
                            openPlaylistId = created.id
                        },
                        onOpenPlaylist = { playlist -> openPlaylistId = playlist.id },
                        onOpenAlbum = { song -> viewModel.openAlbum(song) },
                        onOpenArtist = { song -> viewModel.openArtist(song) },
                        onOpenLocal = { selectTab(MusicTab.LOCAL) },
                        onPlay = { songs, index -> play(songs, index) },
                    )
                    state.tab == MusicTab.LOCAL -> MusicLocalScreen(
                        onPersonalLibrary = onPersonalLibrary,
                        onPlay = { songs, index -> play(songs, index) }
                    )
                    else -> MusicSearchScreen(
                        state = state.search,
                        onQueryChange = viewModel::onSearchQueryChanged,
                        onSubmit = { query ->
                            viewModel.submitSearch(query)
                        },
                        onFilterChange = viewModel::setSearchFilter,
                        onTrackClick = { song ->
                            val (songs, index) = state.search.queueFrom(song)
                            play(songs, index)
                        },
                        onBrowseClick = { item ->
                            viewModel.openDetail(
                                browseId = item.browseId,
                                title = item.title,
                                subtitle = item.subtitle,
                                thumbnailUrl = item.thumbnailUrl,
                                type = item.type
                            )
                        },
                        onLoadMore = viewModel::loadMoreSearch,
                        boxFocus = searchBoxFocus,
                        onBoxShown = { searchBoxShown = it }
                    )
                }
            }
        }
    }

    if (showNowPlaying) {
        MusicNowPlayingDialog(onClose = { viewModel.cancelPendingDetailNavigation(); showNowPlaying = false }) { panels ->
            MusicNowPlayingScreen(
                panels = panels,
                onClose = { viewModel.cancelPendingDetailNavigation(); showNowPlaying = false },
                onOpenSettings = { viewModel.cancelPendingDetailNavigation(); showSettings = true },
                onOpenMusicVideo = { video, startPositionMs ->
                    viewModel.cancelPendingDetailNavigation()
                    videoLookup.cancel()
                    MusicPlayer.pause()
                    musicVideo = MusicVideoRequest(video, startPositionMs, MusicPlayer.state.value.song?.videoId)
                    showNowPlaying = false
                },
                onOpenArtist = { song ->
                    viewModel.openArtist(song) { showDetailPage() }
                },
                onOpenAlbum = { song ->
                    viewModel.openAlbum(song) { showDetailPage() }
                }
            )
        }
    }

    musicVideo?.let { request ->
        MusicOverlayDialog(onDismiss = {
            videoLookup.cancel()
            musicVideo = null
            showNowPlaying = true
            if (!MusicPlayer.state.value.isPlaying) MusicPlayer.toggle()
        }) {
            MusicVideoPlayerScreen(
                video = request.video,
                startPositionMs = request.startPositionMs,
                onClose = ::closeVideo,
                onSkip = { skipVideo(it) },
                onSelectQueue = ::selectVideoQueue,
                onEnded = { skipVideo(1, auto = true) }
            )
        }
    }

    if (showSettings) {
        MusicOverlayDialog(onDismiss = { showSettings = false }) {
            MusicSettingsScreen(
                onClose = { showSettings = false },
                // Integrations (Last.fm, music sources, your own server) live in ⚙ now, not in the tab row.
                onOpenIntegrations = {
                    showSettings = false
                    showNowPlaying = false
                    showIntegrations = true
                    showWebDav = false
                    showNavidrome = false
                    showSources = false
                }
            )
        }
    }

    if (showDownloads) {
        MusicOverlayDialog(onDismiss = { showDownloads = false }) {
            MusicDownloadsScreen(
                onClose = { showDownloads = false },
                onPlay = { songs, index ->
                    showDownloads = false
                    MusicPlayer.playQueue(songs, index)
                    showNowPlaying = true
                }
            )
        }
    }

    // A song was picked to download before any download folder was chosen: ask where downloads go, then carry on.
    val songsWaiting by MusicDownloads.state.collectAsState()
    val folderProfile = com.nuvio.tv.livetv.ondemand.activeDownloadProfile()
    if (songsWaiting.needsFolder.isNotEmpty() && folderProfile != null) {
        com.nuvio.tv.livetv.ondemand.PlaylistDownloadFolderPicker(
            profile = folderProfile,
            onChosen = { MusicDownloads.folderAnswered(true) },
            onDismiss = { MusicDownloads.folderAnswered(false) },
        )
    }

    if (showParty) {
        MusicOverlayDialog(onDismiss = { showParty = false }) {
            MusicPartyScreen(onClose = { showParty = false })
        }
    }

    if (showAccount) {
        MusicOverlayDialog(onDismiss = { showAccount = false }) {
            MusicAccountScreen(
                account = account,
                onClose = { showAccount = false },
                onSignIn = { accountViewModel.startSignIn() },
                onCancelSignIn = { accountViewModel.cancelSignIn() },
                onSelectAccount = { id ->
                    accountViewModel.selectAccount(id) { viewModel.reloadForAccount() }
                },
                onAddAccount = { accountViewModel.startSignIn() },
                onShare = accountViewModel::setShared,
                onSignOut = {
                    accountViewModel.signOut { viewModel.reloadForAccount() }
                }
            )
        }
    }
}

@Composable
private fun MusicTextTheme(content: @Composable () -> Unit) {
    val base = LocalTextStyle.current
    val density = LocalDensity.current
    // Music's text follows the app's font (Settings > Appearance > Fonts) like the other pages.
    androidx.tv.material3.MaterialTheme.typography.bodyMedium.fontFamily?.let { MusicFonts.family = it }
    CompositionLocalProvider(
        LocalTextStyle provides base.copy(fontFamily = MusicSans),
        // Music is a dense, editorial section; the TV UI reads better slightly tighter than
        // the host shell. One scale here keeps every screen, row and overlay consistent.
        // Interface size (Settings) makes the whole section bigger or smaller, like the other pages.
        LocalDensity provides Density(
            density = density.density * MUSIC_UI_SCALE * ModernPrefs.sizeFactor,
            fontScale = density.fontScale
        )
    ) {
        content()
    }
}

internal class NowPlayingPanels {
    var showPlaylistPicker by mutableStateOf(false)
    var lyricsExpanded by mutableStateOf(false)
}

// Keep Back registration in the dialog window, outside the rapidly recomposing
// player. Read the current panel at dispatch time, including during track changes.
@Composable
internal fun MusicNowPlayingDialog(
    onClose: () -> Unit,
    content: @Composable (NowPlayingPanels) -> Unit
) {
    val panels = remember { NowPlayingPanels() }
    MusicOverlayDialog(
        dismissOnBackPress = true,
        holdScreenSaver = true,
        onDismiss = {
            when {
                panels.showPlaylistPicker -> panels.showPlaylistPicker = false
                panels.lyricsExpanded -> panels.lyricsExpanded = false
                else -> onClose()
            }
        }
    ) {
        content(panels)
    }
}

@Composable
private fun MusicOverlayDialog(
    onDismiss: () -> Unit,
    dismissOnBackPress: Boolean = false,
    holdScreenSaver: Boolean = false,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = false
        )
    ) {
        // Remote presses here count as activity; Now playing also keeps the screen saver away while open.
        com.nuvio.tv.ui.screens.ambient.AmbientWatchingWindow(watching = holdScreenSaver)
        MusicTextTheme {
            Box(Modifier.fillMaxSize()) {
                content()
            }
        }
    }
}

@Composable
private fun MusicTopNavigation(
    selectedTab: MusicTab,
    onTabSelected: (MusicTab) -> Unit,
    playback: MusicPlayerStore.State,
    accountName: String?,
    accountAvatar: String?,
    partyRunning: Boolean,
    onOpenNowPlaying: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenParty: () -> Unit,
    onOpenNuvioMenu: () -> Unit,
    initialFocus: FocusRequester,
    downTarget: FocusRequester? = null
) {
    // The same top bar as the other new-look pages (Calendar, Recordings, Downloads): round tab buttons on the
    // left (the tab you're on shows its name), then Now playing, Party, the account, a plain round ⚙ and the
    // clock on the right. Drawn at the new look's scale, so it matches those pages whatever Music's own size.
    MusicMuiScale {
        Row(
            // Same height from the top as the other new-look pages (level with the navigation pill, or 27 from
            // the top); it used to sit higher than those pages.
            Modifier.muiTopBarInset(MuiChrome.reserveNavPill, 27.dp, MuiTopBarRowHeight)
                .padding(horizontal = MuiMargin).muiTopBarRow()
                // On the Search page, Down from any top-bar button lands on the search bar (it used to skip it and go
                // to the filter buttons under it).
                .focusProperties { if (downTarget != null) down = downTarget },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap)
        ) {
            val tabs = listOf(
                Triple(MusicTab.HOME, R.string.music_tab_home, Icons.Default.Home),
                Triple(MusicTab.DISCOVER, R.string.music_tab_discover, Icons.Default.Explore),
                Triple(MusicTab.EXPLORE, R.string.music_tab_explore, Icons.Default.GridView),
                Triple(MusicTab.LIBRARY, R.string.music_tab_library, Icons.Default.LibraryMusic),
                Triple(MusicTab.LOCAL, R.string.music_tab_local, Icons.Default.Folder),
                Triple(MusicTab.SEARCH, R.string.music_tab_search, Icons.Default.Search),
            )
            tabs.forEachIndexed { index, (tab, label, icon) ->
                // Left from the first tab opens Nuvio's menu, like the other pages.
                val leftEdge = if (index == 0) Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                        onOpenNuvioMenu(); true
                    } else false
                } else Modifier
                MuiTopRound(
                    icon, stringResource(label),
                    selected = selectedTab == tab, showName = selectedTab == tab,
                    modifier = leftEdge,
                    requester = if (selectedTab == tab) initialFocus else null,
                    onClick = { onTabSelected(tab) },
                )
            }
            // The small player takes only the room that is left, so the clock is never cut off.
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                if (playback.song != null) NowPlayingChip(playback = playback, onClick = onOpenNowPlaying)
            }
            // Party stays filled in the theme colour while a party is running.
            MuiTopRound(Icons.Default.Groups, stringResource(R.string.music_sidebar_party), selected = partyRunning, onClick = onOpenParty)
            MusicAccountButton(name = accountName, avatar = accountAvatar, onClick = onOpenAccount)
            MuiTopRound(Icons.Default.Settings, stringResource(R.string.music_settings_content_description), onClick = onOpenSettings)
            MuiTopClock(Modifier.padding(start = MuiTopBarClockGap - MuiTopBarGap))
        }
    }
}

/**
 * Lays [content] out at the new look's scale ([MuiScale]'s 1280-wide design, following Interface size) even though the
 * Music page itself is drawn at its own density, so the top bar is the same size as on Calendar or Recordings.
 */
@Composable
private fun MusicMuiScale(content: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val screenDensity = LocalContext.current.resources.displayMetrics.density
    val k = (minOf(configuration.screenWidthDp / 1280f, configuration.screenHeightDp / 720f) * ModernPrefs.sizeFactor)
        .coerceIn(0.5f, 2.4f)
    val fontScale = LocalDensity.current.fontScale
    MuiTheme {
        CompositionLocalProvider(
            LocalDensity provides Density(screenDensity * k, fontScale),
            LocalMuiK provides k,
            LocalMuiScaled provides true,
        ) { content() }
    }
}

@Composable
private fun NowPlayingChip(
    playback: MusicPlayerStore.State,
    onClick: () -> Unit
) {
    MuiFocusBox(Modifier, shape = RoundedCornerShape(50), scale = 1f, onClick = onClick) { _ ->
        Row(
            Modifier
                .height(MuiTopBarHeight)
                .widthIn(max = 260.dp)
                .clip(RoundedCornerShape(50))
                .background(Mui.Card)
                .padding(start = 7.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MusicArtwork(
                url = playback.song?.thumbnailUrl,
                modifier = Modifier.size(30.dp),
                cornerRadius = 15.dp,
                iconSize = 13.dp,
                artworkPx = 180
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f, fill = false)) {
                MuiText(playback.song?.title.orEmpty(), size = 14, weight = FontWeight.SemiBold)
                MuiText(playback.song?.artist.orEmpty(), size = 12, color = Mui.Dim)
            }
            Spacer(Modifier.width(8.dp))
            MusicPlayingIndicator(
                playing = playback.isPlaying,
                modifier = Modifier.width(14.dp)
            )
        }
    }
}

@Composable
private fun MusicAccountButton(name: String?, avatar: String?, onClick: () -> Unit) {
    val label = name ?: stringResource(R.string.music_p2_sign_in_to_youtube_music)
    if (avatar == null) {
        MuiTopRound(Icons.Default.AccountCircle, label, onClick = onClick)
        return
    }
    // With a signed-in account the round button shows its picture; its name shows while highlighted.
    MuiFocusBox(Modifier, shape = RoundedCornerShape(50), scale = 1f, onClick = onClick) { focused ->
        Row(
            Modifier
                .height(MuiTopBarHeight)
                .widthIn(min = MuiTopBarHeight)
                .clip(RoundedCornerShape(50))
                .background(Mui.Card)
                .padding(horizontal = if (focused) 7.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            AsyncImage(
                model = avatar,
                contentDescription = if (focused) null else label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(30.dp).clip(CircleShape)
            )
            if (focused) {
                Spacer(Modifier.width(8.dp))
                MuiText(label, size = 16, modifier = Modifier.padding(end = 7.dp))
            }
        }
    }
}

/** The browse id prefixes YouTube Music uses, for cards that don't carry a type. */
private fun browseTypeOf(browseId: String): BrowseType = when {
    browseId.startsWith("MPREb") -> BrowseType.ALBUM
    browseId.startsWith("UC") -> BrowseType.ARTIST
    browseId.startsWith("VL") || browseId.startsWith("PL") ||
        browseId.startsWith("OLAK5uy_") -> BrowseType.PLAYLIST
    else -> BrowseType.OTHER
}
