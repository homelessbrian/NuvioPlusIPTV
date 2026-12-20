/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.tv.material3.*
import kotlinx.coroutines.*

// The old Playback pop-up and the Media3 seek preview are gone: the play bar (NuTubePlayBar.kt) has every button.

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
