package com.nuvio.tv.ui.navigation

import kotlinx.coroutines.launch
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.components.PlaybackAvailabilityProvider
import com.nuvio.tv.ui.components.LocalPlaybackAvailability
import com.nuvio.tv.ui.components.canStream
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.R
import com.nuvio.tv.LocalRootContentInset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import com.nuvio.tv.core.player.LocalBackgroundTrailerController
import com.nuvio.tv.ui.screens.home.HOME_HERO_TRAILER_OWNER
import com.nuvio.tv.ui.components.BackgroundTrailerLayer
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder

import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import com.nuvio.tv.livetv.ondemand.settingsOnly
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.ui.screens.CatalogSeeAllScreen
import com.nuvio.tv.ui.screens.ExperienceModeSelectionScreen
import com.nuvio.tv.ui.screens.LayoutSelectionScreen
import com.nuvio.tv.ui.screens.detail.MetaDetailsScreen
import com.nuvio.tv.ui.screens.detail.EpisodeDownloadChooser
import com.nuvio.tv.ui.screens.home.HomeScreen
import com.nuvio.tv.ui.screens.addon.AddonManagerScreen
import com.nuvio.tv.ui.screens.addon.CatalogOrderScreen
import com.nuvio.tv.ui.screens.library.LibraryScreen
import com.nuvio.tv.ui.screens.player.PlayerExitReason
import com.nuvio.tv.ui.screens.player.PlayerScreen
import com.nuvio.tv.ui.screens.player.PostPlayRecommendation
import com.nuvio.tv.ui.screens.player.playerBackOpensCurrentEpisodeStreams
import com.nuvio.tv.ui.screens.player.playerEpisodeChangedInPlace
import com.nuvio.tv.ui.screens.player.playerErrorBackOpensCurrentEpisodeStreams
import com.nuvio.tv.ui.screens.party.PartyScreen
import com.nuvio.tv.ui.screens.plugin.PluginScreen
import com.nuvio.tv.ui.screens.search.DiscoverScreen
import com.nuvio.tv.ui.screens.search.SearchScreen
import com.nuvio.tv.ui.screens.settings.AboutScreen
import com.nuvio.tv.ui.screens.settings.LayoutSettingsScreen
import com.nuvio.tv.ui.screens.settings.LicensesAttributionsScreen
import com.nuvio.tv.ui.screens.settings.PlaybackSettingsScreen
import com.nuvio.tv.ui.screens.settings.SettingsScreen
import com.nuvio.tv.ui.screens.settings.SupportersContributorsScreen
import com.nuvio.tv.ui.screens.settings.ThemeSettingsScreen
import com.nuvio.tv.ui.screens.settings.TrackingSettingsScreen
import com.nuvio.tv.ui.screens.settings.TmdbSettingsScreen
import com.nuvio.tv.ui.screens.stream.StreamScreen
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.contentId
import com.nuvio.tv.ui.screens.home.contentType
import com.nuvio.tv.ui.screens.account.AuthQrSignInScreen
import com.nuvio.tv.ui.screens.cast.CastDetailScreen
import com.nuvio.tv.ui.screens.profile.ProfileSelectionMode
import com.nuvio.tv.ui.screens.profile.ProfileSelectionScreen
import com.nuvio.tv.ui.screens.tmdb.TmdbEntityBrowseScreen
import com.nuvio.tv.ui.screens.home.HeroBackdropState

@Composable
fun NuvioNavHost(
    navController: NavHostController,
    startDestination: String = Screen.Home.route,
    hideBuiltInHeaders: Boolean = false,
    discoverIsRoot: Boolean = false
) {
    PlaybackAvailabilityProvider {
        // The NavController keeps its back stack ViewModels in the store of the owner it is
        // composed under, so use the session store when MainActivity provides one.
        val navViewModelStoreOwner = LocalNavViewModelStoreOwner.current
            ?: checkNotNull(LocalViewModelStoreOwner.current)
        CompositionLocalProvider(LocalViewModelStoreOwner provides navViewModelStoreOwner) {
            Box(modifier = Modifier.fillMaxSize()) {
                LocalBackgroundTrailerController.current?.let { controller ->
                    BackgroundTrailerLayer(controller = controller)
                }
                com.nuvio.tv.livetv.home.HomePreviewHost(navController) {
                    PlaybackNavHost(navController, startDestination, hideBuiltInHeaders, discoverIsRoot)
                }
            }
        }
    }
    // Live TV fork: "Remind me" messages, shown on top of whatever screen you're on.
    com.nuvio.tv.livetv.reminders.LiveTvReminderHost(navController)
    // Live TV fork: Nuvio account sync: starts when the app opens, and asks its one-time questions.
    com.nuvio.tv.livetv.sync.CloudSyncHost()
    // Live TV fork: "Loading channels… / Importing movies…" pill while things download.
    com.nuvio.tv.livetv.ui.LiveTvLoadingHost(navController)
    // Live TV fork: Sports reminders and scoring alerts, on top of whatever screen you're on.
    com.nuvio.tv.livetv.sports.SportsHost(navController)
    // Live TV fork: pinned game scoreboards in the corner while something plays.
    com.nuvio.tv.livetv.sports.SportsPinsHost(navController)
}

// Root destinations carry the legacy sidebar inset themselves so the NavHost container
// keeps a constant width while navigating between root and non-root routes.
private fun NavGraphBuilder.rootComposable(
    route: String,
    withInset: Boolean = true,
    content: @Composable (NavBackStackEntry) -> Unit
) {
    composable(route) { backStackEntry ->
        val inset = if (withInset) LocalRootContentInset.current else 0.dp
        Box(modifier = Modifier.padding(start = inset)) {
            content(backStackEntry)
        }
    }
}

/** Live TV fork: plays a saved download as its movie/episode, so it saves its place (resume, Continue Watching). */
internal fun playDownload(navController: NavHostController, play: com.nuvio.tv.livetv.ondemand.VodDownloadPlay) {
    val id = play.contentId
    navController.navigate(Screen.Player.createRoute(
        streamUrl = play.uri.toString(), title = play.title,
        contentType = if (id == null) Screen.PlaylistDownloads.CONTENT_TYPE else play.contentType,
        contentId = id, contentName = id?.let { play.contentName }, poster = play.poster,
        videoId = id?.let { play.videoId }, season = play.season, episode = play.episode,
        episodeTitle = play.episodeTitle
    ))
}

/** Live TV fork: the Recordings page; a recording played from it comes back to [route]. */
@Composable
private fun RecordingsRoute(navController: NavHostController, route: String) {
    com.nuvio.tv.livetv.record.RecordingsScreen(
        onPlay = { _, _, poster, recordingId, fromStart ->
            com.nuvio.tv.livetv.record.RecordingLaunch.open(recordingId, fromStart, route, poster)
            navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
        },
        onOpenSettings = { navController.navigate(Screen.RecordingSettings.route) { launchSingleTop = true } },
        onLeave = if (route == Screen.RecordingsOpened.route) ({ navController.popBackStack() }) else null
    )
}

/**
 * Live TV fork pages that can be menu pages (Live TV, Recordings, On Demand, Sports, Calendar):
 * moved aside for the older side menu only while the menu is showing (not in Live TV full screen,
 * not when the page was opened from somewhere else), as they were before.
 */
private fun NavGraphBuilder.forkPageComposable(
    route: String,
    content: @Composable (NavBackStackEntry) -> Unit
) {
    composable(route) { backStackEntry ->
        val liveTvFullscreen = if (route == Screen.LiveTv.route) {
            val active by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
            active || com.nuvio.tv.livetv.ui.LiveTvFullscreen.pending
        } else false
        // Full screen must fill its first frame, without waiting for the sidebar inset animation.
        val inset = if (liveTvFullscreen) 0.dp else com.nuvio.tv.LocalForkPageInset.current
        Box(modifier = Modifier.padding(start = inset)) {
            content(backStackEntry)
        }
    }
}

