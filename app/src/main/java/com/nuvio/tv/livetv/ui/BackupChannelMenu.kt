package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * Long-press menu for a copy in the backup channels lists (the bar's Backups button and the
 * Right-twice flyout): the guide's usual channel options that make sense while watching —
 * switch to it, start the show over, record, favorites and groups, rename, renumber, hide.
 *
 * [onSwitch] plays this copy (and closes the lists); [onRestarted] is called after the show was
 * started over on it. [onDismiss] goes back to the list.
 */
@Composable
internal fun BackupChannelMenu(
    channel: LiveChannel,
    viewModel: LiveTvViewModel,
    playing: Boolean,
    onSwitch: () -> Unit,
    onRestarted: () -> Unit,
    onDismiss: () -> Unit
) {
    var step by remember { mutableStateOf("menu") }
    val first = remember { FocusRequester() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val user by viewModel.userState.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val schedules by viewModel.schedules.collectAsStateWithLifecycle()
    val series by viewModel.seriesRules.collectAsStateWithLifecycle()
    val playlistNames by viewModel.playlistNames.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    when (step) {
        "rename" -> if (ModernLook.on) com.nuvio.tv.livetv.mui.MuiTheme { com.nuvio.tv.livetv.mui.MuiTextPrompt(title = stringResource(R.string.livetv_backups_rename_channel), initial = channel.name, hint = stringResource(R.string.livetv_backups_rename_hint), onDone = { viewModel.renameChannel(channel, it); onDismiss() }, onClose = onDismiss) } else TextInputDialog(
            title = stringResource(R.string.livetv_backups_rename_channel),
            initial = channel.name,
            hint = stringResource(R.string.livetv_backups_rename_hint),
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = onDismiss,
            onConfirm = { viewModel.renameChannel(channel, it); onDismiss() }
        )
        "number" -> if (ModernLook.on) com.nuvio.tv.livetv.mui.MuiTheme { com.nuvio.tv.livetv.mui.MuiTextPrompt(title = stringResource(R.string.home_rows_sort_number), initial = channel.number.toString(), hint = stringResource(R.string.livetv_backups_number_hint), numeric = true, onDone = { viewModel.setChannelNumber(channel, it.trim().toIntOrNull()); onDismiss() }, onClose = onDismiss) } else TextInputDialog(
            title = stringResource(R.string.home_rows_sort_number),
            initial = channel.number.toString(),
            hint = stringResource(R.string.livetv_backups_number_hint),
            confirmLabel = stringResource(R.string.action_save),
            numeric = true,
            onDismiss = onDismiss,
            onConfirm = { viewModel.setChannelNumber(channel, it.trim().toIntOrNull()); onDismiss() }
        )
        "newgroup" -> if (ModernLook.on) com.nuvio.tv.livetv.mui.MuiTheme { com.nuvio.tv.livetv.mui.MuiTextPrompt(title = stringResource(R.string.livetv_backups_new_group), initial = "", hint = stringResource(R.string.livetv_backups_group_name_hint), onDone = { name -> viewModel.createGroupWith(name, channel); onDismiss() }, onClose = onDismiss) } else TextInputDialog(
            title = stringResource(R.string.livetv_backups_new_group),
            initial = "",
            hint = stringResource(R.string.livetv_backups_group_name_hint),
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = onDismiss,
            onConfirm = { name -> viewModel.createGroupWith(name, channel); onDismiss() }
        )
        "copy" -> GroupPickerDialog(
            channel = channel,
            groups = viewModel.copyTargets(channel),
            title = stringResource(R.string.livetv_backups_copy_to_title, channel.name),
            onDismiss = onDismiss,
            onPick = { g -> viewModel.copyToGroup(g.id, channel); onDismiss() },
            onNewGroup = { step = "newgroup" }
        )
        "manual" -> com.nuvio.tv.livetv.record.ManualRecordingDialog(
            channel = channel,
            use24h = settings.use24HourClock,
            onSchedule = { title, start, stop, days ->
                LiveTvNotice.show(viewModel.scheduler.addManual(channel, title, start, stop, days))
                onDismiss()
            },
            onKeyword = { keyword -> viewModel.scheduler.addKeyword(channel, keyword) },
            onDismiss = onDismiss
        )
        else -> {
            ChannelGuideWindow(viewModel, listOf(channel), 0, now, settings.epgOffsetMinutes)
            val programs by viewModel.programs.collectAsStateWithLifecycle()
            val program = programs[channel.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }
            val isFavorite = channel.key in user.favorites
            val recordingNow = recordings.any { it.channelKey == channel.key && it.isRecording }
            val scheduled = program != null && schedules.any { it.channel.key == channel.key && it.startMs == program.startMs }
            val recordLabel = when {
                recordingNow -> stringResource(R.string.livetv_backups_stop_recording)
                scheduled -> stringResource(R.string.livetv_backups_cancel_recording)
                else -> stringResource(R.string.livetv_backups_record)
            }
            val recordSeriesLabel = stringResource(R.string.livetv_backups_record_series)
            val stopSeriesLabel = stringResource(R.string.livetv_backups_stop_recording_series)
            val seriesLabel = program?.let { p ->
                val n = com.nuvio.tv.livetv.data.LiveTvRepository.normalize(titleMarks(p.title).title)
                if (series.any { !it.matchKeyword && it.channel.key == channel.key && it.norm == n }) stopSeriesLabel else recordSeriesLabel
            }
            val canRestart = viewModel.canWatchFromStart(channel)
            val bell = com.nuvio.tv.livetv.calendar.rememberLiveBell(program, channel)
            val from = playlistNames[channel.sourceId] ?: channel.sourceName
            val watchingLabel = stringResource(R.string.livetv_backups_watching)
            val hiddenNotice = stringResource(R.string.livetv_backups_hidden_notice, channel.name)
            if (ModernLook.on) {
                val items = buildList {
                    fun head(t: String) = add(com.nuvio.tv.livetv.mui.MuiItem(t, header = true))
                    fun item(t: String, danger: Boolean = false, f: () -> Unit) = add(com.nuvio.tv.livetv.mui.MuiItem(t, danger = danger, onClick = f))
                    if (!playing || canRestart) head(stringResource(R.string.iptv_sports_watch_now))
                    if (!playing) item(stringResource(R.string.livetv_backups_switch_to_copy), f = onSwitch)
                    if (canRestart) item(stringResource(viewModel.restartLabel(channel))) { if (viewModel.watchFromStart(channel)) onRestarted() else onDismiss() }
                    if (bell != null) {
                        head(stringResource(R.string.livetv_backups_this_show))
                        item(bell.label) { bell.toggle(); onDismiss() }
                    }
                    head(stringResource(R.string.livetv_backups_record))
                    item(recordLabel) {
                        when {
                            recordingNow -> viewModel.toggleRecording(channel)
                            program != null -> viewModel.toggleScheduled(channel, program)
                            else -> viewModel.toggleRecording(channel)
                        }
                        onDismiss()
                    }
                    if (program != null && seriesLabel != null) item(seriesLabel) { LiveTvNotice.show(viewModel.toggleSeries(channel, program)); onDismiss() }
                    if (program != null && seriesLabel == recordSeriesLabel) item(stringResource(R.string.livetv_backups_record_new_episodes)) { LiveTvNotice.show(viewModel.toggleSeries(channel, program, newOnly = true)); onDismiss() }
                    item(stringResource(R.string.livetv_backups_schedule_recording)) { step = "manual" }
                    head(stringResource(R.string.livetv_backups_favorites_groups))
                    item(stringResource(if (isFavorite) R.string.livetv_backups_remove_favorite else R.string.livetv_backups_add_favorite)) { viewModel.toggleFavorite(channel); onDismiss() }
                    item(stringResource(R.string.livetv_backups_copy_to_group)) { step = "copy" }
                    head(stringResource(R.string.livetv_backups_edit_channel))
                    item(stringResource(R.string.livetv_backups_rename_channel_menu)) { step = "rename" }
                    item(stringResource(R.string.livetv_backups_change_number)) { step = "number" }
                    item(stringResource(R.string.livetv_backups_hide_channel), danger = true) { viewModel.hideChannel(channel); LiveTvNotice.show(hiddenNotice); onDismiss() }
                }
                com.nuvio.tv.livetv.mui.MuiTheme {
                    com.nuvio.tv.livetv.mui.MuiMenu(
                        title = stringResource(R.string.livetv_backups_channel_title, channel.number, channel.name),
                        subtitle = listOfNotNull(from.takeIf { it.isNotBlank() }, channel.group.takeIf { it.isNotBlank() }, if (playing) watchingLabel else null).joinToString(" · "),
                        items = items,
                        onClose = onDismiss,
                        headerLogo = channel.logo,
                        logoName = channel.name,
                    )
                }
            } else
            LiveDialog(onDismiss = onDismiss, width = 460.dp) {
                LiveText(stringResource(R.string.livetv_backups_channel_title, channel.number, channel.name), size = 20.sp, weight = FontWeight.Bold)
                LiveText(
                    listOfNotNull(from.takeIf { it.isNotBlank() }, channel.group.takeIf { it.isNotBlank() }, if (playing) watchingLabel else null)
                        .joinToString(" · "),
                    color = NuvioTheme.colors.TextSecondary, size = 13.sp
                )
                program?.let { LiveText(stringResource(R.string.livetv_backups_now, titleMarks(it.title).title), color = NuvioTheme.colors.TextSecondary, size = 13.sp, maxLines = 1) }
                Spacer(Modifier.height(14.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!playing || canRestart) item { MenuHeader(stringResource(R.string.iptv_sports_watch_now), first = true) }
                    if (!playing) item { MenuItem(stringResource(R.string.livetv_backups_switch_to_copy), Modifier.focusRequester(first), onSwitch) }
                    if (canRestart) item {
                        MenuItem(stringResource(viewModel.restartLabel(channel)), if (playing) Modifier.focusRequester(first) else Modifier) {
                            if (viewModel.watchFromStart(channel)) onRestarted() else onDismiss()
                        }
                    }
                    if (bell != null) {
                        item { MenuHeader(stringResource(R.string.livetv_backups_this_show)) }
                        item { MenuItem(bell.label, onClick = { bell.toggle(); onDismiss() }) }
                    }
                    item { MenuHeader(stringResource(R.string.livetv_backups_record), first = playing && !canRestart) }
                    item {
                        MenuItem(recordLabel, if (playing && !canRestart) Modifier.focusRequester(first) else Modifier) {
                            when {
                                recordingNow -> viewModel.toggleRecording(channel)
                                program != null -> viewModel.toggleScheduled(channel, program)
                                // No listings: record from now (an hour, as the play bar's Record does).
                                else -> viewModel.toggleRecording(channel)
                            }
                            onDismiss()
                        }
                    }
                    if (program != null && seriesLabel != null) item {
                        MenuItem(seriesLabel) {
                            LiveTvNotice.show(viewModel.toggleSeries(channel, program))
                            onDismiss()
                        }
                    }
                    if (program != null && seriesLabel == recordSeriesLabel) item {
                        MenuItem(stringResource(R.string.livetv_backups_record_new_episodes)) {
                            LiveTvNotice.show(viewModel.toggleSeries(channel, program, newOnly = true))
                            onDismiss()
                        }
                    }
                    item { MenuItem(stringResource(R.string.livetv_backups_schedule_recording), onClick = { step = "manual" }) }
                    item { MenuHeader(stringResource(R.string.livetv_backups_favorites_groups)) }
                    item {
                        MenuItem(stringResource(if (isFavorite) R.string.livetv_backups_remove_favorite else R.string.livetv_backups_add_favorite)) {
                            viewModel.toggleFavorite(channel)
                            onDismiss()
                        }
                    }
                    item { MenuItem(stringResource(R.string.livetv_backups_copy_to_group), onClick = { step = "copy" }) }
                    item { MenuHeader(stringResource(R.string.livetv_backups_edit_channel)) }
                    item { MenuItem(stringResource(R.string.livetv_backups_rename_channel_menu), onClick = { step = "rename" }) }
                    item { MenuItem(stringResource(R.string.livetv_backups_change_number), onClick = { step = "number" }) }
                    item {
                        MenuItem(stringResource(R.string.livetv_backups_hide_channel)) {
                            viewModel.hideChannel(channel)
                            LiveTvNotice.show(hiddenNotice)
                            onDismiss()
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
        }
    }
}
