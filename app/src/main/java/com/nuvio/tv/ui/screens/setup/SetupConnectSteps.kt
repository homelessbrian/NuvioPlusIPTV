package com.nuvio.tv.ui.screens.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DebridProvider
import com.nuvio.tv.core.debrid.DebridProviders
import com.nuvio.tv.core.usenet.DEFAULT_API_PATH
import com.nuvio.tv.core.usenet.ProviderTestResult
import com.nuvio.tv.core.usenet.UsenetIndexer
import com.nuvio.tv.core.usenet.UsenetProvider
import com.nuvio.tv.core.usenet.messageRes
import com.nuvio.tv.data.mediaserver.ServerProvider
import com.nuvio.tv.data.mediaserver.plex.PlexAccountClient
import com.nuvio.tv.ui.screens.addon.QrCodeOverlay
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.BuiltInUsenetNoticeDialog
import com.nuvio.tv.ui.screens.settings.DebridSettingsViewModel
import com.nuvio.tv.ui.screens.settings.MdbListTrackerViewModel
import com.nuvio.tv.ui.screens.settings.MediaServersViewModel
import com.nuvio.tv.ui.screens.settings.PlexCodePhase
import com.nuvio.tv.ui.screens.settings.PlexSignInStep
import com.nuvio.tv.ui.screens.settings.PlexStep
import com.nuvio.tv.ui.screens.settings.RunPlexSignIn
import com.nuvio.tv.ui.screens.settings.SiloCodePhase
import com.nuvio.tv.ui.screens.settings.SiloSignInStep
import com.nuvio.tv.ui.screens.settings.SiloStep
import com.nuvio.tv.data.simkl.SimklConnectionMode
import com.nuvio.tv.ui.screens.settings.SimklSettingsViewModel
import com.nuvio.tv.ui.screens.settings.TraktConnectionMode
import com.nuvio.tv.ui.screens.settings.TraktViewModel
import com.nuvio.tv.ui.screens.settings.UsenetSourcesViewModel
import com.nuvio.tv.ui.screens.settings.plexStepTitle
import com.nuvio.tv.ui.screens.settings.rememberDebridDeviceSignIn
import com.nuvio.tv.ui.screens.settings.siloStepTitle
import com.nuvio.tv.ui.screens.settings.signInMessage
import com.nuvio.tv.youtube.YouTubeAccountScopes
import com.nuvio.tv.youtube.YouTubeAccountViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun debridServices(): List<DebridProvider> = DebridProviders.visible()

/** The services of a step on the left, one of them picked. */
@Composable
private fun RowScope.ServiceList(content: @Composable (first: Modifier) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { content(Modifier.focusRequester(first)) }
}

private fun RowScope.panel(): Modifier = Modifier.weight(2f).then(stepPanelHeight)

