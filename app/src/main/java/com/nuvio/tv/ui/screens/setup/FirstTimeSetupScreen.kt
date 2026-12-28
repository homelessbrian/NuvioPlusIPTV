package com.nuvio.tv.ui.screens.setup

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.LiveTvSettingsViewModel
import com.nuvio.tv.ui.screens.addon.AddonManagerViewModel
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.DebridSettingsViewModel
import com.nuvio.tv.ui.screens.settings.MdbListTrackerViewModel
import com.nuvio.tv.ui.screens.settings.MediaServersViewModel
import com.nuvio.tv.ui.screens.settings.SimklConnectionMode
import com.nuvio.tv.ui.screens.settings.SimklSettingsViewModel
import com.nuvio.tv.ui.screens.settings.TraktConnectionMode
import com.nuvio.tv.ui.screens.settings.TraktViewModel
import com.nuvio.tv.ui.screens.settings.UsenetSourcesViewModel

/** What first-time setup offers, in the order of the page. */
internal enum class SetupService(@StringRes val title: Int, @StringRes val text: Int, val icon: ImageVector) {
    IPTV(R.string.setup_iptv, R.string.setup_iptv_text, SetupLook.Iptv),
    ADDONS(R.string.iptv_sports_source_filter_addons, R.string.setup_addons_text, SetupLook.Addons),
    DEBRID(R.string.setup_debrid, R.string.setup_debrid_text, SetupLook.Debrid),
    SERVER(R.string.setup_server, R.string.setup_server_text, SetupLook.Server),
    NUTUBE(R.string.media_videos_enabled, R.string.setup_nutube_text, SetupLook.NuTube),
    MUSIC(R.string.media_music_enabled, R.string.setup_music_text, SetupLook.Music),
    TRACKING(R.string.settings_tracking_title, R.string.setup_tracking_text, SetupLook.Tracking),
    USENET(R.string.setup_usenet, R.string.setup_usenet_text, SetupLook.Usenet)
}

/**
 * First-time setup, straight after the sign-in: one page with every service, each set up in its own step and saved as
 * it connects, so leaving halfway loses nothing. A TV or an account that is already set up goes on without seeing it.
 * [onDone] gets true when the choices were shown.
 */
@Composable
fun FirstTimeSetupScreen(onDone: (chosen: Boolean) -> Unit, viewModel: SetupViewModel = hiltViewModel()) {
    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(phase) { if (phase == SetupPhase.DONE) done(false) }
    SetupPage {
        when (phase) {
            SetupPhase.STARTING, SetupPhase.DONE -> Unit
            SetupPhase.CHECKING -> SetupWait(null, stringResource(R.string.setup_checking))
            SetupPhase.WELCOME_BACK ->
                SetupWait(stringResource(R.string.setup_welcome_back), stringResource(R.string.setup_bringing_back))
            SetupPhase.CHOOSING -> SetupChoices(viewModel) { done(true) }
        }
    }
}

@Composable
private fun BoxScope.SetupWait(title: String?, text: String) {
    Column(
        modifier = Modifier.align(Alignment.Center),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        Wordmark(415, 84)
        Spacer(Modifier.height(1.dp))
        if (title != null) SetupText(title, 34, color = SetupLook.Text, bold = true)
        SetupText(text, 19)
        val across by rememberInfiniteTransition(label = "setup").animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_300, easing = LinearEasing), RepeatMode.Restart),
            label = "setup"
        )
        val bar = RoundedCornerShape(3.dp)
        Box(Modifier.width(280.dp).height(6.dp).clip(bar).background(SetupLook.Button)) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = size.width * across }.background(SetupLook.LogoAcross, bar))
        }
    }
}

@Composable
internal fun Wordmark(width: Int, height: Int, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.livetv_wordmark_iptv),
        contentDescription = stringResource(R.string.app_name),
        modifier = modifier.size(width.dp, height.dp)
    )
}

/** Keeps the services' models for as long as setup is on screen, not for as long as the app is open. */
internal class SetupModels : ViewModel() {
    val store = ViewModelStore()
    override fun onCleared() = store.clear()
}