@Composable
private fun PlaybackNavHost(
    navController: NavHostController,
    startDestination: String,
    hideBuiltInHeaders: Boolean,
    discoverIsRoot: Boolean
) {
    // Live TV fork: every new-look page lines its top bar up with the floating navigation pill the same way.
    androidx.compose.runtime.SideEffect { com.nuvio.tv.livetv.mui.MuiChrome.reserveNavPill = hideBuiltInHeaders }
    val playbackAvailability = LocalPlaybackAvailability.current
    val context = LocalContext.current
    val backgroundTrailerController = LocalBackgroundTrailerController.current
    fun isLeavingFramedHeroTrailer(): Boolean {
        val controller = backgroundTrailerController ?: return false
        return controller.activeRequest?.bounds != null &&
            controller.isRenderingFor(HOME_HERO_TRAILER_OWNER) &&
            !controller.isPinned(HOME_HERO_TRAILER_OWNER)
    }

    fun coversPreviousScreen(route: String): Boolean {
        return (route.startsWith("detail/") || route.startsWith("folder_detail/")) &&
            backgroundTrailerController?.activeRequest == null
    }

    fun isStreamToPlayer(from: String, to: String): Boolean {
        return from.startsWith("stream/") && to.startsWith("player/")
    }

    fun isPlayerToStream(from: String, to: String): Boolean {
        return from.startsWith("player/") && to.startsWith("stream/")
    }

    fun openPartyMedia(media: PartyMedia) {
        if (navController.currentDestination?.route?.startsWith("player/") == true) navController.popBackStack()
        navController.navigate(
            Screen.Stream.createRoute(
                videoId = media.videoId ?: media.metaId,
                contentType = media.type,
                title = media.title,
                poster = media.poster,
                backdrop = media.background,
                logo = media.logo,
                season = media.season,
                episode = media.episode,
                episodeName = media.episodeTitle,
                contentId = media.metaId,
                contentName = media.title,
                manualSelection = true
            )
        )
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = {
            val from = initialState.destination.route.orEmpty()
            val to = targetState.destination.route.orEmpty()
            val isAutoPlayNav = targetState.arguments
                ?.getString("autoPlayNav")
                ?.toBooleanStrictOrNull() == true
            if (isStreamToPlayer(from, to) && isAutoPlayNav) {
                EnterTransition.None
            } else {
                fadeIn(animationSpec = tween(NuvioMotion.tokens.durations.medium))
            }
        },
        exitTransition = {
            val from = initialState.destination.route.orEmpty()
            val to = targetState.destination.route.orEmpty()
            val isAutoPlayNav = targetState.arguments
                ?.getString("autoPlayNav")
                ?.toBooleanStrictOrNull() == true
            if (isStreamToPlayer(from, to) && isAutoPlayNav) {
                ExitTransition.None
            } else if (isLeavingFramedHeroTrailer() || coversPreviousScreen(to)) {
                fadeOut(animationSpec = tween(NuvioMotion.tokens.durations.medium), targetAlpha = 1f)
            } else {
                fadeOut(animationSpec = tween(NuvioMotion.tokens.durations.medium))
            }
        },
        popEnterTransition = {
            val from = initialState.destination.route.orEmpty()
            val to = targetState.destination.route.orEmpty()
            val isAutoPlayNav = initialState.arguments
                ?.getString("autoPlayNav")
                ?.toBooleanStrictOrNull() == true
            if (isPlayerToStream(from, to) && isAutoPlayNav) {
                EnterTransition.None
            } else if (coversPreviousScreen(from)) {
                fadeIn(animationSpec = tween(NuvioMotion.tokens.durations.medium), initialAlpha = 1f)
            } else {
                fadeIn(animationSpec = tween(NuvioMotion.tokens.durations.medium))
            }
        },
        popExitTransition = {
            val from = initialState.destination.route.orEmpty()
            val to = targetState.destination.route.orEmpty()
            val isAutoPlayNav = initialState.arguments
                ?.getString("autoPlayNav")
                ?.toBooleanStrictOrNull() == true
            if (isPlayerToStream(from, to) && isAutoPlayNav) {
                ExitTransition.None
            } else {
                fadeOut(animationSpec = tween(NuvioMotion.tokens.durations.medium))
            }
        }
    ) {
        composable(Screen.ExperienceModeSelection.route) {
            ExperienceModeSelectionScreen(
                onContinue = { mode ->
                    val destination = if (mode == ExperienceMode.ESSENTIAL) {
                        Screen.Home.route
                    } else {
                        Screen.LayoutSelection.route
                    }
                    navController.navigate(destination) {
                        popUpTo(Screen.ExperienceModeSelection.route) { inclusive = true }
                    }
                }
            )
        }

        composable(Screen.LayoutSelection.route) {
            LayoutSelectionScreen(
                onContinue = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.LayoutSelection.route) { inclusive = true }
                    }
                }
            )
        }

        rootComposable(Screen.Home.route) {
            // Live TV fork: back from On Demand, Home starts from its own hero backdrop.
            com.nuvio.tv.livetv.ondemand.OnDemandBackdropGuard.restoreForHome()
            // Live TV fork: keep Home's latest layout settings for the On Demand page.
            // Collected in the background, never read while drawing: reading it here made the
            // whole Home page rebuild on every change (scrolling, posters, trailers).
            run {
                val homeVmForSettings: com.nuvio.tv.ui.screens.home.HomeViewModel = androidx.hilt.navigation.compose.hiltViewModel()
                androidx.compose.runtime.LaunchedEffect(homeVmForSettings) {
                    homeVmForSettings.uiState.collect { com.nuvio.tv.livetv.ondemand.OnDemandHomeSettings.last = it }
                }
            }
            // Register direct-play action for Nuvio Echo hero banners on Home & Collections.
            androidx.compose.runtime.DisposableEffect(navController) {
                com.nuvio.tv.ui.components.EchoBannerActions.onPlayItem = { item, addonBaseUrl, manualSelection ->
                    val isSeries = item.apiType.equals("series", ignoreCase = true) ||
                        item.apiType.equals("tv", ignoreCase = true) ||
                        item.apiType.equals("anime", ignoreCase = true)
                    if (isSeries) {
                        navController.navigate(
                            Screen.Detail.createRoute(
                                itemId = item.id,
                                itemType = item.apiType,
                                addonBaseUrl = addonBaseUrl.ifBlank { null },
                                heroBackdropUrl = item.backdropUrl,
                                playOnLoad = true,
                                manualSelection = manualSelection,
                            )
                        )
                    } else {
                        val year = item.releaseInfo?.let { Regex("(19|20)\\d{2}").find(it)?.value }
                        navController.navigate(
                            Screen.Stream.createRoute(
                                videoId = item.id,
                                contentType = item.apiType,
                                title = item.name,
                                poster = item.poster,
                                backdrop = item.backdropUrl,
                                logo = item.logo,
                                year = year,
                                contentId = item.id,
                                contentName = item.name,
                                manualSelection = manualSelection,
                                returnToDetailOnBack = true,
                                returnToHomeOnBack = true,
                            )
                        )
                    }
                }
                onDispose {
                    com.nuvio.tv.ui.components.EchoBannerActions.onPlayItem = null
                }
            }
            fun createContinueWatchingRoute(
                item: ContinueWatchingItem,
                manualSelection: Boolean = false,
                startFromBeginning: Boolean = false,
                downloadMode: Boolean = false
            ): String {
                return when (item) {
                    is ContinueWatchingItem.InProgress -> Screen.Stream.createRoute(
                        videoId = item.progress.videoId.ifBlank { if (downloadMode) item.progress.contentId else "" },
                        contentType = item.progress.contentType,
                        title = item.progress.name,
                        poster = item.progress.poster,
                        backdrop = item.progress.backdrop,
                        logo = item.progress.logo,
                        season = item.progress.season,
                        episode = item.progress.episode,
                        episodeName = item.progress.episodeTitle,
                        genres = null,
                        year = null,
                        contentId = item.progress.contentId,
                        contentName = item.progress.name,
                        runtime = null,
                        manualSelection = manualSelection,
                        returnToDetailOnBack = item.progress.contentType.equals("series", ignoreCase = true),
                        returnToHomeOnBack = true,
                        startFromBeginning = startFromBeginning,
                        contentLanguage = item.contentLanguage,
                        downloadMode = downloadMode
                    )
                    is ContinueWatchingItem.NextUp -> Screen.Stream.createRoute(
                        videoId = item.info.videoId.ifBlank { if (downloadMode) item.info.contentId else "" },
                        contentType = item.info.contentType,
                        title = item.info.name,
                        poster = item.info.poster,
                        backdrop = item.info.backdrop,
                        logo = item.info.logo,
                        season = item.info.season,
                        episode = item.info.episode,
                        episodeName = item.info.episodeTitle,
                        genres = null,
                        year = null,
                        contentId = item.info.contentId,
                        contentName = item.info.name,
                        runtime = null,
                        manualSelection = manualSelection,
                        returnToDetailOnBack = item.info.contentType.equals("series", ignoreCase = true),
                        returnToHomeOnBack = true,
                        startFromBeginning = startFromBeginning,
                        contentLanguage = item.info.contentLanguage,
                        downloadMode = downloadMode
                    )
                }
            }

            val onDemandResume = com.nuvio.tv.livetv.ondemand.rememberOnDemandContinueWatching(navController) // Live TV fork
            // Live TV fork: get Live TV ready in the background, so the guide is there when opened.
            androidx.compose.runtime.LaunchedEffect(Unit) {
                runCatching { com.nuvio.tv.livetv.startup.LiveTvPreload.start(context) }
            }
            // Live TV fork: what the home screen's Live TV row opens.
            val openLiveTv = {
                navController.navigate(Screen.LiveTv.route) {
                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(
                com.nuvio.tv.livetv.home.LocalLiveTvHomeActions provides com.nuvio.tv.livetv.home.LiveTvHomeActions(
                    onHome = true,
                    openFullscreen = {
                        openLiveTv()
                        navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                    },
                    openGuide = { openLiveTv() },
                    openGame = { id ->
                        // Back on the game comes back to Home.
                        com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                            id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(Screen.Home.route, "Home")
                        )
                        navController.navigate(Screen.Sports.route) {
                            popUpTo(navController.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            ) {
            // Live TV fork: On Demand rows on Home (their cards open like on the On Demand page).
            com.nuvio.tv.livetv.home.HomeVodRowsHost(
                onOpenDetail = { itemId, itemType, addonBaseUrl, onDemandUid ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                    navController.currentBackStackEntry?.savedStateHandle?.set(
                        com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY, onDemandUid
                    )
                },
                onOpenDownloadEpisodes = { itemId, itemType, addonBaseUrl, onDemandUid ->
                    navController.navigate(Screen.Detail.createRoute(
                        itemId, itemType, addonBaseUrl, chooseDownloadEpisode = true
                    ))
                    navController.currentBackStackEntry?.savedStateHandle?.set(
                        com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY, onDemandUid
                    )
                },
                onPlay = { url, title, type, poster, contentId, contentName, season, episode, episodeName ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = url,
                            title = title,
                            // A blank id (adult titles): played without saving its place.
                            contentId = contentId.ifBlank { null },
                            contentType = type,
                            contentName = contentName,
                            poster = poster,
                            videoId = if (contentId.isBlank()) null else if (type == "series" && season != null && episode != null) "$contentId:$season:$episode" else contentId,
                            season = season,
                            episode = episode,
                            episodeTitle = episodeName,
                            addonName = com.nuvio.tv.livetv.ondemand.OnDemandStreams.GROUP_NAME
                        )
                    )
                },
                onOpenOnDemand = {
                    navController.navigate(Screen.OnDemand.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                // Downloaded and Recordings rows.
                onPlayDownload = { play -> playDownload(navController, play) },
                onOpenDownloads = { navController.navigate(Screen.PlaylistDownloads.route) { launchSingleTop = true } },
                onPlayRecording = { recordingId, poster ->
                    // Like Recordings: full screen in Live TV's player; Back comes back to Home.
                    com.nuvio.tv.livetv.record.RecordingLaunch.open(recordingId, false, Screen.Home.route, poster)
                    navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                },
                // Not as a menu page: Back comes straight back to Home.
                onOpenRecordings = { navController.navigate(Screen.RecordingsOpened.route) { launchSingleTop = true } }
            ) {
            val homeDownloadsCtx = androidx.compose.ui.platform.LocalContext.current
            androidx.compose.runtime.LaunchedEffect(homeDownloadsCtx) {
                com.nuvio.tv.ui.screens.settings.DownloadsPrefs.ensureLoaded(homeDownloadsCtx)
            }
            val homeDownloadsEnabled by com.nuvio.tv.ui.screens.settings.DownloadsPrefs.enabled.collectAsStateWithLifecycle()
            HomeScreen(
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    val heroBackdrop = HeroBackdropState.consumeAndClear()
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = itemId,
                            itemType = itemType,
                            addonBaseUrl = addonBaseUrl,
                            heroBackdropUrl = heroBackdrop
                        )
                    )
                },
                onContinueWatchingDetails = { item ->
                    val episode = (item as? ContinueWatchingItem.NextUp)?.info
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = item.contentId(),
                            itemType = item.contentType(),
                            heroBackdropUrl = HeroBackdropState.consumeAndClear(),
                            entryEpisodeFocus = episode?.let { DetailEntryEpisodeFocus(it.videoId, it.season, it.episode) }
                        )
                    )
                },
                onContinueWatchingClick = onDemandResume.click onContinueWatchingClick@{ item ->
                    if (!playbackAvailability.canStream(item)) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@onContinueWatchingClick
                    }
                    navController.navigate(createContinueWatchingRoute(item))
                },
                onContinueWatchingStartFromBeginning = onDemandResume.startOver onContinueWatchingStartFromBeginning@{ item ->
                    if (!playbackAvailability.canStream(item)) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@onContinueWatchingStartFromBeginning
                    }
                    navController.navigate(
                        createContinueWatchingRoute(item, startFromBeginning = true)
                    )
                },
                onContinueWatchingPlayManually = onDemandResume.manual onContinueWatchingPlayManually@{ item ->
                    if (!playbackAvailability.canStream(item)) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@onContinueWatchingPlayManually
                    }
                    navController.navigate(
                        createContinueWatchingRoute(item, manualSelection = true)
                    )
                },
                onDownloadCatalogMovie = if (homeDownloadsEnabled) { item ->
                    navController.navigate(Screen.Stream.createRoute(
                        videoId = item.id,
                        contentType = item.apiType,
                        title = item.name,
                        poster = item.poster,
                        backdrop = item.backdropUrl,
                        logo = item.logo,
                        contentId = item.id,
                        downloadMode = true
                    ))
                } else null,
                onDownloadCatalogSeries = if (homeDownloadsEnabled) { item, addonBaseUrl ->
                    navController.navigate(Screen.Detail.createRoute(
                        item.id, item.apiType, addonBaseUrl, chooseDownloadEpisode = true
                    ))
                } else null,
                onDownloadContinueWatching = if (homeDownloadsEnabled) { item ->
                    navController.navigate(createContinueWatchingRoute(item, downloadMode = true))
                } else null,
                onNavigateToCatalogSeeAll = { catalogId, addonId, type ->
                    navController.navigate(Screen.CatalogSeeAll.createRoute(catalogId, addonId, type))
                },
                onNavigateToFolderDetail = { collectionId, folderId ->
                    navController.navigate(Screen.FolderDetail.createRoute(collectionId, folderId))
                }
            )
            }
            }
        }

        composable(
            route = Screen.Detail.route,
            arguments = listOf(
                navArgument("itemId") { type = NavType.StringType },
                navArgument("itemType") { type = NavType.StringType },
                navArgument("addonBaseUrl") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("returnFocusSeason") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("returnFocusEpisode") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("returnFocusAllowSeasonAdvance") {
                    type = NavType.BoolType
                    defaultValue = true
                },
                navArgument("returnToHomeOnBack") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("heroBackdropUrl") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("entryVideoId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("entrySeason") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("entryEpisode") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("playOnLoad") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("manualSelection") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("chooseDownloadEpisode") {
                    type = NavType.StringType
                    defaultValue = "false"
                }
            )
        ) { backStackEntry ->
            val detailArgs = backStackEntry.arguments
            if (ServerCatalog.isCollection(detailArgs?.getString("itemId"), detailArgs?.getString("itemType"))) {
                ServerCatalogDestination(navController, backStackEntry)
                return@composable
            }
            val savedState = backStackEntry.savedStateHandle
            val returnToHomeOnBack = detailArgs
                ?.getString("returnToHomeOnBack")
                ?.toBooleanStrictOrNull() == true
            val returnFocusSeason by savedState.getStateFlow(
                "returnFocusSeason", detailArgs?.getString("returnFocusSeason")?.toIntOrNull()
            ).collectAsState()
            val returnFocusEpisode by savedState.getStateFlow(
                "returnFocusEpisode", detailArgs?.getString("returnFocusEpisode")?.toIntOrNull()
            ).collectAsState()
            val returnFocusAllowSeasonAdvance by savedState.getStateFlow(
                "returnFocusAllowSeasonAdvance",
                detailArgs?.getBoolean("returnFocusAllowSeasonAdvance", true) ?: true
            ).collectAsState()
            val heroRestoreToken by savedState.getStateFlow(
                "heroRestoreToken", 0
            ).collectAsState()
            val heroBackdropUrl = detailArgs?.getString("heroBackdropUrl")?.takeIf { it.isNotBlank() }
            val playOnLoad = detailArgs?.getString("playOnLoad")?.toBooleanStrictOrNull() == true
            val manualSelection = detailArgs?.getString("manualSelection")?.toBooleanStrictOrNull() == true
            val onDemandScope = androidx.compose.runtime.rememberCoroutineScope()
            var onDemandVersions by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf<List<com.nuvio.tv.livetv.ondemand.OnDemandRepository.Version>?>(null)
            }
            var onDemandPlayVersion by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<(String) -> Unit>({}) }
            onDemandVersions?.let { versions ->
                com.nuvio.tv.livetv.ondemand.OnDemandVersionPicker(
                    versions = versions,
                    onPick = { v -> onDemandVersions = null; onDemandPlayVersion(v.item.uid) },
                    onDismiss = { onDemandVersions = null }
                )
            }
            val playlistUid by savedState.getStateFlow<String?>(
                com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY, null
            ).collectAsState()
            val playlistDownload = playlistUid?.let { uid ->
                com.nuvio.tv.livetv.ondemand.rememberMatchedDownloadAction(uid)
            }
            val download: (Meta, Video?) -> Unit = { meta, video ->
                if (playlistDownload != null) playlistDownload(video?.season, video?.episode)
                else navController.navigate(catalogDownloadRoute(meta, video))
            }
            if (detailArgs?.getString("chooseDownloadEpisode")?.toBooleanStrictOrNull() == true) {
                EpisodeDownloadChooser(onDismiss = { navController.popBackStack() }, onDownload = download)
                return@composable
            }
            val entryEpisodeFocus = DetailEntryEpisodeFocus.fromRouteArgs(
                videoId = detailArgs?.getString("entryVideoId"),
                season = detailArgs?.getString("entrySeason"),
                episode = detailArgs?.getString("entryEpisode")
            )
            val detailDownloadsCtx = androidx.compose.ui.platform.LocalContext.current
            androidx.compose.runtime.LaunchedEffect(detailDownloadsCtx) {
                com.nuvio.tv.ui.screens.settings.DownloadsPrefs.ensureLoaded(detailDownloadsCtx)
            }
            val detailDownloadsEnabled by com.nuvio.tv.ui.screens.settings.DownloadsPrefs.enabled.collectAsStateWithLifecycle()
            DetailChildHost(parentNavController = navController) { childNav ->
            MetaDetailsScreen(
                onDownload = if (detailDownloadsEnabled) download else null,
                entryEpisodeFocus = entryEpisodeFocus,
                returnFocusSeason = returnFocusSeason,
                returnFocusEpisode = returnFocusEpisode,
                returnFocusAllowSeasonAdvance = returnFocusAllowSeasonAdvance,
                heroRestoreToken = heroRestoreToken,
                heroBackdropUrl = heroBackdropUrl,
                playOnLoad = playOnLoad,
                playOnLoadManually = manualSelection,
                onReturnFocusConsumed = {
                    savedState["returnFocusSeason"] = null
                    savedState["returnFocusEpisode"] = null
                    savedState["returnFocusAllowSeasonAdvance"] = true
                },
                onBackPress = {
                    if (returnToHomeOnBack) {
                        val popped = navController.popBackStack(Screen.Home.route, inclusive = false)
                        if (!popped) {
                            navController.navigate(Screen.Home.route) {
                                launchSingleTop = true
                            }
                        }
                    } else {
                        navController.popBackStack()
                    }
                },
                onNavigateToCastDetail = { personId, personName, preferCrew ->
                    childNav.navigate(Screen.CastDetail.createRoute(personId, personName, preferCrew))
                },
                onNavigateToTmdbEntityBrowse = { entityKind, entityId, entityName, sourceType ->
                    childNav.navigate(
                        Screen.TmdbEntityBrowse.createRoute(
                            entityKind = entityKind,
                            entityId = entityId,
                            entityName = entityName,
                            sourceType = sourceType
                        )
                    )
                },
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    childNav.navigateNestedDetail(itemId, itemType, addonBaseUrl)
                },
                onPlayClick = { videoId, contentType, contentId, title, poster, backdrop, logo, season, episode, episodeName, genres, year, runtime, contentLanguage ->
                  // Live TV fork: Play shows every source, also for titles opened from On Demand.
                  val onDemandUid = savedState.get<String>(com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY)
                  val openStreams = {
                    navController.navigate(
                        Screen.Stream.createRoute(
                            videoId = videoId,
                            contentType = contentType,
                            title = title,
                            poster = poster,
                            backdrop = backdrop,
                            logo = logo,
                            season = season,
                            episode = episode,
                            episodeName = episodeName,
                            genres = genres,
                            year = year,
                            contentId = contentId,
                            contentName = title,
                            runtime = runtime,
                            returnToDetailOnBack = contentType.equals("series", ignoreCase = true),
                            contentLanguage = contentLanguage
                        )
                    )
                  }
                  fun playVersion(uid: String) = onDemandScope.launch {
                      val resolved = runCatching {
                          com.nuvio.tv.livetv.ondemand.OnDemandPlay.resolve(context, uid, season, episode)
                      }.getOrNull()
                      if (resolved == null) openStreams()
                      else navController.navigate(
                          Screen.Player.createRoute(
                              streamUrl = resolved.url,
                              title = resolved.title,
                              // Everything Nuvio needs to track progress, so it shows up in
                              // Continue Watching (and Trakt / watched marks) like any stream.
                              year = year,
                              contentId = contentId,
                              contentType = contentType,
                              contentName = title,
                              poster = poster ?: resolved.poster,
                              backdrop = backdrop,
                              logo = logo,
                              videoId = videoId,
                              season = season,
                              episode = episode,
                              episodeTitle = episodeName,
                              addonName = com.nuvio.tv.livetv.ondemand.OnDemandStreams.GROUP_NAME,
                              bingeGroup = com.nuvio.tv.livetv.ondemand.OnDemandStreams.BINGE_GROUP,
                              contentLanguage = contentLanguage
                          )
                      )
                  }
                  // Play shows every source (your addons, debrid and 📡 On Demand) unless "Play Straight
                  // from My Provider" is on and the title was opened from On Demand.
                  if (onDemandUid == null) openStreams() else onDemandScope.launch {
                      if (!com.nuvio.tv.livetv.ondemand.OnDemandPlay.playDirect(context)) {
                          openStreams()
                          return@launch
                      }
                      // Several copies (4K / HD, other providers): ask which one.
                      val versions = runCatching {
                          com.nuvio.tv.livetv.ondemand.OnDemandPlay.versions(context, onDemandUid)
                      }.getOrDefault(emptyList())
                      if (versions.size > 1) {
                          onDemandVersions = versions
                          onDemandPlayVersion = { uid -> playVersion(uid) }
                      } else playVersion(onDemandUid)
                  }
                },
                onPlayManuallyClick = { videoId, contentType, contentId, title, poster, backdrop, logo, season, episode, episodeName, genres, year, runtime, contentLanguage ->
                    navController.navigate(
                        Screen.Stream.createRoute(
                            videoId = videoId,
                            contentType = contentType,
                            title = title,
                            poster = poster,
                            backdrop = backdrop,
                            logo = logo,
                            season = season,
                            episode = episode,
                            episodeName = episodeName,
                            genres = genres,
                            year = year,
                            contentId = contentId,
                            contentName = title,
                            runtime = runtime,
                            manualSelection = true,
                            returnToDetailOnBack = contentType.equals("series", ignoreCase = true),
                            contentLanguage = contentLanguage
                        )
                    )
                },
                onPlayStartFromBeginningClick = { videoId, contentType, contentId, title, poster, backdrop, logo, season, episode, episodeName, genres, year, runtime, contentLanguage ->
                    navController.navigate(
                        Screen.Stream.createRoute(
                            videoId = videoId,
                            contentType = contentType,
                            title = title,
                            poster = poster,
                            backdrop = backdrop,
                            logo = logo,
                            season = season,
                            episode = episode,
                            episodeName = episodeName,
                            genres = genres,
                            year = year,
                            contentId = contentId,
                            contentName = title,
                            runtime = runtime,
                            startFromBeginning = true,
                            returnToDetailOnBack = contentType.equals("series", ignoreCase = true),
                            contentLanguage = contentLanguage
                        )
                    )
                }
            )
            }
        }

        composable(
            route = Screen.Stream.route,
            arguments = listOf(
                navArgument("videoId") { type = NavType.StringType },
                navArgument("contentType") { type = NavType.StringType },
                navArgument("title") {
                    type = NavType.StringType
                    nullable = true
                },
                navArgument("poster") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("backdrop") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("logo") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("season") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("episode") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("episodeName") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("genres") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("year") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("contentId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("contentName") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("runtime") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("manualSelection") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("returnToDetailOnBack") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("returnToHomeOnBack") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("startFromBeginning") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("contentLanguage") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("profileId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("downloadMode") {
                    type = NavType.StringType
                    defaultValue = "false"
                }
            )
        ) { backStackEntry ->
            val streamArgs = backStackEntry.arguments
            val streamSavedState = backStackEntry.savedStateHandle
            val restoreSourceSelection by streamSavedState.getStateFlow(
                SOURCE_SELECTION_RESTORE_STATE_KEY, false
            ).collectAsState()
            val returnToDetailOnBack = streamArgs
                ?.getString("returnToDetailOnBack")
                ?.toBooleanStrictOrNull() == true
            val returnToHomeOnBack = streamArgs
                ?.getString("returnToHomeOnBack")
                ?.toBooleanStrictOrNull() == true
            val startFromBeginning = streamArgs
                ?.getString("startFromBeginning")
                ?.toBooleanStrictOrNull() == true
            val downloadMode = streamArgs?.getString("downloadMode")?.toBooleanStrictOrNull() == true
            StreamScreen(
                startFromBeginning = startFromBeginning,
                restoreSourceSelection = restoreSourceSelection,
                onSourceSelectionRestoreHandled = {
                    streamSavedState[SOURCE_SELECTION_RESTORE_STATE_KEY] = false
                },
                onBackPress = onBackPress@{
                    if (downloadMode) {
                        navController.popBackStack()
                        return@onBackPress
                    }
                    val streamContentType = streamArgs?.getString("contentType").orEmpty()
                    val streamContentId = streamArgs?.getString("contentId").orEmpty()
                    val season = streamArgs?.getString("season")?.toIntOrNull()
                    val episode = streamArgs?.getString("episode")?.toIntOrNull()
                    if (streamContentType.equals("series", ignoreCase = true) && streamContentId.isNotBlank()) {
                        val detailEntry = runCatching { navController.getBackStackEntry(Screen.Detail.route) }.getOrNull()
                        if (detailEntry != null) {
                            detailEntry.savedStateHandle["returnFocusSeason"] = season
                            detailEntry.savedStateHandle["returnFocusEpisode"] = episode
                            detailEntry.savedStateHandle["returnFocusAllowSeasonAdvance"] = false
                            navController.popBackStack(Screen.Detail.route, inclusive = false)
                        } else {
                            navController.navigate(
                                Screen.Detail.createRoute(
                                    itemId = streamContentId,
                                    itemType = streamContentType,
                                    addonBaseUrl = null,
                                    returnFocusSeason = season,
                                    returnFocusEpisode = episode,
                                    returnFocusAllowSeasonAdvance = false,
                                    returnToHomeOnBack = returnToHomeOnBack,
                                    heroBackdropUrl = streamArgs?.getString("backdrop")
                                )
                            ) {
                                popUpTo(Screen.Stream.route) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    } else {
                        navController.popBackStack()
                    }
                },
                onStreamSelected = { playbackInfo ->
                    val streamUrl = playbackInfo.url
                        ?: if (playbackInfo.isTorrent) "torrent://${playbackInfo.infoHash}" else null
                    streamUrl?.let { url ->
                        navController.navigate(
                            Screen.Player.createRoute(
                                streamUrl = url,
                                title = playbackInfo.title,
                                streamName = playbackInfo.streamName,
                                year = playbackInfo.year,
                                headers = playbackInfo.headers,
                                contentId = playbackInfo.contentId,
                                contentType = playbackInfo.contentType,
                                contentName = playbackInfo.contentName,
                                poster = playbackInfo.poster,
                                backdrop = playbackInfo.backdrop,
                                logo = playbackInfo.logo,
                                videoId = playbackInfo.videoId,
                                season = playbackInfo.season,
                                episode = playbackInfo.episode,
                                episodeTitle = playbackInfo.episodeTitle,
                                bingeGroup = playbackInfo.bingeGroup,
                                autoPlayNav = false,
                                returnToDetailOnBack = returnToDetailOnBack,
                                returnToHomeOnBack = returnToHomeOnBack,
                                filename = playbackInfo.filename,
                                videoHash = playbackInfo.videoHash,
                                videoSize = playbackInfo.videoSize,
                                startFromBeginning = startFromBeginning,
                                addonName = playbackInfo.addonName,
                                addonLogo = playbackInfo.addonLogo,
                                streamDescription = playbackInfo.streamDescription,
                                infoHash = playbackInfo.infoHash,
                                fileIdx = playbackInfo.fileIdx,
                                sources = playbackInfo.sources,
                                contentLanguage = playbackInfo.contentLanguage,
                                profileId = playbackInfo.profileId,
                                audioDelayMs = playbackInfo.audioDelayMs,
                                audioDelayLanguage = playbackInfo.audioDelayLanguage,
                                clearKeys = playbackInfo.clearKeys,
                                streamType = playbackInfo.streamType
                            )
                        )
                    }
                },
                onAutoPlayResolved = { playbackInfo ->
                    val autoPlayUrl = playbackInfo.url
                        ?: if (playbackInfo.isTorrent) "torrent://${playbackInfo.infoHash}" else null
                    autoPlayUrl?.let { url ->
                        navController.navigate(
                            Screen.Player.createRoute(
                                streamUrl = url,
                                title = playbackInfo.title,
                                streamName = playbackInfo.streamName,
                                year = playbackInfo.year,
                                headers = playbackInfo.headers,
                                contentId = playbackInfo.contentId,
                                contentType = playbackInfo.contentType,
                                contentName = playbackInfo.contentName,
                                poster = playbackInfo.poster,
                                backdrop = playbackInfo.backdrop,
                                logo = playbackInfo.logo,
                                videoId = playbackInfo.videoId,
                                season = playbackInfo.season,
                                episode = playbackInfo.episode,
                                episodeTitle = playbackInfo.episodeTitle,
                                bingeGroup = playbackInfo.bingeGroup,
                                autoPlayNav = true,
                                returnToDetailOnBack = returnToDetailOnBack,
                                returnToHomeOnBack = returnToHomeOnBack,
                                filename = playbackInfo.filename,
                                videoHash = playbackInfo.videoHash,
                                videoSize = playbackInfo.videoSize,
                                startFromBeginning = startFromBeginning,
                                addonName = playbackInfo.addonName,
                                addonLogo = playbackInfo.addonLogo,
                                streamDescription = playbackInfo.streamDescription,
                                infoHash = playbackInfo.infoHash,
                                fileIdx = playbackInfo.fileIdx,
                                sources = playbackInfo.sources,
                                contentLanguage = playbackInfo.contentLanguage,
                                profileId = playbackInfo.profileId,
                                audioDelayMs = playbackInfo.audioDelayMs,
                                audioDelayLanguage = playbackInfo.audioDelayLanguage,
                                clearKeys = playbackInfo.clearKeys,
                                fromLinkCache = playbackInfo.fromLinkCache,
                                streamType = playbackInfo.streamType
                            )
                        ) {
                            popUpTo(Screen.Stream.route) { inclusive = true }
                        }
                    }
                }
            )
        }

        composable(
            route = Screen.Player.route,
            arguments = listOf(
                navArgument("streamUrl") { type = NavType.StringType },
                navArgument("title") {
                    type = NavType.StringType
                    nullable = true
                },
                navArgument("streamName") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("year") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("headers") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("contentId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("contentType") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("contentName") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("poster") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("backdrop") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("logo") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("videoId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("season") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("episode") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("episodeTitle") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("bingeGroup") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("autoPlayNav") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("fromLinkCache") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("streamType") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("returnToDetailOnBack") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("returnToHomeOnBack") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("filename") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("videoHash") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("videoSize") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("startFromBeginning") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = "false"
                },
                navArgument("addonName") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("addonLogo") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("streamDescription") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("contentLanguage") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("cloudSessionToken") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("launchStartedAtMs") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("profileId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("audioDelayMs") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("audioDelayLanguage") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("clearKeys") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            fun popBackToStream(): Boolean {
                val autoPlayNavigation = backStackEntry.arguments
                    ?.getString("autoPlayNav")
                    ?.toBooleanStrictOrNull() == true
                val restoreEntry = navController.previousBackStackEntry?.takeIf { previousEntry ->
                    shouldArmSourceSelectionRestore(
                        autoPlayNavigation = autoPlayNavigation,
                        previousRoute = previousEntry.destination.route
                    )
                }
                val returnedToStream = navController.popBackStack(Screen.Stream.route, inclusive = false)
                if (returnedToStream && restoreEntry != null) {
                    restoreEntry.savedStateHandle[SOURCE_SELECTION_RESTORE_STATE_KEY] = true
                }
                return returnedToStream
            }

            fun navigateFromPostPlay(
                recommendation: PostPlayRecommendation,
                playOnLoad: Boolean,
                manualSelection: Boolean = false
            ) {
                val returnToHomeOnBack = backStackEntry.arguments
                    ?.getString("returnToHomeOnBack")
                    ?.toBooleanStrictOrNull() == true
                val playbackRootRoute = postPlayRecommendationPopUpRoute(
                    navController.previousBackStackEntry?.destination?.route
                )
                navController.navigate(
                    Screen.Detail.createRoute(
                        itemId = recommendation.id,
                        itemType = recommendation.contentType,
                        addonBaseUrl = recommendation.sourceAddonBaseUrl,
                        returnToHomeOnBack = returnToHomeOnBack,
                        heroBackdropUrl = recommendation.backdrop,
                        playOnLoad = playOnLoad,
                        manualSelection = manualSelection
                    )
                ) {
                    popUpTo(playbackRootRoute) { inclusive = true }
                }
            }

            PlayerScreen(
                onBackPress = { currentVideoId, currentSeason, currentEpisode, autoPlayEnabled, playbackCompleted ->
                    val args = backStackEntry.arguments
                    // Live TV fork: a recording goes back to Recordings (it has no details page).
                    if (com.nuvio.tv.livetv.record.RecordingResume.isRecording(args?.getString("contentType"))) {
                        navController.popBackStack()
                        return@PlayerScreen
                    }
                    val initialSeason = args?.getString("season")?.toIntOrNull()
                    val initialEpisode = args?.getString("episode")?.toIntOrNull()
                    val episodeChangedInPlace = playerEpisodeChangedInPlace(
                        initialSeason = initialSeason,
                        initialEpisode = initialEpisode,
                        currentSeason = currentSeason,
                        currentEpisode = currentEpisode
                    )
                    val returnToDetailOnBack = args?.getString("returnToDetailOnBack")
                        ?.toBooleanStrictOrNull() == true
                    val returnToHomeOnBack = args?.getString("returnToHomeOnBack")
                        ?.toBooleanStrictOrNull() == true
                    val contentType = args?.getString("contentType").orEmpty()
                    val contentId = args?.getString("contentId").orEmpty()
                    val focusSeason = currentSeason ?: initialSeason
                    val focusEpisode = currentEpisode ?: initialEpisode
                    fun returnToDetail() {
                        val detailEntry = navController.currentBackStack.value
                            .lastOrNull {
                                val itemId = it.arguments?.getString("itemId").orEmpty()
                                val itemType = it.arguments?.getString("itemType").orEmpty()
                                it.destination.route?.startsWith("detail/") == true &&
                                    itemId == contentId &&
                                    (itemType.isBlank() || contentType.isBlank() || itemType.equals(contentType, ignoreCase = true))
                            }
                        if (detailEntry != null) {
                            detailEntry.savedStateHandle["returnFocusSeason"] = focusSeason
                            detailEntry.savedStateHandle["returnFocusEpisode"] = focusEpisode
                            detailEntry.savedStateHandle["returnFocusAllowSeasonAdvance"] = playbackCompleted
                            navController.popBackStack(Screen.Detail.route, inclusive = false)
                        } else {
                            navController.navigate(
                                Screen.Detail.createRoute(
                                    itemId = contentId,
                                    itemType = contentType,
                                    addonBaseUrl = null,
                                    returnFocusSeason = focusSeason,
                                    returnFocusEpisode = focusEpisode,
                                    returnFocusAllowSeasonAdvance = playbackCompleted,
                                    returnToHomeOnBack = returnToHomeOnBack,
                                    heroBackdropUrl = args?.getString("backdrop")
                                )
                            ) {
                                popUpTo(Screen.Player.route) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }

                    when {
                        playbackCompleted && contentId.isNotBlank() -> {
                            returnToDetail()
                        }
                        episodeChangedInPlace && autoPlayEnabled -> {
                            // autoplay moved to next episode — skip Stream, go to detail
                            if (returnToDetailOnBack && contentType.equals("series", ignoreCase = true) && contentId.isNotBlank()) {
                                returnToDetail()
                            } else if (
                                navController.previousBackStackEntry?.destination?.route
                                    ?.startsWith("stream/") == true
                            ) {
                                // Binge group reuse keeps the first episode's manual Stream screen
                                // below the player; drop it like the autoplay path does
                                navController.popBackStack(Screen.Stream.route, inclusive = true)
                                navController.currentBackStackEntry
                                    ?.takeIf { it.destination.route?.startsWith("detail/") == true }
                                    ?.savedStateHandle
                                    ?.let { state ->
                                        state["returnFocusSeason"] = focusSeason
                                        state["returnFocusEpisode"] = focusEpisode
                                        state["returnFocusAllowSeasonAdvance"] = playbackCompleted
                                    }
                            } else {
                                navController.popBackStack()
                            }
                        }
                        playerBackOpensCurrentEpisodeStreams(episodeChangedInPlace, autoPlayEnabled) -> {
                            // manual stream switch to next episode — go to Stream of current episode
                            val videoId = currentVideoId ?: args?.getString("videoId").orEmpty()
                            if (videoId.isNotBlank() && contentType.isNotBlank()) {
                                navController.navigate(
                                    Screen.Stream.createRoute(
                                        videoId = videoId,
                                        contentType = contentType,
                                        title = args?.getString("title").orEmpty(),
                                        poster = args?.getString("poster"),
                                        backdrop = args?.getString("backdrop"),
                                        logo = args?.getString("logo"),
                                        season = focusSeason,
                                        episode = focusEpisode,
                                        year = args?.getString("year"),
                                        contentId = contentId.takeIf { it.isNotBlank() },
                                        contentName = args?.getString("contentName"),
                                        manualSelection = true,
                                        returnToDetailOnBack = returnToDetailOnBack,
                                        returnToHomeOnBack = returnToHomeOnBack,
                                        profileId = args?.getString("profileId")?.toIntOrNull()
                                    )
                                ) {
                                    popUpTo(Screen.Stream.route) { inclusive = true }
                                    launchSingleTop = true
                                }
                            } else {
                                navController.popBackStack()
                            }
                        }
                        else -> {
                            val returnedToStream = popBackToStream()
                            if (!returnedToStream) {
                                if (returnToDetailOnBack && contentType.equals("series", ignoreCase = true) && contentId.isNotBlank()) {
                                    returnToDetail()
                                } else {
                                    navController.popBackStack()
                                }
                            }
                        }
                    }
                },
                onPlaybackEnded = { nextVideoId, nextSeason, nextEpisode, exitReason ->
                    val args = backStackEntry.arguments
                    // Live TV fork: a recording that finishes goes back to Recordings.
                    if (com.nuvio.tv.livetv.record.RecordingResume.isRecording(args?.getString("contentType"))) {
                        navController.popBackStack()
                        return@PlayerScreen
                    }
                    val contentType = args?.getString("contentType").orEmpty()
                    val contentId = args?.getString("contentId").orEmpty()
                    val returnToDetailOnBack = args?.getString("returnToDetailOnBack")
                        ?.toBooleanStrictOrNull() == true
                    val returnToHomeOnBack = args?.getString("returnToHomeOnBack")
                        ?.toBooleanStrictOrNull() == true
                    if (nextVideoId != null && nextSeason != null && nextEpisode != null) {
                        val route = Screen.Stream.createRoute(
                            videoId = nextVideoId,
                            contentType = contentType,
                            title = args?.getString("title").orEmpty(),
                            poster = args?.getString("poster"),
                            backdrop = args?.getString("backdrop"),
                            logo = args?.getString("logo"),
                            season = nextSeason,
                            episode = nextEpisode,
                            episodeName = null,
                            genres = null,
                            year = args?.getString("year"),
                            contentId = contentId.takeIf { it.isNotBlank() },
                            contentName = args?.getString("contentName"),
                            runtime = null,
                            returnToDetailOnBack = returnToDetailOnBack,
                            returnToHomeOnBack = returnToHomeOnBack,
                            profileId = args?.getString("profileId")?.toIntOrNull()
                        )
                        navController.navigate(route) {
                            popUpTo(Screen.Player.route) { inclusive = true }
                        }
                    } else {
                        if (exitReason == PlayerExitReason.StillWatchingPrompt) {
                            val detailEntry = navController.currentBackStack.value
                                .lastOrNull { it.destination.route?.startsWith("detail/") == true }
                            if (detailEntry != null) {
                                detailEntry.savedStateHandle["returnFocusSeason"] = null
                                detailEntry.savedStateHandle["returnFocusEpisode"] = null
                                detailEntry.savedStateHandle["returnFocusAllowSeasonAdvance"] = true
                                val token = (detailEntry.savedStateHandle.get<Int>("heroRestoreToken") ?: 0) + 1
                                detailEntry.savedStateHandle["heroRestoreToken"] = token
                                navController.popBackStack(Screen.Detail.route, inclusive = false)
                            } else {
                                val contentId = args?.getString("contentId").orEmpty()
                                val contentType = args?.getString("contentType").orEmpty()
                                val returnToHomeOnBack = args?.getString("returnToHomeOnBack")
                                    ?.toBooleanStrictOrNull() == true
                                if (contentId.isNotBlank()) {
                                    navController.navigate(
                                        Screen.Detail.createRoute(
                                            itemId = contentId,
                                            itemType = contentType,
                                            addonBaseUrl = null,
                                            returnToHomeOnBack = returnToHomeOnBack,
                                            heroBackdropUrl = args?.getString("backdrop")
                                        )
                                    ) {
                                        popUpTo(Screen.Player.route) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                } else {
                                    val poppedToStream = navController.popBackStack(Screen.Stream.route, inclusive = true)
                                    if (!poppedToStream) {
                                        navController.popBackStack()
                                    }
                                }
                            }
                        } else {
                            val contentId = args?.getString("contentId").orEmpty()
                            val contentType = args?.getString("contentType").orEmpty()
                            val returnToHomeOnBack = args?.getString("returnToHomeOnBack")
                                ?.toBooleanStrictOrNull() == true
                            val focusSeason = args?.getString("season")?.toIntOrNull()
                            val focusEpisode = args?.getString("episode")?.toIntOrNull()
                            if (contentId.isNotBlank()) {
                                val detailEntry = navController.currentBackStack.value
                                    .lastOrNull {
                                        val itemId = it.arguments?.getString("itemId").orEmpty()
                                        val itemType = it.arguments?.getString("itemType").orEmpty()
                                        it.destination.route?.startsWith("detail/") == true &&
                                            itemId == contentId &&
                                            (itemType.isBlank() || contentType.isBlank() || itemType.equals(contentType, ignoreCase = true))
                                    }
                                if (detailEntry != null) {
                                    detailEntry.savedStateHandle["returnFocusSeason"] = focusSeason
                                    detailEntry.savedStateHandle["returnFocusEpisode"] = focusEpisode
                                    detailEntry.savedStateHandle["returnFocusAllowSeasonAdvance"] = true
                                    navController.popBackStack(Screen.Detail.route, inclusive = false)
                                } else {
                                    navController.navigate(
                                        Screen.Detail.createRoute(
                                            itemId = contentId,
                                            itemType = contentType,
                                            addonBaseUrl = null,
                                            returnFocusSeason = focusSeason,
                                            returnFocusEpisode = focusEpisode,
                                            returnToHomeOnBack = returnToHomeOnBack,
                                            heroBackdropUrl = args?.getString("backdrop")
                                        )
                                    ) {
                                        popUpTo(Screen.Player.route) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            } else {
                                val poppedToStream = navController.popBackStack(Screen.Stream.route, inclusive = true)
                                if (!poppedToStream) {
                                    navController.popBackStack()
                                }
                            }
                        }
                    }
                },
                onPlayRecommendation = { recommendation, manualSelection ->
                    navigateFromPostPlay(
                        recommendation = recommendation,
                        playOnLoad = true,
                        manualSelection = manualSelection
                    )
                },
                onOpenRecommendationDetails = { recommendation ->
                    navigateFromPostPlay(
                        recommendation = recommendation,
                        playOnLoad = false
                    )
                },
                onOpenPartyMedia = ::openPartyMedia,
                onPlaybackErrorBack = { currentVideoId, currentSeason, currentEpisode ->
                    val args = backStackEntry.arguments
                    // After the player moved on to another episode, the Stream screen below it
                    // still lists the episode playback started with. Going back there plays that
                    // episode again: a Stream screen created anew, as after the app was killed in
                    // the background, starts its episode's reused link by itself.
                    val openCurrentEpisode = playerErrorBackOpensCurrentEpisodeStreams(
                        currentVideoId = currentVideoId,
                        episodeChangedInPlace = playerEpisodeChangedInPlace(
                            initialSeason = args?.getString("season")?.toIntOrNull(),
                            initialEpisode = args?.getString("episode")?.toIntOrNull(),
                            currentSeason = currentSeason,
                            currentEpisode = currentEpisode
                        )
                    )
                    val returnedToStream = !openCurrentEpisode && popBackToStream()
                    if (!returnedToStream) {
                        val videoId = currentVideoId?.takeIf { openCurrentEpisode }
                            ?: args?.getString("videoId").orEmpty()
                        val contentType = args?.getString("contentType").orEmpty()
                        val title = args?.getString("title").orEmpty()

                        if (videoId.isBlank() || contentType.isBlank() || title.isBlank()) {
                            navController.popBackStack()
                        } else {
                            val route = Screen.Stream.createRoute(
                                videoId = videoId,
                                contentType = contentType,
                                title = title,
                                poster = args?.getString("poster"),
                                backdrop = args?.getString("backdrop"),
                                logo = args?.getString("logo"),
                                season = if (openCurrentEpisode) currentSeason else args?.getString("season")?.toIntOrNull(),
                                episode = if (openCurrentEpisode) currentEpisode else args?.getString("episode")?.toIntOrNull(),
                                episodeName = args?.getString("episodeTitle")?.takeUnless { openCurrentEpisode },
                                genres = null,
                                year = args?.getString("year"),
                                contentId = args?.getString("contentId"),
                                contentName = args?.getString("contentName"),
                                runtime = null,
                                manualSelection = true,
                                returnToDetailOnBack = args?.getString("returnToDetailOnBack")
                                    ?.toBooleanStrictOrNull() == true,
                                returnToHomeOnBack = args?.getString("returnToHomeOnBack")
                                    ?.toBooleanStrictOrNull() == true,
                                contentLanguage = args?.getString("contentLanguage"),
                                profileId = args?.getString("profileId")?.toIntOrNull()
                            )
                            // The earlier episode's Stream screen goes too, so Back from this list
                            // does not reach it.
                            val earlierEpisodeStreams = openCurrentEpisode &&
                                navController.currentBackStack.value.any {
                                    it.destination.route?.startsWith("stream/") == true
                                }

                            navController.navigate(route) {
                                popUpTo(if (earlierEpisodeStreams) Screen.Stream.route else Screen.Player.route) {
                                    inclusive = true
                                }
                                launchSingleTop = true
                            }
                        }
                    }
                }
            )
        }

        rootComposable(Screen.Search.route) { backStackEntry ->
            val searchViewModel: com.nuvio.tv.ui.screens.search.SearchViewModel =
                androidx.hilt.navigation.compose.hiltViewModel(backStackEntry)
            SearchScreen(
                viewModel = searchViewModel,
                // Live TV fork: the On Demand row (your provider's own titles).
                onOpenOnDemand = { itemId, itemType, addonBaseUrl, onDemandUid ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                    navController.currentBackStackEntry?.savedStateHandle?.set(
                        com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY, onDemandUid
                    )
                },
                onPlayOnDemand = { url, title, type, poster, contentId, contentName, season, episode, episodeName ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = url,
                            title = title,
                            // A blank id (adult titles): played without saving its place.
                            contentId = contentId.ifBlank { null },
                            contentType = type,
                            contentName = contentName,
                            poster = poster,
                            videoId = if (contentId.isBlank()) null else if (type == "series" && season != null && episode != null) "$contentId:$season:$episode" else contentId,
                            season = season,
                            episode = episode,
                            episodeTitle = episodeName,
                            addonName = com.nuvio.tv.livetv.ondemand.OnDemandStreams.GROUP_NAME
                        )
                    )
                },
                onOpenLiveTv = {
                    // Put the guide underneath, so Back from full screen lands on the guide
                    // with this channel highlighted (not back in search).
                    navController.navigate(Screen.LiveTv.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                    navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                },
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    val heroBackdrop = HeroBackdropState.consumeAndClear()
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = itemId,
                            itemType = itemType,
                            addonBaseUrl = addonBaseUrl,
                            heroBackdropUrl = heroBackdrop
                        )
                    )
                },
                onNavigateToSeeAll = { catalogId, addonId, type ->
                    navController.navigate(
                        Screen.CatalogSeeAll.createRoute(catalogId, addonId, type, fromSearch = true)
                    )
                },
                onOpenDiscover = { navController.navigate(Screen.Discover.route) }
            )
        }

        rootComposable(Screen.Discover.route, withInset = discoverIsRoot) {
            DiscoverScreen(
                showBuiltInHeader = !hideBuiltInHeaders,
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    val heroBackdrop = HeroBackdropState.consumeAndClear()
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = itemId,
                            itemType = itemType,
                            addonBaseUrl = addonBaseUrl,
                            heroBackdropUrl = heroBackdrop
                        )
                    )
                }
            )
        }

        composable(Screen.PlaylistDownloads.route) {
            com.nuvio.tv.livetv.ondemand.PlaylistDownloadsScreen(
                onLeave = { navController.popBackStack() },
                onOpenSettings = {
                    com.nuvio.tv.ui.screens.settings.SettingsOpenAt.pending.value = com.nuvio.tv.ui.screens.settings.SettingsCategory.DOWNLOADS
                    navController.navigate(Screen.Settings.route) { launchSingleTop = true }
                },
            ) { play -> playDownload(navController, play) }
        }

        // The same page from the side menu: a menu page (Back opens the menu).
        forkPageComposable(Screen.DownloadsPage.route) {
            com.nuvio.tv.livetv.ondemand.PlaylistDownloadsScreen(
                onOpenSettings = {
                    com.nuvio.tv.ui.screens.settings.SettingsOpenAt.pending.value = com.nuvio.tv.ui.screens.settings.SettingsCategory.DOWNLOADS
                    navController.navigate(Screen.Settings.route) { launchSingleTop = true }
                },
            ) { play -> playDownload(navController, play) }
        }

        rootComposable(Screen.Library.route) {
            LibraryScreen(
                onOpenDownloads = { navController.navigate(Screen.PlaylistDownloads.route) },
                onOpenCalendar = { navController.navigate(Screen.Calendar.route) { launchSingleTop = true } },
                showBuiltInHeader = !hideBuiltInHeaders,
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                },
                onNavigateToCatalogSeeAll = { catalogId, addonId, type ->
                    navController.navigate(Screen.CatalogSeeAll.createRoute(catalogId, addonId, type))
                },
                onCloudPlaybackResolved = { info ->
                    val filename = info.filename ?: info.file.name
                    navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = info.url,
                            title = filename,
                            streamName = filename,
                            contentType = "cloud",
                            contentName = info.item.name,
                            videoId = "${info.item.stableKey}:${info.file.stableKey}",
                            season = 1,
                            episode = info.sequenceIndex + 1,
                            episodeTitle = filename,
                            filename = filename,
                            videoSize = info.videoSizeBytes,
                            addonName = info.item.providerName,
                            streamDescription = info.item.name,
                            cloudSessionToken = info.sessionToken
                        )
                    )
                }
            )
        }

        fun returnToSports() {
            // Multi-view leaves Sports right below fullscreen. Saving and restoring that
            // whole stack would restore Live TV on top of Sports again.
            if (navController.previousBackStackEntry?.destination?.route == Screen.Sports.route &&
                navController.popBackStack()) return
            navController.navigate(Screen.Sports.route) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }

        forkPageComposable(Screen.LiveTv.route) { entry ->
            val currentEntry by navController.currentBackStackEntryAsState()
            // Modern Interface on: the from-scratch Live TV screens (livetv/mui). "Classic" keeps the original.
            val modernLive = com.nuvio.tv.livetv.ui.ModernLook.on
            if (modernLive) {
                com.nuvio.tv.livetv.mui.MuiLiveTvScreen(
                    leftLiveTv = {
                        navController.currentDestination?.route !in setOf(
                            Screen.LiveTvPlayer.route, Screen.LiveTvSettings.route, Screen.Recordings.route,
                            Screen.LiveTvMultiview.route, Screen.SportsMultiview.route, Screen.Search.route
                        )
                    },
                    onOpenSettings = { navController.navigate(Screen.LiveTvSettings.route) },
                    onOpenRecordings = { navController.navigate(Screen.Recordings.route) { launchSingleTop = true } },
                    onOpenMultiview = { navController.navigate(Screen.LiveTvMultiview.route) { launchSingleTop = true } },
                    reserveNavPill = hideBuiltInHeaders,
                    onOpenSports = { navController.navigate(Screen.Sports.route) { launchSingleTop = true } },
                    onOpenSportsMultiview = { panes, channelKey ->
                        com.nuvio.tv.livetv.sports.SportsWatchLaunch.request(panes, channelKey)
                        navController.navigate(Screen.SportsMultiview.route) { launchSingleTop = true }
                    },
                    onOpenSportsGame = { id ->
                        com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                            id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(com.nuvio.tv.livetv.sports.SportsLaunch.LIVE_FULLSCREEN, "Live TV")
                        )
                        navController.navigate(Screen.Sports.route) {
                            popUpTo(navController.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onFindInNuvio = { navController.navigate(Screen.Search.route) { launchSingleTop = true } },
                    onOpenNuvioTitle = { t ->
                        navController.navigate(
                            Screen.Detail.createRoute(
                                itemId = t.id, itemType = t.type, addonBaseUrl = t.addonBaseUrl,
                                returnFocusSeason = t.season, returnFocusEpisode = t.episode,
                            )
                        ) { launchSingleTop = true }
                    },
                    onReturnTo = { route ->
                        if (!navController.popBackStack(route, inclusive = false)) {
                            navController.navigate(route) { launchSingleTop = true }
                        }
                    },
                    onReturnToSports = ::returnToSports,
                )
            } else
            com.nuvio.tv.livetv.ui.LiveTvGuideScreen(
                isCurrentDestination = currentEntry == entry,
                // Only these sit on top of the guide and come back to it; anywhere else counts as leaving Live TV.
                leftLiveTv = {
                    navController.currentDestination?.route !in setOf(
                        Screen.LiveTvPlayer.route, Screen.LiveTvSettings.route, Screen.Recordings.route,
                        Screen.LiveTvMultiview.route, Screen.SportsMultiview.route, Screen.Search.route
                    )
                },
                onOpenFullscreen = {
                    navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                },
                onOpenSettings = { navController.navigate(Screen.LiveTvSettings.route) },
                // Recordings opens from the guide now (Back comes back to the guide).
                onOpenRecordings = { navController.navigate(Screen.Recordings.route) { launchSingleTop = true } },
                onOpenMultiview = { navController.navigate(Screen.LiveTvMultiview.route) { launchSingleTop = true } },
                onOpenSportsMultiview = { panes, channelKey ->
                    com.nuvio.tv.livetv.sports.SportsWatchLaunch.request(panes, channelKey)
                    navController.navigate(Screen.SportsMultiview.route) { launchSingleTop = true }
                },
                onFindInNuvio = {
                    // Back from search returns to the guide.
                    navController.navigate(Screen.Search.route) { launchSingleTop = true }
                },
                onOpenNuvioTitle = { t ->
                    // The show's page in Nuvio (on its episode when the guide gives it); Back returns to the guide.
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = t.id,
                            itemType = t.type,
                            addonBaseUrl = t.addonBaseUrl,
                            returnFocusSeason = t.season,
                            returnFocusEpisode = t.episode
                        )
                    ) { launchSingleTop = true }
                },
                onReturnToSports = ::returnToSports,
                // Full screen, the Games list: the game you're watching on its Sports page (the
                // picture carries on in the page's window); Back there goes back to full screen.
                onOpenSportsGame = { id ->
                    com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                        id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(com.nuvio.tv.livetv.sports.SportsLaunch.LIVE_FULLSCREEN, "Live TV")
                    )
                    navController.navigate(Screen.Sports.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                // A recording played full screen: Back goes to the screen it was picked on.
                onReturnTo = { route ->
                    if (!navController.popBackStack(route, inclusive = false)) {
                        navController.navigate(route) { launchSingleTop = true }
                    }
                }
            )
        }

        forkPageComposable(Screen.Recordings.route) {
            // Live TV fork: recorded shows, played full screen in Live TV's own player (its seek
            // bar, 30 s skips); Back comes back here.
            RecordingsRoute(navController, Screen.Recordings.route)
        }

        // The same page opened from a Home row card: not a menu page, so Back returns to Home.
        composable(Screen.RecordingsOpened.route) {
            RecordingsRoute(navController, Screen.RecordingsOpened.route)
        }

        composable(Screen.RecordingSettings.route) {
            com.nuvio.tv.ui.screens.settings.RecordingSettingsScreen()
        }

        if (com.nuvio.tv.mediaextras.VIDEOS_AVAILABLE) forkPageComposable(Screen.Videos.route) {
            com.nuvio.tv.mediaextras.MediaDestination(video = true, navController)
        }
        forkPageComposable(Screen.Music.route) {
            com.nuvio.tv.mediaextras.MediaDestination(video = false, navController)
        }
        forkPageComposable(Screen.Calendar.route) {
            // Live TV fork: when your shows' new episodes and your movies come out.
            com.nuvio.tv.livetv.calendar.CalendarScreen(
                onOpenDetail = { id, type, addonBaseUrl, season, episode ->
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = id,
                            itemType = type,
                            addonBaseUrl = addonBaseUrl,
                            entryEpisodeFocus = DetailEntryEpisodeFocus.fromRouteArgs(null, season?.toString(), episode?.toString())
                        )
                    )
                },
                onFindSources = { e ->
                    val videoId = e.videoId
                    if (videoId != null) {
                        navController.navigate(
                            Screen.Stream.createRoute(
                                videoId = videoId,
                                contentType = "series",
                                title = e.title,
                                poster = e.poster,
                                backdrop = e.background,
                                season = e.season,
                                episode = e.episode,
                                episodeName = e.episodeTitle,
                                contentId = e.contentId,
                                contentName = e.title,
                                runtime = e.runtimeMin
                            )
                        )
                    }
                },
                onOpenLive = { com.nuvio.tv.livetv.sports.openLiveTvFullscreen(navController) },
                onPlayRecording = { _, _, _, recordingId ->
                    // Like Recordings: full screen in Live TV's player; Back comes back here.
                    com.nuvio.tv.livetv.record.RecordingLaunch.open(recordingId, false, Screen.Calendar.route)
                    navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                },
                onOpenGame = { id ->
                    // Back on the game comes back here (the Calendar, where you were), not to the
                    // Sports hub.
                    com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                        id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(Screen.Calendar.route, "Calendar")
                    )
                    // Like picking Sports in the menu: the Calendar keeps its own place, and picking
                    // Calendar in the menu afterwards opens the Calendar (not Sports again).
                    navController.navigate(Screen.Sports.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            )
        }

        forkPageComposable(Screen.Sports.route) { sportsEntry ->
            // A Sports page that isn't the one on screen (left behind by a page switch that got
            // cut short) stays drawn and working out of sight, a second copy alongside the real one,
            // until Sports is picked again. Once it's been off screen longer than a page fade, it's
            // closed (its lists, video window and timers with it).
            val currentEntry by navController.currentBackStackEntryAsState()
            val onScreen = currentEntry?.id == sportsEntry.id
            var sportsShown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
            androidx.compose.runtime.LaunchedEffect(onScreen) {
                if (onScreen) sportsShown = true
                else {
                    kotlinx.coroutines.delay(1_500)
                    if (sportsShown) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Sports: an extra copy of the page was left open off screen; closed it")
                    sportsShown = false
                }
            }
            // Live TV fork: the Sports page (scores, schedules, which of your channels show each game).
            // Modern Interface (Settings → Live TV → Look) restyles the grays here; off = no change.
            if (sportsShown && com.nuvio.tv.livetv.ui.ModernLook.on) {
                com.nuvio.tv.livetv.mui.MuiSportsScreen(
                    onOpenLive = { com.nuvio.tv.livetv.sports.openLiveTvFullscreen(navController) },
                    onPlayRecording = { recordingId ->
                        // Like Recordings: full screen in Live TV's player; Back comes back to Sports.
                        com.nuvio.tv.livetv.record.RecordingLaunch.open(recordingId, false, Screen.Sports.route)
                        navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                    },
                    onOpenAddons = { navController.navigate(Screen.AddonManager.route) { launchSingleTop = true } },
                    onOpenSettings = {
                        com.nuvio.tv.ui.screens.settings.SettingsOpenAt.pending.value = com.nuvio.tv.ui.screens.settings.SettingsCategory.SPORTS
                        navController.navigate(Screen.Settings.route) { launchSingleTop = true }
                    },
                    onOpenMultiview = { channelKey ->
                        com.nuvio.tv.livetv.sports.SportsWatchLaunch.request(2, channelKey)
                        navController.navigate(Screen.SportsMultiview.route) { launchSingleTop = true }
                    },
                    onReturnTo = { route ->
                        if (route == com.nuvio.tv.livetv.sports.SportsLaunch.LIVE_FULLSCREEN) {
                            com.nuvio.tv.livetv.sports.openLiveTvFullscreen(navController)
                        } else runCatching {
                            navController.navigate(route) {
                                popUpTo(navController.graph.startDestinationId) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    },
                    reserveNavPill = hideBuiltInHeaders,
                )
            } else
            if (sportsShown) com.nuvio.tv.livetv.ui.ModernGuideTheme { com.nuvio.tv.livetv.sports.SportsScreen(
                onOpenLive = { com.nuvio.tv.livetv.sports.openLiveTvFullscreen(navController) },
                onOpenMultiview = { channelKey ->
                    com.nuvio.tv.livetv.sports.SportsWatchLaunch.request(2, channelKey)
                    navController.navigate(Screen.SportsMultiview.route) { launchSingleTop = true }
                },
                // Back on a game opened from another page: that page again, as it was (like
                // picking it in the side menu).
                onReturnTo = { route ->
                    if (route == com.nuvio.tv.livetv.sports.SportsLaunch.LIVE_FULLSCREEN) {
                        // Opened from full screen (the Games list): back to full screen.
                        com.nuvio.tv.livetv.sports.openLiveTvFullscreen(navController)
                    } else if (route == Screen.LiveTvMultiview.route || route == Screen.SportsMultiview.route) {
                        // Multiview is still under this page: go back to it, the pages beneath stay as they were.
                        if (!navController.popBackStack(route, inclusive = false)) {
                            runCatching { navController.navigate(route) { launchSingleTop = true } }
                        }
                    } else runCatching {
                        navController.navigate(route) {
                            popUpTo(navController.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }
            ) }
        }

        forkPageComposable(Screen.OnDemand.route) {
            // Live TV fork: On Demand in Nuvio's own home layout (Classic, Grid or Modern, as set
            // for Home), with every layout option taken from Home itself.
            // Home's settings, read safely: Home may not be in the history (it's removed when the
            // side menu switches pages and a profile picker is the start), and a removed Home
            // must never be touched (that crashed the app, often on Back). Looked up afresh each
            // time, used only while alive; otherwise the last settings Home had are used.
            val homeEntry = runCatching { navController.getBackStackEntry(Screen.Home.route) }.getOrNull()
                ?.takeIf { it.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.CREATED) }
            val homeVm: com.nuvio.tv.ui.screens.home.HomeViewModel? = homeEntry?.let { androidx.hilt.navigation.compose.hiltViewModel(it) }
            // Only Home's settings (layout, poster size…), not its rows: Home loading or updating
            // its own rows in the background must not rebuild this page.
            val homeSettingsFlow = androidx.compose.runtime.remember(homeVm) {
                homeVm?.uiState?.map { it.settingsOnly() }?.distinctUntilChanged()
            }
            val homeSettings = homeSettingsFlow?.collectAsStateWithLifecycle(initialValue = null)?.value
                ?.also { com.nuvio.tv.livetv.ondemand.OnDemandHomeSettings.last = it }
                ?: com.nuvio.tv.livetv.ondemand.OnDemandHomeSettings.last?.settingsOnly()
            com.nuvio.tv.livetv.ondemand.OnDemandHomeScreen(
                onOpenDownloads = { navController.navigate(Screen.PlaylistDownloads.route) },
                homeSettings = homeSettings,
                onOpenDetail = { itemId, itemType, addonBaseUrl, onDemandUid ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                    navController.currentBackStackEntry?.savedStateHandle?.set(
                        com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY, onDemandUid
                    )
                },
                onPlay = { url, title, type, poster, contentId, contentName, season, episode, episodeName ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = url,
                            title = title,
                            // A blank id (adult titles): played without saving its place.
                            contentId = contentId.ifBlank { null },
                            contentType = type,
                            contentName = contentName,
                            poster = poster,
                            videoId = if (contentId.isBlank()) null else if (type == "series" && season != null && episode != null) "$contentId:$season:$episode" else contentId,
                            season = season,
                            episode = episode,
                            episodeTitle = episodeName,
                            addonName = com.nuvio.tv.livetv.ondemand.OnDemandStreams.GROUP_NAME
                        )
                    )
                },
                // Search goes to Nuvio's own search (results open the usual details page, where
                // your provider's copies are offered too).
                onOpenSearch = {
                    // What this search shows is set for On Demand in Live TV settings.
                    com.nuvio.tv.livetv.ui.LiveTvSearchBridge.origin.value = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.ON_DEMAND
                    navController.navigate(Screen.Search.route) { launchSingleTop = true }
                }
            )
        }

        fun returnFromMultiview(route: String) {
            if (navController.previousBackStackEntry?.destination?.route == Screen.LiveTv.route &&
                navController.popBackStack()) return
            // Keep the originating page below fullscreen and discard the outgoing pane route.
            // Restoring a saved Live TV stack here could bring a second Multiview back.
            navController.navigate(Screen.LiveTv.route) {
                popUpTo(route) { inclusive = true }
                launchSingleTop = true
                restoreState = false
            }
        }

        composable(Screen.LiveTvMultiview.route) {
            com.nuvio.tv.livetv.multiview.MultiviewScreen(
                onBack = { navController.popBackStack() },
                onSingle = { returnFromMultiview(Screen.LiveTvMultiview.route) },
                onOpenGame = { id ->
                    com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                        id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(Screen.LiveTvMultiview.route, "Multiview")
                    )
                    navController.navigate(Screen.Sports.route) { launchSingleTop = true }
                }
            )
        }

        composable(Screen.SportsMultiview.route) {
            val fromLiveTv = androidx.compose.runtime.remember {
                navController.previousBackStackEntry?.destination?.route == Screen.LiveTv.route
            }
            com.nuvio.tv.livetv.multiview.MultiviewScreen(
                onBack = { navController.popBackStack() },
                startOnSports = true,
                reopenSportsStrip = fromLiveTv,
                onOpenGame = { id ->
                    com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                        id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(Screen.SportsMultiview.route, "Multiview")
                    )
                    navController.navigate(Screen.Sports.route) { launchSingleTop = true }
                },
                onSingle = { returnFromMultiview(Screen.SportsMultiview.route) },
            )
        }

        composable(Screen.LiveTvPlayer.route) {
            // Live TV fork: full screen now happens inside the guide (one video view that just
            // grows), so this route hands over to the guide in full screen.
            androidx.compose.runtime.LaunchedEffect(Unit) {
                com.nuvio.tv.livetv.ui.LiveTvFullscreen.request()
                if (!navController.popBackStack(Screen.LiveTv.route, inclusive = false)) {
                    navController.navigate(Screen.LiveTv.route) {
                        popUpTo(Screen.LiveTvPlayer.route) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
        }

        composable(Screen.LiveTvSettings.route) {
            com.nuvio.tv.ui.screens.settings.LiveTvSettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenSharing = {
                    com.nuvio.tv.settings.sharing.SharingLaunch.pending.value = com.nuvio.tv.settings.sharing.SharingLaunch.Mode.SYNC
                    navController.navigate(Screen.Settings.route) { launchSingleTop = true }
                }
            )
        }

        rootComposable(Screen.Settings.route) {
            SettingsScreen(
                showBuiltInHeader = !hideBuiltInHeaders,
                onNavigateToLiveTv = { navController.navigate(Screen.LiveTvSettings.route) },
                onNavigateToAddons = { navController.navigate(Screen.AddonManager.route) },
                onNavigateToPlugins = { navController.navigate(Screen.Plugins.route) },
                onNavigateToCatalogOrder = { navController.navigate(Screen.CatalogOrder.route) },
                onNavigateToCollections = { navController.navigate(Screen.Collections.route) },
                onNavigateToAuthQrSignIn = { navController.navigate(Screen.AuthQrSignIn.route) },
                onNavigateToManageProfiles = { navController.navigate(Screen.ManageProfiles.route) },
                onNavigateToSupportersContributors = {
                    navController.navigate(Screen.SupportersContributors.route)
                },
                onNavigateToLicensesAttributions = {
                    navController.navigate(Screen.LicensesAttributions.route)
                },
                onNavigateToWatchParty = { navController.navigate(Screen.WatchParty.createRoute()) }
            )
        }

        composable(
            route = Screen.WatchParty.route,
            arguments = listOf(
                navArgument("code") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { backStackEntry ->
            PartyScreen(
                initialCode = backStackEntry.arguments?.getString("code").orEmpty(),
                onBackPress = { navController.popBackStack() },
                onWatch = ::openPartyMedia
            )
        }

        composable(Screen.ManageProfiles.route) {
            ProfileSelectionScreen(
                onProfileSelected = {},
                screenMode = ProfileSelectionMode.Management,
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.Tracking.route) {
            TrackingSettingsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.TmdbSettings.route) {
            TmdbSettingsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.ThemeSettings.route) {
            ThemeSettingsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.PlaybackSettings.route) {
            PlaybackSettingsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.About.route) {
            AboutScreen(
                onBackPress = { navController.popBackStack() },
                onNavigateToSupportersContributors = {
                    navController.navigate(Screen.SupportersContributors.route)
                },
                onNavigateToLicensesAttributions = {
                    navController.navigate(Screen.LicensesAttributions.route)
                }
            )
        }

        if (AppFeaturePolicy.supportNuvioEnabled) {
            composable(Screen.SupportersContributors.route) {
                SupportersContributorsScreen(
                    onBackPress = { navController.popBackStack() }
                )
            }
        }

        composable(Screen.LicensesAttributions.route) {
            LicensesAttributionsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.AddonManager.route) {
            AddonManagerScreen(
                showBuiltInHeader = !hideBuiltInHeaders,
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.CatalogOrder.route) {
            CatalogOrderScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.Collections.route) {
            com.nuvio.tv.ui.screens.collection.CollectionManagementScreen(
                onNavigateToEditor = { collectionId ->
                    navController.navigate(Screen.CollectionEditor.createRoute(collectionId))
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.CollectionEditor.route,
            arguments = listOf(
                navArgument("collectionId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) {
            com.nuvio.tv.ui.screens.collection.CollectionEditorScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.FolderDetail.route,
            arguments = listOf(
                navArgument("collectionId") { type = NavType.StringType },
                navArgument("folderId") { type = NavType.StringType }
            )
        ) {
            com.nuvio.tv.ui.screens.collection.FolderDetailScreen(
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    val heroBackdrop = HeroBackdropState.consumeAndClear()
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl, heroBackdropUrl = heroBackdrop))
                },
                onBack = { navController.popBackStack() }
            )
        }

        if (AppFeaturePolicy.pluginsEnabled) {
            composable(Screen.Plugins.route) {
                PluginScreen(
                    onBackPress = { navController.popBackStack() }
                )
            }
        }

        composable(Screen.Account.route) {
            AuthQrSignInScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.AuthSignIn.route) {
            AuthQrSignInScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.AuthQrSignIn.route) {
            AuthQrSignInScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.LayoutSettings.route) {
            LayoutSettingsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.CatalogSeeAll.route,
            arguments = listOf(
                navArgument("catalogId") { type = NavType.StringType },
                navArgument("addonId") { type = NavType.StringType },
                navArgument("type") { type = NavType.StringType },
                navArgument("fromSearch") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { backStackEntry ->
            val catalogId = backStackEntry.arguments?.getString("catalogId") ?: ""
            val addonId = backStackEntry.arguments?.getString("addonId") ?: ""
            val type = backStackEntry.arguments?.getString("type") ?: ""
            val fromSearch = backStackEntry.arguments?.getBoolean("fromSearch") ?: false
            if (ServerCatalog.isServerAddonId(addonId) && !fromSearch) {
                ServerCatalogDestination(navController, backStackEntry)
                return@composable
            }

            // When coming from search, get the SearchViewModel from the Search back stack entry
            // so we share the same data (existing results + pagination)
            val searchBackStackEntry = androidx.compose.runtime.remember(fromSearch) {
                if (fromSearch) {
                    try { navController.getBackStackEntry(Screen.Search.route) } catch (_: Exception) { null }
                } else null
            }
            val searchViewModel: com.nuvio.tv.ui.screens.search.SearchViewModel? =
                if (searchBackStackEntry != null) {
                    androidx.hilt.navigation.compose.hiltViewModel<com.nuvio.tv.ui.screens.search.SearchViewModel>(searchBackStackEntry)
                } else null
            val homeBackStackEntry = androidx.compose.runtime.remember {
                try { navController.getBackStackEntry(Screen.Home.route) } catch (_: Exception) { null }
            }
            val homeViewModel: com.nuvio.tv.ui.screens.home.HomeViewModel =
                if (homeBackStackEntry != null) {
                    androidx.hilt.navigation.compose.hiltViewModel(homeBackStackEntry)
                } else {
                    androidx.hilt.navigation.compose.hiltViewModel(backStackEntry)
                }

            CatalogSeeAllScreen(
                catalogId = catalogId,
                addonId = addonId,
                type = type,
                searchViewModel = searchViewModel,
                viewModel = homeViewModel,
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                },
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.CastDetail.route,
            arguments = listOf(
                navArgument("personId") { type = NavType.StringType },
                navArgument("personName") { type = NavType.StringType },
                navArgument("preferCrew") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) {
            CastDetailScreen(
                onBackPress = { navController.popBackStack() },
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                }
            )
        }

        composable(
            route = Screen.TmdbEntityBrowse.route,
            arguments = listOf(
                navArgument("entityKind") { type = NavType.StringType },
                navArgument("entityId") { type = NavType.IntType },
                navArgument("entityName") { type = NavType.StringType },
                navArgument("sourceType") {
                    type = NavType.StringType
                    defaultValue = "tv"
                }
            )
        ) {
            TmdbEntityBrowseScreen(
                onBackPress = { navController.popBackStack() },
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                }
            )
        }
    }
}
