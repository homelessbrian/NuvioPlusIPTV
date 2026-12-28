package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.stalker.StalkerGateway
import com.nuvio.tv.livetv.ui.LiveTvSettingsViewModel
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.withTimeoutOrNull

/** How long a new sign-in's saved playlists are waited for before the step is shown. */
private const val ACCOUNT_CHECK_MS = 8_000L

/** Never downloaded, and the last try failed: most likely a typo in the link or the login. */
internal val PlaylistSource.neverLoaded: Boolean get() = lastError != null && lastUpdatedMs == 0L

/**
 * First-time setup's playlist step: the "Add from your phone" QR code and the
 * forms for the remote, straight after the sign-in instead of in Settings later. A TV that has a
 * playlist, also one that just came with the Nuvio account, goes on without seeing it.
 */
@Composable
fun PlaylistSetupScreen(onDone: () -> Unit, viewModel: LiveTvSettingsViewModel = hiltViewModel()) {
    var needed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withTimeoutOrNull(ACCOUNT_CHECK_MS) { viewModel.cloudSync.awaitChecked() }
        if (viewModel.hasPlaylists()) onDone() else needed = true
    }
    if (needed) {
        PlaylistSetup(viewModel, onDone)
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.playlist_setup_checking),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextSecondary
            )
        }
    }
}

@Composable
private fun PlaylistSetup(viewModel: LiveTvSettingsViewModel, onDone: () -> Unit) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val phone = rememberAddFromPhone(viewModel)
    val failed = playlists.firstOrNull { it.neverLoaded }
    var form by remember { mutableStateOf<PlaylistKind?>(null) }
    // Left out of the "Added" line: what came from the phone before a playlist was removed again.
    var forgotten by remember { mutableIntStateOf(0) }
    val added = phone.added.drop(forgotten)
    val formsFocus = remember { FocusRequester() }
    val continueFocus = remember { FocusRequester() }

    // Nothing added yet: on the forms, so a stray OK doesn't skip the step. After that: on Continue.
    LaunchedEffect(playlists.size, failed == null) {
        (if (playlists.isEmpty()) formsFocus else continueFocus).requestFocusAfterFrames()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 58.dp, vertical = NuvioTheme.spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg, Alignment.CenterVertically)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            Text(
                text = stringResource(R.string.playlist_setup_title),
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = NuvioTheme.colors.TextPrimary
            )
            Text(
                text = stringResource(R.string.playlist_setup_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextSecondary,
                textAlign = TextAlign.Center
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
        ) {
            SetupCard(stringResource(R.string.playlist_setup_phone), Modifier.weight(1.6f)) { PhoneCode(phone) }
            SetupCard(stringResource(R.string.playlist_setup_remote), Modifier.weight(1f)) {
                // Room for the focused button to grow inside the card.
                val button = Modifier.fillMaxWidth().padding(horizontal = NuvioTheme.spacing.sm)
                SettingsDialogActionButton(
                    text = stringResource(R.string.iptv_settings_add_m3u_playlist),
                    onClick = { form = PlaylistKind.M3U },
                    primary = true,
                    modifier = button.focusRequester(formsFocus)
                )
                SettingsDialogActionButton(
                    text = stringResource(R.string.iptv_settings_add_xtream_codes_login),
                    onClick = { form = PlaylistKind.XTREAM },
                    primary = true,
                    modifier = button
                )
                SettingsDialogActionButton(
                    text = stringResource(R.string.iptv_settings_add_stalker_ministra_portal),
                    onClick = { form = PlaylistKind.STALKER },
                    primary = true,
                    modifier = button
                )
            }
        }
        // Room for two lines from the start, so nothing moves when a playlist comes in.
        Column(
            modifier = Modifier.heightIn(min = 40.dp).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (playlists.isEmpty() && !phone.noNetwork) StatusLine(
                if (added.isEmpty()) stringResource(R.string.iptv_settings_waiting_for_your_phone_you_can_add_more)
                else stringResource(R.string.iptv_settings_added_items, added.joinToString(" · "))
            )
            // The newest two; one that failed is always among them.
            (listOfNotNull(failed) + playlists.asReversed().filter { it !== failed }).take(2).forEach {
                StatusLine(it.name + " · " + loadText(it, status.loading), error = it.neverLoaded)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            if (failed != null) SettingsDialogActionButton(
                text = stringResource(R.string.playlist_setup_try_again),
                onClick = {
                    viewModel.removePlaylist(failed.id)
                    forgotten = phone.added.size
                    // Its "couldn't update" notice would otherwise wait for Home and show there.
                    LiveTvNotice.current.value?.let(LiveTvNotice::clear)
                }
            )
            SettingsDialogActionButton(
                text = stringResource(if (playlists.isEmpty()) R.string.playlist_setup_skip else R.string.auth_qr_continue),
                onClick = onDone,
                primary = playlists.isNotEmpty(),
                modifier = Modifier.focusRequester(continueFocus)
            )
        }
    }
    form?.let { AddPlaylistDialog(it, viewModel, onDismiss = { form = null }) }
}

@Composable
private fun PhoneCode(phone: AddFromPhone) {
    if (phone.noNetwork) {
        Text(
            text = stringResource(R.string.iptv_settings_connect_this_tv_to_your_home_wi_fi),
            style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextSecondary
        )
        return
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(184.dp)) {
            phone.qr?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = stringResource(R.string.iptv_settings_qr_code),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            Text(
                text = stringResource(R.string.iptv_settings_1_put_your_phone_on_the_same_wi),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary
            )
            phone.url?.let {
                Text(
                    text = stringResource(R.string.iptv_settings_phone_address, it.removePrefix("http://")),
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun SetupCard(title: String, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(NuvioTheme.colors.BackgroundCard, RoundedCornerShape(NuvioTheme.radii.md))
            .padding(NuvioTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = NuvioTheme.colors.TextPrimary
        )
        content()
    }
}

@Composable
private fun StatusLine(text: String, error: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (error) NuvioTheme.colors.Error else NuvioTheme.colors.TextSecondary,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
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
