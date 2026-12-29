package com.nuvio.tv

import com.nuvio.tv.ui.util.tryRequestFocus
import com.nuvio.tv.ui.util.isRtlLayout
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.verticalScroll
import com.nuvio.tv.livetv.record.LiveTvRecordingService
import com.nuvio.tv.livetv.ui.shrinkToFit
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Movie
import com.nuvio.tv.mediaextras.LocalMediaAccess
import com.nuvio.tv.mediaextras.rememberMediaAccess
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.nuvio.tv.ui.screens.ambient.AmbientIdleController
import com.nuvio.tv.ui.screens.ambient.AmbientModeHost
import com.nuvio.tv.ui.screens.ambient.LocalAmbientIdleController
import com.nuvio.tv.ui.components.LaunchAnimation
import com.nuvio.tv.ui.components.LaunchAnimationState
import com.nuvio.tv.ui.components.LocalStartupLoadingState
import com.nuvio.tv.ui.components.LocalStartupSplashEnabled
import com.nuvio.tv.ui.components.StartupLoadingState
import com.nuvio.tv.ui.components.StartupSplashScreen
import com.nuvio.tv.ui.components.StartupDestination
import com.nuvio.tv.ui.components.shouldShowStartupSplash
import com.nuvio.tv.ui.components.startupDestinationForRoute
import com.nuvio.tv.core.runtime.PluginRuntimeHooks
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.use
import androidx.core.os.ConfigurationCompat
import androidx.core.splashscreen.R as SplashR
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.doOnAttach
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.metrics.performance.JankStats
import androidx.metrics.performance.PerformanceMetricsState
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import androidx.tv.material3.contentColorFor
import androidx.tv.material3.rememberDrawerState
import com.nuvio.tv.R
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.auth.DeviceSessionRegistration
import com.nuvio.tv.core.deeplink.DeepLinkHandler
import com.nuvio.tv.core.deeplink.DeepLinkInstallResult
import com.nuvio.tv.data.repository.TrackingAddonConsentController
import com.nuvio.tv.ui.components.TrackingAddonConsentDialog
import com.nuvio.tv.core.deeplink.DeepLinkParser
import com.nuvio.tv.core.player.PlayerWindowBackdrop
import com.nuvio.tv.core.party.PartyRepository
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sync.ProfileSyncService
import com.nuvio.tv.core.sync.StartupSyncService
import com.nuvio.tv.core.tracking.TrackingProgressRefreshCoordinator
import com.nuvio.tv.core.tracking.TrackingRefreshIntent
import com.nuvio.tv.data.local.AppOnboardingDataStore
import com.nuvio.tv.data.local.AppOnboardingState
import com.nuvio.tv.data.local.AuthSessionNoticeDataStore
import com.nuvio.tv.data.local.ExperienceModeDataStore
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.StartupAuthNotice
import com.nuvio.tv.data.local.ThemeDataStore
import com.nuvio.tv.data.repository.MemberAccessRepository
import com.nuvio.tv.data.remote.supabase.AvatarRepository
import com.nuvio.tv.data.simkl.SimklRewatchConsentRepository
import com.nuvio.tv.domain.model.AppFont
import com.nuvio.tv.domain.model.AppTheme
import com.nuvio.tv.domain.model.CustomThemeColors
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.domain.model.CardDepthStyle
import com.nuvio.tv.domain.model.CosmeticEntitlement
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.domain.model.MemberAccess
import com.nuvio.tv.domain.model.ProfileBackgroundSelection
import com.nuvio.tv.domain.model.resolveProfileBackgroundSelection
import com.nuvio.tv.domain.model.SettingsUiStyle
import com.nuvio.tv.domain.model.SidebarGlass
import com.nuvio.tv.domain.model.resolveAppTheme
import com.nuvio.tv.domain.model.resolveCustomThemeColors
import com.nuvio.tv.domain.deeplink.AppDeepLink
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.ui.components.NuvioScrollDefaults
import com.nuvio.tv.ui.components.BrandWordmark
import com.nuvio.tv.ui.components.LocalCardDepthStyle
import com.nuvio.tv.ui.components.LocalLandscapePosterMode
import com.nuvio.tv.ui.components.LocalAlwaysBackdropWithLogo
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import com.nuvio.tv.ui.components.RewatchPromptOverlay
import com.nuvio.tv.ui.navigation.LocalNavViewModelStoreOwner
import com.nuvio.tv.ui.navigation.NuvioNavHost
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.navigation.rememberNavSessionViewModelStoreOwner
import com.nuvio.tv.ui.screens.party.PartyEffects
import com.nuvio.tv.ui.membership.LocalMemberAccess
import com.nuvio.tv.ui.screens.account.AuthQrSignInScreen
import com.nuvio.tv.ui.screens.addon.EssentialAddonSetupScreen
import com.nuvio.tv.ui.screens.home.HeroArtworkState
import com.nuvio.tv.ui.screens.setup.FirstTimeSetupScreen
import com.nuvio.tv.ui.screens.profile.ProfileSelectionScreen
import com.nuvio.tv.ui.theme.NuvioComponents
import com.nuvio.tv.ui.theme.NuvioLayout
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioRadii
import com.nuvio.tv.ui.theme.NuvioStrokes
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.ThemeColors
import com.nuvio.tv.ui.theme.accentBrush
import com.nuvio.tv.ui.theme.brandWordmarkResource
import com.nuvio.tv.ui.theme.rememberTvWindowMetrics
import com.nuvio.tv.ui.util.LocalFastHorizontalNavigationEnabled
import com.nuvio.tv.ui.util.LocalRecompositionHighlighterEnabled
import com.nuvio.tv.ui.util.rememberDrawerItemFocusRequesters
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import com.nuvio.tv.updater.UpdateViewModel
import com.nuvio.tv.updater.ui.UpdateBannerHost
import dagger.hilt.android.AndroidEntryPoint
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

val LocalSidebarExpanded = compositionLocalOf { false }
val LocalRootContentInset = compositionLocalOf { 0.dp }

/** Live TV fork pages' room for the older side menu (only while the menu is showing). */
val LocalForkPageInset = compositionLocalOf { 0.dp }

/** Opens Nuvio's side menu from a screen (used by Live TV's back button). */
val LocalOpenSidebar = compositionLocalOf<() -> Unit> { {} }
val LocalContentFocusRequester = compositionLocalOf { FocusRequester.Default }

data class SplashBackground(
    val profileColorHex: String? = null,
    val backgroundUrl: String? = null,
    val backgroundCacheKey: String? = null,
    val skipGradient: Boolean = false,
    val brandWordmarkRes: Int? = null
)
val LocalSplashBackground = compositionLocalOf { SplashBackground() }

private const val SIDEBAR_AUTO_COLLAPSE_DELAY_MS = 3_000L
private const val SIDEBAR_FOCUS_RECOVERY_ATTEMPTS = 15

data class DrawerItem(
    val route: String,
    val label: String,
    val iconRes: Int? = null,
    val icon: ImageVector? = null,
    // Live TV fork: the menu's Live TV entry (opens a list: Guide, On Demand and Recordings).
    /** Opens its own list (or, as that list's top row, goes back) instead of opening a page. */
    val isGroup: Boolean = false,
    /** The group's list is showing (this is its "‹ back" row). */
    val groupOpen: Boolean = false,
    /** A page in a group's list. */
    val isChild: Boolean = false,
    /** A small red dot (something is recording). */
    val badge: Boolean = false,
    /** The name shown in the small floating menu pill, when not [label]. */
    val pillLabel: String? = null,
    /** A thin line above this item (it starts a new part of the menu). */
    val sectionStart: Boolean = false,
    /** Kept at the bottom of the menu, below the rest (Settings). */
    val pinnedBottom: Boolean = false
)

/** Live TV fork: the menu entry that holds Guide, On Demand and Recordings. */
internal const val LIVE_TV_GROUP_ROUTE = "livetv_menu_group"

private data class MainUiPrefs(
    val theme: AppTheme = AppTheme.WHITE,
    val customThemeColors: CustomThemeColors = CustomThemeColors.Default,
    val memberAccess: MemberAccess = MemberAccess.None,
    val font: AppFont = AppFont.INTER,
    val amoledMode: Boolean = false,
    val amoledSurfacesMode: Boolean = false,
    val hasChosenLayout: Boolean? = null,
    val experienceMode: ExperienceMode? = null,
    val experienceModeLoaded: Boolean = false,
    val addonSetupSkipped: Boolean = false,
    val sidebarCollapsed: Boolean = false,
    val modernSidebarEnabled: Boolean = false,
    val modernSidebarGlass: SidebarGlass = SidebarGlass.NONE,
    val discoverLocation: DiscoverLocation? = null,
    val hideCalendar: Boolean = false,
    val smoothBringIntoViewEnabled: Boolean = true,
    val fastHorizontalNavigationEnabled: Boolean = false,
    val composeHighlighterEnabled: Boolean = false,
    val settingsUiStyle: SettingsUiStyle = SettingsUiStyle.CLASSIC,
    val cardDepthStyle: CardDepthStyle = CardDepthStyle(),
    val landscapePosterMode: Boolean = false,
    val alwaysBackdropWithLogo: Boolean = false
)

@AndroidEntryPoint
open class MainActivity : ComponentActivity(), com.nuvio.tv.remote.RemoteInputOwner {

    @Inject
    lateinit var remoteControlStore: com.nuvio.tv.remote.RemoteControlStore

    override val remoteInputRouter by lazy {
        com.nuvio.tv.remote.RemoteInputRouter(
            configuration = { remoteControlStore.state.value.configuration },
            // Replay bypasses our override, so an unchanged half of a custom gesture cannot loop.
            replay = { super.dispatchKeyEvent(it) }
        )
    }

    @Inject
    lateinit var themeDataStore: ThemeDataStore

    @Inject
    lateinit var liveTvPreferences: com.nuvio.tv.livetv.data.LiveTvPreferences

    @Inject
    lateinit var onDemandRepository: dagger.Lazy<com.nuvio.tv.livetv.ondemand.OnDemandRepository>

    @Inject
    lateinit var liveTvRecorder: dagger.Lazy<com.nuvio.tv.livetv.record.LiveTvRecorder>

    @Inject
    lateinit var liveTvRecordingScheduler: dagger.Lazy<com.nuvio.tv.livetv.record.LiveTvRecordingScheduler>

    @Inject
    lateinit var sportsRepository: dagger.Lazy<com.nuvio.tv.livetv.sports.SportsRepository>

    @Inject
    lateinit var calendarRepository: dagger.Lazy<com.nuvio.tv.livetv.calendar.CalendarRepository>

    // Live TV fork: set up with the app, so the Live TV player's settings and callbacks are in
    // place whatever screen starts a channel (Home, Sports, the Calendar…).
    @Inject
    lateinit var liveTvPlayerHooks: dagger.Lazy<com.nuvio.tv.livetv.player.LiveTvPlayerHooks>

    @Inject
    lateinit var layoutPreferenceDataStore: LayoutPreferenceDataStore

    @Inject
    lateinit var experienceModeDataStore: ExperienceModeDataStore

    @Inject
    lateinit var memberAccessRepository: MemberAccessRepository

    @Inject
    lateinit var libraryRepository: com.nuvio.tv.domain.repository.LibraryRepository

    @Inject
    lateinit var addonRepository: AddonRepository

    @Inject
    lateinit var trackingProgressRefreshCoordinator: TrackingProgressRefreshCoordinator

    @Inject
    lateinit var startupSyncService: dagger.Lazy<StartupSyncService>

    @Inject
    lateinit var profileSyncService: ProfileSyncService

    @Inject
    lateinit var profileManager: ProfileManager

    @Inject
    lateinit var authManager: AuthManager

    @Inject
    lateinit var deviceSessionRegistration: DeviceSessionRegistration

    @Inject
    lateinit var authSessionNoticeDataStore: AuthSessionNoticeDataStore

    @Inject
    lateinit var appOnboardingDataStore: AppOnboardingDataStore

    @Inject
    lateinit var avatarRepository: AvatarRepository

    @Inject
    lateinit var profileBackgroundRepository: com.nuvio.tv.data.remote.supabase.ProfileBackgroundRepository

    @Inject
    lateinit var trailerPlayerPool: com.nuvio.tv.core.player.TrailerPlayerPool

    @Inject
    lateinit var backgroundTrailerController: com.nuvio.tv.core.player.BackgroundTrailerController

    @Inject
    lateinit var externalPlaybackTracker: com.nuvio.tv.core.player.ExternalPlaybackTracker

    @Inject
    lateinit var deepLinkHandler: DeepLinkHandler

    @Inject
    lateinit var trackingAddonConsentController: TrackingAddonConsentController

    @Inject
    lateinit var partyRepository: PartyRepository

    /*
     * Held in the activity, not in the player screen: the rewatch question has to survive navigation,
     * the way mobile holds it in `MainAppContent.kt`. `SimklRewatchConsentRepository` is a `@Singleton`
     * and not a `@HiltViewModel`, so it is injected into the activity, not taken from `hiltViewModel`.
     */
    @Inject
    lateinit var rewatchConsentRepository: SimklRewatchConsentRepository

    private val pendingDeepLinkUrl = MutableStateFlow<String?>(null)
    private val pendingLaunchIntent = MutableStateFlow<Intent?>(null)

    private lateinit var jankStats: JankStats
    private var appContentReady by mutableStateOf(false)

    /** Activity-level launcher for external video players. Survives all navigation changes. */
    private val externalPlayerLauncher = registerForActivityResult(
        com.nuvio.tv.core.player.ExternalPlayerResultContract()
    ) { result ->
        Log.d("MainActivity", "External player ActivityResult: $result")
        externalPlaybackTracker.onActivityResult(result)
    }

    /** True until the first onResume after onCreate completes. */
    private var isFirstResumeAfterCreate = false
    private var launchAnimation: LaunchAnimationState? = null

    @OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
    override fun attachBaseContext(newBase: Context) {
        val tag = LocaleCache.localeTag.takeIf { it != LocaleCache.UNSET }

        if (!tag.isNullOrEmpty()) {
            val locale = Locale.forLanguageTag(tag)
            Locale.setDefault(locale)
            val config = Configuration(newBase.resources.configuration)
            config.setLocale(locale)
            super.attachBaseContext(newBase.createConfigurationContext(config))
        } else {
            // Cache not ready yet (very early cold start) — use system locale
            // The IO coroutine in Application.onCreate will finish before any activity
            // is usually created, but if not, we just use system locale until next launch
            super.attachBaseContext(newBase)
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        val (animationRes, iconRes) = theme.obtainStyledAttributes(
            intArrayOf(R.attr.launchAnimation, SplashR.attr.windowSplashScreenAnimatedIcon)
        ).use {
            it.getResourceId(0, 0) to it.getResourceId(1, R.drawable.ic_splash_logo)
        }
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        com.nuvio.tv.ui.components.EchoBannerPrefs.prefetchHomeBanner(this)
        isFirstResumeAfterCreate = true
        window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))

        // Wire the Activity-level launcher to the tracker
        externalPlaybackTracker.activityLauncher = externalPlayerLauncher

        PluginRuntimeHooks.onActivityCreate(this)

        // Extract extras set by the Continue Watching launcher channel preview programs.
        val isFreshLaunch = isFreshLaunchIntent(
            hasSavedInstanceState = savedInstanceState != null,
            intentFlags = intent?.flags ?: 0
        )
        val launchContentId = intent?.getStringExtra("contentId")?.takeIf { isFreshLaunch }
        if (isFreshLaunch && launchContentId == null && animationRes != 0 &&
            intent?.action != Intent.ACTION_VIEW && intent?.data == null
        ) {
            launchAnimation = LaunchAnimationState(animationRes, iconRes)
            splashScreen.setOnExitAnimationListener { it.remove() }
        }
        val launchContentType = intent?.getStringExtra("contentType")
        val launchMode = intent?.getStringExtra("launchMode")
        val launchVideoId = intent?.getStringExtra("videoId")
        val launchName = intent?.getStringExtra("name")
        val launchPoster = intent?.getStringExtra("poster")
        val launchBackdrop = intent?.getStringExtra("backdrop")
        val launchLogo = intent?.getStringExtra("logo")
        val launchSeason = intent?.getIntExtra("season", -1)?.takeIf { it >= 0 }
        val launchEpisode = intent?.getIntExtra("episode", -1)?.takeIf { it >= 0 }
        val launchEpisodeTitle = intent?.getStringExtra("episodeTitle")
        captureDeepLinkIntent(intent)

