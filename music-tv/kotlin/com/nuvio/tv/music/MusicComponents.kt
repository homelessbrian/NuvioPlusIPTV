/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicComponents.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.livetv.mui.Mui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.nuvio.tv.livetv.mui.muiRememberFocus
import com.nuvio.tv.livetv.mui.muiBackRow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import kotlin.math.max
import kotlinx.coroutines.launch

/** Nuvio One's Music palette: an ink canvas with album-derived violet/cyan light. */
/**
 * A row of cards that scrolls like the rows on Home: the highlighted card stays at the left edge and the row slides
 * under it, and coming into the row from above or below lands on the card you were last on (the first time: the first
 * card), never on whichever card happens to be under the highlight. Give the first card [first] as its modifier.
 */
@Composable
internal fun MusicCardRow(
    /** Changes when the row's cards are replaced (a refreshed list): the row goes back to its start unless you're in it. */
    resetKey: Any? = null,
    content: androidx.compose.foundation.lazy.LazyListScope.(first: Modifier) -> Unit,
) {
    val first = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
    var focused by remember { mutableStateOf(false) }
    // Set once you press a key in the row. Until then a highlight the page put here by itself while loading
    // doesn't leave the row scrolled along when it moves on.
    var used by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(resetKey) {
        if (!focused && rowState.firstVisibleItemIndex + rowState.firstVisibleItemScrollOffset > 0) rowState.scrollToItem(0)
    }
    com.nuvio.tv.livetv.mui.MuiRowScroll(27.dp) {
      androidx.compose.runtime.CompositionLocalProvider(LocalMusicEvenRow provides true) {
        LazyRow(
            state = rowState,
            modifier = Modifier
                .onFocusChanged {
                    if (focused && !it.hasFocus && !used) scope.launch { rowState.scrollToItem(0) }
                    focused = it.hasFocus
                }
                .onPreviewKeyEvent { used = true; false }
                .muiRememberFocus(first)
                .muiBackRow(),
            contentPadding = PaddingValues(horizontal = 27.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) { content(Modifier.focusRequester(first)) }
      }
    }
}

/**
 * True inside a [MusicCardRow]: every card there takes the height of a square card, with a video's wider picture
 * sitting at the bottom of that space. A row of mixed square and video cards otherwise changed height as you moved
 * along it, and the whole page jumped up and down.
 */
internal val LocalMusicEvenRow = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Music's colours are the new look's (Settings > Appearance: theme colour, AMOLED, background tint), so the section
 * matches Calendar, Recordings and the rest of the app instead of carrying its own purple palette.
 */
internal object MusicPalette {
    private val mui get() = com.nuvio.tv.livetv.mui.Mui
    val background: Color get() = mui.Bg
    val backgroundTop: Color get() = mui.Bg
    val surface: Color get() = mui.Card
    val surfaceRaised: Color get() = mui.Raised
    val surfaceFocused: Color get() = mui.Focus
    val border: Color get() = mui.Line
    val text: Color get() = mui.Text
    val textSecondary = Color(0xFFBDBDBD)
    val textMuted = Color(0xFF8C8C8C)
    val accent: Color get() = mui.accent
    val accentPurple: Color get() = mui.accent
    val accentSoft: Color get() = mui.accent.copy(alpha = 0.18f)
    /** Ready / connected / playing marks: the theme colour too. */
    val accentTeal: Color get() = mui.accent
    /** Locked, declined, failed: the new look's red. */
    val accentCoral: Color get() = mui.Live
    val error: Color get() = mui.Live
}

/** Music's text uses the app's own font (Settings > Appearance > Fonts), like every other page. */
internal object MusicFonts {
    var family: FontFamily = FontFamily.Default
}
internal val MusicSans: FontFamily get() = MusicFonts.family

/** The display face is the same family, so headings and lyrics share one voice. */
internal val MusicDisplay: FontFamily get() = MusicFonts.family

/**
 * Colours for the record behind the artwork and placeholder art: the card grey shading into a little of the theme
 * colour, the same for every album (no rainbow glows, so it sits with the rest of the app).
 */
internal fun musicAuroraColors(@Suppress("UNUSED_PARAMETER") seed: String?): Pair<Color, Color> {
    val m = com.nuvio.tv.livetv.mui.Mui
    return m.Raised to androidx.compose.ui.graphics.lerp(m.Raised, m.accent, 0.35f)
}

/** The spinning record that peeks out from behind the artwork. */
@Composable
internal fun MusicVinyl(
    colors: Pair<Color, Color>,
    modifier: Modifier = Modifier,
    spinning: Boolean = true
) {
    val transition = rememberInfiniteTransition(label = "musicVinyl")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(26000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "musicVinylAngle"
    )
    Canvas(
        modifier.graphicsLayer {
            rotationZ = if (spinning) angle else 0f
        }
    ) {
        val radius = size.minDimension / 2f
        drawCircle(Color(0xFF0A0A0C), radius)
        for (ring in 1..18) {
            drawCircle(
                color = Color.White.copy(alpha = 0.025f + (ring % 3) * 0.012f),
                radius = radius * (ring / 20f),
                style = Stroke(width = 1.1f)
            )
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.first, colors.second),
                center = center,
                radius = radius * 0.36f
            ),
            radius = radius * 0.36f
        )
        drawCircle(Color(0xFF0B0B0D), radius = radius * 0.075f)
    }
}

