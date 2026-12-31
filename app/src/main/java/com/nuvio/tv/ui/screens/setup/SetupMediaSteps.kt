package com.nuvio.tv.ui.screens.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.server.AddonWebConfigMode
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.stalker.StalkerGateway
import com.nuvio.tv.livetv.ui.LiveTvSettingsViewModel
import com.nuvio.tv.ui.components.TrackingAddonConsentDialog
import com.nuvio.tv.ui.screens.addon.AddonManagerViewModel
import com.nuvio.tv.ui.screens.addon.ConfirmAddonChangesDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.AddFromAddonDialog
import com.nuvio.tv.ui.screens.settings.AddPlaylistDialog
import com.nuvio.tv.ui.screens.settings.PlaylistKind
import com.nuvio.tv.ui.screens.settings.rememberAddFromPhone

/** Never downloaded, and the last try failed: most likely a typo in the link or the login. */
internal val PlaylistSource.neverLoaded: Boolean get() = lastError != null && lastUpdatedMs == 0L

/** The code for a page on the home network, with what to do on the phone. */
@Composable
private fun PhonePage(link: String?, instructions: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
        SetupQr(link, 270)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SetupText(instructions, 17)
            link?.let { SetupText(stringResource(R.string.iptv_settings_phone_address, it.removePrefix("http://")), 15) }
        }
    }
}

/** IPTV: from the phone, typed with the remote, or an add-on's channel lists. The channels load while setup goes on. */
@Composable
internal fun IptvStep(viewModel: LiveTvSettingsViewModel, onBack: () -> Unit) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val phone = rememberAddFromPhone(viewModel)
    val failed = playlists.firstOrNull { it.neverLoaded }
    var form by remember { mutableStateOf<PlaylistKind?>(null) }
    var fromAddon by remember { mutableStateOf(false) }
    // Left out of the "Added" line: what came from the phone before a playlist was removed again.
    var forgotten by remember { mutableIntStateOf(0) }
    val added = phone.added.drop(forgotten)
    val formsFocus = remember { FocusRequester() }
    val doneFocus = remember { FocusRequester() }
    val opened = remember { playlists.size }

    // Something came in: on Done. Until then on the forms.
    LaunchedEffect(playlists.size > opened, failed == null) {
        (if (playlists.size > opened) doneFocus else formsFocus).requestFocusAfterFrames()
    }

    SetupStepPage(
        service = SetupService.IPTV,
        title = stringResource(R.string.setup_iptv_title),
        subtitle = stringResource(R.string.setup_iptv_subtitle),
        done = playlists.isNotEmpty(),
        onBack = onBack,
        backFocus = doneFocus,
        buttons = {
            if (failed != null) SetupButton(stringResource(R.string.setup_iptv_try_again), onClick = {
                viewModel.removePlaylist(failed.id)
                forgotten = phone.added.size
                // Its "couldn't update" notice would otherwise wait for Home and show there.
                LiveTvNotice.current.value?.let(LiveTvNotice::clear)
            })
        }
    ) {
        SetupPanel(stringResource(R.string.setup_scan_phone), Modifier.weight(1.5f).then(stepPanelHeight), gap = 14) {
            if (phone.noNetwork) SetupText(stringResource(R.string.iptv_settings_connect_this_tv_to_your_home_wi_fi), 17)
            else PhonePage(phone.url, stringResource(R.string.iptv_settings_1_put_your_phone_on_the_same_wi))
            when {
                playlists.isEmpty() && !phone.noNetwork -> SetupStatus(
                    if (added.isEmpty()) stringResource(R.string.iptv_settings_waiting_for_your_phone_you_can_add_more)
                    else stringResource(R.string.iptv_settings_added_items, added.joinToString(" · "))
                )
                // The newest two; one that failed is always among them.
                else -> (listOfNotNull(failed) + playlists.asReversed().filter { it !== failed }).take(2).forEach {
                    SetupStatus(it.name + " · " + loadText(it, status.loading), error = it.neverLoaded)
                }
            }
        }
        SetupPanel(stringResource(R.string.setup_type_remote), Modifier.weight(1f).then(stepPanelHeight), gap = 14) {
            SetupButton(stringResource(R.string.iptv_settings_add_m3u_playlist), { form = PlaylistKind.M3U }, Modifier.focusRequester(formsFocus), wide = true)
            SetupButton(stringResource(R.string.iptv_settings_add_xtream_codes_login), { form = PlaylistKind.XTREAM }, wide = true)
            SetupButton(stringResource(R.string.iptv_settings_add_stalker_ministra_portal), { form = PlaylistKind.STALKER }, wide = true)
            SetupButton(stringResource(R.string.iptv_addon_add_title), { fromAddon = true }, wide = true)
        }
    }
    AtScreenSize {
        form?.let { AddPlaylistDialog(it, viewModel, onDismiss = { form = null }) }
        if (fromAddon) AddFromAddonDialog(viewModel, playlists, onDismiss = { fromAddon = false })
    }
}