/** Debrid: a code approved on the phone. */
@Composable
internal fun DebridStep(viewModel: DebridSettingsViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val services = remember { debridServices() }
    var picked by remember { mutableStateOf(services.first()) }
    SetupStepPage(
        service = SetupService.DEBRID,
        title = stringResource(R.string.setup_debrid_title),
        subtitle = stringResource(R.string.setup_debrid_text),
        done = services.any { state.apiKeyFor(it.id).isNotBlank() },
        onBack = onBack
    ) {
        ServiceList { first ->
            services.forEachIndexed { index, service ->
                SetupOption(
                    name = service.displayName,
                    text = stringResource(R.string.setup_with_code),
                    picked = service.id == picked.id,
                    connected = state.apiKeyFor(service.id).isNotBlank(),
                    onClick = { picked = service },
                    modifier = if (index == 0) first else Modifier
                )
            }
            SetupText(stringResource(R.string.setup_debrid_real), 15, Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
        }
        val connected = state.apiKeyFor(picked.id).isNotBlank()
        val title = stringResource(R.string.debrid_connect_provider, picked.displayName)
        val signIn = rememberDebridDeviceSignIn(picked, connected, viewModel) { token ->
            viewModel.saveProviderCredential(picked.id, token)
            onBack()
        }
        if (connected) {
            SetupConnected(picked.displayName, null, panel())
        } else {
            SignInCodePanel(
                title = title,
                state = SignInCode(
                    link = signIn.session?.friendlyVerificationUrl,
                    code = signIn.session?.userCode,
                    page = signIn.session?.friendlyVerificationUrl,
                    error = signIn.message.takeIf { signIn.failed || (signIn.session == null && !signIn.isStarting) },
                    onNewCode = signIn.restart
                ),
                modifier = panel()
            )
        }
    }
}

/** Media server: Plex and Silo with a code, Jellyfin and Emby with their address and login. */
@Composable
internal fun ServerStep(viewModel: MediaServersViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val providers = remember {
        val order = listOf("plex", "jellyfin", "emby", "silo")
        viewModel.providers.filter { it.id in order }.sortedBy { order.indexOf(it.id) }
    }
    var picked by remember { mutableStateOf(providers.first()) }
    SetupStepPage(
        service = SetupService.SERVER,
        title = stringResource(R.string.setup_server_title),
        subtitle = stringResource(R.string.setup_server_text),
        done = state.connections.isNotEmpty(),
        onBack = onBack
    ) {
        ServiceList { first ->
            providers.forEachIndexed { index, provider ->
                SetupOption(
                    name = provider.displayName,
                    text = stringResource(
                        if (provider.id == "plex" || provider.id == "silo") R.string.setup_with_code else R.string.setup_with_login
                    ),
                    picked = provider.id == picked.id,
                    connected = state.connections.any { it.providerId == provider.id },
                    onClick = { picked = provider },
                    modifier = if (index == 0) first else Modifier
                )
            }
        }
        val connection = state.connections.firstOrNull { it.providerId == picked.id }
        when {
            connection != null -> SetupConnected(picked.displayName, connection.name, panel())
            picked.id == "plex" -> PlexPanel(viewModel, onBack, panel())
            picked.id == "silo" -> SiloPanel(viewModel, onBack, panel())
            else -> LoginPanel(picked, viewModel, onBack, panel())
        }
    }
}

@Composable
private fun PlexPanel(viewModel: MediaServersViewModel, onConnected: () -> Unit, modifier: Modifier) {
    val flow = viewModel.plexSignIn
    val state by flow.state.collectAsStateWithLifecycle()
    val connected by rememberUpdatedState(onConnected)
    RunPlexSignIn(flow) { connected() }
    if (state.step == PlexSignInStep.CODE) {
        val expired = state.codePhase == PlexCodePhase.EXPIRED
        val pin = state.pin?.takeIf { state.codePhase == PlexCodePhase.WAITING }
        SignInCodePanel(
            title = plexStepTitle(state),
            state = SignInCode(
                link = pin?.let { "https://${PlexAccountClient.LINK_PAGE}?pin=${it.code}" },
                code = pin?.code,
                page = PlexAccountClient.LINK_PAGE,
                error = if (expired) stringResource(R.string.servers_code_expired) else null,
                onNewCode = flow::newCode
            ),
            modifier = modifier
        )
    } else {
        // Choosing the server and the user, as in Settings.
        SetupPanel(plexStepTitle(state), modifier) {
            AtScreenSize {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { PlexStep(state, flow, onCancel = flow::newCode) }
            }
        }
    }
}

@Composable
private fun SiloPanel(viewModel: MediaServersViewModel, onConnected: () -> Unit, modifier: Modifier) {
    val flow = viewModel.siloSignIn
    val state by flow.state.collectAsStateWithLifecycle()
    val connected by rememberUpdatedState(onConnected)
    LaunchedEffect(Unit) { flow.start { connected() } }
    DisposableEffect(Unit) { onDispose { flow.close() } }
    if (state.step == SiloSignInStep.CODE) {
        val code = state.code?.takeIf { state.codePhase == SiloCodePhase.WAITING }
        SignInCodePanel(
            title = siloStepTitle(state),
            state = SignInCode(
                link = code?.linkWithCode,
                code = code?.shownCode,
                page = code?.link,
                error = when (state.codePhase) {
                    SiloCodePhase.UNAVAILABLE -> stringResource(R.string.silo_code_unavailable)
                    SiloCodePhase.DENIED -> stringResource(R.string.silo_code_denied)
                    SiloCodePhase.EXPIRED -> stringResource(R.string.servers_code_expired)
                    else -> null
                },
                onNewCode = flow::newCode.takeIf { state.codePhase != SiloCodePhase.UNAVAILABLE }
            ),
            modifier = modifier,
            extra = {
                if (state.server?.passwordSignIn == true) SetupButton(stringResource(R.string.silo_use_password), flow::usePassword)
            }
        )
        return
    }
    SetupPanel(siloStepTitle(state), modifier, gap = 12) {
        AtScreenSize {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SiloStep(state, flow, address = "", onCancel = flow::backToAddress)
            }
        }
    }
}

