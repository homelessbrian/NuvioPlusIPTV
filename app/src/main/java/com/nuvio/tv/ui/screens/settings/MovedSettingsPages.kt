@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.ui.screens.account.WatchStatsDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch

/*
 * Settings this app added that used to sit inside Nuvio's own screens (Playback, Integrations,
 * Account). Each is one heading in "Live TV & extras"; the rows are the same ones as before.
 */

@Composable
private fun MovedPage(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
    ) { content() }
}

@Composable
private fun playbackSettings(viewModel: PlaybackSettingsViewModel): Pair<PlayerSettings, PlaybackSettingsUpdate> {
    val settings by viewModel.playerSettings.collectAsStateWithLifecycle(initialValue = PlayerSettings())
    val scope = rememberCoroutineScope()
    val update: PlaybackSettingsUpdate = remember(viewModel, scope) { { block -> scope.launch { viewModel.block() } } }
    return settings to update
}

/** Sort order of the source list, and the rules that say what counts as best quality. */
@Composable
internal fun SourcesSettingsPage(viewModel: PlaybackSettingsViewModel = hiltViewModel()) {
    val (settings, update) = playbackSettings(viewModel)
    MovedPage { SettingsGroupCard { QualityRulesRows(settings = settings, onUpdate = update) } }
}

@Composable
internal fun SeekThumbnailSettingsPage() {
    MovedPage { SettingsGroupCard { PlaybackSeekThumbnailSection() } }
}

/** The check of this TV with its suggestions, and the buffer that follows the TV's memory. */
@Composable
internal fun TvSetupSettingsPage(viewModel: PlaybackSettingsViewModel = hiltViewModel()) {
    val (settings, update) = playbackSettings(viewModel)
    MovedPage {
        SettingsGroupCard {
            SettingChoices {
                ChoiceRow(stringResource(R.string.playback_buffer_adaptive), "profile:player_settings/adaptive_vod_buffer_enabled") {
                    SettingsToggleRow(
                        title = stringResource(R.string.playback_buffer_adaptive),
                        subtitle = stringResource(R.string.playback_buffer_adaptive_sub),
                        checked = settings.adaptiveVodBufferEnabled,
                        onToggle = { update { setAdaptiveVodBufferEnabled(!settings.adaptiveVodBufferEnabled) } }
                    )
                }
            }
        }
        SettingsGroupCard { PlaybackTvSetupSection() }
    }
}

@Composable
internal fun WebhookSettingsPage() {
    val focus = remember { FocusRequester() }
    PlaybackWebhookSettings(focus)
}

@Composable
internal fun WatchStatsSettingsPage() {
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var show by remember { mutableStateOf(false) }
    if (show) WatchStatsDialog(onDismiss = {
        show = false
        scope.launch { focus.requestFocusAfterFrames() }
    })
    MovedPage {
        SettingsGroupCard {
            SettingsActionRow(
                title = stringResource(R.string.watch_stats_title),
                subtitle = stringResource(R.string.watch_stats_entry_detail),
                leadingIcon = Icons.Default.BarChart,
                onClick = { show = true },
                modifier = Modifier.focusRequester(focus),
            )
        }
    }
}
