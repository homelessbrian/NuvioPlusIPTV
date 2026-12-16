package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nuvio.tv.livetv.record.RecordingStorage
import com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException

/** An M3U playlist can use a URL as an item ID. Keep requests in memory only. */
internal data class PlaylistDownloadPick(
    val uid: String,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeId: String? = null,
    val chooseVersion: Boolean = false,
    val confirmed: Boolean = false
)

private data class PlaylistDownloadSelection(val item: VodItem, val episode: VodEpisode?)

internal class PlaylistDownloadActionState : ViewModel() {
    val pending = mutableStateOf<PlaylistDownloadPick?>(null)
    val choosingFolder = mutableStateOf(false)
}

internal class CatalogDownloadActionState : ViewModel() {
    val pending = mutableStateOf<CatalogDownloadPick?>(null)
    val confirmed = mutableStateOf(false)
    val choosingFolder = mutableStateOf(false)
}

@Composable
internal fun activeDownloadProfile(): Int? {
    val app = LocalContext.current.applicationContext
    val profiles = remember(app) {
        EntryPointAccessors.fromApplication(app, LiveTvStartupEntryPoint::class.java).profileManager()
    }
    val ready by profiles.activeProfileReady.collectAsStateWithLifecycle()
    val profile by profiles.activeProfileId.collectAsStateWithLifecycle()
    return if (ready) profile else null
}

@Composable
internal fun rememberMatchedDownloadAction(uid: String): (Int?, Int?) -> Unit {
    val download = rememberPlaylistDownloadAction()
    return { season, episode -> download(PlaylistDownloadPick(uid, season, episode, chooseVersion = true)) }
}