@Composable
private fun LoginPanel(provider: ServerProvider, viewModel: MediaServersViewModel, onConnected: () -> Unit, modifier: Modifier) {
    val state by viewModel.signIn.collectAsStateWithLifecycle()
    var address by remember(provider.id) { mutableStateOf("") }
    var username by remember(provider.id) { mutableStateOf("") }
    var password by remember(provider.id) { mutableStateOf("") }
    LaunchedEffect(provider.id) { viewModel.resetSignIn() }
    val canConnect = !state.connecting && address.isNotBlank() && username.isNotBlank()
    val connect = {
        if (canConnect) viewModel.connect(provider, address, username, password) { onConnected() }
    }
    SetupPanel(stringResource(R.string.servers_sign_in_title, provider.displayName), modifier, gap = 16) {
        SetupField(
            stringResource(R.string.servers_address), address, { address = it },
            hint = stringResource(R.string.servers_address_hint), keyboard = KeyboardType.Uri
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SetupField(stringResource(R.string.servers_username), username, { username = it }, Modifier.weight(1f))
            SetupField(
                stringResource(R.string.servers_password), password, { password = it }, Modifier.weight(1f),
                keyboard = KeyboardType.Password, secret = true
            )
        }
        val failure = state.error
        if (failure != null) SetupStatus(failure.signInMessage(provider), error = true)
        else SetupText(stringResource(R.string.servers_sign_in_subtitle, provider.displayName), 16)
        SetupButton(
            stringResource(if (state.connecting) R.string.servers_connecting else R.string.servers_connect),
            onClick = connect,
            enabled = canConnect || state.connecting
        )
    }
}

private enum class Tracker(val label: String) { TRAKT("Trakt"), SIMKL("Simkl"), MDBLIST("MDBList") }

/** One tracking service's sign-in: whether it works yet, and how to start and stop it. */
private class TrackerSignIn(
    val connected: Boolean,
    val account: String?,
    val busy: Boolean,
    val link: String?,
    val code: String?,
    val page: String?,
    val error: String?,
    val start: () -> Unit,
    /** Withdraws the code. Not called once connected. */
    val stop: () -> Unit
)

/** Tracking: a code approved on the phone. */
@Composable
internal fun TrackingStep(
    trakt: TraktViewModel,
    simkl: SimklSettingsViewModel,
    mdbList: MdbListTrackerViewModel,
    onBack: () -> Unit
) {
    val traktState by trakt.uiState.collectAsStateWithLifecycle()
    val simklState by simkl.uiState.collectAsStateWithLifecycle()
    val mdbListState by mdbList.uiState.collectAsStateWithLifecycle()
    fun signIn(tracker: Tracker) = when (tracker) {
        Tracker.TRAKT -> TrackerSignIn(
            connected = traktState.mode == TraktConnectionMode.CONNECTED,
            account = traktState.username,
            busy = traktState.isLoading || traktState.isPolling,
            link = traktState.deviceUserCode?.let { "https://auth.trakt.tv/activate/$it" },
            code = traktState.deviceUserCode,
            page = traktState.verificationUrl ?: "auth.trakt.tv/activate",
            error = traktState.errorMessage,
            start = trakt::onConnectClick,
            stop = trakt::onCancelDeviceFlow
        )
        Tracker.SIMKL -> TrackerSignIn(
            connected = simklState.mode == SimklConnectionMode.CONNECTED,
            account = simklState.username,
            busy = simklState.isLoading || simklState.isPolling,
            link = simklState.verificationUri,
            code = simklState.userCode,
            page = simklState.verificationUri,
            error = simklState.errorMessage,
            start = simkl::onConnect,
            stop = simkl::onCancel
        )
        Tracker.MDBLIST -> TrackerSignIn(
            connected = mdbListState.isConnected,
            account = mdbListState.username,
            busy = mdbListState.isLoading || mdbListState.isPolling,
            link = mdbListState.session?.verificationUriComplete,
            code = mdbListState.session?.userCode,
            page = mdbListState.session?.verificationUri,
            error = mdbListState.errorMessage,
            start = mdbList::onConnect,
            stop = mdbList::onCancel
        )
    }
    var picked by remember { mutableStateOf(Tracker.TRAKT) }
    SetupStepPage(
        service = SetupService.TRACKING,
        title = stringResource(R.string.setup_tracking_title),
        subtitle = stringResource(R.string.setup_tracking_subtitle),
        done = Tracker.entries.any { signIn(it).connected },
        onBack = onBack
    ) {
        ServiceList { first ->
            Tracker.entries.forEachIndexed { index, tracker ->
                SetupOption(
                    name = tracker.label,
                    text = stringResource(R.string.setup_with_code),
                    picked = tracker == picked,
                    connected = signIn(tracker).connected,
                    onClick = { picked = tracker },
                    modifier = if (index == 0) first else Modifier
                )
            }
        }
        key(picked) { TrackerPanel(picked.label, signIn(picked), onBack, panel()) }
    }
}

