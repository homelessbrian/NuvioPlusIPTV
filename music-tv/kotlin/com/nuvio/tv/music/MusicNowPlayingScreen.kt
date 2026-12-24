/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicNowPlayingScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.livetv.mui.muiScreenBackground
import kotlin.math.abs
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.layout.FlowRow
import com.nuvio.tv.livetv.mui.Mui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

private enum class NowPlayingTab(@androidx.annotation.StringRes val labelRes: Int) {
    LYRICS(R.string.music_p2_lyrics),
    QUEUE(R.string.music_p2_up_next),
    INFO(R.string.music_p2_info)
}

@Composable
internal fun MusicNowPlayingScreen(
    panels: NowPlayingPanels,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMusicVideo: (Song, Long) -> Unit,
    onOpenArtist: (Song) -> Unit,
    onOpenAlbum: (Song) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by MusicPlayer.state.collectAsState()
    val liked by MusicLibrary.liked.collectAsState()
    val playlists by MusicLibrary.playlists.collectAsState()
    val downloads by MusicDownloads.state.collectAsState()
    val scope = rememberCoroutineScope()
    val lyricsViewModel = androidx.lifecycle.viewmodel.compose.viewModel<MusicLyricsViewModel> { MusicLyricsViewModel() }
    val lyricsState by lyricsViewModel.state.collectAsState()
    val song = state.song
    val isLiked = song?.videoId?.let { id -> liked.any { it.videoId == id } } == true
    val downloadEntry = song?.videoId?.let { downloads.entry(it) }
    val downloadStarting = song?.videoId?.let { downloads.starting.containsKey(it) } == true
    val downloadActive = downloadStarting ||
        downloadEntry?.status == MusicDownloadStatus.DOWNLOADING ||
        downloadEntry?.status == MusicDownloadStatus.QUEUED ||
        downloadEntry?.status == MusicDownloadStatus.PAUSED
    val downloaded = downloadEntry?.status == MusicDownloadStatus.COMPLETE
    val downloadProgress: Float? = when {
        downloaded -> 1f
        downloadStarting -> 0f
        downloadEntry?.status == MusicDownloadStatus.DOWNLOADING ||
            downloadEntry?.status == MusicDownloadStatus.QUEUED ||
            downloadEntry?.status == MusicDownloadStatus.PAUSED ->
            downloadEntry.progress
        else -> null
    }
    val playFocus = remember { FocusRequester() }
    val firstPickerFocus = remember { FocusRequester() }
    val artistFocus = remember { FocusRequester() }
    val likeFocus = remember { FocusRequester() }
    val canOpenArtist = song?.artist?.isNotBlank() == true
    var artistFocused by remember { mutableStateOf(false) }
    // Account/home rows don't always carry the album; the watch queue entry does.
    var albumInfo by remember(song?.videoId) { mutableStateOf<Pair<String?, String?>?>(null) }
    LaunchedEffect(song?.videoId, song?.albumId, song?.albumName) {
        val current = song ?: return@LaunchedEffect
        if ((!current.albumId.isNullOrBlank() && !current.albumName.isNullOrBlank()) ||
            current.localUri != null
        ) {
            return@LaunchedEffect
        }
        albumInfo = withContext(Dispatchers.IO) {
            YtMusicRepository.trackLinks(current.videoId).getOrNull()
                ?.let { it.albumId to it.albumName }
        }
    }
    val albumId = song?.albumId?.takeIf { it.isNotBlank() } ?: albumInfo?.first
    val albumName = song?.albumName?.takeIf { it.isNotBlank() } ?: albumInfo?.second
    val canOpenAlbum = albumId != null && song?.localUri == null
    val albumLabel = albumName?.takeIf { it.isNotBlank() }
        ?: if (canOpenAlbum) stringResource(R.string.music_p2_album) else null
    val albumFocus = remember { FocusRequester() }
    var albumFocused by remember { mutableStateOf(false) }
    val windowInfo = LocalWindowInfo.current
    val colors = musicAuroraColors(song?.thumbnailUrl ?: song?.title)
    val playInteraction = remember { MutableInteractionSource() }
    val playFocused by playInteraction.collectIsFocusedAsState()
    var nowTab by remember { mutableStateOf(NowPlayingTab.LYRICS) }

    DisposableEffect(Unit) {
        MusicPlayer.setFastProgress(true)
        onDispose { MusicPlayer.setFastProgress(false) }
    }

    LaunchedEffect(song?.videoId) {
        panels.lyricsExpanded = false
        lyricsViewModel.load(song)
        MusicPlayer.prepareVideoForCurrentTrack()
    }

    LaunchedEffect(panels.showPlaylistPicker) {
        if (panels.showPlaylistPicker) {
            withFrameNanos { }
            runCatching { firstPickerFocus.requestFocus() }
        }
    }

    LaunchedEffect(windowInfo) {
        // A dialog's window receives focus after its content composes. Wait for that focus,
        // then hand the remote to the play button. Only once: a menu closing over this page
        // focuses the window again, and the highlight should stay on the button that opened it.
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        runCatching { playFocus.requestFocus() }
    }

    Box(modifier.fillMaxSize().muiScreenBackground()) {
        // With a background colour the page is already tinted; the soft wash is for the flat look.
        if (!com.nuvio.tv.livetv.mui.Mui.backdropOn) {
            MusicAuroraBackground(
                seed = song?.thumbnailUrl ?: song?.title,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MusicPalette.background.copy(alpha = 0.33f),
                                MusicPalette.background.copy(alpha = 0.8f),
                                MusicPalette.background
                            )
                        )
                    )
            )
        }

        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 14.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NowHeaderButton(
                    icon = Icons.Default.KeyboardArrowDown,
                    label = stringResource(R.string.music_p2_close),
                    modifier = Modifier.focusProperties { down = playFocus },
                    onClick = onClose
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    text = stringResource(R.string.music_p2_now_playing),
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 11.sp,
                    letterSpacing = 2.4.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                if (song != null && song.localUri.isNullOrBlank()) {
                    NowHeaderButton(
                        icon = when {
                            downloaded -> Icons.Default.DownloadDone
                            downloadActive || downloadStarting -> Icons.Default.Close
                            downloadEntry?.status == MusicDownloadStatus.FAILED ->
                                Icons.Default.Refresh
                            else -> Icons.Default.Download
                        },
                        label = when {
                            downloaded -> stringResource(R.string.music_p2_downloaded)
                            downloadActive || downloadStarting -> stringResource(R.string.music_p2_cancel_download)
                            downloadEntry?.status == MusicDownloadStatus.FAILED ->
                                stringResource(R.string.music_p2_retry_download)
                            else -> stringResource(R.string.music_p2_download_this_track)
                        },
                        active = downloaded,
                        progress = downloadProgress,
                        onClick = {
                            when {
                                downloaded -> Unit
                                downloadActive || downloadStarting ->
                                    MusicDownloads.cancel(song.videoId)
                                downloadEntry?.status == MusicDownloadStatus.FAILED ->
                                    MusicDownloads.retry(downloadEntry)
                                else -> MusicDownloads.download(song)
                            }
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                }
                NowHeaderButton(
                    icon = if (panels.lyricsExpanded) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    label = if (panels.lyricsExpanded) stringResource(R.string.music_p2_exit_canvas) else stringResource(R.string.music_p2_canvas_lyrics),
                    active = panels.lyricsExpanded,
                    onClick = {
                        panels.lyricsExpanded = !panels.lyricsExpanded
                        if (panels.lyricsExpanded) nowTab = NowPlayingTab.LYRICS
                    }
                )
                Spacer(Modifier.width(8.dp))
                NowHeaderButton(
                    icon = Icons.Default.Settings,
                    label = stringResource(R.string.music_settings_screen_title),
                    onClick = onOpenSettings
                )
            }

            Spacer(Modifier.height(10.dp))

            if (panels.lyricsExpanded) {
                LyricsPanel(
                    state = lyricsState,
                    positionMs = state.positionMs,
                    expanded = true,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            } else {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val artWidth = nowPlayingArtWidth(maxWidth)
                // With a big Interface size a two-line title must leave room for the lyrics and Up next.
                val titleSize = if (maxHeight < 440.dp) 30 else 42
                Row(
                    Modifier.fillMaxSize(),
                    // Artwork and details sit together as one group, centred on the screen.
                    horizontalArrangement = Arrangement.spacedBy(NOW_PLAYING_GAP, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.foundation.layout.BoxWithConstraints(
                        Modifier.width(artWidth).fillMaxHeight(),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        // With a big Interface size the artwork shrinks to fit its space instead of
                        // being cut off; at normal sizes it stays 300.
                        val art = minOf(artWidth - 20.dp, if (constraints.hasBoundedHeight) maxHeight - 12.dp else 300.dp).coerceAtLeast(140.dp)
                        val f = art / 300.dp
                        Box(
                            Modifier.size(art),
                            contentAlignment = Alignment.Center
                        ) {
                            MusicVinyl(
                                colors = colors,
                                modifier = Modifier
                                    .size(246.dp * f)
                                    .offset(x = 44.dp * f, y = 8.dp * f),
                                spinning = state.isPlaying
                            )
                            MusicArtwork(
                                url = song?.thumbnailUrl,
                                modifier = Modifier.size(art),
                                cornerRadius = 20.dp,
                                iconSize = 72.dp,
                                artworkPx = 1200
                            )
                        }
                    }

                    Column(
                        Modifier.widthIn(max = NOW_PLAYING_DETAILS_WIDTH).weight(1f, fill = false).fillMaxHeight(),
                        verticalArrangement = Arrangement.Center
                    ) {
                        val source = song?.let {
                            state.playbackSource?.takeIf { name -> name.isNotBlank() }
                                ?: when {
                                    it.videoId.startsWith("webdav:") -> "WebDAV"
                                    it.videoId.startsWith("navidrome:") -> "Navidrome"
                                    it.localUri != null || it.videoId.startsWith("local:") -> stringResource(R.string.music_p2_this_device)
                                    else -> "YouTube"
                                }
                        }
                        Text(
                            text = source?.let { stringResource(R.string.music_p2_playing_from_source, it.uppercase()) }
                                ?: stringResource(R.string.music_p2_playing_from_nuvio_music),
                            color = MusicPalette.accentTeal,
                            fontSize = 10.sp,
                            letterSpacing = 1.8.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = song?.title ?: stringResource(R.string.music_p2_nothing_playing),
                            color = MusicPalette.text,
                            fontFamily = MusicDisplay,
                            fontSize = titleSize.sp,
                            lineHeight = (titleSize + 2).sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        val artistName = song?.artist.orEmpty()
                        val artistModifier = if (canOpenArtist) {
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (artistFocused) MusicPalette.surfaceFocused
                                    else Color.Transparent
                                )
                                .focusRequester(artistFocus)
                                .onFocusChanged { artistFocused = it.isFocused }
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown &&
                                        event.key == Key.DirectionDown
                                    ) {
                                        val next = if (canOpenAlbum) albumFocus else likeFocus
                                        runCatching { next.requestFocus() }
                                        true
                                    } else {
                                        false
                                    }
                                }
                                .clickable { song?.let(onOpenArtist) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        } else {
                            Modifier
                        }
                        Box(artistModifier) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = artistName,
                                    color = if (artistFocused) MusicPalette.accent
                                    else Color.White.copy(alpha = 0.78f),
                                    fontSize = 16.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.Default.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.music_p2_open_artist),
                                    tint = if (artistFocused) MusicPalette.accent
                                    else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        albumLabel?.let { name ->
                            Spacer(Modifier.height(3.dp))
                            val albumModifier = if (canOpenAlbum) {
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (albumFocused) MusicPalette.surfaceFocused
                                        else Color.Transparent
                                    )
                                    .focusRequester(albumFocus)
                                    .onFocusChanged { albumFocused = it.isFocused }
                                    .onPreviewKeyEvent { event ->
                                        if (event.type != KeyEventType.KeyDown) {
                                            return@onPreviewKeyEvent false
                                        }
                                        when (event.key) {
                                            Key.DirectionUp -> {
                                                val target = if (canOpenArtist) artistFocus else playFocus
                                                runCatching { target.requestFocus() }
                                                true
                                            }
                                            Key.DirectionDown -> {
                                                runCatching { likeFocus.requestFocus() }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                                    .clickable {
                                        song?.let {
                                            onOpenAlbum(it.copy(albumId = albumId, albumName = name))
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            } else {
                                Modifier
                            }
                            Box(albumModifier) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = name,
                                        color = if (albumFocused) MusicPalette.accent
                                        else Color.White.copy(alpha = 0.44f),
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (canOpenAlbum) {
                                        Spacer(Modifier.width(4.dp))
                                        Icon(
                                            Icons.Default.KeyboardArrowRight,
                                            contentDescription = stringResource(R.string.music_p2_open_album),
                                            tint = if (albumFocused) MusicPalette.accent
                                            else Color.White.copy(alpha = 0.30f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        // Wraps to a second row when the buttons don't fit, instead of squeezing the last ones away.
                        val places = remember { mutableMapOf<FocusRequester, Rect>() }
                        val timeBar = remember { FocusRequester() }
                        FlowRow(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = if (canOpenArtist) {
                                Modifier.onKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown &&
                                        event.key == Key.DirectionUp
                                    ) {
                                        runCatching { artistFocus.requestFocus() }
                                        true
                                    } else {
                                        false
                                    }
                                }
                            } else {
                                Modifier
                            }
                        ) {
                            MusicActionChip(
                                places = places,
                                timeBar = timeBar,
                                icon = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                label = if (isLiked) stringResource(R.string.music_p2_liked) else stringResource(R.string.music_p2_like),
                                modifier = Modifier.focusRequester(likeFocus),
                                active = isLiked,
                                onClick = {
                                    song?.let {
                                        val likedNow = MusicLibrary.toggleLike(it)
                                        when {
                                            it.videoId.startsWith("navidrome:") ->
                                                scope.launch(Dispatchers.IO) {
                                                    MusicNavidrome.setStarred(it, likedNow)
                                                }
                                            it.localUri.isNullOrBlank() ->
                                                MusicAccountRepository.syncLike(it, likedNow)
                                        }
                                    }
                                }
                            )
                            MusicActionChip(
                                places = places,
                                timeBar = timeBar,
                                icon = Icons.Default.PlaylistAdd,
                                label = stringResource(R.string.music_screen_playlist),
                                onClick = { if (song != null) panels.showPlaylistPicker = true }
                            )
                            if (song?.localUri == null) {
                                MusicActionChip(
                                    places = places,
                                    timeBar = timeBar,
                                    icon = Icons.Default.Radio,
                                    label = stringResource(R.string.music_p2_radio),
                                    onClick = { song?.let { MusicPlayer.startRadio(it) } }
                                )
                            }
                            MusicActionChip(
                                places = places,
                                timeBar = timeBar,
                                icon = Icons.Default.Shuffle,
                                label = if (state.shuffle) stringResource(R.string.music_p2_shuffle_on) else stringResource(R.string.music_p2_shuffle),
                                active = state.shuffle,
                                onClick = { MusicPlayer.setShuffle(!state.shuffle) }
                            )
                            MusicActionChip(
                                places = places,
                                timeBar = timeBar,
                                icon = if (state.repeatMode == RepeatMode.ONE) {
                                    Icons.Default.RepeatOne
                                } else {
                                    Icons.Default.Repeat
                                },
                                label = when (state.repeatMode) {
                                    RepeatMode.OFF -> stringResource(R.string.music_p2_repeat)
                                    RepeatMode.ALL -> stringResource(R.string.music_p2_repeat_all)
                                    RepeatMode.ONE -> stringResource(R.string.music_p2_repeat_one)
                                },
                                active = state.repeatMode != RepeatMode.OFF,
                                onClick = { MusicPlayer.cycleRepeat() }
                            )
                            if (state.videoAvailable && state.videoSong != null && song?.localUri == null) {
                                MusicActionChip(
                                    places = places,
                                    timeBar = timeBar,
                                    icon = Icons.Default.Videocam,
                                    label = stringResource(R.string.music_p2_music_video),
                                    active = false,
                                    onClick = {
                                        state.videoSong?.let { video ->
                                            MusicPlayer.pause()
                                            onOpenMusicVideo(video, MusicPlayer.videoStartPositionMs())
                                        }
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        val duration = state.durationMs.coerceAtLeast(1L)
                        NowSeekBar(
                            progress = (state.positionMs.toFloat() / duration).coerceIn(0f, 1f),
                            onSeekFraction = { fraction ->
                                MusicPlayer.seekTo((fraction * duration).toLong())
                            },
                            modifier = Modifier.fillMaxWidth().focusRequester(timeBar)
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatMusicTime(state.positionMs),
                                color = Color.White.copy(alpha = 0.42f),
                                fontSize = 10.sp
                            )
                            Text(
                                text = formatMusicTime(state.durationMs),
                                color = Color.White.copy(alpha = 0.42f),
                                fontSize = 10.sp
                            )
                        }

                        Spacer(Modifier.height(4.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TransportButton(Icons.Default.SkipPrevious, stringResource(R.string.music_p2_previous)) {
                                MusicPlayer.previous()
                            }
                            Spacer(Modifier.width(16.dp))
                            Box(
                                Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(MusicPalette.accent)
                                    .border(
                                        2.dp,
                                        if (playFocused) Mui.Text else Color.Transparent,
                                        CircleShape
                                    )
                                    .focusRequester(playFocus)
                                    .clickable(
                                        interactionSource = playInteraction,
                                        indication = null
                                    ) { MusicPlayer.toggle() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (state.isPlaying) stringResource(R.string.music_p2_pause) else stringResource(R.string.music_action_play),
                                    tint = Mui.onAccent,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Spacer(Modifier.width(16.dp))
                            TransportButton(Icons.Default.SkipNext, stringResource(R.string.music_p2_next)) {
                                MusicPlayer.next()
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NowPlayingTab.entries.forEach { tab ->
                                NowPlayingTabButton(
                                    label = stringResource(tab.labelRes),
                                    selected = nowTab == tab,
                                    onClick = { nowTab = tab }
                                )
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.10f))
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .padding(top = 7.dp)
                        ) {
                            when (nowTab) {
                                NowPlayingTab.LYRICS -> LyricsPanel(
                                    state = lyricsState,
                                    positionMs = state.positionMs,
                                    expanded = false,
                                    modifier = Modifier.fillMaxSize()
                                )
                                NowPlayingTab.QUEUE -> QueuePanel(
                                    state = state,
                                    playFocus = playFocus
                                )
                                NowPlayingTab.INFO -> NowInfoPanel(
                                    song = song,
                                    state = state,
                                    isLiked = isLiked
                                )
                            }
                        }
                        state.error?.let { error ->
                            Text(
                                text = error,
                                color = MusicPalette.error,
                                fontSize = 12.sp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                }
            }
        }

        if (panels.showPlaylistPicker) {
            PlaylistPickerOverlay(
                playlists = playlists,
                firstFocus = firstPickerFocus,
                onDismiss = { panels.showPlaylistPicker = false },
                onPick = { playlist ->
                    song?.let { MusicLibrary.addToPlaylist(playlist.id, it) }
                    panels.showPlaylistPicker = false
                },
                onCreate = {
                    val created = MusicLibrary.createPlaylist()
                    song?.let { MusicLibrary.addToPlaylist(created.id, it) }
                    panels.showPlaylistPicker = false
                }
            )
        }
    }
}

/**
 * Where [key] leads from button [from], which can be on one of several rows, or null to leave it to the
 * normal highlight search. That search goes past a second row with nothing right below or above the button,
 * and from the first button it goes past the time bar to Pause. With no row below, Down is [NOW_TIME_BAR].
 */
internal fun nextNowButton(places: List<Rect>, from: Int, key: Key, rtl: Boolean): Int? {
    val here = places.getOrNull(from) ?: return null
    fun sameRow(a: Rect, b: Rect) = abs(a.top - b.top) < a.height / 2
    val others = places.indices.filter { it != from }
    val below = others.filter { !sameRow(places[it], here) && places[it].top > here.top }
    val above = others.filter { !sameRow(places[it], here) && places[it].top < here.top }
    val nextRow = below.minByOrNull { places[it].top }?.let { first -> below.filter { sameRow(places[it], places[first]) } }
    val lastRow = above.maxByOrNull { places[it].top }?.let { last -> above.filter { sameRow(places[it], places[last]) } }
    val row = others.filter { sameRow(places[it], here) }
    fun List<Int>.nearest() = minByOrNull { abs(places[it].center.x - here.center.x) }
    return when (key) {
        Key.DirectionDown -> if (nextRow == null) NOW_TIME_BAR else nextRow.nearest()
        Key.DirectionUp -> lastRow?.nearest()
        // At the right end of a row: on to the next row, or back to the one before in a right-to-left language.
        Key.DirectionRight -> if (row.any { places[it].left > here.left }) null
        else (if (rtl) lastRow else nextRow)?.minByOrNull { places[it].left }
        Key.DirectionLeft -> if (row.any { places[it].left < here.left }) null
        else (if (rtl) nextRow else lastRow)?.maxByOrNull { places[it].left }
        else -> null
    }
}

internal const val NOW_TIME_BAR = -1

private val NOW_PLAYING_GAP = 48.dp
private val NOW_PLAYING_DETAILS_WIDTH = 560.dp

/** The artwork column in Now playing: 320 wide, less where the details beside it need the room. */
internal fun nowPlayingArtWidth(available: Dp): Dp =
    (available - NOW_PLAYING_GAP - NOW_PLAYING_DETAILS_WIDTH).coerceIn(200.dp, 320.dp)

@Composable
private fun NowHeaderButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    progress: Float? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(
                when {
                    focused -> MusicPalette.surfaceFocused
                    active -> MusicPalette.accent
                    else -> Color.White.copy(alpha = 0.09f)
                }
            )
            .border(
                1.dp,
                if (focused) Mui.accent else Color.White.copy(alpha = 0.14f),
                CircleShape
            )
            .drawBehind {
                if (progress != null) {
                    val stroke = 2.4.dp.toPx()
                    val inset = stroke / 2f
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(
                        color = Color.White.copy(alpha = 0.22f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke)
                    )
                    drawArc(
                        color = MusicPalette.accentTeal,
                        startAngle = -90f,
                        sweepAngle = 360f * progress.coerceIn(0f, 1f),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = when {
                focused -> Mui.Text
                active -> Mui.onAccent
                else -> Color.White.copy(alpha = 0.82f)
            },
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun NowPlayingTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    focused -> MusicPalette.surfaceRaised
                    selected -> MusicPalette.surface
                    else -> Color.Transparent
                }
            )
            .border(
                1.dp,
                when {
                    focused -> Mui.accent
                    selected -> MusicPalette.accent.copy(alpha = 0.35f)
                    else -> Color.Transparent
                },
                RoundedCornerShape(8.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label.uppercase(),
            color = if (selected) Color.White else Color.White.copy(alpha = 0.44f),
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .width(24.dp)
                .height(2.dp)
                .background(if (selected) MusicPalette.accent else Color.Transparent)
        )
    }
}

@Composable
private fun QueuePanel(
    state: MusicPlayerStore.State,
    playFocus: FocusRequester
) {
    if (state.upNext.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
            Text(
                text = if (state.repeatMode == RepeatMode.ALL) {
                    stringResource(R.string.music_p2_the_queue_starts_over_when)
                } else {
                    stringResource(R.string.music_p2_this_is_the_last_track)
                },
                color = MusicPalette.textMuted,
                fontSize = 12.sp
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        itemsIndexed(
            items = state.upNext,
            // The place in the whole queue, so a row keeps the highlight when the next song starts.
            key = { index, item -> "${item.videoId}#${state.index + 1 + index}" }
        ) { index, item ->
            UpNextRow(
                song = item,
                index = index,
                onDown = if (index == state.upNext.lastIndex) {
                    { runCatching { playFocus.requestFocus() }.isSuccess }
                } else {
                    null
                },
                onClick = {
                    // The picked row leaves this list.
                    runCatching { playFocus.requestFocus() }
                    MusicPlayer.jumpTo(state.index + 1 + index)
                }
            )
        }
    }
}

@Composable
private fun NowSeekBar(
    progress: Float,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(24.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> {
                        onSeekFraction((progress - 0.015f).coerceIn(0f, 1f))
                        true
                    }
                    Key.DirectionRight -> {
                        onSeekFraction((progress + 0.015f).coerceIn(0f, 1f))
                        true
                    }
                    else -> false
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (size.width > 0) {
                        onSeekFraction((offset.x / size.width).coerceIn(0f, 1f))
                    }
                }
            }
            .focusable()
    ) {
        val centerY = size.height / 2f
        val clamped = progress.coerceIn(0f, 1f)
        val knobX = (size.width * clamped).coerceIn(7.dp.toPx(), size.width - 7.dp.toPx())
        drawLine(
            color = Color.White.copy(alpha = 0.16f),
            start = Offset(0f, centerY),
            end = Offset(size.width, centerY),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White.copy(alpha = if (focused) 1f else 0.92f),
            start = Offset(0f, centerY),
            end = Offset(knobX, centerY),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round
        )
        if (focused) {
            drawCircle(
                color = MusicPalette.accent.copy(alpha = 0.28f),
                radius = 12.dp.toPx(),
                center = Offset(knobX, centerY)
            )
        }
        drawCircle(
            color = Color.White,
            radius = 6.dp.toPx(),
            center = Offset(knobX, centerY)
        )
    }
}

@Composable
private fun NowInfoPanel(song: Song?, state: MusicPlayerStore.State, isLiked: Boolean) {
    val duration = if (state.durationMs > 0L) {
        formatMusicTime(state.durationMs)
    } else {
        song?.durationText.orEmpty()
    }
    val fields = listOf(
        stringResource(R.string.music_p2_album) to (song?.albumName ?: stringResource(R.string.music_p2_single)),
        stringResource(R.string.music_p2_artist) to (song?.artist ?: stringResource(R.string.music_p2_unknown_artist)),
        stringResource(R.string.music_p2_duration) to duration.ifBlank { "—" },
        stringResource(R.string.music_p2_source) to if (song?.localUri != null) stringResource(R.string.music_p2_this_device) else stringResource(R.string.music_p2_streaming),
        stringResource(R.string.music_p2_format) to if (song?.isVideo == true) stringResource(R.string.music_p2_video_upload) else stringResource(R.string.music_p2_catalogue_track),
        stringResource(R.string.music_tab_library) to if (isLiked) stringResource(R.string.music_p2_liked) else stringResource(R.string.music_p2_not_liked)
    )
    Column(
        Modifier.fillMaxSize().padding(top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        fields.chunked(2).forEach { pair ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                pair.forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = label.uppercase(),
                            color = Color.White.copy(alpha = 0.38f),
                            fontSize = 8.sp,
                            letterSpacing = 1.2.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = value,
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsPanel(
    state: MusicLyricsViewModel.State,
    positionMs: Long,
    expanded: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxHeight()) {
        when (state) {
            MusicLyricsViewModel.State.Idle -> Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.TopStart
            ) {
                Text(
                    text = stringResource(R.string.music_p2_play_a_track_to_see),
                    color = MusicPalette.textMuted,
                    fontSize = 13.sp
                )
            }
            MusicLyricsViewModel.State.Loading -> Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = MusicPalette.accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(26.dp)
                )
            }
            MusicLyricsViewModel.State.Unavailable -> Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.TopStart
            ) {
                Text(
                    text = stringResource(R.string.music_lyrics_none),
                    color = MusicPalette.textMuted,
                    fontSize = 13.sp
                )
            }
            is MusicLyricsViewModel.State.Ready -> {
                val lyrics = state.lyrics
                val listState = rememberLazyListState()
                val timed = lyrics.hasTiming
                val current = if (timed) {
                    lyrics.lines.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
                } else {
                    -1
                }
                LaunchedEffect(current, lyrics.lines.size, expanded) {
                    if (timed && current >= 0) {
                        runCatching {
                            val viewport = listState.layoutInfo.viewportSize.height
                            val centerOffset = if (expanded && viewport > 0) {
                                -(viewport / 2 - 60)
                            } else {
                                0
                            }
                            listState.animateScrollToItem(
                                current.coerceIn(0, lyrics.lines.lastIndex.coerceAtLeast(0)),
                                scrollOffset = centerOffset
                            )
                        }
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    if (!timed) {
                        item(key = "lyrics-untimed") {
                            Text(
                                text = stringResource(R.string.music_p2_lyrics_aren_t_time_synced),
                                color = MusicPalette.textMuted,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                    itemsIndexed(
                        items = lyrics.lines,
                        key = { index, line -> "$index:${line.timeMs}" }
                    ) { index, line ->
                        if (line.isGap) {
                            Spacer(Modifier.height(if (expanded) 16.dp else 10.dp))
                        } else {
                            val isCurrent = index == current
                            val nextLineTime = lyrics.lines.getOrNull(index + 1)?.timeMs
                            val baseColor = when {
                                !timed -> Color.White.copy(alpha = 0.62f)
                                line.timeMs < positionMs -> Color.White.copy(alpha = 0.20f)
                                else -> Color.White.copy(alpha = 0.36f)
                            }
                            // A left-to-right wipe instead of a whole-line fill. Word timings
                            // drive it where the provider has them; line-synced lyrics sweep
                            // across their own slot up to the next stamp.
                            val sweepTarget = if (isCurrent) {
                                if (line.isWordSynced) {
                                    line.revealedChars(positionMs) /
                                        line.text.length.coerceAtLeast(1)
                                } else {
                                    val start = line.timeMs
                                    val end = line.sungUntilMs ?: nextLineTime ?: (start + 4_000L)
                                    (positionMs - start).toFloat() /
                                        (end - start).coerceAtLeast(1L)
                                }.coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            // The player reports position twice a second; tween between
                            // those updates so the wipe travels instead of stepping.
                            val sweep by animateFloatAsState(
                                targetValue = sweepTarget,
                                animationSpec = tween(durationMillis = 200, easing = LinearEasing),
                                label = "lyric-sweep"
                            )
                            val fontSize = when {
                                isCurrent && expanded -> 38.sp
                                isCurrent -> 22.sp
                                expanded -> 24.sp
                                else -> 16.sp
                            }
                            val lineHeight = if (expanded) 44.sp else 24.sp
                            val weight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                            var textLayout by remember(line.text, fontSize, expanded) {
                                mutableStateOf<TextLayoutResult?>(null)
                            }
                            Box(Modifier.fillMaxWidth()) {
                                Text(
                                    text = line.text,
                                    color = if (isCurrent) {
                                        Color.White.copy(alpha = 0.38f)
                                    } else {
                                        baseColor
                                    },
                                    fontFamily = if (expanded) MusicDisplay else null,
                                    fontSize = fontSize,
                                    fontWeight = weight,
                                    lineHeight = lineHeight,
                                    onTextLayout = { textLayout = it },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                val layout = textLayout
                                if (isCurrent && layout != null) {
                                    Canvas(Modifier.matchParentSize()) {
                                        val totalChars = line.text.length.coerceAtLeast(1)
                                        val revealed = sweep * totalChars
                                        for (lineIndex in 0 until layout.lineCount) {
                                            val start = layout.getLineStart(lineIndex)
                                            val end = layout.getLineEnd(lineIndex, visibleEnd = true)
                                            if (end <= start) continue
                                            val lineFraction = (
                                                (revealed - start) / (end - start).toFloat()
                                                ).coerceIn(0f, 1f)
                                            if (lineFraction <= 0f) continue
                                            val left = layout.getLineLeft(lineIndex)
                                            val right = layout.getLineRight(lineIndex)
                                            clipRect(
                                                left = left,
                                                top = layout.getLineTop(lineIndex),
                                                right = left + (right - left) * lineFraction,
                                                bottom = layout.getLineBottom(lineIndex)
                                            ) {
                                                drawText(
                                                    layout,
                                                    color = MusicPalette.accentTeal,
                                                    topLeft = Offset.Zero
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicActionChip(
    places: MutableMap<FocusRequester, Rect>,
    timeBar: FocusRequester,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    DisposableEffect(places) { onDispose { places.remove(requester) } }
    Row(
        modifier
            .focusRequester(requester)
            .onPlaced { places[requester] = it.boundsInParent() }
            .onKeyEvent { event ->
                val next = if (event.type == KeyEventType.KeyDown) {
                    val all = places.toList()
                    nextNowButton(all.map { it.second }, all.indexOfFirst { it.first === requester }, event.key, rtl)
                        ?.let { if (it == NOW_TIME_BAR) timeBar else all[it].first }
                } else null
                next != null && runCatching { next.requestFocus() }.isSuccess
            }
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    focused -> MusicPalette.surfaceFocused
                    active -> MusicPalette.accentSoft
                    else -> MusicPalette.surfaceRaised
                }
            )
            .border(
                2.dp,
                when {
                    focused -> Mui.accent
                    active -> MusicPalette.accent
                    else -> MusicPalette.border
                },
                RoundedCornerShape(50)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = when {
                focused -> Mui.Text
                active -> MusicPalette.accent
                else -> MusicPalette.textSecondary
            },
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            color = when {
                focused -> Mui.Text
                active -> MusicPalette.accent
                else -> MusicPalette.textSecondary
            },
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun PlaylistPickerOverlay(
    playlists: List<StoredPlaylist>,
    firstFocus: FocusRequester,
    onDismiss: () -> Unit,
    onPick: (StoredPlaylist) -> Unit,
    onCreate: () -> Unit
) {
    Box(
        Modifier.fillMaxSize().background(Color(0xD9000000)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MusicPalette.surface)
                .padding(24.dp)
        ) {
            Text(
                text = stringResource(R.string.music_p2_add_to_playlist),
                color = MusicPalette.text,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                modifier = Modifier.heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item(key = "new-playlist") {
                    PickerRow(
                        icon = Icons.Default.Add,
                        label = stringResource(R.string.music_action_new_playlist),
                        modifier = Modifier.focusRequester(firstFocus),
                        onClick = onCreate
                    )
                }
                itemsIndexed(
                    items = playlists,
                    key = { _, playlist -> playlist.id }
                ) { _, playlist ->
                    PickerRow(
                        icon = Icons.Default.PlaylistPlay,
                        label = playlist.name,
                        onClick = { onPick(playlist) }
                    )
                }
                item(key = "cancel") {
                    PickerRow(
                        icon = Icons.Default.Close,
                        label = stringResource(R.string.music_p2_cancel),
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) MusicPalette.surfaceFocused else Color.Transparent)
            .border(
                2.dp,
                if (focused) Mui.accent else Color.Transparent,
                RoundedCornerShape(10.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (focused) Color.White else MusicPalette.textSecondary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            color = MusicPalette.text,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UpNextRow(
    song: com.music.bitchord.data.model.Song,
    index: Int,
    modifier: Modifier = Modifier,
    onDown: (() -> Boolean)? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    // Hold OK: the song's menu (Play, Download…).
    var menu by remember { mutableStateOf(false) }
    val holdScope = androidx.compose.runtime.rememberCoroutineScope()
    val hold = remember { MusicHold() }
    if (menu) MusicSongMenu(song, onPlay = onClick, onClose = { menu = false })
    Row(
        modifier
            .fillMaxWidth()
            .height(58.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e -> hold.onKey(e, holdScope) { menu = true } }
            .clip(RoundedCornerShape(9.dp))
            .background(if (focused) Mui.Focus else Color.Transparent)
            .border(
                width = 2.dp,
                color = if (focused) Mui.accent else Color.Transparent,
                shape = RoundedCornerShape(9.dp)
            )
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    event.key == Key.DirectionDown &&
                    onDown != null
                ) {
                    if (onDown.invoke()) true else false
                } else false
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = (index + 1).toString(),
            color = MusicPalette.textMuted,
            fontSize = 12.sp,
            modifier = Modifier.width(18.dp)
        )
        MusicArtwork(
            url = song.thumbnailUrl,
            modifier = Modifier.size(40.dp),
            cornerRadius = 6.dp,
            iconSize = 16.dp
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title,
                color = MusicPalette.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.artist,
                color = MusicPalette.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        song.durationText?.let {
            Text(text = it, color = MusicPalette.textMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun TransportButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(if (focused) MusicPalette.surfaceFocused else Color.Transparent)
            .border(
                2.dp,
                if (focused) Mui.accent else Color.Transparent,
                CircleShape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(22.dp)
        )
    }
}
