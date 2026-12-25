/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.mediaextras

import com.nuvio.tv.livetv.mui.muiScreenBackground
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.LocalSidebarExpanded
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.theme.NuvioTheme

@Composable
internal fun MediaPage(
    title: String,
    description: String,
    focusKey: Any?,
    actions: @Composable RowScope.(Modifier) -> Unit,
    content: LazyListScope.() -> Unit
) {
    val first = remember { FocusRequester() }
    val sidebar = LocalSidebarExpanded.current
    Column(
        Modifier.fillMaxSize().muiScreenBackground()
            .padding(horizontal = 36.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 1)
        Text(description, color = NuvioTheme.colors.TextSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            actions(Modifier.focusRequester(first))
        }
        key(focusKey) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content
            )
        }
    }
    LaunchedEffect(sidebar, focusKey) {
        if (!sidebar) {
            withFrameNanos {}
            first.requestFocus()
        }
    }
}

@Composable
internal fun MediaButton(text: String, modifier: Modifier = Modifier, action: () -> Unit) =
    // The Modern pill: the highlight is a ring in the Appearance accent colour (it was a white fill).
    com.nuvio.tv.livetv.mui.MuiPill(text, selected = false, modifier = modifier, height = 40.dp, off = com.nuvio.tv.livetv.mui.Mui.Raised, onClick = action)

internal fun LazyListScope.choice(label: String, detail: String? = null, action: () -> Unit) {
    item { SettingsActionRow(label, detail, onClick = action) }
}

internal fun LazyListScope.note(message: String) {
    item { Text(message, color = NuvioTheme.colors.TextSecondary, modifier = Modifier.padding(12.dp)) }
}