        setContent {
            if (!appContentReady) {
                // This first frame uses bundled assets and does not compose the navigation tree.
                // On a cold open it matches the launch animation's first look (its icon on the
                // splash colour), so the animation then starts without a different screen between.
                val firstIntro = launchAnimation
                if (firstIntro != null) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(colorResource(R.color.splash_background)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(firstIntro.icon),
                            contentDescription = null,
                            modifier = Modifier.size(220.dp)
                        )
                    }
                } else {
                    StartupSplashScreen(profileColorHex = null, profileBackgroundUrl = null, skipGradient = true)
                }
                return@setContent
            }
            var hasSelectedProfileThisSession by rememberSaveable { mutableStateOf(false) }
            var startupSession by remember { mutableIntStateOf(0) }
            // Triggered immediately on profile click (before system confirms selection).
            var splashTriggered by remember { mutableStateOf(false) }
            // Overrides splash background with the currently focused profile
            // so the splash matches the profile selection background.
            var focusedSplashColor by remember { mutableStateOf<String?>(null) }
            var focusedSplashBgUrl by remember { mutableStateOf<String?>(null) }
            var focusedSplashCacheKey by remember { mutableStateOf<String?>(null) }
            var focusedSplashTheme by remember { mutableStateOf<AppTheme?>(null) }
            var onboardingCompletedThisSession by remember { mutableStateOf(false) }
            var onboardingProfileSyncInProgress by remember { mutableStateOf(false) }
            val onboardingFlow = remember(appOnboardingDataStore) {
                appOnboardingDataStore.state.map<AppOnboardingState, AppOnboardingState?> { it }
            }
            val onboarding by onboardingFlow.collectAsState(initial = null)
            val hasSeenAuthQrOnFirstLaunch = onboarding?.hasSeenAuthQr
            val authState by authManager.authState.collectAsState()
            val context = LocalContext.current

            LaunchedEffect(authSessionNoticeDataStore, context) {
                authSessionNoticeDataStore.pendingNotice.collect { notice ->
                    if (notice == StartupAuthNotice.NUVIO) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.auth_notice_nuvio_logged_out),
                            Toast.LENGTH_LONG
                        ).show()
                        authSessionNoticeDataStore.consumeNotice(notice)
                    }
                }
            }

            val activeProfileId by profileManager.activeProfileId.collectAsState()
            val startupSplashEnabled by profileManager.startupSplashEnabled.collectAsState()
            // Play the official Nuvio launch intro even if TV developer options set animator scale to 0.0.
            val intro = launchAnimation?.takeIf { startupSplashEnabled }
            LaunchedEffect(intro) {
                if (intro == null) launchAnimation?.playing = false
            }
            val startupLoadingState = remember(activeProfileId, startupSession) { StartupLoadingState() }
            var postStartupReady by remember { mutableStateOf(false) }
            LaunchedEffect(startupLoadingState.complete) {
                if (startupLoadingState.complete) {
                    postStartupReady = true
                }
            }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(3_000L)
                postStartupReady = true
            }

            if (postStartupReady) {
                PartyEffects(partyRepository)
            }

            LaunchedEffect(hasSeenAuthQrOnFirstLaunch, authState) {
                if (hasSeenAuthQrOnFirstLaunch == false && authState is AuthState.FullAccount) {
                    appOnboardingDataStore.setHasSeenAuthQrOnFirstLaunch(true)
                    onboardingCompletedThisSession = true
                }
            }

            val profiles by profileManager.profiles.collectAsState()
            val hasEverSelectedProfile by profileManager.hasEverSelectedProfile.collectAsState()
            val rememberLastProfileEnabled by profileManager.rememberLastProfileEnabled.collectAsState()
            val activeProfile = remember(activeProfileId, profiles) {
                profiles.firstOrNull { it.id == activeProfileId }
            }
            var profilePinStates by remember { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }

            LaunchedEffect(authState, profiles) {
                if (authState is AuthState.FullAccount) {
                    profileSyncService.pullProfileLockStates()
                        .onSuccess { profilePinStates = it }
                        .onFailure { profilePinStates = emptyMap() }
                } else {
                    profilePinStates = emptyMap()
                }
            }

            val activeProfileHasPin = remember(activeProfileId, profilePinStates) {
                profilePinStates[activeProfileId] == true
            }

            var profileSwitchedManually by remember { mutableStateOf(false) }
            val shouldAutoSelectProfile = rememberLastProfileEnabled &&
                hasEverSelectedProfile && !activeProfileHasPin &&
                !hasSelectedProfileThisSession && !profileSwitchedManually
            if (shouldAutoSelectProfile && !splashTriggered) {
                splashTriggered = true
                hasSelectedProfileThisSession = true
            }
            LaunchedEffect(shouldAutoSelectProfile) {
                if (shouldAutoSelectProfile) {
                    if (authManager.authState.value is AuthState.FullAccount) {
                        startupSyncService.get().requestSyncNow()
                    }
                    // Preload profile background catalog so the splash can show it
                    activeProfile?.profileBackgroundId?.let {
                        profileBackgroundRepository.loadSelectedAndPreload(it)
                    }
                }
            }

            var avatarCatalog by remember { mutableStateOf(emptyList<com.nuvio.tv.data.remote.supabase.AvatarCatalogItem>()) }
            val avatarMemberAccess by memberAccessRepository.access.collectAsState()
            val hasProfileAvatarAccess = avatarMemberAccess.entitlements
                .includes(CosmeticEntitlement.PROFILE_AVATARS)

            LaunchedEffect(postStartupReady, hasProfileAvatarAccess) {
                if (!postStartupReady) return@LaunchedEffect
                avatarCatalog = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        avatarRepository.getAvatarCatalog(hasProfileAvatarAccess)
                    }.getOrDefault(emptyList())
                }
            }

            val activeProfileAvatarImageUrl = remember(activeProfile, avatarCatalog) {
                activeProfile?.avatarUrl?.takeIf { it.isNotBlank() }
                    ?: activeProfile?.avatarId?.let { avatarRepository.getAvatarImageUrl(it, avatarCatalog) }
            }

            val mainUiPrefsFlow = remember(
                activeProfileId,
                startupSession,
                themeDataStore,
                layoutPreferenceDataStore,
                experienceModeDataStore,
                memberAccessRepository
            ) {
                val activeThemeFlow = combine(
                    themeDataStore.themeSelection,
                    memberAccessRepository.access
                ) { selection, memberAccess ->
                    selection.copy(
                        theme = resolveAppTheme(selection.theme, memberAccess.entitlements),
                        customColors = resolveCustomThemeColors(selection.customColors, memberAccess.tier)
                    ) to memberAccess
                }
                // Group flows into two batches to reduce intermediate flow allocations.
                // Each batch uses a single combine() instead of chaining .combine() calls,
                // which avoids N intermediate flow objects and redundant emissions on startup.
                val themeAndExperienceFlow = combine(
                    activeThemeFlow,
                    themeDataStore.selectedFont,
                    themeDataStore.amoledMode,
                    themeDataStore.amoledSurfacesMode,
                    experienceModeDataStore.mode,
                ) { themeAndAccess, font, amoledMode, amoledSurfacesMode, experienceMode ->
                    MainUiPrefs(
                        theme = themeAndAccess.first.theme ?: AppTheme.WHITE,
                        customThemeColors = themeAndAccess.first.customColors,
                        memberAccess = themeAndAccess.second,
                        font = font,
                        amoledMode = amoledMode,
                        amoledSurfacesMode = amoledSurfacesMode,
                        experienceMode = experienceMode,
                        experienceModeLoaded = true,
                    )
                }
                val layoutAndFeaturesFlow = combine(
                    layoutPreferenceDataStore.hasChosenLayout,
                    layoutPreferenceDataStore.sidebarCollapsedByDefault,
                    layoutPreferenceDataStore.modernSidebarEnabled,
                    layoutPreferenceDataStore.modernSidebarGlass,
                    combine(
                        layoutPreferenceDataStore.discoverLocation,
                        layoutPreferenceDataStore.hideCalendar,
                        ::Pair
                    ),
                ) { hasChosenLayout, sidebarCollapsed, modernSidebarEnabled, modernSidebarGlass, (discoverLocation, hideCalendar) ->
                    MainUiPrefs(
                        hasChosenLayout = hasChosenLayout,
                        sidebarCollapsed = sidebarCollapsed,
                        modernSidebarEnabled = modernSidebarEnabled,
                        modernSidebarGlass = modernSidebarGlass,
                        discoverLocation = discoverLocation,
                        hideCalendar = hideCalendar,
                    )
                }
                val extraFeaturesFlow = combine(
                    experienceModeDataStore.addonSetupSkipped,
                    layoutPreferenceDataStore.smoothBringIntoViewEnabled,
                    layoutPreferenceDataStore.fastHorizontalNavigationEnabled,
                    layoutPreferenceDataStore.composeHighlighterEnabled,
                    themeDataStore.settingsUiStyle,
                ) { addonSetupSkipped, smoothBringIntoView, fastHorizontalNav, composeHighlighter, settingsUiStyle ->
                    MainUiPrefs(
                        addonSetupSkipped = addonSetupSkipped,
                        smoothBringIntoViewEnabled = smoothBringIntoView,
                        fastHorizontalNavigationEnabled = fastHorizontalNav,
                        composeHighlighterEnabled = composeHighlighter,
                        settingsUiStyle = settingsUiStyle,
                    )
                }
                val landscapePrefsFlow = combine(
                    layoutPreferenceDataStore.modernLandscapePostersEnabled,
                    layoutPreferenceDataStore.alwaysShowLandscapeClearlogo
                ) { landscape, backdropWithLogo -> landscape to backdropWithLogo }

                combine(
                    themeAndExperienceFlow,
                    layoutAndFeaturesFlow,
                    extraFeaturesFlow,
                    layoutPreferenceDataStore.cardDepthStyle,
                    landscapePrefsFlow
                ) { themePrefs, layoutPrefs, extraPrefs, cardDepthStyle, (landscapePosterMode, alwaysBackdropWithLogo) ->
                    themePrefs.copy(
                        hasChosenLayout = layoutPrefs.hasChosenLayout,
                        sidebarCollapsed = layoutPrefs.sidebarCollapsed,
                        modernSidebarEnabled = layoutPrefs.modernSidebarEnabled,
                        modernSidebarGlass = layoutPrefs.modernSidebarGlass,
                        discoverLocation = layoutPrefs.discoverLocation,
                        hideCalendar = layoutPrefs.hideCalendar,
                        addonSetupSkipped = extraPrefs.addonSetupSkipped,
                        smoothBringIntoViewEnabled = extraPrefs.smoothBringIntoViewEnabled,
                        fastHorizontalNavigationEnabled = extraPrefs.fastHorizontalNavigationEnabled,
                        composeHighlighterEnabled = extraPrefs.composeHighlighterEnabled,
                        settingsUiStyle = extraPrefs.settingsUiStyle,
                        cardDepthStyle = cardDepthStyle,
                        landscapePosterMode = landscapePosterMode,
                        alwaysBackdropWithLogo = alwaysBackdropWithLogo
                    )
                }
            }
            val mainUiPrefs by key(activeProfileId, startupSession) {
                mainUiPrefsFlow.collectAsState(initial = MainUiPrefs(hasChosenLayout = null))
            }
            val installedAddons by key(activeProfileId, startupSession) {
                remember(addonRepository) {
                    addonRepository.getInstalledAddons()
                }.collectAsState(initial = null)
            }
            val discoverLocation = mainUiPrefs.discoverLocation
            val hideCalendar = mainUiPrefs.hideCalendar

            NuvioTheme(
                appTheme = mainUiPrefs.theme,
                customThemeColors = mainUiPrefs.customThemeColors,
                appFont = mainUiPrefs.font,
                amoledMode = mainUiPrefs.amoledMode,
                amoledSurfacesMode = mainUiPrefs.amoledSurfacesMode,
                settingsUiStyle = mainUiPrefs.settingsUiStyle
            ) {
                val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
                val bringIntoViewSpec = if (mainUiPrefs.smoothBringIntoViewEnabled) {
                    NuvioScrollDefaults.smoothScrollSpec
                } else {
                    defaultBringIntoViewSpec
                }
                val tvWindow = rememberTvWindowMetrics()
                val highlighterEnabled = BuildConfig.IS_DEBUG_BUILD && mainUiPrefs.composeHighlighterEnabled
                com.nuvio.tv.ui.util.RecompositionHighlighterFlag.enabled = highlighterEnabled
                val profileBgSelection = resolveProfileBackgroundSelection(
                    profile = activeProfile,
                    entitlements = mainUiPrefs.memberAccess.entitlements
                )
                val profileBgCatalog by profileBackgroundRepository.catalog.collectAsState()
                // Cache splash background in SharedPreferences so the splash
                // can show the correct background on cold start when
                // "remember last profile" skips the profile selection screen.
                val splashPrefs = remember {
                    context.getSharedPreferences("startup_splash", android.content.Context.MODE_PRIVATE)
                }
                val splashPreferencesReady = mainUiPrefs.hasChosenLayout != null && mainUiPrefs.experienceModeLoaded
                val splashBackground = remember(
                    profileBgSelection, profileBgCatalog, activeProfile, activeProfileId,
                    focusedSplashColor, focusedSplashBgUrl, focusedSplashCacheKey,
                    focusedSplashTheme, splashPreferencesReady, mainUiPrefs.theme
                ) {
                    val bgUrl = when (profileBgSelection) {
                        is ProfileBackgroundSelection.Custom -> profileBgSelection.url
                        is ProfileBackgroundSelection.Catalog -> {
                            profileBgCatalog.firstOrNull { it.id == profileBgSelection.id }
                                ?.imageFile?.toURI()?.toString()
                        }
                        else -> null
                    }
                    val colorHex = activeProfile?.avatarColorHex
                    // Only overwrite bg_url when we have a real value or when
                    // we know the profile has no background at all.
                    if (splashPreferencesReady && colorHex != null) {
                        splashPrefs.edit().putString("color_$activeProfileId", colorHex).apply()
                    }
                    if (splashPreferencesReady && bgUrl != null) {
                        splashPrefs.edit()
                            .putString("bg_url_$activeProfileId", bgUrl)
                            .apply()
                    } else if (splashPreferencesReady && profileBgSelection == null && activeProfile != null) {
                        splashPrefs.edit()
                            .remove("bg_url_$activeProfileId")
                            .apply()
                    }
                    val activeTheme = mainUiPrefs.theme
                    if (splashPreferencesReady && activeTheme != AppTheme.WHITE) {
                        splashPrefs.edit().putString("theme_$activeProfileId", activeTheme.name).apply()
                    } else if (splashPreferencesReady) {
                        splashPrefs.edit().remove("theme_$activeProfileId").apply()
                    }
                    // Fall back to cached values only on cold start (no focused override)
                    val hasFocusedOverride = focusedSplashColor != null
                    val fallbackColor = if (colorHex == null && !hasFocusedOverride) splashPrefs.getString("color_$activeProfileId", null) else null
                    val fallbackBg = if (
                        bgUrl == null && !hasFocusedOverride && (!splashPreferencesReady || profileBgSelection != null)
                    ) splashPrefs.getString("bg_url_$activeProfileId", null) else null
                    val resolvedBgUrl = if (hasFocusedOverride) focusedSplashBgUrl else (bgUrl ?: fallbackBg)
                    val skipGradient = !hasFocusedOverride && resolvedBgUrl == null &&
                        profileBgSelection is ProfileBackgroundSelection.Catalog
                    // Resolve branded logo: focused theme (profile screen) > active theme > cached theme > default
                    val resolvedTheme = focusedSplashTheme
                        ?: activeTheme.takeIf { splashPreferencesReady }
                        ?: splashPrefs.getString("theme_$activeProfileId", null)
                            ?.let { name -> AppTheme.entries.firstOrNull { it.name == name } }
                        ?: AppTheme.WHITE
                    SplashBackground(
                        profileColorHex = if (hasFocusedOverride) focusedSplashColor else (colorHex ?: fallbackColor),
                        backgroundUrl = resolvedBgUrl,
                        backgroundCacheKey = if (hasFocusedOverride) focusedSplashCacheKey else when (profileBgSelection) {
                            is ProfileBackgroundSelection.Catalog -> profileBgCatalog
                                .firstOrNull { it.id == profileBgSelection.id }
                                ?.let { "profile-background-${it.id}-v${it.assetVersion}" }
                            is ProfileBackgroundSelection.Custom -> "custom-profile-background-${profileBgSelection.url}"
                            null -> null
                        },
                        skipGradient = skipGradient,
                        brandWordmarkRes = resolvedTheme.brandWordmarkResource
                    )
                }
                @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
                val libraryMembershipLookup = remember {
                    val noLibraryMembership = com.nuvio.tv.core.tracking.LibraryMembershipLookup { _, _ -> false }
                    layoutPreferenceDataStore.showLibraryBadge
                        .distinctUntilChanged()
                        .flatMapLatest { showLibraryBadge ->
                            if (showLibraryBadge) libraryRepository.membershipLookup else flowOf(noLibraryMembership)
                        }
                }.collectAsState(initial = com.nuvio.tv.core.tracking.LibraryMembershipLookup { _, _ -> false })
                CompositionLocalProvider(
                    com.nuvio.tv.ui.components.LocalLibraryMembershipLookup provides libraryMembershipLookup,
                    LocalDensity provides tvWindow.density,
                    LocalConfiguration provides tvWindow.configuration,
                    LocalBringIntoViewSpec provides bringIntoViewSpec,
                    LocalFastHorizontalNavigationEnabled provides mainUiPrefs.fastHorizontalNavigationEnabled,
                    LocalRecompositionHighlighterEnabled provides highlighterEnabled,
                    LocalCardDepthStyle provides mainUiPrefs.cardDepthStyle,
                    LocalLandscapePosterMode provides mainUiPrefs.landscapePosterMode,
                    LocalAlwaysBackdropWithLogo provides mainUiPrefs.alwaysBackdropWithLogo,
                    LocalMemberAccess provides mainUiPrefs.memberAccess,
                    LocalAmbientIdleController provides ambientIdleController,
                    com.nuvio.tv.core.player.LocalTrailerPlayerPool provides trailerPlayerPool,
                    com.nuvio.tv.core.player.LocalBackgroundTrailerController provides backgroundTrailerController,
                    LocalSplashBackground provides splashBackground,
                    LocalStartupLoadingState provides startupLoadingState,
                    LocalStartupSplashEnabled provides startupSplashEnabled
                ) {
                val transparentPlayerBackdrop = PlayerWindowBackdrop.isTransparentRequested
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RectangleShape,
                    colors = SurfaceDefaults.colors(
                        containerColor = if (transparentPlayerBackdrop) {
                            Color.Transparent
                        } else {
                            NuvioTheme.colors.Background
                        },
                        contentColor = contentColorFor(NuvioTheme.colors.Background)
                    )
                ) {
                    // Wrap everything in a Box. This prevents any black flash between
                    // profile selection and the home content
                    Box(modifier = Modifier.fillMaxSize().onPreviewKeyEvent {
                        intro?.playing == true && !startupLoadingState.guideReady && it.key != Key.Back
                    }) {

                    var startupDestination = StartupDestination.Loading
                    val surfaceContentReady = hasSeenAuthQrOnFirstLaunch != null &&
                        authState !is AuthState.Loading

                    if (!surfaceContentReady) {
                        // Still loading auth state; nothing to show yet.
                    } else if (
                        hasSeenAuthQrOnFirstLaunch == false &&
                        authState !is AuthState.FullAccount &&
                        !onboardingCompletedThisSession
                    ) {
                        startupDestination = StartupDestination.Setup
                        AuthQrSignInScreen(
                            onBackPress = { finish() },
                            onContinue = {
                                lifecycleScope.launch {
                                    val shouldRunRemoteOnboardingSync =
                                        authManager.authState.value is AuthState.FullAccount

                                    if (shouldRunRemoteOnboardingSync) {
                                        if (onboardingProfileSyncInProgress) return@launch
                                        onboardingProfileSyncInProgress = true
                                        val maxAttempts = 3
                                        var synced = false
                                        for (attempt in 0 until maxAttempts) {
                                            val result = profileSyncService.pullFromRemote()
                                            if (result.isSuccess) {
                                                synced = true
                                                break
                                            }
                                            if (attempt < maxAttempts - 1) {
                                                delay(1_000)
                                            }
                                        }
                                        if (!synced) {
                                            android.util.Log.w(
                                                "MainActivity",
                                                "Onboarding profile sync failed after retries; continuing"
                                            )
                                        }
                                    }
                                    appOnboardingDataStore.setHasSeenAuthQrOnFirstLaunch(true)
                                    onboardingCompletedThisSession = true
                                    onboardingProfileSyncInProgress = false
                                }
                                if (authManager.authState.value is AuthState.FullAccount) {
                                    startupSyncService.get().requestSyncNow()
                                }
                            }
                        )
                    } else {

                    val shouldShowProfileSelection =
                        !hasSelectedProfileThisSession && (profiles.size > 1 || activeProfileHasPin)

                    if (shouldShowProfileSelection) {
                        startupDestination = if (splashTriggered) StartupDestination.Loading else StartupDestination.ProfileSelection
                        ProfileSelectionScreen(
                            onProfileClicked = {
                                splashTriggered = true
                            },
                            onProfileSelectionFailed = {
                                splashTriggered = false
                            },
                            onProfileFocusChanged = { colorHex, bgUrl, cacheKey ->
                                if (!splashTriggered) {
                                    focusedSplashColor = colorHex
                                    focusedSplashBgUrl = bgUrl
                                    focusedSplashCacheKey = cacheKey
                                }
                            },
                            onProfileThemeFocused = { theme ->
                                if (!splashTriggered) {
                                    focusedSplashTheme = theme
                                }
                            },
                            onProfileSelected = {
                                hasSelectedProfileThisSession = true
                                if (authManager.authState.value is AuthState.FullAccount) {
                                    startupSyncService.get().requestSyncNow()
                                }
                            }
                        )
                    } else {

                    val layoutChosen = mainUiPrefs.hasChosenLayout
                    val prefsLoading = layoutChosen == null || !mainUiPrefs.experienceModeLoaded || installedAddons == null
                    if (!prefsLoading) {
                    val effectiveExperienceMode = mainUiPrefs.experienceMode
                        ?: if (layoutChosen) ExperienceMode.ADVANCED else null
                    val needsExperienceSelection = effectiveExperienceMode == null
                    val needsEssentialAddonSetup =
                        effectiveExperienceMode == ExperienceMode.ESSENTIAL &&
                            installedAddons.orEmpty().isEmpty() &&
                            !mainUiPrefs.addonSetupSkipped
                    val pendingDeepLink by pendingDeepLinkUrl.collectAsState()

                    LaunchedEffect(pendingDeepLink) {
                        val url = pendingDeepLink ?: return@LaunchedEffect
                        val deepLink = DeepLinkParser.parse(url)
                        if (deepLink is AppDeepLink.AddonInstall && (needsEssentialAddonSetup || !layoutChosen)) {
                            Toast.makeText(context, context.getString(R.string.addon_installing), Toast.LENGTH_SHORT).show()
                            val installResult = deepLinkHandler.installAddon(deepLink.manifestUrl)
                            if (pendingDeepLinkUrl.value == url) {
                                pendingDeepLinkUrl.value = null
                            }
                            if (installResult !is DeepLinkInstallResult.ConsentRequired) {
                                Toast.makeText(context, installResult.message, Toast.LENGTH_LONG).show()
                            }
                        }
                    }

                    val pendingTrackingInstall by trackingAddonConsentController.pending.collectAsState()
                    pendingTrackingInstall?.let { pending ->
                        TrackingAddonConsentDialog(
                            addonName = pending.addon.displayName.ifBlank { pending.addon.baseUrl },
                            onInstall = {
                                lifecycleScope.launch {
                                    val installed = trackingAddonConsentController.install() ?: return@launch
                                    Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.addon_install_success,
                                            installed.displayName.ifBlank { installed.baseUrl }
                                        ),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            onDismiss = trackingAddonConsentController::dismiss
                        )
                    }

                    if (onboarding?.needsPlaylistSetup == true) {
                        // Live TV fork: first-time setup, before the choices below, so a playlist's
                        // channels load while those are made.
                        startupDestination = StartupDestination.Setup
                        FirstTimeSetupScreen(
                            onDone = { chosen ->
                                lifecycleScope.launch {
                                    // Add-ons were offered there, so they aren't asked about again.
                                    if (chosen) experienceModeDataStore.setAddonSetupSkipped(true)
                                    appOnboardingDataStore.setPlaylistSetupDone()
                                }
                            }
                        )
                    } else if (needsEssentialAddonSetup) {
                        startupDestination = StartupDestination.Setup
                        EssentialAddonSetupScreen(
                            onSkip = {
                                lifecycleScope.launch {
                                    experienceModeDataStore.setAddonSetupSkipped(true)
                                }
                            }
                        )
                    } else {
                    val sidebarCollapsed = mainUiPrefs.sidebarCollapsed
                    val modernSidebarEnabled = mainUiPrefs.modernSidebarEnabled
                    val modernSidebarGlass = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        mainUiPrefs.modernSidebarGlass
                    } else {
                        SidebarGlass.NONE
                    }
                    val hideBuiltInHeadersForFloatingPill = modernSidebarEnabled && !sidebarCollapsed

                    // Live TV fork: "Open the App On": that page is the first screen, in place of
                    // Home (read once, so the first screen never changes underneath).
                    val openOnRoute = remember {
                        com.nuvio.tv.livetv.startup.StartPage.cachedRoute(this@MainActivity, profileManager.activeProfileId.value)
                    }
                    val startDestination = when {
                        needsExperienceSelection -> Screen.ExperienceModeSelection.route
                        layoutChosen -> openOnRoute ?: Screen.Home.route
                        else -> Screen.LayoutSelection.route
                    }
                    val navController = rememberNavController()
                    val navViewModelStoreOwner = rememberNavSessionViewModelStoreOwner(navController)
                    var optimisticRoute by remember { mutableStateOf<String?>(null) }
                    val navBackStackEntry by navController.currentBackStackEntryAsState()
                    val actualRoute = navBackStackEntry?.destination?.route
                    val currentRoute = optimisticRoute ?: actualRoute
                    startupDestination = startupDestinationForRoute(actualRoute ?: startDestination)

                    LaunchedEffect(actualRoute) {
                        optimisticRoute = null
                        ambientIdleController.onInteraction()
                    }

                    // The player and home are routes inside this activity, so leaving the
                    // player or returning home never reaches onResume. Ask for the same
                    // throttled watch state pull a foreground return gets.
                    LaunchedEffect(navController) {
                        var previousRoute: String? = null
                        navController.currentBackStackEntryFlow.collect { entry ->
                            val route = entry.destination.route
                            if (route == previousRoute) return@collect
                            val leftPlayer = previousRoute == Screen.Player.route
                            val returnedHome = previousRoute != null && route == Screen.Home.route
                            if (leftPlayer || returnedHome) {
                                startupSyncService.get().requestNavigationSync()
                            }
                            previousRoute = route
                        }
                    }

                    // Auto-play next episode for EXTERNAL players: the tracker resolves the
                    // next episode and we navigate into the same Screen.Stream auto-play route
                    // the internal onPlaybackEnded path uses. Collected from the root composable
                    // so it survives StreamScreen's self-pop and a process kill (metadata is
                    // recovered from disk and the event replayed).
                    LaunchedEffect(navController) {
                        externalPlaybackTracker.autoPlayNext.collect { next ->
                            if (!externalPlaybackTracker.claimAutoPlayNextNavigation(next)) {
                                return@collect
                            }
                            Log.d(
                                "MainActivity",
                                "autoPlayNext received: S${next.nextSeason}E${next.nextEpisode} " +
                                    "videoId=${next.nextVideoId}; navigating to Stream"
                            )
                            navController.navigate(
                                Screen.Stream.createRoute(
                                    videoId = next.nextVideoId,
                                    contentType = next.contentType,
                                    title = next.contentName,
                                    poster = next.poster,
                                    backdrop = next.backdrop,
                                    logo = next.logo,
                                    season = next.nextSeason,
                                    episode = next.nextEpisode,
                                    year = next.year,
                                    contentId = next.contentId,
                                    contentName = next.contentName,
                                    returnToDetailOnBack = next.contentType.equals("series", ignoreCase = true),
                                    profileId = next.profileId
                                )
                            ) {
                                // Replace any lingering Stream screen (e.g. the previous
                                // episode's, restored from the backstack after a process restart).
                                popUpTo(Screen.Stream.route) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }

                    // Navigate to content when launched from the Continue Watching channel row.
                    LaunchedEffect(navController) {
                        if (launchContentId != null && launchContentType != null && layoutChosen) {
                            if (launchMode == "stream" && launchVideoId != null && launchName != null) {
                                navController.navigate(
                                    Screen.Stream.createRoute(
                                        videoId = launchVideoId,
                                        contentType = launchContentType,
                                        title = launchName,
                                        poster = launchPoster,
                                        backdrop = launchBackdrop,
                                        logo = launchLogo,
                                        season = launchSeason,
                                        episode = launchEpisode,
                                        episodeName = launchEpisodeTitle,
                                        contentId = launchContentId,
                                        contentName = launchName,
                                        returnToDetailOnBack = launchContentType.equals("series", ignoreCase = true),
                                        returnToHomeOnBack = true
                                    )
                                )
                            } else {
                                navController.navigate(
                                    Screen.Detail.createRoute(
                                        itemId = launchContentId,
                                        itemType = launchContentType
                                    )
                                )
                            }
                        }
                    }

                    val pendingLaunch by pendingLaunchIntent.collectAsState()
                    LaunchedEffect(navController, layoutChosen, pendingLaunch) {
                        val intent = pendingLaunch ?: return@LaunchedEffect
                        if (!layoutChosen) return@LaunchedEffect
                        pendingLaunchIntent.value = null
                        val contentId = intent.getStringExtra("contentId") ?: return@LaunchedEffect
                        val contentType = intent.getStringExtra("contentType") ?: return@LaunchedEffect
                        val videoId = intent.getStringExtra("videoId")
                        val name = intent.getStringExtra("name")
                        if (videoId != null && name != null) {
                            navController.navigate(
                                Screen.Stream.createRoute(
                                    videoId = videoId,
                                    contentType = contentType,
                                    title = name,
                                    poster = intent.getStringExtra("poster"),
                                    backdrop = intent.getStringExtra("backdrop"),
                                    logo = intent.getStringExtra("logo"),
                                    season = intent.getIntExtra("season", -1).takeIf { it >= 0 },
                                    episode = intent.getIntExtra("episode", -1).takeIf { it >= 0 },
                                    episodeName = intent.getStringExtra("episodeTitle"),
                                    contentId = contentId,
                                    contentName = name,
                                    returnToDetailOnBack = contentType.equals("series", ignoreCase = true),
                                    returnToHomeOnBack = true
                                )
                            )
                        } else {
                            navController.navigate(
                                Screen.Detail.createRoute(
                                    itemId = contentId,
                                    itemType = contentType
                                )
                            )
                        }
                    }

                    val openedVpnFile by com.nuvio.tv.ui.screens.settings.VpnOpenedFile.pending.collectAsState()
                    LaunchedEffect(navController, layoutChosen, openedVpnFile) {
                        if (openedVpnFile == null || !layoutChosen) return@LaunchedEffect
                        navController.navigate(Screen.Settings.route) { launchSingleTop = true }
                    }

                    LaunchedEffect(navController, layoutChosen, pendingDeepLink) {
                        val url = pendingDeepLink ?: return@LaunchedEffect
                        if (!layoutChosen) return@LaunchedEffect
                        // Live TV fork: a launcher row's channel or game.
                        if (url.startsWith("nuvio://livetv")) {
                            // Cleared only once it's open: clearing it restarts this effect, which would
                            // cancel open() while it waits for channels or games.
                            runCatching { com.nuvio.tv.livetv.home.LiveTvLauncherRows.open(context, navController, url) }
                            pendingDeepLinkUrl.compareAndSet(url, null)
                            return@LaunchedEffect
                        }
                        when (val deepLink = DeepLinkParser.parse(url)) {
                            is AppDeepLink.Meta -> {
                                pendingDeepLinkUrl.value = null
                                navController.navigate(
                                    Screen.Detail.createRoute(
                                        itemId = deepLink.id,
                                        itemType = deepLink.type
                                    )
                                ) {
                                    launchSingleTop = true
                                }
                            }
                            is AppDeepLink.Party -> {
                                pendingDeepLinkUrl.value = null
                                navController.navigate(Screen.WatchParty.createRoute(deepLink.code)) {
                                    launchSingleTop = true
                                }
                            }
                            is AppDeepLink.AddonInstall -> {
                                navController.navigate(Screen.AddonManager.route) {
                                    launchSingleTop = true
                                }
                                Toast.makeText(context, context.getString(R.string.addon_installing), Toast.LENGTH_SHORT).show()
                                val installResult = deepLinkHandler.installAddon(deepLink.manifestUrl)
                                if (pendingDeepLinkUrl.value == url) {
                                    pendingDeepLinkUrl.value = null
                                }
                                if (installResult !is DeepLinkInstallResult.ConsentRequired) {
                                    Toast.makeText(context, installResult.message, Toast.LENGTH_LONG).show()
                                }
                            }
                            null -> {
                                pendingDeepLinkUrl.value = null
                            }
                        }
                    }

                    val view = LocalView.current
                    LaunchedEffect(currentRoute) {
                        val holder = PerformanceMetricsState.getHolderForHierarchy(view)
                        if (currentRoute != null) {
                            holder.state?.putState("Screen", currentRoute)
                        }
                    }

                    LaunchedEffect(discoverLocation, currentRoute) {
                        if (discoverLocation == null) return@LaunchedEffect
                        val onDiscoverRoute = currentRoute == Screen.Discover.route ||
                            currentRoute?.startsWith("${Screen.Discover.route}/") == true
                        if (discoverLocation == DiscoverLocation.OFF && onDiscoverRoute) {
                            navController.navigate(Screen.Home.route) {
                                popUpTo(navController.graph.startDestinationId) { saveState = false }
                                launchSingleTop = true
                            }
                        }
                    }

                    val liveTvSettingsFlow = remember { liveTvPreferences.settings }
                    val liveTvSettingsNow = key(activeProfileId) { liveTvSettingsFlow
                        // The first frame already knows the Modern Interface switch (cached on the
                        // last run), so the classic layout never flashes before the redesign.
                        .collectAsState(initial = remember { com.nuvio.tv.livetv.startup.StartPage.cachedLook(this@MainActivity, com.nuvio.tv.livetv.model.LiveTvSettings()) })
                        .value }
                    // Modern Interface (Settings → Live TV → Look): read by the guide and Sports hub.
                    androidx.compose.runtime.SideEffect { com.nuvio.tv.livetv.ui.ModernLook.applySwitch(liveTvSettingsNow.modernInterface) }
                    androidx.compose.runtime.SideEffect { com.nuvio.tv.livetv.modern.ModernPrefs.apply(liveTvSettingsNow) }
                    val liveTvInSidebar = liveTvSettingsNow.showInSidebar
                    // Live TV fork: On Demand shows in the menu only when a provider's movies or
                    // series are imported.
                    val onDemandHasContent = remember { onDemandRepository.get().also { it.start() }.hasContent }
                        .collectAsState().value
                    val onDemandInSidebar = onDemandHasContent && liveTvSettingsNow.onDemandEnabled && liveTvSettingsNow.onDemandInSidebar
                    // Live TV fork: Recordings, in the menu once anything is recorded or set to record
                    // (switched off in Settings → Menu & Features it only leaves the menu: recording
                    // still works, and it's always in Live TV by the guide's ⚙).
                    // Keep subscriptions stable. Progress, filenames and schedule edits don't
                    // change the navigation tree unless presence or the live badge changes.
                    val allRecordings by liveTvRecorder.get().recordings.collectAsState()
                    val schedules by liveTvRecordingScheduler.get().schedules.collectAsState()
                    val seriesRules by liveTvRecordingScheduler.get().series.collectAsState()
                    val recordingNow by remember {
                        derivedStateOf {
                            allRecordings.any { it.status == com.nuvio.tv.livetv.record.RecordingStatus.RECORDING }
                        }
                    }
                    val showRecordings by remember {
                        derivedStateOf { allRecordings.isNotEmpty() || schedules.isNotEmpty() || seriesRules.isNotEmpty() }
                    }
                    val recordingsInSidebar = liveTvSettingsNow.recordingsInSidebar && liveTvInSidebar && showRecordings
                    val sideMenuHidden = liveTvSettingsNow.sideMenuHidden
                    val hiddenPages = remember(sideMenuHidden) {
                        com.nuvio.tv.livetv.calendar.SideMenuPages.hidden(sideMenuHidden)
                    }
                    // Live TV fork: Downloads, in the menu once this profile has anything downloaded
                    // (or downloading), unless taken off it in Settings → Menu & Features.
                    val hasDownloads = com.nuvio.tv.livetv.ondemand.rememberHasDownloads()
                    val downloadsInSidebar = hasDownloads && com.nuvio.tv.livetv.calendar.SideMenuPages.DOWNLOADS !in
                        hiddenPages
                    // Opened from the guide's ● button, Back goes back to the guide; from the menu it's a menu page.
                    val recordingsFromGuide = currentRoute == Screen.Recordings.route &&
                        navController.previousBackStackEntry?.destination?.route == Screen.LiveTv.route
                    // Live TV fork: the Sports page (on unless switched off in Settings → Menu & Features).
                    val sportsSettings by sportsRepository.get().settings.collectAsState()
                    val sportsInSidebar by remember { derivedStateOf { sportsSettings.showInSidebar } }
                    // Live TV fork: the Calendar shows in the menu once a show's bell is rung (or
                    // when switched on in Settings → Menu & Features).
                    val calendarFollows by calendarRepository.get().follows.collectAsState()
                    val hasCalendarFollows by remember { derivedStateOf { calendarFollows.isNotEmpty() } }
                    val calendarOff = com.nuvio.tv.livetv.calendar.SideMenuPages.CALENDAR in
                        hiddenPages
                    // ...or once your shows (watch history, Library) have episodes on it.
                    val calendarHasShows = calendarRepository.get().hasShows.collectAsState().value
                    val calendarInSidebar = !calendarOff && (hasCalendarFollows || calendarHasShows || liveTvSettingsNow.calendarInMenu)
                    // Live TV fork: Home can be taken off the menu once the app opens on another page.
                    // Anything that would go back to Home then goes to that page instead.
                    val startRouteNow = com.nuvio.tv.livetv.startup.StartPage.routeFor(liveTvSettingsNow, sportsInSidebar)
                    val homeHidden = startRouteNow != null && com.nuvio.tv.livetv.calendar.SideMenuPages.HOME in
                        hiddenPages
                    androidx.compose.runtime.DisposableEffect(navController, homeHidden, startRouteNow) {
                        val main = android.os.Handler(android.os.Looper.getMainLooper())
                        val listener = androidx.navigation.NavController.OnDestinationChangedListener { controller, destination, _ ->
                            val target = startRouteNow
                            if (homeHidden && target != null && destination.route == Screen.Home.route) {
                                main.post {
                                    runCatching {
                                        controller.navigate(target) {
                                            popUpTo(Screen.Home.route) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                }
                            }
                        }
                        navController.addOnDestinationChangedListener(listener)
                        onDispose { navController.removeOnDestinationChangedListener(listener) }
                    }
                    // Live TV fork: the menu's order and the pages taken off it (Settings → Menu & Features).
                    val sideMenuOrder = liveTvSettingsNow.sideMenuOrder
                    val sideMenuLine = liveTvSettingsNow.sideMenuLine
                    // (The Live TV sub-list is gone: every page is in the one menu again. These stay
                    // so the menus' wiring is unchanged; nothing opens a sub-list any more.)
                    var liveTvGroupOpen by remember { mutableStateOf(false) }
                    var sidebarOpenNow by remember { mutableStateOf(false) }
                    val videosEnabled = com.nuvio.tv.mediaextras.VIDEOS_AVAILABLE && liveTvSettingsNow.videosEnabled
                    val musicEnabled = liveTvSettingsNow.musicEnabled
                    val rootRoutes = remember(discoverLocation, liveTvInSidebar, onDemandInSidebar, recordingsFromGuide, videosEnabled, musicEnabled) {
                        buildSet {
                            add(Screen.Home.route)
                            if (!recordingsFromGuide) add(Screen.Recordings.route)
                            if (liveTvInSidebar) add(Screen.LiveTv.route)
                            // Live TV fork: On Demand is always a menu page (Back opens the menu
                            // first, like every other page), even while its catalog is being
                            // checked or updated; only its menu entry depends on having content.
                            add(Screen.OnDemand.route)
                            add(Screen.Sports.route)
                            add(Screen.Calendar.route)
                            if (videosEnabled) add(Screen.Videos.route)
                            if (musicEnabled) add(Screen.Music.route)
                            add(Screen.DownloadsPage.route)
                            add(Screen.Search.route)
                            add(Screen.Library.route)
                            add(Screen.Settings.route)
                            if (discoverLocation == DiscoverLocation.IN_SIDEBAR) {
                                add(Screen.Discover.route)
                            }
                        }
                    }

                    val strNavHome = stringResource(R.string.nav_home)
                    val strNavLiveTv = stringResource(R.string.iptv_settings_live_tv)
                    val strNavRecordings = stringResource(R.string.iptv_settings_recordings)
                    val strNavSports = stringResource(R.string.iptv_settings_sports)
                    val strNavOnDemand = stringResource(R.string.sharing_cat_on_demand)
                    val strNavDiscover = stringResource(R.string.nav_discover)
                    val strNavSearch = stringResource(R.string.nav_search)
                    val strNavLibrary = stringResource(R.string.nav_library)
                    val strNavCalendar = stringResource(R.string.nav_calendar)
                    val strNavSettings = stringResource(R.string.nav_settings)
                    val videosTitle = if (videosEnabled) stringResource(R.string.media_videos_enabled) else null
                    val musicTitle = if (musicEnabled) stringResource(R.string.media_music_enabled) else null
                    val strNavDownloads = stringResource(R.string.iptv_od_downloads)
                    // Live TV fork: Home first and Settings at the bottom; the pages between in the
                    // order set in Settings → Menu & Features, with a thin line above Live TV's own pages.
                    val drawerItems = remember(
                        strNavHome,
                        strNavDiscover,
                        strNavSearch,
                        strNavLibrary,
                        strNavCalendar,
                        strNavSettings,
                        videosTitle,
                        musicTitle,
                        strNavDownloads,
                        discoverLocation,
                        liveTvInSidebar,
                        onDemandInSidebar,
                        recordingNow,
                        recordingsInSidebar,
                        downloadsInSidebar,
                        sportsInSidebar,
                        calendarInSidebar,
                        homeHidden,
                        sideMenuOrder,
                        sideMenuHidden,
                        sideMenuLine
                    ) {
                        val pages = com.nuvio.tv.livetv.calendar.SideMenuPages
                        fun page(id: String): DrawerItem? = when (id) {
                            pages.HOME -> if (!homeHidden) DrawerItem(route = Screen.Home.route, label = strNavHome, icon = Icons.Default.Home) else null
                            pages.DISCOVER -> if (discoverLocation == DiscoverLocation.IN_SIDEBAR) {
                                DrawerItem(route = Screen.Discover.route, label = strNavDiscover, icon = Icons.Default.Explore)
                            } else null
                            pages.SEARCH -> if (id !in hiddenPages) DrawerItem(route = Screen.Search.route, label = strNavSearch, iconRes = R.raw.sidebar_search) else null
                            pages.LIBRARY -> if (id !in hiddenPages) DrawerItem(route = Screen.Library.route, label = strNavLibrary, iconRes = R.raw.sidebar_library) else null
                            pages.CALENDAR -> if (calendarInSidebar && id !in hiddenPages) DrawerItem(route = Screen.Calendar.route, label = strNavCalendar, icon = Icons.Default.CalendarMonth) else null
                            // Live TV's dot: something is recording (Recordings opens from the guide).
                            pages.LIVE_TV -> if (liveTvInSidebar) DrawerItem(route = Screen.LiveTv.route, label = strNavLiveTv, icon = Icons.Default.LiveTv, badge = recordingNow && !recordingsInSidebar) else null
                            pages.RECORDINGS -> if (recordingsInSidebar) DrawerItem(route = Screen.Recordings.route, label = strNavRecordings, icon = Icons.Default.RadioButtonChecked, badge = recordingNow) else null
                            pages.SPORTS -> if (sportsInSidebar) DrawerItem(route = Screen.Sports.route, label = strNavSports, icon = Icons.Default.EmojiEvents) else null
                            pages.ON_DEMAND -> if (onDemandInSidebar) DrawerItem(route = Screen.OnDemand.route, label = strNavOnDemand, icon = Icons.Default.VideoLibrary) else null
                            pages.VIDEOS -> videosTitle?.let { DrawerItem(route = Screen.Videos.route, label = it, icon = Icons.Default.Movie) }
                            pages.MUSIC -> musicTitle?.let { DrawerItem(route = Screen.Music.route, label = it, icon = Icons.Default.LibraryMusic) }
                            pages.DOWNLOADS -> if (downloadsInSidebar) DrawerItem(route = Screen.DownloadsPage.route, label = strNavDownloads, icon = Icons.Default.Download) else null
                            else -> null
                        }
                        buildList {
                            var lineDone = false
                            pages.order(sideMenuOrder).forEach { id ->
                                val item = page(id) ?: return@forEach
                                // The thin line goes above the first of Live TV's pages (not when it's first).
                                val line = sideMenuLine && !lineDone && id in pages.LIVE_FAMILY && isNotEmpty()
                                if (id in pages.LIVE_FAMILY) lineDone = true
                                add(if (line) item.copy(sectionStart = true) else item)
                            }
                            add(
                                DrawerItem(
                                    route = Screen.Settings.route,
                                    label = strNavSettings,
                                    iconRes = R.raw.sidebar_settings,
                                    pinnedBottom = true
                                )
                            )
                        }
                    }
                    // Live TV fork: Recordings belongs to Live TV in the menu.
                    val menuRoute = if (currentRoute == Screen.Recordings.route && (recordingsFromGuide || !recordingsInSidebar)) Screen.LiveTv.route else currentRoute
                    val selectedDrawerRoute = drawerItems.firstOrNull { item ->
                        menuRoute == item.route || menuRoute?.startsWith("${item.route}/") == true
                    }?.route
                    val selectedDrawerItem = drawerItems.firstOrNull { it.route == selectedDrawerRoute } ?: drawerItems.first()

                    val confirmExitEnabled by profileManager.confirmExitEnabled.collectAsState()
                    var backPressedOnce by remember { mutableStateOf(false) }
                    LaunchedEffect(backPressedOnce) {
                        if (backPressedOnce) {
                            delay(2000L)
                            backPressedOnce = false
                        }
                    }
                    val handleExitApp: () -> Unit = {
                        if (!confirmExitEnabled || backPressedOnce) {
                            finishAffinity()
                            finishAndRemoveTask()
                            // Full exit can close the UI, but the DVR shares this process.
                            if (confirmExitEnabled && LiveTvRecordingService.canTerminateOnExit()) {
                                android.os.Process.killProcess(android.os.Process.myPid())
                            }
                        } else {
                            backPressedOnce = true
                            Toast.makeText(this@MainActivity, getString(R.string.confirm_exit_toast), Toast.LENGTH_SHORT).show()
                        }
                    }

                    val updateViewModel: UpdateViewModel = hiltViewModel(this@MainActivity)
                    val updateState by updateViewModel.uiState.collectAsState()
                    val updateBannerState = updateState.copy(
                        showBanner = updateState.showBanner && currentRoute?.startsWith("player/") != true &&
                            currentRoute != Screen.LiveTvMultiview.route && currentRoute != Screen.SportsMultiview.route
                    )
                    // Live TV fork: the Live TV row on Home lets Up through to the banner while it shows.
                    LaunchedEffect(updateBannerState.showBanner, updateBannerState.update != null) {
                        com.nuvio.tv.livetv.home.LiveTvHomeReveal.updateBannerShown.value =
                            updateBannerState.showBanner && updateBannerState.update != null
                    }

                    UpdateBannerHost(
                        state = updateBannerState,
                        onDismissBanner = updateViewModel::dismissBanner,
                        onDownload = updateViewModel::downloadUpdate,
                        onInstall = updateViewModel::installUpdateOrRequestPermission,
                        onConfirmOptimizedInstall = updateViewModel::confirmOptimizedInstall,
                        onUseSystemInstaller = updateViewModel::installWithSystemInstaller,
                        onDismissOptimizedInstallNotice = updateViewModel::dismissOptimizedInstallNotice,
                        onDismissUnknownSources = updateViewModel::dismissUnknownSourcesDialog,
                        onOpenUnknownSources = updateViewModel::openUnknownSourcesSettings,
                        onFeedbackShown = updateViewModel::consumeFeedbackMessage
                    ) {
                        val handleSwitchProfile = {
                            startupSession++
                            splashTriggered = false
                            profileSwitchedManually = true
                            focusedSplashColor = null
                            focusedSplashBgUrl = null
                            focusedSplashCacheKey = null
                            focusedSplashTheme = null
                            hasSelectedProfileThisSession = false
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                            CompositionLocalProvider(
                                LocalMediaAccess provides if (videosEnabled || musicEnabled) {
                                    rememberMediaAccess(activeProfileId, liveTvSettingsNow, actualRoute, navController)
                                } else null,
                                LocalNavViewModelStoreOwner provides navViewModelStoreOwner,
                                com.nuvio.tv.livetv.ui.LocalSideMenuFit provides liveTvSettingsNow.sideMenuFit
                            ) {
                                val topBarCtx = androidx.compose.ui.platform.LocalContext.current
                                LaunchedEffect(Unit) {
                                    com.nuvio.tv.ui.components.LegacyTopBarPrefs.ensureLoaded(topBarCtx)
                                }
                                val legacyTopBarEnabled by com.nuvio.tv.ui.components.LegacyTopBarPrefs.enabled.collectAsState()
                                if (legacyTopBarEnabled) {
                                    val liveTvFullscreenNow by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
                                    val isRootRoute = currentRoute in rootRoutes && !liveTvFullscreenNow &&
                                        !com.nuvio.tv.livetv.ui.LiveTvFullscreen.pending
                                    val topBarFocusRequester = remember { FocusRequester() }
                                    val topBarContentFocusRequester = remember { FocusRequester() }
                                    var topBarOpen by remember { mutableStateOf(false) }
                                    var topBarHasFocus by remember { mutableStateOf(false) }
                                    var pendingTopBarFocus by remember { mutableStateOf(false) }
                                    val focusManager = LocalFocusManager.current

                                    // Collapse the bar automatically when navigating or leaving root pages.
                                    LaunchedEffect(isRootRoute, currentRoute) {
                                        if (!isRootRoute) {
                                            topBarOpen = false
                                            pendingTopBarFocus = false
                                        }
                                    }

                                    var pendingContentFocus by remember { mutableStateOf(false) }

                                    // Focus the bar once AnimatedVisibility brings it onto the screen (retry up to 12 frames).
                                    LaunchedEffect(topBarOpen, pendingTopBarFocus, isRootRoute) {
                                        if (isRootRoute && topBarOpen && pendingTopBarFocus) {
                                            repeat(12) {
                                                withFrameNanos { }
                                                if (runCatching { topBarFocusRequester.requestFocus(); true }.getOrDefault(false)) {
                                                    pendingTopBarFocus = false
                                                    return@LaunchedEffect
                                                }
                                            }
                                            pendingTopBarFocus = false
                                        }
                                    }

                                    // Return focus cleanly to content after closing the top bar (wait for bar to start exiting).
                                    LaunchedEffect(pendingContentFocus, topBarOpen) {
                                        if (pendingContentFocus && !topBarOpen) {
                                            repeat(4) { withFrameNanos { } }
                                            repeat(12) {
                                                if (runCatching { topBarContentFocusRequester.requestFocus(); true }.getOrDefault(false)) {
                                                    pendingContentFocus = false
                                                    return@LaunchedEffect
                                                }
                                                withFrameNanos { }
                                            }
                                            pendingContentFocus = false
                                        }
                                    }

                                    val summonTopBar = {
                                        if (isRootRoute) {
                                            pendingContentFocus = false
                                            topBarOpen = true
                                            pendingTopBarFocus = true
                                        }
                                    }

                                    BackHandler(enabled = isRootRoute && !topBarOpen) {
                                        summonTopBar()
                                    }
                                    BackHandler(enabled = isRootRoute && topBarOpen) {
                                        if (longPressBackHeld.value) return@BackHandler
                                        topBarOpen = false
                                        pendingContentFocus = true
                                        com.nuvio.tv.ui.components.LegacyTopBarPrefs.requestRestoreContentFocus()
                                    }
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .onPreviewKeyEvent { keyEvent ->
                                                    // Block content keys while the top bar is open so clicks never bleed through to Home cards!
                                                    if (isRootRoute && topBarOpen &&
                                                        isBlockedContentKey(keyEvent.key)
                                                    ) {
                                                        true
                                                    } else {
                                                        false
                                                    }
                                                }
                                                .onKeyEvent { keyEvent ->
                                                    // Going UP at the very top of a root screen summons the top bar just like nuvio-native-legacy!
                                                    if (isRootRoute && !topBarOpen &&
                                                        keyEvent.type == KeyEventType.KeyDown &&
                                                        keyEvent.key == Key.DirectionUp
                                                    ) {
                                                        val moved = focusManager.moveFocus(FocusDirection.Up)
                                                        if (!moved) {
                                                            summonTopBar()
                                                            true
                                                        } else {
                                                            true
                                                        }
                                                    } else {
                                                        false
                                                    }
                                                }
                                        ) {
                                            CompositionLocalProvider(
                                                LocalSidebarExpanded provides topBarOpen,
                                                LocalContentFocusRequester provides topBarContentFocusRequester,
                                                LocalOpenSidebar provides summonTopBar
                                            ) {
                                                NuvioNavHost(
                                                    navController = navController,
                                                    startDestination = startDestination,
                                                    hideBuiltInHeaders = false
                                                )
                                            }
                                        }
                                        AnimatedVisibility(
                                            visible = isRootRoute && topBarOpen && currentRoute != Screen.Home.route,
                                            enter = androidx.compose.animation.fadeIn(tween(170)),
                                            exit = androidx.compose.animation.fadeOut(tween(140)),
                                            modifier = Modifier.align(Alignment.TopCenter)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(92.dp)
                                                    .background(
                                                        Brush.verticalGradient(
                                                            colors = listOf(
                                                                Color.Black.copy(alpha = 0.88f),
                                                                Color.Black.copy(alpha = 0.58f),
                                                                Color.Transparent
                                                            )
                                                        )
                                                    )
                                            )
                                        }
                                        com.nuvio.tv.ui.components.LegacyTopBarNavigation(
                                            visible = isRootRoute && topBarOpen,
                                            drawerItems = drawerItems,
                                            selectedRoute = selectedDrawerRoute,
                                            activeProfileName = activeProfile?.name ?: "",
                                            activeProfileColorHex = activeProfile?.avatarColorHex ?: "#1E88E5",
                                            activeProfileAvatarImageUrl = activeProfileAvatarImageUrl,
                                            showProfileSelector = profiles.size > 1,
                                            barFocusRequester = topBarFocusRequester,
                                            onSwitchProfile = handleSwitchProfile,
                                            onSelectRoute = { route ->
                                                optimisticRoute = route
                                                navigateToDrawerRoute(navController, currentRoute, route)
                                                if (route == Screen.Home.route && currentRoute != Screen.Home.route) {
                                                    runCatching {
                                                        val homeEntry = navController.getBackStackEntry(Screen.Home.route)
                                                        androidx.lifecycle.ViewModelProvider(homeEntry)[com.nuvio.tv.ui.screens.home.HomeViewModel::class.java].requestScrollToTop()
                                                    }
                                                }
                                                topBarOpen = false
                                            },
                                            onFocusDownToContent = {
                                                topBarOpen = false
                                                pendingContentFocus = true
                                                com.nuvio.tv.ui.components.LegacyTopBarPrefs.requestRestoreContentFocus()
                                            },
                                            onFocusChanged = { topBarHasFocus = it },
                                            modifier = Modifier.align(Alignment.TopCenter)
                                        )
                                    }
                                } else if (modernSidebarEnabled) {
                                    ModernSidebarScaffold(
                                        longPressBackHeld = longPressBackHeld,
                                        navController = navController,
                                        startDestination = startDestination,
                                        currentRoute = currentRoute,
                                        rootRoutes = rootRoutes,
                                        drawerItems = drawerItems,
                                        selectedDrawerRoute = selectedDrawerRoute,
                                        selectedDrawerItem = selectedDrawerItem,
                                        sidebarCollapsed = sidebarCollapsed,
                                        modernSidebarGlass = modernSidebarGlass,
                                        hideBuiltInHeaders = hideBuiltInHeadersForFloatingPill,
                                        activeProfileName = activeProfile?.name ?: "",
                                        activeProfileColorHex = activeProfile?.avatarColorHex ?: "#1E88E5",
                                        activeProfileAvatarImageUrl = activeProfileAvatarImageUrl,
                                        showProfileSelector = profiles.size > 1,
                                        onSwitchProfile = handleSwitchProfile,
                                        onNavigate = { optimisticRoute = it },
                                        onExitApp = handleExitApp,
                                        onToggleLiveTvGroup = { liveTvGroupOpen = !liveTvGroupOpen },
                                        onSidebarExpandedChange = { expanded ->
                                            sidebarOpenNow = expanded
                                            // Closed: ready for next time (unchanged when opening).
                                            if (!expanded) liveTvGroupOpen = false
                                        }
                                    )
                                } else {
                                    LegacySidebarScaffold(
                                        longPressBackHeld = longPressBackHeld,
                                        navController = navController,
                                        startDestination = startDestination,
                                        currentRoute = currentRoute,
                                        rootRoutes = rootRoutes,
                                        drawerItems = drawerItems,
                                        selectedDrawerRoute = selectedDrawerRoute,
                                        sidebarCollapsed = sidebarCollapsed,
                                        hideBuiltInHeaders = false,
                                        activeProfileName = activeProfile?.name ?: "",
                                        activeProfileColorHex = activeProfile?.avatarColorHex ?: "#1E88E5",
                                        activeProfileAvatarImageUrl = activeProfileAvatarImageUrl,
                                        showProfileSelector = profiles.size > 1,
                                        onSwitchProfile = handleSwitchProfile,
                                        onNavigate = { optimisticRoute = it },
                                        onExitApp = handleExitApp,
                                        onToggleLiveTvGroup = { liveTvGroupOpen = !liveTvGroupOpen },
                                        onSidebarExpandedChange = { expanded ->
                                            sidebarOpenNow = expanded
                                            // Closed: ready for next time (unchanged when opening).
                                            if (!expanded) liveTvGroupOpen = false
                                        }
                                    )
                                }
                            }

                            val autoNextOverlay by externalPlaybackTracker.autoNextOverlay.collectAsState()
                            autoNextOverlay?.let { ov ->
                                com.nuvio.tv.ui.screens.player.LoadingOverlay(
                                    visible = true,
                                    backdropUrl = ov.backdrop,
                                    logoUrl = ov.logo,
                                    title = ov.title,
                                    message = ov.message ?: stringResource(R.string.external_auto_next_loading),
                                    progress = ov.progress,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            // Live TV fork: not over a channel that's playing (the guide's preview or
                            // full screen); the idle slideshow came up in the middle of watching TV.
                            val liveTvPlaying by com.nuvio.tv.livetv.player.LiveWatching.active.collectAsState()
                            // Watching counts as activity: the idle wait starts over when it stops.
                            LaunchedEffect(liveTvPlaying) { ambientIdleController.onInteraction() }
                            // Same for NuTube videos/Shorts and Music's Now playing (they open in their own window).
                            val mediaWatching by com.nuvio.tv.ui.screens.ambient.AmbientWatching.holds.collectAsState()
                            LaunchedEffect(mediaWatching) { ambientIdleController.onInteraction() }
                            val isTrailerPlaying by trailerPlayerPool.isTrailerPlaying.collectAsState()
                            LaunchedEffect(isTrailerPlaying) {
                                if (!isTrailerPlaying) ambientIdleController.onInteraction()
                            }
                            /*
                             * The rewatch question belongs at the same layer as `NuvioNavHost`, above
                             * the screens and next to the other app wide overlays. Hanging it in
                             * `PlayerScreen` alone would drop it when moving to another screen, even
                             * though the answer is still being written. Mobile has it in
                             * `MainAppContent.kt` at the same level.
                             */
                            RewatchPromptOverlay(repository = rewatchConsentRepository)
                            AmbientModeHost(
                                controller = ambientIdleController,
                                allowed = currentRoute?.startsWith("player/") != true &&
                                    currentRoute != Screen.LiveTvMultiview.route &&
                                    currentRoute != Screen.SportsMultiview.route &&
                                    autoNextOverlay == null &&
                                    !isTrailerPlaying &&
                                    liveTvPlaying == null &&
                                    mediaWatching == 0,
                                onShown = { trailerPlayerPool.stop() }
                            )
                        }
                    }
                } 
            } 
        } 
    }

                    LaunchedEffect(startupDestination, startupLoadingState) {
                        if (startupDestination == StartupDestination.Content) {
                            startupLoadingState.complete = true
                        }
                    }
                    val showSplash = shouldShowStartupSplash(
                        enabled = startupSplashEnabled,
                        complete = startupLoadingState.complete,
                        destination = startupDestination
                    )
                    // The Guide can accept the remote as soon as a channel has focus. Fade
                    // into that row instead of swallowing presses during the remaining intro.
                    val guideReady = startupLoadingState.guideReady
                    if (guideReady && intro?.playing == true) {
                        androidx.compose.runtime.SideEffect { intro.playing = false }
                    }
                    StartupSplashOverlay(
                        showSplash = showSplash || (!guideReady && intro?.playing == true),
                        intro = intro,
                        startupDestination = startupDestination,
                        splashBackground = splashBackground,
                        onSplashHidden = {
                            focusedSplashColor = null
                            focusedSplashBgUrl = null
                            focusedSplashCacheKey = null
                            focusedSplashTheme = null
                        }
                    )
                    }
                }
                }
            }
        }

        jankStats = JankStats.createAndTrack(window) { frameData ->
            // Counted per screen for the start-up report (Live TV says guide or full screen).
            // It used to write every slow frame to the system log, which cost a little on each
            // one and nobody could see; that's kept for debug builds only.
            val states = frameData.states
            val screen = states.firstOrNull { it.key == "LiveTv" }?.value
                ?: states.firstOrNull { it.key == "Screen" }?.value
            com.nuvio.tv.livetv.model.LiveSmoothness.frame(screen, frameData.isJank)
            if (frameData.isJank && BuildConfig.IS_DEBUG_BUILD) {
                Log.w(
                    "JankStats",
                    "JANK: ${frameData.frameDurationUiNanos / 1_000_000}ms | states: ${frameData.states}"
                )
            }
        }

        val freshOpen = savedInstanceState == null
        // First-frame startup scheduling contributed by ghbarker (2026) for Nuvio + IPTV.
        // https://github.com/homelessbrian/NuvioPlusIPTV/pull/385
        window.decorView.doOnAttach { view ->
            val observer = view.viewTreeObserver
            observer.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
                private var posted = false

                override fun onDraw() {
                    if (posted) return
                    posted = true
                    // Post out of the draw traversal so startup can neither block this frame nor
                    // replace the loader before its first draw. Also works on older Android TVs.
                    view.postOnAnimation {
                        if (observer.isAlive) observer.removeOnDrawListener(this)
                        if (!isDestroyed && !isFinishing) startAppContent(freshOpen)
                    }
                }
            })
        }
    }

    private fun startAppContent(freshOpen: Boolean) {
        android.os.Trace.beginSection("Nuvio startup after loading frame")
        try {
            startActivityServices(freshOpen)
            appContentReady = true
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startForegroundServices()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) refreshForeground()
        } finally {
            android.os.Trace.endSection()
        }
    }

    private fun startActivityServices(freshOpen: Boolean) {
        // Live TV fork: looking through attached drives waits for Home (see AppSettled).
        com.nuvio.tv.livetv.startup.AppSettled.markOpening()
        // Instantiation starts automatic account/add-on sync.
        startupSyncService.get()
        liveTvPlayerHooks.get()
        // Modern Interface: known before the first frame is composed, so nothing draws in the classic look first.
        runCatching {
            com.nuvio.tv.livetv.ui.ModernLook.detectAvailable(this)
            com.nuvio.tv.livetv.modern.ModernPrefs.detectLowMemory(this)
            val look = com.nuvio.tv.livetv.startup.StartPage.cachedLook(this, com.nuvio.tv.livetv.model.LiveTvSettings())
            com.nuvio.tv.livetv.ui.ModernLook.applySwitch(look.modernInterface)
            com.nuvio.tv.livetv.modern.ModernPrefs.apply(look)
        }
        // Live TV fork: a fresh open of the app (not a rebuild of the same screen), so "Start in
        // Full Screen" runs again even if Android kept the app running in the background.
        if (freshOpen) com.nuvio.tv.livetv.ui.LiveTvAppOpens.count++
        if (freshOpen) com.nuvio.tv.livetv.parental.ParentalControls.relockAll()
        // Keep the existing guide preload schedule relative to Home readiness.
        lifecycleScope.launch { runCatching { com.nuvio.tv.livetv.startup.LiveTvPreload.start(this@MainActivity) } }
        // Live TV fork: Home drawn (see AppSettled): Sports' first scores round and the Calendar's
        // first look-ups wait for it, so they don't land while Home is still loading.
        runCatching { fullyDrawnReporter.addOnReportDrawnListener { com.nuvio.tv.livetv.startup.AppSettled.markDrawn() } }
        // Live TV fork: "Open the App On" kept where the first screen can read it instantly.
        lifecycleScope.launch {
            runCatching {
                // Kept per profile: refreshed whenever the setting or the profile in use changes,
                // so the app always opens on that profile's own page.
                kotlinx.coroutines.flow.combine(
                    liveTvPreferences.settings, sportsRepository.get().settings, profileManager.activeProfileId
                ) { st, sp, pid -> Triple(st, sp.showInSidebar, pid) }
                    .collect { (st, sportsOn, pid) ->
                        com.nuvio.tv.livetv.startup.StartPage.save(
                            this@MainActivity,
                            com.nuvio.tv.livetv.startup.StartPage.routeFor(st, sportsOn),
                            pid
                        )
                        com.nuvio.tv.livetv.startup.StartPage.saveLook(this@MainActivity, st)
                    }
            }
        }
        // Live TV fork: scheduled recordings (sets their alarms; series look for new airings).
        runCatching { liveTvRecordingScheduler.get().start() }
        // Live TV fork: the Calendar (your shows' new episodes, for Home and the Calendar page).
        runCatching {
            com.nuvio.tv.livetv.calendar.CalendarHomeFeed.init(this)
            calendarRepository.get().start()
        }
        window?.decorView?.post {
            val snapshot = com.nuvio.tv.core.player.DisplayCapabilities.detect(this)
            com.nuvio.tv.core.player.DisplayCapabilities.logSummary(snapshot)
        }
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        launchAnimation?.windowEntered?.complete(Unit)
    }

    private fun runForegroundResumeSync() {
        (application as? NuvioApplication)?.startDeferredServices()
        memberAccessRepository.refreshIfStale()
        startupSyncService.get().requestForegroundSync()
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            deviceSessionRegistration.requestForegroundRegistration()
        }
    }

    override fun onResume() {
        super.onResume()
        ambientIdleController.dismiss()
        if (::jankStats.isInitialized) jankStats.isTrackingEnabled = true
        if (appContentReady) refreshForeground()
    }

    private fun refreshForeground() {
        val firstResume = isFirstResumeAfterCreate
        if (firstResume) {
            isFirstResumeAfterCreate = false
            val syncDispatched = java.util.concurrent.atomic.AtomicBoolean(false)
            val dispatchOnce = {
                if (syncDispatched.compareAndSet(false, true)) {
                    runForegroundResumeSync()
                }
            }
            fullyDrawnReporter.addOnReportDrawnListener { dispatchOnce() }
            lifecycleScope.launch {
                kotlinx.coroutines.delay(3_000L)
                dispatchOnce()
            }
        } else {
            runForegroundResumeSync()
        }
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val refreshIntent = if (firstResume) {
                TrackingRefreshIntent.INVALIDATED
            } else {
                TrackingRefreshIntent.AUTOMATIC
            }
            trackingProgressRefreshCoordinator.refreshConnected(refreshIntent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureDeepLinkIntent(intent)
        captureLaunchIntent(intent)
    }

    private fun captureDeepLinkIntent(intent: Intent?) {
        // A VPN profile file opened from a file manager: Settings › VPN imports it.
        if (com.nuvio.tv.ui.screens.settings.VpnOpenedFile.offer(this, intent)) return
        val url = intent?.dataString?.trim()?.takeIf(String::isNotBlank) ?: return
        pendingDeepLinkUrl.value = url
    }

    private fun captureLaunchIntent(intent: Intent?) {
        val contentId = intent?.getStringExtra("contentId") ?: return
        val launchMode = intent.getStringExtra("launchMode") ?: return
        if (launchMode != "stream") return
        pendingLaunchIntent.value = intent
    }

    override fun onPause() {
        remoteInputRouter.cancelPending()
        LiveTvRecordingService.onAppLeaving(applicationContext)
        super.onPause()
        if (::jankStats.isInitialized) jankStats.isTrackingEnabled = false
    }

    // Intercept Back at the Activity level, before any Compose BackHandler, so the auto-next loader
    // can always be dismissed. Compose back-dispatch ordering kept putting the destination screen's
    // handler above the loader's, so Back never reached it.
    // Tracks whether a long-press Back sequence is in progress. When true, all Back
    // key events are consumed at the Activity level so that repeated DOWN events from a
    // held Back key don't cascade through Compose BackHandlers (e.g. opening the sidebar
    // and then immediately exiting the app).
    val longPressBackHeld = mutableStateOf(false)

    private val ambientIdleController = AmbientIdleController()

    override fun onUserInteraction() {
        super.onUserInteraction()
        ambientIdleController.onInteraction()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        RemoteMotion.observe(event)
        // Live TV fork: remember when the remote was last used (the home screen's Live TV row
        // only claims the first highlight while nobody has pressed anything yet).
        if (event.action == KeyEvent.ACTION_DOWN) {
            val now = android.os.SystemClock.uptimeMillis()
            com.nuvio.tv.livetv.home.LiveTvHomeFocus.lastKeyAt = now
            com.nuvio.tv.livetv.data.BackgroundWork.noteRemoteInput(now)
        }
        if (ambientIdleController.consumeKeyEvent(event)) return true
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (longPressBackHeld.value) {
                if (event.action == KeyEvent.ACTION_UP) longPressBackHeld.value = false
                return true
            }
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK &&
            externalPlaybackTracker.autoNextOverlay.value != null
        ) {
            if (event.action == KeyEvent.ACTION_UP) {
                Log.d("ExtAutoNext", "dispatchKeyEvent BACK -> dismissAutoNextOverlay (loader showing)")
                externalPlaybackTracker.dismissAutoNextOverlay()
            }
            return true
        }
        if (remoteInputRouter.dispatch(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) remoteInputRouter.cancelPending()
        super.onWindowFocusChanged(hasFocus)
    }

    override fun onStart() {
        // Returning from an external player: raise the auto-next loader before the player's
        // result is dispatched and before the window repaints, so the transition shows the
        // loader instantly with no episode-list flash. No-op unless a series episode is being
        // tracked; onActivityResult keeps it for a completion or dismisses it otherwise.
        externalPlaybackTracker.raiseAutoNextOverlayOnReturn()
        super.onStart()
        if (appContentReady) startForegroundServices()
    }

    private fun startForegroundServices() {
        startupSyncService.get().startPeriodicSurfacePulls()
        // Live TV fork: make sure the launcher rows exist once the app has loaded its channels.
        runCatching { com.nuvio.tv.livetv.home.LiveTvLauncherRows.refresh(applicationContext, afterMs = 6000) }
    }

    override fun onStop() {
        externalPlaybackTracker.onExternalPlayerCoveredApp()
        super.onStop()
        if (appContentReady) {
            startupSyncService.get().stopPeriodicSurfacePulls()
            // Live TV fork: bring the launcher's Live TV rows up to date.
            runCatching { com.nuvio.tv.livetv.home.LiveTvLauncherRows.refresh(applicationContext) }
        }
    }

    override fun onDestroy() {
        remoteInputRouter.close()
        super.onDestroy()
        PluginRuntimeHooks.onActivityDestroy()
    }
}