/** A soft two-colour wash for the hero and the Now Playing screen. */
@Composable
internal fun MusicAuroraBackground(
    seed: String?,
    modifier: Modifier = Modifier
) {
    val (first, second) = musicAuroraColors(seed)
    Box(
        modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    first.copy(alpha = 0.20f),
                    MusicPalette.background,
                    second.copy(alpha = 0.13f)
                )
            )
        )
    )
}

/**
 * Service metadata often arrives as "Playlist • YouTube Music". The app is called Nuvio,
 * so strip the provider name from descriptive lines without changing song or album titles.
 */
internal fun String.withoutMusicServiceBrand(): String = replace(
    Regex("""(?i)\s*[•·|]\s*YouTube Music"""),
    ""
)
    .replace("YouTube Music", "Music", ignoreCase = true)
    .replace("YouTube", "Music", ignoreCase = true)
    .trim()
    .trim('•', '·', '|', '-')
    .trim()

@Composable
internal fun MusicTag(text: String, color: Color = MusicPalette.textSecondary) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MusicPalette.surfaceRaised.copy(alpha = 0.8f))
            .border(1.dp, MusicPalette.border, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text.uppercase(),
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp,
            maxLines = 1
        )
    }
}

/**
 * The shared frame measurements come straight from the 1280x720 design canvas.
 * The whole section runs at [MusicScreen]'s density scale, so these keep the
 * mockup's 1.5x television proportions rather than its CSS pixel values.
 */
internal val MusicScreenPadding = PaddingValues(horizontal = 26.dp)
internal val MusicCardWidth = 154.dp

