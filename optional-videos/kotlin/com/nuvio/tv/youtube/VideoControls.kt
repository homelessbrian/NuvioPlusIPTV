/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TimeBar
import androidx.tv.material3.*
import kotlinx.coroutines.*

@Composable
internal fun VideoControls(
    live: Boolean, player: Player, looping: Boolean, chat: Boolean,
    onLoop: () -> Unit, onChat: () -> Unit, onChatOptions: () -> Unit,
    onDetails: () -> Unit, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    var height by remember { mutableIntStateOf(YouTubeSettings.preferredHeight(context)) }
    var speed by remember { mutableFloatStateOf(player.playbackParameters.speed) }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(360.dp).background(Color(0xF71A1A1A), MaterialTheme.shapes.large).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Playback", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Button(onClick = onDetails, modifier = Modifier.fillMaxWidth().focusRequester(first)) {
                Text("Video details and comments")
            }
            Button(onClick = {
                val heights = YouTubeSettings.qualityCycle(context)
                height = heights[(heights.indexOf(height) + 1) % heights.size]
                YouTubeSettings.onUserSelectedQuality(context, height)
                YouTubeSettings.setPreferredHeight(context, height)
                val limit = YouTubeSettings.effectivePreferredHeight(context).takeIf { it > 0 } ?: Int.MAX_VALUE
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(Int.MAX_VALUE, limit).build()
            }, modifier = Modifier.fillMaxWidth()) { Text("Quality   " + YouTubeSettings.qualityLabel(height)) }
            if (live) {
                Button(onClick = onChat, modifier = Modifier.fillMaxWidth()) { Text(if (chat) "Hide chat" else "Show chat") }
                Button(onClick = onChatOptions, modifier = Modifier.fillMaxWidth()) { Text("Chat appearance") }
            } else {
                Button(onClick = {
                    val speeds = listOf(.25f, .5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
                    speed = speeds[(speeds.indexOf(speed) + 1) % speeds.size]
                    player.setPlaybackSpeed(speed)
                }, modifier = Modifier.fillMaxWidth()) { Text("Speed   " + speed + "×") }
                Button(onClick = onLoop, modifier = Modifier.fillMaxWidth()) { Text(if (looping) "Loop   On" else "Loop   Off") }
            }
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Close") }
        }
        LaunchedEffect(first) { first.requestFocus() }
    }
}

@Composable
internal fun BoxScope.TranslatedLines(player: Player, id: String, language: String?) {
    if (language == null) return
    var line by remember(id, language) { mutableStateOf<String?>(null) }
    LaunchedEffect(player, id, language) {
        val translated = YouTubeTranslatedCaptions(id, language)
        while (isActive) {
            line = if (player.currentCues.cues.isEmpty()) {
                try { translated.lineAt(player.currentPosition) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
            } else null
            delay(180)
        }
    }
    line?.let { Text(it, color = Color.White, textAlign = TextAlign.Center,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 62.dp)
            .background(Color.Black.copy(alpha = .8f)).padding(6.dp)) }
}

@Composable
internal fun BoxScope.VideoScrubPreview(view: PlayerView?, id: String, chapters: List<Pair<String, Long>>) {
    val context = LocalContext.current.applicationContext
    val version by YouTubeStoryboards.version.collectAsState()
    val spec = remember(id, version) { YouTubeStoryboards.get(id) }
    var position by remember { mutableStateOf<Long?>(null) }
    val bar = view?.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_progress) as? TimeBar
    DisposableEffect(bar) {
        val listener = object : TimeBar.OnScrubListener {
            override fun onScrubStart(timeBar: TimeBar, positionMs: Long) { position = positionMs }
            override fun onScrubMove(timeBar: TimeBar, positionMs: Long) { position = positionMs }
            override fun onScrubStop(timeBar: TimeBar, positionMs: Long, canceled: Boolean) { position = null }
        }
        bar?.addListener(listener)
        onDispose { bar?.removeListener(listener) }
    }
    LaunchedEffect(view, chapters) {
        view?.setExtraAdGroupMarkers(chapters.map { it.second }.toLongArray(), BooleanArray(chapters.size))
    }
    val source = remember(id, spec) { spec?.let { openYouTubeStoryboardFrameSource(context, it, id) } }
    DisposableEffect(source) { onDispose { source?.close() } }
    val target = position ?: return
    var frame by remember(source) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(source, target) {
        delay(65)
        frame = withContext(Dispatchers.IO) { source?.frameAt(target, 320) }
    }
    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 98.dp)
        .background(Color.Black.copy(alpha = .8f)), horizontalAlignment = Alignment.CenterHorizontally) {
        frame?.let { Image(it, null, Modifier.width(180.dp).aspectRatio(16f / 9f)) }
        chapters.lastOrNull { it.second <= target }?.let { Text(it.first, color = Color.White) }
    }
}