@Composable
private fun SidebarFocusRecoveryEffect(
    drawerItems: List<DrawerItem>,
    selectedDrawerRoute: String?,
    drawerItemFocusRequesters: Map<String, FocusRequester>,
    sidebarOwnsFocus: Boolean,
    sidebarHasFocus: Boolean
) {
    LaunchedEffect(drawerItems, sidebarOwnsFocus, selectedDrawerRoute, sidebarHasFocus) {
        if (!sidebarOwnsFocus) {
            return@LaunchedEffect
        }
        val selectedVisible = selectedDrawerRoute != null && drawerItems.any { it.route == selectedDrawerRoute }
        if (selectedVisible && sidebarHasFocus) {
            return@LaunchedEffect
        }
        val targetRoute = if (selectedVisible) selectedDrawerRoute else drawerItems.firstOrNull()?.route
        val requester = targetRoute?.let { drawerItemFocusRequesters[it] } ?: return@LaunchedEffect
        repeat(SIDEBAR_FOCUS_RECOVERY_ATTEMPTS) {
            repeat(2) { withFrameNanos { } }
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun LegacySidebarScaffold(
    longPressBackHeld: MutableState<Boolean>,
    navController: NavHostController,
    startDestination: String,
    currentRoute: String?,
    rootRoutes: Set<String>,
    drawerItems: List<DrawerItem>,
    selectedDrawerRoute: String?,
    sidebarCollapsed: Boolean,
    hideBuiltInHeaders: Boolean,
    activeProfileName: String,
    activeProfileColorHex: String,
    activeProfileAvatarImageUrl: String?,
    showProfileSelector: Boolean,
    onSwitchProfile: () -> Unit,
    onNavigate: (String) -> Unit,
    onExitApp: () -> Unit,
    onToggleLiveTvGroup: () -> Unit = {},
    onSidebarExpandedChange: (Boolean) -> Unit = {}
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerItemFocusRequesters = rememberDrawerItemFocusRequesters(drawerItems)
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // Live TV fork: full screen now happens inside the Live TV screen (one video view that just
    // grows), which is one of the menu's pages, so the menu has to step aside for it.
    val liveTvFullscreen by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
    val showSidebar = currentRoute in rootRoutes && !liveTvFullscreen &&
        !com.nuvio.tv.livetv.ui.LiveTvFullscreen.pending
    var sidebarRoute by remember { mutableStateOf(currentRoute) }
    if (showSidebar) sidebarRoute = currentRoute
    val legacySidebarPresence by animateFloatAsState(
        targetValue = if (showSidebar) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (showSidebar) NuvioMotion.tokens.durations.medium else 520,
            easing = FastOutSlowInEasing
        ),
        label = "legacySidebarPresence"
    )

    LaunchedEffect(currentRoute) {
        // A held Back can navigate Sports to full screen. Only its UP releases the
        // Activity's guard; clearing it here lets the same press reach the new page.
        drawerState.setValue(DrawerValue.Closed)
    }

    val sidebarTokens = NuvioComponents.tokens.sidebar
    val closedDrawerWidth = if (sidebarCollapsed) NuvioTheme.spacing.none else sidebarTokens.legacyCollapsedWidth
    val openDrawerWidth = sidebarTokens.legacyExpandedWidth
    val openDrawerItemWidth = sidebarTokens.itemWidth

    val focusManager = LocalFocusManager.current
    val isRtl = isRtlLayout()
    val contentFocusRequester = remember { FocusRequester() }
    var pendingContentFocusTransfer by remember { mutableStateOf(false) }
    var pendingSidebarFocusRequest by remember { mutableStateOf(false) }
    var drawerHasFocus by remember { mutableStateOf(false) }
    // Bumped on every key event the drawer sees so the auto-collapse timer
    // resets while the user navigates between drawer items.
    var legacyDrawerInteractionVersion by remember { mutableStateOf(0) }


    BackHandler(enabled = currentRoute in rootRoutes && drawerState.currentValue == DrawerValue.Closed) {
        pendingSidebarFocusRequest = true
        drawerState.setValue(DrawerValue.Open)
    }

    BackHandler(enabled = currentRoute in rootRoutes && drawerState.currentValue == DrawerValue.Open) {
        if (longPressBackHeld.value) return@BackHandler
        onExitApp()
    }

    // Live TV fork: back from the menu to Home, the Live TV row gets the highlight back only if
    // it had it when the menu opened (otherwise Nuvio returns to the row you were on).
    LaunchedEffect(drawerState.currentValue) {
        if (drawerState.currentValue == DrawerValue.Open) com.nuvio.tv.livetv.home.LiveTvHomeFocus.menuOpened()
        else if (currentRoute == Screen.Home.route) com.nuvio.tv.livetv.home.LiveTvHomeFocus.menuClosed()
        onSidebarExpandedChange(drawerState.currentValue == DrawerValue.Open)
    }

    // Live TV fork: Back in the Live TV list returns to the main menu.
    val liveTvListShowing = drawerItems.any { it.isGroup && it.groupOpen }
    BackHandler(enabled = currentRoute in rootRoutes && drawerState.currentValue == DrawerValue.Open && liveTvListShowing) {
        if (longPressBackHeld.value) return@BackHandler
        onToggleLiveTvGroup()
    }
    // Live TV fork: opening the Live TV list puts the highlight on its first page (or the one
    // you're on).
    var pendingLiveTvListFocus by remember { mutableStateOf(false) }
    LaunchedEffect(drawerItems, pendingLiveTvListFocus) {
        if (!pendingLiveTvListFocus) return@LaunchedEffect
        val pages = drawerItems.filter { it.isChild }
        if (pages.isEmpty()) return@LaunchedEffect
        val target = pages.firstOrNull { it.route == selectedDrawerRoute } ?: pages.first()
        repeat(2) { withFrameNanos { } }
        runCatching { drawerItemFocusRequesters[target.route]?.requestFocus() }
        pendingLiveTvListFocus = false
    }

    LaunchedEffect(drawerState.currentValue, pendingContentFocusTransfer) {
        if (!pendingContentFocusTransfer || drawerState.currentValue != DrawerValue.Closed) {
            return@LaunchedEffect
        }
        repeat(2) { withFrameNanos { } }
        runCatching { contentFocusRequester.requestFocus() }
        pendingContentFocusTransfer = false
    }

    LaunchedEffect(drawerState.currentValue, selectedDrawerRoute, showSidebar, pendingSidebarFocusRequest) {
        if (!showSidebar || !pendingSidebarFocusRequest || drawerState.currentValue != DrawerValue.Open) {
            return@LaunchedEffect
        }
        val targetRoute = selectedDrawerRoute ?: drawerItems.firstOrNull()?.route ?: run {
            pendingSidebarFocusRequest = false
            return@LaunchedEffect
        }
        val requester = drawerItemFocusRequesters[targetRoute] ?: run {
            pendingSidebarFocusRequest = false
            return@LaunchedEffect
        }
        repeat(2) { withFrameNanos { } }
        runCatching { requester.requestFocus() }
        pendingSidebarFocusRequest = false
    }

    SidebarFocusRecoveryEffect(
        drawerItems = drawerItems,
        selectedDrawerRoute = selectedDrawerRoute,
        drawerItemFocusRequesters = drawerItemFocusRequesters,
        sidebarOwnsFocus = showSidebar && drawerState.currentValue == DrawerValue.Open,
        sidebarHasFocus = drawerHasFocus
    )

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = { drawerValue ->
            if (showSidebar || legacySidebarPresence > 0.01f) {
                val drawerWidth = if (drawerValue == DrawerValue.Open) openDrawerWidth else closedDrawerWidth
                val drawerBackground = NuvioTheme.colors.Background
                val drawerBackgroundAlpha = animateFloatAsState(
                    targetValue = if (
                        drawerValue == DrawerValue.Closed &&
                        sidebarRoute == Screen.Home.route &&
                        HeroArtworkState.reachesUnderSidebar
                    ) 0f else 1f,
                    animationSpec = tween(NuvioMotion.tokens.durations.medium),
                    label = "legacySidebarBackground"
                )
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(drawerWidth)
                        .graphicsLayer {
                            alpha = legacySidebarPresence
                            translationX = -(1f - legacySidebarPresence) * 80.dp.toPx()
                        }
                        .drawBehind { drawRect(drawerBackground, alpha = drawerBackgroundAlpha.value) }
                        .padding(NuvioTheme.spacing.card.outer)
                        .selectableGroup()
                        .onFocusChanged { drawerHasFocus = it.hasFocus }
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                legacyDrawerInteractionVersion++
                            }
                            val closeKey = if (isRtl) Key.DirectionLeft else Key.DirectionRight
                            if (keyEvent.key == closeKey && keyEvent.type == KeyEventType.KeyDown) {
                                drawerState.setValue(DrawerValue.Closed)
                                pendingContentFocusTransfer = false
                                true
                            } else {
                                false
                            }
                        }
                ) {
                    val isExpanded = drawerValue == DrawerValue.Open
                    val itemWidth by animateDpAsState(
                        targetValue = if (isExpanded) openDrawerItemWidth else NuvioTheme.sizes.avatars.md,
                        animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.fast, easing = NuvioMotion.tokens.easings.standard),
                        label = "legacySidebarItemWidth"
                    )

                    if (isExpanded) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .fillMaxWidth()
                        ) {
                            Spacer(modifier = Modifier.height(30.dp))
                            if (showProfileSelector && activeProfileName.isNotEmpty()) {
                                var isProfileFocused by remember { mutableStateOf(false) }
                                val profileItemShape = NuvioTheme.shapes.navItem
                                val profileLeadingInset = NuvioTheme.spacing.lg + NuvioTheme.spacing.xxs
                                val profileAvatarSize = NuvioTheme.sizes.sidebar.leadingVisual
                                val profileLabelStart = 60.dp
                                val profileGapAfterAvatar =
                                    (profileLabelStart - profileLeadingInset - profileAvatarSize).coerceAtLeast(NuvioTheme.spacing.none)
                                val profileBgColor = if (isProfileFocused) NuvioTheme.colors.FocusBackground else Color.Transparent
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .width(itemWidth)
                                            .height(sidebarTokens.itemHeight)
                                            .background(color = profileBgColor, shape = profileItemShape)
                                            .onFocusChanged { isProfileFocused = it.isFocused }
                                            .clickable {
                                                onSwitchProfile()
                                                drawerState.setValue(DrawerValue.Closed)
                                            }
                                            .semantics { role = Role.Button },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Spacer(modifier = Modifier.width(profileLeadingInset))
                                        ProfileAvatarCircle(
                                            name = activeProfileName,
                                            colorHex = activeProfileColorHex,
                                            size = profileAvatarSize,
                                            avatarImageUrl = activeProfileAvatarImageUrl,
                                            imageCrossfade = false
                                        )
                                        Spacer(modifier = Modifier.width(profileGapAfterAvatar))
                                        Text(
                                            text = activeProfileName,
                                            color = if (isProfileFocused) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Start,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            } else {
                                BrandWordmark(
                                    contentDescription = stringResource(R.string.app_name),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(42.dp)
                                )
                            }
                        }
                    }

                    // Live TV fork: every page in one menu. Slimmer items, a thin line between
                    // Nuvio's pages and the Live TV pages, Settings kept at the bottom, and the
                    // list starts below the logo (scrolling if it ever doesn't fit) instead of
                    // being centred, which grew up into the logo as pages were added.
                    val renderItem: @Composable (DrawerItem) -> Unit = { item ->
                        key(item.route) {
                            Column {
                                if (item.sectionStart) {
                                    Box(
                                        Modifier
                                            .offset(x = NuvioTheme.spacing.md)
                                            .width(itemWidth)
                                            .padding(horizontal = 12.dp, vertical = 5.dp)
                                            .height(1.dp)
                                            .background(Color.White.copy(alpha = 0.14f))
                                    )
                                }
                                LegacySidebarButton(
                                    label = item.label,
                                    iconRes = item.iconRes,
                                    icon = item.icon,
                                    selected = selectedDrawerRoute == item.route,
                                    expanded = isExpanded,
                                    badge = item.badge,
                                    trailingIcon = null,
                                    onClick = {
                                        keyboardController?.hide()
                                        onNavigate(item.route)
                                        navigateToDrawerRoute(
                                            navController = navController,
                                            currentRoute = currentRoute,
                                            targetRoute = item.route
                                        )
                                        drawerState.setValue(DrawerValue.Closed)
                                        pendingContentFocusTransfer = currentRoute == item.route
                                    },
                                    modifier = Modifier.focusRequester(
                                        drawerItemFocusRequesters.getValue(item.route)
                                    )
                                        // Live TV fork: Up / Down go to the item above / below,
                                        // across the gap above Settings too (with fewer pages in
                                        // the menu, Down from the last one landed on the page).
                                        .focusProperties {
                                            val i = drawerItems.indexOfFirst { it.route == item.route }
                                            drawerItems.getOrNull(i + 1)?.let { n -> drawerItemFocusRequesters[n.route]?.let { down = it } }
                                            if (i > 0) drawerItems.getOrNull(i - 1)?.let { p -> drawerItemFocusRequesters[p.route]?.let { up = it } }
                                        }
                                        .width(itemWidth)
                                        .offset(x = NuvioTheme.spacing.md)
                                )
                            }
                        }
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxSize()
                            .padding(top = 92.dp, bottom = 8.dp)
                    ) {
                        // Shrinks a little to fit when the pages don't (Settings → Menu & Features).
                        val fitMenu = com.nuvio.tv.livetv.ui.LocalSideMenuFit.current
                        androidx.compose.foundation.layout.BoxWithConstraints(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            val room = maxHeight - 8.dp
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                                    // Room for the highlighted item, which grows a little.
                                    .padding(vertical = 4.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .shrinkToFit(fitMenu, room, 0f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    horizontalAlignment = Alignment.Start
                                ) {
                                    drawerItems.filter { !it.pinnedBottom }.forEach { renderItem(it) }
                                }
                            }
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalAlignment = Alignment.Start
                        ) {
                            drawerItems.filter { it.pinnedBottom }.forEach { renderItem(it) }
                        }
                    }
            }
        }
        }
    ) {
        // Applied per root destination (not on the NavHost container) so it only changes
        // with the collapse setting, never during a navigation transition.
        val rootContentInset by animateDpAsState(
            targetValue = if (sidebarCollapsed) {
                NuvioTheme.spacing.none
            } else {
                NuvioLayout.tokens.sidebarContentOffset
            },
            animationSpec = tween(NuvioMotion.tokens.durations.medium),
            label = "rootContentInset"
        )
        // Live TV fork pages keep the old rule: room for the menu only while it's showing.
        val forkPageInset by animateDpAsState(
            targetValue = if (showSidebar && !sidebarCollapsed) {
                NuvioLayout.tokens.sidebarContentOffset
            } else {
                NuvioTheme.spacing.none
            },
            animationSpec = tween(NuvioMotion.tokens.durations.medium),
            label = "forkPageInset"
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { keyEvent ->
                    // Long-press Back on a root route directly opens the sidebar,
                    // bypassing the "scroll row to start" BackHandler in home content.
                    if (keyEvent.key == Key.Back) {
                        if (
                            keyEvent.type == KeyEventType.KeyDown &&
                            showSidebar &&
                            drawerState.currentValue == DrawerValue.Closed &&
                            currentRoute in rootRoutes &&
                            // Live TV fork: in the guide and on Sports, holding Back returns to
                            // full screen (Sports opens the menu itself when nothing's playing).
                            currentRoute != Screen.LiveTv.route &&
                            currentRoute != Screen.Sports.route &&
                            keyEvent.nativeKeyEvent.isLongPress
                        ) {
                            if (!longPressBackHeld.value) {
                                longPressBackHeld.value = true
                                pendingSidebarFocusRequest = true
                                drawerState.setValue(DrawerValue.Open)
                            }
                            return@onPreviewKeyEvent true
                        }
                        if (longPressBackHeld.value) {
                            if (keyEvent.type == KeyEventType.KeyUp) longPressBackHeld.value = false
                            return@onPreviewKeyEvent true
                        }
                    }
                    false
                }
                .onKeyEvent { keyEvent ->
                    val openKey = if (isRtl) Key.DirectionRight else Key.DirectionLeft
                    if (
                        showSidebar &&
                        drawerState.currentValue == DrawerValue.Closed &&
                        keyEvent.type == KeyEventType.KeyDown &&
                        keyEvent.key == openKey
                    ) {
                        if (focusManager.moveFocus(if (isRtl) FocusDirection.Right else FocusDirection.Left)) {
                            true
                        } else {
                            pendingSidebarFocusRequest = true
                            drawerState.setValue(DrawerValue.Open)
                            true
                        }
                    } else {
                        false
                    }
                }
        ) {
            CompositionLocalProvider(
                LocalSidebarExpanded provides (drawerState.currentValue == DrawerValue.Open),
                LocalRootContentInset provides rootContentInset,
                LocalForkPageInset provides forkPageInset,
                LocalContentFocusRequester provides contentFocusRequester,
                LocalOpenSidebar provides {
                    pendingSidebarFocusRequest = true
                    drawerState.setValue(DrawerValue.Open)
                }
            ) {
                NuvioNavHost(
                    navController = navController,
                    startDestination = startDestination,
                    hideBuiltInHeaders = hideBuiltInHeaders,
                    discoverIsRoot = Screen.Discover.route in rootRoutes
                )
            }
        }
    }
}

