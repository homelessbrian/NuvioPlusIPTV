package com.nuvio.tv.ui.screens.detail

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.util.isEpisodeReleaseAired
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.settings.SettingsActionRow

/** Uses the same title and episode metadata as Details, including provider-specific video IDs. */
@Composable
internal fun EpisodeDownloadChooser(onDismiss: () -> Unit, onDownload: (Meta, Video) -> Unit) {
    val viewModel: MetaDetailsViewModel = hiltViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val meta = state.meta
    val seasons = remember(meta) {
        meta?.videos.orEmpty()
            .filter { it.season != null && it.episode != null && it.available != false && isEpisodeReleaseAired(it.released) != false }
            .distinctBy { it.id }
            .sortedWith(compareBy({ it.season }, { it.episode }))
            .groupBy { requireNotNull(it.season) }
    }
    var selectedSeason by rememberSaveable(meta?.id) { mutableStateOf<Int?>(null) }
    var pickedEpisode by rememberSaveable(meta?.id) { mutableStateOf<String?>(null) }
    val season = seasons.keys.singleOrNull() ?: selectedSeason?.takeIf { it in seasons }
    val goBack: () -> Unit = {
        if (season != null && seasons.size > 1) selectedSeason = null else onDismiss()
    }
    NuvioDialog(
        onDismiss = goBack,
        title = stringResource(if (seasons.size > 1 && season == null) R.string.home_download_choose_season else R.string.home_download_choose_episode),
        subtitle = meta?.name
    ) {
        when {
            state.isLoading -> LoadingIndicator()
            state.error != null -> {
                LiveText(state.error ?: stringResource(R.string.error_generic))
                val retryFocus = remember { FocusRequester() }
                SettingsActionRow(stringResource(R.string.action_retry), subtitle = null,
                    modifier = Modifier.focusRequester(retryFocus), onClick = { viewModel.onEvent(MetaDetailsEvent.OnRetry) })
                LaunchedEffect(Unit) { retryFocus.requestFocus() }
            }
            meta == null || seasons.isEmpty() -> {
                LiveText(stringResource(R.string.home_download_no_episodes))
                val closeFocus = remember { FocusRequester() }
                SettingsActionRow(stringResource(R.string.action_back), subtitle = null,
                    modifier = Modifier.focusRequester(closeFocus), onClick = onDismiss)
                LaunchedEffect(Unit) { closeFocus.requestFocus() }
            }
            else -> key(season) {
                val focus = remember { FocusRequester() }
                val listState = rememberLazyListState()
                val episodes = season?.let { seasons[it] }.orEmpty()
                val start = episodes.indexOfFirst { it.id == pickedEpisode }.coerceAtLeast(0)
                val seasonKeys = seasons.keys.toList()
                LazyColumn(Modifier.heightIn(max = 320.dp), state = listState) {
                    if (season == null) {
                        items(seasonKeys) { number ->
                            SettingsActionRow(stringResource(R.string.episodes_season, number), subtitle = null,
                                modifier = if (number == seasonKeys.first()) Modifier.focusRequester(focus) else Modifier,
                                onClick = {
                                    selectedSeason = number
                                    pickedEpisode = null
                                })
                        }
                    } else {
                        items(episodes, key = { it.id }) { video ->
                            val number = stringResource(R.string.season_episode_format, season, requireNotNull(video.episode))
                            SettingsActionRow(title = video.title.ifBlank { number }, subtitle = number.takeIf { video.title.isNotBlank() },
                                modifier = if (video == episodes[start]) Modifier.focusRequester(focus) else Modifier,
                                onClick = {
                                    pickedEpisode = video.id
                                    onDownload(meta, video)
                                })
                        }
                    }
                }
                LaunchedEffect(season, episodes) {
                    if (start > 0) listState.scrollToItem(start)
                    withFrameNanos { }
                    focus.requestFocus()
                }
            }
        }
    }
}
