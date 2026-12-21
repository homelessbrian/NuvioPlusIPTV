/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ondemand.CatalogDownloadSource
import com.nuvio.tv.livetv.ondemand.PlaylistDownloadFolderPicker
import com.nuvio.tv.livetv.ondemand.VideoDownloadPick
import com.nuvio.tv.livetv.ondemand.VideoStreamPart
import com.nuvio.tv.livetv.ondemand.VodDownloadStatus
import com.nuvio.tv.livetv.ondemand.activeDownloadProfile
import com.nuvio.tv.livetv.ondemand.vodDownloads
import com.nuvio.tv.livetv.record.RecordingStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What Download needs to know about a video (from the player, or a card's menu). */
data class YtDownloadTarget(
    val videoId: String,
    val title: String,
    val channel: String?,
    val channelId: String?,
    val thumbnail: String?,
    val durationSec: Int = 0,
)

/** One quality a video can be downloaded in: its picture height and how big the saved file will be (0: not known). */
class YtDownloadChoice internal constructor(val height: Int, val bytes: Long, internal val source: CatalogDownloadSource.YouTube)

/**
 * The qualities in YouTube's [formats] that can be saved as one MP4 (H.264 picture, AAC sound), best first, each with
 * the best picture file of that height and the video's own sound track. Links that need YouTube's newer streaming
 * protocol (no plain link) are left out.
 */
internal fun youTubeDownloadChoices(formats: List<MediaFormat>, userAgent: String, videoId: String): List<YtDownloadChoice> {
    fun MediaFormat.link(): String? = url?.takeIf { it.startsWith("https://") && formatType == MediaFormat.FORMAT_TYPE_DASH }
    fun MediaFormat.size(): Long = clen?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
    fun MediaFormat.rate(): Long = bitrate?.toLongOrNull() ?: 0L
    fun MediaFormat.type(): String = mimeType.orEmpty().lowercase()
    // A Short is upright: its quality is its shorter side, as YouTube labels it.
    fun MediaFormat.lines(): Int = if (width > 0 && height > 0) minOf(width, height) else height
    val sounds = formats.filter { it.link() != null && it.type().startsWith("audio/mp4") && "mp4a" in it.type() && !it.isDrc }
    if (sounds.isEmpty()) return emptyList()
    // The video's own language (YouTube marks it ".4"), else the track with no language, else any.
    val own = sounds.filter { it.audioTrackId?.endsWith(".4") == true }
        .ifEmpty { sounds.filter { it.audioTrackId.isNullOrBlank() } }
        .ifEmpty { sounds }
    val sound = own.maxBy { it.rate() }
    val soundPart = VideoStreamPart(checkNotNull(sound.link()), sound.size())
    return formats
        .filter { it.link() != null && it.type().startsWith("video/mp4") && "avc1" in it.type() && it.lines() > 0 }
        .groupBy { it.lines() }
        .map { (lines, same) ->
            val picture = same.maxBy { it.rate() }
            val bytes = if (picture.size() > 0 && soundPart.bytes > 0) picture.size() + soundPart.bytes else 0L
            YtDownloadChoice(lines, bytes, CatalogDownloadSource.YouTube(
                videoId = videoId, height = lines,
                video = VideoStreamPart(checkNotNull(picture.link()), picture.size()),
                audio = soundPart, userAgent = userAgent,
            ))
        }
        .sortedByDescending { it.height }
}

private enum class DownloadPage { QUALITY, SAVE_TO }

/**
 * "NuTube video quality" in Settings › Downloads, kept on this TV: 0 asks each time (the sheet lists the sizes),
 * otherwise the tallest picture up to that height is saved straight away.
 */
internal object NuTubeDownloadQuality {
    val CHOICES = listOf(0, 2160, 1440, 1080, 720, 480, 360)
    private fun prefs(context: android.content.Context) =
        context.applicationContext.getSharedPreferences("nutube_downloads", android.content.Context.MODE_PRIVATE)
    fun get(context: android.content.Context): Int = prefs(context).getInt("height", 0)
    fun set(context: android.content.Context, height: Int) { prefs(context).edit().putInt("height", height).apply() }
    /** The choice to save without asking, or null to show the list. */
    fun pick(context: android.content.Context, list: List<YtDownloadChoice>): YtDownloadChoice? {
        val max = get(context).takeIf { it > 0 } ?: return null
        return list.filter { it.height <= max }.maxByOrNull { it.height } ?: list.minByOrNull { it.height }
    }
}

/**
 * Download, as a side menu over NuTube (from the player's bar or a card's menu): the qualities with their sizes, and
 * where YouTube videos are saved (with every other download, unless a folder of their own is picked).
 */
@Composable
internal fun NuTubeDownloadSheet(target: YtDownloadTarget, feed: YouTubeViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val profile = activeDownloadProfile() ?: return
    val downloads = remember(app) { vodDownloads(app) }
    val scope = rememberCoroutineScope()
    val entries by downloads.entries(profile).collectAsState()
    val folder by downloads.folder(profile).collectAsState()
    val videoFolder by downloads.videoFolder(profile).collectAsState()
    val existing = entries.firstOrNull { it.video && it.videoId == target.videoId && it.status != VodDownloadStatus.FAILED }
    var choices by remember(target.videoId) { mutableStateOf<List<YtDownloadChoice>?>(null) }
    var problem by remember(target.videoId) { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf(DownloadPage.QUALITY) }
    // A quality picked before any download folder was chosen: saved once one is.
    var waiting by remember { mutableStateOf<YtDownloadChoice?>(null) }
    var pickMain by remember { mutableStateOf(false) }
    var pickOwn by remember { mutableStateOf(false) }

    LaunchedEffect(target.videoId, existing == null) {
        if (existing != null || choices != null) return@LaunchedEffect
        try {
            choices = feed.downloadChoices(target)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = e.message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.nutube_dl_err_none)
        }
    }

    fun start(choice: YtDownloadChoice) {
        scope.launch {
            if (downloads.currentVideoFolder(profile) == null) {
                waiting = choice
                pickMain = true
                return@launch
            }
            val pick = VideoDownloadPick(
                videoId = target.videoId, title = target.title, channel = target.channel.orEmpty(),
                channelId = target.channelId, thumbnail = target.thumbnail ?: "https://i.ytimg.com/vi/${target.videoId}/hqdefault.jpg",
                durationSec = target.durationSec, source = choice.source,
            )
            val error = downloads.enqueue(profile, pick)
            Toast.makeText(app, error ?: app.getString(R.string.iptv_od_dl_added), Toast.LENGTH_LONG).show()
            if (error == null) onClose()
        }
    }
    // A quality set in Settings › Downloads: save that one without asking.
    LaunchedEffect(choices) {
        val list = choices ?: return@LaunchedEffect
        if (existing == null) NuTubeDownloadQuality.pick(app, list)?.let { start(it) }
    }

    val sameLabel = folder?.label?.let { stringResource(R.string.nutube_dl_same_as_downloads_in, it) }
        ?: stringResource(R.string.nutube_dl_same_as_downloads)
    val savedTo = videoFolder?.label ?: sameLabel

    when (page) {
        DownloadPage.QUALITY -> NuTubeSheet(
            title = stringResource(R.string.nutube_download),
            subtitle = stringResource(R.string.nutube_dl_where_shown),
            onClose = onClose,
        ) { first ->
            val list = choices
            when {
                existing != null -> NuTubeSheetRow(
                    label = stringResource(
                        if (existing.status == VodDownloadStatus.COMPLETE) R.string.nutube_dl_saved else R.string.nutube_dl_in_progress
                    ),
                    value = listOfNotNull(
                        existing.height.takeIf { it > 0 }?.let { "${it}p" },
                        existing.total.takeIf { it > 0 }?.let { RecordingStorage.sizeLabel(context, it) },
                    ).joinToString(" · ").ifBlank { null },
                    requester = first,
                    onClick = onClose,
                )
                problem != null -> NuTubeSheetRow(checkNotNull(problem), requester = first, onClick = onClose)
                list == null -> NuTubeSheetRow(stringResource(R.string.nutube_dl_finding), requester = first, onClick = {})
                else -> list.forEachIndexed { i, choice ->
                    NuTubeSheetRow(
                        label = "${choice.height}p",
                        value = choice.bytes.takeIf { it > 0 }?.let { RecordingStorage.sizeLabel(context, it) },
                        requester = if (i == 0) first else null,
                        onClick = { start(choice) },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            NuTubeSheetRow(
                label = stringResource(R.string.nutube_dl_save_to),
                value = savedTo,
                onClick = { page = DownloadPage.SAVE_TO },
            )
        }
        DownloadPage.SAVE_TO -> NuTubeSheet(
            title = stringResource(R.string.nutube_dl_save_videos_to),
            subtitle = stringResource(R.string.nutube_dl_save_videos_hint),
            onClose = { page = DownloadPage.QUALITY },
        ) { first ->
            NuTubeSheetRow(
                label = stringResource(R.string.nutube_dl_same_as_downloads),
                value = folder?.label,
                selected = videoFolder == null,
                requester = first,
                onClick = {
                    if (folder == null) pickMain = true
                    else scope.launch { downloads.chooseVideoFolder(profile, null); page = DownloadPage.QUALITY }
                },
            )
            NuTubeSheetRow(
                label = stringResource(R.string.nutube_dl_own_folder),
                value = videoFolder?.label,
                selected = videoFolder != null,
                onClick = { pickOwn = true },
            )
        }
    }

    if (pickMain) PlaylistDownloadFolderPicker(
        profile = profile,
        onChosen = {
            pickMain = false
            page = DownloadPage.QUALITY
            waiting?.let { waiting = null; start(it) }
        },
        onDismiss = { pickMain = false; waiting = null },
    )
    if (pickOwn) PlaylistDownloadFolderPicker(
        profile = profile,
        onChosen = { pickOwn = false },
        onDismiss = { pickOwn = false },
        onPicked = { chosen ->
            pickOwn = false
            scope.launch {
                val ok = downloads.chooseVideoFolder(profile, chosen)
                if (!ok) Toast.makeText(app, app.getString(R.string.iptv_od_folder_write_failed), Toast.LENGTH_LONG).show()
                page = DownloadPage.QUALITY
            }
        },
        title = R.string.nutube_dl_save_videos_to,
    )
}

/** This video is saved in Downloads, or on its way there (the player's Download button shows it). */
@Composable
internal fun rememberVideoDownloaded(videoId: String): Boolean {
    val app = LocalContext.current.applicationContext
    val profile = activeDownloadProfile() ?: return false
    val entries by remember(app) { vodDownloads(app) }.entries(profile).collectAsState()
    return entries.any { it.video && it.videoId == videoId && it.status != VodDownloadStatus.FAILED }
}

/**
 * "Save YouTube videos to": shown by [row] with where they go now. Picking it offers the same place as every other
 * download, or a folder of their own. Used in NuTube's settings and in Settings › Live TV › Recordings.
 */
@Composable
internal fun VideoFolderSetting(
    /** Music songs' folder ("Save songs to") instead of NuTube videos'. */
    songs: Boolean = false,
    row: @Composable (value: String, open: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val profile = activeDownloadProfile() ?: return
    val downloads = remember(app) { vodDownloads(app) }
    val scope = rememberCoroutineScope()
    val folder by downloads.folder(profile).collectAsState()
    val own by (if (songs) downloads.songFolder(profile) else downloads.videoFolder(profile)).collectAsState()
    val title = if (songs) R.string.music_dl_save_songs_to else R.string.nutube_dl_save_videos_to
    val hint = if (songs) R.string.music_dl_save_songs_hint else R.string.nutube_dl_save_videos_hint
    suspend fun choose(folder: com.nuvio.tv.livetv.ondemand.VodDownloadFolder?) =
        if (songs) downloads.chooseSongFolder(profile, folder) else downloads.chooseVideoFolder(profile, folder)
    var choosing by remember { mutableStateOf(false) }
    var pickOwn by remember { mutableStateOf(false) }
    var pickMain by remember { mutableStateOf(false) }
    val same = folder?.label?.let { stringResource(R.string.nutube_dl_same_as_downloads_in, it) }
        ?: stringResource(R.string.nutube_dl_same_as_downloads)
    row(own?.label ?: same) { choosing = true }
    if (choosing) {
        com.nuvio.tv.ui.screens.settings.SettingsSingleChoiceDialog(
            title = stringResource(title),
            subtitle = stringResource(hint),
            options = listOf(
                com.nuvio.tv.ui.screens.settings.SettingsPickerOption(false, stringResource(R.string.nutube_dl_same_as_downloads), trailing = folder?.label),
                com.nuvio.tv.ui.screens.settings.SettingsPickerOption(true, stringResource(R.string.nutube_dl_own_folder), trailing = own?.label),
            ),
            selectedValue = own != null,
            onOptionSelected = { ownFolder ->
                choosing = false
                if (ownFolder) pickOwn = true
                else if (folder == null) pickMain = true
                else scope.launch { choose(null) }
            },
            onDismiss = { choosing = false },
        )
    }
    if (pickMain) PlaylistDownloadFolderPicker(
        profile = profile,
        onChosen = { pickMain = false; scope.launch { choose(null) } },
        onDismiss = { pickMain = false },
    )
    if (pickOwn) PlaylistDownloadFolderPicker(
        profile = profile,
        onChosen = { pickOwn = false },
        onDismiss = { pickOwn = false },
        onPicked = { chosen ->
            pickOwn = false
            scope.launch {
                if (!choose(chosen))
                    Toast.makeText(app, app.getString(R.string.iptv_od_folder_write_failed), Toast.LENGTH_LONG).show()
            }
        },
        title = title,
        hint = hint,
    )
}
