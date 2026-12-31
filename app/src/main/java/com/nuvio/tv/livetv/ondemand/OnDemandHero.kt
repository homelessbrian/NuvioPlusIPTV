package com.nuvio.tv.livetv.ondemand

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.FocusedPosterTrailerPlaybackTarget
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.ui.components.HeroCarouselBackdrop
import com.nuvio.tv.ui.screens.home.HeroPreview
import com.nuvio.tv.ui.screens.home.HeroTitleBlock
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.screens.home.MODERN_HERO_MEDIA_WIDTH_FRACTION
import com.nuvio.tv.ui.screens.home.MODERN_HERO_TEXT_WIDTH_FRACTION
import com.nuvio.tv.ui.screens.home.ModernHeroScene
import com.nuvio.tv.ui.screens.home.ModernHeroSceneState
import com.nuvio.tv.ui.screens.home.buildCatalogItem
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.asStable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/*
 * The hero at the top of On Demand, as on Home. With Tidy View on, the Modern layout's hero follows the highlighted
 * title, genre or director; the Classic and Grid layouts get Home's banner. (With Tidy View off, Home's own layouts
 * draw it.) A title without a wide picture shows its upright poster instead.
 */

/** What is highlighted in Tidy View: a row (or collection) and the card (or folder) in it. */
internal data class TidySpot(val row: String, val id: String)

/** The hero has no wide picture to show: [poster] goes in its place. [atOnce]: don't wait in case one still comes in. */
internal data class NoWidePicture(val poster: String?, val atOnce: Boolean = false)

internal class PosterOnlyHero(private val fade: State<Float>, private val shownPoster: State<String?>) {
    /** How strongly the wide picture's layer shows (it fades out for a title without one, instead of keeping the last). */
    val pictureAlpha: Float get() = fade.value
    val poster: String? get() = shownPoster.value
}

/** Follows [noPicture]: null while there is a wide picture. A title gets a moment for its picture to be found first. */
@Composable
internal fun rememberPosterOnlyHero(noPicture: () -> NoWidePicture?): PosterOnlyHero {
    val latest = rememberUpdatedState(noPicture)
    var without by remember { mutableStateOf(false) }
    val poster = remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        snapshotFlow { latest.value() }.collectLatest { now ->
            if (now != null && !without && !now.atOnce) delay(PICTURE_WAIT_MS)
            without = now != null
            poster.value = now?.poster?.takeIf { it.isNotBlank() }
        }
    }
    val fade = animateFloatAsState(if (without) 0f else 1f, tween(260), label = "odHeroPicture")
    return remember(fade) { PosterOnlyHero(fade, poster) }
}

/** The upright poster of a title without a wide picture. [modifier] gives its height. It makes way for the title's trailer. */
@Composable
internal fun OnDemandHeroPoster(hero: PosterOnlyHero, modifier: Modifier, trailerShowing: () -> Boolean) {
    val shown = animateFloatAsState(if (trailerShowing()) 0f else 1f, tween(480), label = "odHeroPosterTrailer")
    Crossfade(hero.poster, modifier.aspectRatio(2f / 3f, matchHeightConstraintsFirst = true).graphicsLayer { alpha = shown.value }, tween(260), label = "odHeroPoster") { url ->
        if (url != null) AsyncImage(
            model = url, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
        )
    }
}

/**
 * The banner's wide picture, behind the top bar. [fullPage] (Classic): behind the whole page, fading out as the page moves
 * down. Otherwise (Grid) it ends above the titles and moves up with them. [scrolledPx]: how far the page has moved, or
 * null once the banner is off the screen.
 */
