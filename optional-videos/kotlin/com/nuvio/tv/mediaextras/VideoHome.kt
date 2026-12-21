/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.mediaextras

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import coil3.compose.AsyncImage
import com.nuvio.tv.settings.sharing.SharingPolicy
import com.nuvio.tv.youtube.YouTubeHistoryItem
import com.nuvio.tv.youtube.YouTubeProgress
import com.nuvio.tv.youtube.YouTubeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberHomeVideos(enabled: Boolean = true): List<YouTubeHistoryItem> {
    val access = LocalMediaAccess.current
    if (!enabled || access?.videos != true) return emptyList()
    val context = LocalContext.current.applicationContext
    val revision by YouTubeSettings.homeRowChanges.collectAsState()
    val rules by SharingPolicy.state.collectAsState()
    val slot = YouTubeSettings.homeSettingsSlot(access.profile, rules)
    return key(access.profile) {
        val entries by produceState(emptyList<YouTubeHistoryItem>(), revision, slot) {
            value = withContext(Dispatchers.IO) {
                if (YouTubeSettings.homeEnabled(context, access.profile))
                    YouTubeProgress.unfinished(context, access.profile) else emptyList()
            }
        }
        entries
    }
}

/**
 * The hero for a highlighted NuTube card on Home: the video's own picture and details, so the
 * last movie (and its trailer) doesn't stay up while you're on a YouTube video.
 */
object VideoHomeHero {
    private val _hero = kotlinx.coroutines.flow.MutableStateFlow<com.nuvio.tv.livetv.home.LiveHero?>(null)
    val hero: kotlinx.coroutines.flow.StateFlow<com.nuvio.tv.livetv.home.LiveHero?> = _hero

    /** Videos whose full-size picture exists (or the smaller one to use instead). */
    private val bestPicture = java.util.concurrent.ConcurrentHashMap<String, String>()

    internal fun show(hero: com.nuvio.tv.livetv.home.LiveHero) { _hero.value = hero }

    internal fun clear(cardKey: String? = null) {
        if (cardKey == null || _hero.value?.cardKey == cardKey) _hero.value = null
    }

    internal fun knownPicture(entry: YouTubeHistoryItem) = bestPicture[entry.videoId]

    /**
     * The full-size (1280×720) picture when YouTube has one; the saved card picture otherwise.
     * YouTube answers a missing full-size picture with an error, so it's tried once per video.
     */
    internal suspend fun resolvePicture(context: android.content.Context, entry: YouTubeHistoryItem): String {
        bestPicture[entry.videoId]?.let { return it }
        val big = "https://i.ytimg.com/vi/${entry.videoId}/maxresdefault.jpg"
        val ok = runCatching {
            coil3.SingletonImageLoader.get(context).execute(
                coil3.request.ImageRequest.Builder(context).data(big).build()
            ) is coil3.request.SuccessResult
        }.getOrDefault(false)
        return (if (ok) big else entry.posterOrStill).also { bestPicture[entry.videoId] = it }
    }
}

private fun videoHero(context: android.content.Context, entry: YouTubeHistoryItem, backdrop: String): com.nuvio.tv.livetv.home.LiveHero {
    val left = (entry.durationMs - entry.positionMs).coerceAtLeast(0L)
    val now = System.currentTimeMillis()
    return com.nuvio.tv.livetv.home.LiveHero(
        rowKey = VIDEO_HOME_ROW_KEY,
        cardKey = entry.videoId,
        title = entry.title,
        overline = listOfNotNull(context.getString(R.string.media_videos_enabled), entry.channel?.takeIf { it.isNotBlank() })
            .joinToString(" · "),
        status = if (entry.durationMs > 0L) listOf(com.nuvio.tv.livetv.ui.minutesLeftLabel(context, now + left, now)) else emptyList(),
        progress = if (entry.durationMs > 0L) entry.percent / 100f else null,
        backdrop = backdrop
    )
}