@Composable
private fun LegacySidebarButton(
    label: String,
    iconRes: Int?,
    icon: ImageVector?,
    selected: Boolean,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    badge: Boolean = false,
    trailingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val itemShape = NuvioTheme.shapes.navItem
    val backgroundColor by animateColorAsState(
        targetValue = when {
            isFocused -> NuvioTheme.colors.FocusBackground
            expanded && selected -> NuvioTheme.colors.Secondary
            else -> Color.Transparent
        },
        label = "legacySidebarItemBackground"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            isFocused -> NuvioTheme.colors.TextPrimary
            expanded && selected -> NuvioTheme.colors.OnSecondary
            else -> NuvioTheme.colors.TextSecondary
        },
        label = "legacySidebarItemContent"
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            isFocused -> NuvioTheme.colors.TextPrimary
            expanded && selected -> NuvioTheme.colors.OnSecondary
            selected -> NuvioTheme.colors.Secondary
            !expanded -> NuvioTheme.colors.TextTertiary
            else -> NuvioTheme.colors.TextSecondary
        },
        label = "legacySidebarItemIconTint"
    )
    val selectedCollapsedIconBrush = if (selected && !expanded) {
        NuvioTheme.palette.accentBrush()
    } else {
        null
    }
    val itemScale by animateFloatAsState(
        targetValue = if (isFocused && expanded) 1.1f else 1f,
        animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.fast, easing = NuvioMotion.tokens.easings.standard),
        label = "legacySidebarItemScale"
    )

    Card(
        onClick = onClick,
        modifier = modifier
            // Live TV fork: slimmer items, so every page fits in the one menu.
            .height(42.dp)
            .graphicsLayer {
                scaleX = itemScale
                scaleY = itemScale
                transformOrigin = TransformOrigin.Center
            }
            .focusProperties { canFocus = expanded }
            .onFocusChanged { isFocused = it.hasFocus },
        colors = CardDefaults.colors(
            containerColor = backgroundColor,
            focusedContainerColor = backgroundColor,
        ),
        border = CardDefaults.border(
            border = androidx.tv.material3.Border.None,
            focusedBorder = androidx.tv.material3.Border(
                border = androidx.compose.foundation.BorderStroke(NuvioStrokes.tokens.thin, Color.Transparent),
                shape = itemShape
            )
        ),
        shape = CardDefaults.shape(shape = itemShape),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = label
                    role = Role.Tab
                    this.selected = selected
                }
        ) {
        DrawerItemIcon(
            iconRes = iconRes,
            icon = icon,
            tint = iconTint,
            brush = selectedCollapsedIconBrush,
            modifier = Modifier
                .size(NuvioComponents.tokens.sidebar.iconSize)
                .align(Alignment.CenterStart)
                .offset(x = 13.dp)
        )
        // Live TV fork: something is recording: a small red dot on the icon, like a badge.
        if (badge) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = 13.dp + NuvioComponents.tokens.sidebar.iconSize - 6.dp, y = (-9).dp)
                    .size(9.dp)
                    .background(Color(0xFFE53935), CircleShape)
            )
        }
        if (expanded) {
            // Live TV fork: every label the same size, small enough for all of them to fit (see
            // SidebarLabel).
            SidebarLabel(
                text = label,
                color = contentColor,
                textAlign = TextAlign.Start,
                key = label + if (trailingIcon != null) "|arrow" else "",
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 54.dp, end = if (trailingIcon != null) 44.dp else 14.dp)
            )
            // Live TV fork: the arrow on an entry that opens its own list.
            if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 14.dp)
                        .size(22.dp)
                )
            }
        }
    }
}
}