@Composable
private fun rememberSetupOwner(): ViewModelStoreOwner {
    val host = checkNotNull(LocalViewModelStoreOwner.current)
    val factoryHost = host as HasDefaultViewModelProviderFactory
    val models: SetupModels = viewModel()
    val activity = LocalActivity.current
    DisposableEffect(models) {
        onDispose { if (activity?.isChangingConfigurations != true) models.store.clear() }
    }
    return remember(models) {
        object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore: ViewModelStore get() = models.store
            override val defaultViewModelProviderFactory: ViewModelProvider.Factory
                get() = factoryHost.defaultViewModelProviderFactory
            override val defaultViewModelCreationExtras: CreationExtras
                get() = factoryHost.defaultViewModelCreationExtras
        }
    }
}

/** What a tile says about its service; [done] once it's ready to use. */
private class SetupTagText(val text: String, val done: Boolean)

@Composable
private fun SetupChoices(setup: SetupViewModel, onLeave: () -> Unit) {
    // The app's own model: a playlist added here goes on loading after setup.
    val live: LiveTvSettingsViewModel = hiltViewModel()
    val owner = rememberSetupOwner()
    val addons: AddonManagerViewModel = hiltViewModel(owner)
    val debrid: DebridSettingsViewModel = hiltViewModel(owner)
    val servers: MediaServersViewModel = hiltViewModel(owner)
    val trakt: TraktViewModel = hiltViewModel(owner)
    val simkl: SimklSettingsViewModel = hiltViewModel(owner)
    val mdbList: MdbListTrackerViewModel = hiltViewModel(owner)
    val usenet: UsenetSourcesViewModel = hiltViewModel(owner)

    val playlists by live.playlists.collectAsStateWithLifecycle()
    val status by live.status.collectAsStateWithLifecycle()
    val settings by live.settings.collectAsStateWithLifecycle()
    val addonCount by setup.addonCount.collectAsStateWithLifecycle()
    val debridState by debrid.uiState.collectAsStateWithLifecycle()
    val serverState by servers.uiState.collectAsStateWithLifecycle()
    val traktState by trakt.uiState.collectAsStateWithLifecycle()
    val simklState by simkl.uiState.collectAsStateWithLifecycle()
    val mdbListState by mdbList.uiState.collectAsStateWithLifecycle()
    val usenetState by usenet.uiState.collectAsStateWithLifecycle()

    val connected = stringResource(R.string.iptv_settings_connected)
    val added = stringResource(R.string.iptv_addon_pick_added)
    val on = stringResource(R.string.mui7_on)
    val loading = stringResource(R.string.setup_tag_loading)
    val check = stringResource(R.string.setup_tag_check)
    fun ready(yes: Boolean, text: String): SetupTagText? = if (yes) SetupTagText(text, done = true) else null
    val iptvTag = when {
        playlists.isEmpty() -> null
        playlists.any { it.neverLoaded } -> SetupTagText(check, done = false)
        playlists.any { it.liveEnabled && (it.lastUpdatedMs == 0L || (it.channelCount == 0 && status.loading)) } ->
            SetupTagText(loading, done = false)
        else -> SetupTagText(connected, done = true)
    }
    val tracking = traktState.mode == TraktConnectionMode.CONNECTED ||
        simklState.mode == SimklConnectionMode.CONNECTED || mdbListState.isConnected
    val tags: Map<SetupService, SetupTagText?> = mapOf(
        SetupService.IPTV to iptvTag,
        SetupService.ADDONS to ready(addonCount > 0, added),
        SetupService.DEBRID to ready(debridServices().any { debridState.apiKeyFor(it.id).isNotBlank() }, connected),
        SetupService.SERVER to ready(serverState.connections.isNotEmpty(), connected),
        SetupService.NUTUBE to ready(settings.videosEnabled, on),
        SetupService.MUSIC to ready(settings.musicEnabled, on),
        SetupService.TRACKING to ready(tracking, connected),
        SetupService.USENET to ready(usenetState.configuration.configured, connected)
    )

    var shown by rememberSaveable { mutableStateOf<SetupService?>(null) }
    var last by rememberSaveable { mutableStateOf<SetupService?>(null) }
    val step = shown
    if (step == null) {
        SetupHub(tags, last, onOpen = {
            setup.begin()
            last = it
            shown = it
        }, onLeave = onLeave)
        return
    }
    val back: () -> Unit = { shown = null }
    BackHandler(onBack = back)
    when (step) {
        SetupService.IPTV -> IptvStep(live, back)
        SetupService.ADDONS -> AddonsStep(addons, addonCount, back)
        SetupService.DEBRID -> DebridStep(debrid, back)
        SetupService.SERVER -> ServerStep(servers, back)
        SetupService.NUTUBE -> GoogleStep(music = false, on = settings.videosEnabled, onSwitch = setup::setNuTube, profile = setup.profile, onBack = back)
        SetupService.MUSIC -> GoogleStep(music = true, on = settings.musicEnabled, onSwitch = setup::setMusic, profile = setup.profile, onBack = back)
        SetupService.TRACKING -> TrackingStep(trakt, simkl, mdbList, back)
        SetupService.USENET -> UsenetStep(usenet, back)
    }
}

