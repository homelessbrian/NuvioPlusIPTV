/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.mediaextras

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import coil3.compose.AsyncImage
import com.nuvio.tv.settings.sharing.SharingPolicy
import com.nuvio.tv.youtube.YouTubeHistoryItem
import com.nuvio.tv.youtube.YouTubeProgress
import com.nuvio.tv.youtube.YouTubeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberHomeVideos(enabled: Boolean = true): List<YouTubeHistoryItem> {
    val access = LocalMediaAccess.current
    if (!enabled || access?.videos != true) return emptyList()
    val context = LocalContext.current.applicationContext
    val revision by YouTubeSettings.homeRowChanges.collectAsState()
    val rules by SharingPolicy.state.collectAsState()
    val slot = YouTubeSettings.homeSettingsSlot(access.profile, rules)
    return key(access.profile) {
        val entries by produceState(emptyList<YouTubeHistoryItem>(), revision, slot) {
            value = withContext(Dispatchers.IO) {
                if (YouTubeSettings.homeEnabled(context, access.profile))
                    YouTubeProgress.unfinished(context, access.profile) else emptyList()
            }
        }
        entries
    }
}

@Composable
internal fun VideoHomeRow(entries: List<YouTubeHistoryItem>, inset: Dp, initialFocus: Boolean = false) {
    val access = LocalMediaAccess.current ?: return
    if (!access.videos || entries.isEmpty()) return
    var requestFirst by remember(initialFocus) { mutableStateOf(initialFocus) }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text("Continue watching • ${stringResource(R.string.media_videos_enabled)}", Modifier.padding(start = inset), style = MaterialTheme.typography.titleMedium)
        LazyRow(contentPadding = PaddingValues(horizontal = inset, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(entries, key = { it.videoId }) { entry ->
                val focus = if (initialFocus && entry == entries.first()) remember { FocusRequester() } else null
                if (focus != null && requestFirst) LaunchedEffect(focus) {
                    focus.requestFocus()
                    requestFirst = false
                }
                Card(onClick = {
                    access.resumeVideo = entry
                    access.openVideos()
                }, modifier = Modifier.width(192.dp).then(if (focus != null) Modifier.focusRequester(focus) else Modifier)) {
                    AsyncImage(model = entry.posterOrStill, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { entry.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(entry.title, Modifier.padding(6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