// Auto-collapse the floating pill back to icon-only when the user reveals
// its label (DPAD UP from content) and then leaves it idle. The DPAD DOWN
// path already collapses it instantly, this just covers the case where the
// user releases UP and walks away.
@Composable
private fun FloatingPillAutoCollapseEffect(
    showSidebar: Boolean,
    isFloatingPillIconOnly: Boolean,
    keepFloatingPillExpanded: Boolean,
    isSidebarExpanded: Boolean,
    pillExpandRequestCount: androidx.compose.runtime.IntState,
    onCollapse: () -> Unit
) {
    val requestCount = pillExpandRequestCount.intValue
    LaunchedEffect(isFloatingPillIconOnly, keepFloatingPillExpanded, showSidebar, isSidebarExpanded, requestCount) {
        if (!showSidebar || isFloatingPillIconOnly || keepFloatingPillExpanded || isSidebarExpanded) {
            return@LaunchedEffect
        }
        delay(SIDEBAR_AUTO_COLLAPSE_DELAY_MS)
        onCollapse()
    }
}

@Composable
private fun ModernSidebarScaffold(
    longPressBackHeld: MutableState<Boolean>,
    navController: NavHostController,
    startDestination: String,
    currentRoute: String?,
    rootRoutes: Set<String>,
    drawerItems: List<DrawerItem>,
    selectedDrawerRoute: String?,
    selectedDrawerItem: DrawerItem,
    sidebarCollapsed: Boolean,
    modernSidebarGlass: SidebarGlass,
    hideBuiltInHeaders: Boolean,
    activeProfileName: String,
    activeProfileColorHex: String,
    activeProfileAvatarImageUrl: String?,
    showProfileSelector: Boolean,
    onSwitchProfile: () -> Unit,
    onNavigate: (String) -> Unit,
    onExitApp: () -> Unit,
    onToggleLiveTvGroup: () -> Unit = {},
    onSidebarExpandedChange: (Boolean) -> Unit = {}
) {
    // Live TV fork: full screen now happens inside the Live TV screen (one video view that just
    // grows), which is one of the menu's pages, so the menu has to step aside for it.
    val liveTvFullscreen by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
    val showSidebar = currentRoute in rootRoutes && !liveTvFullscreen &&
        !com.nuvio.tv.livetv.ui.LiveTvFullscreen.pending
    val sidebarTokens = NuvioComponents.tokens.sidebar
    val collapsedSidebarWidth = if (sidebarCollapsed) NuvioTheme.spacing.none else sidebarTokens.collapsedWidth
    val openSidebarWidth = sidebarTokens.expandedWidth

    val focusManager = LocalFocusManager.current
    val isRtl = isRtlLayout()
    val contentFocusRequester = remember { FocusRequester() }
    val drawerItemFocusRequesters = rememberDrawerItemFocusRequesters(drawerItems)
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    var isSidebarExpanded by remember { mutableStateOf(false) }
    var sidebarCollapsePending by remember { mutableStateOf(false) }
    var pendingContentFocusTransfer by remember { mutableStateOf(false) }
    var pendingSidebarFocusRequest by remember { mutableStateOf(false) }
    var sidebarHasFocus by remember { mutableStateOf(false) }
    val focusedDrawerIndexState = remember { mutableIntStateOf(-1) }
    var isFloatingPillIconOnly by remember { mutableStateOf(false) }
    val pillExpandRequestCountState = remember { mutableIntStateOf(0) }
    val keepFloatingPillExpanded = false
    val keepSidebarFocusDuringCollapse =
        isSidebarExpanded || sidebarCollapsePending || pendingContentFocusTransfer
    val hasSidebarProfileItem = showProfileSelector && activeProfileName.isNotEmpty()
    val sidebarTopBoundaryIndex = if (hasSidebarProfileItem) drawerItems.size else 0

    LaunchedEffect(showSidebar) {
        if (!showSidebar) {
            isSidebarExpanded = false
            sidebarCollapsePending = false
            pendingContentFocusTransfer = false
            pendingSidebarFocusRequest = false
            isFloatingPillIconOnly = false
        }
    }

    // Collapse sidebar when navigating between root routes (e.g. Settings -> Home via Back)
    LaunchedEffect(currentRoute) {
        if (isSidebarExpanded && showSidebar) {
            sidebarCollapsePending = true
        }
    }

    LaunchedEffect(keepFloatingPillExpanded, showSidebar) {
        if (!showSidebar || keepFloatingPillExpanded) {
            isFloatingPillIconOnly = false
        }
    }

    // Expand pill label briefly after navigating to a different root route
    LaunchedEffect(selectedDrawerRoute) {
        if (showSidebar && !isSidebarExpanded) {
            isFloatingPillIconOnly = false
            pillExpandRequestCountState.intValue += 1
        }
    }

    BackHandler(enabled = currentRoute in rootRoutes && !isSidebarExpanded && !sidebarCollapsePending) {
        isSidebarExpanded = true
        sidebarCollapsePending = false
        pendingSidebarFocusRequest = true
    }

    BackHandler(enabled = currentRoute in rootRoutes && isSidebarExpanded && !sidebarCollapsePending) {
        if (longPressBackHeld.value) return@BackHandler
        onExitApp()
    }

    LaunchedEffect(sidebarCollapsePending, isSidebarExpanded, showSidebar) {
        if (!showSidebar || !sidebarCollapsePending) {
            return@LaunchedEffect
        }
        if (!isSidebarExpanded) {
            sidebarCollapsePending = false
            return@LaunchedEffect
        }
        delay(95L)
        isSidebarExpanded = false
        sidebarCollapsePending = false
    }

    FloatingPillAutoCollapseEffect(
        showSidebar = showSidebar,
        isFloatingPillIconOnly = isFloatingPillIconOnly,
        keepFloatingPillExpanded = keepFloatingPillExpanded,
        isSidebarExpanded = isSidebarExpanded,
        pillExpandRequestCount = pillExpandRequestCountState,
        onCollapse = { isFloatingPillIconOnly = true }
    )

    val sidebarVisible = showSidebar && (isSidebarExpanded || !sidebarCollapsed)
    val sidebarHazeState = remember { HazeState() }
    // Panel is always laid out at full expanded width; open/close is
    // purely a graphicsLayer transform (scale + alpha) so Compose never
    // re-layouts and haze doesn't re-render blur every frame.
    val sidebarWidth = if (sidebarVisible) openSidebarWidth else collapsedSidebarWidth
    val animationDuration = if (sidebarVisible) 400 else 300
    val animationEasing = if (sidebarVisible) FastOutSlowInEasing else FastOutLinearInEasing

    val sidebarSlideX = NuvioTheme.spacing.none
    // Slides the sidebar/pill in and out when moving between root and non-root routes.
    val sidebarPresenceState = animateFloatAsState(
        targetValue = if (showSidebar) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (showSidebar) NuvioMotion.tokens.durations.medium else 520,
            easing = FastOutSlowInEasing
        ),
        label = "sidebarPresence"
    )
    val sidebarHasPresence by remember { derivedStateOf { sidebarPresenceState.value > 0.01f } }
    val sidebarSurfaceAlphaState = animateFloatAsState(
        targetValue = if (isSidebarExpanded) 1f else 0f,
        animationSpec = tween(durationMillis = if (isSidebarExpanded) 280 else 200, easing = animationEasing),
        label = "sidebarSurfaceAlpha"
    )
    val modernSidebarBlurEnabled = modernSidebarGlass != SidebarGlass.NONE
    val shouldApplySidebarHaze = showSidebar && modernSidebarBlurEnabled
    val sidebarTransition = updateTransition(
        targetState = isSidebarExpanded,
        label = "sidebarTransition"
    )
    // Labels and icons are always at full size — the panel is rendered
    // complete and the open/close animation is purely graphicsLayer.
    val sidebarLabelAlpha = 1f
    val sidebarExpandProgressState = sidebarTransition.animateFloat(
        transitionSpec = {
            if (targetState) {
                tween(durationMillis = NuvioMotion.tokens.durations.sidebarPanelIn, easing = FastOutSlowInEasing)
            } else {
                tween(durationMillis = NuvioMotion.tokens.durations.sidebarPanelOut, easing = LinearOutSlowInEasing)
            }
        },
        label = "sidebarExpandProgress"
    ) { expanded ->
        if (expanded) 1f else 0f
    }

    // derivedStateOf prevents per-frame recomposition — only triggers when the boolean crosses the threshold
    val sidebarBlocksContentKeys by remember { derivedStateOf { sidebarExpandProgressState.value > 0.2f } }
    val sidebarShowExpandedPanel by remember { derivedStateOf { sidebarExpandProgressState.value > 0.01f } }
    val sidebarShowCollapsedPill by remember { derivedStateOf { sidebarExpandProgressState.value < 0.98f } }

    val sidebarIconScale = 1f
    val sidebarBloomScale = 1f
    val sidebarDeflateOffsetX = NuvioTheme.spacing.none
    val sidebarDeflateOffsetY = NuvioTheme.spacing.none

    // Live TV fork: back from the sidebar to Home, the Live TV row gets the highlight back only if
    // it had it when the sidebar opened (otherwise Nuvio returns to the row you were on).
    LaunchedEffect(isSidebarExpanded) {
        if (isSidebarExpanded) com.nuvio.tv.livetv.home.LiveTvHomeFocus.menuOpened()
        else if (currentRoute == Screen.Home.route) com.nuvio.tv.livetv.home.LiveTvHomeFocus.menuClosed()
        onSidebarExpandedChange(isSidebarExpanded)
    }

    // Live TV fork: Back in the Live TV list returns to the main menu.
    val liveTvListShowing = drawerItems.any { it.isGroup && it.groupOpen }
    BackHandler(enabled = currentRoute in rootRoutes && isSidebarExpanded && !sidebarCollapsePending && liveTvListShowing) {
        if (longPressBackHeld.value) return@BackHandler
        onToggleLiveTvGroup()
    }
    // Live TV fork: opening the Live TV list puts the highlight on its first page (or the one
    // you're on).
    var pendingLiveTvListFocus by remember { mutableStateOf(false) }
    LaunchedEffect(drawerItems, pendingLiveTvListFocus) {
        if (!pendingLiveTvListFocus) return@LaunchedEffect
        val pages = drawerItems.filter { it.isChild }
        if (pages.isEmpty()) return@LaunchedEffect
        val target = pages.firstOrNull { it.route == selectedDrawerRoute } ?: pages.first()
        repeat(2) { withFrameNanos { } }
        runCatching { drawerItemFocusRequesters[target.route]?.requestFocus() }
        pendingLiveTvListFocus = false
    }

    LaunchedEffect(isSidebarExpanded, sidebarCollapsePending, pendingContentFocusTransfer, showSidebar) {
        if (!showSidebar || !pendingContentFocusTransfer || isSidebarExpanded || sidebarCollapsePending) {
            return@LaunchedEffect
        }
        repeat(2) { withFrameNanos { } }
        runCatching { contentFocusRequester.requestFocus() }
        pendingContentFocusTransfer = false
    }

    LaunchedEffect(isSidebarExpanded, pendingSidebarFocusRequest, showSidebar, selectedDrawerRoute) {
        if (!showSidebar || !pendingSidebarFocusRequest || !isSidebarExpanded) {
            return@LaunchedEffect
        }
        val targetRoute = selectedDrawerRoute ?: drawerItems.firstOrNull()?.route ?: run {
            pendingSidebarFocusRequest = false
            return@LaunchedEffect
        }
        val requester = drawerItemFocusRequesters[targetRoute] ?: run {
            pendingSidebarFocusRequest = false
            return@LaunchedEffect
        }
        repeat(2) { withFrameNanos { } }
        runCatching { requester.requestFocus() }
        pendingSidebarFocusRequest = false
    }

    SidebarFocusRecoveryEffect(
        drawerItems = drawerItems,
        selectedDrawerRoute = selectedDrawerRoute,
        drawerItemFocusRequesters = drawerItemFocusRequesters,
        sidebarOwnsFocus = showSidebar && isSidebarExpanded && !sidebarCollapsePending,
        sidebarHasFocus = sidebarHasFocus
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { keyEvent ->
                // Consume all Back key events after long-press until released,
                // preventing the exit-app BackHandler from firing during the hold.
                if (longPressBackHeld.value && keyEvent.key == Key.Back) {
                    if (keyEvent.type == KeyEventType.KeyUp) longPressBackHeld.value = false
                    return@onPreviewKeyEvent true
                }
                false
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (shouldApplySidebarHaze) Modifier.hazeSource(state = sidebarHazeState)
                    else Modifier
                )
                .onPreviewKeyEvent { keyEvent ->
                    // Long-press Back on a root route directly opens the sidebar,
                    // bypassing the "scroll row to start" BackHandler in home content.
                    if (keyEvent.key == Key.Back) {
                        if (
                            keyEvent.type == KeyEventType.KeyDown &&
                            showSidebar &&
                            !isSidebarExpanded &&
                            !sidebarCollapsePending &&
                            currentRoute in rootRoutes &&
                            // Live TV fork: in the guide and on Sports, holding Back returns to
                            // full screen (Sports opens the menu itself when nothing's playing).
                            currentRoute != Screen.LiveTv.route &&
                            currentRoute != Screen.Sports.route &&
                            keyEvent.nativeKeyEvent.isLongPress
                        ) {
                            if (!longPressBackHeld.value) {
                                longPressBackHeld.value = true
                                isSidebarExpanded = true
                                sidebarCollapsePending = false
                                pendingSidebarFocusRequest = true
                            }
                            return@onPreviewKeyEvent true
                        }
                        if (longPressBackHeld.value) {
                            if (keyEvent.type == KeyEventType.KeyUp) longPressBackHeld.value = false
                            return@onPreviewKeyEvent true
                        }
                    }
                    if (
                        isSidebarExpanded &&
                        !sidebarCollapsePending &&
                        sidebarBlocksContentKeys &&
                        keyEvent.type == KeyEventType.KeyDown &&
                        isBlockedContentKey(keyEvent.key)
                    ) {
                        true
                    } else {
                        false
                    }
                }
                .onKeyEvent { keyEvent ->
                    if (showSidebar && !isSidebarExpanded && keyEvent.type == KeyEventType.KeyDown) {
                        if (!keepFloatingPillExpanded) {
                            when (keyEvent.key) {
                                Key.DirectionDown -> isFloatingPillIconOnly = true
                                Key.DirectionUp -> {
                                    isFloatingPillIconOnly = false
                                    pillExpandRequestCountState.intValue += 1
                                }
                                else -> Unit
                            }
                        }
                        val openKey = if (isRtl) Key.DirectionRight else Key.DirectionLeft
                        if (keyEvent.key == openKey) {
                            if (focusManager.moveFocus(if (isRtl) FocusDirection.Right else FocusDirection.Left)) {
                                true
                            } else {
                                isSidebarExpanded = true
                                sidebarCollapsePending = false
                                pendingSidebarFocusRequest = true
                                true
                            }
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                }
        ) {
            CompositionLocalProvider(
                LocalSidebarExpanded provides isSidebarExpanded,
                LocalContentFocusRequester provides contentFocusRequester,
                LocalOpenSidebar provides {
                    isSidebarExpanded = true
                    sidebarCollapsePending = false
                    pendingSidebarFocusRequest = true
                }
            ) {
                NuvioNavHost(
                    navController = navController,
                    startDestination = startDestination,
                    hideBuiltInHeaders = hideBuiltInHeaders
                )
            }
        }

        if ((showSidebar && (sidebarVisible || sidebarShowExpandedPanel)) || sidebarHasPresence) {
            val panelShape = remember(sidebarTokens.panelRadius) {
                RoundedCornerShape(sidebarTokens.panelRadius)
            }
            val showExpandedPanel = isSidebarExpanded || sidebarShowExpandedPanel

            if (showSidebar && (sidebarVisible || sidebarShowExpandedPanel)) Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .width(openSidebarWidth)
                    .padding(start = NuvioTheme.spacing.lg - NuvioTheme.spacing.xxs, top = NuvioTheme.spacing.lg, bottom = NuvioTheme.spacing.md, end = NuvioTheme.spacing.sm)
                    .graphicsLayer {
                        val progress = sidebarExpandProgressState.value
                        alpha = sidebarSurfaceAlphaState.value
                        val s = 0.92f + 0.08f * progress
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(0f, 0f)
                    }
                    .selectableGroup()
                    .onFocusChanged { sidebarHasFocus = it.hasFocus }
                    .onPreviewKeyEvent { keyEvent ->
                        if (!isSidebarExpanded || keyEvent.type != KeyEventType.KeyDown) {
                            return@onPreviewKeyEvent false
                        }
                        val focusedDrawerIndex = focusedDrawerIndexState.intValue
                        when (keyEvent.key) {
                            Key.DirectionUp -> {
                                if (focusedDrawerIndex == sidebarTopBoundaryIndex) {
                                    true
                                } else if (focusedDrawerIndex in 1..drawerItems.lastIndex) {
                                    // Live TV fork: straight to the item above (across the gap
                                    // above Settings, too).
                                    val prev = drawerItems[focusedDrawerIndex - 1].route
                                    val requester = drawerItemFocusRequesters[prev]
                                    if (requester == null || !requester.tryRequestFocus()) {
                                        focusManager.moveFocus(FocusDirection.Up)
                                    }
                                    true
                                } else {
                                    // Move focus within the sidebar; consume unconditionally
                                    // so focus never escapes into the content behind.
                                    focusManager.moveFocus(FocusDirection.Up)
                                    true
                                }
                            }

                            Key.DirectionDown -> {
                                if (focusedDrawerIndex == drawerItems.lastIndex) {
                                    // Already at the bottom drawer item — stay put.
                                    true
                                } else if (focusedDrawerIndex == drawerItems.size && hasSidebarProfileItem) {
                                    // Profile → first drawer item: skip moveFocus (the
                                    // Spacer gap causes it to land in content) and
                                    // request the first drawer item directly.
                                    drawerItems.firstOrNull()?.route?.let { route ->
                                        drawerItemFocusRequesters[route]?.requestFocus()
                                    }
                                    true
                                } else if (focusedDrawerIndex in 0 until drawerItems.lastIndex) {
                                    // Live TV fork: straight to the next item. Settings sits at
                                    // the bottom after a gap; with fewer pages in the menu (no On
                                    // Demand or Recordings) the gap is big enough that moving
                                    // focus "down" landed on the page behind instead.
                                    val next = drawerItems[focusedDrawerIndex + 1].route
                                    val requester = drawerItemFocusRequesters[next]
                                    if (requester == null || !requester.tryRequestFocus()) {
                                        focusManager.moveFocus(FocusDirection.Down)
                                    }
                                    true
                                } else {
                                    focusManager.moveFocus(FocusDirection.Down)
                                    true
                                }
                            }

                            Key.DirectionRight, Key.DirectionLeft -> {
                                val collapseKey = if (isRtl) Key.DirectionLeft else Key.DirectionRight
                                if (keyEvent.key == collapseKey) {
                                    pendingContentFocusTransfer = false
                                    sidebarCollapsePending = true
                                    true
                                } else {
                                    false
                                }
                            }

                            else -> false
                        }
                    }
            ) {
                if (showExpandedPanel) {
                    ModernSidebarBlurPanel(
                        drawerItems = drawerItems,
                        selectedDrawerRoute = selectedDrawerRoute,
                        keepSidebarFocusDuringCollapse = keepSidebarFocusDuringCollapse,
                        sidebarLabelAlpha = sidebarLabelAlpha,
                        sidebarIconScale = sidebarIconScale,
                        sidebarExpandProgressState = sidebarExpandProgressState,
                        glass = modernSidebarGlass,
                        sidebarHazeState = sidebarHazeState,
                        panelShape = panelShape,
                        drawerItemFocusRequesters = drawerItemFocusRequesters,
                        onDrawerItemFocused = { focusedDrawerIndexState.intValue = it },
                        onDrawerItemClick = click@{ targetRoute ->
                            // Live TV fork: Live TV opens its list; its "‹ Live TV" row goes back.
                            if (targetRoute == LIVE_TV_GROUP_ROUTE) {
                                if (drawerItems.none { it.isGroup && it.groupOpen }) pendingLiveTvListFocus = true
                                onToggleLiveTvGroup()
                                return@click
                            }
                            keyboardController?.hide()
                            onNavigate(targetRoute)
                            navigateToDrawerRoute(
                                navController = navController,
                                currentRoute = currentRoute,
                                targetRoute = targetRoute
                            )
                            pendingSidebarFocusRequest = false
                            isSidebarExpanded = false
                            sidebarCollapsePending = false
                            pendingContentFocusTransfer = currentRoute == targetRoute
                        },
                        activeProfileName = activeProfileName,
                        activeProfileColorHex = activeProfileColorHex,
                        activeProfileAvatarImageUrl = activeProfileAvatarImageUrl,
                        showProfileSelector = showProfileSelector,
                        onSwitchProfile = onSwitchProfile
                    )
                }
            }

            if (
                !sidebarCollapsed &&
                sidebarShowCollapsedPill &&
                selectedDrawerRoute != Screen.Search.route
            ) {
                CollapsedSidebarPill(
                    label = selectedDrawerItem.pillLabel ?: selectedDrawerItem.label,
                    iconRes = selectedDrawerItem.iconRes,
                    // Live TV fork: the Guide page shows as "Live TV" in the pill.
                    icon = if (selectedDrawerItem.route == Screen.LiveTv.route) Icons.Default.LiveTv else selectedDrawerItem.icon,
                    iconOnly = isFloatingPillIconOnly && !keepFloatingPillExpanded,
                    glass = modernSidebarGlass,
                    hazeState = if (modernSidebarBlurEnabled) sidebarHazeState else null,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset {
                            IntOffset(
                                (NuvioTheme.spacing.lg - NuvioTheme.spacing.xxs).roundToPx(),
                                (NuvioTheme.spacing.lg + sidebarDeflateOffsetY).roundToPx()
                            )
                        }
                        .graphicsLayer {
                            val progress = sidebarExpandProgressState.value
                            val presence = sidebarPresenceState.value
                            alpha = (1f - progress) * presence
                            translationX = -(1f - presence) * 80.dp.toPx()
                            val s = 0.9f + (0.1f * (1f - progress))
                            scaleX = s
                            scaleY = s
                            transformOrigin = TransformOrigin(0f, 0f)
                        },
                    onExpand = {
                        isSidebarExpanded = true
                        sidebarCollapsePending = false
                        pendingSidebarFocusRequest = true
                    }
                )
            }
        }
    }
}