@Composable
internal fun rememberPlaylistDownloadAction(scopeKey: String = ""): (PlaylistDownloadPick) -> Unit {
    val context = LocalContext.current
    val profile = activeDownloadProfile() ?: return {}
    return key(profile) {
        val state = viewModel<PlaylistDownloadActionState>(key = "playlist-download-$profile-$scopeKey")
        var pending by state.pending
        var choosingFolder by state.choosingFolder
        var versions by remember { mutableStateOf(emptyList<OnDemandRepository.Version>()) }
        var selection by remember { mutableStateOf<PlaylistDownloadSelection?>(null) }

        fun notify(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        LaunchedEffect(pending, choosingFolder) {
            val request = pending ?: return@LaunchedEffect
            if (choosingFolder) return@LaunchedEffect
            try {
                val downloads = vodDownloads(context)
                val repository = onDemandRepository(context)
                val item = repository.itemByUid(request.uid)
                if (item == null || !downloads.canSave(item)) {
                    notify(context.getString(R.string.iptv_od_dl_unavailable))
                } else {
                    if (request.chooseVersion) {
                        val copies = repository.versions(item).filter { downloads.canSave(it.item) }
                        if (copies.size > 1) {
                            versions = copies
                            return@LaunchedEffect
                        }
                    }
                    val episode = if (item.kind == VodKind.SERIES) {
                        repository.info(item)?.episodes?.firstOrNull {
                            it.season == request.season && it.episode == request.episode &&
                                (request.episodeId == null || it.id == request.episodeId)
                        }
                    } else null
                    if (item.kind == VodKind.SERIES && episode == null) {
                        notify(context.getString(R.string.iptv_od_dl_no_episode))
                    } else if (!request.confirmed) {
                        selection = PlaylistDownloadSelection(item, episode)
                        return@LaunchedEffect
                    } else if (downloads.currentFolder(profile) == null) {
                        choosingFolder = true
                        return@LaunchedEffect
                    } else {
                        notify(downloads.enqueue(profile, item, episode) ?: context.getString(R.string.iptv_od_dl_added))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notify(context.getString(R.string.iptv_od_dl_cant_open))
            }
            pending = null
        }
        if (versions.isNotEmpty()) {
            OnDemandVersionPicker(versions, onPick = {
                pending = pending?.copy(uid = it.item.uid, chooseVersion = false)
                versions = emptyList()
            }, onDismiss = { versions = emptyList(); pending = null })
        }
        selection?.let { selected ->
            key(selected) {
                VodDownloadConfirmation(
                    title = selected.displayTitle(),
                    sizeLookup = { vodDownloads(context).downloadSize(profile, selected.item, selected.episode) },
                    onConfirm = {
                        selection = null
                        pending = pending?.copy(
                            uid = selected.item.uid,
                            episodeId = selected.episode?.id,
                            chooseVersion = false,
                            confirmed = true
                        )
                    },
                    onDismiss = { selection = null; pending = null }
                )
            }
        }
        if (choosingFolder) {
            PlaylistDownloadFolderPicker(
                profile = profile,
                onChosen = { choosingFolder = false },
                onDismiss = { pending = null; choosingFolder = false }
            )
        }
        val start: (PlaylistDownloadPick) -> Unit = { if (pending == null) pending = it }
        start
    }
}

@Composable
internal fun rememberCatalogDownloadAction(): (CatalogDownloadPick) -> Unit {
    val context = LocalContext.current
    val profile = activeDownloadProfile() ?: return {}
    return key(profile) {
        val downloads = remember(context) { vodDownloads(context) }
        val state = viewModel<CatalogDownloadActionState>(key = "catalog-download-$profile")
        var pending by state.pending
        var confirmed by state.confirmed
        var choosingFolder by state.choosingFolder
        fun clear() {
            pending = null
            confirmed = false
            choosingFolder = false
        }
        fun notify(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

        val pick = pending
        if (pick != null) {
            if (!confirmed) key(pick) {
                VodDownloadConfirmation(
                    title = pick.displayTitle,
                    sizeLookup = { downloads.downloadSize(profile, pick) },
                    onConfirm = { confirmed = true },
                    onDismiss = ::clear
                )
            }
            LaunchedEffect(pick, confirmed, choosingFolder) {
                if (!confirmed || choosingFolder) return@LaunchedEffect
                try {
                    if (downloads.currentFolder(profile) == null) {
                        choosingFolder = true
                        return@LaunchedEffect
                    }
                    notify(downloads.enqueue(profile, pick) ?: context.getString(R.string.iptv_od_dl_added))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notify(context.getString(R.string.iptv_od_dl_cant_open_folder))
                }
                clear()
            }
        }
        if (choosingFolder) {
            PlaylistDownloadFolderPicker(profile, onChosen = { choosingFolder = false }, onDismiss = ::clear)
        }
        val start: (CatalogDownloadPick) -> Unit = { if (pending == null) pending = it }
        start
    }
}

private fun PlaylistDownloadSelection.displayTitle(): String = buildString {
    append(OnDemandDatabase.displayTitle(item.name))
    episode?.let { episode ->
        append(" · S${episode.season} E${episode.episode}")
        if (episode.title.isNotBlank()) append(" · ${episode.title}")
    }
}

@Composable
private fun VodDownloadConfirmation(
    title: String,
    sizeLookup: suspend () -> VodDownloadSize?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var checking by remember { mutableStateOf(true) }
    var size by remember { mutableStateOf<VodDownloadSize?>(null) }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        size = try {
            sizeLookup()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        checking = false
    }

    val sizeText = when (val result = size) {
        null -> stringResource(if (checking) R.string.iptv_od_checking_size else R.string.iptv_od_size_unknown)
        else -> {
            val amount = RecordingStorage.sizeLabel(context, result.bytes)
            stringResource(if (result.estimated) R.string.iptv_od_size_estimated else R.string.iptv_od_size, amount)
        }
    }
    val cancelFocus = remember { FocusRequester() }
    com.nuvio.tv.livetv.ui.ModernGuideTheme { NuvioDialog(onDismiss = onDismiss, title = stringResource(R.string.iptv_od_download_q), subtitle = title) {
        LiveText(sizeText)
        SettingsActionRow(stringResource(R.string.iptv_od_download), subtitle = null, enabled = !checking, onClick = onConfirm)
        SettingsActionRow(stringResource(R.string.iptv_od_cancel), subtitle = null, modifier = Modifier.focusRequester(cancelFocus), onClick = onDismiss)
        LaunchedEffect(Unit) { cancelFocus.requestFocus() }
    } }
}