@Composable
private fun TrackerPanel(name: String, signIn: TrackerSignIn, onConnected: () -> Unit, modifier: Modifier) {
    val current by rememberUpdatedState(signIn)
    // The account was already connected when this opened, or it has shown a code since.
    var sawCode by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!current.connected) {
            asked = true
            current.start()
        }
    }
    DisposableEffect(Unit) { onDispose { if (!current.connected) current.stop() } }
    LaunchedEffect(signIn.code != null, signIn.connected) {
        if (signIn.connected && sawCode) onConnected()
        if (signIn.code != null) sawCode = true
    }
    if (signIn.connected) {
        SetupConnected(name, signIn.account, modifier)
        return
    }
    // The code is gone without an answer: it ran out.
    val ranOut = asked && sawCode && signIn.code == null && !signIn.busy
    SignInCodePanel(
        title = stringResource(R.string.debrid_connect_provider, name),
        state = SignInCode(
            link = signIn.link,
            code = signIn.code,
            page = signIn.page,
            error = signIn.error ?: if (ranOut) stringResource(R.string.servers_code_expired) else null,
            onNewCode = signIn.start
        ),
        modifier = modifier
    )
}

/** The sign-in's own model lives as long as its part of the page. */
private class SignInOwner : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

/** NuTube and Music: a switch, and a Google sign-in that can be left out. */
@Composable
internal fun GoogleStep(music: Boolean, on: Boolean, onSwitch: (Boolean) -> Unit, profile: Int, onBack: () -> Unit) {
    val name = stringResource(if (music) R.string.media_music_enabled else R.string.media_videos_enabled)
    val app = LocalContext.current.applicationContext
    val owner = remember(on) { SignInOwner() }
    var ready by remember(owner) { mutableStateOf(false) }
    if (on) LaunchedEffect(owner) {
        try {
            withContext(Dispatchers.IO) {
                if (music) YouTubeAccountScopes.openMusic(app, profile, owner) else YouTubeAccountScopes.open(app, profile, owner)
            }
            ready = true
            awaitCancellation()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ready = false
        } finally {
            owner.viewModelStore.clear()
            withContext(Dispatchers.IO + NonCancellable) {
                if (music) YouTubeAccountScopes.closeMusic(owner) else YouTubeAccountScopes.leaveVideos(app, profile, owner)
            }
        }
    }
    val switchFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { switchFocus.requestFocusAfterFrames() }
    SetupStepPage(
        service = if (music) SetupService.MUSIC else SetupService.NUTUBE,
        title = stringResource(R.string.setup_turn_on, name),
        subtitle = stringResource(if (music) R.string.setup_music_text else R.string.setup_nutube_text),
        done = on,
        onBack = onBack
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SetupSwitch(name, stringResource(R.string.setup_adds_to_menu, name), on, { onSwitch(!on) }, Modifier.focusRequester(switchFocus))
            SetupText(
                stringResource(if (music) R.string.setup_music_signin else R.string.setup_nutube_signin),
                16, Modifier.padding(horizontal = 4.dp)
            )
        }
        if (on && ready) {
            GooglePanel(viewModel<YouTubeAccountViewModel>(viewModelStoreOwner = owner) { YouTubeAccountViewModel(app) }, onBack, panel())
        } else {
            SetupPanel(stringResource(R.string.setup_google_title), panel()) {
                SetupText(stringResource(R.string.setup_google_skip), 17)
            }
        }
    }
}