@Composable
internal fun MusicArtwork(
    url: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    iconSize: Dp = 30.dp,
    artworkPx: Int = 480
) {
    val shape = RoundedCornerShape(cornerRadius)
    val (first, second) = musicAuroraColors(url)
    // YouTube serves every size from the same image URL. Ask for a sharp source instead of
    // the 60-120px shelf hint, otherwise the hero and Now Playing upscale a thumbnail.
    val imageUrl = url?.artworkAt(artworkPx)
    Box(
        modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        first.copy(alpha = 0.62f),
                        second.copy(alpha = 0.40f),
                        Color(0xFF101015)
                    )
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.07f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (imageUrl.isNullOrBlank()) {
            Icon(
                Icons.Default.MusicNote,
                contentDescription = null,
                tint = MusicPalette.text.copy(alpha = 0.75f),
                modifier = Modifier.size(iconSize)
            )
        } else {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
internal fun MusicCard(
    item: ShelfItem,
    modifier: Modifier = Modifier,
    /** The songs of a mix made on this TV, for its hold menu. */
    songs: List<Song>? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    // Hold OK: the song's menu, or an album/playlist's (Open, Download all).
    val holdKeys = rememberShelfItemHold(item.title, item.subtitle, item.thumbnailUrl, item.videoId, item.browseId, item.isVideo, songs, onClick)
    val cardScale by animateFloatAsState(
        targetValue = if (focused) 1.035f else 1f,
        animationSpec = tween(140),
        label = "musicCardScale"
    )
    val artShape = RoundedCornerShape(12.dp)
    val cardShape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .width(MusicCardWidth)
            // Drawn bigger, not resized: a resized focused card made the taller square cards in a mixed row
            // count as "below" it, so Down jumped along the row instead of to the next row.
            .drawWithContent {
                scale(cardScale, cardScale, Offset(size.width / 2f, size.height / 2f)) {
                    this@drawWithContent.drawContent()
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .then(holdKeys)
            .clip(cardShape)
            .background(if (focused) MusicPalette.surfaceRaised else Color.Transparent)
            .border(
                width = 2.dp,
                color = if (focused) Mui.accent else Color.Transparent,
                shape = cardShape
            )
            .clickable(onClick = onClick)
            .padding(6.dp)
    ) {
        val evenRow = LocalMusicEvenRow.current
        Box(
            if (evenRow) Modifier.fillMaxWidth().aspectRatio(1f) else Modifier,
            contentAlignment = Alignment.BottomCenter,
        ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (item.isVideo) 16f / 9f else 1f)
                .clip(artShape)
        ) {
            MusicArtwork(
                url = item.thumbnailUrl,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 12.dp
            )
            // Drawn after the artwork, which otherwise covers a border on the container.
            if (focused) {
                Box(
                    Modifier
                        .matchParentSize()
                        .border(2.dp, Color.White.copy(alpha = 0.85f), artShape)
                )
            }
            // The mockup only reveals the play affordance on the focused card.
            if (item.videoId != null && focused) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(29.dp)
                        .clip(CircleShape)
                        .background(MusicPalette.background.copy(alpha = 0.8f))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            color = MusicPalette.text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val subtitle = item.subtitle.withoutMusicServiceBrand()
        // In a row, a card without a second line keeps its room, so every card is the same height.
        if (subtitle.isNotBlank() || evenRow) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle.ifBlank { " " },
                color = MusicPalette.textSecondary,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun MusicShelfRow(
    shelf: HomeShelf,
    onItemClick: (ShelfItem, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 26.dp)) {
            Text(
                text = shelf.title,
                color = MusicPalette.text,
                fontFamily = MusicDisplay,
                fontSize = 21.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Bold
            )
            val shelfSubtitle = shelf.subtitle.withoutMusicServiceBrand()
            if (shelfSubtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = shelfSubtitle,
                    color = MusicPalette.textSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        MusicCardRow { first ->
            itemsIndexed(
                items = shelf.items,
                key = { index, item ->
                    "${item.videoId ?: item.browseId ?: item.title}#$index"
                }
            ) { index, item ->
                MusicCard(item = item, modifier = if (index == 0) first else Modifier, onClick = { onItemClick(item, index) })
            }
        }
    }
}

@Composable
internal fun MusicTrackRow(
    song: Song,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showArtwork: Boolean = true,
    /** Small marks before the length (Library's song list: downloaded tick, YT/TV badge). */
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    // Hold OK: the song's menu (Play, Download, Save songs to).
    var menu by remember { mutableStateOf(false) }
    val holdScope = androidx.compose.runtime.rememberCoroutineScope()
    val hold = remember { MusicHold() }
    val background by animateColorAsState(
        targetValue = when {
            focused -> MusicPalette.surfaceFocused
            isCurrent -> MusicPalette.accentSoft
            else -> Color.Transparent
        },
        animationSpec = tween(120),
        label = "musicTrackRowBackground"
    )
    Row(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e -> hold.onKey(e, holdScope) { menu = true } }
            .clickable(onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .border(
                width = 2.dp,
                color = if (focused) Mui.accent else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) {
                Icon(
                    Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = MusicPalette.accent,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Text(
                    text = (index + 1).toString(),
                    color = if (focused) MusicPalette.textSecondary else MusicPalette.textMuted,
                    fontSize = 13.sp
                )
            }
        }
        if (showArtwork) {
            MusicArtwork(
                url = song.thumbnailUrl,
                modifier = Modifier.size(44.dp),
                cornerRadius = 7.dp,
                iconSize = 18.dp
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title,
                color = if (isCurrent) MusicPalette.accent else MusicPalette.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(song.artist)
                    if (!song.albumName.isNullOrBlank() && song.albumName != song.title) {
                        if (isNotEmpty()) append(" · ")
                        append(song.albumName)
                    }
                },
                color = MusicPalette.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke(this)
        song.durationText?.takeIf { it.isNotBlank() }?.let { duration ->
            Text(
                text = duration,
                color = MusicPalette.textMuted,
                fontSize = 11.sp
            )
        }
    }
    if (menu) MusicSongMenu(song, onPlay = onClick, onClose = { menu = false })
}

/** Tells a held OK from a press: [onKey] fires [onHold] after a moment and swallows that OK's release. */
internal class MusicHold {
    private var job: kotlinx.coroutines.Job? = null
    private var fired = false

    fun onKey(e: androidx.compose.ui.input.key.KeyEvent, scope: kotlinx.coroutines.CoroutineScope, onHold: () -> Unit): Boolean {
        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
        if (!ok) return false
        return when (e.type) {
            KeyEventType.KeyDown -> {
                if (e.nativeKeyEvent.repeatCount == 0) {
                    fired = false
                    job?.cancel()
                    job = scope.launch {
                        kotlinx.coroutines.delay(HOLD_MS)
                        fired = true
                        onHold()
                    }
                }
                fired
            }
            KeyEventType.KeyUp -> {
                job?.cancel()
                val was = fired
                fired = false
                was
            }
            else -> false
        }
    }

    private companion object { const val HOLD_MS = 550L }
}

@Composable
internal fun MusicBrowseRow(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    type: BrowseType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** An album or playlist's page: hold OK opens its menu (Open, Download all). */
    browseId: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val holdKeys = rememberShelfItemHold(title, subtitle, thumbnailUrl, null, browseId?.takeIf { type != BrowseType.ARTIST }, false, onOpen = onClick)
    Row(
        modifier
            .fillMaxWidth()
            .height(68.dp)
            .onFocusChanged { focused = it.isFocused }
            .then(holdKeys)
            .clickable(onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) MusicPalette.surfaceFocused else Color.Transparent)
            .border(
                width = 2.dp,
                color = if (focused) Mui.accent else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        MusicArtwork(
            url = thumbnailUrl,
            modifier = Modifier
                .size(48.dp)
                .clip(if (type == BrowseType.ARTIST) CircleShape else RoundedCornerShape(8.dp)),
            cornerRadius = if (type == BrowseType.ARTIST) 24.dp else 8.dp,
            iconSize = 18.dp
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = MusicPalette.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val cleanSubtitle = subtitle.withoutMusicServiceBrand()
            if (cleanSubtitle.isNotBlank()) {
                Text(
                    text = cleanSubtitle,
                    color = MusicPalette.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = when (type) {
                BrowseType.ALBUM -> stringResource(R.string.music_p2_album)
                BrowseType.ARTIST -> stringResource(R.string.music_p2_artist)
                BrowseType.PLAYLIST -> stringResource(R.string.music_screen_playlist)
                BrowseType.OTHER -> ""
            },
            color = MusicPalette.textMuted,
            fontSize = 11.sp
        )
    }
}

@Composable
internal fun MusicPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(140),
        label = "musicPillScale"
    )
    val background by animateColorAsState(
        targetValue = when {
            selected -> MusicPalette.accent
            focused -> MusicPalette.surfaceFocused
            else -> MusicPalette.surface
        },
        animationSpec = tween(140),
        label = "musicPillBackground"
    )
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(50))
            .background(background)
            .border(
                width = 2.dp,
                color = when {
                    !focused -> Color.Transparent
                    // On the theme colour's fill the ring is the text colour, so it still shows.
                    selected -> Mui.Text
                    else -> Mui.accent
                },
                shape = RoundedCornerShape(50)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(
                horizontal = if (compact) 11.dp else 20.dp,
                vertical = if (compact) 7.dp else 9.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Mui.onAccent else MusicPalette.text,
            fontSize = if (compact) 12.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun MusicSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 26.dp)) {
        Text(
            text = title,
            color = MusicPalette.text,
            fontFamily = MusicDisplay,
            fontSize = 21.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Bold
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = MusicPalette.textSecondary,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun MusicLoading(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(
            color = MusicPalette.accent,
            strokeWidth = 3.dp,
            modifier = Modifier.size(38.dp)
        )
    }
}

@Composable
internal fun MusicErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.music_error_something),
            color = MusicPalette.text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            color = MusicPalette.textSecondary,
            fontSize = 14.sp
        )
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(if (focused) MusicPalette.surfaceFocused else MusicPalette.surfaceRaised)
                .border(
                    2.dp,
                    if (focused) Mui.accent else MusicPalette.border,
                    RoundedCornerShape(50)
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onRetry)
                .padding(horizontal = 22.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Default.Refresh,
                contentDescription = null,
                tint = if (focused) Mui.Text else MusicPalette.text,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.music_error_try_again),
                color = if (focused) Mui.Text else MusicPalette.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
internal fun MusicEmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxSize().padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(MusicPalette.surfaceRaised),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.MusicNote,
                contentDescription = null,
                tint = MusicPalette.textSecondary,
                modifier = Modifier.size(36.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = title,
            color = MusicPalette.text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            color = MusicPalette.textSecondary,
            fontSize = 14.sp
        )
    }
}

/** "3:07" / "1:02:44"; negative or unknown lengths become "0:00". */
internal fun formatMusicTime(milliseconds: Long): String {
    val totalSeconds = max(0L, milliseconds / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/**
 * A TV text field that does not open the keyboard just because it received focus. The remote
 * lands on the field first, and Center starts editing.
 */
/** The three dancing bars in the now-playing chip. Static when playback is paused. */
@Composable
internal fun MusicPlayingIndicator(playing: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "nowPlayingIndicator")
    val fast by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "indicatorFast"
    )
    val medium by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(360, delayMillis = 70, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "indicatorMedium"
    )
    val slow by transition.animateFloat(
        initialValue = 0.38f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(520, delayMillis = 140, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "indicatorSlow"
    )
    val bars = if (playing) listOf(fast, medium, slow) else listOf(0.42f, 0.72f, 0.52f)
    Row(
        modifier = modifier.height(14.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        bars.forEach { fraction ->
            Box(
                Modifier
                    .width(2.5.dp)
                    .fillMaxHeight(fraction.coerceIn(0.2f, 1f))
                    .clip(RoundedCornerShape(2.dp))
                    .background(MusicPalette.accentTeal)
            )
        }
    }
}

@Composable
internal fun MusicTextField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    fontSize: TextUnit = 13.sp,
    onDone: () -> Unit = {},
    /** Where D-pad Down goes when the field is focused but not editing. */
    downFocus: FocusRequester? = null
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }

    Column(modifier) {
        Text(
            text = label,
            color = MusicPalette.textMuted,
            fontSize = 10.sp,
            letterSpacing = 1.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MusicPalette.backgroundTop)
                .border(
                    2.dp,
                    if (focused) MusicPalette.accent else MusicPalette.border,
                    RoundedCornerShape(10.dp)
                )
                .padding(horizontal = 12.dp, vertical = 11.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                readOnly = !editing,
                textStyle = TextStyle(
                    color = MusicPalette.text,
                    fontSize = fontSize,
                    fontFamily = MusicSans
                ),
                cursorBrush = SolidColor(MusicPalette.accent),
                visualTransformation = if (password) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    keyboard?.hide()
                    editing = false
                    onDone()
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        focused = it.isFocused
                        if (!it.isFocused) {
                            editing = false
                            keyboard?.hide()
                        }
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) {
                            return@onPreviewKeyEvent false
                        }
                        when {
                            !editing && (event.key == Key.DirectionCenter || event.key == Key.Enter) -> {
                                editing = true
                                keyboard?.show()
                                true
                            }
                            // A read-only text field still consumes D-pad directions. Intercept
                            // them until editing starts so Down reaches the next control instead
                            // of trapping focus on the field.
                            !editing && event.key == Key.DirectionUp -> {
                                focusManager.moveFocus(FocusDirection.Up)
                                true
                            }
                            !editing && event.key == Key.DirectionDown -> {
                                val moved = downFocus != null &&
                                    runCatching { downFocus.requestFocus() }.getOrDefault(false)
                                if (!moved) {
                                    focusManager.moveFocus(FocusDirection.Down)
                                }
                                true
                            }
                            !editing && event.key == Key.DirectionLeft -> {
                                focusManager.moveFocus(FocusDirection.Left)
                                true
                            }
                            !editing && event.key == Key.DirectionRight -> {
                                focusManager.moveFocus(FocusDirection.Right)
                                true
                            }
                            editing && event.key == Key.Back -> {
                                editing = false
                                keyboard?.hide()
                                true
                            }
                            else -> false
                        }
                    },
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = MusicPalette.textMuted,
                            fontSize = 12.sp
                        )
                    }
                    inner()
                }
            )
        }
    }
}