@Composable
private fun SetupHub(
    tags: Map<SetupService, SetupTagText?>,
    last: SetupService?,
    onOpen: (SetupService) -> Unit,
    onLeave: () -> Unit
) {
    val anySetUp = tags.values.any { it != null }
    val tiles = remember { SetupService.entries.associateWith { FocusRequester() } }
    val leave = remember { FocusRequester() }
    // Back from a step that worked: on Continue. From one that was left: on its tile again. What was just connected can
    // take a moment to show here, so this runs again once it does.
    val worked = last != null && tags[last] != null
    LaunchedEffect(worked) {
        (if (worked) leave else tiles.getValue(last ?: SetupService.IPTV)).requestFocusAfterFrames()
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(start = 64.dp, end = 64.dp, top = 36.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Wordmark(287, 58, Modifier.padding(bottom = 8.dp))
            SetupText(stringResource(R.string.setup_title), 34, color = SetupLook.Text, bold = true, maxLines = 1)
            SetupText(stringResource(R.string.setup_subtitle), 18, maxLines = 2, align = TextAlign.Center)
        }
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            SetupService.entries.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    row.forEach { service ->
                        SetupTile(service, tags[service], Modifier.weight(1f).focusRequester(tiles.getValue(service))) { onOpen(service) }
                    }
                }
            }
        }
        SetupButton(
            text = stringResource(if (anySetUp) R.string.auth_qr_continue else R.string.setup_skip),
            onClick = onLeave,
            modifier = Modifier.focusRequester(leave)
        )
    }
}

@Composable
private fun SetupTile(service: SetupService, tag: SetupTagText?, modifier: Modifier, onClick: () -> Unit) {
    SetupCardButton(onClick = onClick, modifier = modifier.height(170.dp)) {
        Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Image(rememberVectorPainter(service.icon), contentDescription = null, modifier = Modifier.size(30.dp))
                if (tag != null) SetupTag(tag.text, tag.done)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SetupText(stringResource(service.title), 21, color = SetupLook.Text, bold = true, maxLines = 1)
                SetupText(stringResource(service.text), 15, maxLines = 2)
            }
        }
    }
}

/** One service's page: its icon and what it's for on top, [content] side by side, and the button back to the choices. */
@Composable
internal fun SetupStepPage(
    service: SetupService,
    title: String,
    subtitle: String,
    /** Something was set up, so the button says Done. */
    done: Boolean,
    onBack: () -> Unit,
    backFocus: FocusRequester? = null,
    buttons: @Composable RowScope.() -> Unit = {},
    content: @Composable RowScope.() -> Unit
) {
    // The mark behind it is fainter here, so what has to be read stands out.
    Box(Modifier.fillMaxSize().background(SetupLook.Background.copy(alpha = 0.47f)))
    Column(Modifier.fillMaxSize().padding(start = 64.dp, end = 64.dp, top = 48.dp, bottom = 36.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(rememberVectorPainter(service.icon), contentDescription = null, modifier = Modifier.size(40.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SetupText(title, 34, color = SetupLook.Text, bold = true, maxLines = 1)
                SetupText(subtitle, 18, maxLines = 1)
            }
            Wordmark(168, 34)
        }
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            content = content
        )
        Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            buttons()
            SetupButton(
                text = stringResource(if (done) R.string.iptv_settings_done else R.string.action_back),
                onClick = onBack,
                modifier = if (backFocus != null) Modifier.focusRequester(backFocus) else Modifier
            )
        }
    }
}

/** One of several services in a step; [picked] is the one shown beside the list. */
@Composable
internal fun SetupOption(
    name: String,
    text: String,
    picked: Boolean,
    connected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    SetupCardButton(onClick = onClick, modifier = modifier.fillMaxWidth(), picked = picked, corner = 14) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 15.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SetupText(name, 20, color = SetupLook.Text, bold = true, maxLines = 1)
                SetupText(text, 15, maxLines = 2)
            }
            if (connected) SetupTag(stringResource(R.string.iptv_settings_connected), done = true)
        }
    }
}

internal val stepPanelHeight = Modifier.fillMaxHeight()