@Composable
internal fun OnDemandBannerPicture(item: MetaPreview?, fullPage: Boolean, scrolledPx: () -> Int?) {
    val shown = item ?: return
    Box(
        (if (fullPage) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(400.dp))
            .graphicsLayer {
                val moved = scrolledPx()
                if (moved == null) alpha = 0f
                else if (fullPage) alpha = (1f - moved / 200.dp.toPx()).coerceIn(0f, 1f)
                else translationY = -moved.toFloat()
            }
            .drawWithContent { if (scrolledPx() != null) drawContent() }
    ) {
        Crossfade(shown.backdropUrl, animationSpec = tween(300), label = "odBanner") { url ->
            HeroCarouselBackdrop(item = shown.copy(background = url), fullPage = fullPage, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * The banner's titles: up to 8 of the page's titles that have a wide picture. Once picked they stay (rows are read and
 * matched bit by bit, which would keep changing the banner), and a title keeps the logo and description it has had.
 */
internal class OnDemandBanner {
    private val picked = LinkedHashMap<String, MetaPreview>()
    /** It has had a title at some point. */
    var found = false
        private set

    fun update(titles: List<MetaPreview>, picture: (MetaPreview) -> String?): List<MetaPreview> {
        if (titles.isEmpty()) return emptyList()
        val now = titles.associateBy { it.id }
        picked.keys.retainAll(now.keys)
        for (id in picked.keys.toList()) {
            val new = now[id] ?: continue
            val old = picked.getValue(id)
            if (new.description != null || new.logo != null || old.description == null) {
                picked[id] = new.copy(background = old.background, logo = new.logo ?: old.logo, description = new.description ?: old.description)
            }
        }
        for (t in titles) {
            if (picked.size >= BANNER_TITLES) break
            if (t.id !in picked) picture(t)?.let { picked[t.id] = t.copy(background = it) }
        }
        if (picked.isNotEmpty()) found = true
        return picked.values.toList()
    }
}

/**
 * Tidy View's hero in the Modern layout: the picture and details of what is highlighted ([spot]). Sized as Home's: the
 * picture on the right 72% of the screen (or all of it, by Home's setting), the details above the rows.
 */
@Composable
internal fun BoxScope.TidyModernHero(
    spot: TidySpot?,
    rows: List<CatalogRow>,
    collections: List<Collection>,
    kind: VodKind,
    ui: HomeUiState,
    /** Where the top bar ends, the rows' part of the screen, and where the rows' first card starts. */
    topInset: Dp,
    screenWidth: Dp,
    screenHeight: Dp,
    rowsHeight: Dp,
    startPadding: Dp,
    landscape: Boolean,
    viewModel: OnDemandViewModel,
    trailersActive: Boolean,
) {
    // The hero moves on once the highlight rests, as on Home.
    var shown by remember { mutableStateOf(spot) }
    LaunchedEffect(spot) {
        if (shown != null) {
            delay(140)
            com.nuvio.tv.RemoteMotion.awaitIdle()
        }
        shown = spot
    }
    val at = shown
    val row = at?.let { s -> rows.firstOrNull { it.catalogId == s.row } }
    val card = row?.items?.firstOrNull { it.id == at?.id }
    val folder = if (card != null || at == null) null
        else collections.firstOrNull { it.id == at.row }?.folders?.firstOrNull { it.id == at.id }

    // A genre's or director's picture and names (looked up on the device; kept while the page shows the same lists).
    var folderHero by remember(folder, kind) { mutableStateOf(folder?.let { viewModel.knownFolderHero(it.id, kind) }) }
    LaunchedEffect(folder, kind) { if (folder != null && folderHero == null) folderHero = viewModel.tidyFolderHero(folder.id, kind) }

    val strMovie = stringResource(R.string.type_movie)
    val strSeries = stringResource(R.string.type_series)
    val lockedText = stringResource(R.string.iptv_guide_locked)
    val pinText = stringResource(R.string.profile_pin_overlay_unlock_heading, folder?.title.orEmpty())
    val resources = LocalContext.current.resources
    val picture: String?
    val preview: HeroPreview?
    when {
        card != null && row != null -> {
            picture = viewModel.widePicture(card)
            preview = remember(card, landscape, ui.showFullReleaseDate, ui.homeImdbRatingsVisibility) {
                buildCatalogItem(
                    item = card, row = row, useLandscapePosters = landscape, occurrence = 0, strTypeMovie = strMovie, strTypeSeries = strSeries,
                    showFullReleaseDate = ui.showFullReleaseDate, showImdbRatings = ui.homeImdbRatingsVisibility.showRatings,
                ).heroPreview
            }
        }
        folder != null -> {
            picture = folderHero?.picture
            val titles = folderHero?.count?.takeIf { it > 0 }?.let {
                resources.getQuantityString(R.plurals.mui_od_titles, it, java.text.NumberFormat.getIntegerInstance().format(it))
            }
            preview = HeroPreview(
                title = folder.title,
                logo = null,
                description = when {
                    folder.textCardLocked -> pinText
                    !folder.heroDescription.isNullOrBlank() -> folder.heroDescription
                    else -> folderHero?.names?.joinToString(" • ")?.takeIf { it.isNotBlank() }
                },
                contentTypeText = if (folder.textCardLocked) lockedText else listOfNotNull(folder.heroTypeText, titles).joinToString(" • ").ifBlank { null },
                yearText = folder.heroPlaceText,
                runtimeText = folder.heroYearText,
                imdbText = null,
                genres = emptyList<String>().asStable(),
                poster = null,
                backdrop = picture,
                imageUrl = null,
            )
        }
        else -> { picture = null; preview = null }
    }

    // Trailers in the hero, by Home's own settings (the ones that play inside the card stay on Home's rows).
    val sidebarOpen = com.nuvio.tv.LocalSidebarExpanded.current
    val trailersOn = trailersActive && ui.focusedPosterBackdropTrailerEnabled && (landscape || ui.focusedPosterBackdropExpandEnabled) &&
        ui.focusedPosterBackdropTrailerPlaybackTarget != FocusedPosterTrailerPlaybackTarget.EXPANDED_CARD
    var playFor by remember { mutableStateOf<String?>(null) }
    var firstFrame by remember { mutableStateOf(false) }
    LaunchedEffect(spot, card?.id, trailersOn) {
        playFor = null
        firstFrame = false
        val id = card?.id?.takeIf { trailersOn && it == spot?.id } ?: return@LaunchedEffect
        viewModel.requestTrailer(id)
        delay((ui.focusedPosterBackdropExpandDelaySeconds.coerceAtLeast(0) * 1000L).coerceAtLeast(150L))
        playFor = id
    }
    val trailerUrl = playFor?.let { viewModel.trailerUrls[it] }
    val playing = !trailerUrl.isNullOrBlank() && playFor == spot?.id && !sidebarOpen
    val fullScreen = ui.modernHeroFullScreenBackdropEnabled
    BackHandler(enabled = playing && fullScreen && firstFrame) { playFor = null }

    val scene = ModernHeroSceneState(
        heroBackdrop = picture,
        preview = preview,
        enrichmentActive = false,
        shouldPlayTrailer = playing,
        trailerFirstFrameRendered = firstFrame,
        trailerUrl = trailerUrl,
        trailerAudioUrl = playFor?.let { viewModel.trailerAudioUrls[it] },
        trailerPlaybackKey = trailerUrl,
        trailerMuted = ui.focusedPosterBackdropTrailerMuted,
        fullScreenBackdrop = fullScreen,
    )
    val latestScene = rememberUpdatedState(scene)
    val sceneNow = remember { { latestScene.value } }
    val none = when {
        preview == null || picture != null -> null
        card != null -> NoWidePicture(card.poster)
        // A folder still being looked up keeps its turn for a moment; one with no picture (Adult) never shows the last title's.
        else -> NoWidePicture(null, atOnce = folderHero != null || folder?.textCardLocked == true)
    }
    val posterOnly = rememberPosterOnlyHero { none }
    val mediaHeight = if (fullScreen) screenHeight else (screenHeight - rowsHeight + 38.dp).coerceAtMost(screenHeight)
    val place = if (fullScreen) Modifier.align(Alignment.TopStart).fillMaxWidth()
        else Modifier.align(Alignment.TopEnd).offset(x = NuvioTheme.spacing.huge).fillMaxWidth(MODERN_HERO_MEDIA_WIDTH_FRACTION)
    val density = LocalDensity.current
    ModernHeroScene(
        state = sceneNow,
        isFullScreen = { fullScreen },
        bgColor = NuvioTheme.colors.Background,
        modifier = place.height(mediaHeight).graphicsLayer { alpha = posterOnly.pictureAlpha },
        requestWidthPx = with(density) { (if (fullScreen) screenWidth else screenWidth * MODERN_HERO_MEDIA_WIDTH_FRACTION).roundToPx() }.coerceAtLeast(1),
        requestHeightPx = with(density) { mediaHeight.roundToPx() }.coerceAtLeast(1),
        onTrailerEnded = { playFor = null },
        onFirstFrameRendered = { firstFrame = true },
    )
    OnDemandHeroPoster(
        posterOnly,
        Modifier.align(Alignment.TopEnd).padding(top = topInset, end = 112.dp)
            .height((screenHeight - rowsHeight - topInset - NuvioTheme.spacing.lg).coerceAtLeast(1.dp)),
        trailerShowing = { playing && firstFrame },
    )
    HeroTitleBlock(
        previewProvider = { latestScene.value.preview },
        portraitMode = !landscape,
        showImdbRatings = ui.homeImdbRatingsVisibility.showRatings,
        mdbListShowOnHero = ui.mdbListShowOnHero,
        mdbListRatingOrder = ui.mdbListRatingOrder,
        descriptionAutoScrollEnabled = ui.heroDescriptionAutoScrollEnabled,
        modifier = Modifier.align(Alignment.BottomStart)
            .padding(start = startPadding, end = NuvioTheme.spacing.xxxl, bottom = rowsHeight + NuvioTheme.spacing.md)
            .fillMaxWidth(MODERN_HERO_TEXT_WIDTH_FRACTION),
        compact = true,
    )
}

/** How much of the screen Home's Modern layout gives its rows. */
internal fun modernRowsFraction(landscape: Boolean) = if (landscape) 0.49f else 0.52f

private const val PICTURE_WAIT_MS = 800L
private const val BANNER_TITLES = 8
