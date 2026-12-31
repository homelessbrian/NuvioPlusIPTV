@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import kotlinx.coroutines.delay

/** A small coloured tag (LIVE, CATCH-UP). */
@Composable
private fun InfoTag(text: String, fg: Color, bg: Color) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 11.dp, vertical = 4.dp)) {
        MuiText(text, size = 12, weight = FontWeight.Black, color = fg)
    }
}

/**
 * "Program info": tags (LIVE / CATCH-UP), the title, a line of facts, the guide's description and what you can do with
 * the show: watch it, watch it from the start, play it from the archive, remind, record, record the series, find it in
 * Nuvio. Every button makes the same call as the same line in the channel options.
 */
@Composable
internal fun MuiProgramInfoDialog(
    vm: LiveTvViewModel,
    channel: LiveChannel,
    program: EpgProgram?,
    onWatch: () -> Unit,
    onWatchFull: () -> Unit,
    onFindInNuvio: (EpgProgram) -> Unit,
    onBack: () -> Unit,
    onCloseAll: () -> Unit,
) {
    val now = vm.now.value
    // The app's own 12 / 24-hour setting, as everywhere in Live TV.
    val use24h = vm.settings.value.use24HourClock
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { muiTakeFocus(first) }
    MuiDialogFrame(title = program?.let { com.nuvio.tv.livetv.ui.titleMarks(it.title).title } ?: channel.name, subtitle = if (program == null) null else channel.name, onClose = onBack, width = 680.dp) {
        if (program == null) {
            MuiText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mui_no_information), size = 16, color = Mui.Dim, maxLines = 3)
            Spacer(Modifier.height(18.dp))
            MuiPill(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_close), selected = true, requester = first, onClick = onBack)
            return@MuiDialogFrame
        }
        val live = program.isLive(now)
        val past = program.stopMs <= now
        val upcoming = program.startMs > now
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            if (live) InfoTag(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.home_hero_live), Color(0xFFE0262D), Color(0x33E0262D))
            if (channel.catchup != null && !upcoming) InfoTag(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_panel_catch_up), Mui.Star, Color(0x33F5B041))
        }
        val facts = listOfNotNull(
            com.nuvio.tv.livetv.ui.formatRange(program.startMs, program.stopMs, use24h),
            program.category, program.episode, program.year?.toString(),
        ).filter { it.isNotBlank() }
        MuiText(facts.joinToString(" · "), size = 16, weight = FontWeight.SemiBold, color = Mui.Dim, maxLines = 2)
        // The guide keeps only short listings in memory: the description and cast are read from the stored guide
        // (or, for a 24/7 channel, what the channel plays) a moment after the dialog opens.
        val info = rememberMuiShowInfo(vm, channel, program, pauseMs = 0L)
        info.description?.let {
            MuiText(it, size = 16, modifier = Modifier.padding(top = 10.dp), maxLines = 6)
        }
        val people = info.program?.people.orEmpty()
        if (people.isNotEmpty()) {
            MuiText(people.take(8).joinToString(", "), size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 8.dp), maxLines = 2)
        }
        Spacer(Modifier.height(18.dp))
        val reminded = upcoming && vm.userState.value.reminders.any { it.channelKey == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channel.key) && it.startMs == program.startMs }
        val series = vm.isSeries(channel, program)
        val cantReplay = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mui_guide_replay_unavailable)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            if (!past) MuiPill(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_watch), selected = true, requester = if (!upcoming) first else null, vector = Icons.Filled.PlayArrow, height = 46.dp, onClick = { onCloseAll(); onWatch() })
            if (live && vm.canWatchFromStart(channel)) {
                MuiPill(androidx.compose.ui.res.stringResource(vm.restartLabel(channel)), selected = false, off = Mui.Raised, vector = Icons.Filled.Replay, height = 46.dp, onClick = {
                    if (vm.watchFromStart(channel)) { onCloseAll(); onWatchFull() } else LiveTvNotice.show(cantReplay)
                })
            }
            if (channel.catchup != null && !upcoming) {
                MuiPill(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_play_from_archive), selected = past, requester = if (past) first else null, off = Mui.Raised, vector = Icons.Filled.History, height = 46.dp, onClick = {
                    if (vm.playCatchup(channel, program)) { onCloseAll(); onWatchFull() } else LiveTvNotice.show(cantReplay)
                })
            }
            if (upcoming) {
                MuiPill(androidx.compose.ui.res.stringResource(if (reminded) com.nuvio.tv.R.string.iptv_guide_cancel_reminder else com.nuvio.tv.R.string.iptv_guide_remind_me), selected = reminded, requester = first, off = Mui.Raised,
                    vector = if (reminded) Icons.Filled.NotificationsActive else Icons.Filled.Notifications, height = 46.dp,
                    onClick = { vm.toggleReminder(channel, program); onBack() })
            }
            if (!past) {
                MuiPill(androidx.compose.ui.res.stringResource(if (upcoming && vm.scheduler.isScheduled(channel.key, program)) com.nuvio.tv.R.string.livetv_backups_cancel_recording else com.nuvio.tv.R.string.livetv_backups_record), selected = false, off = Mui.Raised, vector = Icons.Filled.FiberManualRecord, height = 46.dp,
                    onClick = {
                        // A show later on is scheduled, as in the guide's own menu; this used to record what's on now.
                        if (upcoming) vm.toggleScheduled(channel, program) else vm.toggleRecording(channel) { LiveTvNotice.show(it) }
                        onCloseAll()
                    })
                MuiPill(androidx.compose.ui.res.stringResource(if (series) com.nuvio.tv.R.string.livetv_backups_stop_recording_series else com.nuvio.tv.R.string.livetv_backups_record_series), selected = false, off = Mui.Raised, vector = Icons.Filled.Subscriptions, height = 46.dp,
                    onClick = { LiveTvNotice.show(vm.toggleSeries(channel, program)); onCloseAll() })
                if (!series) MuiPill(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_record_new_episodes), selected = false, off = Mui.Raised, vector = Icons.Filled.Subscriptions, height = 46.dp,
                    onClick = { LiveTvNotice.show(vm.toggleSeries(channel, program, newOnly = true)); onCloseAll() })
            }
            // Already aired: saved from catch-up, while the channel still keeps it.
            if (past && com.nuvio.tv.livetv.data.CatchupUrlBuilder.isAvailable(channel, program, now)) {
                MuiPill(androidx.compose.ui.res.stringResource(if (vm.scheduler.isScheduled(channel.key, program)) com.nuvio.tv.R.string.livetv_backups_cancel_recording else com.nuvio.tv.R.string.iptv_guide_save_to_recordings), selected = false, off = Mui.Raised, vector = Icons.Filled.FiberManualRecord, height = 46.dp,
                    onClick = { vm.toggleScheduled(channel, program); onCloseAll() })
            }
            MuiPill(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_find_stream), selected = false, off = Mui.Raised, vector = Icons.Filled.Search, height = 46.dp, onClick = { onCloseAll(); onFindInNuvio(program) })
            MuiPill(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_close), selected = false, requester = if (past && channel.catchup == null) first else null, off = Mui.Raised, vector = Icons.Filled.Check, height = 46.dp, onClick = onBack)
        }
    }
}
