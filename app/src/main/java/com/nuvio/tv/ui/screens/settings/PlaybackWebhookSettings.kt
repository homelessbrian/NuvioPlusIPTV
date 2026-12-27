/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.core.webhook.*
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.LiveFocusRow
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTextField
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun PlaybackWebhookSettings(focus: FocusRequester) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(PlaybackHooks.load(context)) }
    var editing by remember { mutableStateOf(false) }
    var test by remember { mutableIntStateOf(R.string.webhook_test_detail) }
    val options = config.options
    val configured = config.url.isNotEmpty()

    fun change(next: WebhookOptions, url: String = config.url) {
        config = HookConfig(url, next)
        PlaybackHooks.save(context, config)
        test = R.string.webhook_test_detail
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsDetailHeader(stringResource(R.string.webhook_title), stringResource(R.string.webhook_local))
        SettingsGroupCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val state = rememberLazyListState()
            Box(Modifier.fillMaxSize()) {
                LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        SettingsActionRow(
                            title = stringResource(R.string.webhook_url),
                            subtitle = stringResource(if (configured) R.string.webhook_configured else R.string.webhook_prompt),
                            onClick = { editing = true },
                            // Searching "Webhooks" lands on the address row.
                            modifier = Modifier.focusRequester(focus).settingsSearchTarget(stringResource(R.string.webhook_title), true)
                        )
                    }
                    item {
                        SettingsActionRow(
                            title = stringResource(R.string.webhook_test),
                            subtitle = stringResource(test),
                            enabled = configured,
                            onClick = send@{
                                // Disabling a focused row moves D-pad focus back to the category rail.
                                if (test == R.string.webhook_sending) return@send
                                val target = config
                                test = R.string.webhook_sending
                                scope.launch {
                                    val ok = PlaybackHooks.test(target)
                                    if (target === config) test = if (ok) R.string.webhook_sent else R.string.webhook_failed
                                }
                            }
                        )
                    }
                    item {
                        SettingsToggleRow(stringResource(R.string.webhook_enable), stringResource(R.string.webhook_privacy),
                            options.enabled, { change(options.copy(enabled = !options.enabled)) }, enabled = configured)
                    }
                    item {
                        SettingsToggleRow(stringResource(R.string.webhook_movies), null, options.movies,
                            { change(options.copy(movies = !options.movies)) })
                    }
                    item {
                        SettingsToggleRow(stringResource(R.string.webhook_episodes), null, options.episodes,
                            { change(options.copy(episodes = !options.episodes)) })
                    }
                    item {
                        SettingsToggleRow(stringResource(R.string.webhook_live), stringResource(R.string.webhook_live_detail),
                            options.live, { change(options.copy(live = !options.live)) })
                    }
                    item {
                        SettingsToggleRow(stringResource(R.string.webhook_chapters), null, options.chapters,
                            { change(options.copy(chapters = !options.chapters)) })
                    }
                    item {
                        SettingsToggleRow(stringResource(R.string.webhook_credits), stringResource(R.string.webhook_credits_detail),
                            options.credits, { change(options.copy(credits = !options.credits)) })
                    }
                    item {
                        SettingsToggleRow(stringResource(R.string.webhook_continuous), stringResource(R.string.webhook_continuous_detail),
                            options.continuous, { change(options.copy(continuous = !options.continuous)) })
                    }
                }
                SettingsVerticalScrollIndicators(state = state)
            }
        }
    }

    if (editing) {
        var input by remember { mutableStateOf("") }
        var invalid by remember { mutableStateOf(false) }
        val field = remember { FocusRequester() }
        fun submit() {
            val url = input.trim()
            invalid = !validWebhook(url)
            if (!invalid) {
                change(options.copy(enabled = false), url)
                editing = false
            }
        }
        LiveDialog(onDismiss = { editing = false }) {
            LiveText(stringResource(R.string.webhook_url))
            Spacer(Modifier.height(12.dp))
            val save = remember { FocusRequester() }
            // The text editor consumes Down for cursor movement, even on a single line.
            Box(Modifier.onPreviewKeyEvent { event ->
                if (event.key != Key.DirectionDown) false else {
                    if (event.type == KeyEventType.KeyDown) save.requestFocus()
                    true
                }
            }) {
                LiveTextField(input, { input = it }, stringResource(R.string.webhook_prompt),
                    focusRequester = field, password = true, onDone = ::submit)
            }
            if (invalid) LiveText(stringResource(R.string.webhook_invalid), maxLines = 3)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiveFocusRow(modifier = Modifier.focusRequester(save), onClick = ::submit) { LiveText(stringResource(R.string.action_save)) }
                if (configured) {
                    LiveFocusRow(onClick = {
                        change(options.copy(enabled = false), "")
                        editing = false
                    }) { LiveText(stringResource(R.string.action_clear)) }
                }
                LiveFocusRow(onClick = { editing = false }) { LiveText(stringResource(R.string.action_cancel)) }
            }
        }
        LaunchedEffect(Unit) {
            delay(80)
            field.requestFocus()
        }
    }
}