@Composable
private fun GooglePanel(account: YouTubeAccountViewModel, onConnected: () -> Unit, modifier: Modifier) {
    val state by account.state.collectAsStateWithLifecycle()
    var sawCode by remember { mutableStateOf(false) }
    LaunchedEffect(account) {
        account.refresh()
        if (!account.state.first { it.checked }.signedIn) account.startSignIn()
    }
    DisposableEffect(account) { onDispose { account.cancelSignIn() } }
    LaunchedEffect(state.code != null, state.signedIn) {
        if (state.signedIn && sawCode) onConnected()
        if (state.code != null) sawCode = true
    }
    if (state.signedIn) {
        SetupConnected(stringResource(R.string.setup_google_title), state.accountName, modifier)
        return
    }
    SignInCodePanel(
        title = stringResource(R.string.setup_google_title),
        state = SignInCode(state.activateLink, state.code, state.url, state.error, onNewCode = account::startSignIn),
        modifier = modifier,
        note = stringResource(R.string.setup_google_skip)
    )
}

@Composable
private fun SetupSwitch(title: String, text: String, on: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    SetupCardButton(
        onClick = onToggle,
        modifier = modifier.fillMaxWidth().semantics {
            role = Role.Switch
            toggleableState = ToggleableState(on)
        },
        corner = 14
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SetupText(title, 18, color = SetupLook.Text, bold = true, maxLines = 1)
                SetupText(text, 15, maxLines = 2)
            }
            Box(Modifier.size(50.dp, 28.dp).background(if (on) Color.White else Color(0xFF4A4A52), RoundedCornerShape(50))) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = if (on) 26.dp else 4.dp)
                        .size(20.dp)
                        .background(if (on) SetupLook.Background else Color.White, CircleShape)
                )
            }
        }
    }
}