/** How a playlist's download is going. Its channels are counted a little after it has come in. */
@Composable
private fun loadText(playlist: PlaylistSource, loading: Boolean): String {
    val error = playlist.lastError
    return when {
        error != null && playlist.neverLoaded -> stringResource(
            R.string.iptv_settings_error_1_s,
            StalkerGateway.errorTextForMessage(error)?.resolve(LocalContext.current) ?: error
        )
        !playlist.liveEnabled -> stringResource(R.string.iptv_settings_movies_series_only_tv_channels_off)
        playlist.lastUpdatedMs > 0L && (playlist.channelCount > 0 || !loading) -> pluralStringResource(R.plurals.iptv_settings_channel_count, playlist.channelCount, playlist.channelCount)
        else -> stringResource(R.string.iptv_settings_updating)
    }
}

/** Add-ons: pasted on the phone, or one link typed with the remote. */
@Composable
internal fun AddonsStep(viewModel: AddonManagerViewModel, count: Int, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val linkFocus = remember { FocusRequester() }
    val doneFocus = remember { FocusRequester() }
    val opened = remember { count }
    var started by remember { mutableIntStateOf(0) }
    // Saving from the phone ends its page, so a new code is shown for the next one.
    LaunchedEffect(state.isQrModeActive) {
        if (!state.isQrModeActive && started < 20) {
            started++
            viewModel.startQrMode(AddonWebConfigMode.ADDONS_ONLY)
        }
    }
    DisposableEffect(Unit) { onDispose { viewModel.stopQrMode() } }
    LaunchedEffect(count > opened, state.pendingChange == null) {
        if (state.pendingChange == null) (if (count > opened) doneFocus else linkFocus).requestFocusAfterFrames()
    }

    SetupStepPage(
        service = SetupService.ADDONS,
        title = stringResource(R.string.setup_addons_title),
        subtitle = stringResource(R.string.setup_addons_text),
        done = count > 0,
        onBack = onBack,
        backFocus = doneFocus
    ) {
        SetupPanel(stringResource(R.string.setup_scan_phone), Modifier.weight(1.5f).then(stepPanelHeight), gap = 14) {
            val error = state.error
            if (state.serverUrl == null && error != null) SetupText(error, 17)
            else PhonePage(state.serverUrl, stringResource(R.string.addon_qr_addons_only_scan_instruction))
            SetupStatus(stringResource(R.string.iptv_settings_waiting_for_your_phone_you_can_add_more))
        }
        SetupPanel(stringResource(R.string.setup_type_remote), Modifier.weight(1f).then(stepPanelHeight)) {
            SetupField(
                label = stringResource(R.string.setup_addon_link),
                value = state.installUrl,
                onValueChange = viewModel::onInstallUrlChange,
                modifier = Modifier.focusRequester(linkFocus),
                hint = "https://",
                keyboard = KeyboardType.Uri
            )
            SetupButton(
                stringResource(if (state.isInstalling) R.string.addon_installing else R.string.addon_install_btn),
                onClick = { if (!state.isInstalling) viewModel.installAddon() },
                wide = true
            )
            state.transientMessage?.let { SetupStatus(it, error = state.transientMessageIsError) }
        }
    }
    state.pendingChange?.let { pending ->
        AtScreenSize {
            Box(Modifier.fillMaxSize()) {
                ConfirmAddonChangesDialog(
                    pendingChange = pending,
                    onConfirm = { viewModel.confirmPendingChange() },
                    onReject = viewModel::rejectPendingChange
                )
            }
            if (pending.awaitingTrackingConsent) TrackingAddonConsentDialog(
                addonName = pending.trackingAddonNames.orEmpty().joinToString(", "),
                onInstall = { viewModel.confirmPendingChange(trackingConsentGiven = true) },
                onDismiss = viewModel::dismissPendingTrackingConsent
            )
        }
    }
}