private const val VIDEO_HOME_ROW_KEY = "nutube_home"

/**
 * Continue watching for NuTube on Home, drawn like Nuvio's own Continue Watching cards so it
 * follows the theme. [topGap] is the space above it when it shares a row slot with Continue
 * watching (Modern); elsewhere the page's own row spacing is used.
 */
@Composable
internal fun VideoHomeRow(
    entries: List<YouTubeHistoryItem>,
    inset: Dp,
    initialFocus: Boolean = false,
    cardWidth: Dp = 260.dp,
    cornerRadius: Dp = 12.dp,
    titleStyle: androidx.compose.ui.text.TextStyle? = null,
    titleBottom: Dp = 14.dp,
    topGap: Dp = 0.dp
) {
    val access = LocalMediaAccess.current ?: return
    if (!access.videos || entries.isEmpty()) return
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var requestFirst by remember(initialFocus) { mutableStateOf(initialFocus) }
    var rowHasFocus by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { VideoHomeHero.clear() } }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(cornerRadius)
    val colors = com.nuvio.tv.ui.theme.NuvioTheme.colors
    val baseTitle = MaterialTheme.typography.titleMedium
    val style = titleStyle ?: remember(baseTitle) { baseTitle.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = topGap)
            .onFocusChanged {
                if (rowHasFocus && !it.hasFocus) VideoHomeHero.clear()
                rowHasFocus = it.hasFocus
            }
    ) {
        Text(
            "${stringResource(R.string.continue_watching)} · ${stringResource(R.string.media_videos_enabled)}",
            Modifier.padding(start = inset, bottom = titleBottom),
            style = style,
            color = colors.TextPrimary
        )
        LazyRow(
            contentPadding = PaddingValues(start = inset, end = maxOf(inset, 24.dp), top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(com.nuvio.tv.ui.theme.NuvioTheme.spacing.md)
        ) {
            items(entries, key = { it.videoId }) { entry ->
                val focus = if (initialFocus && entry == entries.first()) remember { FocusRequester() } else null
                if (focus != null && requestFirst) LaunchedEffect(focus) {
                    focus.requestFocus()
                    requestFirst = false
                }
                com.nuvio.tv.ui.components.LightweightCard(
                    onClick = {
                        access.resumeVideo = entry
                        access.openVideos()
                    },
                    shape = shape,
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    focusedBorder = Border(
                        border = com.nuvio.tv.ui.theme.NuvioTheme.focusRing.border(com.nuvio.tv.ui.theme.NuvioTheme.spacing.xxs),
                        shape = shape
                    ),
                    modifier = Modifier
                        .width(cardWidth)
                        .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                        .onFocusChanged { state ->
                            if (!state.isFocused) return@onFocusChanged
                            val known = VideoHomeHero.knownPicture(entry)
                            VideoHomeHero.show(videoHero(context, entry, known ?: entry.posterOrStill))
                            if (known == null) scope.launch {
                                val best = VideoHomeHero.resolvePicture(context, entry)
                                if (VideoHomeHero.hero.value?.cardKey == entry.videoId) {
                                    VideoHomeHero.show(videoHero(context, entry, best))
                                }
                            }
                        }
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(shape)
                            .background(colors.BackgroundCard)
                    ) {
                        AsyncImage(
                            model = entry.posterOrStill, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            Modifier
                                .align(androidx.compose.ui.Alignment.BottomStart)
                                .padding(horizontal = 10.dp, vertical = com.nuvio.tv.ui.theme.NuvioTheme.spacing.xs)
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(1.5.dp))
                                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(entry.percent / 100f)
                                    .fillMaxHeight()
                                    .background(colors.Secondary)
                            )
                        }
                    }
                    Text(
                        entry.title,
                        Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                        color = colors.TextPrimary
                    )
                    entry.channel?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            Modifier.padding(start = 2.dp, end = 2.dp, top = 2.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.TextSecondary
                        )
                    }
                }
            }
        }
    }
}