/** Usenet: a provider and an indexer, checked before they are saved; or both from the phone. */
@Composable
internal fun UsenetStep(viewModel: UsenetSourcesViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val phone by viewModel.phoneSetup.collectAsStateWithLifecycle()
    val configuration = state.configuration
    val saved = configuration.providers.firstOrNull()
    val savedIndexer = configuration.indexers.firstOrNull()
    // What the phone saves shows up in the forms as well.
    var host by remember(saved) { mutableStateOf(saved?.host.orEmpty()) }
    var port by remember(saved) { mutableStateOf((saved?.port ?: 563).toString()) }
    var username by remember(saved) { mutableStateOf(saved?.username.orEmpty()) }
    var password by remember(saved) { mutableStateOf(saved?.password.orEmpty()) }
    var connections by remember(saved) { mutableStateOf((saved?.connections ?: 20).toString()) }
    var name by remember(savedIndexer) { mutableStateOf(savedIndexer?.name.orEmpty()) }
    var address by remember(savedIndexer) { mutableStateOf(savedIndexer?.apiUrl.orEmpty()) }
    var apiKey by remember(savedIndexer) { mutableStateOf(savedIndexer?.apiKey.orEmpty()) }

    var checking by remember { mutableStateOf(false) }
    var providerError by remember { mutableStateOf<Int?>(null) }
    var indexerError by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val firstField = remember { FocusRequester() }
    LaunchedEffect(phone == null) { if (phone == null) firstField.requestFocusAfterFrames() }
    DisposableEffect(Unit) { onDispose { viewModel.stopPhoneSetup() } }

    // Playing from Usenet asks once whether it may connect directly, as in Settings.
    val finish: () -> Unit = {
        if (viewModel.uiState.value.configuration.firstUseAccepted) {
            onBack()
        } else {
            notice = true
        }
    }
    val save: () -> Unit = {
        checking = true
        providerError = null
        indexerError = false
        scope.launch {
            val portNumber = port.trim().toIntOrNull() ?: 0
            val provider = (saved ?: UsenetProvider()).copy(
                name = saved?.name?.takeIf { it.isNotBlank() } ?: host.trim(),
                host = host.trim(),
                port = portNumber,
                // 119 is the one port that is plain; a saved one keeps its own choice.
                tls = if (saved != null && saved.port == portNumber) saved.tls else portNumber != 119,
                username = username.trim(),
                password = password,
                connections = connections.trim().toIntOrNull() ?: 20
            )
            val indexerUrl = address.trim().let { if (it.contains("://")) it else "https://$it" }
            val indexer = (savedIndexer ?: UsenetIndexer(apiPath = DEFAULT_API_PATH)).copy(
                // Left empty: its address, as the provider's.
                name = name.trim().ifEmpty { indexerUrl.substringAfter("://").substringBefore('/') },
                apiUrl = indexerUrl,
                apiKey = apiKey.trim()
            )
            val result = viewModel.testProvider(provider)
            val indexerWorks = viewModel.test(indexer)
            checking = false
            providerError = when (result) {
                ProviderTestResult.SUCCESS -> null
                null -> R.string.usenet_provider_test_unreachable
                else -> result.messageRes(anonymous = provider.username.isBlank())
            }
            indexerError = !indexerWorks
            if (providerError == null && indexerWorks) {
                val now = viewModel.uiState.value
                viewModel.update(
                    now.configuration.copy(
                        providers = now.configuration.providers.filterNot { it.id == provider.id } + provider,
                        indexers = now.configuration.indexers.filterNot { it.id == indexer.id } + indexer,
                        enabled = now.configuration.enabled || now.configuration.firstUseAccepted
                    ),
                    now.profileId
                )
                finish()
            }
        }
    }
    val filledIn = state.loaded && host.isNotBlank() && address.isNotBlank()

    SetupStepPage(
        service = SetupService.USENET,
        title = stringResource(R.string.setup_usenet_title),
        subtitle = stringResource(R.string.setup_usenet_subtitle),
        done = configuration.configured,
        onBack = onBack,
        buttons = {
            SetupButton(
                stringResource(if (checking) R.string.iptv_player_captions_checking else R.string.setup_usenet_save),
                onClick = { if (!checking) save() },
                enabled = filledIn
            )
            SetupButton(stringResource(R.string.usenet_phone_setup), onClick = { if (!checking) viewModel.startPhoneSetup() })
        }
    ) {
        SetupPanel(stringResource(R.string.debrid_provider_title), Modifier.weight(1.3f).then(stepPanelHeight), gap = 14) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SetupField(
                    stringResource(R.string.iptv_settings_server), host, { host = it }, Modifier.weight(3f).focusRequester(firstField),
                    hint = "news.example.com", keyboard = KeyboardType.Uri
                )
                SetupField(stringResource(R.string.usenet_provider_port), port, { port = it }, Modifier.weight(1f), keyboard = KeyboardType.Number)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SetupField(stringResource(R.string.servers_username), username, { username = it }, Modifier.weight(1f))
                SetupField(
                    stringResource(R.string.servers_password), password, { password = it }, Modifier.weight(1f),
                    keyboard = KeyboardType.Password, secret = true
                )
            }
            SetupField(stringResource(R.string.usenet_connections), connections, { connections = it }, keyboard = KeyboardType.Number)
            providerError?.let { SetupStatus(stringResource(it), error = true) }
        }
        SetupPanel(stringResource(R.string.usenet_filter_indexer), Modifier.weight(1f).then(stepPanelHeight), gap = 14) {
            SetupField(stringResource(R.string.usenet_source_name), name, { name = it })
            SetupField(
                stringResource(R.string.iptv_network_address), address, { address = it },
                hint = "https://indexer.example.com", keyboard = KeyboardType.Uri
            )
            SetupField(stringResource(R.string.usenet_indexer_key), apiKey, { apiKey = it }, keyboard = KeyboardType.Password)
            if (indexerError) SetupStatus(stringResource(R.string.usenet_test_failed), error = true)
        }
    }
    AtScreenSize {
        phone?.let { setup ->
            QrCodeOverlay(
                qrBitmap = setup.qrCode,
                serverUrl = setup.url,
                instruction = stringResource(R.string.usenet_phone_qr_instruction),
                onClose = {
                    viewModel.stopPhoneSetup()
                    if (viewModel.uiState.value.configuration.configured) finish()
                },
                status = setup.lastSaved?.let { stringResource(R.string.usenet_phone_saved_on_tv, it) }
            )
        }
        if (notice) BuiltInUsenetNoticeDialog(
            onTurnOn = {
                val now = viewModel.uiState.value
                viewModel.update(now.configuration.copy(enabled = true, firstUseAccepted = true), now.profileId)
                notice = false
                onBack()
            },
            onDismiss = {
                notice = false
                onBack()
            }
        )
    }
}