@Composable
private fun CollapsedSidebarPill(
    label: String,
    iconRes: Int?,
    icon: ImageVector?,
    iconOnly: Boolean,
    glass: SidebarGlass,
    hazeState: HazeState? = null,
    modifier: Modifier = Modifier,
    onExpand: () -> Unit
) {
    val pillShape = RoundedCornerShape(NuvioRadii.tokens.full)
    val colors = NuvioTheme.colors
    val bgElevated = colors.BackgroundElevated
    val bgCard = colors.BackgroundCard
    val borderBase = colors.Border
    val mediaColors = colors.media
    val blurEnabled = glass != SidebarGlass.NONE
    val pillColor = sidebarGlassColor(glass, Color(0xFF1C1C1E).copy(alpha = if (blurEnabled) 0.65f else 0.96f))
    val pillBackgroundBrush = remember(pillColor) { Brush.verticalGradient(listOf(pillColor, pillColor)) }
    val behindGlass = colors.Background

    // Live TV fork: the redesigned Live TV / Sports top bars start after the pill, so they need its real edge.
    val pillRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            // Hidden for full screen: keep the measurements, so the screen under it doesn't shift when it returns.
            if (!com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.value && !com.nuvio.tv.livetv.ui.LiveTvFullscreen.pending) {
                com.nuvio.tv.livetv.mui.NavChrome.pillEndPx.intValue = 0
                com.nuvio.tv.livetv.mui.NavChrome.pillBottomPx.intValue = 0
                com.nuvio.tv.livetv.mui.NavChrome.pillCenterYPx.intValue = 0
            }
        }
    }
    Row(
        modifier = modifier
            .focusProperties { canFocus = false }
            .onGloballyPositioned { c ->
                val b = c.boundsInRoot()
                val rootW = c.findRootCoordinates().size.width
                // Measured from the start edge (the left in LTR, the right in RTL).
                com.nuvio.tv.livetv.mui.NavChrome.pillEndPx.intValue =
                    (if (pillRtl) rootW - b.left else b.right).roundToInt()
                com.nuvio.tv.livetv.mui.NavChrome.pillBottomPx.intValue = b.bottom.roundToInt()
                com.nuvio.tv.livetv.mui.NavChrome.pillCenterYPx.intValue = ((b.top + b.bottom) / 2f).roundToInt()
            }
            .clickable(onClick = onExpand)
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .padding(horizontal = NuvioTheme.spacing.hairline, vertical = NuvioTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .height(NuvioTheme.sizes.player.control)
                .clip(pillShape)
                .then(
                    if (blurEnabled && hazeState != null) {
                        Modifier.hazeEffect(state = hazeState) {
                            blurRadius = 24.dp
                            inputScale = HazeInputScale.Fixed(0.66f)
                            applySidebarGlass(glass, behindGlass)
                        }
                    } else {
                        Modifier
                    }
                )
                .background(brush = pillBackgroundBrush, shape = pillShape)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .padding(start = 5.dp, end = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(NuvioTheme.sizes.sidebar.leadingVisual),
                    contentAlignment = Alignment.Center
                ) {
                    DrawerItemIcon(
                        iconRes = iconRes,
                        icon = icon,
                        tint = NuvioTheme.colors.text.onOverlay,
                        modifier = Modifier
                            .size(NuvioTheme.sizes.sidebar.leadingVisual - NuvioTheme.spacing.md)
                            .offset(y = (-0.5).dp)
                    )
                }

                AnimatedVisibility(
                    visible = !iconOnly,
                    enter = expandHorizontally(
                            animationSpec = tween(NuvioMotion.tokens.durations.fast, easing = FastOutSlowInEasing),
                            expandFrom = Alignment.Start,
                            clip = true
                        ),
                    exit = shrinkHorizontally(
                            animationSpec = tween(NuvioMotion.tokens.durations.fast, easing = FastOutSlowInEasing),
                            shrinkTowards = Alignment.Start,
                            clip = true
                        )
                ) {
                    Text(
                        text = label,
                        color = NuvioTheme.colors.text.onOverlay,
                        style = androidx.tv.material3.MaterialTheme.typography.titleLarge.copy(
                            lineHeight = 30.sp
                        ),
                        modifier = Modifier
                            .padding(start = 9.dp, end = NuvioTheme.spacing.md - 5.dp)
                            .offset(y = (-0.5).dp),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun navigateToDrawerRoute(
    navController: NavHostController,
    currentRoute: String?,
    targetRoute: String
) {
    // Live TV fork: Search picked from the side menu always shows everything, even when the
    // search screen on top was opened from the guide or On Demand (their limited scope).
    if (targetRoute == Screen.Search.route) {
        com.nuvio.tv.livetv.ui.LiveTvSearchBridge.origin.value = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.HOME
    }
    if (currentRoute == targetRoute) {
        if (targetRoute == Screen.Home.route) {
            // Scroll Home to top by clearing saved focus/scroll state on the ViewModel.
            val homeEntry = try {
                navController.getBackStackEntry(Screen.Home.route)
            } catch (_: IllegalArgumentException) {
                // "home" not yet on the back stack (e.g. nav graph not fully initialized).
                return
            }
            val homeViewModel = androidx.lifecycle.ViewModelProvider(homeEntry)[com.nuvio.tv.ui.screens.home.HomeViewModel::class.java]
            homeViewModel.requestScrollToTop()
        }
        return
    }
    // Live TV fork: leaving from a search that was opened on top of a page (On Demand, the guide) puts the search
    // away first. The menu saves the page's whole stack, so the search would otherwise come back with the page
    // instead of the page itself.
    if (currentRoute == Screen.Search.route) {
        navController.popBackStack(Screen.Search.route, inclusive = true)
    }
    // The same for NuTube and Music opened on top of another page (a saved video or song from Downloads, Integrations
    // from Settings): otherwise that page would come back showing NuTube or Music the next time it's picked. Opened
    // from the menu (straight above the start page) they keep their saved state as before.
    if (currentRoute == Screen.Videos.route || currentRoute == Screen.Music.route) {
        val below = navController.previousBackStackEntry?.destination?.id
        if (below != null && below != navController.graph.startDestinationId) {
            navController.popBackStack(currentRoute, inclusive = true)
        }
    }
    try {
        navController.navigate(targetRoute) {
            popUpTo(navController.graph.startDestinationId) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    } catch (e: IllegalArgumentException) {
        Log.w("NuvioNavigation", "Route not found in nav graph: $targetRoute", e)
    }
}

private fun isBlockedContentKey(key: Key): Boolean {
    return key == Key.DirectionUp ||
        key == Key.DirectionDown ||
        key == Key.DirectionLeft ||
        key == Key.DirectionRight ||
        key == Key.DirectionCenter ||
        key == Key.Enter
}

@Composable
private fun DrawerItemIcon(
    iconRes: Int?,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    tint: Color = androidx.tv.material3.LocalContentColor.current,
    brush: Brush? = null
) {
    val iconModifier = if (brush == null) {
        modifier
    } else {
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                onDrawWithContent {
                    drawContent()
                    drawRect(brush = brush, blendMode = BlendMode.SrcIn)
                }
            }
    }
    val iconTint = if (brush == null) tint else Color.White
    when {
        icon != null -> Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = iconModifier
        )

        iconRes != null -> Icon(
            painter = rememberRawSvgPainter(iconRes),
            contentDescription = null,
            tint = iconTint,
            modifier = iconModifier
        )
    }
}

@Composable
internal fun StartupSplashOverlay(
    showSplash: Boolean,
    startupDestination: StartupDestination,
    splashBackground: SplashBackground,
    intro: LaunchAnimationState? = null,
    onSplashHidden: () -> Unit
) {
    val animatedSplashAlpha = animateFloatAsState(
        targetValue = if (showSplash) 1f else 0f,
        animationSpec = tween(if (showSplash) 0 else 400),
        label = "startupSplashAlpha"
    )
    val splashVisible by remember(showSplash) {
        derivedStateOf { showSplash || animatedSplashAlpha.value > 0f }
    }
    LaunchedEffect(splashVisible, showSplash, startupDestination) {
        if (!splashVisible && !showSplash && startupDestination != StartupDestination.ProfileSelection) {
            onSplashHidden()
        }
    }
    if (splashVisible) {
        val modifier = Modifier.graphicsLayer {
            alpha = if (showSplash) 1f else animatedSplashAlpha.value
        }
        val initialLaunch = remember { intro?.playing == true }
        if (initialLaunch && intro != null) {
            // Live TV fork: the intro stays on its last frame (with the loading spinner) until the
            // app is ready, then fades straight into it; no second "Nuvio + IPTV" splash after it.
            LaunchAnimation(intro, fadingOut = !showSplash, modifier = modifier)
            return
        }
        com.nuvio.tv.ui.components.StartupSplashScreen(
            profileColorHex = splashBackground.profileColorHex,
            profileBackgroundUrl = splashBackground.backgroundUrl,
            backgroundCacheKey = splashBackground.backgroundCacheKey,
            skipGradient = splashBackground.skipGradient,
            brandWordmarkRes = splashBackground.brandWordmarkRes,
            modifier = modifier
        )
    }
}

object LocaleCache {
    const val UNSET = "__UNSET__"

    @Volatile
    var localeTag: String = UNSET
}
